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
 * 文件用途：验证自主订单从分组承接进入统一投产。
 * 功能目的：保护来源隔离、子款数量和独立投产锁定。
 * 设计思路：隔离登录及审计，用原单和计划 JSON 快照覆盖控制器读写契约。
 * 实现方法：构造相同订单 ID 的候选入口，校验自主承接查询、建单及旧入口拦截。
 * 关键约束：样本为合成订单，不写开发库；真实 SQL 及并发锁由隔离集成验证覆盖。
 * 依赖与引用：ProductionPlanController；SelfOrderProductionSource。
 * 当前责任人：JY
 * AI辅助工具：Codex
 * 修改标记：统一投产来源、权限和拆分规格回归。
 * 测试范围与记录位置：UnifiedProductionPlanTest；真实数据库见 OrderAdjustmentContractTest。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.extra.spring.SpringUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UnifiedProductionPlanTest {
    private static final long ORDER_ID=7L;
    private static final long PLAN_ID=10L;
    private static final String DUE="2026-12-30";
    private static final String FIRST_CHILD="60:set:99:child:61";
    private static final String SECOND_CHILD="60:set:99:child:62";
    private static final String SELF_ORDER_SQL="FROM biz_self_order WHERE id=?";
    private static final String ORDER_SELECTION_SQL="SELECT EXISTS(SELECT 1 FROM biz_self_order o";
    private static final String COMMITMENT_SQL="WHERE p.self_order_id=? AND p.status<>'cancelled' AND p.deleted_at IS NULL";

    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final ProductionPlanController controller=new ProductionPlanController(jdbc,null,null);
    private MockedStatic<LoginHelper> login;
    private MockedStatic<StpUtil> permissions;

    @Test
    void customerPoSnapshotsCannotMixModesOfTheSameStyle() {
        var first=Map.of("lines",List.of(Map.of("styleId","17","productionMode","combined")));
        var next=Map.of("lines",List.of(Map.of("styleId","17","productionMode","separate")));
        assertEquals("combined",ProductionPlanController.productionStyleMode(Map.of("groups",List.of(first,first))));
        assertThrows(ServiceException.class,()->ProductionPlanController.productionStyleMode(Map.of("groups",List.of(first,next))));
    }

    @Test
    void invalidHistoricalComponentsAreReportedInsteadOfMarkedAsFullyTaken() {
        var doc=Map.of("lines",List.of(Map.of("styleId","60","specKey","set:99",
            "productionMode","separate","quantity",10,"configuration",List.of())));
        var group=org.dromara.web.service.SelfOrderProductionSource.group(jdbc,ORDER_ID,null,
            Map.of("document",JsonUtils.toJsonString(doc)));
        assertEquals(List.of("60:set:99"),group.get("invalidSpecs"));
        assertEquals(List.of(),group.get("lines"));
    }

    @BeforeAll
    static void provideJsonMapper() {
        var mapper=JsonMapper.builder().build();
        try (var spring=mockStatic(SpringUtil.class)) {
            spring.when(() -> SpringUtil.getBean(JsonMapper.class)).thenReturn(mapper);
            JsonUtils.getJsonMapper();
        }
    }

    @BeforeEach
    void givenSelfOrder() {
        login=mockStatic(LoginHelper.class);
        login.when(LoginHelper::getUserId).thenReturn(2L);
        permissions=mockStatic(StpUtil.class);
        permissions.when(() -> StpUtil.hasPermission("order:self-order:list")).thenReturn(true);
        var document=JsonUtils.toJsonString(Map.of("companyName","测试归属公司","batch","原单生产批次","lines",List.of(
            Map.of("styleId","60","styleName","组合款","specKey","set:99","productionMode","separate","quantity",10,
                "configuration",List.of(child("61","上衣",2),child("62","下装",1))),
            Map.of("styleId","61","styleName","独立上衣","specKey","single:8:9","productionMode","single","quantity",8))));
        when(jdbc.queryForList(contains(SELF_ORDER_SQL),eq(ORDER_ID),eq(2L),eq(false))).thenReturn(List.of(Map.of(
            "order_no","订单同号","status","approved","revision",4,"target_date",DUE,"company_id","9","document",document)));
        when(jdbc.queryForObject(contains("WHERE id=? AND (created_by=? OR ?)"),eq(Boolean.class),eq(ORDER_ID),eq(2L),eq(false)))
            .thenReturn(true);
        when(jdbc.queryForObject(contains(ORDER_SELECTION_SQL),eq(Boolean.class),eq(ORDER_ID))).thenReturn(true);
        when(jdbc.query(contains("FROM biz_production_stage"),any(RowMapper.class))).thenReturn(List.of());
    }

    @AfterEach
    void closeSessionMocks() {
        permissions.close();
        login.close();
    }

    @Test
    void availableComponentsUseOwnPiecesAndExcludeAdditionsFromCommitments() {
        when(jdbc.queryForList(contains(COMMITMENT_SQL),eq(ORDER_ID),eq(0L))).thenReturn(List.of(Map.of("document",
            JsonUtils.toJsonString(Map.of("lines",List.of(Map.of("lineKey",FIRST_CHILD,"committed",5,"extra",3)))))));
        when(jdbc.queryForList(contains("JOIN rd_style_sku h"),contains("single:8:9")))
            .thenReturn(List.of(Map.of("position",1L,"id","20","code","SKU-SUPPLEMENTED")));

        var option=controller.orderOption(ORDER_ID,"SELF_ORDER").getData();
        var group=items(option,"groups").getFirst();
        var lines=items(group,"lines");
        assertEquals("7",option.get("sourceOrderId"));
        assertEquals("SELF_ORDER",option.get("sourceType"));
        assertNull(option.get("orderId"));
        assertEquals("原单生产批次",option.get("batch"));
        assertEquals("self",group.get("scopeKey"));
        assertNull(group.get("poNumber"));
        assertEquals(DUE,group.get("dueDate"));
        assertEquals(15L,lines.get(0).get("available"));
        assertEquals(FIRST_CHILD,lines.get(0).get("lineKey"));
        assertEquals("60:set:99",lines.get(0).get("sourceLineKey"));
        assertEquals(2L,lines.get(0).get("unitsPerSet"));
        assertEquals(10L,lines.get(1).get("available"));
        assertEquals(8L,lines.get(2).get("available"));
        assertEquals(Map.of("id","20","code","SKU-SUPPLEMENTED"),lines.get(2).get("supplementedSku"));
        assertEquals("",lines.get(2).get("skuCode"));
        assertFalse(lines.getFirst().containsKey("supplementedSku"));
        assertNotEquals(lines.get(2).get("productionGroupKey"),lines.get(0).get("productionGroupKey"));
        verify(jdbc,never()).queryForList(contains("FROM biz_customer_order"),eq(ORDER_ID));
    }

    @Test
    void createsOnlySelectedChildAndRetainsActualCommitmentAndSeparateAddition() {
        when(jdbc.queryForList(contains(COMMITMENT_SQL),eq(ORDER_ID),eq(0L))).thenReturn(List.of());
        var snapshot=new AtomicReference<String>();
        when(jdbc.queryForObject(contains("INSERT INTO biz_production_plan (id,plan_no,self_order_id"),eq(Long.class),
            anyString(),eq(ORDER_ID),eq(4),anyString(),eq(2L),eq(2L))).thenAnswer(call -> {
                snapshot.set(call.getArgument(5));
                return PLAN_ID;
            });
        when(jdbc.queryForList(contains("FROM biz_production_plan p WHERE p.id=?"),eq(PLAN_ID)))
            .thenAnswer(call -> List.of(plan(snapshot.get())));

        try (var audit=mockStatic(BusinessAudit.class)) {
            var result=controller.createSelfOutput(ORDER_ID,input(new ProductionPlanController.Quantity(FIRST_CHILD,6,-2))).getData();
            assertNull(result.get("orderId"));
            var stored=JsonUtils.parseMap(snapshot.get());
            var group=items(stored,"groups").getFirst();
            assertEquals("separate",group.get("productionMode"));
            var lines=items(group,"lines");
            assertEquals(1,lines.size());
            assertEquals("61",lines.getFirst().get("styleId"));
            assertEquals(6,lines.getFirst().get("committed"));
            assertEquals(-2,lines.getFirst().get("extra"));
            assertEquals(4,lines.getFirst().get("production"));
            var sequence=inOrder(jdbc);
            sequence.verify(jdbc).queryForList(contains("(created_by=? OR ?)\n FOR UPDATE"),eq(ORDER_ID),eq(2L),eq(false));
            sequence.verify(jdbc).queryForList(contains(COMMITMENT_SQL),eq(ORDER_ID),eq(0L));
            verify(jdbc,never()).queryForList(contains("WHERE order_based AND order_id"),eq(ORDER_ID));
        }
    }

    @Test
    void anotherEmployeesOrderCannotBeSelectedCreatedOrReadThroughPlanId() {
        login.when(LoginHelper::getUserId).thenReturn(3L);
        when(jdbc.queryForList(contains("FROM biz_production_plan p WHERE p.id=?"),eq(PLAN_ID)))
            .thenReturn(List.of(plan("{}")));

        assertThrows(ServiceException.class,() -> controller.orderOption(ORDER_ID,"SELF_ORDER"));
        assertThrows(ServiceException.class,() -> controller.createSelfOutput(ORDER_ID,input(new ProductionPlanController.Quantity(FIRST_CHILD,2,0))));
        assertThrows(ServiceException.class,() -> controller.outputDetail(PLAN_ID));
        verify(jdbc,never()).queryForList(contains(COMMITMENT_SQL),eq(ORDER_ID),eq(0L));
    }

    @Test
    void cannotReadOrRebindAnotherEmployeesSelfArrivalByWorkId() {
        login.when(LoginHelper::getUserId).thenReturn(3L);
        when(jdbc.queryForList(contains("FROM biz_production_work WHERE id=? AND kind=?"),eq(9L),eq("arrival")))
            .thenAnswer(call -> List.of(new LinkedHashMap<>(Map.of("id","9","selfOrderId","7","planId","10",
                "orderBased",false,"kind","arrival","payload","{}"))));

        assertThrows(ServiceException.class,()->controller.workDetail("arrival",9L));
        assertThrows(ServiceException.class,()->controller.updateWork("arrival",9L,null));
        assertThrows(ServiceException.class,()->controller.linkOrderArrival(9L,new ProductionPlanController.ArrivalReference(1,15L)));
        verify(jdbc,never()).queryForList(contains("FROM biz_production_plan p WHERE p.id=?"),anyLong());
        verify(jdbc,never()).update(contains("UPDATE biz_production_work"),any(Object[].class));
    }

    @Test
    void preventsMixingChildrenAndRejectsLegacyCustomerPlanWrites() {
        when(jdbc.queryForList(contains(COMMITMENT_SQL),eq(ORDER_ID),eq(0L))).thenReturn(List.of());
        when(jdbc.queryForList(contains("SELECT order_id FROM biz_production_plan"),eq(Long.class),eq(PLAN_ID)))
            .thenReturn(Collections.singletonList(null));
        when(jdbc.queryForObject(contains("SELECT self_order_id FROM biz_production_plan"),eq(Long.class),eq(PLAN_ID)))
            .thenReturn(ORDER_ID);

        assertEquals("自主订单每张投产计划只能承接同一款式及生产用途",assertThrows(ServiceException.class,
            () -> controller.createSelfOutput(ORDER_ID,input(new ProductionPlanController.Quantity(FIRST_CHILD,2,0),
                new ProductionPlanController.Quantity(SECOND_CHILD,1,0)))).getMessage());
        assertEquals("自主订单投产计划请使用独立投产入口",assertThrows(ServiceException.class,
            () -> controller.confirm(PLAN_ID,new ProductionPlanController.Action(1,null))).getMessage());
        verify(jdbc,never()).queryForList(contains("FROM biz_customer_order"),eq(ORDER_ID));
    }

    @Test
    void rejectsUnapprovedOrReversingOrderAndKeepsCustomerPoOutOfSelfRoute() {
        when(jdbc.queryForObject(contains(ORDER_SELECTION_SQL),eq(Boolean.class),eq(ORDER_ID))).thenReturn(false,true);
        assertThrows(ServiceException.class,
            () -> controller.createSelfOutput(ORDER_ID,input(new ProductionPlanController.Quantity(FIRST_CHILD,5,0))));
        var customerGroup=new ProductionPlanController.OutputGroup("PO-7",0,DUE,List.of());
        var customerInput=new ProductionPlanController.OutputInput(null,List.of(customerGroup),"quantity",null,null);
        assertEquals("投产范围与订单来源不一致",assertThrows(ServiceException.class,
            () -> controller.createSelfOutput(ORDER_ID,customerInput)).getMessage());
        verify(jdbc,never()).queryForList(contains(COMMITMENT_SQL),eq(ORDER_ID),eq(0L));
    }

    private static Map<String,Object> plan(String snapshot) {
        var plan=new LinkedHashMap<String,Object>();
        plan.put("id",Long.toString(PLAN_ID));
        plan.put("planNo","PP-TEST");
        plan.put("sourceType","SELF_ORDER");
        plan.put("sourceOrderId",Long.toString(ORDER_ID));
        plan.put("orderId",null);
        plan.put("status","draft");
        plan.put("revision",1);
        plan.put("document",snapshot);
        return plan;
    }

    private static Map<String,Object> child(String id,String name,int quantity) {
        return Map.of("childId",id,"childName",name,"colorId","8","sizeId","9","quantity",quantity);
    }

    private static ProductionPlanController.OutputInput input(ProductionPlanController.Quantity... quantities) {
        var group=new ProductionPlanController.OutputGroup(null,null,DUE,List.of(quantities),"self");
        return new ProductionPlanController.OutputInput(null,List.of(group),"quantity",null,null);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String,Object>> items(Map<String,Object> row,String field) {
        return (List<Map<String,Object>>)row.get(field);
    }
}
