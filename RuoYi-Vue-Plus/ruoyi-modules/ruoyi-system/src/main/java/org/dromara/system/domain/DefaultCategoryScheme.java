/*
 * 文件用途：定义业务档案默认分类类型的存储约定。
 * 文件版本：1.0.0
 * 功能目的：区分从未设置、已选择全部授权分类和已选择具体类型。
 * 设计思路：沿用原参数键；数字类型 ID 继续生效，使用独立值记录明确选择的全部。
 * 实现方法：读取时将存储值解析为设置状态和授权查询所需的类型 ID。
 * 关键约束：历史空值和初始化空值表示未设置；明确选择全部也必须保存。
 * 依赖与引用：Docs/地基/分类引用与人员分类权限.md
 * 初始开发人员：Codex（智能体）
 * 初始开发时间：2026-12-07
 * 当前责任人：项目维护人员
 * 最近修改人员：Codex（智能体）
 * 最近修改时间：2026-12-07
 * 修改标记：ZY-ERP-20261207-档案首次配置分类类型
 * 测试范围与记录位置：Docs/项目记录/测试与验收清单.md
 */
package org.dromara.system.domain;

import java.util.Objects;

public record DefaultCategoryScheme(String schemeId, boolean configured) {

    private static final String ALL = "ALL";

    /** 明确选择全部时，保留已设置状态但不向下游查询传递任何类型 ID。 */
    public static DefaultCategoryScheme from(String stored) {
        String value = Objects.toString(stored, "").trim();
        return new DefaultCategoryScheme(ALL.equals(value) ? "" : value, !value.isEmpty());
    }

    /** 调用方须先校验非空类型 ID；空字符串是用户明确选择全部。 */
    public static String storedValue(String schemeId) {
        return schemeId.isEmpty() ? ALL : schemeId;
    }
}
