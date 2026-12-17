/*
 * 文件用途：承载织云 ERP 对上游框架“SysRoleController”能力的项目扩展或适配。
 * 文件版本：1.0.0
 * 功能目的：承载织云 ERP 对上游框架“SysRoleController”能力的项目扩展或适配。
 * 设计思路：保留上游框架结构和原版权，仅在必要扩展点接入织云组织、权限、审批、审计或 AI 契约。
 * 实现方法：沿用既有框架接口和服务，在本项目改动处完成适配；具体影响以关联任务和代码为准。
 * 关键约束：必须保留原作者和许可证声明；JY 仅登记实际项目改造责任。
 * 依赖与引用：Docs/规范/开发规范.md；Docs/规范/多人协作与任务交接.md；Docs/项目记录/功能实现状态.md
 * 初始开发人员：上游原作者/许可证：保留源文件既有声明；本项目改造责任人：JY
 * 初始开发时间：待追溯（不以补录时间代替原始开发时间）
 * 当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
 * 最近修改人员：JY
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-角色数据范围保存；隔离权限并校验并发和组织范围
 * 最近测试时间：2026-12-09
 * 测试人员：JY；AI辅助工具：Codex
 * 测试状态：后端回归及隔离数据库权限、保存回读和浏览器交互通过；真实员工会话待验收
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261209-角色数据范围保存.md
 */
package org.dromara.system.controller.system;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.hutool.core.lang.tree.Tree;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.PageResult;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.common.excel.utils.ExcelBuilder;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.redis.annotation.RepeatSubmit;
import org.dromara.common.web.core.BaseController;
import org.dromara.system.domain.SysUserRole;
import org.dromara.system.domain.bo.SysOrgBo;
import org.dromara.system.domain.bo.SysRoleBo;
import org.dromara.system.domain.bo.SysUserBo;
import org.dromara.system.domain.vo.SysRoleVo;
import org.dromara.system.domain.vo.SysUserVo;
import org.dromara.system.event.OnlineUserCleanEvent;
import org.dromara.system.service.ISysOrgService;
import org.dromara.system.service.ISysRoleService;
import org.dromara.system.service.ISysUserService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.dromara.common.core.exception.ServiceException;

/**
 * 角色信息
 *
 * @author Lion Li
 */
@Validated
@RequiredArgsConstructor
@RestController
@RequestMapping("/system/role")
public class SysRoleController extends BaseController {

    private final org.springframework.jdbc.core.JdbcTemplate auditJdbc;
    private final ISysRoleService roleService;
    private final ISysUserService userService;
    private final ISysOrgService orgService;

    /**
     * 分页查询角色列表。
     *
     * @param role      查询条件
     * @param pageQuery 分页参数
     * @return 角色分页结果
     */
    @SaCheckPermission("system:role:list")
    @GetMapping("/list")
    public R<PageResult<SysRoleVo>> list(SysRoleBo role, PageQuery pageQuery) {
        return R.ok(roleService.selectPageRoleList(role, pageQuery));
    }

    /**
     * 导出角色信息列表。
     *
     * @param role     查询条件
     * @param response HTTP 响应
     */
    @Log(title = "角色管理", businessType = BusinessType.EXPORT)
    @SaCheckPermission("system:role:export")
    @PostMapping("/export")
    public void export(SysRoleBo role, HttpServletResponse response) {
        List<SysRoleVo> list = roleService.selectRoleList(role);
        ExcelBuilder.of(list, SysRoleVo.class).sheetName("角色数据").toResponse(response);
    }

    /**
     * 根据角色编号获取详细信息
     *
     * @param roleId 角色ID
     * @return 角色详情
     */
    @SaCheckPermission("system:role:query")
    @GetMapping(value = "/{roleId}")
    public R<SysRoleVo> getInfo(@PathVariable Long roleId) {
        roleService.checkRoleDataScope(roleId);
        return R.ok(roleService.selectRoleById(roleId));
    }

    /**
     * 新增角色。
     *
     * @param role 角色参数
     * @return 操作结果
     */
    @SaCheckPermission("system:role:add")
    @Log(title = "角色管理", businessType = BusinessType.INSERT)
    @org.springframework.transaction.annotation.Transactional
    @RepeatSubmit()
    @PostMapping
    public R<Void> add(@Validated @RequestBody SysRoleBo role) {
        roleService.checkRoleAllowed(role);
        // 新建自定义范围沿用角色新增权限，但所有节点仍需存在且位于操作者范围。
        if ("2".equals(role.getDataScope())) validateOrgChanges(Set.of(), role.getOrgIds(), false);
        if (!roleService.checkRoleNameUnique(role)) {
            return R.fail("新增角色'" + role.getRoleName() + "'失败，角色名称已存在");
        } else if (!roleService.checkRoleKeyUnique(role)) {
            return R.fail("新增角色'" + role.getRoleName() + "'失败，角色权限已存在");
        }
        int auditResult = roleService.insertRole(role);
        if (auditResult > 0) BusinessAudit.record("新增角色",role.getRoleId(),"名称",java.util.Map.of(),auditSnapshot(role.getRoleId(),false));
        return toAjax(auditResult);

    }

    /**
     * 原子修改角色基础信息及显式提交的数据范围，不修改菜单权限。
     *
     * @param role 角色参数
     * @return 操作结果
     */
    @SaCheckPermission("system:role:edit")
    @Log(title = "角色管理", businessType = BusinessType.UPDATE)
    @org.springframework.transaction.annotation.Transactional
    @RepeatSubmit()
    @PutMapping
    public R<Void> edit(@Validated @RequestBody SysRoleBo role) {
        if (role.getRoleId() == null) throw new ServiceException("角色ID不能为空");
        roleService.checkRoleAllowed(role);
        roleService.checkRoleDataScope(role.getRoleId());
        if (!roleService.checkRoleNameUnique(role)) {
            return R.fail("修改角色'" + role.getRoleName() + "'失败，角色名称已存在");
        } else if (!roleService.checkRoleKeyUnique(role)) {
            return R.fail("修改角色'" + role.getRoleName() + "'失败，角色权限已存在");
        }
        // 行锁覆盖范围快照比对和写入，避免并发操作静默覆盖其他人的选择。
        var auditBefore = auditSnapshot(role.getRoleId(),true);
        if (auditBefore.isEmpty()) throw new ServiceException("角色不存在或已删除");
        SysRoleVo current = roleService.selectRoleById(role.getRoleId());
        if (current == null) throw new ServiceException("角色不存在或已删除");
        SysRoleBo.ScopeChange change = role.getScopeChange();
        if (change == null && (role.getOrgIds() != null ||
            (role.getDataScope() != null && !Objects.equals(role.getDataScope(), current.getDataScope())))) {
            throw new ServiceException("数据范围保存方式已更新，请刷新页面后重试");
        }
        if (change != null) validateScopeChange(role.getRoleId(), current.getDataScope(), change);
        // 普通基础编辑不能从旧客户端的字段意外改写范围或树联动设置。
        role.setDataScope(null);
        role.setOrgCheckStrictly(null);
        role.setMenuCheckStrictly(null);
        if (roleService.updateRoleBaseInfo(role) > 0) {
            if (change != null) roleService.updateRoleDataScope(role.getRoleId(), change);
            SpringUtils.context().publishEvent(OnlineUserCleanEvent.byRole(role.getRoleId()));
            BusinessAudit.record("修改角色",role.getRoleId(),"名称",auditBefore,auditSnapshot(role.getRoleId(),false));
            return R.ok();
        }
        return R.fail("修改角色'" + role.getRoleName() + "'失败，请联系管理员");
    }

    /**
     * 修改角色菜单权限；已有数据范围及组织关联保持不变。
     *
     * @param role 角色参数
     * @return 操作结果
     */
    @SaCheckPermission("system:role:edit")
    @Log(title = "角色管理", businessType = BusinessType.UPDATE)
    @org.springframework.transaction.annotation.Transactional
    @RepeatSubmit()
    @PutMapping("/permission")
    public R<Void> editPermission(@RequestBody SysRoleBo role) {
        if (role.getRoleId() == null || role.getMenuIds() == null) throw new ServiceException("角色和菜单权限列表不能为空");
        if (role.getDataScope() != null || role.getOrgIds() != null || role.getScopeChange() != null) {
            throw new ServiceException("请在角色编辑中单独保存数据范围");
        }
        roleService.checkRoleAllowed(role);
        roleService.checkRoleDataScope(role.getRoleId());
        var auditBefore = auditSnapshot(role.getRoleId(),true);
        if (roleService.updateRolePermission(role) > 0) {
            SpringUtils.context().publishEvent(OnlineUserCleanEvent.byRole(role.getRoleId()));
            BusinessAudit.record("调整角色权限",role.getRoleId(),"名称",auditBefore,auditSnapshot(role.getRoleId(),false));
            return R.ok();
        }
        return R.fail("修改角色'" + role.getRoleName() + "'权限失败，请联系管理员");
    }

    /**
     * 修改角色状态。
     *
     * @param role 角色参数
     * @return 操作结果
     */
    @SaCheckPermission("system:role:edit")
    @Log(title = "角色管理", businessType = BusinessType.UPDATE)
    @org.springframework.transaction.annotation.Transactional
    @RepeatSubmit()
    @PutMapping("/changeStatus")
    public R<Void> changeStatus(@RequestBody SysRoleBo role) {
        roleService.checkRoleAllowed(role);
        roleService.checkRoleDataScope(role.getRoleId());
        var auditBefore = auditSnapshot(role.getRoleId(),true);
        if (roleService.updateRoleStatus(role.getRoleId(), role.getStatus()) > 0) {
            SpringUtils.context().publishEvent(OnlineUserCleanEvent.byRole(role.getRoleId()));
            BusinessAudit.record("变更角色状态",role.getRoleId(),"名称",auditBefore,auditSnapshot(role.getRoleId(),false));
            return R.ok();
        }
        return R.fail("修改角色'" + role.getRoleName() + "'状态失败，请联系管理员");
    }

    /**
     * 删除角色
     *
     * @param roleIds 角色ID串
     * @return 操作结果
     */
    @SaCheckPermission("system:role:remove")
    @Log(title = "角色管理", businessType = BusinessType.DELETE)
    @org.springframework.transaction.annotation.Transactional
    @DeleteMapping("/{roleIds}")
    public R<Void> remove(@PathVariable Long[] roleIds) {
        var before = new java.util.LinkedHashMap<String,Object>();
        for (Long id : java.util.Arrays.stream(roleIds).distinct().sorted().toList()) {
            var row = auditSnapshot(id,true);
            if (!row.isEmpty()) before.put(id.toString(),row);
        }
        int affected = roleService.deleteRoleByIds(List.of(roleIds));
        if (affected > 0) {
            var after = new java.util.LinkedHashMap<String,Object>();
            for (Long id : roleIds) {
                var row = auditSnapshot(id,false);
                if (!row.isEmpty()) after.put(id.toString(),row);
            }
            BusinessAudit.record("删除角色",before.keySet(),"名称",before,after);
        }
        return toAjax(affected);
    }

    /**
     * 获取角色选择框列表
     *
     * @param roleIds 角色ID串
     * @return 角色列表
     */
    @SaCheckPermission("system:role:query")
    @GetMapping("/optionselect")
    public R<List<SysRoleVo>> optionselect(@RequestParam(required = false) Long[] roleIds) {
        return R.ok(roleService.selectRoleByIds(roleIds == null ? null : List.of(roleIds)));
    }

    /**
     * 查询已分配用户角色列表。
     *
     * @param user      查询条件
     * @param pageQuery 分页参数
     * @return 用户分页结果
     */
    @SaCheckPermission("system:role:list")
    @GetMapping("/authUser/allocatedList")
    public R<PageResult<SysUserVo>> allocatedList(SysUserBo user, PageQuery pageQuery) {
        return R.ok(userService.selectAllocatedList(user, pageQuery));
    }

    /**
     * 查询未分配用户角色列表。
     *
     * @param user      查询条件
     * @param pageQuery 分页参数
     * @return 用户分页结果
     */
    @SaCheckPermission("system:role:list")
    @GetMapping("/authUser/unallocatedList")
    public R<PageResult<SysUserVo>> unallocatedList(SysUserBo user, PageQuery pageQuery) {
        return R.ok(userService.selectUnallocatedList(user, pageQuery));
    }

    /**
     * 取消授权用户。
     *
     * @param userRole 用户角色关系
     * @return 操作结果
     */
    @SaCheckPermission("system:role:edit")
    @Log(title = "角色管理", businessType = BusinessType.GRANT)
    @org.springframework.transaction.annotation.Transactional
    @RepeatSubmit()
    @PutMapping("/authUser/cancel")
    public R<Void> cancelAuthUser(@RequestBody SysUserRole userRole) {
        var before = auditSnapshot(userRole.getRoleId(),true);
        int affected = roleService.deleteAuthUser(userRole);
        if (affected > 0) BusinessAudit.record("取消人员授权",userRole.getRoleId(),"名称",before,auditSnapshot(userRole.getRoleId(),false));
        return toAjax(affected);
    }

    /**
     * 批量取消授权用户
     *
     * @param roleId  角色ID
     * @param userIds 用户ID串
     * @return 操作结果
     */
    @SaCheckPermission("system:role:edit")
    @Log(title = "角色管理", businessType = BusinessType.GRANT)
    @org.springframework.transaction.annotation.Transactional
    @RepeatSubmit()
    @PutMapping("/authUser/cancelAll")
    public R<Void> cancelAuthUserAll(Long roleId, Long[] userIds) {
        var before = auditSnapshot(roleId,true);
        int affected = roleService.deleteAuthUsers(roleId, List.of(userIds));
        if (affected > 0) BusinessAudit.record("批量取消人员授权",roleId,"名称",before,auditSnapshot(roleId,false));
        return toAjax(affected);
    }

    /**
     * 批量选择用户授权
     *
     * @param roleId  角色ID
     * @param userIds 用户ID串
     * @return 操作结果
     */
    @SaCheckPermission("system:role:edit")
    @Log(title = "角色管理", businessType = BusinessType.GRANT)
    @org.springframework.transaction.annotation.Transactional
    @RepeatSubmit()
    @PutMapping("/authUser/selectAll")
    public R<Void> selectAuthUserAll(Long roleId, Long[] userIds) {
        roleService.checkRoleDataScope(roleId);
        var before = auditSnapshot(roleId,true);
        int affected = roleService.insertAuthUsers(roleId, List.of(userIds));
        if (affected > 0) BusinessAudit.record("批量授予人员角色",roleId,"名称",before,auditSnapshot(roleId,false));
        return toAjax(affected);
    }

    /**
     * 获取对应角色部门树列表
     *
     * @param roleId 角色ID
     * @return 角色部门树信息
     */
    @SaCheckPermission("system:role:list")
    @GetMapping(value = "/orgTree/{roleId}")
    public R<OrgTreeSelectVo> roleOrgTreeselect(@PathVariable("roleId") Long roleId) {
        roleService.checkRoleDataScope(roleId);
        OrgTreeSelectVo selectVo = new OrgTreeSelectVo(
            orgService.selectOrgListByRoleId(roleId),
            orgService.selectOrgTreeList(new SysOrgBo()));
        return R.ok(selectVo);
    }

    /**
     * 角色部门列表树信息
     *
     * @param checkedKeys 选中部门列表
     * @param orgs       下拉树结构列表
     */
    public record OrgTreeSelectVo(Collection<Long> checkedKeys, List<Tree<Long>> orgs) {
    }

    /** 读取精确保存的范围与节点，供编辑时回显及并发检查；不改变原组织树接口。 */
    @SaCheckPermission("system:role:list")
    @org.springframework.transaction.annotation.Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    @GetMapping("/{roleId}/data-scope")
    public R<RoleDataScopeVo> roleDataScope(@PathVariable Long roleId) {
        roleService.checkRoleDataScope(roleId);
        SysRoleVo role = roleService.selectRoleById(roleId);
        if (role == null) throw new ServiceException("角色不存在或已删除");
        return R.ok(new RoleDataScopeVo(role.getDataScope(), roleService.selectRoleOrgIds(roleId)));
    }

    public record RoleDataScopeVo(String dataScope, List<Long> orgIds) { }

    /** 在角色行锁内比较完整范围快照；不同则拒绝保存并要求重新加载。 */
    private void validateScopeChange(Long roleId, String currentScope, SysRoleBo.ScopeChange change) {
        Set<Long> currentIds = new TreeSet<>(roleService.selectRoleOrgIds(roleId));
        Set<Long> expectedIds = validOrgIds(change.getExpectedOrgIds());
        if (!Objects.equals(currentScope, change.getExpectedDataScope()) || !currentIds.equals(expectedIds)) {
            throw new ServiceException("角色数据范围已被其他人修改，请重新打开后再保存");
        }
        if (!Set.of("1", "2", "3", "4", "5", "6").contains(Objects.toString(change.getDataScope(), ""))) {
            throw new ServiceException("数据范围无效");
        }
        // 切回自定义范围可能重新启用休眠节点，因此按新授予处理。
        // 其他范围不接收节点列表，继续保留服务端已有的休眠关联。
        if ("2".equals(change.getDataScope())) {
            validateOrgChanges(currentIds, change.getOrgIds(), "2".equals(currentScope));
        } else if (change.getOrgIds() != null) {
            throw new ServiceException("非自定义范围不应提交组织节点");
        }
    }

    /** 校验新增、移除或重新启用的节点；未变更的不可见节点原样保留。 */
    private void validateOrgChanges(Set<Long> currentIds, Long[] submitted, boolean currentCustom) {
        Set<Long> next = validOrgIds(submitted);
        Set<Long> changed = new TreeSet<>(next);
        // 已是自定义范围时只审新增和移除的节点，原样保留当前操作者不可见的既有授权。
        if (currentCustom) {
            changed.removeAll(currentIds);
            Set<Long> removed = new TreeSet<>(currentIds);
            removed.removeAll(next);
            changed.addAll(removed);
        }
        for (Long id : changed) {
            if (orgService.selectOrgById(id) == null) throw new ServiceException("组织节点不存在或已删除");
            orgService.checkOrgDataScope(id);
        }
    }

    /** 拒绝缺省、无效和重复节点，空数组表示明确未选择。 */
    private Set<Long> validOrgIds(Long[] ids) {
        if (ids == null) throw new ServiceException("组织节点列表不能为空，请重新加载");
        Set<Long> result = new TreeSet<>();
        for (Long id : ids) {
            if (id == null || id <= 0 || !result.add(id)) throw new ServiceException("组织节点ID无效或重复");
        }
        return result;
    }

    private java.util.Map<String,Object> auditSnapshot(Object id,boolean lock) {
        var row = BusinessAudit.snapshot(auditJdbc,"SELECT role_name AS \"名称\", role_key AS \"角色编码\", role_sort AS \"排序\", data_scope AS \"数据范围\", menu_check_strictly AS \"菜单联动\", org_check_strictly AS \"组织联动\", status AS \"状态\", del_flag AS \"删除标记\", remark AS \"备注\" FROM sys_role WHERE role_id=?"+(lock ? " FOR UPDATE" : ""),id);
        if (!row.isEmpty()) row.put("菜单权限 ID",auditJdbc.queryForList("SELECT menu_id::text FROM sys_role_menu WHERE role_id=? ORDER BY menu_id",String.class,id));
        if (!row.isEmpty()) row.put("数据范围组织 ID",auditJdbc.queryForList("SELECT org_id::text FROM sys_role_org WHERE role_id=? ORDER BY org_id",String.class,id));
        if (!row.isEmpty()) row.put("授权人员 ID",auditJdbc.queryForList("SELECT user_id::text FROM sys_user_role WHERE role_id=? ORDER BY user_id",String.class,id));
        return row;
    }
}
