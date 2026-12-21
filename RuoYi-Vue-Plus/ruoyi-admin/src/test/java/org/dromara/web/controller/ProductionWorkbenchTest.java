/*
 * 修改标记：ZY-ERP-20261221-生产工作台分区，验证投产行字段白名单
 * 文件版本：1.0.0
 * 文件用途：在隔离 PostgreSQL 中验证生产计划工作台。
 * 功能目的：防止双来源串单、历史承接重复计数及跨到料单重复扣减。
 * 设计思路：用回滚事务创建同主键的客户／自主订单，按员工权限调用查询。
 * 实现方法：使用 order-adjustment-upgrade.sh 提供的隔离实例和合成单据。
 * 关键约束：先校验实例随机标识与库名，测试人员不登录或写入业务环境。
 * 依赖与引用：ProductionWorkbenchController；tests/integration/order-adjustment-upgrade.sh。
 * 初始开发人员：JY
 * 当前责任人：JY
 * 初始开发时间：2026-12-21
 * 最近修改时间：2026-12-21
 * 最近修改人员：JY（Codex 辅助）
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261221-生产计划工作台。
 * 测试人员：待确认（Codex 自动化验证）
 * 最近测试时间：2026-12-21
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 测试状态：以隔离验证记录为准。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.extra.spring.SpringUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.web.service.CategoryAccessService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;

@EnabledIfEnvironmentVariable(named="ZY_TEST_INSTANCE_NONCE",matches=".+")
class ProductionWorkbenchTest {
    private static final long ORDER = -122101L;
    private static final long PLAN = -122102L;
    private static final long HISTORY = -122103L;
    private static final long SELF_PLAN = -122104L;
    private static final long WITHOUT_PLAN = -122105L;
    private static final long SECOND_PLAN = -122106L;
    private static final long EMPLOYEE = -122110L;
    private static final long OTHER_EMPLOYEE = -122111L;
    private static final String CUSTOMER = ProductionWorkbenchController.CUSTOMER;
    private static final String SELF = ProductionWorkbenchController.SELF;
    private static final String DEMAND = "order:material-demand-plan:list";
    private static final String SELF_LIST = "order:self-order:list";

    @Test
    void queriesQualifiedOrdersAndCombinesArrivalAllocationsWithoutCrossingSources() {
        var env = System.getenv();
        var ds = new DriverManagerDataSource(env.get("ZY_TEST_JDBC_URL"),env.get("ZY_TEST_DB_USER"),env.get("ZY_TEST_DB_PASSWORD"));
        var jdbc = new JdbcTemplate(ds);
        assertEquals(env.get("ZY_TEST_INSTANCE_NONCE"),jdbc.queryForObject("SELECT current_setting('zy.flyway_trial')",String.class));
        assertEquals("zy_flyway_scenario",jdbc.queryForObject("SELECT current_database()",String.class));
        try (var login = mockStatic(LoginHelper.class); var permissions = mockStatic(StpUtil.class); var spring = mockStatic(SpringUtil.class)) {
            spring.when(() -> SpringUtil.getBean(JsonMapper.class)).thenReturn(JsonMapper.builder().findAndAddModules().build());
            JsonUtils.getJsonMapper();
            login.when(LoginHelper::getUserId).thenReturn(EMPLOYEE);
            permissions.when(() -> StpUtil.hasPermission(SELF_LIST)).thenReturn(true);
            permissions.when(() -> StpUtil.hasPermission(DEMAND)).thenReturn(true);
            var controller = new ProductionWorkbenchController(jdbc,new CategoryAccessService(jdbc));
            new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                fixture(jdbc);
                assertEquals(3L,controller.list("QA-WB","", "",1,20).getData().get("total"));
                var unplannedOrder = rows(controller.list("QA-WB-NO-PLAN",CUSTOMER,"PO-01",1,20).getData(),"rows").getFirst();
                assertEquals(0,unplannedOrder.get("planCount"));
                assertEquals(100L,unplannedOrder.get("pendingTotal"));
                var selectedByOutput = controller.list("TP-QA-WB-FIRST",CUSTOMER,"PO-01",1,20).getData();
                assertEquals(1L,selectedByOutput.get("total"));

                var customer = controller.detail(CUSTOMER,ORDER,PLAN,"PO-01").getData();
                var scopePlan=rows(customer,"plans").stream().filter(p->Long.toString(PLAN).equals(p.get("id"))).findFirst().orElseThrow();
                var spec=rows(rows(scopePlan,"groups").getFirst(),"lines").getFirst();
                assertEquals("red-m",spec.get("lineKey"));
                assertFalse(spec.containsKey("unitPrice"));
                var header = row(customer,"order");
                assertEquals(100L,header.get("orderedTotal"));
                assertEquals(60L,header.get("committedTotal"));
                assertEquals(40L,header.get("pendingTotal"));
                assertEquals(8L,header.get("extraTotal"));
                assertEquals(List.of("PO-01","PO-02"),header.get("poNumbers"));
                assertEquals(2,rows(customer,"plans").size());
                assertTrue(rows(customer,"plans").stream().anyMatch(p -> "cancelled".equals(p.get("status"))));
                assertEquals(2,rows(customer,"demands").size());
                assertEquals(3,rows(customer,"arrivals").size());
                var batches = rows(customer,"arrivalBatches");
                assertEquals(List.of("2026-12-22","2026-12-23"),batches.stream().map(batch -> batch.get("expectedDate")).toList());
                assertEquals(List.of(new BigDecimal("40"),new BigDecimal("30")),batches.stream().map(batch -> batch.get("expectedQuantity")).toList());
                assertTrue(batches.stream().allMatch(batch -> batch.get("actualQuantity")==null));
                assertEquals(new BigDecimal("30"),rows(customer,"arrivalUnplanned").getFirst().get("unplannedQuantity"));
                assertEquals(1,rows(customer,"schedules").size());
                assertEquals(1,rows(customer,"outsourcing").size());
                assertTrue(rows(customer,"risks").stream().anyMatch(r -> "OUTSOURCE_LATE".equals(r.get("code"))));
                assertTrue(rows(customer,"risks").stream().anyMatch(r -> "MATERIAL_AFTER_STAGE".equals(r.get("code"))));
                assertTrue(rows(customer,"risks").stream().anyMatch(r -> "SHIP_AFTER_DUE".equals(r.get("code"))
                    && "2026-12-31".equals(r.get("expectedDate")) && "2026-12-29".equals(r.get("comparisonDate"))));
                var old = rows(customer,"arrivals").stream().filter(a -> "DL-QA-WB-OLD".equals(a.get("workNo"))).findFirst().orElseThrow();
                assertEquals(true,old.get("sourceChanged"));
                assertEquals("历史面料",rows(old,"batches").getFirst().get("materialName"));
                assertTrue(rows(customer,"risks").stream().anyMatch(r -> "ARRIVAL_SOURCE_CHANGED".equals(r.get("code"))));
                assertFalse(JsonUtils.toJsonString(customer).contains("unitPrice"));
                var secondPo = controller.detail(CUSTOMER,ORDER,null,"PO-02").getData();
                assertEquals(List.of("PO-01","PO-02"),row(secondPo,"order").get("poNumbers"));
                assertEquals(1,rows(secondPo,"plans").size());
                assertTrue(rows(secondPo,"risks").stream().anyMatch(r -> "SCHEDULE_PENDING".equals(r.get("code"))
                    && "PO-02".equals(r.get("poNumber")) && r.get("documentId")!=null));
                assertTrue(rows(secondPo,"risks").stream().anyMatch(r -> "SCHEDULE_AFTER_DUE".equals(r.get("code"))));
                assertTrue(rows(secondPo,"risks").stream().anyMatch(r -> "DEMAND_OUTDATED".equals(r.get("code"))));
                assertTrue(rows(secondPo,"risks").stream().noneMatch(r -> "PO-01".equals(r.get("poNumber"))));
                assertEquals(3,rows(controller.detail(CUSTOMER,ORDER,PLAN,"").getData(),"arrivals").size());
                var all = controller.detail(CUSTOMER,ORDER,null,"").getData();
                assertEquals(4,rows(all,"arrivals").size());
                assertEquals(3,rows(all,"plans").size());
                assertTrue(rows(all,"risks").stream().anyMatch(r -> "DEMAND_PENDING".equals(r.get("code"))));
                assertTrue(rows(selectedByOutput,"rows").getFirst().get("risks") instanceof List<?> summary && !summary.isEmpty());

                // 订单到料补关联后，父计划取消不能让原有预计到料从订单总览消失。
                jdbc.update("UPDATE biz_production_work SET plan_id=? WHERE work_no='DL-QA-WB-ORDER'", HISTORY);
                var linked=controller.detail(CUSTOMER,ORDER,null,"").getData();
                assertEquals("saved",rows(linked,"arrivals").stream().filter(a -> "DL-QA-WB-ORDER".equals(a.get("workNo")))
                    .findFirst().orElseThrow().get("status"));
                assertEquals(rows(all,"arrivalBatches").size(),rows(linked,"arrivalBatches").size());
                assertEquals(rows(all,"arrivalCoverage"),rows(linked,"arrivalCoverage"));
                assertTrue(rows(controller.detail(CUSTOMER,ORDER,SECOND_PLAN,"PO-02").getData(),"arrivals").stream()
                    .anyMatch(a -> "DL-QA-WB-ORDER".equals(a.get("workNo"))));
                jdbc.update("UPDATE biz_production_work SET plan_id=? WHERE work_no='DL-QA-WB-ORDER'", SECOND_PLAN);
                assertTrue(rows(controller.detail(CUSTOMER,ORDER,SECOND_PLAN,"PO-02").getData(),"risks").stream()
                    .anyMatch(r -> "ARRIVAL_REVIEW".equals(r.get("code"))));
                var self = controller.detail(SELF,ORDER,SELF_PLAN,"").getData();
                assertEquals(6L,row(self,"order").get("pendingTotal"));
                assertEquals(1,rows(self,"plans").size());
                assertTrue(rows(self,"arrivals").isEmpty());
                assertEquals(1L,row(self,"order").get("scheduleCount"));
                assertTrue(rows(self,"risks").stream().anyMatch(r -> "SHIP_AFTER_DUE".equals(r.get("code"))));
                assertEquals("PQ-WB-SELF",rows(self,"schedules").getFirst().get("workNo"));
                assertTrue(rows(customer,"schedules").stream().noneMatch(r->"PQ-WB-SELF".equals(r.get("workNo"))));
                var focused=controller.list("QA-WB",SELF,"",1,1,"pending").getData();
                assertEquals(1L,focused.get("total"));
                assertEquals(1,rows(focused,"rows").size());
                assertTrue(rows(controller.list("QA-WB",SELF,"",2,1,"pending").getData(),"rows").isEmpty());
                assertThrows(ServiceException.class,() -> controller.detail(SELF,ORDER,PLAN,""));
                assertThrows(ServiceException.class,() -> controller.detail(CUSTOMER,ORDER,SELF_PLAN,""));
                assertThrows(ServiceException.class,() -> controller.detail(CUSTOMER,ORDER,PLAN,"PO-02"));

                login.when(LoginHelper::getUserId).thenReturn(OTHER_EMPLOYEE);
                assertEquals(2L,controller.list("QA-WB","","",1,20).getData().get("total"));
                assertThrows(ServiceException.class,() -> controller.detail(SELF,ORDER,null,""));
                permissions.when(() -> StpUtil.hasPermission("order:self-order:review")).thenReturn(true);
                assertEquals(1L,controller.list("QA-WB",SELF,"",1,20).getData().get("total"));
                permissions.when(() -> StpUtil.hasPermission(SELF_LIST)).thenReturn(false);
                permissions.when(() -> StpUtil.hasPermission(DEMAND)).thenReturn(false);
                assertEquals(2L,controller.list("QA-WB","","",1,20).getData().get("total"));
                assertTrue(rows(controller.detail(CUSTOMER,ORDER,PLAN,"PO-01").getData(),"demands").isEmpty());
            });
        }
    }

    private static void fixture(JdbcTemplate jdbc) {
        long customer = jdbc.queryForObject("""
            INSERT INTO customer_master(customer_name,sales_representative_id)
            SELECT '【测试】工作台客户',user_id FROM sys_user ORDER BY user_id LIMIT 1 RETURNING customer_id
            """,Long.class);
        String doc = """
            {"customerName":"【测试】生产客户","pos":[
                {"number":"PO-01","due":"2026-12-29","lines":[{"key":"red-m","quantity":100,"unitPrice":888}]},
                {"number":"PO-02","due":"2026-12-30","lines":[{"key":"blue-l","quantity":25,"unitPrice":999}]}]}
            """;
        for (var id : List.of(ORDER,WITHOUT_PLAN)) {
            jdbc.update("""
                INSERT INTO biz_customer_order(id,order_no,company_id,customer_id,sales_id,created_by,document,status)
                SELECT ?,?,(SELECT company_id FROM sys_company WHERE status='0' AND del_flag='0' LIMIT 1),?,user_id,?,?::jsonb,
                    'approved' FROM sys_user ORDER BY user_id LIMIT 1
                """,id,id==ORDER ? "QA-WB-CUSTOMER" : "QA-WB-NO-PLAN",customer,EMPLOYEE,doc);
        }
        jdbc.update("""
            INSERT INTO biz_self_order(id,order_no,company_id,target_date,document,created_by,status)
            SELECT ?,'QA-WB-SELF',company_id,DATE '2026-12-29',
                '{"companyName":"测试公司","lines":[{"styleId":"11","specKey":"single:12:13","quantity":10}]}'::jsonb,?,'approved'
            FROM sys_company WHERE status='0' AND del_flag='0' LIMIT 1
            """,ORDER,EMPLOYEE);
        jdbc.update("""
            INSERT INTO biz_production_plan(id,plan_no,self_order_id,order_revision,status,document,created_by,updated_by)
            VALUES (?,'PP-QA-WB-SELF',?,1,'confirmed','{"groups":[{"scopeKey":"self","dueDate":"2027-01-01","lines":[
                {"lineKey":"11:single:12:13","committed":4,"production":5}]}]}'::jsonb,?,?)
            """,SELF_PLAN,ORDER,EMPLOYEE,EMPLOYEE);
        jdbc.update("""
            INSERT INTO biz_production_work(work_no,kind,self_order_id,plan_id,order_based,document,created_by,updated_by)
            VALUES ('PQ-WB-SELF','schedule',?,?,false,'{"groups":[{"scopeKey":"self","shippingOverride":"2026-12-30"}]}',?,?)
            """,ORDER,SELF_PLAN,EMPLOYEE,EMPLOYEE);
        jdbc.update("""
            INSERT INTO biz_production_plan(id,plan_no,order_id,order_revision,po_number,status,document,created_by,updated_by)
            VALUES (?,'PP-QA-WB-FIRST',?,1,'PO-01','confirmed','{
                "groups":[{"poNumber":"PO-01","dueDate":"2026-12-29","lines":[{"lineKey":"red-m","unitPrice":999,"committed":60,"production":68}],
                    "materialRisks":["裁剪 · 测试衬料 预计 2026-12-23 齐料，晚于开工"]}],
                "materialBasis":"test-material","materialPlan":{"rows":[{"key":"cotton","material":"测试面料","color":"红","unit":"米",
                    "needs":[{"target":{"poNumber":"PO-01"},"supply":"customer","quantity":"100"}]}]}}'::jsonb,?,?),
                (?,'PP-QA-WB-OLD',?,1,'PO-01','cancelled','{
                    "dueDate":"2026-12-29","lines":[{"lineKey":"red-m","committed":20,"production":20}]}'::jsonb,?,?),
                (?,'PP-QA-WB-SECOND',?,1,'PO-02','confirmed','{
                    "groups":[{"poNumber":"PO-02","dueDate":"2026-12-30","lines":[{"lineKey":"blue-l","committed":5,"production":5}]}]
                }'::jsonb,?,?)
            """,PLAN,ORDER,EMPLOYEE,EMPLOYEE,HISTORY,ORDER,EMPLOYEE,EMPLOYEE,SECOND_PLAN,ORDER,EMPLOYEE,EMPLOYEE);
        // 两张到料单共享投产需求快照，各自保留预计量、日期和原单 ID。
        work(jdbc,"DL-QA-WB-1","arrival",arrival("2026-12-23",30));
        work(jdbc,"DL-QA-WB-2","arrival",arrival("2026-12-22",40));
        work(jdbc,"DL-QA-WB-OLD","arrival","""
            {"materialBasis":"old-basis","materialPlan":{"rows":[{"key":"cotton","material":"历史面料","color":"旧红","unit":"米",
                "needs":[{"target":{"poNumber":"PO-01"},"supply":"customer","quantity":"100"}]}]},
             "materialArrivals":[{"key":"cotton","batches":[{"date":"2026-12-21","quantity":100,"supply":"customer",
                "allocations":[{"target":{"poNumber":"PO-01"},"quantity":100}]}]}]}
            """);
        jdbc.update("""
            INSERT INTO biz_production_work(work_no,kind,order_id,order_based,document,created_by,updated_by)
            VALUES ('DL-QA-WB-ORDER','arrival',?,true,'{"revision":1,"document":{
                "groups":[{"poNumber":"PO-02"}],"materialDate":"2026-12-23"}}'::jsonb,?,?)
            """,ORDER,EMPLOYEE,EMPLOYEE);
        work(jdbc,"PQ-QA-WB-1","schedule","""
            {"groups":[{"poNumber":"PO-01"}],"shippingDate":"2026-12-31","stages":[
                {"key":"cut","name":"裁剪","start":"2026-12-22","end":"2026-12-26"},
                {"key":"sew","name":"缝制","start":"2026-12-27","end":"2026-12-28"}]}
            """);
        work(jdbc,"WX-QA-WB-1","outsourcing","""
            {"vendor":"【测试】外协厂","groups":[{"poNumber":"PO-01","outsourcing":[
                {"scope":"stage","stageKey":"cut","quantity":20,"returnDate":"2026-12-28"}]}]}
            """);
        jdbc.update("""
            INSERT INTO biz_production_work(work_no,kind,order_id,plan_id,order_based,document,created_by,updated_by)
            VALUES ('PQ-QA-WB-SECOND','schedule',?,?,false,'{"groups":[{"poNumber":"PO-02"}],"stages":[
                {"key":"cut","name":"裁剪","start":"2026-12-29","end":"2026-12-31"},
                {"key":"sew","name":"缝制"}]}'::jsonb,?,?)
            """,ORDER,SECOND_PLAN,EMPLOYEE,EMPLOYEE);
        jdbc.update("""
            INSERT INTO biz_material_demand_plan(order_id,output_plan_id,order_revision,plan_no,status,calculation_status,document,created_by)
            VALUES (?,NULL,1,'WL-QA-WB-ORDER','draft','pending','{"pos":[{"number":"PO-01"}]}'::jsonb,?),
                   (?,?,1,'WL-QA-WB-PLAN','approved','ready','{"pos":[{"number":"PO-01"}]}'::jsonb,?),
                   (?,?,1,'WL-QA-WB-SECOND','draft','outdated','{"pos":[{"number":"PO-02"}]}'::jsonb,?)
            """,ORDER,EMPLOYEE,ORDER,PLAN,EMPLOYEE,ORDER,SECOND_PLAN,EMPLOYEE);
    }

    private static String arrival(String date,int quantity) {
        return """
            {"materialBasis":"test-material","materialArrivals":[{"key":"cotton","batches":[
                {"date":"%s","quantity":%d,"supply":"customer","allocations":[{"target":{"poNumber":"PO-01"},"quantity":%d}]}]}]}
            """.formatted(date,quantity,quantity);
    }

    private static void work(JdbcTemplate jdbc,String number,String kind,String document) {
        jdbc.update("""
            INSERT INTO biz_production_work(work_no,kind,order_id,plan_id,order_based,document,created_by,updated_by)
            VALUES (?,?,?,?,false,?::jsonb,?,?)
            """,number,kind,ORDER,PLAN,document,EMPLOYEE,EMPLOYEE);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String,Object>> rows(Map<String,Object> result,String field) {
        return (List<Map<String,Object>>) result.get(field);
    }

    @SuppressWarnings("unchecked")
    private static Map<String,Object> row(Map<String,Object> result,String field) {
        return (Map<String,Object>) result.get(field);
    }
}
