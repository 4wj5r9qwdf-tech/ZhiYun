/*
 * 文件版本：1.1.0
 * 文件用途：冻结生产与仓储模块间的统一库存总账跨模块 SPI 接口契约（置于公共契约模块 ruoyi-api）。
 * 功能目的：在 Wave 1~4 多人并行开发期间，隔离库存内核实现（T1/T4）与跨模块调用方（ruoyi-admin、ruoyi-job、ruoyi-workflow、ruoyi-ai 等），禁止下游直接操作库存表。
 * 设计思路：采用不可变 record 命令与返回值对象、强类型枚举及十进制 BigDecimal 精确数量，强制校验幂等键、正主键、货权归属、质量状态与双侧移库结果。
 * 实现方法：由 T1/T4 在 ruoyi-admin 的 org.dromara.web.inventory 包提供 Spring Bean 实现，下游业务统一通过本契约执行入库、出库、移库、冲销、占用与余额查询。
 * 关键约束：所有数量与价格参考一律使用 BigDecimal；仅 QUALIFIED 且非 PENDING 货权且未盘点冻结的库存计入可用量；库存流水只追加，冲销必须生成反向流水；无价入库按 PriceStatus 显式记录（Q81）。
 * 依赖与引用：Docs/规划/系统与流程/研发与仓储开发实施计划.md；Docs/规划/专项功能/自产与订单协同/06-质检与成品仓储.md；Docs/规划/专项功能/自产与订单协同/08-成本核算与经营分析.md；Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 初始开发人员：lfg
 * 初始开发时间：2026-12-24
 * 当前责任人：lfg
 * 最近修改人员：lfg
 * AI辅助工具：Antigravity
 * 最近修改时间：2026-12-24
 * 修改标记：ZY-T-0006-下沉SPI至ruoyi-api并补齐占用闭环、双侧移库、可用量守卫与规格校验
 * 最近测试时间：2026-12-24
 * 测试人员：lfg
 * 测试状态：本地 Maven 35 模块构建及 SPI 与生产回归单测通过，详情见任务记录（待独立复审与正式提交）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 */
package org.dromara.web.spi;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * 统一库存总账跨模块服务接口（SPI）。
 * <p>
 * 归属规则：位于公共契约模块 {@code ruoyi-api}，供 {@code ruoyi-admin} 及后续 {@code ruoyi-job}/{@code ruoyi-workflow}/{@code ruoyi-ai} 共同引用；
 * 仅由库存赛道（T1/T4）实现并写入 {@code inv_stock_batch} 与 {@code inv_stock_ledger}；
 * 裁剪（T5）、外协（T6）、后整次品仓（T10）、成品入库与发运（T11）均须通过本契约过账，严禁绕过库存内核直接更新库存表。
 */
public interface InventoryStockSpi {

    /** 统一库存账承载的物品大类（物料、合格成品、次品共用同一库存模型）。 */
    enum ItemType {
        MATERIAL,
        FINISHED,
        DEFECTIVE
    }

    /** 库存来源类型（区分客供、自采、自产成品及上线前期初）。 */
    enum SupplyType {
        CUSTOMER,
        PURCHASE,
        SELF_PROD,
        OPENING
    }

    /** 货权归属状态（客户超产货权未确认时标记 PENDING，禁止自由销售、挪用或参与可用分配）。 */
    enum OwnerType {
        OWN,
        CUSTOMER,
        PENDING
    }

    /** 库存质量状态（仅 QUALIFIED 允许参与可用分配，待检、隔离与次品均不计入可用量）。 */
    enum QualityStatus {
        PENDING_QC,
        QUALIFIED,
        QUARANTINE,
        DEFECTIVE
    }

    /** 物料工序流转状态（与库位分离，支撑松布静置、拉布余料料头追溯）。 */
    enum ProcessStatus {
        RAW,
        RELAXING,
        RELAXED,
        REMNANT
    }

    /** 入库单价确认状态（依据 Q81 无价入库与成本核算暂估定稿）。 */
    enum PriceStatus {
        /** 待定价（尚未获取合同/核价信息） */
        PENDING_PRICE,
        /** 暂估价入账（财务后续按发票差异调整） */
        PROVISIONAL,
        /** 正式已定价 */
        PRICED,
        /** 免费或客供无价来料 */
        FREE,
        /** 已知协议价但发票尚未到达 */
        KNOWN_UNINVOICED
    }

    /**
     * 现存库存批次的唯一核算维度快照。
     * <p>
     * 约束：
     * 1. 客供货权（CUSTOMER）必须显式指定 customerId，避免不同客户资产串账；
     * 2. 物料类必须指定 materialId；
     * 3. 成品/次品必须指定 styleId；未发 SKU 编码时必须同时指定 colorId 与 sizeId，避免同款不同色码混账。
     */
    record StockDimension(
        long companyId,
        long warehouseId,
        Long locationId,
        ItemType itemType,
        Long materialId,
        Long variantId,
        Long colorId,
        Long sizeId,
        Long styleId,
        Long skuId,
        String productionBatchNo,
        String tagVersionSnapshot,
        SupplyType supplyType,
        OwnerType ownerType,
        Long customerId,
        String batchNo,
        String rollNo,
        QualityStatus qualityStatus,
        Long qualityGradeId,
        ProcessStatus processStatus,
        long unitId
    ) {
        public StockDimension {
            requirePositiveId(companyId, "归属公司 companyId 必须为正数");
            requirePositiveId(warehouseId, "仓库 warehouseId 必须为正数");
            requirePositiveId(unitId, "主计量单位 unitId 必须为正数");
            requireOptionalPositiveId(locationId, "库位 locationId 必须为正数");
            requireOptionalPositiveId(materialId, "物料 materialId 必须为正数");
            requireOptionalPositiveId(variantId, "物料变体 variantId 必须为正数");
            requireOptionalPositiveId(colorId, "颜色 colorId 必须为正数");
            requireOptionalPositiveId(sizeId, "尺码 sizeId 必须为正数");
            requireOptionalPositiveId(styleId, "款式 styleId 必须为正数");
            requireOptionalPositiveId(skuId, "成品 skuId 必须为正数");
            requireOptionalPositiveId(customerId, "客户 customerId 必须为正数");
            requireOptionalPositiveId(qualityGradeId, "质量等级 qualityGradeId 必须为正数");
            Objects.requireNonNull(itemType, "物品类型不能为空");
            Objects.requireNonNull(supplyType, "供料来源不能为空");
            Objects.requireNonNull(ownerType, "货权归属不能为空");
            Objects.requireNonNull(qualityStatus, "质量状态不能为空");
            Objects.requireNonNull(processStatus, "工序状态不能为空");
            // 客户货权必须绑定归属客户，防止不同客户来料或超产成品混仓核算。
            if (ownerType == OwnerType.CUSTOMER && customerId == null) {
                throw new IllegalArgumentException("客户货权库存必须指定归属客户 ID");
            }
            // 物料库存必须指向具体物料主档，避免产生无主物料批次。
            if (itemType == ItemType.MATERIAL && materialId == null) {
                throw new IllegalArgumentException("物料类库存必须指定 materialId");
            }
            // 成品或次品必须关联款式档案；未发 SKU 编码时按款+色+码登记，防止不同尺码混账。
            if (itemType != ItemType.MATERIAL) {
                if (styleId == null) {
                    throw new IllegalArgumentException("成品与次品库存必须指定 styleId");
                }
                if (skuId == null && (colorId == null || sizeId == null)) {
                    throw new IllegalArgumentException("未发 SKU 编码的成品或次品库存必须同时指定 colorId 与 sizeId");
                }
            }
        }
    }

    /**
     * 入库过账命令（适用于期初、客供来料、自采收货、余料退库、外协回货、成品入库与次品归仓）。
     */
    record InboundCommand(
        String idempotencyKey,
        String bizType,
        long bizDocId,
        String bizDocNo,
        Long bizItemId,
        LocalDate bizDate,
        StockDimension dimension,
        BigDecimal quantity,
        Long entryUnitId,
        BigDecimal entryQty,
        String conversionSnapshotJson,
        PriceStatus priceStatus,
        BigDecimal unitPriceRef,
        String currencyCode,
        long operatorId,
        String remark
    ) {
        public InboundCommand {
            requireNonBlank(idempotencyKey, "入库幂等键不能为空");
            requireNonBlank(bizType, "业务类型不能为空");
            requirePositiveId(bizDocId, "业务单据主键 bizDocId 必须为正数");
            requireNonBlank(bizDocNo, "业务单号不能为空");
            requireOptionalPositiveId(bizItemId, "业务明细主键 bizItemId 必须为正数");
            Objects.requireNonNull(bizDate, "业务日期不能为空");
            Objects.requireNonNull(dimension, "库存维度不能为空");
            requirePositive(quantity, "入库库存数量必须大于 0");
            requirePairedEntry(entryUnitId, entryQty);
            Objects.requireNonNull(priceStatus, "入库单价状态 priceStatus 不能为空");
            if (unitPriceRef != null) {
                requireNonNegative(unitPriceRef, "参考单价 unitPriceRef 不能为负数");
            }
            requirePositiveId(operatorId, "操作人 operatorId 必须为正数");
        }
    }

    /**
     * 出库过账命令（适用于拉布实耗扣减、外协发料、成品发运出库与报废出库）。
     * 当 allocationId 非空时，表示在同事务内核销对应既有占用并出库，支撑盘亏缺口处理期间已下达任务按原占用正常领料。
     */
    record OutboundCommand(
        String idempotencyKey,
        String bizType,
        long bizDocId,
        String bizDocNo,
        Long bizItemId,
        LocalDate bizDate,
        long batchId,
        Long allocationId,
        BigDecimal quantity,
        Long entryUnitId,
        BigDecimal entryQty,
        String conversionSnapshotJson,
        long operatorId,
        String remark
    ) {
        public OutboundCommand {
            requireNonBlank(idempotencyKey, "出库幂等键不能为空");
            requireNonBlank(bizType, "业务类型不能为空");
            requirePositiveId(bizDocId, "业务单据主键 bizDocId 必须为正数");
            requireNonBlank(bizDocNo, "业务单号不能为空");
            requireOptionalPositiveId(bizItemId, "业务明细主键 bizItemId 必须为正数");
            Objects.requireNonNull(bizDate, "业务日期不能为空");
            requirePositiveId(batchId, "出库批次 batchId 必须为正数");
            requireOptionalPositiveId(allocationId, "核销占用主键 allocationId 必须为正数");
            requirePositive(quantity, "出库数量必须大于 0");
            requirePairedEntry(entryUnitId, entryQty);
            requirePositiveId(operatorId, "操作人 operatorId 必须为正数");
        }
    }

    /**
     * 仓内移库/调拨命令（适用于松布作业点自动移库、裁剪领料整卷转车间可用、料头回仓，不虚增或扣减总账库存）。
     */
    record MoveCommand(
        String idempotencyKey,
        String bizType,
        long bizDocId,
        String bizDocNo,
        Long bizItemId,
        LocalDate bizDate,
        long sourceBatchId,
        long targetWarehouseId,
        Long targetLocationId,
        ProcessStatus targetProcessStatus,
        BigDecimal quantity,
        long operatorId,
        String remark
    ) {
        public MoveCommand {
            requireNonBlank(idempotencyKey, "移库幂等键不能为空");
            requireNonBlank(bizType, "业务类型不能为空");
            requirePositiveId(bizDocId, "业务单据主键 bizDocId 必须为正数");
            requireNonBlank(bizDocNo, "业务单号不能为空");
            requireOptionalPositiveId(bizItemId, "业务明细主键 bizItemId 必须为正数");
            Objects.requireNonNull(bizDate, "业务日期不能为空");
            requirePositiveId(sourceBatchId, "源批次 sourceBatchId 必须为正数");
            requirePositiveId(targetWarehouseId, "目标仓库 targetWarehouseId 必须为正数");
            requireOptionalPositiveId(targetLocationId, "目标库位 targetLocationId 必须为正数");
            Objects.requireNonNull(targetProcessStatus, "目标工序状态不能为空");
            requirePositive(quantity, "移库数量必须大于 0");
            requirePositiveId(operatorId, "操作人 operatorId 必须为正数");
        }
    }

    /** 流水红字冲销命令（原流水只追加不修改，通过唯一幂等键防重复冲销）。 */
    record ReverseLedgerCommand(
        String idempotencyKey,
        long originalLedgerId,
        long operatorId,
        String reason
    ) {
        public ReverseLedgerCommand {
            requireNonBlank(idempotencyKey, "冲销幂等键不能为空");
            requirePositiveId(originalLedgerId, "原流水主键 originalLedgerId 必须为正数");
            requirePositiveId(operatorId, "操作人 operatorId 必须为正数");
            requireNonBlank(reason, "冲销原因不能为空");
        }
    }

    /** 库存占用登记命令（由订单、投产计划或生产任务按批次锁定可用额度）。 */
    record AllocationCommand(
        String idempotencyKey,
        String sourceType,
        long sourceId,
        Long planId,
        Long taskId,
        long batchId,
        BigDecimal quantity,
        long operatorId,
        String remark
    ) {
        public AllocationCommand {
            requireNonBlank(idempotencyKey, "占用幂等键不能为空");
            requireNonBlank(sourceType, "占用来源类型不能为空");
            requirePositiveId(sourceId, "占用来源主键 sourceId 必须为正数");
            requireOptionalPositiveId(planId, "投产计划 planId 必须为正数");
            requireOptionalPositiveId(taskId, "生产任务 taskId 必须为正数");
            requirePositiveId(batchId, "库存批次 batchId 必须为正数");
            requirePositive(quantity, "占用数量必须大于 0");
            requirePositiveId(operatorId, "操作人 operatorId 必须为正数");
        }
    }

    /** 库存占用登记结果（返回持久化后的 allocationId，供后续领料核销或释放闭环调用）。 */
    record AllocationResult(
        long allocationId,
        long batchId,
        BigDecimal reservedQty
    ) {
        public AllocationResult {
            requirePositiveId(allocationId, "占用主键 allocationId 必须为正数");
            requirePositiveId(batchId, "库存批次 batchId 必须为正数");
            requirePositive(reservedQty, "已登记占用数量必须大于 0");
        }
    }

    /** 释放库存占用命令（带幂等键，防止审批重放或网络重试造成重复释放超分配）。 */
    record ReleaseAllocationCommand(
        String idempotencyKey,
        long allocationId,
        BigDecimal releaseQty,
        long operatorId,
        String reason
    ) {
        public ReleaseAllocationCommand {
            requireNonBlank(idempotencyKey, "释放占用幂等键不能为空");
            requirePositiveId(allocationId, "占用主键 allocationId 必须为正数");
            requirePositive(releaseQty, "释放数量必须大于 0");
            requirePositiveId(operatorId, "操作人 operatorId 必须为正数");
            requireNonBlank(reason, "释放原因不能为空");
        }
    }

    /** 单侧过账结果（返回新生成的只追加流水主键及批次前后数量快照）。 */
    record StockPostingResult(
        long ledgerId,
        long batchId,
        BigDecimal beforeQty,
        BigDecimal afterQty
    ) {
        public StockPostingResult {
            requirePositiveId(ledgerId, "流水主键 ledgerId 必须为正数");
            requirePositiveId(batchId, "库存批次 batchId 必须为正数");
            requireNonNegative(beforeQty, "变动前数量不能为负数");
            requireNonNegative(afterQty, "变动后数量不能为负数");
        }
    }

    /** 双侧移库/调拨结果（同时返回源批次扣减流水与目标批次增加流水及目标批次 ID，便于松布/拉布继续作业）。 */
    record StockMoveResult(
        long outLedgerId,
        long sourceBatchId,
        BigDecimal sourceBeforeQty,
        BigDecimal sourceAfterQty,
        long inLedgerId,
        long targetBatchId,
        BigDecimal targetBeforeQty,
        BigDecimal targetAfterQty
    ) {
        public StockMoveResult {
            requirePositiveId(outLedgerId, "源批次出库流水 outLedgerId 必须为正数");
            requirePositiveId(sourceBatchId, "源批次 sourceBatchId 必须为正数");
            requireNonNegative(sourceBeforeQty, "源批次变动前数量不能为负数");
            requireNonNegative(sourceAfterQty, "源批次变动后数量不能为负数");
            requirePositiveId(inLedgerId, "目标批次入库流水 inLedgerId 必须为正数");
            requirePositiveId(targetBatchId, "目标批次 targetBatchId 必须为正数");
            requireNonNegative(targetBeforeQty, "目标批次变动前数量不能为负数");
            requireNonNegative(targetAfterQty, "目标批次变动后数量不能为负数");
        }
    }

    /**
     * 非期初业务流水历史查询条件（带归属公司隔离与未发码成品款色码支持）。
     */
    record OpeningHistoryQuery(
        long companyId,
        ItemType itemType,
        Long materialId,
        Long variantId,
        Long styleId,
        Long colorId,
        Long sizeId,
        Long skuId
    ) {
        public OpeningHistoryQuery {
            requirePositiveId(companyId, "归属公司 companyId 必须为正数");
            Objects.requireNonNull(itemType, "物品类型不能为空");
            requireOptionalPositiveId(materialId, "物料 materialId 必须为正数");
            requireOptionalPositiveId(variantId, "物料变体 variantId 必须为正数");
            requireOptionalPositiveId(styleId, "款式 styleId 必须为正数");
            requireOptionalPositiveId(colorId, "颜色 colorId 必须为正数");
            requireOptionalPositiveId(sizeId, "尺码 sizeId 必须为正数");
            requireOptionalPositiveId(skuId, "成品 skuId 必须为正数");
            if (itemType == ItemType.MATERIAL && materialId == null) {
                throw new IllegalArgumentException("查询物料期初历史必须指定 materialId");
            }
            if (itemType != ItemType.MATERIAL) {
                if (styleId == null) {
                    throw new IllegalArgumentException("查询成品或次品期初历史必须指定 styleId");
                }
                if (skuId == null && (colorId == null || sizeId == null)) {
                    throw new IllegalArgumentException("未发 SKU 编码的成品或次品期初历史查询必须同时指定 colorId 与 sizeId");
                }
            }
        }
    }

    /**
     * 库存批次余额视图。
     * <p>
     * 可用量公式：仅当 {@code !stocktakeLocked && qualityStatus == QUALIFIED && ownerType != PENDING} 时，
     * 返回 {@code GREATEST(0, onHandQty - allocatedQty - pendingLossQty)}，否则恒为 0；
     * 占用缺口公式：{@code GREATEST(0, allocatedQty + pendingLossQty - onHandQty)}。
     */
    record StockBalanceView(
        long batchId,
        StockDimension dimension,
        BigDecimal onHandQty,
        BigDecimal allocatedQty,
        BigDecimal pendingLossQty,
        boolean stocktakeLocked
    ) {
        public StockBalanceView {
            requirePositiveId(batchId, "库存批次 batchId 必须为正数");
            Objects.requireNonNull(dimension, "库存维度不能为空");
            requireNonNegative(onHandQty, "账面现存量不能为负数");
            requireNonNegative(allocatedQty, "已占用量不能为负数");
            requireNonNegative(pendingLossQty, "待审盘亏预占量不能为负数");
        }

        /** 计算当前可供新增业务分配的数量；待检、隔离、次品、未定货权或盘点冻结时一律返回 0。 */
        public BigDecimal availableQty() {
            if (stocktakeLocked
                || dimension.qualityStatus() != QualityStatus.QUALIFIED
                || dimension.ownerType() == OwnerType.PENDING) {
                return BigDecimal.ZERO;
            }
            BigDecimal net = onHandQty.subtract(allocatedQty).subtract(pendingLossQty);
            return net.signum() > 0 ? net : BigDecimal.ZERO;
        }

        /** 计算盘亏或异常导致的占用缺口量（可供量低于未履行占用与待审盘亏之和时的差额）。 */
        public BigDecimal allocationGapQty() {
            BigDecimal deficit = allocatedQty.add(pendingLossQty).subtract(onHandQty);
            return deficit.signum() > 0 ? deficit : BigDecimal.ZERO;
        }
    }

    /** 执行入库过账（校验仓库最小定位深度、幂等键与货权约束，生成只追加流水）。 */
    StockPostingResult postInbound(InboundCommand command);

    /** 执行出库过账（加批次行锁校验可用或指定占用余额，严禁扣成负库存）。 */
    StockPostingResult postOutbound(OutboundCommand command);

    /** 执行移库或工序状态迁移（返回源批次扣减流水与目标批次增加流水的双侧结果）。 */
    StockMoveResult postMove(MoveCommand command);

    /** 通过生成反向红字流水冲销原流水，原流水永不物理修改或删除。 */
    StockPostingResult reverseLedger(ReverseLedgerCommand command);

    /** 登记库存批次占用额度，返回占用主键以便后续领料核销或释放。 */
    AllocationResult reserveAllocation(AllocationCommand command);

    /** 按幂等键释放未领用的库存批次占用额度。 */
    void releaseAllocation(ReleaseAllocationCommand command);

    /** 按批次主键查询现存余额、盘点冻结状态与占用缺口。 */
    Optional<StockBalanceView> findBatch(long batchId);

    /**
     * 按归属公司检查指定物品（含未发 SKU 编码成品）是否已发生过任何非期初业务流水。
     * 按《研发与仓储开发实施计划》规则，返回 true 时即使当前库存为 0 也禁止再录期初库存，必须走盘点。
     */
    boolean hasNonOpeningHistory(OpeningHistoryQuery query);

    private static void requireNonBlank(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(message);
        }
    }

    private static void requirePositiveId(long value, String message) {
        if (value <= 0L) {
            throw new IllegalArgumentException(message);
        }
    }

    private static void requireOptionalPositiveId(Long value, String message) {
        if (value != null && value <= 0L) {
            throw new IllegalArgumentException(message);
        }
    }

    private static void requirePositive(BigDecimal value, String message) {
        if (value == null || value.signum() <= 0) {
            throw new IllegalArgumentException(message);
        }
    }

    private static void requireNonNegative(BigDecimal value, String message) {
        if (value == null || value.signum() < 0) {
            throw new IllegalArgumentException(message);
        }
    }

    private static void requirePairedEntry(Long entryUnitId, BigDecimal entryQty) {
        // 辅助录入单位与录入数量必须成对提供或同时留空，防止单据保存半套换算信息。
        if ((entryUnitId == null) != (entryQty == null)) {
            throw new IllegalArgumentException("辅助录入单位 entryUnitId 与录入数量 entryQty 必须同时提供或同时为空");
        }
        if (entryUnitId != null) {
            requirePositiveId(entryUnitId, "辅助录入单位 entryUnitId 必须为正数");
            requirePositive(entryQty, "辅助录入数量 entryQty 必须大于 0");
        }
    }
}
