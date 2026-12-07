/*
 * 文件用途：验证组织权限注解、下级新增管辖联动及组织更新父级契约。
 * 文件版本：1.0.0
 * 功能目的：确保只读查看权限兼容新旧权限码、下级新增时自动建立管辖关联，并保留父级校验。
 * 设计思路：直接调用控制器并模拟服务依赖，不连接数据库或写入组织记录。
 * 实现方法：覆盖查看接口权限注解、新增下级派生管辖关系、parentId=null 和 parentId=orgId。
 * 关键约束：查看的 list/query 是 OR；新增下级的自动管辖应随新增事务完成；自父级在服务写入前拒绝。
 * 依赖与引用：SysOrgController.java；SysOrgBo.java
 * 当前责任人：JY
 * 最近修改人员：Codex（智能体）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-01
 * 修改标记：ZY-ERP-20261121-组织父级空值契约测试；ZY-ERP-20261201-组织查看权限与新增下级联动测试
 * 最近测试时间：2026-12-01
 * 测试人员：Codex（智能体）
 * 测试状态：通过（4 项组织控制器契约测试）
 * 测试范围与记录位置：查看权限 OR 注解、CRUD 权限分离、下级新增自动管辖及父级契约；Maven Surefire 报告
 */
package org.dromara.system.controller.system;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import org.dromara.system.domain.bo.SysOrgBo;
import org.dromara.system.mapper.SysOrgManageMapper;
import org.dromara.system.service.ISysOrgService;
import org.dromara.system.service.ISysPostService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SysOrgControllerContractTest {

    @Test
    void organizationReadEndpointsAcceptCurrentAndLegacyViewPermissions() throws Exception {
        assertReadPermission(SysOrgController.class.getMethod("getInfo", Long.class));
        assertReadPermission(SysOrgController.class.getMethod("listManages", Long.class));
        assertReadPermission(SysOrgController.class.getMethod("manageCounts"));
        assertSinglePermission(SysOrgController.class.getMethod("add", SysOrgBo.class), "system:org:add");
        assertSinglePermission(SysOrgController.class.getMethod("edit", SysOrgBo.class), "system:org:edit");
        assertSinglePermission(SysOrgController.class.getMethod("updateManages", Long.class, java.util.List.class), "system:org:edit");
        assertSinglePermission(SysOrgController.class.getMethod("remove", Long.class), "system:org:remove");
    }

    private void assertReadPermission(java.lang.reflect.Method method) {
        SaCheckPermission permission = method.getAnnotation(SaCheckPermission.class);
        assertArrayEquals(new String[]{"system:org:list", "system:org:query"}, permission.value());
        assertEquals(SaMode.OR, permission.mode());
    }

    private void assertSinglePermission(java.lang.reflect.Method method, String expected) {
        SaCheckPermission permission = method.getAnnotation(SaCheckPermission.class);
        assertArrayEquals(new String[]{expected}, permission.value());
    }

    @Test
    void addingChildCreatesParentManageLinkAsPartOfAdd() {
        JdbcTemplate auditJdbc = mock(JdbcTemplate.class);
        when(auditJdbc.queryForList(anyString(), any(Object[].class))).thenReturn(java.util.List.of());
        ISysOrgService orgService = mock(ISysOrgService.class);
        when(orgService.checkOrgNameUnique(any(SysOrgBo.class))).thenReturn(true);
        when(orgService.insertOrg(any(SysOrgBo.class))).thenAnswer(invocation -> {
            SysOrgBo inserted = invocation.getArgument(0);
            inserted.setOrgId(101L);
            return 1;
        });
        SysOrgManageMapper manageMapper = mock(SysOrgManageMapper.class);
        SysOrgController controller = new SysOrgController(auditJdbc, orgService, mock(ISysPostService.class), manageMapper);
        SysOrgBo child = new SysOrgBo();
        child.setParentId(10L);
        child.setOrgName("权限契约测试下级");
        child.setStatus("0");

        controller.add(child);

        verify(orgService).checkOrgDataScope(10L);
        verify(manageMapper).insertManage(10L, 101L);
    }

    @Test
    void editAllowsNullParentForRootNode() {
        JdbcTemplate auditJdbc = mock(JdbcTemplate.class);
        ISysOrgService orgService = mock(ISysOrgService.class);
        when(auditJdbc.queryForList(anyString(), any(Object[].class))).thenReturn(java.util.List.of());
        when(orgService.checkOrgNameUnique(any(SysOrgBo.class))).thenReturn(true);
        when(orgService.updateOrg(any(SysOrgBo.class))).thenReturn(0);
        SysOrgController controller = new SysOrgController(
            auditJdbc, orgService, mock(ISysPostService.class), mock(SysOrgManageMapper.class));
        SysOrgBo org = new SysOrgBo();
        org.setOrgId(100L);
        org.setParentId(null);
        org.setOrgName("根组织契约测试");
        org.setStatus("0");

        controller.edit(org);

        verify(orgService).updateOrg(org);
    }

    @Test
    void editRejectsSelfAsParentBeforeSaving() {
        JdbcTemplate auditJdbc = mock(JdbcTemplate.class);
        ISysOrgService orgService = mock(ISysOrgService.class);
        when(orgService.checkOrgNameUnique(any(SysOrgBo.class))).thenReturn(true);
        SysOrgController controller = new SysOrgController(
            auditJdbc, orgService, mock(ISysPostService.class), mock(SysOrgManageMapper.class));
        SysOrgBo org = new SysOrgBo();
        org.setOrgId(100L);
        org.setParentId(100L);
        org.setOrgName("自父级契约测试");
        org.setStatus("0");

        var result = controller.edit(org);

        assertTrue(result.getMsg().contains("上级部门不能是自己"));
        verify(orgService, never()).updateOrg(any(SysOrgBo.class));
    }
}
