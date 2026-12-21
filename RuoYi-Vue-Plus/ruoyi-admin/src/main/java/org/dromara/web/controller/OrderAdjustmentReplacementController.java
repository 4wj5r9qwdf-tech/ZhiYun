/*
 * 文件版本：1.0.0
 * 文件用途：提供审核岗显式关联订单调整替代单的 HTTP 入口。
 * 功能目的：在原单与下游数据权限有效时按单号绑定替代业务单据。
 * 设计思路：服务同时核对旧关联版本、状态及目标范围，重复请求可原样重试。
 * 实现方法：输入当前目标字符串主键与替代单号，回传最新目标和真实任务状态。
 * 关键约束：只使用明确提交的替代单号，禁止隐式匹配原单的其他下游。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/OrderAdjustmentReplacement.java；sql/公共订单调整替代单_20261221.sql。
 * 初始开发人员：JY
 * 初始开发时间：2026-12-21
 * 当前责任人：JY
 * 最近修改人员：JY
 * 最近修改时间：2026-12-21
 * 修改标记：公共订单调整，增加显式替代关联接口。
 * AI辅助工具：Codex
 * 最近测试时间：待验证
 * 测试人员：JY
 * 测试状态：待复测。
 * 测试范围与记录位置：OrderAdjustmentReplacementTest。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.web.service.OrderAdjustmentReplacement;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/order/order-adjustments")
public class OrderAdjustmentReplacementController {
    private final OrderAdjustmentReplacement replacements;

    /** 原单、旧目标和替代单均另行检查可见范围。只有已生效并精确核对的新单会使任务办结。 */
    @PostMapping("/tasks/{taskId}/replacement")
    @SaCheckPermission({"order:order-adjustment:list", "order:order-adjustment:handle", "order:order-adjustment:approve"})
    @Log(title = "关联订单调整替代单", businessType = BusinessType.UPDATE, isSaveRequestData = false, isSaveResponseData = false)
    public R<OrderAdjustmentReplacement.Result> bind(@PathVariable long taskId, @RequestBody OrderAdjustmentReplacement.Request request) {
        return R.ok(replacements.bind(taskId,request));
    }
}
