/*
 * 修改标记：ZY-ERP-20261221-统一投产，隔离客户与自主订单来源
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 最近测试时间：2026-12-21
 * 测试人员：待确认（Codex 自动化验证）
 * 测试状态：本地回归范围和结果见生产计划任务记录
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 文件版本：1.1.0
 * 文件用途：验证自主订单按有效规格保存及只读查询。
 * 功能目的：保留历史规格、品牌、配套和可选 SKU。
 * 设计思路：用 PostgreSQL 事务回滚清理本轮测试记录。
 * 实现方法：模拟人员及分类权限，检查保存、状态、补码、试算及品牌删除保护。
 * 关键约束：仅使用显式启用的隔离数据库。
 * 依赖与引用：sql/自主订单_20261217.sql；Docs/功能任务/ZY-ERP-20261217-自主订单.md
 * 初始开发人员：待追溯
 * 初始开发时间：2026-12-17
 * 当前责任人：待确认
 * 最近修改人员：Codex（整合）
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261217-自主订单，整合自主订单规格与审批。
 * 最近测试时间：2026-12-19
 * 测试人员：Codex（整合）
 * 测试状态：隔离 PostgreSQL 及 Maven 契约测试通过。
 * 测试范围与记录位置：历史快照、BOM 试算及业务读写，见 Maven Surefire 报告。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.extra.spring.SpringUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.web.service.CategoryAccessService;
import org.dromara.web.service.OrderMaterialCalculation;
import org.dromara.web.service.SelfOrderApprovalService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SelfOrderContractTest {
    @Test
    @EnabledIfEnvironmentVariable(named="ZY_SELF_ORDER_TEST_DB",matches="1")
    void validatesNewSelectionsAndPreservesSavedSkuSnapshot() {
        var env=System.getenv();
        assertTrue(Set.of("localhost","127.0.0.1","::1").contains(env.get("DB_HOST")));
        var ds=new DriverManagerDataSource("jdbc:postgresql://"+env.get("DB_HOST")+":"+env.get("DB_PORT")+"/"+env.get("DB_NAME"),
            env.get("DB_USER"),env.get("DB_PASSWORD"));
        var jdbc=new JdbcTemplate(ds);
        var categories=mock(CategoryAccessService.class);
        var allowed = new AtomicBoolean(true);
        doAnswer(call->{
            ((StringBuilder)call.getArgument(0)).append(allowed.get() ? "TRUE" : "FALSE");
            return null;
        }).when(categories).appendScope(any(),anyList(),anyString(),nullable(CategoryAccessService.Scope.class));
        when(categories.categoryAllowed(anyLong())).thenReturn(true);
        var controller=new SelfOrderController(jdbc,categories,new OrderMaterialCalculation(jdbc,new StyleBomController(jdbc,categories)),
            mock(SelfOrderApprovalService.class));
        var user=new AtomicLong(-1);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        try (var login=mockStatic(LoginHelper.class); var permissions=mockStatic(StpUtil.class); var spring=mockStatic(SpringUtil.class)) {
            login.when(LoginHelper::getUserId).thenAnswer(call->user.get());
            spring.when(()->SpringUtil.getBean(JsonMapper.class)).thenReturn(JsonMapper.builder().findAndAddModules().build());
            var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
            tx.executeWithoutResult(status->{
                status.setRollbackOnly();
                String suffix=UUID.randomUUID().toString();
                Long style=jdbc.queryForObject("""
                    INSERT INTO rd_style(internal_code,style_name,category_id,create_by)
                    SELECT ?,'自主订单规格验证',category_id,-1 FROM base_category ORDER BY category_id LIMIT 1 RETURNING style_id
                    """,Long.class,"QA-"+suffix);
                var category=jdbc.queryForMap("""
                    SELECT c.category_id::text AS id,c.scheme_id::text AS "schemeId"
                    FROM rd_style s JOIN base_category c USING(category_id) WHERE s.style_id=?
                    """,style);
                category.put("selectable",true);
                when(categories.styleCategoryOptions()).thenReturn(Map.of(
                    "rows",List.of(category),"schemeId",category.get("schemeId"),"invalid",false,"restricted",true));
                var pickerOptions=controller.options().getData();
                assertTrue(((List<?>)pickerOptions.get("styles")).stream().map(Map.class::cast).anyMatch(row ->
                    style.toString().equals(row.get("id")) && category.get("id").equals(row.get("categoryId"))));
                assertEquals(List.of(category),((Map<?,?>)pickerOptions.get("categories")).get("rows"));
                when(categories.styleCategoryOptions()).thenReturn(Map.of("rows",List.of(category),"schemeId","","invalid",true));
                assertEquals(List.of(),controller.options().getData().get("styles"));
                // 空开发库可以没有基础色码，在本次回滚事务中创建录单用色码。
                Long color=jdbc.queryForObject("INSERT INTO base_color(color_code,color_name) VALUES (?,?) RETURNING color_id",
                    Long.class,"QA-"+suffix,"测试颜色 "+suffix);
                Long size=jdbc.queryForObject("INSERT INTO sys_size(name) VALUES ('自主订单测试 M') RETURNING id",Long.class);
                Long company=jdbc.queryForObject("SELECT company_id FROM sys_company WHERE status='0' AND del_flag='0' LIMIT 1",Long.class);
                jdbc.update("INSERT INTO rd_style_color(style_id,color_id) VALUES (?,?)",style,color);
                jdbc.update("INSERT INTO rd_style_size(style_id,size_id) VALUES (?,?)",style,size);
                var spec=controller.specifications(style).getData().getFirst();
                assertNull(spec.get("skuId"));
                var unissued = new SelfOrderController.Line(style,(String)spec.get("specKey"),null,null,5);
                var unissuedDraft = controller.save(input(null,null,company,unissued)).getData();
                var unissuedOrder = Long.valueOf(unissuedDraft.get("id").toString());
                var rawBefore = jdbc.queryForObject("SELECT document::text FROM biz_self_order WHERE id=?",String.class,unissuedOrder);
                // 设置仅限套装后，新单禁选，历史快照可回读。
                jdbc.update("UPDATE rd_style SET set_only=true WHERE style_id=?",style);
                assertThrows(ServiceException.class,()->controller.specifications(style));
                assertThrows(ServiceException.class,()->controller.save(input(null,null,company,unissued)));
                assertEquals(unissuedDraft.get("document"),controller.detail(unissuedOrder).getData().get("document"));
                jdbc.update("UPDATE rd_style SET set_only=false WHERE style_id=?",style);
                assertNull(firstLine(unissuedDraft).get("skuCode"));
                assertEquals(style.toString(),firstLine(unissuedDraft).get("styleId"));
                assertEquals(spec.get("specKey"),firstLine(unissuedDraft).get("specKey"));
                assertEquals(unissuedDraft.get("document"),controller.detail(unissuedOrder).getData().get("document"));
                verifySingleDemand(jdbc,controller,unissuedOrder,style,unissued.specKey(),rawBefore,suffix);
                verifyBrandSnapshots(jdbc,controller,categories,allowed,category,company,unissued,unissuedOrder,suffix);
                assertThrows(ServiceException.class,()->controller.save(input(null,null,company,unissued,unissued)));
                String code="SKU-"+suffix;
                Long sku=jdbc.queryForObject("""
                    INSERT INTO rd_style_sku(style_id,spec_key,color_name,size_name,code)
                    SELECT style_id,spec_key,color_name,size_name,? FROM rd_style_sku_candidate WHERE style_id=?
                    RETURNING id
                    """,Long.class,code,style);
                assertThrows(ServiceException.class,()->controller.save(input(null,null,company,
                    new SelfOrderController.Line(style,unissued.specKey(),sku+1,code,5))));
                // 旧单只显示补码，新单将当前编码记入下单快照。
                var supplemented = controller.detail(unissuedOrder).getData();
                assertEquals(Map.of("id",sku.toString(),"code",code),firstLine(supplemented).get("supplementedSku"));
                assertNull(firstLine(supplemented).get("skuCode"));
                assertEquals(firstLine(supplemented),listLine(controller,unissuedDraft));
                allowed.set(false);
                assertNull(listLine(controller,unissuedDraft).get("supplementedSku"));
                allowed.set(true);
                assertEquals(1,supplemented.get("revision"));
                // 详情直接回填日期输入，保留 ISO 日期而非 JDBC 日期转出的时间戳。
                assertEquals("2026-12-22",supplemented.get("targetDate"));
                assertEquals(rawBefore,jdbc.queryForObject("SELECT document::text FROM biz_self_order WHERE id=?",String.class,unissuedOrder));
                var newDraft=controller.save(input(null,null,company,unissued)).getData();
                assertEquals(code,firstLine(newDraft).get("skuCode"));
                var resaved=controller.save(input(unissuedOrder,1,company,unissued)).getData();
                assertEquals(supplemented.get("document"),resaved.get("document"));
                assertEquals(rawBefore,jdbc.queryForObject("SELECT document::text FROM biz_self_order WHERE id=?",String.class,unissuedOrder));
                verifiesSetSupplement(jdbc,controller,company,style,color,size,suffix);
                assertThrows(ServiceException.class,()->controller.save(input(null,null,company,sku,"STALE")));
                var saved=controller.save(input(null,null,company,sku,code)).getData();
                Long order=Long.valueOf(saved.get("id").toString());
                assertTrue(saved.get("orderNo").toString().startsWith("SO"));
                assertTrue(saved.get("document").toString().contains(code));
                jdbc.update("UPDATE rd_style_sku SET code=? WHERE id=?","EDIT-"+suffix,sku);
                jdbc.update("INSERT INTO rd_style_spec_exclusion(style_id,color_id,size_id) VALUES (?,?,?)",style,color,size);
                assertTrue(controller.specifications(style).getData().isEmpty());
                assertThrows(ServiceException.class,()->controller.save(input(null,null,company,sku,"EDIT-"+suffix)));
                assertThrows(ServiceException.class,()->controller.save(input(null,null,company,unissued)));
                var reopened=controller.detail(order).getData();
                assertEquals(saved.get("document"),reopened.get("document"));
                assertNull(firstLine(reopened).get("supplementedSku"));
                var changed=controller.save(input(order,1,company,sku,code)).getData();
                assertEquals(saved.get("document"),changed.get("document"));
                assertThrows(ServiceException.class,()->controller.save(input(order,1,company,sku,code)));
                user.set(-2);
                assertThrows(ServiceException.class,()->controller.detail(order));
                assertThrows(ServiceException.class,()->controller.previewDemand(new SelfOrderController.DemandInput(order,2,null)));
                assertEquals(0,controller.list("","",1,20).getData().total());
            });
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    /** 读旧单只给参考值，保留明确空值；新单从当前款式取品牌，包括已停用的既有关联。 */
    private void verifyBrandSnapshots(JdbcTemplate jdbc,SelfOrderController controller,CategoryAccessService categories,
                                      AtomicBoolean allowed,Map<String,Object> category,Long company,
                                      SelfOrderController.Line line,Long blankOrder,String suffix) {
        String name = "【测试】自主订单品牌"+suffix;
        Long brand = jdbc.queryForObject("""
            INSERT INTO biz_brand(code,name,status,created_by,updated_by) VALUES (?,?,'1',-1,-1) RETURNING id
            """,Long.class,"QA"+suffix.substring(0,8),name);
        jdbc.update("UPDATE rd_style SET brand_id=? WHERE style_id=?",brand,line.styleId());
        when(categories.styleCategoryOptions()).thenReturn(Map.of("rows",List.of(category),"schemeId",category.get("schemeId")));
        var options = (List<?>)controller.options().getData().get("styles");
        assertTrue(options.stream().map(Map.class::cast).anyMatch(row -> line.styleId().toString().equals(row.get("id"))
            && brand.toString().equals(row.get("brandId")) && name.equals(row.get("brandName"))));
        var candidate = controller.specifications(line.styleId()).getData().getFirst();
        assertEquals(brand.toString(),candidate.get("brandId"));
        assertEquals(name,candidate.get("brandName"));
        var blank = firstLine(controller.detail(blankOrder).getData());
        assertTrue(blank.containsKey("brandId"));
        assertNull(blank.get("brandId"));
        assertFalse(blank.containsKey("currentStyleBrandName"));

        var branded = controller.save(input(null,null,company,line)).getData();
        assertEquals(brand.toString(),firstLine(branded).get("brandId"));
        assertEquals(name,firstLine(branded).get("brandName"));
        // 模拟品牌上线前缺少两个字段的旧明细，与明确留空的快照区分。
        var legacy = controller.save(input(null,null,company,line)).getData();
        Long legacyId = Long.valueOf(legacy.get("id").toString());
        jdbc.update("UPDATE biz_self_order SET document=document #- '{lines,0,brandId}' #- '{lines,0,brandName}' WHERE id=?",legacyId);
        jdbc.update("UPDATE biz_brand SET name=? WHERE id=?",name+"改名",brand);
        var reference = firstLine(controller.detail(legacyId).getData());
        assertFalse(reference.containsKey("brandId"));
        assertEquals(brand.toString(),reference.get("currentStyleBrandId"));
        assertEquals(name+"改名",reference.get("currentStyleBrandName"));
        assertEquals(reference,listLine(controller,legacy));
        assertEquals(reference,firstLine(controller.save(input(legacyId,1,company,line)).getData()));
        var stored = jdbc.queryForObject("SELECT (document->'lines'->0)::text FROM biz_self_order WHERE id=?",String.class,legacyId);
        assertFalse(JsonUtils.parseMap(stored).keySet().stream().anyMatch(key -> key.toLowerCase(Locale.ROOT).contains("brand")));

        allowed.set(false);
        assertFalse(listLine(controller,legacy).containsKey("currentStyleBrandName"));
        assertFalse(firstLine(controller.detail(legacyId).getData()).containsKey("currentStyleBrandId"));
        assertThrows(ServiceException.class,()->controller.specifications(line.styleId()));
        // 无当前分类权限仍可读取本人订单原快照，移走关联后订单快照独自阻止删除。
        assertEquals(firstLine(branded),listLine(controller,branded));
        allowed.set(true);
        jdbc.update("UPDATE rd_style SET brand_id=NULL WHERE style_id=?",line.styleId());
        Long brandedId = Long.valueOf(branded.get("id").toString());
        assertEquals(firstLine(branded),firstLine(controller.save(input(brandedId,1,company,line)).getData()));
        var error = assertThrows(ServiceException.class,()->new BrandController(jdbc,null,categories).remove(brand));
        assertEquals("品牌已有客户、款式或订单引用，可停用",error.getMessage());
    }

    /** 列表按订单分页，明细和后补字段与打开同一单据一致。 */
    private Map<?,?> listLine(SelfOrderController controller,Map<String,Object> order) {
        var page = controller.list(order.get("orderNo").toString(),"",1,20).getData();
        assertEquals(1,page.total());
        var row = page.rows().getFirst();
        assertEquals(order.get("id"),row.get("id"));
        assertEquals("2026-12-17",row.get("date"));
        assertEquals(1,row.get("lineCount"));
        return (Map<?,?>)((List<?>)row.get("lines")).getFirst();
    }

    /** 草稿版本不参与，保存前按编辑数量试算；正式需求单和原订单快照保持独立。 */
    private void verifySingleDemand(JdbcTemplate jdbc,SelfOrderController controller,Long order,Long style,
                                    String specKey,String document,String suffix) {
        // 试算使用本轮物料及采购换算，避免依赖开发库已有档案或更改其采购设置。
        Long unitId = jdbc.queryForObject("""
            INSERT INTO base_unit(unit_code,unit_name,dimension) VALUES (?,'测试库存个','count') RETURNING unit_id
            """,Long.class,"QA-I-"+suffix.substring(0,8));
        Long purchaseId = jdbc.queryForObject("""
            INSERT INTO base_unit(unit_code,unit_name,dimension) VALUES (?,'测试采购盒','count') RETURNING unit_id
            """,Long.class,"QA-P-"+suffix.substring(0,8));
        Long materialId = jdbc.queryForObject("""
            INSERT INTO inv_material(material_code,material_name,category_id,inventory_unit_id)
            SELECT ?,'测试用料',category_id,? FROM rd_style WHERE style_id=? RETURNING material_id
            """,Long.class,"QA-M-"+suffix,unitId,style);
        jdbc.update("""
            INSERT INTO inv_material_aux_unit(material_id,unit_id,conversion_mode,reference_unit_id,factor,inventory_factor,purchase_enabled)
            VALUES (?,?,'FIXED',?,10,10,true)
            """,materialId,purchaseId,unitId);
        jdbc.update("INSERT INTO rd_style_bom(bom_code,style_id,version,status,rules) VALUES (?,?,2,'draft','[]')","QA-DRAFT-"+suffix,style);
        var input = new SelfOrderController.DemandInput(order,1,null);
        assertEquals("缺少已审核 BOM",controller.previewDemand(input).getData().getFirst().get("issue"));
        insertBom(jdbc,style,"QA-BOM-"+suffix,List.of(bomRule(style,null,"2.5",materialId,unitId)));
        var materialDemandCount = jdbc.queryForObject("SELECT count(*) FROM biz_material_demand_plan",Long.class);
        var stored = controller.previewDemand(input).getData().getFirst();
        assertEquals(1,stored.get("bomVersion"));
        assertEquals("12.5",firstDetail(stored).get("quantity"));
        var edited = controller.previewDemand(new SelfOrderController.DemandInput(order,1,List.of(
            new SelfOrderController.DemandLine(style,specKey,8)))).getData().getFirst();
        var detail = firstDetail(edited);
        assertEquals("20",detail.get("quantity"));
        var purchases = (List<?>)detail.get("purchaseUnits");
        assertTrue(purchases.stream().map(Map.class::cast).anyMatch(unit ->
            purchaseId.toString().equals(unit.get("unitId")) && "2".equals(unit.get("quantity"))));
        assertEquals(document,jdbc.queryForObject("SELECT document::text FROM biz_self_order WHERE id=?",String.class,order));
        assertEquals(materialDemandCount,jdbc.queryForObject("SELECT count(*) FROM biz_material_demand_plan",Long.class));
    }

    /** 同一套餐配码标识可能在首次发码前改过子款色码，原订单仍含修改前配套。 */
    private void verifiesSetSupplement(JdbcTemplate jdbc,SelfOrderController controller,Long company,
                                       Long child,Long color,Long size,String suffix) {
        Long otherChild=jdbc.queryForObject("""
            INSERT INTO rd_style(internal_code,style_name,category_id,create_by)
            SELECT ?,'另一子款',category_id,-1 FROM rd_style WHERE style_id=? RETURNING style_id
            """,Long.class,"QA-C-"+suffix,child);
        Long otherSize=jdbc.queryForObject("INSERT INTO sys_size(name) VALUES ('测试换款尺码') RETURNING id",Long.class);
        jdbc.update("INSERT INTO rd_style_color(style_id,color_id) VALUES (?,?)",otherChild,color);
        jdbc.update("INSERT INTO rd_style_size(style_id,size_id) VALUES (?,?),(?,?)",otherChild,size,otherChild,otherSize);
        Long set=jdbc.queryForObject("""
            INSERT INTO rd_style(internal_code,style_name,category_id,production_mode,create_by)
            SELECT ?,'套装补码',category_id,'separate',-1 FROM rd_style WHERE style_id=? RETURNING style_id
            """,Long.class,"QA-S-"+suffix,child);
        jdbc.update("""
            INSERT INTO rd_style_member(style_id,child_id,role_name,quantity,sort_order)
            VALUES (?,?,'帽子',1,2),(?,?,'上衣',2,1)
            """,set,child,set,otherChild);
        Long spec=jdbc.queryForObject("""
            INSERT INTO rd_style_set_spec(style_id,color_name,size_name) VALUES (?,'配色','M 套') RETURNING id
            """,Long.class,set);
        jdbc.update("INSERT INTO rd_style_set_spec_item(spec_id,child_id,color_id,size_id) VALUES (?,?,?,?),(?,?,?,?)",
            spec,child,color,size,spec,otherChild,color,size);
        var line = new SelfOrderController.Line(set,"set:"+spec,null,null,5);
        var candidate = controller.specifications(set).getData().getFirst();
        var oldDraft = controller.save(input(null,null,company,line)).getData();
        assertEquals(2,((List<?>)candidate.get("configuration")).size());
        assertEquals(firstLine(oldDraft).get("configuration"),candidate.get("configuration"));
        jdbc.update("UPDATE rd_style_set_spec_item SET size_id=? WHERE spec_id=? AND child_id=?",otherSize,spec,otherChild);
        var matchingDraft = controller.save(input(null,null,company,line)).getData();
        var material = jdbc.queryForMap("SELECT material_id,inventory_unit_id FROM inv_material WHERE material_code=?","QA-M-"+suffix);
        Long materialId = ((Number)material.get("material_id")).longValue();
        Long unitId = ((Number)material.get("inventory_unit_id")).longValue();
        insertBom(jdbc,set,"QA-SET-BOM-"+suffix,List.of(
            bomRule(otherChild,size,"3",materialId,unitId),bomRule(otherChild,otherSize,"5",materialId,unitId)));
        // 原单仍用旧子款尺码，套数乘以每套子款件数。另一子款缺规则单独提示。
        var oldTrial = controller.previewDemand(new SelfOrderController.DemandInput(
            Long.valueOf(oldDraft.get("id").toString()),1,null)).getData().getFirst();
        assertEquals("30",firstDetail(oldTrial).get("quantity"));
        assertEquals(size,firstDetail(oldTrial).get("sourceSizeId"));
        assertEquals(1,((List<?>)oldTrial.get("gaps")).size());
        var newTrial = controller.previewDemand(new SelfOrderController.DemandInput(null,null,List.of(
            new SelfOrderController.DemandLine(set,line.specKey(),5)))).getData().getFirst();
        assertEquals("50",firstDetail(newTrial).get("quantity"));
        Long sku=jdbc.queryForObject("""
            INSERT INTO rd_style_sku(style_id,spec_key,color_name,size_name,code,set_items)
            SELECT style_id,spec_key,color_name,size_name,?,set_items FROM rd_style_sku_candidate WHERE style_id=?
            RETURNING id
            """,Long.class,"SET-"+suffix,set);
        var noMatch=controller.detail(Long.valueOf(oldDraft.get("id").toString())).getData();
        assertEquals(oldDraft.get("document"),noMatch.get("document"));
        var match=controller.detail(Long.valueOf(matchingDraft.get("id").toString())).getData();
        assertEquals(Map.of("id",sku.toString(),"code","SET-"+suffix),firstLine(match).get("supplementedSku"));
        assertEquals(firstLine(matchingDraft).get("configuration"),firstLine(match).get("configuration"));
        // 同一页包含相同款式、规格键的两套历史配套，只有配套一致的订单可以后补。
        var page = controller.list("测试批次","",1,100).getData();
        for (var expected : List.of(noMatch,match)) {
            var row = page.rows().stream().filter(item -> expected.get("id").equals(item.get("id"))).findFirst().orElseThrow();
            assertEquals(firstLine(expected),((List<?>)row.get("lines")).getFirst());
        }
    }

    private StyleBomController.SavedRule bomRule(Long child,Long size,String usage,Long material,Long unit) {
        var rule = new StyleBomController.Rule(child,"测试用料",UUID.randomUUID(),"辅料",null,size,
            material,null,null,new BigDecimal(usage),false,"",null,null);
        return new StyleBomController.SavedRule(rule,"测试物料",unit.toString(),"个","","辅料","","个",BigDecimal.ONE);
    }

    private void insertBom(JdbcTemplate jdbc,Long style,String code,List<StyleBomController.SavedRule> rules) {
        jdbc.update("INSERT INTO rd_style_bom(bom_code,style_id,version,status,rules) VALUES (?,?,1,'released',?::jsonb)",
            code,style,JsonUtils.toJsonString(rules));
    }

    private Map<?,?> firstDetail(Map<String,Object> result) {
        return (Map<?,?>)((List<?>)result.get("details")).getFirst();
    }

    private SelfOrderController.Input input(Long id,Integer revision,Long company,Long sku,String code) {
        return input(id,revision,company,new SelfOrderController.Line(null,null,sku,code,5));
    }

    private SelfOrderController.Input input(Long id,Integer revision,Long company,SelfOrderController.Line... lines) {
        var date=LocalDate.of(2026,12,17);
        return new SelfOrderController.Input(id,revision,company,date,date.plusDays(5),"测试批次","",List.of(lines));
    }

    private Map<?,?> firstLine(Map<String,Object> order) {
        var document=(Map<?,?>)order.get("document");
        return (Map<?,?>)((List<?>)document.get("lines")).getFirst();
    }
}
