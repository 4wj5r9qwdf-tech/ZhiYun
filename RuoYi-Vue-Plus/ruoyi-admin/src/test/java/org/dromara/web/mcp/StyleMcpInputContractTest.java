/*
 * 文件版本：1.0.0
 * 文件用途：验证款式 MCP DTO 前的递归输入契约。
 * 功能目的：拒绝数值 ID、未知嵌套字段和不完整的款式标量替换。
 * 设计思路：直接测试纯 Map 校验，不连接数据库或保存款式。
 * 实现方法：覆盖标量 ID、全量字段、成员、规格配对、附件和空集合形态。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/mcp/StyleMcpTools.java；Docs/API/款式档案API.md
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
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
 * 文件用途：验证款式 MCP DTO 前的递归输入契约。
 * 文件版本：1.0.0
 * 功能目的：拒绝数值 ID、未知嵌套字段和不完整的款式标量替换。
 * 设计思路：直接测试纯 Map 校验，不连接数据库或保存款式。
 * 实现方法：覆盖标量 ID、全量字段、成员、规格配对、附件和空集合形态。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/mcp/StyleMcpTools.java；Docs/API/款式档案API.md
 * 当前责任人：JY
 * 最近修改人员：Codex（智能体）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-11-21
 * 修改标记：ZY-ERP-20261121-款式 MCP 生产模式字段契约；覆盖嵌套对象字符串 ID 与适用范围
 * 最近测试时间：2026-11-21
 * 测试人员：Codex（智能体）
 * 测试状态：通过（5 项输入契约测试）
 */
package org.dromara.web.mcp;

import org.dromara.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StyleMcpInputContractTest {

    private final StyleMcpTools tools = new StyleMcpTools(null);

    @Test
    void createAcceptsStringIdsAndCompleteSpecificationArrays() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("styleCode", "ST001");
        body.put("name", "示例衬衣");
        body.put("categoryId", "10001");
        body.put("productionMode", "single");
        body.put("colorIds", List.of("20001"));
        body.put("sizeIds", List.of("30001"));
        body.put("excludedPairs", List.of());
        body.put("attachments", List.of(Map.of("ossId", "40001", "category", "style_image")));
        assertDoesNotThrow(() -> tools.styleBody(body, true));

        body.put("categoryId", 10001L);
        assertThrows(ServiceException.class, () -> tools.styleBody(body, true));
    }

    @Test
    void updateRequiresCompleteScalarSnapshotAndAllowsAssociationOmission() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("styleCode", "ST001");
        body.put("name", "示例衬衣");
        body.put("customerId", null);
        body.put("categoryId", "10001");
        body.put("season", null);
        body.put("description", null);
        body.put("coverOssId", null);
        body.put("remark", null);
        body.put("productionMode", "single");
        body.put("sameHanger", false);
        assertDoesNotThrow(() -> tools.styleBody(body, false));
        body.remove("remark");
        assertThrows(ServiceException.class, () -> tools.styleBody(body, false));
    }

    @Test
    void rejectsNumericNestedIdsAndUnknownSensitiveFields() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("styleCode", "ST001");
        body.put("name", "示例套装");
        body.put("categoryId", "10001");
        body.put("productionMode", "combined");
        body.put("members", List.of(Map.of("childId", 20001L, "roleName", "上衣", "quantity", 1)));
        assertThrows(ServiceException.class, () -> tools.styleBody(body, true));

        body.put("members", List.of(Map.of("childId", "20001", "roleName", "上衣", "quantity", 1)));
        body.put("certNo", "private");
        assertThrows(ServiceException.class, () -> tools.styleBody(body, true));
    }

    @Test
    void rejectsPartialStyleSpecificationCollections() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("styleCode", "ST001");
        body.put("name", "示例衬衣");
        body.put("categoryId", "10001");
        body.put("colorIds", List.of());
        assertThrows(ServiceException.class, () -> tools.styleBody(body, true));
    }

    @Test
    void rejectsSingleStyleSpecificationsForSetProductionModes() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("styleCode", "ST001");
        body.put("name", "示例套装");
        body.put("categoryId", "10001");
        body.put("productionMode", "combined");
        body.put("colorIds", List.of());
        body.put("sizeIds", List.of());
        body.put("excludedPairs", List.of());
        assertThrows(ServiceException.class, () -> tools.styleBody(body, true));
    }

    @Test
    void setSpecificationStatusAcceptsBooleanOnly() {
        Map<String,Object> specification = new LinkedHashMap<>(Map.of(
            "colorName","藏蓝","sizeName","M","items",List.of(Map.of("childId","20","colorId","30","sizeId","40"))
        ));
        var body = Map.<String,Object>of("styleCode","SET1","name","套装","categoryId","10","productionMode","separate",
            "setSpecs",List.of(specification));
        assertDoesNotThrow(()->tools.styleBody(body,true));
        specification.put("disabled",true);
        assertDoesNotThrow(()->tools.styleBody(body,true));
        specification.put("disabled","true");
        assertThrows(ServiceException.class,()->tools.styleBody(body,true));
    }

    @Test
    void acceptsMeasurementsAndRejectsInvalidNestedInput() {
        Map<String,Object> body = new LinkedHashMap<>(Map.of("styleCode","ST001","name","测试","categoryId","10001","productionMode","single"));
        var cell = Map.of("sizeId","30001","standard",68.5,"minusTolerance",0);
        var point = Map.of("id","length","name","衣长","method","肩点到下摆","values",List.of(cell));
        body.put("measurements",Map.of("unit","cm","points",List.of(point)));
        assertDoesNotThrow(() -> tools.styleBody(body,true));
        body.put("measurements",Map.of("unit","cm","points",List.of(Map.of("id","length","name","衣长","values",List.of(Map.of("sizeId",30001,"standard",68))))));
        assertThrows(ServiceException.class,()->tools.styleBody(body,true));
        body.put("measurements",Map.of("unit","cm","points",List.of(Map.of("id","length","name","衣长","values",List.of(Map.of("sizeId","30001","standard","68"))))));
        assertThrows(ServiceException.class,()->tools.styleBody(body,true));
        body.put("measurements",Map.of("unit","cm","points",List.of(Map.of("id","length","name","衣长","bad",true))));
        assertThrows(ServiceException.class,()->tools.styleBody(body,true));
        body.put("measurements",Map.of("unit","cm","points",List.of(point)));
        body.put("productionMode","combined");
        assertThrows(ServiceException.class,()->tools.styleBody(body,true));
    }
}
