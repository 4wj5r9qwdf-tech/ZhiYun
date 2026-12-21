/*
 * 文件版本：1.1.0
 * 文件用途：解析公共订单调整下游任务的责任人与待分配提醒对象。
 * 功能目的：把任务分给仍可办理的真实账号，找不到有效责任人时提交人工分配。
 * 设计思路：按目标单制单人、有效交接、已登记责任人和部门负责人解析，分别验证账号状态和实际授权。
 * 实现方法：复用用户菜单权限、原单人员范围和组织负责人字段，提供生效交接的解析入口。
 * 关键约束：按候选本人权限计算，不扩大角色权限，不用无关业务联系人替代责任人。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/OrderAdjustmentImpact.java；Docs/功能任务/ZY-ERP-20261219-公共订单调整.md。
 * 初始开发人员：JY（Codex 辅助）；初始开发时间：2026-12-19。
 * 当前责任人：JY；最近修改人员：JY（Codex 辅助）；最近修改时间：2026-12-19。
 * 修改标记：ZY-ERP-20261219-公共订单调整，第103题责任解析和安全兜底。
 * 最近测试时间：2026-12-19；测试人员：JY（Codex 辅助）；测试状态：直接运行 JUnit 定向用例 6 项通过。
 * 测试范围与记录位置：OrderAdjustmentAssigneeTest 及任务交付记录。
 * 修改标记：ZY-ERP-20261221-调整单联动，核对交期、授权与逐单隔离。
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 最近测试时间：2026-12-21
 * 测试人员：Codex
 * AI辅助工具：Codex；最近修改人员：JY。
 * 修改标记：ZY-ERP-20261221-公共订单调整人员交接。
 * 测试状态：待复测；交接回读与授权回归见 OrderAdjustmentHandoverTest。
 * 修改标记：ZY-ERP-20261221-调整单实时撤权，供普通调整和实例快照复核菜单权限。
 */
package org.dromara.web.service;

import cn.dev33.satoken.strategy.SaStrategy;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.constant.SystemConstants;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.system.service.ISysPermissionService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class OrderAdjustmentAssignee {
    private static final String LIST = "order:order-adjustment:list";
    private static final String HANDLE = "order:order-adjustment:handle";
    private static final String APPROVE = "order:order-adjustment:approve";

    private final JdbcTemplate jdbc;
    private final ISysPermissionService permissions;
    private final ObjectProvider<ResponsibilityLookup> responsibilityLookup;

    /** 保留业务对象与目标单的真实标识，供有效交接和责任关系精确匹配。 */
    public record AssignmentContext(OrderAdjustmentSource.Type sourceType, long orderId,
                                    String targetType, long targetId, Long targetCreator) {}

    /** 交接接入方只返回当前生效的已登记关系；未登记或有冲突时返回空。 */
    public interface ResponsibilityLookup {
        Long effectiveHandover(AssignmentContext context);

        Long responsibleUser(AssignmentContext context);
    }

    /** 目标单制单人失效时，沿可追溯关系查找；无可办人员时由业务层登记待分配。 */
    Long findOwner(OrderAdjustmentSource.Source order, Long targetCreator, String targetType, long targetId) {
        if (canHandle(targetCreator)) return targetCreator;

        // 只使用实际登记的同源同目标交接，接手人权限仍按当前账号状态重新校验。
        var lookup = responsibilityLookup.getIfUnique();
        if (lookup != null) {
            var context = new AssignmentContext(order.type(), order.id(), targetType, targetId, targetCreator);
            Long handover = lookup.effectiveHandover(context);
            if (canHandle(handover)) return handover;
            Long responsible = lookup.responsibleUser(context);
            if (canHandle(responsible)) return responsible;
        }

        // 沿目标单原制单人已登记的直属组织找负责人；停用组织或无组织时不推断其他联系人。
        if (targetCreator == null) return null;
        Long leader = jdbc.queryForList("""
            SELECT o.leader FROM sys_user u JOIN sys_org o ON o.org_id=u.org_id
            WHERE u.user_id=? AND o.status='0' AND o.del_flag='0' AND o.leader IS NOT NULL
            """, Long.class, targetCreator).stream().findFirst().orElse(null);
        return canHandle(leader) ? leader : null;
    }

    /** 处理人必须是启用且未删除的账号，并具有查看和办理公共调整任务的真实权限。 */
    boolean canHandle(Long userId) {
        return taskAccess(userId).canHandle();
    }

    /** 同一请求复用候选本人实时菜单权限，不沿用 token 建立时的授权。 */
    public TaskAccess taskAccess(Long userId) {
        return new TaskAccess(isActive(userId) ? List.copyOf(permissions.getMenuPermission(userId)) : List.of());
    }

    public record TaskAccess(List<String> grants) {
        public boolean canList() {
            return has(LIST);
        }

        boolean canHandle() {
            return canList() && has(HANDLE);
        }

        public boolean canApprove() {
            return canList() && has(APPROVE);
        }

        boolean canMaintain(String action) {
            return canList() && has("order:order-adjustment:" + action);
        }

        boolean canRead(OrderAdjustmentSource.Type type) {
            return has(type.permission + ":list");
        }

        boolean canReview(OrderAdjustmentSource.Type type) {
            return has(type.permission + ":review");
        }

        /** 替代单绑定要求当前目标模块本身可查，任务处理权不会授予下游单据读取权。 */
        boolean canReadTarget(String permission) {
            return has(permission);
        }

        private boolean has(String permission) {
            return SaStrategy.instance.hasElement.apply(grants, permission);
        }
    }

    void validateOwner(long userId) {
        if (!canHandle(userId)) throw new ServiceException("该账号未启用或缺少订单调整单查看、任务办理权限");
    }

    /** 只提示有管理资格及本原单数据权限的人；无普通管理员可处理时通知有效超管。 */
    List<Long> unassignedAdministrators(OrderAdjustmentSource.Source order) {
        // 先按有效审核菜单收敛候选，匹配通配权限和原单数据范围仍使用与实际授权相同的判定。
        var candidates = jdbc.queryForList("""
            SELECT DISTINCT u.user_id FROM sys_user u
            JOIN sys_user_role ur ON ur.user_id=u.user_id
            JOIN sys_role r ON r.role_id=ur.role_id AND r.status='0' AND r.del_flag='0'
            JOIN sys_role_menu rm ON rm.role_id=r.role_id
            JOIN sys_menu m ON m.menu_id=rm.menu_id AND m.status='0'
            WHERE u.status='0' AND u.del_flag='0' AND u.user_id<>?
              AND (m.perms=? OR strpos(m.perms,'*')>0)
            ORDER BY u.user_id
            """, Long.class, SystemConstants.SUPER_ADMIN_USER_ID, APPROVE);
        var scoped = candidates.stream().filter(id -> canAssignForOrder(order.type(), order.id(), id)).toList();
        if (!scoped.isEmpty()) return scoped;

        Long superAdmin = SystemConstants.SUPER_ADMIN_USER_ID;
        return canAssignForOrder(order.type(), order.id(), superAdmin) ? List.of(superAdmin) : List.of();
    }

    /** 交接管理与待分配提醒复用相同的真实权限和原单人员范围。 */
    boolean canAssignForOrder(OrderAdjustmentSource.Type type, long orderId, Long userId) {
        var access = taskAccess(userId);
        if (!access.canHandle() || !access.canApprove() || !access.canRead(type)) return false;
        // 重用来源单的人员过滤，但传入候选自己和候选自身的审核权限，不取当前会话身份。
        var args = new ArrayList<Object>();
        args.add(orderId);
        args.add(userId);
        if (type == OrderAdjustmentSource.Type.CUSTOMER_ORDER) {
            args.add(userId);
            args.add(userId);
        }
        args.add(access.canReview(type));
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM " + type.table
            + " o WHERE o.id=? AND " + type.accessSql("o") + ")", Boolean.class, args.toArray()));
    }

    private boolean isActive(Long userId) {
        return userId != null && Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM sys_user WHERE user_id=? AND status='0' AND del_flag='0'
                AND NOT EXISTS (SELECT 1 FROM sys_person_ext e WHERE e.user_id=sys_user.user_id AND e.emp_status='离职'))
            """, Boolean.class, userId));
    }

}
