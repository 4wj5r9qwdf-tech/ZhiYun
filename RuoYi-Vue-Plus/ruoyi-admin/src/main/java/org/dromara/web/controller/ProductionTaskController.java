/*
 * 文件版本：1.0.0
 * 文件用途：生产任务下达、执行及仓库操作入口。
 * 功能目的：计划、班组与仓库权限分离，各业务动作校验范围与修订。
 * 设计思路：按计划、班组和仓库职责提供各自接口。
 * 实现方法：同一事务调用任务业务服务，沿用项目响应与权限机制。
 * 关键约束：班组从登录身份解析；实际数量来源于操作记录。
 * 依赖与引用：ProductionTaskService；生产流程规划 §3.6。
 * 初始开发人员：JY
 * 当前责任人：JY
 * 初始开发时间：2026-12-21
 * 最近修改时间：2026-12-21
 * 最近修改人员：JY（Codex 辅助）
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261221-生产任务执行
 * 最近测试时间：待验证
 * 测试人员：待确认（Codex 自动化验证）
 * 测试状态：SQL 隔离升级通过，Java 流程以隔离运行结果为准。
 * 测试范围与记录位置：ProductionTaskTest；tests/integration/order-adjustment-upgrade.sh。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.redis.annotation.RepeatSubmit;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.system.controller.system.BusinessAudit;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/production/tasks")
@RequiredArgsConstructor
public class ProductionTaskController {
    static final String LIST = "production:task:list";
    static final String ISSUE = "production:task:issue";
    static final String EXECUTE = "production:task:execute";
    static final String MATERIAL = "production:task:material";
    private final ProductionTaskService tasks;

    public record Issue(Long scheduleId, String poNumber, Integer deliveryIndex, String stageKey, String lineKey,
                        Long workshopId, Long groupId, Integer quantity, Long processVersionId) {}
    public record Action(Integer revision, Integer quantity, Integer qualifiedQuantity, String reason, Long groupId) {}
    public record Receipt(Long planId, Long warehouseId, String receiptNo, String batchNo, String materialKey,
                          String supply, BigDecimal receivedQuantity, BigDecimal qualifiedQuantity, String remark) {}
    public record Allocation(Long planId, Long receiptId, String poNumber, Integer deliveryIndex, String stageKey,
                             String lineKey, BigDecimal quantity) {}
    public record Reason(String reason) {}

    @GetMapping
    @SaCheckPermission(value={LIST,MATERIAL},mode=SaMode.OR)
    public R<Map<String,Object>> list(@RequestParam Long planId) { return R.ok(tasks.list(planId,false)); }

    @GetMapping("/mine")
    @SaCheckPermission(EXECUTE)
    public R<Map<String,Object>> mine(@RequestParam(required=false) Long planId) { return R.ok(tasks.list(planId,true)); }

    @GetMapping("/groups")
    @SaCheckPermission(value={ISSUE,EXECUTE},mode=SaMode.OR)
    public R<List<Map<String,Object>>> groups() { return R.ok(tasks.groups()); }

    @GetMapping("/options/{planId}")
    @SaCheckPermission(value={ISSUE,MATERIAL},mode=SaMode.OR)
    public R<Map<String,Object>> options(@PathVariable Long planId) { return R.ok(tasks.options(planId)); }

    @GetMapping("/{id}")
    @SaCheckPermission(value={LIST,EXECUTE,MATERIAL},mode=SaMode.OR)
    public R<Map<String,Object>> detail(@PathVariable Long id) { return R.ok(tasks.detail(id)); }

    @PostMapping
    @RepeatSubmit
    @SaCheckPermission(ISSUE)
    @Log(title="下达生产任务",businessType=BusinessType.INSERT,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> issue(@RequestBody Issue input) {
        var after = tasks.issue(input);
        BusinessAudit.record("下达生产任务",Long.valueOf((String)after.get("id")),"taskNo",Map.of(),after);
        return R.ok(after);
    }

    @PostMapping("/{id}/{action}")
    @RepeatSubmit
    @Log(title="办理生产任务",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> action(@PathVariable Long id,@PathVariable String action,@RequestBody Action input) {
        // 业务服务再核对班组或仓库范围，权限不以请求中的班组为准。
        StpUtil.checkPermission(switch (action) {
            case "cancel" -> ISSUE;
            case "issue-material", "return-material" -> MATERIAL;
            default -> EXECUTE;
        });
        var result = tasks.action(id,action,input);
        BusinessAudit.record("办理生产任务 "+action,id,"taskNo",result.before(),result.after());
        return R.ok(result.after());
    }

    @GetMapping("/materials/{planId}")
    @SaCheckPermission(MATERIAL)
    public R<Map<String,Object>> materials(@PathVariable Long planId) { return R.ok(tasks.materials(planId)); }

    @PostMapping("/materials/receipts")
    @RepeatSubmit
    @SaCheckPermission(MATERIAL)
    public R<Map<String,Object>> receiveMaterial(@RequestBody Receipt input) { return R.ok(tasks.receiveMaterial(input)); }

    @PostMapping("/materials/allocations")
    @RepeatSubmit
    @SaCheckPermission(MATERIAL)
    public R<Map<String,Object>> allocate(@RequestBody Allocation input) { return R.ok(tasks.allocate(input)); }

    @PostMapping("/materials/allocations/{id}/release")
    @RepeatSubmit
    @SaCheckPermission(MATERIAL)
    public R<Void> release(@PathVariable Long id,@RequestBody Reason input) {
        tasks.release(id,input.reason());
        return R.ok();
    }

    @PostMapping("/materials/receipts/{id}/void")
    @RepeatSubmit
    @SaCheckPermission(MATERIAL)
    public R<Void> voidReceipt(@PathVariable Long id,@RequestBody Reason input) {
        tasks.voidReceipt(id,input.reason());
        return R.ok();
    }
}
