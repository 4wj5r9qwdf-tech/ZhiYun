/*
 * 文件用途：验证人员 MCP 输入字段类型、敏感字段拒绝、脱敏输出及嵌套扩展字段白名单。
 * 文件版本：1.0.0
 * 功能目的：防止人员 Map 入参静默接受错误类型或把null数组误解为保留。
 * 设计思路：直接覆盖 MCP 入口的纯校验逻辑，不连接数据库或修改人员数据。
 * 实现方法：检查人员创建必填字段、更新集合替换和日期/枚举/ID 类型。
 * 依赖与引用：PersonMcpTools.java；Docs/API/人员信息API.md
 * 当前责任人：JY
 * 最近修改人员：Codex（智能体）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-11-21
 * 修改标记：ZY-ERP-20261201-人员MCP权限；补充敏感手机号二次脱敏断言
 * 最近测试时间：2026-12-01
 * 测试人员：Codex（智能体）
 * 测试状态：通过（5 项人员 MCP 输入与安全投影测试，2026-12-01）
 */
package org.dromara.web.mcp;

import org.dromara.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PersonMcpInputContractTest {

    private final PersonMcpTools tools = new PersonMcpTools(null, null);

    @Test
    void createRequiresJobAndWorkFieldsAndRejectsSensitiveFields() {
        Map<String, Object> create = new LinkedHashMap<>();
        create.put("jobNo", "000123");
        create.put("name", "示例员工");
        create.put("ext", Map.of("hireDate", "2026-11-20", "empStatus", "试用"));
        assertDoesNotThrow(() -> tools.validateInput(create, true));

        create.put("password", "secret");
        assertThrows(ServiceException.class, () -> tools.requireBody(create, java.util.Set.of("jobNo", "name", "gender", "email", "phoneNumber", "orgId", "status", "remark", "postIds", "roleIds", "businessDuties", "ext")));
        create.remove("password");
        Map<String, Object> ext = new LinkedHashMap<>();
        ext.put("hireDate", "2026-11-20");
        ext.put("empStatus", "试用");
        ext.put("address", "敏感住址");
        create.put("ext", ext);
        assertThrows(ServiceException.class, () -> tools.validateInput(create, true));

        // MCP schema deliberately excludes direct contact details; changing them must use the authorized ERP page.
        assertThrows(ServiceException.class, () -> tools.requireBody(Map.of("phoneNumber", "13800000000"), PersonMcpTools.CREATE_FIELDS));
        assertThrows(ServiceException.class, () -> tools.requireBody(Map.of("email", "person@example.com"), PersonMcpTools.CREATE_FIELDS));
        assertThrows(ServiceException.class, () -> tools.requireBody(Map.of("phoneNumber", "13800000000"), PersonMcpTools.UPDATE_FIELDS));
        assertThrows(ServiceException.class, () -> tools.requireBody(Map.of("email", "person@example.com"), PersonMcpTools.UPDATE_FIELDS));
    }

    @Test
    void updateRequiresExplicitEmptyArraysToClearAssociations() {
        Map<String, Object> update = new LinkedHashMap<>();
        update.put("postIds", List.of());
        update.put("roleIds", List.of());
        update.put("businessDuties", List.of());
        assertDoesNotThrow(() -> tools.validateInput(update, false));

        update.put("postIds", null);
        assertThrows(ServiceException.class, () -> tools.validateInput(update, false));
    }

    @Test
    void extensionDatesAndStringIdsAreValidatedBeforeControllerCall() {
        Map<String, Object> ext = new LinkedHashMap<>();
        ext.put("hireDate", null);
        ext.put("groupId", "10001");
        Map<String, Object> update = new LinkedHashMap<>();
        update.put("ext", ext);
        assertDoesNotThrow(() -> tools.validateInput(update, false));
        assertDoesNotThrow(() -> tools.validateIds(update));

        ext.put("hireDate", "20-11-2026");
        assertThrows(ServiceException.class, () -> tools.validateInput(update, false));
        ext.put("hireDate", null);
        ext.put("groupId", 10001L);
        assertThrows(ServiceException.class, () -> tools.validateIds(update));
    }

    @Test
    void listProjectionNeverReturnsAFullPhoneEvenWhenRestViewPermissionAllowsIt() {
        Map<String, Object> row = Map.of(
            "user_id_text", "1793602859000",
            "job_no", "000123",
            "name", "示例员工",
            "phone_number", "13800001234",
            "phone_masked", "13800001234");

        Map<String, Object> projection = tools.listProjection(row);

        org.junit.jupiter.api.Assertions.assertEquals("138****1234", projection.get("phoneMasked"));
        assertThrows(ServiceException.class, () -> tools.requireBody(Map.of("email", "person@example.com"), PersonMcpTools.CREATE_FIELDS));
    }

    @Test
    void detailProjectionNeverReturnsRawContactOrPrivateFields() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("user_id", 1793602859000L);
        row.put("user_name", "000123");
        row.put("nick_name", "示例员工");
        row.put("phone_number", "13800001234");
        row.put("phone_masked", "13800001234");
        row.put("email", "person@example.com");
        row.put("cert_no", "110101199001010011");
        row.put("bank_card_no", "6222000000000000");
        row.put("address", "示例地址");
        row.put("social_amount", 1200);

        Map<String, Object> projection = tools.detailProjection(row);

        org.junit.jupiter.api.Assertions.assertEquals("138****1234", projection.get("phoneMasked"));
        org.junit.jupiter.api.Assertions.assertFalse(projection.containsKey("email"));
        org.junit.jupiter.api.Assertions.assertFalse(projection.containsKey("certNo"));
        org.junit.jupiter.api.Assertions.assertFalse(projection.containsKey("bankCardNo"));
        org.junit.jupiter.api.Assertions.assertFalse(projection.containsKey("address"));
        org.junit.jupiter.api.Assertions.assertFalse(projection.containsKey("socialAmount"));
    }
}
