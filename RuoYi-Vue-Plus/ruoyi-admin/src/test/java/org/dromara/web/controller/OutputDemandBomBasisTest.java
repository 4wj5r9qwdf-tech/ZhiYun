/*
 * 修改标记：ZY-ERP-20261221-自主投产物料需求，覆盖自主投产先审核、有效需求唯一与历史套装配套。
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 测试人员：待确认（Codex 自动化验证）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 测试状态：后端结果见本次统一投产组合验证。
 * 文件用途：回归投产用料依据和正式物料需求之间的 BOM 版本一致性。
 * 文件版本：1.0.1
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
 * 修改标记：ZY-ERP-20261219-套装历史配套，覆盖历史色码、件数、权限、PO 明细和预算、投产、正式需求。
 * 最近测试时间：2026-12-19
 * 测试人员：待确认
 * 测试状态：隔离 PostgreSQL 定向回归，见 Surefire 报告。
 * 测试范围与记录位置：OutputDemandBomBasisTest、OrderBudgetDemandBasisTest，Maven Surefire 报告。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.extra.spring.SpringUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.web.service.BusinessApprovalWorkflowService;
import org.dromara.web.service.CategoryAccessService;
import org.dromara.web.service.MaterialDemandPlanService;
import org.dromara.web.service.OrderMaterialCalculation;
import org.dromara.web.service.ProductionPlanMaterialService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
            long v2 = fixture.publish(child, 2, 2);
            fixture.jdbc.update("UPDATE rd_style_member SET quantity=3 WHERE style_id=? AND child_id=?", fixture.styleId, child);

            // 档案每套由 2 件改成 3 件。订单与投产可独立选 BOM，均使用原订单每套 2 件。
            assertAll("同一历史订单的套装数量",
                () -> assertEquals("40", fixture.materials.preview(source.order, source.outputGroups, List.of(), List.of(), false)
                    .rows().getFirst().required()),
                () -> assertEquals(BigDecimal.valueOf(4), fixture.materials.capacityLines(source.order, source.outputGroups, new HashMap<>())
                    .getFirst().materials().getFirst().perPiece()),
                () -> assertPreview(fixture.demands.previewCalculation(source.orderId, null), v2, 40),
                () -> assertPreview(fixture.demands.previewCalculation(source.orderId, output), v1, 20));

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

    @Test
    void changingCurrentSetColorDoesNotChangeHistoricalMaterialRules() {
        inRollbackTransaction(fixture -> {
            long child = fixture.createStyle("CHILD", "single");
            long spec = fixture.createSet(child);
            long oldColor = fixture.jdbc.queryForObject("SELECT color_id FROM rd_style_color WHERE style_id=?", Long.class, child);
            long size = fixture.jdbc.queryForObject("SELECT size_id FROM rd_style_size WHERE style_id=?", Long.class, child);
            long newColor = fixture.jdbc.queryForObject("""
                INSERT INTO base_color(color_code,color_name) VALUES ('QA-NEW','测试蓝') RETURNING color_id
                """, Long.class);
            fixture.jdbc.update("INSERT INTO rd_style_color(style_id,color_id) VALUES (?,?)", child, newColor);
            var config = List.of(Map.of("childId", child, "colorId", oldColor, "sizeId", size, "quantity", 2));
            var source = fixture.source(Map.of("setSpecId", spec, "configuration", config), Map.of("setSpecId", spec));
            long bom = fixture.publishRules(fixture.styleId, 1, List.of(
                fixture.rule(child, oldColor, size, 1),
                fixture.rule(child, newColor, size, 9),
                fixture.rule(null, null, null, 1)));
            long output = fixture.output(source, true);

            fixture.jdbc.update("UPDATE rd_style_set_spec_item SET color_id=? WHERE spec_id=? AND child_id=?", newColor, spec, child);
            fixture.jdbc.update("DELETE FROM rd_style_color WHERE style_id=? AND color_id=?", child, oldColor);
            // 原配色已移出当前档案，仍按原颜色规则算 20 米，另有整套共用料 10 米。
            var arrival = fixture.materials.preview(source.order, source.outputGroups, List.of(), List.of(), false);
            var demand = assertDoesNotThrow(() -> fixture.demands.previewCalculation(source.orderId, output));
            assertEquals("30", arrival.rows().getFirst().required());
            assertPreview(demand, bom, 20);
            var childItem = firstItem(demand);
            assertEquals(oldColor, childItem.get("colorId"));
            assertEquals(size, childItem.get("sizeId"));
            assertEquals(BigDecimal.valueOf(20), childItem.get("orderQuantity"));
            var sharedItem = (Map<?,?>) ((List<?>) demand.get("items")).get(1);
            assertEquals(BigDecimal.TEN, sharedItem.get("orderQuantity"));
            assertEquals(BigDecimal.TEN, sharedItem.get("originalQuantity"));
            assertNull(sharedItem.get("childStyleId"));
        });
    }

    @Test
    void customerOrderSaveAndApprovedRecalculationKeepServerSideSetConfiguration() {
        inRollbackTransaction(fixture -> {
            long child = fixture.createStyle("CHILD", "single");
            long spec = fixture.createSet(child);
            long seed = OrderTestFixtures.approvedOrder(fixture.jdbc);
            fixture.publish(child, 1, 1);
            var payload = fixture.orderPayload(seed, spec);
            // 模拟页面或调用者提交伪造件数。订单录入只从档案生成首次快照。
            long order = fixture.saveOrder(payload);
            assertEquals("2", fixture.savedChildQuantity(order));
            fixture.jdbc.update("UPDATE rd_style_member SET quantity=3 WHERE style_id=? AND child_id=?", fixture.styleId, child);

            payload.put("id", order);
            payload.put("revision", 1);
            payload.put("reference", "测试修改抬头");
            fixture.saveOrder(payload);
            assertEquals("2", fixture.savedChildQuantity(order));
            fixture.orders.transition(order, new CustomerOrderController.Action(2, "approve", ""));
            assertEquals("2", fixture.savedChildQuantity(order));
            assertTrue((Boolean) fixture.orders.calculateApprovedDemand(order,
                new CustomerOrderController.DemandRequest(3, false)).getData().get("saved"));
            assertEquals("20", fixture.jdbc.queryForObject("""
                SELECT demand#>>'{0,details,0,quantity}' FROM biz_customer_order WHERE id=?
                """, String.class, order));
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void eachPoKeepsItsOwnSavedBrandAndSetPairingEvenWithTheSameKey(boolean set) {
        inRollbackTransaction(fixture -> {
            Long child = set ? fixture.createStyle("CHILD", "single") : null;
            Long spec = set ? fixture.createSet(child) : null;
            long brandA = fixture.changeBrand("A");
            var payload = fixture.orderPayload(OrderTestFixtures.approvedOrder(fixture.jdbc), spec);
            long order = fixture.saveOrder(payload);
            long brandB = fixture.changeBrand("B");
            if (set) fixture.jdbc.update("UPDATE rd_style_member SET quantity=3 WHERE style_id=? AND child_id=?", fixture.styleId, child);
            @SuppressWarnings("unchecked")
            var firstPo = ((List<Map<String,Object>>) payload.get("pos")).getFirst();
            var secondPo = new HashMap<>(firstPo);
            secondPo.put("number", "QA-SET-B");
            payload.put("id", order);
            payload.put("revision", 1);
            payload.put("pos", List.of(firstPo,secondPo));
            fixture.saveOrder(payload);
            assertEquals(Map.of("QA-SET",brandA,"QA-SET-B",brandB), fixture.savedLineValuesByPo(order,"brandId"));
            if (set) {
                assertEquals(Map.of("QA-SET",2L,"QA-SET-B",3L), fixture.savedLineValuesByPo(order,"configuration,0,quantity"));
                fixture.jdbc.update("UPDATE rd_style_member SET quantity=4 WHERE style_id=? AND child_id=?", fixture.styleId, child);
            }

            // 保持两条 PO 行的 UUID 相同，只改第一份 PO 的号码；当前品牌和配套均可与两条快照不同。
            fixture.changeBrand("C");
            var renamedPo = new HashMap<>(firstPo);
            renamedPo.put("number", "QA-SET-C");
            payload.put("revision", 2);
            payload.put("pos", List.of(secondPo,renamedPo));
            fixture.saveOrder(payload);
            assertEquals(Map.of("QA-SET-B",brandB,"QA-SET-C",brandA), fixture.savedLineValuesByPo(order,"brandId"));
            if (set) assertEquals(Map.of("QA-SET-B",3L,"QA-SET-C",2L), fixture.savedLineValuesByPo(order,"configuration,0,quantity"));
        });
    }

    @Test
    void historicalSetUsesPermissionsOfItsActualChildrenAndBomRules() {
        inRollbackTransaction(fixture -> {
            long child = fixture.createStyle("ORIGINAL", "single");
            long newChild = fixture.createStyle("NEW", "single");
            long originalCategory = fixture.createCategory("ORIGINAL");
            long newCategory = fixture.createCategory("NEW");
            fixture.jdbc.update("UPDATE rd_style SET category_id=? WHERE style_id=?", originalCategory, child);
            fixture.jdbc.update("UPDATE rd_style SET category_id=? WHERE style_id=?", newCategory, newChild);
            long spec = fixture.createSet(child);
            long color = fixture.jdbc.queryForObject("SELECT color_id FROM rd_style_color WHERE style_id=?", Long.class, child);
            long size = fixture.jdbc.queryForObject("SELECT size_id FROM rd_style_size WHERE style_id=?", Long.class, child);
            var config = List.of(Map.of("childId", child, "colorId", color, "sizeId", size, "quantity", 2));
            var source = fixture.source(Map.of("setSpecId", spec, "configuration", config), Map.of("setSpecId", spec));
            long bom = fixture.publish(child, 1, 1);

            // 档案替换了子款；现在仅有权处理历史实际子款，当前档案预览仍按现行成员分类拦截。
            fixture.jdbc.update("INSERT INTO rd_style_color(style_id,color_id) VALUES (?,?)", newChild, color);
            fixture.jdbc.update("INSERT INTO rd_style_size(style_id,size_id) VALUES (?,?)", newChild, size);
            fixture.jdbc.update("UPDATE rd_style_set_spec_item SET child_id=? WHERE spec_id=?", newChild, spec);
            fixture.jdbc.update("UPDATE rd_style_member SET child_id=? WHERE style_id=?", newChild, fixture.styleId);
            when(fixture.categories.categoryAllowed(newCategory)).thenReturn(false);
            assertPreview(fixture.demands.previewCalculation(source.orderId, null), bom, 20);
            assertThrows(ServiceException.class, () -> fixture.boms.preview(bom, 10, spec, null, null));

            // 反过来失去历史子款权限时，允许操作现行档案也不能读取原配套用料。
            when(fixture.categories.categoryAllowed(newCategory)).thenReturn(true);
            when(fixture.categories.categoryAllowed(originalCategory)).thenReturn(false);
            assertTrue(assertThrows(ServiceException.class, () -> fixture.demands.previewCalculation(source.orderId, null))
                .getMessage().contains("超出分类权限"));
        });
    }

    @Test
    void incompleteHistoricalSetRemainsReadableWithoutCreatingAnInferredDemand() {
        inRollbackTransaction(fixture -> {
            long child = fixture.createStyle("CHILD", "single");
            long spec = fixture.createSet(child);
            var source = fixture.source(Map.of("setSpecId", spec), Map.of("setSpecId", spec));
            fixture.publish(child, 1, 1);
            long output = fixture.output(source, false);
            assertNotNull(fixture.orders.detail(source.orderId).getData().get("document"));

            var budget = fixture.orders.calculateApprovedDemand(source.orderId, new CustomerOrderController.DemandRequest(1, false)).getData();
            assertEquals(false, budget.get("saved"));
            assertEquals(1, fixture.jdbc.queryForObject("SELECT revision FROM biz_customer_order WHERE id=?", Integer.class, source.orderId));
            assertEquals(0, fixture.jdbc.queryForObject("SELECT count(*) FROM biz_material_demand_plan WHERE order_id=?", Integer.class, source.orderId));
            assertTrue(fixture.materials.preview(source.order, source.outputGroups, List.of(), List.of(), false).rows().isEmpty());
            assertTrue(assertThrows(ServiceException.class, () -> fixture.demands.previewCalculation(source.orderId, output))
                .getMessage().contains(StyleBomController.INCOMPLETE_ORDER_SET));
        });
    }

    @Test
    void draftWithoutHistoricalSetConfigurationCanSaveUnrelatedEdits() {
        inRollbackTransaction(fixture -> {
            long child = fixture.createStyle("CHILD", "single");
            long spec = fixture.createSet(child);
            long seed = OrderTestFixtures.approvedOrder(fixture.jdbc);
            var payload = fixture.orderPayload(seed, spec);
            long order = fixture.saveOrder(payload);
            fixture.jdbc.update("""
                UPDATE biz_customer_order SET document=document #- '{pos,0,lines,0,configuration}' WHERE id=?
                """, order);
            payload.put("id", order);
            payload.put("revision", 1);
            payload.put("reference", "测试仅修改抬头");
            fixture.saveOrder(payload);
            assertNull(fixture.savedChildQuantity(order));
            assertEquals("测试仅修改抬头", fixture.jdbc.queryForObject("""
                SELECT document->>'reference' FROM biz_customer_order WHERE id=?
                """, String.class, order));
            assertTrue(assertThrows(ServiceException.class, () -> fixture.orders.transition(order,
                new CustomerOrderController.Action(2, "approve", ""))).getMessage().contains(StyleBomController.INCOMPLETE_ORDER_SET));
        });
    }

    @Test
    void selfDemandWaitsForConfirmationAndSavesItsOwnProductionQuantity() {
        inRollbackTransaction(fixture -> {
            long bom=fixture.publish(fixture.styleId,1,2);
            long order=fixture.selfOrder();
            // 历史色码仍属于下单快照。测试款当前档案没有挂这组色码，算料不能改读现档。
            long color=fixture.jdbc.queryForObject("""
                INSERT INTO base_color(color_code,color_name) VALUES ('QA-SELF','【测试】自主色') RETURNING color_id
                """,Long.class);
            long size=fixture.jdbc.queryForObject("INSERT INTO sys_size(name) VALUES ('【测试】自主码') RETURNING id",Long.class);
            String lineKey="1234567890123456789:set:1234567890123456789:child:1234567890123456789";
            long output=fixture.selfOutput(order,Map.of("lineKey",lineKey,"styleId",fixture.styleId,
                "styleCode","QA-BOM","productionMode","single","committed",10,"production",12,"colorId",color,"sizeId",size));
            var controller=new MaterialDemandPlanController(fixture.jdbc,fixture.demands,null,fixture.categories);
            assertTrue(controller.previewSelfSource(output).getData().get("calculationMessage").toString().contains("请先审核投产计划"));
            assertEquals(0,fixture.jdbc.queryForObject("SELECT count(*) FROM biz_material_demand_plan WHERE self_order_id=?",Integer.class,order));

            fixture.jdbc.update("""
                UPDATE biz_production_plan SET document=document || '{"outputConfirmedAt":"2026-12-21T10:00:00Z"}'::jsonb WHERE id=?
                """,output);
            var preview=controller.previewSelfSource(output).getData();
            assertPreview(preview,bom,24);
            var request=new MaterialDemandPlanService.Preparation(null,preview.get("calculationBasis").toString(),
                null,null,"【测试】自主投产",null);
            var saved=controller.generateSelfPrepared(output,null,null,request).getData();
            assertPersisted(saved,bom,"1","24");
            assertEquals(Long.toString(order),saved.get("selfOrderId"));
            assertEquals("SELF_ORDER",saved.get("sourceType"));
            assertNull(saved.get("orderId"));
            assertEquals("",firstItem(saved).get("poNumber"));
            assertEquals(lineKey,firstItem(saved).get("sourceLineKey"));
            assertEquals("purchase",firstItem(saved).get("supplyMode"));
            assertEquals(saved.get("id"),controller.previewSelfSource(output).getData().get("existingPlanId"));
            assertThrows(ServiceException.class,()->controller.generateSelfPrepared(output,null,null,request));
            assertEquals(1,fixture.jdbc.queryForObject("SELECT count(*) FROM biz_material_demand_plan WHERE self_order_id=?",Integer.class,order));
        });
    }

    @Test
    void combinedSelfDemandUsesTheFrozenChildConfiguration() {
        inRollbackTransaction(fixture -> {
            long child=fixture.createStyle("SELF-CHILD","single");
            long specification=fixture.createSet(child);
            long bom=fixture.publish(child,1,2);
            var children=fixture.jdbc.queryForList("""
                SELECT child_id::text AS "styleId",color_id::text AS "colorId",size_id::text AS "sizeId",
                    'QA-CHILD' AS "styleCode",'测试子款' AS "styleName",'快照色' AS "colorName",'快照码' AS "sizeName",3 AS quantity
                FROM rd_style_set_spec_item WHERE spec_id=?
                """,specification);
            long order=fixture.selfOrder();
            long output=fixture.selfOutput(order,Map.of("lineKey",fixture.styleId+":set:"+specification,
                "styleId",fixture.styleId,"styleCode","QA-BOM","setSpecId",specification,"productionMode","combined",
                "production",4,"children",children));
            fixture.jdbc.update("UPDATE rd_style_member SET quantity=9 WHERE style_id=?",fixture.styleId);
            fixture.jdbc.update("UPDATE biz_production_plan SET status='confirmed' WHERE id=?",output);

            var preview=fixture.demands.previewSelfCalculation(order,output);
            assertPreview(preview,bom,24);
            assertEquals(child,firstItem(preview).get("childStyleId"));
            assertEquals("快照色",firstItem(preview).get("colorName"));
            assertEquals("快照码",firstItem(preview).get("sizeName"));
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
        var calculation = new OrderMaterialCalculation(jdbc, boms);
        var demands = new MaterialDemandPlanService(jdbc, calculation);
        var materials = new ProductionPlanMaterialService(jdbc, boms, mapper);
        var orders = new CustomerOrderController(jdbc, null, mock(BusinessApprovalWorkflowService.class),
            demands, null, boms, calculation);
        try (var spring = mockStatic(SpringUtil.class); var login = mockStatic(LoginHelper.class);
             var audit = mockStatic(BusinessAudit.class); var permission = mockStatic(StpUtil.class)) {
            spring.when(() -> SpringUtil.getBean(JsonMapper.class)).thenReturn(mapper);
            permission.when(() -> StpUtil.hasPermission("order:customer-order:review")).thenReturn(true);
            permission.when(() -> StpUtil.hasPermission(CustomerOrderPriceAccess.EDIT)).thenReturn(true);
            permission.when(() -> StpUtil.hasPermission(CustomerOrderPriceAccess.VIEW)).thenReturn(true);
            new TransactionTemplate(new DataSourceTransactionManager(datasource)).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                login.when(LoginHelper::getUserId).thenReturn(OrderTestFixtures.salesperson(jdbc));
                body.accept(fixture(jdbc, demands, materials, orders, boms, categories));
            });
        }
    }

    private Fixture fixture(JdbcTemplate jdbc, MaterialDemandPlanService demands, ProductionPlanMaterialService materials,
                            CustomerOrderController orders, StyleBomController boms, CategoryAccessService categories) {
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
        return new Fixture(jdbc, demands, materials, orders, boms, categories, category, style, material, unit);
    }

    private record Source(long orderId, Map<String,Object> order, List<Map<String,Object>> outputGroups) {}

    private record Fixture(JdbcTemplate jdbc, MaterialDemandPlanService demands, ProductionPlanMaterialService materials,
                           CustomerOrderController orders, StyleBomController boms, CategoryAccessService categories,
                           long category, long styleId, long material, long unit) {
        Map<String,Object> orderPayload(long seed, Long spec) {
            var request = jdbc.queryForMap("""
                SELECT customer_id AS "customerId",company_id AS "companyId",sales_id AS "salesId"
                FROM biz_customer_order WHERE id=?
                """, seed);
            jdbc.update("INSERT INTO sys_user_business_duty(user_id,duty_code) VALUES (?,'FOLLOWER')", request.get("salesId"));
            request.put("followerId", request.get("salesId"));
            request.put("orderNo", "QA-SET-" + seed);
            request.put("date", "2026-12-19");
            var line = new HashMap<String,Object>(Map.of("key", UUID.randomUUID().toString(), "styleId", styleId,
                "quantity", 10, "configuration", List.of(Map.of("quantity", 999))));
            if (spec!=null) line.put("setSpecId",spec);
            request.put("pos", List.of(Map.of("number", "QA-SET", "date", "2026-12-19", "due", "2026-12-22",
                "lines", List.of(line))));
            return request;
        }

        long saveOrder(Map<String,Object> payload) {
            var saved = orders.save(JsonUtils.parseObject(JsonUtils.toJsonString(payload), CustomerOrderController.Input.class)).getData();
            return Long.parseLong(saved.get("id").toString());
        }

        String savedChildQuantity(long order) {
            return jdbc.queryForObject("""
                SELECT document#>>'{pos,0,lines,0,configuration,0,quantity}' FROM biz_customer_order WHERE id=?
                """, String.class, order);
        }

        Map<String,Long> savedLineValuesByPo(long order,String field) {
            var result = new HashMap<String,Long>();
            jdbc.query("""
                SELECT p->>'number', (p#>>?::text[])::bigint
                FROM biz_customer_order, jsonb_array_elements(document->'pos') p WHERE id=?
                """, rs -> {
                    result.put(rs.getString(1),rs.getLong(2));
                }, "{lines,0,"+field+"}", order);
            return result;
        }

        long changeBrand(String suffix) {
            long brand = jdbc.queryForObject("""
                INSERT INTO biz_brand(code,name,created_by,updated_by) VALUES (?,?,1,1) RETURNING id
                """, Long.class, "QA-SET-" + suffix, "【测试】订单品牌 " + suffix);
            jdbc.update("UPDATE rd_style SET brand_id=? WHERE style_id=?", brand, styleId);
            return brand;
        }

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

        long selfOrder() {
            return jdbc.queryForObject("""
                INSERT INTO biz_self_order(order_no,company_id,target_date,document,status,created_by)
                SELECT 'QA-SELF',company_id,'2026-12-22','{"companyName":"【测试】公司"}'::jsonb,'approved',?
                FROM sys_company ORDER BY company_id LIMIT 1 RETURNING id
                """,Long.class,LoginHelper.getUserId());
        }

        long selfOutput(long order,Map<String,Object> line) {
            var document=Map.of("groups",List.of(Map.of("scopeKey","self","dueDate","2026-12-22","lines",List.of(line))),
                "productionTotal",line.get("production"));
            return jdbc.queryForObject("""
                INSERT INTO biz_production_plan(plan_no,self_order_id,order_revision,document,created_by,updated_by)
                VALUES (?,?,1,?::jsonb,1,1) RETURNING id
                """,Long.class,"QA-SELF-OUTPUT",order,JsonUtils.toJsonString(document));
        }

        void replaceOutputBasis(long output, Source source) {
            jdbc.update("UPDATE biz_production_plan SET revision=revision+1,document=?::jsonb WHERE id=?",
                JsonUtils.toJsonString(outputDocument(source, true)), output);
        }

        long createCategory(String code) {
            return jdbc.queryForObject("""
                INSERT INTO base_category(scheme_id,category_code,category_name)
                SELECT scheme_id,?,? FROM base_category WHERE category_id=? RETURNING category_id
                """, Long.class, "QA-" + code, "【测试】款式分类 " + code, category);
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
            return publishRules(owner, version, List.of(rule(child, null, null, usage)));
        }

        private StyleBomController.SavedRule rule(Long child, Long color, Long size, int usage) {
            var rule = new StyleBomController.Rule(child, "面布", UUID.randomUUID(), "面布", color, size, material,
                null, null, BigDecimal.valueOf(usage), false, "", unit, BigDecimal.ONE);
            return new StyleBomController.SavedRule(rule, "【测试】面布", String.valueOf(unit), "米", "",
                "【测试】分类", "", "米", BigDecimal.ONE);
        }

        private long publishRules(long owner, int version, List<StyleBomController.SavedRule> rules) {
            return jdbc.queryForObject("""
                INSERT INTO rd_style_bom(bom_code,style_id,version,status,rules)
                VALUES (?, ?, ?, 'released', ?::jsonb) RETURNING id
                """, Long.class, "QA-BOM-" + owner + "-" + version, owner, version, JsonUtils.toJsonString(rules));
        }
    }
}
