/*
 * 文件用途：验证仓库布局导入入口的权限边界。
 * 功能目的：防止仅有新增权限的账号通过导入入口批量创建。
 * 实现方法：核对入口注解，并模拟缺少导入权限时在数据库操作前拒绝。
 * 依赖与引用：WarehouseLocationController；Docs/API/仓库布局API.md。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WarehouseLocationImportPermissionTest {
    @Test
    void importEndpointRequiresBothPermissionsBeforeDatabaseAccess() throws Exception {
        var method = WarehouseLocationController.class.getMethod("importRow", Map.class);
        assertEquals("/import-row", method.getAnnotation(PostMapping.class).value()[0]);
        assertEquals(List.of("inventory:location:add", "inventory:location:import"), List.of(method.getAnnotation(SaCheckPermission.class).value()));
        var jdbc = mock(JdbcTemplate.class);
        var controller = new WarehouseLocationController(jdbc);
        try (var auth = mockStatic(StpUtil.class)) {
            auth.when(() -> StpUtil.checkPermission("inventory:location:import")).thenThrow(new SecurityException("无导入权限"));
            assertThrows(SecurityException.class, () -> controller.importRow(Map.of()));
            auth.verify(() -> StpUtil.checkPermission("inventory:location:add"));
            auth.verify(() -> StpUtil.checkPermission("inventory:location:import"));
            verifyNoInteractions(jdbc);
        }
    }
    @Test
    void importPermissionAloneCannotCreateLocations() {
        var jdbc = mock(JdbcTemplate.class);
        var controller = new WarehouseLocationController(jdbc);
        try (var auth = mockStatic(StpUtil.class)) {
            auth.when(() -> StpUtil.checkPermission("inventory:location:add")).thenThrow(new SecurityException("无新增权限"));
            assertThrows(SecurityException.class, () -> controller.importRow(Map.of()));
            verifyNoInteractions(jdbc);
        }
    }
}
