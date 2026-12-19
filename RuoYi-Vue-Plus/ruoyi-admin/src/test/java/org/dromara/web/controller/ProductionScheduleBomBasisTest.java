/*
 * 文件用途：验证独立排期保存时保留投产需求的 BOM 依据
 * 文件版本：1.0.0
 * 功能目的：排期待核对时，投产范围未变仍能追溯原 BOM，范围变化后必须重算。
 * 设计思路：通过真实 BOM、投产、到料、排期与外协保存，在隔离 PostgreSQL 核对依据和用量。
 * 实现方法：发布两个不同用量版本，执行控制器保存并回读数据库快照。
 * 关键约束：仅用专用临时库及测试数据，所有业务写入随测试事务回滚。
 * 依赖与引用：ProductionPlanController、ProductionPlanMaterialService、sql/初始化ERP开发库.sql。
 * 初始开发人员：待确认
 * 初始开发时间：2026-12-19
 * 当前责任人：待确认
 * 最近修改人员：待确认
 * 最近修改时间：2026-12-19
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261219-投产算料依据，验证排期后原用料依据可回读。
 * 最近测试时间：2026-12-19
 * 测试人员：待确认
 * 测试状态：隔离 PostgreSQL 定向回归通过。
 * 测试范围与记录位置：本类；Docs/项目记录/2026-12-19-投产算料依据.md。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.extra.spring.SpringUtil;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.web.service.CategoryAccessService;
import org.dromara.web.service.ProductionPlanMaterialService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "ZY_OUTPUT_DEMAND_TEST_DB", matches = "1")
class ProductionScheduleBomBasisTest {
    private static final String LINE = "1a048669-be3c-4331-bc7a-67a6102d2119";
    private static final String DUE = "2027-01-05";

    @Test
    void scheduleKeepsSavedBomUntilOutputQuantityChangesOrArrivalIsRecalculated() {
        inRollbackTransaction(f -> {
            long v1 = f.publish(1, 1);
            long output = f.output();
            var previewV1 = f.preview(output, 1, 10);
            long arrival = f.saveArrival(output, null, 1, 10, previewV1.basis());
            f.assertSnapshot(output, v1, "10", previewV1.basis());
            assertNotNull(f.field(output, "groups.0.materialRisks"));
            long v2 = f.publish(2, 2);
            assertNotEquals(previewV1.basis(), f.preview(output, 2, 10).basis());

            // 模拟旧版保存的结构。排期应能从仍有效的 materialBasis 保留原版本。
            f.jdbc.update("UPDATE biz_production_plan SET document=document-'demandBomBasis' WHERE id=?", output);
            long schedule = f.saveSchedule(output, null, 2);
            assertNull(f.field(output, "materialBasis"));
            assertNull(f.field(output, "groups.0.materialRisks"));
            assertNotNull(f.field(output, "materialPlan.basis"));
            assertEquals(previewV1.basis(), f.field(output, "demandBomBasis"));
            f.assertSnapshot(output, v1, "10", null);

            f.saveSchedule(output, schedule, 3);
            assertEquals(previewV1.basis(), f.field(output, "demandBomBasis"));
            f.saveOutsourcing(output, 4);
            assertEquals(previewV1.basis(), f.field(output, "demandBomBasis"));
            f.production.saveOutput(output, outputInput(5, 10));
            assertEquals(previewV1.basis(), f.field(output, "demandBomBasis"));
            assertNull(f.field(output, "materialBasis"));

            // 实际投产量发生变化后，旧明细供核对，旧依据不能继续使用。
            f.production.saveOutput(output, outputInput(6, 12));
            assertNull(f.field(output, "demandBomBasis"));
            f.assertSnapshot(output, v1, "10", null);
            var previewV2 = f.preview(output, 7, 12);
            f.saveArrival(output, arrival, 7, 12, previewV2.basis());
            f.assertSnapshot(output, v2, "24", previewV2.basis());
            assertNull(f.field(output, "demandBomBasis"));
        });
    }

    @Test
    void scheduleDoesNotPromoteAnInvalidSavedBasis() {
        inRollbackTransaction(f -> {
            f.publish(1, 1);
            long output = f.output();
            f.saveArrival(output, null, 1, 10, f.preview(output, 1, 10).basis());
            // 模拟本来失效的旧依据，保存排期时不得为它重新生成可用标志。
            f.jdbc.update("""
                UPDATE biz_production_plan SET document=jsonb_set(document,'{materialBasis}','"invalid"'::jsonb) WHERE id=?
                """, output);
            f.saveSchedule(output, null, 2);
            assertNull(f.field(output, "materialBasis"));
            assertNull(f.field(output, "demandBomBasis"));
            assertNotNull(f.field(output, "materialPlan.basis"));
        });
    }

    private static ProductionPlanController.OutputInput outputInput(Integer revision, int quantity) {
        var line = new ProductionPlanController.Quantity(LINE, quantity, 0);
        var group = new ProductionPlanController.OutputGroup("QA", null, DUE, List.of(line));
        return new ProductionPlanController.OutputInput(revision, List.of(group), "quantity", null, null);
    }

    private record Fixture(JdbcTemplate jdbc, ProductionPlanController production, long order, long style,
                           long material, long unit) {
        long publish(int version, int usage) {
            var rule = new StyleBomController.Rule(style, "面布", UUID.randomUUID(), "面布", null, null, material,
                null, null, BigDecimal.valueOf(usage), false, "", unit, BigDecimal.ONE);
            var saved = new StyleBomController.SavedRule(rule, "【测试】面布", String.valueOf(unit), "米", "",
                "【测试】分类", "", "米", BigDecimal.ONE);
            return jdbc.queryForObject("""
                INSERT INTO rd_style_bom(bom_code,style_id,version,status,rules)
                VALUES (?, ?, ?, 'released', ?::jsonb) RETURNING id
                """, Long.class, "QA-SCHEDULE-BOM-" + version, style, version, JsonUtils.toJsonString(List.of(saved)));
        }

        long output() {
            return Long.parseLong(production.createOutput(order, outputInput(null, 10)).getData().get("id").toString());
        }

        String field(long output, String path) {
            return jdbc.queryForObject("SELECT document #>> ?::text[] FROM biz_production_plan WHERE id=?", String.class,
                "{" + path.replace('.', ',') + "}", output);
        }

        void assertSnapshot(long output, long bom, String quantity, String activeBasis) {
            assertEquals(String.valueOf(bom), field(output, "materialPlan.rows.0.bomVersions.0"));
            assertEquals(quantity, field(output, "materialPlan.rows.0.required"));
            assertEquals(activeBasis, field(output, "materialBasis"));
        }

        ProductionPlanController.OrderInput input(long output, int revision, int quantity, String basis,
                                                  List<ProductionPlanController.Outsourcing> outsourcing) {
            var line = new ProductionPlanController.Quantity(LINE, quantity, 0);
            var stages = JsonUtils.parseArray(field(output, "stages"), ProductionPlanController.Stage.class);
            var first = stages.getFirst();
            var date = LocalDate.of(2027, 1, 3);
            var group = new ProductionPlanController.GroupInput("QA", null, DUE, List.of(line),
                List.of(new ProductionPlanController.StageDates(first.key(), date, date)), date, outsourcing);
            return new ProductionPlanController.OrderInput(revision, List.of(group), stages, "split",
                null, List.of(), null, "", List.of(), basis, "quantity", null);
        }

        ProductionPlanMaterialService.Preview preview(long output, int revision, int quantity) {
            return production.previewMaterials(order, output, input(output, revision, quantity, null, null)).getData();
        }

        long saveArrival(long output, Long arrivalId, int revision, int quantity, String basis) {
            var request = new ProductionPlanController.WorkSave(arrivalId == null ? null : 1,
                input(output, revision, quantity, basis, null), null);
            var result = arrivalId == null ? production.createWork("arrival", output, request)
                : production.updateWork("arrival", arrivalId, request);
            return Long.parseLong(((Map<?, ?>) result.getData().get("workRecord")).get("id").toString());
        }

        long saveSchedule(long output, Long scheduleId, int revision) {
            var request = new ProductionPlanController.WorkSave(scheduleId == null ? null : 1,
                input(output, revision, 10, null, null), null);
            var result = scheduleId == null ? production.createWork("schedule", output, request)
                : production.updateWork("schedule", scheduleId, request);
            return Long.parseLong(((Map<?, ?>) result.getData().get("workRecord")).get("id").toString());
        }

        void saveOutsourcing(long output, int revision) {
            var allocation = new ProductionPlanController.Outsourcing("route", "", "", LINE, 1);
            var request = new ProductionPlanController.WorkSave(null,
                input(output, revision, 10, null, List.of(allocation)), "【测试】外协");
            production.createWork("outsourcing", output, request);
        }
    }

    private void inRollbackTransaction(Consumer<Fixture> body) {
        var env = System.getenv();
        assertTrue(Set.of("127.0.0.1", "localhost", "::1").contains(env.get("DB_HOST")));
        var dataSource = new DriverManagerDataSource("jdbc:postgresql://" + env.get("DB_HOST") + ":" + env.get("DB_PORT")
            + "/" + env.get("DB_NAME"), env.get("DB_USER"), env.get("DB_PASSWORD"));
        var jdbc = new JdbcTemplate(dataSource);
        var mapper = JsonMapper.builder().findAndAddModules().build();
        var boms = new StyleBomController(jdbc, new CategoryAccessService(jdbc));
        var production = new ProductionPlanController(jdbc, new ProductionPlanMaterialService(jdbc, boms, mapper), null);
        try (var spring = mockStatic(SpringUtil.class); var login = mockStatic(LoginHelper.class);
             var permission = mockStatic(StpUtil.class); var audit = mockStatic(BusinessAudit.class)) {
            spring.when(() -> SpringUtil.getBean(JsonMapper.class)).thenReturn(mapper);
            new TransactionTemplate(new DataSourceTransactionManager(dataSource)).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                long order = OrderTestFixtures.approvedOrder(jdbc);
                long actor = jdbc.queryForObject("SELECT created_by FROM biz_customer_order WHERE id=?", Long.class, order);
                login.when(LoginHelper::getUserId).thenReturn(actor);
                // 款式、物料和主单均使用本轮夹具数据。BOM 展开由真实服务处理。
                long scheme = jdbc.queryForObject("""
                    INSERT INTO base_category_scheme(scheme_code,scheme_name)
                    VALUES ('QA-SCHEDULE','【测试】排期分类') RETURNING scheme_id
                    """, Long.class);
                long category = jdbc.queryForObject("""
                    INSERT INTO base_category(scheme_id,category_code,category_name)
                    VALUES (?,'QA-SCHEDULE','【测试】物料') RETURNING category_id
                    """, Long.class, scheme);
                long style = jdbc.queryForObject("""
                    INSERT INTO rd_style(internal_code,style_name,category_id,create_by)
                    VALUES ('QA-SCHEDULE','【测试】款式',?,?) RETURNING style_id
                    """, Long.class, category, actor);
                long unit = jdbc.queryForObject("SELECT unit_id FROM base_unit WHERE unit_name='米'", Long.class);
                long material = jdbc.queryForObject("""
                    INSERT INTO inv_material(material_code,material_name,category_id,inventory_unit_id)
                    VALUES ('QA-SCHEDULE','【测试】面布',?,?) RETURNING material_id
                    """, Long.class, category, unit);
                jdbc.update("UPDATE biz_customer_order SET document=?::jsonb WHERE id=?", """
                    {"customerName":"【测试】客户","supply":"customer","pos":[{"number":"QA","due":"%s","lines":[
                        {"key":"%s","styleId":"%s","quantity":20}
                    ],"deliveries":[]}]}
                    """.formatted(DUE, LINE, style), order);
                body.accept(new Fixture(jdbc, production, order, style, material, unit));
            });
        }
    }
}
