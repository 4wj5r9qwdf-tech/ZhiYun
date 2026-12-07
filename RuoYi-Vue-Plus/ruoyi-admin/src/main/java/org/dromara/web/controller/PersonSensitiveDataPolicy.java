/*
 * 文件用途：集中声明人员档案中的敏感字段及读写载荷规则。
 * 文件版本：1.0.0
 * 功能目的：让人员 REST 列表、详情、新增、修改与导出统一遵守敏感信息权限。
 * 设计思路：敏感查看与敏感编辑分开授权；此类只描述字段集合和纯数据变换，当前员工权限由控制器校验。
 * 实现方法：按请求字段名判断是否触及敏感信息，并在无查看权限时清空数据库投影中的敏感字段。
 * 关键约束：未知字段不被本类默认为敏感字段；调用方仍须执行普通功能权限、数据范围和业务校验。
 * 依赖与引用：PersonController.java；Docs/地基/权限与组织树.md；Docs/API/人员信息API.md
 * 最近修改时间：2026-12-01；AI辅助工具：Codex。
 */
package org.dromara.web.controller;

import java.util.Map;
import java.util.Set;

/** 人员敏感字段规则纯函数。 / Pure field policy for sensitive personnel data. */
public final class PersonSensitiveDataPolicy {

    /** REST 请求中的敏感主档字段。 / Sensitive user-table request fields. */
    public static final Set<String> REQUEST_USER_FIELDS = Set.of("phoneNumber", "email");

    /** REST 请求中的敏感扩展档案字段。 / Sensitive extension request fields. */
    public static final Set<String> REQUEST_EXTENSION_FIELDS = Set.of(
        "maritalStatus", "certType", "certNo", "nation", "birthDate", "nativePlace", "address",
        "certExpireDate", "bankCardNo", "hasSocial", "socialAmount", "socialSubsidy",
        "hasCommercial", "commercialType", "socialCheckDate");

    /** 数据库详情投影中受敏感查看权限保护的列。 / Database projection columns protected by sensitive-view permission. */
    private static final Set<String> DATABASE_FIELDS = Set.of(
        "phone_number", "email", "marital_status", "cert_type", "cert_no", "nation", "birth_date",
        "native_place", "address", "cert_expire_date", "bank_card_no", "has_social", "social_amount",
        "social_subsidy", "has_commercial", "commercial_type", "social_check_date");

    private PersonSensitiveDataPolicy() {
    }

    /** 新增时只有实际填写了敏感值才要求敏感编辑权限；更新时字段出现即表示明确变更，包括清空。 / On create, require permission only for non-empty private values; on update, presence means an intentional change, including clearing. */
    public static boolean hasSensitiveInput(Map<String, Object> body, boolean update) {
        if (body == null) return false;
        for (String field : REQUEST_USER_FIELDS) {
            if (body.containsKey(field) && (update || hasValue(body.get(field)))) return true;
        }
        Object rawExtension = body.get("ext");
        if (rawExtension instanceof Map<?, ?> extension) {
            for (String field : REQUEST_EXTENSION_FIELDS) {
                if (extension.containsKey(field) && (update || hasValue(extension.get(field)))) return true;
            }
        }
        return false;
    }

    /** 无敏感查看权时清空 SQL 行中的个人敏感字段，避免原始值进入 JSON 序列化。 / Remove private values from the SQL row before JSON serialization when the caller lacks view permission. */
    public static void redactDatabaseFields(Map<String, Object> row) {
        DATABASE_FIELDS.forEach(field -> {
            if (row.containsKey(field)) row.put(field, null);
        });
    }

    private static boolean hasValue(Object value) {
        if (value == null) return false;
        if (value instanceof CharSequence text) return !text.toString().isBlank();
        if (value instanceof Map<?, ?> map) return !map.isEmpty();
        if (value instanceof Iterable<?> iterable) return iterable.iterator().hasNext();
        return true;
    }
}
