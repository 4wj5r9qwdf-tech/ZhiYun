/*
 * 修改标记：ZY-ERP-20261221-统一投产，隔离客户与自主订单来源
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 最近测试时间：2026-12-21
 * 测试人员：待确认（Codex 自动化验证）
 * 测试状态：本地回归范围和结果见生产计划任务记录
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员：JY
 * 初始开发时间：2026-12-21
 * 文件版本：1.0.0
 * 文件用途：自主订单和投产计划按原规格只读展示后补 SKU。
 * 功能目的：未发码的历史规格可识别匹配编码，并保留订单及投产快照。
 * 设计思路：使用现有分类授权和实际历史配套比对，逐行回填展示数据。
 * 实现方法：只对未记录编码的行查主数据，套装比较全部原子款、色码与件数。
 * 关键约束：历史配套不匹配时保持空；补充结果不得写入单据。
 * 依赖与引用：SelfOrderController、SelfOrderProductionSource、CategoryAccessService。
 * 当前责任人：JY
 */
package org.dromara.web.service;

import org.dromara.common.json.utils.JsonUtils;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class SelfOrderSkuDisplay {
    private SelfOrderSkuDisplay() {}

    /** 父款和所有子款均须在员工的款式分类范围。SQL 的父款别名固定为 s。 */
    public static void appendStyleScope(CategoryAccessService categories, StringBuilder query, List<Object> args) {
        var scope=categories.scope();
        query.append(" AND (");
        categories.appendScope(query,args,"s.category_id",scope);
        query.append("""
            ) AND NOT EXISTS (
                SELECT 1 FROM rd_style_member m JOIN rd_style child ON child.style_id=m.child_id
                WHERE m.style_id=s.style_id AND NOT (
            """);
        categories.appendScope(query,args,"child.category_id",scope);
        query.append("))");
    }

    /** 传入待补的展示行副本，原字段保持空，以单独的字段显示当前编码。 */
    public static void supplement(JdbcTemplate jdbc, CategoryAccessService categories, List<Map<String,Object>> missing) {
        if (missing.isEmpty()) return;
        // SKU 配套使用数组，订单配套使用具名字段。逐项转为相同数组后按子款主键比较。
        var query = new StringBuilder("""
            SELECT line.ordinality AS position,h.id::text AS id,h.code
            FROM ROWS FROM (jsonb_to_recordset(?::jsonb) AS ("styleId" bigint,"specKey" text,configuration jsonb))
                 WITH ORDINALITY AS line
            JOIN rd_style_sku h ON h.style_id=line."styleId" AND h.spec_key=line."specKey"
            JOIN rd_style s ON s.style_id=h.style_id
            WHERE (h.spec_key LIKE 'single:%' OR (
                h.spec_key LIKE 'set:%' AND h.set_items<>'[]'::jsonb
                AND CASE WHEN jsonb_typeof(line.configuration)='array' THEN
                    (SELECT jsonb_agg(jsonb_build_array(item->>'childId',item->>'colorId',item->>'sizeId',item->>'quantity')
                     ORDER BY item->>'childId') FROM jsonb_array_elements(line.configuration) AS item) END
                    = (SELECT jsonb_agg(jsonb_build_array(item->>0,item->>1,item->>2,item->>3)
                        ORDER BY item->>0) FROM jsonb_array_elements(h.set_items) AS item)
            ))
            """);
        var args = new ArrayList<Object>();
        args.add(JsonUtils.toJsonString(missing));
        appendStyleScope(categories,query,args);
        // 同一规格可以有多份不同历史配套，序号确保只补到核对通过的那一行。
        for (var row : jdbc.queryForList(query.toString(),args.toArray())) {
            int index = ((Number)row.get("position")).intValue()-1;
            missing.get(index).put("supplementedSku",Map.of("id",row.get("id"),"code",row.get("code")));
        }
    }
}
