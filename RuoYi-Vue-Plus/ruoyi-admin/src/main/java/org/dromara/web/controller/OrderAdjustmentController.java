/*
 * 文件版本：1.1.0
 * 文件用途：提供客户订单与自主订单共用的订单调整 HTTP 接口。
 * 功能目的：按原单预览、建单、提交和审核调整，并跟踪实际下游处置。
 * 设计思路：端点分配业务权限，服务独立检查原单数据权限、修订与审批状态。
 * 实现方法：响应沿用 R，列表分页按织云约定，批量写入按项返回处理结果。
 * 关键约束：流程待办使用既有审批中心，直接审核入口仅处理未绑定流程的单据。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/OrderAdjustmentService.java；Docs/规划/专项功能/自产与订单协同/03-订单与生产需求管理.md
 * 初始开发人员：JY
 * 初始开发时间：2026-12-19
 * 当前责任人：JY
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-公共订单调整，第103题增加任务最小办理人候选接口。
 * 最近测试时间：2026-12-19
 * 测试人员：JY（Codex 辅助）
 * 测试状态：本地隔离数据库和服务回归通过。
 * 测试范围与记录位置：OrderAdjustmentContractTest。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.web.service.OrderAdjustmentCandidates;
import org.dromara.web.service.OrderAdjustmentService;
import org.dromara.web.service.OrderAdjustmentService.BatchAction;
import org.dromara.web.service.OrderAdjustmentService.BatchInput;
import org.dromara.web.service.OrderAdjustmentService.Decision;
import org.dromara.web.service.OrderAdjustmentService.DraftInput;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequiredArgsConstructor
@RequestMapping("/order/order-adjustments")
@SaCheckPermission("order:order-adjustment:list")
public class OrderAdjustmentController {
    private final OrderAdjustmentService adjustments;
    private final OrderAdjustmentCandidates candidates;

    public record Revision(Integer revision) {}
    public record Assignment(Long ownerId, Long previousOwnerId) {}
    public record Resolution(String mode, String reason) {}
    public record VoidDraft(Integer revision, String reason) {}

    @GetMapping("/list")
    public R<Map<String,Object>> list(@RequestParam(required = false) String sourceType,
                                     @RequestParam(required = false) Long orderId,
                                     @RequestParam(required = false) String batchNo,
                                     @RequestParam(required = false) String status,
                                     @RequestParam(defaultValue = "1") int pageNum,
                                     @RequestParam(defaultValue = "20") int pageSize) {
        return R.ok(adjustments.list(sourceType, orderId, batchNo, status, pageNum, pageSize));
    }

    @GetMapping("/sources")
    public R<Map<String,Object>> sources(@RequestParam String sourceType, @RequestParam(defaultValue = "") String keyword,
                                        @RequestParam(defaultValue = "1") int pageNum, @RequestParam(defaultValue = "20") int pageSize) {
        return R.ok(adjustments.sources(sourceType, keyword, pageNum, pageSize));
    }

    @GetMapping("/source")
    public R<Map<String,Object>> source(@RequestParam String sourceType, @RequestParam long orderId) {
        return R.ok(adjustments.source(sourceType, orderId));
    }

    @GetMapping("/{id}")
    public R<Map<String,Object>> detail(@PathVariable long id) {
        return R.ok(adjustments.detail(id));
    }

    /** 预览只读，按来源版本定位现行值和实际影响。 / Preview current values and impacts for the submitted source revision. */
    @PostMapping("/preview")
    @SaCheckPermission(value = {"order:order-adjustment:add", "order:order-adjustment:edit"}, mode = SaMode.OR)
    public R<Map<String,Object>> preview(@RequestBody DraftInput input) {
        return R.ok(adjustments.preview(input));
    }

    /** 调用方生成请求标识并可原样重试；每张原订单独立建单。 */
    @PostMapping("/batch")
    @SaCheckPermission("order:order-adjustment:add")
    @Log(title = "建立订单调整批次", businessType = BusinessType.INSERT, isSaveRequestData = false, isSaveResponseData = false)
    public R<Map<String,Object>> create(@RequestBody BatchInput input) {
        return R.ok(adjustments.createBatch(input));
    }

    @PutMapping("/{id}")
    @SaCheckPermission("order:order-adjustment:edit")
    @Log(title = "修改订单调整单", businessType = BusinessType.UPDATE, isSaveRequestData = false, isSaveResponseData = false)
    public R<Map<String,Object>> update(@PathVariable long id, @RequestBody DraftInput input) {
        return R.ok(adjustments.update(id, input));
    }

    @PostMapping("/{id}/void")
    @SaCheckPermission("order:order-adjustment:edit")
    @Log(title = "作废订单调整单", businessType = BusinessType.UPDATE, isSaveRequestData = false, isSaveResponseData = false)
    public R<Map<String,Object>> voidDraft(@PathVariable long id, @RequestBody VoidDraft input) {
        return R.ok(adjustments.voidDraft(id, input.revision(), input.reason()));
    }

    @PostMapping("/{id}/submit")
    @SaCheckPermission("order:order-adjustment:submit")
    @Log(title = "提交订单调整单", businessType = BusinessType.UPDATE, isSaveRequestData = false, isSaveResponseData = false)
    public R<Map<String,Object>> submit(@PathVariable long id, @RequestBody Revision input) {
        return R.ok(adjustments.submit(id, input.revision()));
    }

    @PostMapping("/batch/submit")
    @SaCheckPermission("order:order-adjustment:submit")
    @Log(title = "批量提交订单调整单", businessType = BusinessType.UPDATE, isSaveRequestData = false, isSaveResponseData = false)
    public R<Map<String,Object>> batchSubmit(@RequestBody BatchAction input) {
        return R.ok(adjustments.submitBatch(input));
    }

    @PostMapping("/{id}/decision")
    @SaCheckPermission("order:order-adjustment:approve")
    @Log(title = "审核订单调整单", businessType = BusinessType.UPDATE, isSaveRequestData = false, isSaveResponseData = false)
    public R<Map<String,Object>> decision(@PathVariable long id, @RequestBody Decision input) {
        return R.ok(adjustments.decision(id, input));
    }

    @PostMapping("/batch/decision")
    @SaCheckPermission("order:order-adjustment:approve")
    @Log(title = "批量审核订单调整单", businessType = BusinessType.UPDATE, isSaveRequestData = false, isSaveResponseData = false)
    public R<Map<String,Object>> batchDecision(@RequestBody BatchAction input) {
        return R.ok(adjustments.decisionBatch(input));
    }

    /** 未分配清单和手工补派必须同时具备审核及办理权限。 */
    @GetMapping("/unassigned")
    @SaCheckPermission({"order:order-adjustment:approve", "order:order-adjustment:handle"})
    public R<Map<String,Object>> unassigned(@RequestParam(defaultValue = "1") int pageNum,
                                           @RequestParam(defaultValue = "20") int pageSize) {
        return R.ok(adjustments.unassigned(pageNum, pageSize));
    }

    /** 仅能指派此任务的人可查候选，仅返回有效办理人的姓名、工号和用户标识。 */
    @GetMapping("/tasks/{taskId}/candidates")
    @SaCheckPermission({"order:order-adjustment:approve", "order:order-adjustment:handle"})
    public R<Map<String,Object>> candidates(@PathVariable long taskId,
                                            @RequestParam(defaultValue = "") String keyword,
                                            @RequestParam(defaultValue = "1") int pageNum,
                                            @RequestParam(defaultValue = "20") int pageSize) {
        return R.ok(candidates.list(taskId, keyword, pageNum, pageSize));
    }

    @PostMapping("/tasks/{taskId}/assign")
    @SaCheckPermission({"order:order-adjustment:approve", "order:order-adjustment:handle"})
    @Log(title = "指派订单调整处理任务", businessType = BusinessType.UPDATE, isSaveRequestData = false, isSaveResponseData = false)
    public R<Map<String,Object>> assign(@PathVariable long taskId, @RequestBody Assignment input) {
        return R.ok(adjustments.assign(taskId, input.ownerId(), input.previousOwnerId()));
    }

    /** 下游责任人可独立处理获派任务，只读任务自身和下游单号。 */
    @GetMapping("/my-tasks")
    @SaCheckPermission("order:order-adjustment:handle")
    public R<Map<String,Object>> myTasks(@RequestParam(required = false) String status,
                                        @RequestParam(defaultValue = "1") int pageNum,
                                        @RequestParam(defaultValue = "20") int pageSize) {
        return R.ok(adjustments.myTasks(status, pageNum, pageSize));
    }

    @PostMapping("/my-tasks/{taskId}/resolve")
    @SaCheckPermission("order:order-adjustment:handle")
    @Log(title = "办结本人订单调整处理任务", businessType = BusinessType.UPDATE, isSaveRequestData = false, isSaveResponseData = false)
    public R<Map<String,Object>> resolveMine(@PathVariable long taskId, @RequestBody Resolution input) {
        return R.ok(adjustments.resolveMyTask(taskId, input == null ? null : input.mode(), input == null ? null : input.reason()));
    }

    @PostMapping("/{id}/tasks/{taskId}/resolve")
    @SaCheckPermission("order:order-adjustment:handle")
    @Log(title = "办结订单调整处理任务", businessType = BusinessType.UPDATE, isSaveRequestData = false, isSaveResponseData = false)
    public R<Map<String,Object>> resolve(@PathVariable long id, @PathVariable long taskId, @RequestBody Resolution input) {
        return R.ok(adjustments.resolveTask(id, taskId, input == null ? null : input.mode(), input == null ? null : input.reason()));
    }
}
