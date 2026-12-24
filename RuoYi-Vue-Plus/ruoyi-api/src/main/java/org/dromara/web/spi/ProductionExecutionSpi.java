/*
 * 文件版本：1.1.0
 * 文件用途：冻结生产任务执行状态、分批交接与停复产收尾控制的跨模块 SPI 接口契约（置于公共契约模块 ruoyi-api）。
 * 功能目的：隔离任务引擎改造（T2）与缝制质量/报工/外协/后整/工作台/调度模块（T3/T6/T8/T10/T12），防止多个任务并发修改 ProductionTaskService.java。
 * 设计思路：向外部赛道暴露只读任务摘要、工段交接放行校验及含部分暂停量的有效暂停策略，将任务行锁与状态机变更收口在 T2 归属包内。
 * 实现方法：由 T2 在 ruoyi-admin 的 org.dromara.web.production.taskflow 包提供实现（并收口既有 controller.ProductionTaskService 跨包可见性），其他赛道仅通过本契约访问。
 * 关键约束：严格校验双来源订单互斥（orderId/selfOrderId 恰有一项非空）、0 <= 签收 <= 移交 <= 合格 <= 报工 <= 下达；按 Q40/Q44.1 区分部分数量暂停、本工段收尾与紧急停产。
 * 依赖与引用：Docs/规划/系统与流程/生产流程规划.md；Docs/规划/专项功能/自产与订单协同/04-投产与生产协同.md；Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 初始开发人员：lfg
 * 初始开发时间：2026-12-24
 * 当前责任人：lfg
 * 最近修改人员：lfg
 * AI辅助工具：Antigravity
 * 最近修改时间：2026-12-24
 * 修改标记：ZY-T-0006-下沉SPI至ruoyi-api并补齐签收上限、双来源互斥与部分暂停契约
 * 最近测试时间：2026-12-24
 * 测试人员：lfg
 * 测试状态：本地 Maven 35 模块构建及 SPI 与生产回归单测通过，详情见任务记录（待独立复审与正式提交）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 */
package org.dromara.web.spi;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 生产任务执行与停复产控制跨模块接口（SPI）。
 * <p>
 * 归属规则：位于公共契约模块 {@code ruoyi-api}；由 T2（任务引擎重构与停复产）在 {@code ruoyi-admin} 实现；
 * T3（缝制巡检/首件）、T6（外协）、T8（缝制报工）、T10（后整）及 T12（工作台聚合）只通过本契约读取任务范围与校验暂停策略。
 */
public interface ProductionExecutionSpi {

    /**
     * 工段暂停控制策略（依据自产与订单协同第 44.1 题定稿）。
     */
    enum SuspensionPolicy {
        /** 未暂停，正常接收、作业并允许向下一工段移交。 */
        NONE,
        /** 常规暂停：停止新增接收，允许本工段收尾已接收工作，但禁止继续向下一工段流转（须转暂存）。 */
        FINISH_CURRENT_STAGE,
        /** 紧急停产（安全或严重质量异常）：覆盖常规收尾，立即停止现场作业与移交。 */
        EMERGENCY_STOP
    }

    /**
     * 当前生效的停复产指令结果（支持 Q40 部分数量暂停与 Q44.1 收尾策略优先级合并）。
     * 当 {@code suspendedQuantity == null} 且策略非 {@code NONE} 时表示该范围内全量暂停。
     */
    record EffectiveSuspensionView(
        SuspensionPolicy policy,
        Integer suspendedQuantity,
        String reason
    ) {
        public EffectiveSuspensionView {
            Objects.requireNonNull(policy, "暂停策略不能为空");
            if (suspendedQuantity != null && suspendedQuantity <= 0) {
                throw new IllegalArgumentException("部分暂停数量 suspendedQuantity 必须为正整数");
            }
            if (policy == SuspensionPolicy.NONE && suspendedQuantity != null) {
                throw new IllegalArgumentException("未暂停状态下不得指定部分暂停数量");
            }
            if (policy != SuspensionPolicy.NONE && (reason == null || reason.isBlank())) {
                throw new IllegalArgumentException("生效暂停状态下必须提供明确的暂停原因");
            }
        }

        /** 无暂停时的标准空结果。 */
        public static EffectiveSuspensionView none() {
            return new EffectiveSuspensionView(SuspensionPolicy.NONE, null, null);
        }
    }

    /** 生产任务只读摘要（聚合来源订单、工段、班组、锁定工艺版本与实绩进度）。 */
    record TaskSummaryView(
        long taskId,
        String taskNo,
        long planId,
        long scheduleId,
        String sourceType,
        Long orderId,
        Long selfOrderId,
        String poNumber,
        Integer deliveryIndex,
        String stageKey,
        String stageName,
        String lineKey,
        long workshopId,
        long groupId,
        Long processVersionId,
        int quantity,
        int reportedQuantity,
        int qualifiedQuantity,
        int transferredQuantity,
        int receivedQuantity,
        String status,
        SuspensionPolicy suspensionPolicy
    ) {
        public TaskSummaryView {
            requirePositiveId(taskId, "任务主键 taskId 必须为正数");
            requireNonBlank(taskNo, "任务单号不能为空");
            requirePositiveId(planId, "投产计划 planId 必须为正数");
            requirePositiveId(scheduleId, "排期 scheduleId 必须为正数");
            requireNonBlank(sourceType, "来源订单类型不能为空");
            requireOptionalPositiveId(orderId, "客户订单 orderId 必须为正数");
            requireOptionalPositiveId(selfOrderId, "自主订单 selfOrderId 必须为正数");
            // 对齐数据库约束 num_nonnulls(order_id, self_order_id) = 1，双来源订单必须且仅能指定其一。
            if ((orderId == null) == (selfOrderId == null)) {
                throw new IllegalArgumentException("任务来源必须且仅能指定客户订单 orderId 或自主订单 selfOrderId 之一");
            }
            // 交付批次序号全系统采用 0-based（0 表示第 1 批），仅拦截负数。
            if (deliveryIndex != null && deliveryIndex < 0) {
                throw new IllegalArgumentException("交付批次序号 deliveryIndex 不能为负数（0 表示第 1 批）");
            }
            requireNonBlank(stageKey, "工段标识不能为空");
            requireNonBlank(lineKey, "规格行键不能为空");
            requirePositiveId(workshopId, "车间 workshopId 必须为正数");
            requirePositiveId(groupId, "班组 groupId 必须为正数");
            requireOptionalPositiveId(processVersionId, "工艺版本 processVersionId 必须为正数");
            requireNonBlank(status, "任务状态不能为空");
            Objects.requireNonNull(suspensionPolicy, "暂停策略不能为空");
            // 维护既有任务数量不变式：0 <= 签收 <= 移交 <= 合格 <= 报工 <= 下达。
            if (quantity <= 0 || reportedQuantity < 0 || reportedQuantity > quantity
                || qualifiedQuantity < 0 || qualifiedQuantity > reportedQuantity) {
                throw new IllegalArgumentException("任务数量快照违反业务边界：0 <= 合格 <= 报工 <= 下达");
            }
            if (transferredQuantity < 0 || transferredQuantity > qualifiedQuantity) {
                throw new IllegalArgumentException("已移交数量不能超过已确认合格数量");
            }
            if (receivedQuantity < 0 || receivedQuantity > transferredQuantity) {
                throw new IllegalArgumentException("下道已签收数量必须在 0 与已移交数量之间");
            }
        }

        /** 计算当前尚未移交的合格余量，支持在产期间分批移交校验。 */
        public int transferableQuantity() {
            return Math.max(0, qualifiedQuantity - transferredQuantity);
        }
    }

    /** 工段移交放行检查结果（综合校验剩余合格量与 Q44.1 暂停收尾限制）。 */
    record HandoffCheckResult(
        boolean allowed,
        int maxTransferableQuantity,
        SuspensionPolicy suspensionPolicy,
        String blockReason
    ) {
        public HandoffCheckResult {
            Objects.requireNonNull(suspensionPolicy, "暂停策略不能为空");
            if (maxTransferableQuantity < 0) {
                throw new IllegalArgumentException("可移交上限不能为负数");
            }
            if (!allowed && (blockReason == null || blockReason.isBlank())) {
                throw new IllegalArgumentException("拦截移交时必须提供明确的业务阻断原因");
            }
        }
    }

    /** 按主键查询生产任务只读摘要。 */
    Optional<TaskSummaryView> findTask(long taskId);

    /** 查询某投产计划下的全部有效生产任务摘要。 */
    List<TaskSummaryView> listTasksByPlan(long planId);

    /** 校验指定任务是否允许向下道移交 requestQuantity 件（检查在产合格余额及工段暂停禁流转规则）。 */
    HandoffCheckResult checkStageHandoff(long taskId, int requestQuantity);

    /** 查询指定投产明细与工段当前生效的最高优先级暂停策略（本次指令 > 工段设置 > 公共默认），含部分数量暂停信息。 */
    EffectiveSuspensionView getEffectiveSuspension(
        long planId,
        String poNumber,
        Integer deliveryIndex,
        String stageKey,
        String lineKey
    );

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
}
