/*
 * 文件版本：1.0.0
 * 文件用途：提供订单调整任务的最小有效办理人候选查询。
 * 功能目的：让具备指派权限的人员按姓名或工号检索能够办理当前任务的账号。
 * 设计思路：先校验任务与原订单可见范围，按启用账号和菜单授权预筛，再复核每个候选的实际权限。
 * 实现方法：复用调整单指派检查和既有责任权限校验，只在有效候选集上计算分页。
 * 关键约束：仅返回用户标识、姓名、工号，禁止把人员目录或其他资料带入指派响应。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/OrderAdjustmentAssignee.java；RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/OrderAdjustmentService.java
 * 初始开发人员：JY
 * 初始开发时间：2026-12-19
 * 当前责任人：JY
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-公共订单调整，第103题最小任务候选接口。
 * 最近测试时间：2026-12-19
 * 测试人员：JY（Codex 辅助）
 * 测试状态：隔离服务候选人查询、旧会话撤权和浏览器指派通过。
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261219-公共订单调整.md。
 */
package org.dromara.web.service;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.constant.SystemConstants;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class OrderAdjustmentCandidates {
    private static final String LIST = "order:order-adjustment:list";
    private static final String HANDLE = "order:order-adjustment:handle";

    private final JdbcTemplate jdbc;
    private final OrderAdjustmentService adjustments;
    private final OrderAdjustmentAssignee assignees;

    public record Candidate(String userId, String name, String jobNo) {}

    /** 查询只对可指派的任务开放，分页总数不包含任何未获办理权限的账号。 */
    @Transactional(readOnly = true)
    public Map<String,Object> list(long taskId, String keyword, int pageNum, int pageSize) {
        adjustments.checkAssignableTask(taskId);
        // 姓名和工号按文字匹配，输入的 SQL 通配符不能扩展检索集合。
        String pattern = "%" + Objects.toString(keyword, "").strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        // SQL 仅将 Sa-Token 的 * 映射为 LIKE 通配符，收敛到实际匹配两个权限的菜单及有效角色。
        // 内置超管单独并入候选，最终权限仍由现有责任服务判定。
        var qualified = jdbc.query("""
            WITH matching_menus AS (
                SELECT m.menu_id, ? LIKE permission.pattern ESCAPE '!' AS permits_list,
                       ? LIKE permission.pattern ESCAPE '!' AS permits_handle
                FROM sys_menu m
                CROSS JOIN LATERAL (
                    SELECT replace(replace(replace(replace(m.perms,'!','!!'),'%','!%'),'_','!_'),'*','%') AS pattern
                ) permission
                WHERE m.status='0' AND (m.perms IN (?,?) OR strpos(m.perms,'*')>0)
            ), eligible_grants AS (
                SELECT ur.user_id
                FROM matching_menus g
                JOIN sys_role_menu rm ON rm.menu_id=g.menu_id
                JOIN sys_role r ON r.role_id=rm.role_id AND r.status='0' AND r.del_flag='0'
                JOIN sys_user_role ur ON ur.role_id=r.role_id
                WHERE g.permits_list OR g.permits_handle
                GROUP BY ur.user_id
                HAVING bool_or(g.permits_list) AND bool_or(g.permits_handle)
            )
            SELECT u.user_id,COALESCE(NULLIF(u.nick_name,''),u.user_name) AS name,u.user_name AS job_no
            FROM sys_user u
            WHERE u.status='0' AND u.del_flag='0'
              AND (u.user_id=? OR EXISTS (SELECT 1 FROM eligible_grants g WHERE g.user_id=u.user_id))
              AND NOT EXISTS (SELECT 1 FROM sys_person_ext e WHERE e.user_id=u.user_id AND e.emp_status='离职')
              AND (u.user_name ILIKE ? ESCAPE '!' OR u.nick_name ILIKE ? ESCAPE '!')
            ORDER BY name,u.user_name,u.user_id
            """, (result, index) -> new Candidate(result.getString("user_id"), result.getString("name"), result.getString("job_no")),
            LIST, HANDLE, LIST, HANDLE, SystemConstants.SUPER_ADMIN_USER_ID, pattern, pattern);
        // 先复核再切页，避免离任、撤权或不匹配的通配授权造成漏项、空洞或总数泄漏。
        var eligible = qualified.stream().filter(row -> assignees.canHandle(Long.valueOf(row.userId()))).toList();
        int limit = Math.clamp(pageSize, 1, 100);
        int from = (int)Math.min(eligible.size(), (Math.max(1L, pageNum) - 1) * limit);
        int to = (int)Math.min(eligible.size(), (long)from + limit);
        return Map.of("rows", eligible.subList(from, to), "total", eligible.size());
    }
}
