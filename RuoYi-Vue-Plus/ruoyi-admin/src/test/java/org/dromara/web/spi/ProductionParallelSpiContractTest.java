/*
 * 文件版本：1.1.0
 * 文件用途：验证生产模块并行开发三大跨模块 SPI（位于 ruoyi-api）的 DTO 业务不变式、防重边界与安全守卫。
 * 功能目的：确认 ruoyi-admin 能跨模块无歧义编译引用 ruoyi-api 中的三大 SPI 契约，并覆盖质量/货权可用量、占用闭环、双侧移库、双来源互斥与包码状态等核心不变量。
 * 设计思路：纯内存实例化并校验三组 SPI 的正反例，不依赖数据库连接或 Spring 上下文，确保快速稳定复跑。
 * 实现方法：通过 JUnit 5 断言校验 BigDecimal 余额与缺口公式、未发码规格、幂等命令、签收上限、部分暂停及包码作废换码规则。
 * 关键约束：仅测试公共契约边界与不可变性，不引入具体业务实现依赖。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-api/src/main/java/org/dromara/web/spi/InventoryStockSpi.java；RuoYi-Vue-Plus/ruoyi-api/src/main/java/org/dromara/web/spi/ProductionExecutionSpi.java；RuoYi-Vue-Plus/ruoyi-api/src/main/java/org/dromara/web/spi/CuttingTicketSpi.java；Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 初始开发人员：lfg
 * 初始开发时间：2026-12-24
 * 当前责任人：lfg
 * 最近修改人员：lfg
 * AI辅助工具：Antigravity
 * 最近修改时间：2026-12-24
 * 修改标记：ZY-T-0006-扩充ruoyi-api跨模块SPI契约正反例单元测试
 * 最近测试时间：2026-12-24
 * 测试人员：lfg
 * 测试状态：本地 Maven 35 模块构建及 SPI 与生产回归单测通过，详情见任务记录（待独立复审与正式提交）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 */
package org.dromara.web.spi;

import org.dromara.web.spi.CuttingTicketSpi.BundleTicketStatus;
import org.dromara.web.spi.CuttingTicketSpi.BundleTicketView;
import org.dromara.web.spi.CuttingTicketSpi.LogicalGroupProgressView;
import org.dromara.web.spi.InventoryStockSpi.AllocationCommand;
import org.dromara.web.spi.InventoryStockSpi.AllocationResult;
import org.dromara.web.spi.InventoryStockSpi.InboundCommand;
import org.dromara.web.spi.InventoryStockSpi.ItemType;
import org.dromara.web.spi.InventoryStockSpi.OpeningHistoryQuery;
import org.dromara.web.spi.InventoryStockSpi.OutboundCommand;
import org.dromara.web.spi.InventoryStockSpi.OwnerType;
import org.dromara.web.spi.InventoryStockSpi.PriceStatus;
import org.dromara.web.spi.InventoryStockSpi.ProcessStatus;
import org.dromara.web.spi.InventoryStockSpi.QualityStatus;
import org.dromara.web.spi.InventoryStockSpi.ReleaseAllocationCommand;
import org.dromara.web.spi.InventoryStockSpi.ReverseLedgerCommand;
import org.dromara.web.spi.InventoryStockSpi.StockBalanceView;
import org.dromara.web.spi.InventoryStockSpi.StockDimension;
import org.dromara.web.spi.InventoryStockSpi.StockMoveResult;
import org.dromara.web.spi.InventoryStockSpi.StockPostingResult;
import org.dromara.web.spi.InventoryStockSpi.SupplyType;
import org.dromara.web.spi.ProductionExecutionSpi.EffectiveSuspensionView;
import org.dromara.web.spi.ProductionExecutionSpi.HandoffCheckResult;
import org.dromara.web.spi.ProductionExecutionSpi.SuspensionPolicy;
import org.dromara.web.spi.ProductionExecutionSpi.TaskSummaryView;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProductionParallelSpiContractTest {

    private static StockDimension materialDimension(OwnerType ownerType, Long customerId, QualityStatus qualityStatus) {
        return new StockDimension(
            1L, 10L, 100L, ItemType.MATERIAL,
            200L, 201L, 3L, null, null, null,
            null, null, SupplyType.PURCHASE, ownerType, customerId,
            "BATCH-01", "ROLL-01", qualityStatus, null, ProcessStatus.RAW, 1L
        );
    }

    @Test
    void inventoryStockBalanceRespectsQualityOwnerLockAndShortageFormulas() {
        StockDimension qualifiedOwn = materialDimension(OwnerType.OWN, null, QualityStatus.QUALIFIED);

        // 正常结余：账面 1000，已占用 600，待审盘亏 100 → 可用 300，缺口 0。
        StockBalanceView normal = new StockBalanceView(
            1L, qualifiedOwn, new BigDecimal("1000.00"), new BigDecimal("600.00"), new BigDecimal("100.00"), false
        );
        assertEquals(0, new BigDecimal("300.00").compareTo(normal.availableQty()));
        assertEquals(0, BigDecimal.ZERO.compareTo(normal.allocationGapQty()));

        // 盘亏缺口样例：账面 1000，已占用 950，待审盘亏 200 → 可用 0，缺口 150。
        StockBalanceView shortage = new StockBalanceView(
            2L, qualifiedOwn, new BigDecimal("1000.00"), new BigDecimal("950.00"), new BigDecimal("200.00"), false
        );
        assertEquals(0, BigDecimal.ZERO.compareTo(shortage.availableQty()));
        assertEquals(0, new BigDecimal("150.00").compareTo(shortage.allocationGapQty()));

        // 非合格品（待检/隔离/次品）、未定货权（PENDING）与盘点冻结状态均不得计入可用量。
        for (QualityStatus blockedStatus : List.of(QualityStatus.PENDING_QC, QualityStatus.QUARANTINE, QualityStatus.DEFECTIVE)) {
            StockBalanceView blocked = new StockBalanceView(
                3L, materialDimension(OwnerType.OWN, null, blockedStatus),
                new BigDecimal("100.00"), BigDecimal.ZERO, BigDecimal.ZERO, false
            );
            assertEquals(0, BigDecimal.ZERO.compareTo(blocked.availableQty()));
        }

        StockBalanceView pendingOwner = new StockBalanceView(
            4L, materialDimension(OwnerType.PENDING, null, QualityStatus.QUALIFIED),
            new BigDecimal("100.00"), BigDecimal.ZERO, BigDecimal.ZERO, false
        );
        assertEquals(0, BigDecimal.ZERO.compareTo(pendingOwner.availableQty()));

        StockBalanceView frozen = new StockBalanceView(
            5L, qualifiedOwn, new BigDecimal("100.00"), BigDecimal.ZERO, BigDecimal.ZERO, true
        );
        assertEquals(0, BigDecimal.ZERO.compareTo(frozen.availableQty()));
    }

    @Test
    void inventoryDimensionAndCommandsEnforceSpecsIdempotencyAndClosureRules() {
        // 客供货权缺失 customerId 必须拒绝。
        assertThrows(IllegalArgumentException.class, () ->
            materialDimension(OwnerType.CUSTOMER, null, QualityStatus.QUALIFIED)
        );

        // 未发 SKU 编码的成品缺失 sizeId 必须拒绝，补齐 colorId 与 sizeId 后放行。
        assertThrows(IllegalArgumentException.class, () -> new StockDimension(
            1L, 10L, null, ItemType.FINISHED,
            null, null, 3L, null, 99L, null,
            "PB-01", null, SupplyType.SELF_PROD, OwnerType.OWN, null,
            "B-01", null, QualityStatus.QUALIFIED, 1L, ProcessStatus.RAW, 1L
        ));
        StockDimension uncodedFinished = new StockDimension(
            1L, 10L, null, ItemType.FINISHED,
            null, null, 3L, 4L, 99L, null,
            "PB-01", "TAG-V1", SupplyType.SELF_PROD, OwnerType.OWN, null,
            "B-01", null, QualityStatus.QUALIFIED, 1L, ProcessStatus.RAW, 1L
        );
        assertEquals(4L, uncodedFinished.sizeId());

        // 入库命令拒绝空白幂等键、负数参考价与不成对录入单位。
        assertThrows(IllegalArgumentException.class, () -> new InboundCommand(
            "   ", "RECEIPT", 10L, "SH-01", null, LocalDate.of(2026, 12, 24),
            uncodedFinished, BigDecimal.ONE, null, null, null, PriceStatus.PROVISIONAL, null, "CNY", 1L, null
        ));
        assertThrows(IllegalArgumentException.class, () -> new InboundCommand(
            "KEY-1", "RECEIPT", 10L, "SH-01", null, LocalDate.of(2026, 12, 24),
            uncodedFinished, BigDecimal.ONE, 2L, null, null, PriceStatus.PRICED, BigDecimal.TEN, "CNY", 1L, null
        ));
        assertThrows(IllegalArgumentException.class, () -> new InboundCommand(
            "KEY-2", "RECEIPT", 10L, "SH-01", null, LocalDate.of(2026, 12, 24),
            uncodedFinished, BigDecimal.ONE, null, null, null, PriceStatus.PRICED, new BigDecimal("-1.00"), "CNY", 1L, null
        ));

        // 占用闭环与带幂等键释放、按原占用核销出库、双侧移库结果、红字冲销、公司隔离期初历史查询均保持契约完整。
        AllocationCommand allocCmd = new AllocationCommand("ALLOC-1", "TASK", 100L, 10L, 100L, 5L, new BigDecimal("50"), 1L, null);
        AllocationResult allocRes = new AllocationResult(700L, allocCmd.batchId(), allocCmd.quantity());
        ReleaseAllocationCommand releaseCmd = new ReleaseAllocationCommand("REL-1", allocRes.allocationId(), new BigDecimal("20"), 1L, "任务减量释放");
        assertEquals(700L, releaseCmd.allocationId());
        assertThrows(IllegalArgumentException.class, () ->
            new ReleaseAllocationCommand(" ", 700L, BigDecimal.ONE, 1L, "释放")
        );

        OutboundCommand outboundWithAlloc = new OutboundCommand(
            "OUT-1", "ISSUE", 20L, "LL-01", 21L, LocalDate.of(2026, 12, 24),
            5L, allocRes.allocationId(), new BigDecimal("30"), 2L, new BigDecimal("30"), null, 1L, "缺口期按原占用领料"
        );
        assertEquals(700L, outboundWithAlloc.allocationId());

        StockMoveResult moveResult = new StockMoveResult(
            901L, 5L, new BigDecimal("100"), new BigDecimal("60"),
            902L, 6L, BigDecimal.ZERO, new BigDecimal("40")
        );
        assertEquals(6L, moveResult.targetBatchId());

        assertThrows(IllegalArgumentException.class, () -> new StockPostingResult(1L, 2L, new BigDecimal("-1"), BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new ReverseLedgerCommand("", 1L, 1L, "冲销"));

        // 期初历史查询强制公司隔离且支持未发码成品（必须带 colorId + sizeId）。
        assertThrows(IllegalArgumentException.class, () ->
            new OpeningHistoryQuery(0L, ItemType.MATERIAL, 200L, null, null, null, null, null)
        );
        assertThrows(IllegalArgumentException.class, () ->
            new OpeningHistoryQuery(1L, ItemType.FINISHED, null, null, 99L, 3L, null, null)
        );
        OpeningHistoryQuery validQuery = new OpeningHistoryQuery(1L, ItemType.FINISHED, null, null, 99L, 3L, 4L, null);
        assertEquals(1L, validQuery.companyId());
    }

    @Test
    void productionTaskSummaryEnforcesDualSourceXorReceivedBoundsAndSuspensionRules() {
        // 全系统交付批次序号采用 0-based（0 表示第 1 批），必须放行 0 并拦截负数。
        TaskSummaryView task = new TaskSummaryView(
            101L, "RW-20261224-001", 201L, 301L, "CUSTOMER_ORDER",
            401L, null, "PO-01", 0, "SEWING", "缝制", "LINE-A",
            501L, 601L, 701L,
            100, 60, 55, 20, 15, "in_progress", SuspensionPolicy.NONE
        );
        assertEquals(0, task.deliveryIndex());
        assertEquals(35, task.transferableQuantity());

        assertThrows(IllegalArgumentException.class, () -> new TaskSummaryView(
            101L, "RW-20261224-001", 201L, 301L, "CUSTOMER_ORDER",
            401L, null, "PO-01", -1, "SEWING", "缝制", "LINE-A",
            501L, 601L, 701L,
            100, 60, 55, 20, 15, "in_progress", SuspensionPolicy.NONE
        ));

        // 客户订单与自主订单必须互斥且恰有一项非空。
        assertThrows(IllegalArgumentException.class, () -> new TaskSummaryView(
            102L, "RW-002", 201L, 301L, "CUSTOMER_ORDER",
            401L, 402L, "PO-01", 1, "SEWING", "缝制", "LINE-A",
            501L, 601L, 701L, 100, 10, 10, 0, 0, "in_progress", SuspensionPolicy.NONE
        ));
        assertThrows(IllegalArgumentException.class, () -> new TaskSummaryView(
            103L, "RW-003", 201L, 301L, "CUSTOMER_ORDER",
            null, null, "PO-01", 1, "SEWING", "缝制", "LINE-A",
            501L, 601L, 701L, 100, 10, 10, 0, 0, "in_progress", SuspensionPolicy.NONE
        ));

        // 签收量不得为负或超过已移交量，空白任务号亦须拦截。
        assertThrows(IllegalArgumentException.class, () -> new TaskSummaryView(
            104L, "RW-004", 201L, 301L, "SELF_ORDER",
            null, 402L, null, null, "SEWING", "缝制", "LINE-A",
            501L, 601L, 701L, 100, 60, 55, 20, 25, "in_progress", SuspensionPolicy.NONE
        ));
        assertThrows(IllegalArgumentException.class, () -> new TaskSummaryView(
            105L, " ", 201L, 301L, "SELF_ORDER",
            null, 402L, null, null, "SEWING", "缝制", "LINE-A",
            501L, 601L, 701L, 100, 60, 55, 20, 10, "in_progress", SuspensionPolicy.NONE
        ));

        // 支持 Q40 部分数量暂停及 Q44.1 阻断原因校验。
        EffectiveSuspensionView partialStop = new EffectiveSuspensionView(SuspensionPolicy.FINISH_CURRENT_STAGE, 30, "客户减量待确认");
        assertEquals(30, partialStop.suspendedQuantity());
        assertThrows(IllegalArgumentException.class, () ->
            new EffectiveSuspensionView(SuspensionPolicy.NONE, 10, null)
        );
        assertThrows(IllegalArgumentException.class, () ->
            new EffectiveSuspensionView(SuspensionPolicy.EMERGENCY_STOP, null, " ")
        );
        assertThrows(IllegalArgumentException.class, () ->
            new HandoffCheckResult(false, 0, SuspensionPolicy.FINISH_CURRENT_STAGE, " ")
        );
    }

    @Test
    void cuttingTicketEnforcesMasterIdsPieceListStatusAndImmutableGroupCodes() {
        List<String> mutablePieces = new ArrayList<>(List.of("前片", "后片"));
        BundleTicketView active = new BundleTicketView(
            1L, "PKG00000123", 10L, "SCD-20261224-001", 101L, 201L, "PO-01",
            301L, 401L, "藏青", 501L, 601L, "SHELL", 701L, "BODY", "大身",
            8801L, "ROLL-A", 1, 901L, "L", 1, "B01", 20,
            mutablePieces, BundleTicketStatus.ACTIVE, null
        );
        mutablePieces.add("被篡改裁片");
        assertTrue(active.isReportable());
        assertEquals(List.of("前片", "后片"), active.patternPieceNames());

        // 作废与换码包码不可报工；REPLACED 必须携带非空且不同的替代新包码。
        BundleTicketView replaced = new BundleTicketView(
            2L, "PKG00000124", 10L, "SCD-20261224-001", 101L, 201L, "PO-01",
            301L, 401L, "藏青", 501L, 601L, "SHELL", 701L, "BODY", "大身",
            8801L, "ROLL-A", 1, 901L, "L", 1, "B01", 20,
            List.of("前片"), BundleTicketStatus.REPLACED, "PKG00000199"
        );
        assertFalse(replaced.isReportable());
        assertThrows(IllegalArgumentException.class, () -> new BundleTicketView(
            3L, "PKG00000125", 10L, "SCD-20261224-001", 101L, 201L, "PO-01",
            301L, 401L, "藏青", 501L, 601L, "SHELL", 701L, "BODY", "大身",
            8801L, "ROLL-A", 1, 901L, "L", 1, "B01", 20,
            List.of("前片"), BundleTicketStatus.REPLACED, null
        ));
        // 非 REPLACED 状态（ACTIVE/VOIDED）禁止携带非空替代包码。
        assertThrows(IllegalArgumentException.class, () -> new BundleTicketView(
            4L, "PKG00000126", 10L, "SCD-20261224-001", 101L, 201L, "PO-01",
            301L, 401L, "藏青", 501L, 601L, "SHELL", 701L, "BODY", "大身",
            8801L, "ROLL-A", 1, 901L, "L", 1, "B01", 20,
            List.of("前片"), BundleTicketStatus.ACTIVE, "PKG00000199"
        ));

        // 逻辑部件工序组隔离外部修改并拦截空集合、空白条码或重复条码。
        List<String> mutableCodes = new ArrayList<>(List.of("PKG00000123", "PKG00000124"));
        LogicalGroupProgressView group = new LogicalGroupProgressView(
            8801L, 101L, 301L, 401L, "藏青", 501L, 701L, "BODY", "大身",
            "ROLL-A", 1, 901L, "L", 1, 20, mutableCodes
        );
        mutableCodes.add("PKG99999999");
        assertEquals(List.of("PKG00000123", "PKG00000124"), group.linkedPackageCodes());
        assertThrows(UnsupportedOperationException.class, () -> group.linkedPackageCodes().add("PKG00000125"));
        assertThrows(IllegalArgumentException.class, () -> new LogicalGroupProgressView(
            8801L, 101L, 301L, 401L, "藏青", 501L, 701L, "BODY", "大身",
            "ROLL-A", 1, 901L, "L", 1, 20, List.of("PKG00000123", "PKG00000123")
        ));
        assertThrows(IllegalArgumentException.class, () -> new LogicalGroupProgressView(
            8801L, 101L, 301L, 401L, "藏青", 501L, 701L, "BODY", "大身",
            "ROLL-A", 1, 901L, "L", 1, 20, List.of(" ")
        ));
    }
}
