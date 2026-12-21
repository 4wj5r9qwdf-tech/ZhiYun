/*
 * 文件版本：1.0.0
 * 文件用途：提供订单调整下游处理任务的人员交接接口。
 * 功能目的：由有权指派的人确认接手人、维护有效登记并查询交接状态。
 * 设计思路：沿用调整任务的授权方式，并以已有任务派生交接业务对象。
 * 实现方法：通过查询、登记、撤销调用交接服务，统一响应结构并记录写操作。
 * 关键约束：不接受客户端指定交接范围或前任；撤销不更改现有任务责任人。
 * 依赖与引用：OrderAdjustmentHandover、OrderAdjustmentController、sql/订单调整任务人员交接_20261221.sql。
 * 初始开发人员：JY；初始开发时间：2026-12-21。
 * 当前责任人：JY；最近修改人员：JY；最近修改时间：2026-12-21。
 * AI辅助工具：Codex。
 * 修改标记：ZY-ERP-20261221-公共订单调整人员交接。
 * 最近测试时间：待测；测试人员：JY；测试状态：待复测。
 * 测试范围与记录位置：OrderAdjustmentHandoverTest 及公共订单调整交付记录。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.web.service.OrderAdjustmentHandover;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/order/order-adjustments/tasks/{taskId}/handover")
@SaCheckPermission({"order:order-adjustment:list", "order:order-adjustment:approve", "order:order-adjustment:handle"})
public class OrderAdjustmentHandoverController {
    private final OrderAdjustmentHandover handovers;

    /** 查询同源同目标的有效交接，已结案的任务仍可作为撤销入口。 */
    @GetMapping
    public R<OrderAdjustmentHandover.View> read(@PathVariable long taskId) {
        return R.ok(handovers.read(taskId));
    }

    /** 从待办任务登记交接并指派，旧责任人不匹配时提示刷新，原样重试返回原登记。 */
    @PostMapping
    @Log(title = "登记订单调整任务交接", businessType = BusinessType.INSERT, isSaveRequestData = false, isSaveResponseData = false)
    public R<OrderAdjustmentHandover.View> register(@PathVariable long taskId,
                                                    @RequestBody OrderAdjustmentHandover.Registration input) {
        return R.ok(handovers.register(taskId, input));
    }

    /** 撤销时核对当前登记编号，仅使以后的自动派发停止采用该关系。 */
    @DeleteMapping
    @Log(title = "撤销订单调整任务交接", businessType = BusinessType.UPDATE, isSaveRequestData = false, isSaveResponseData = false)
    public R<Void> revoke(@PathVariable long taskId, @RequestParam long handoverId) {
        handovers.revoke(taskId, handoverId);
        return R.ok();
    }
}
