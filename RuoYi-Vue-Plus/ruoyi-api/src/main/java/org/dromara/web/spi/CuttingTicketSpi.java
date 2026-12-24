/*
 * 文件版本：1.1.0
 * 文件用途：冻结裁剪实物包码与共享逻辑部件工序组的跨模块 SPI 接口契约（置于公共契约模块 ruoyi-api）。
 * 功能目的：隔离裁剪实裁打码实现（T7）与缝制线下扫包码报工（T8）、吊挂包码绑定预留（T9），支撑 Wave 3 并行开发不冲突。
 * 设计思路：遵循《生产流程规划》§15.6/§15.9 实物包码与逻辑部件工序组分层定稿，完整携带款色、稳定主数据 ID、锁定工艺版本、本包裁片清单与作废换码状态。
 * 实现方法：由 T7 在 ruoyi-admin 的 org.dromara.web.cutting.ticket 包提供实现，T8/T9 仅通过本接口解析包码与读取逻辑工序组关联。
 * 关键约束：不同裁片包的本地扎号允许重复，严禁仅凭本地扎号判定配套关系；仅 ACTIVE 状态包码可报工，作废换码保留旧码追溯但禁止重复计进度；同一逻辑工序组内跨实物包报工不得重复累计。
 * 依赖与引用：Docs/规划/系统与流程/生产流程规划.md；Docs/规范/开发规范.md；Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 初始开发人员：lfg
 * 初始开发时间：2026-12-24
 * 当前责任人：lfg
 * 最近修改人员：lfg
 * AI辅助工具：Antigravity
 * 最近修改时间：2026-12-24
 * 修改标记：ZY-T-0006-下沉SPI至ruoyi-api并补齐款色ID、工艺版本、裁片清单与包码状态枚举
 * 最近测试时间：2026-12-24
 * 测试人员：lfg
 * 测试状态：本地 Maven 35 模块构建及 SPI 与生产回归单测通过，详情见任务记录（待独立复审与正式提交）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 */
package org.dromara.web.spi;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 裁剪实物包码与逻辑部件工序组跨模块接口（SPI）。
 * <p>
 * 归属规则：位于公共契约模块 {@code ruoyi-api}；由 T7（实裁、打码与分包）在 {@code ruoyi-admin} 实现；
 * T8（缝制线下包码报工）和 T9（吊挂方案 B 包码绑定预留）通过本契约将扫码所得全局唯一 PKG 包码解析为配套上下文。
 */
public interface CuttingTicketSpi {

    /**
     * 实物裁片包码状态（依据《生产流程规划》§15.9 作废换码与旧码不回收规则）。
     */
    enum BundleTicketStatus {
        /** 有效在用包码，允许扫码报工与绑定。 */
        ACTIVE,
        /** 已作废包码（保留查询追溯，禁止继续报工）。 */
        VOIDED,
        /** 已换码替代（旧码不回收并保留追溯指向 replacedByPackageCode，禁止继续报工）。 */
        REPLACED
    }

    /**
     * 单个实物裁片包（菲票）的解析视图。
     * {@code packageCode} 为全系统全局唯一条码（如 PKG00000123）；{@code localBundleNo} 仅在裁片包内唯一，不可单独作全局关联键。
     */
    record BundleTicketView(
        long ticketId,
        String packageCode,
        long actualOrderId,
        String actualOrderNo,
        Long taskId,
        Long planId,
        String poNumber,
        long styleId,
        long colorId,
        String colorName,
        Long processVersionId,
        long cutTypeId,
        String cutTypeCode,
        long partId,
        String partCode,
        String partName,
        long logicalGroupId,
        String rollBatchNo,
        int yIndex,
        long sizeId,
        String sizeName,
        int ratioSeq,
        String localBundleNo,
        int pieceCount,
        List<String> patternPieceNames,
        BundleTicketStatus status,
        String replacedByPackageCode
    ) {
        public BundleTicketView {
            requirePositiveId(ticketId, "实物包主键 ticketId 必须为正数");
            requireNonBlank(packageCode, "实物包全局条码 packageCode 不能为空");
            requirePositiveId(actualOrderId, "实裁单主键 actualOrderId 必须为正数");
            requireNonBlank(actualOrderNo, "实裁单号不能为空");
            requireOptionalPositiveId(taskId, "生产任务 taskId 必须为正数");
            requireOptionalPositiveId(planId, "投产计划 planId 必须为正数");
            requirePositiveId(styleId, "款式 styleId 必须为正数");
            requirePositiveId(colorId, "颜色 colorId 必须为正数");
            requireNonBlank(colorName, "颜色名称不能为空");
            requireOptionalPositiveId(processVersionId, "工艺路线版本 processVersionId 必须为正数");
            requirePositiveId(cutTypeId, "裁剪类型主键 cutTypeId 必须为正数");
            requireNonBlank(cutTypeCode, "裁剪类型编码不能为空");
            requirePositiveId(partId, "部件主键 partId 必须为正数");
            requireNonBlank(partCode, "部件编码不能为空");
            requireNonBlank(partName, "部件名称不能为空");
            requirePositiveId(logicalGroupId, "逻辑工序组 logicalGroupId 必须为正数");
            requirePositiveId(sizeId, "尺码主键 sizeId 必须为正数");
            requireNonBlank(sizeName, "尺码名称不能为空");
            requireNonBlank(localBundleNo, "裁片包内扎号不能为空");
            Objects.requireNonNull(status, "实物包状态不能为空");
            // 卷层位置 Y 序、尺码配比位序与单包件数必须为正整数，用于固定扎号矩阵与配套定位。
            if (yIndex <= 0 || ratioSeq <= 0 || pieceCount <= 0) {
                throw new IllegalArgumentException("卷层 Y 序、尺码配比位序及件数必须为正整数");
            }
            // 本包携带的裁片清单不能为空，且不得包含空白项，防止下游核验缺失实裁部件明细。
            patternPieceNames = immutableNonBlankList(patternPieceNames, "本包裁片清单 patternPieceNames", false);
            if (status == BundleTicketStatus.REPLACED) {
                requireNonBlank(replacedByPackageCode, "已换码包码必须指向替代新包码 replacedByPackageCode");
                if (packageCode.equals(replacedByPackageCode)) {
                    throw new IllegalArgumentException("替代新包码不能与原包码相同");
                }
            } else if (replacedByPackageCode != null) {
                throw new IllegalArgumentException("仅 REPLACED 状态包码允许填写替代新包码 replacedByPackageCode");
            }
        }

        /** 判断本实物包码当前是否允许参与报工或吊挂绑定（仅 ACTIVE 放行）。 */
        public boolean isReportable() {
            return status == BundleTicketStatus.ACTIVE;
        }
    }

    /**
     * 同一具体配套位置（生产任务 + 款色 + 工艺版本 + 部件 + 卷层 Y 序 + 尺码 + 配比位序）的共享逻辑部件工序组。
     * 下属多个不同裁片实物包码映射到同一 logicalGroupId，扫码任意一包均共享本组工序进度以防重复报工。
     */
    record LogicalGroupProgressView(
        long logicalGroupId,
        Long taskId,
        long styleId,
        long colorId,
        String colorName,
        Long processVersionId,
        long partId,
        String partCode,
        String partName,
        String rollBatchNo,
        int yIndex,
        long sizeId,
        String sizeName,
        int ratioSeq,
        int pieceCount,
        List<String> linkedPackageCodes
    ) {
        public LogicalGroupProgressView {
            requirePositiveId(logicalGroupId, "逻辑工序组 logicalGroupId 必须为正数");
            requireOptionalPositiveId(taskId, "生产任务 taskId 必须为正数");
            requirePositiveId(styleId, "款式 styleId 必须为正数");
            requirePositiveId(colorId, "颜色 colorId 必须为正数");
            requireNonBlank(colorName, "颜色名称不能为空");
            requireOptionalPositiveId(processVersionId, "工艺路线版本 processVersionId 必须为正数");
            requirePositiveId(partId, "部件主键 partId 必须为正数");
            requireNonBlank(partCode, "部件编码不能为空");
            requireNonBlank(partName, "部件名称不能为空");
            requirePositiveId(sizeId, "尺码主键 sizeId 必须为正数");
            requireNonBlank(sizeName, "尺码名称不能为空");
            if (yIndex <= 0 || ratioSeq <= 0 || pieceCount <= 0) {
                throw new IllegalArgumentException("逻辑工序组的 Y 序、配比位序及件数必须为正整数");
            }
            // 关联实物包码集合不能为空、不得含空白或重复条码，并防御性拷贝为不可变集合。
            linkedPackageCodes = immutableNonBlankList(linkedPackageCodes, "关联实物包码集合 linkedPackageCodes", true);
        }
    }

    /** 按全局唯一实物包码（PKG...）解析裁片包及所属逻辑部件工序组。 */
    Optional<BundleTicketView> resolveByPackageCode(String packageCode);

    /** 按逻辑部件工序组主键查询该配套件下全部关联的实物包码。 */
    Optional<LogicalGroupProgressView> findLogicalGroup(long logicalGroupId);

    /** 查询指定实裁单生成的全部实物裁片包清单。 */
    List<BundleTicketView> listTicketsByActualOrder(long actualOrderId);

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

    private static List<String> immutableNonBlankList(List<String> source, String label, boolean unique) {
        if (source == null || source.isEmpty()) {
            throw new IllegalArgumentException(label + "不能为空集合");
        }
        List<String> copy = List.copyOf(source);
        Set<String> seen = unique ? new HashSet<>() : null;
        for (String item : copy) {
            if (item == null || item.isBlank()) {
                throw new IllegalArgumentException(label + "不得包含空白元素");
            }
            if (seen != null && !seen.add(item)) {
                throw new IllegalArgumentException(label + "不得包含重复元素：" + item);
            }
        }
        return copy;
    }
}
