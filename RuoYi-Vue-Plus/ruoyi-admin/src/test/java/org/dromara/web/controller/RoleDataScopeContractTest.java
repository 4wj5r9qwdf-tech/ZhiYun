/*
 * 文件版本：1.0.0
 * 文件用途：验证角色数据范围更新的权限、冲突和组织节点边界。
 * 功能目的：防止并发覆盖、越权组织变更和无效节点影响角色权限。
 * 设计思路：直接测试控制器的范围校验与权限声明，隔离外部数据库。
 * 实现方法：模拟角色与组织服务，断言快照、变动节点和异常；真实保存回读另做集成测试。
 * 关键约束：不修改真实角色和菜单权限；模拟测试不能代替真实服务验收。
 * 依赖与引用：SysRoleController；SysRoleBo；Docs/功能任务/ZY-ERP-20261209-角色数据范围保存.md
 * 初始开发人员：JY
 * 初始开发时间：2026-12-09
 * 当前责任人：JY
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-17
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 * 最近测试时间：2026-12-17
 * 测试人员：待确认（Codex 辅助）
 * 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
 * 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
 * 既有文件头记录（仅供追溯）
 */
/*
 * 文件用途：验证角色数据范围更新的权限、冲突和组织节点边界。
 * 文件版本：1.0.0
 * 功能目的：防止并发覆盖、越权组织变更和无效节点影响角色权限。
 * 设计思路：直接测试控制器的范围校验与权限声明，隔离外部数据库。
 * 实现方法：模拟角色与组织服务，断言快照、变动节点和异常；真实保存回读另做集成测试。
 * 关键约束：不修改真实角色和菜单权限；模拟测试不能代替真实服务验收。
 * 依赖与引用：SysRoleController；SysRoleBo；Docs/功能任务/ZY-ERP-20261209-角色数据范围保存.md
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-角色数据范围保存
 * 最近测试时间：2026-12-09；测试人员：JY；AI辅助工具：Codex；测试状态：见任务记录
 */
package org.dromara.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.system.controller.system.SysRoleController;
import org.dromara.system.domain.bo.SysRoleBo;
import org.dromara.system.domain.vo.SysOrgVo;
import org.dromara.system.service.ISysOrgService;
import org.dromara.system.service.ISysRoleService;
import org.dromara.system.service.ISysUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RoleDataScopeContractTest {
    private ISysRoleService roles;
    private ISysOrgService orgs;
    private SysRoleController controller;

    @BeforeEach
    void setUp() {
        roles = mock(ISysRoleService.class);
        orgs = mock(ISysOrgService.class);
        controller = new SysRoleController(mock(JdbcTemplate.class), roles, mock(ISysUserService.class), orgs);
        when(roles.selectRoleOrgIds(55L)).thenReturn(List.of(1L, 9L));
        when(orgs.selectOrgById(anyLong())).thenAnswer(invocation -> new SysOrgVo());
    }

    private SysRoleBo.ScopeChange change(String expected, Long[] oldIds, String next, Long[] newIds) {
        SysRoleBo.ScopeChange value = new SysRoleBo.ScopeChange();
        value.setExpectedDataScope(expected); value.setExpectedOrgIds(oldIds);
        value.setDataScope(next); value.setOrgIds(newIds);
        return value;
    }

    private void validate(SysRoleBo.ScopeChange value) {
        ReflectionTestUtils.invokeMethod(controller, "validateScopeChange", 55L, "2", value);
    }

    @Test
    void checksOnlyAddedAndRemovedNodesAndPreservesUnchangedInvisibleNode() {
        validate(change("2", new Long[]{9L, 1L}, "2", new Long[]{2L, 9L}));
        verify(orgs).checkOrgDataScope(1L);
        verify(orgs).checkOrgDataScope(2L);
        verify(orgs, never()).checkOrgDataScope(9L);
    }

    @Test
    void staleScopeOrNodeSnapshotCannotOverwriteOtherChanges() {
        assertThrows(ServiceException.class, () -> validate(change("1", new Long[]{1L, 9L}, "2", new Long[]{2L})));
        assertThrows(ServiceException.class, () -> validate(change("2", new Long[]{1L}, "2", new Long[]{2L})));
        verifyNoInteractions(orgs);
    }

    @Test
    void rejectsNullDuplicateInvalidOrUnexpectedNodes() {
        assertThrows(ServiceException.class, () -> validate(change("2", null, "2", new Long[]{2L})));
        assertThrows(ServiceException.class, () -> validate(change("2", new Long[]{1L, 9L}, "2", new Long[]{2L, 2L})));
        assertThrows(ServiceException.class, () -> validate(change("2", new Long[]{1L, 9L}, "2", new Long[]{0L})));
        assertThrows(ServiceException.class, () -> validate(change("2", new Long[]{1L, 9L}, "5", new Long[]{1L})));
        assertThrows(ServiceException.class, () -> validate(change("2", new Long[]{1L, 9L}, "99", null)));
    }

    @Test
    void preventsChangesToNodesOutsideTheOperatorsScope() {
        doThrow(new ServiceException("没有权限访问部门数据")).when(orgs).checkOrgDataScope(2L);
        assertThrows(ServiceException.class, () -> validate(change("2", new Long[]{1L, 9L}, "2", new Long[]{2L, 9L})));
    }

    @Test
    void scopeReadAndWriteUseExistingRolePermissions() throws Exception {
        assertArrayEquals(new String[]{"system:role:list"}, SysRoleController.class.getMethod("roleDataScope", Long.class).getAnnotation(SaCheckPermission.class).value());
        assertArrayEquals(new String[]{"system:role:edit"}, SysRoleController.class.getMethod("edit", SysRoleBo.class).getAnnotation(SaCheckPermission.class).value());
        assertArrayEquals(new String[]{"system:role:edit"}, SysRoleController.class.getMethod("editPermission", SysRoleBo.class).getAnnotation(SaCheckPermission.class).value());
    }
}
