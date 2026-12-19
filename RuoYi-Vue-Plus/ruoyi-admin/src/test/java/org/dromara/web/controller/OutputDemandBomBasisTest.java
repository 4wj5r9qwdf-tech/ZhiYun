/*
 * 文件用途：回归投产用料依据和正式物料需求之间的 BOM 版本一致性。
 * 文件版本：1.0.0
 * 功能目的：确认发布新版本后，预览、保存和重算仍能追溯投产采用的 BOM。
 * 设计思路：用真实 PostgreSQL 及 Java 算料服务验证版本、需求数量和回读。
 * 实现方法：生成投产用料快照，在发布第二版后调用需求算料。
 * 关键约束：测试仅连接显式启用的本机测试库，专用资料在同一事务回滚。
 * 依赖与引用：sql/初始化ERP开发库.sql；Docs/功能任务/ZY-ERP-20261117-物料需求计划.md
 * 初始开发人员：待确认
 * 初始开发时间：2026-12-19
 * 当前责任人：待确认
 * 最近修改人员：待确认
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-投产算料依据，回归投产 BOM 版本一致性。
 * 最近测试时间：2026-12-19
 * 测试人员：待确认
 * 测试状态：隔离 PostgreSQL 定向回归。
 * 测试范围与记录位置：Docs/项目记录/2026-12-19-投产算料依据.md
 */
package org.dromara.web.controller;

import cn.hutool.extra.spring.SpringUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.web.service.CategoryAccessService;
import org.dromara.web.service.MaterialDemandPlanService;
import org.dromara.web.service.OrderMaterialCalculation;
import org.dromara.web.service.ProductionPlanMaterialService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "ZY_OUTPUT_DEMAND_TEST_DB", matches = "1")
class OutputDemandBomBasisTest {
    @Test
    void outputDemandContinuesToUseTheSavedVersionAfterAnotherRelease() {
        inRollbackTransaction(fixture -> {
            var source = fixture.source(Map.of(), Map.of());
            long v1 = fixture.publish(fixture.styleId, 1, 1);
            long output = fixture.output(source, true);
            // 历史快照只有 rows.bomVersions 时仍能追溯至已保存的版本。
            fixture.jdbc.update("UPDATE biz_production_plan SET document=document #- '{materialPlan,bomReferences}' WHERE id=?", output);
            long v2 = fixture.publish(fixture.styleId, 2, 2);
            var preview = fixture.demands.previewCalculation(source.orderId, output);
            assertPreview(preview, v1, 10);
            long demand = fixture.demands.ensureDraftForOutput(source.orderId, output);
            fixture.demands.calculateFromOrder(demand, source.orderId, 1, preview.get("calculationBasis").toString());
            assertPersisted(fixture.demands.detail(demand, false), v1, "1", "10");

            // 排期使到料快照待核对时，算料仍可使用投产范围未变的独立依据。
            fixture.jdbc.update("""
                UPDATE biz_production_plan SET document=(document - 'materialBasis')
                    || jsonb_build_object('demandBomBasis',document->'materialBasis') WHERE id=?
                """, output);
            // 同一投产范围重算仍取 V1；同一订单的独立需求正常采用最新发布版。
            fixture.demands.calculateFromOrder(demand, source.orderId, 2);
            assertPersisted(fixture.demands.detail(demand, false), v1, "1", "10");
            assertPreview(fixture.demands.previewCalculation(source.orderId, null), v2, 20);

            // 重新保存版本依据才改变投产需求；旧试算不能覆盖需求已保存的明细。
            fixture.replaceOutputBasis(output, source);
            assertThrows(ServiceException.class, () -> fixture.demands.calculateFromOrder(demand, source.orderId, 3,
                preview.get("calculationBasis").toString()));
            assertPersisted(fixture.demands.detail(demand, false), v1, "1", "10");
            fixture.demands.calculateFromOrder(demand, source.orderId, 3);
            assertPersisted(fixture.demands.detail(demand, false), v2, "2", "20");
        });
    }

    @Test
    void firstCalculationWithoutBasisWorksAndInvalidSavedBasisIsRejected() {
        inRollbackTransaction(fixture -> {
            var source = fixture.source(Map.of(), Map.of());
            long v1 = fixture.publish(fixture.styleId, 1, 1);
            long output = fixture.output(source, false);
            assertPreview(fixture.demands.previewCalculation(source.orderId, output), v1, 10);
            fixture.replaceOutputBasis(output, source);

            // 编辑投产范围后可保留旧明细备查，清除有效标记即不能生成正式需求。
            fixture.jdbc.update("UPDATE biz_production_plan SET document=document - 'materialBasis' WHERE id=?", output);
            assertTrue(assertThrows(ServiceException.class, () -> fixture.demands.previewCalculation(source.orderId, output))
                .getMessage().contains("投产用料依据已失效"));

            // 错误地保留了其他款式的已发布版本时，不能以本款最新版本补齐。
            fixture.replaceOutputBasis(output, source);
            long otherStyle = fixture.createStyle("OTHER", "single");
            long otherBom = fixture.publishForStyle(otherStyle, otherStyle, 1, 2);
            fixture.jdbc.update("""
                UPDATE biz_production_plan SET document=jsonb_set(document,'{materialPlan,rows,0,bomVersions}',?::jsonb) WHERE id=?
                """, JsonUtils.toJsonString(List.of(String.valueOf(otherBom))), output);
            assertTrue(assertThrows(ServiceException.class, () -> fixture.demands.previewCalculation(source.orderId, output))
                .getMessage().contains("缺少投产 BOM 版本"));

            // 版本主键无法解析时，应提示重带用料而不是生成混合版本的明细。
            fixture.jdbc.update("""
                UPDATE biz_production_plan SET document=document #- '{materialPlan,rows,0,bomVersions}' WHERE id=?
                """, output);
            assertTrue(assertThrows(ServiceException.class, () -> fixture.demands.previewCalculation(source.orderId, output))
                .getMessage().contains("缺少有效 BOM 版本"));
        });
    }

    @Test
    void setDemandUsesTheSavedParentBomAndExpandedChildQuantity() {
        inRollbackTransaction(fixture -> {
            long child = fixture.createStyle("CHILD", "single");
            long spec = fixture.createSet(child);
            long color = fixture.jdbc.queryForObject("SELECT color_id FROM rd_style_color WHERE style_id=?", Long.class, child);
            long size = fixture.jdbc.queryForObject("SELECT size_id FROM rd_style_size WHERE style_id=?", Long.class, child);
            var configuration = List.of(Map.of("childId", String.valueOf(child), "colorId", String.valueOf(color),
                "sizeId", String.valueOf(size), "quantity", 2));
            var source = fixture.source(Map.of("setSpecId", spec, "configuration", configuration), Map.of("setSpecId", spec));
            long v1 = fixture.publish(child, 1, 1);
            long output = fixture.output(source, true);
            fixture.publish(child, 2, 2);

            // 10 套 × 每套 2 件 × V1 每件 1 米；父款版本与实际子款配套同时保留。
            var preview = fixture.demands.previewCalculation(source.orderId, output);
            assertPreview(preview, v1, 20);
            long demand = fixture.demands.ensureDraftForOutput(source.orderId, output);
            fixture.demands.calculateFromOrder(demand, source.orderId, 1, preview.get("calculationBasis").toString());
            var saved = fixture.demands.detail(demand, false);
            assertPersisted(saved, v1, "1", "20");
            var item = firstItem(saved);
            assertEquals(String.valueOf(child), item.get("childStyleId"));
            assertEquals(String.valueOf(color), item.get("colorId"));
            assertEquals(String.valueOf(size), item.get("sizeId"));
            assertEquals("测试配色 / 测试尺码", item.get("setSpecName"));
        });
    }

    private static Map<?,?> firstItem(Map<String,Object> result) {
        return (Map<?,?>) ((List<?>) result.get("items")).getFirst();
    }

    private static void assertPreview(Map<String,Object> result, long bom, int quantity) {
        var item = firstItem(result);
        assertEquals(BigDecimal.valueOf(quantity), item.get("originalQuantity"));
        assertEquals(bom, item.get("bomId"));
    }

    private static void assertPersisted(Map<String,Object> result, long bom, String version, String quantity) {
        var item = firstItem(result);
        assertEquals(quantity, item.get("originalRaw"));
        assertEquals(version, item.get("bomVersion"));
        assertEquals(String.valueOf(bom), item.get("bomId"));
    }

    private void inRollbackTransaction(Consumer<Fixture> body) {
        var env = System.getenv();
        assertTrue(Set.of("127.0.0.1", "localhost", "::1").contains(env.get("DB_HOST")));
        var datasource = new DriverManagerDataSource("jdbc:postgresql://" + env.get("DB_HOST") + ":" + env.get("DB_PORT")
            + "/" + env.get("DB_NAME"), env.get("DB_USER"), env.get("DB_PASSWORD"));
        var jdbc = new JdbcTemplate(datasource);
        var categories = mock(CategoryAccessService.class);
        when(categories.categoryAllowed(anyLong())).thenReturn(true);
        var mapper = JsonMapper.builder().findAndAddModules().build();
        var boms = new StyleBomController(jdbc, categories);
        var demands = new MaterialDemandPlanService(jdbc, new OrderMaterialCalculation(jdbc, boms));
        var materials = new ProductionPlanMaterialService(jdbc, boms, mapper);
        try (var spring = mockStatic(SpringUtil.class); var login = mockStatic(LoginHelper.class);
             var audit = mockStatic(BusinessAudit.class)) {
            spring.when(() -> SpringUtil.getBean(JsonMapper.class)).thenReturn(mapper);
            login.when(LoginHelper::getUserId).thenReturn(1L);
            new TransactionTemplate(new DataSourceTransactionManager(datasource)).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                body.accept(fixture(jdbc, demands, materials));
            });
        }
    }

    private Fixture fixture(JdbcTemplate jdbc, MaterialDemandPlanService demands, ProductionPlanMaterialService materials) {
        // 从标准建库资料创建独立的款式和用料档案，各测试在事务内选择业务场景。
        long scheme = jdbc.queryForObject("""
            INSERT INTO base_category_scheme(scheme_code,scheme_name)
            VALUES ('QA-BOM','【测试】用料分类') RETURNING scheme_id
            """, Long.class);
        long category = jdbc.queryForObject("""
            INSERT INTO base_category(scheme_id,category_code,category_name)
            VALUES (?,'QA-BOM','【测试】用料') RETURNING category_id
            """, Long.class, scheme);
        long style = jdbc.queryForObject("""
            INSERT INTO rd_style(internal_code,style_name,category_id,create_by)
            VALUES ('QA-BOM','【测试】款式',?,1) RETURNING style_id
            """, Long.class, category);
        long unit = jdbc.queryForObject("SELECT unit_id FROM base_unit WHERE unit_name='米'", Long.class);
        long material = jdbc.queryForObject("""
            INSERT INTO inv_material(material_code,material_name,category_id,inventory_unit_id)
            VALUES ('QA-BOM','【测试】面布',?,?) RETURNING material_id
            """, Long.class, category, unit);
        return new Fixture(jdbc, demands, materials, category, style, material, unit);
    }

    private record Source(long orderId, Map<String,Object> order, List<Map<String,Object>> outputGroups) {}

    private record Fixture(JdbcTemplate jdbc, MaterialDemandPlanService demands, ProductionPlanMaterialService materials,
                           long category, long styleId, long material, long unit) {
        Source source(Map<String,Object> orderFields, Map<String,Object> outputFields) {
            // 投产通过同一 PO 和行键追溯订单规格，使用实际投产数量。
            long order = OrderTestFixtures.approvedOrder(jdbc);
            String key = UUID.randomUUID().toString();
            var orderLine = new HashMap<String,Object>(Map.of("key", key, "styleId", String.valueOf(styleId),
                "styleName", "QA-BOM · 【测试】款式", "quantity", 10));
            orderLine.putAll(orderFields);
            var orderDocument = Map.<String,Object>of("pos", List.of(Map.of("number", "QA", "lines", List.of(orderLine))));
            jdbc.update("UPDATE biz_customer_order SET document=?::jsonb WHERE id=?", JsonUtils.toJsonString(orderDocument), order);
            var outputLine = new HashMap<String,Object>(Map.of("lineKey", key, "styleId", String.valueOf(styleId), "production", 10));
            outputLine.putAll(outputFields);
            var groups = List.<Map<String,Object>>of(Map.of("poNumber", "QA", "lines", List.of(outputLine)));
            return new Source(order, orderDocument, groups);
        }

        private Map<String,Object> outputDocument(Source source, boolean saveBasis) {
            var document = new HashMap<String,Object>(Map.of("groups", source.outputGroups));
            if (saveBasis) {
                var basis = materials.preview(source.order, source.outputGroups, List.of(), List.of(), false);
                assertTrue(basis.issues().isEmpty());
                document.put("materialPlan", basis);
                document.put("materialBasis", basis.basis());
            }
            return document;
        }

        long output(Source source, boolean saveBasis) {
            return jdbc.queryForObject("""
                INSERT INTO biz_production_plan(plan_no,order_id,order_revision,po_number,status,document,created_by,updated_by)
                VALUES (?, ?,1,'QA','confirmed',?::jsonb,1,1) RETURNING id
                """, Long.class, "QA-PP-" + source.orderId, source.orderId,
                JsonUtils.toJsonString(outputDocument(source, saveBasis)));
        }

        void replaceOutputBasis(long output, Source source) {
            jdbc.update("UPDATE biz_production_plan SET revision=revision+1,document=?::jsonb WHERE id=?",
                JsonUtils.toJsonString(outputDocument(source, true)), output);
        }

        long createStyle(String code, String productionMode) {
            return jdbc.queryForObject("""
                INSERT INTO rd_style(internal_code,style_name,category_id,create_by,production_mode)
                VALUES (?,'【测试】款式',?,1,?) RETURNING style_id
                """, Long.class, "QA-BOM-" + code, category, productionMode);
        }

        long createSet(long child) {
            jdbc.update("UPDATE rd_style SET production_mode='combined' WHERE style_id=?", styleId);
            jdbc.update("INSERT INTO rd_style_member(style_id,child_id,role_name,quantity,sort_order) VALUES (?,?,'上衣',2,1)",
                styleId, child);
            long color = jdbc.queryForObject("""
                INSERT INTO base_color(color_code,color_name) VALUES ('QA-BOM','测试红') RETURNING color_id
                """, Long.class);
            long size = jdbc.queryForObject("INSERT INTO sys_size(name) VALUES ('测试大码') RETURNING id", Long.class);
            jdbc.update("INSERT INTO rd_style_color(style_id,color_id) VALUES (?,?)", child, color);
            jdbc.update("INSERT INTO rd_style_size(style_id,size_id) VALUES (?,?)", child, size);
            long spec = jdbc.queryForObject("""
                INSERT INTO rd_style_set_spec(style_id,color_name,size_name)
                VALUES (?,'测试配色','测试尺码') RETURNING id
                """, Long.class, styleId);
            jdbc.update("INSERT INTO rd_style_set_spec_item(spec_id,child_id,color_id,size_id) VALUES (?,?,?,?)",
                spec, child, color, size);
            return spec;
        }

        long publish(long child, int version, int usage) {
            return publishForStyle(styleId, child, version, usage);
        }

        private long publishForStyle(long owner, long child, int version, int usage) {
            var rule = new StyleBomController.Rule(child, "面布", UUID.randomUUID(), "面布", null, null, material,
                null, null, BigDecimal.valueOf(usage), false, "", unit, BigDecimal.ONE);
            var saved = new StyleBomController.SavedRule(rule, "【测试】面布", String.valueOf(unit), "米", "",
                "【测试】分类", "", "米", BigDecimal.ONE);
            return jdbc.queryForObject("""
                INSERT INTO rd_style_bom(bom_code,style_id,version,status,rules)
                VALUES (?, ?, ?, 'released', ?::jsonb) RETURNING id
                """, Long.class, "QA-BOM-" + owner + "-" + version, owner, version, JsonUtils.toJsonString(List.of(saved)));
        }
    }
}
