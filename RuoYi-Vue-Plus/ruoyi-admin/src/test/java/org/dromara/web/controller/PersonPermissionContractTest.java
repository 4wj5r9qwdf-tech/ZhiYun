/*
 * 文件用途：验证人员信息权限注解和敏感字段请求边界。
 * 文件版本：1.0.0
 * 功能目的：防止人员查看、导入、导出、增删改及敏感字段权限发生串用。
 * 设计思路：通过反射读取路由权限元数据，并以纯函数用例覆盖敏感字段补丁语义。
 * 实现方法：不启动 Spring 或连接数据库，检查权限码组合、OR 查看权限及字段脱敏行为。
 * 依赖与引用：PersonController.java；PersonSensitiveDataPolicy.java；Docs/API/人员信息API.md
 * 最近修改时间：2026-12-01；AI辅助工具：Codex。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PersonPermissionContractTest {

    @Test
    void listOnlyCanOpenSafeDetailAndActionRoutesRequireViewAndAction() throws Exception {
        assertEquals(Set.of("system:person:list"), Set.of(permission("list", String.class, String.class, Long.class,
            String.class, String.class, String.class, String.class, String.class, String.class, String.class, String.class, int.class, int.class).value()));
        SaCheckPermission detail = permission("getInfo", Long.class);
        assertEquals(SaMode.OR, detail.mode());
        assertEquals(Set.of("system:person:list", "system:person:query"), Set.of(detail.value()));
        SaCheckPermission dutyOptions = permission("businessDutyOptions");
        assertEquals(SaMode.OR, dutyOptions.mode());
        assertEquals(Set.of("system:person:list", "system:person:add", "system:person:edit"), Set.of(dutyOptions.value()));
        assertEquals(Set.of("system:person:list", "system:person:edit"), Set.of(permission("edit", Map.class).value()));
        assertEquals(Set.of("system:person:list", "system:person:remove"), Set.of(permission("remove", Long.class).value()));
        assertEquals(Set.of("system:person:list", "system:person:resetPwd"), Set.of(permission("resetPassword", Long.class, Map.class).value()));
        assertEquals(Set.of("system:person:add"), Set.of(permission("add", Map.class).value()));
        assertEquals(Set.of("system:person:list", "system:person:edit"), Set.of(permission("restore", Long.class).value()));
        assertEquals(Set.of("system:person:list", "system:person:remove"), Set.of(permission("removePermanent", Long.class).value()));
    }

    @Test
    void importAndExportRequireTheirSpecificPermissionAndTheUnderlyingAction() throws Exception {
        assertEquals(Set.of("system:person:import", "system:person:add"), Set.of(permission("importRow", Map.class).value()));
        assertEquals(Set.of("system:person:list", "system:person:export"), Set.of(permission("export", String.class, String.class,
            Long.class, String.class, String.class, String.class, String.class).value()));
    }

    @Test
    void sensitiveFieldsAreSeparateAndExplicitClearsCountAsEdits() {
        assertFalse(PersonSensitiveDataPolicy.hasSensitiveInput(Map.of("name", "员工"), false));
        assertFalse(PersonSensitiveDataPolicy.hasSensitiveInput(Map.of("phoneNumber", ""), false));
        assertTrue(PersonSensitiveDataPolicy.hasSensitiveInput(Map.of("phoneNumber", "13800000000"), false));
        assertTrue(PersonSensitiveDataPolicy.hasSensitiveInput(Map.of("phoneNumber", ""), true));
        assertTrue(PersonSensitiveDataPolicy.hasSensitiveInput(Map.of("ext", Map.of("socialAmount", 0)), true));
    }

    @Test
    void redactionClearsPrivateValuesBeforeResponseSerialization() {
        Map<String, Object> row = new LinkedHashMap<>();
        for (String field : Set.of("phone_number", "email", "marital_status", "cert_type", "cert_no", "nation",
            "birth_date", "native_place", "address", "cert_expire_date", "bank_card_no", "has_social",
            "social_amount", "social_subsidy", "has_commercial", "commercial_type", "social_check_date")) {
            row.put(field, "private-value");
        }
        row.put("nick_name", "示例员工");
        PersonSensitiveDataPolicy.redactDatabaseFields(row);
        for (String field : Set.of("phone_number", "email", "marital_status", "cert_type", "cert_no", "nation",
            "birth_date", "native_place", "address", "cert_expire_date", "bank_card_no", "has_social",
            "social_amount", "social_subsidy", "has_commercial", "commercial_type", "social_check_date")) {
            assertNull(row.get(field), field + " must be redacted");
        }
        assertEquals("示例员工", row.get("nick_name"));
    }

    private SaCheckPermission permission(String methodName, Class<?>... parameterTypes) throws Exception {
        Method method = PersonController.class.getDeclaredMethod(methodName, parameterTypes);
        return method.getAnnotation(SaCheckPermission.class);
    }
}
