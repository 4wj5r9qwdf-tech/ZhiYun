/*
 * 文件版本：1.0.0
 * 文件用途：核对生产任务已下达、实际用料与交接的数量边界。
 * 功能目的：保护未报满的任务及已占用的厂内和仓库额度。
 * 设计思路：算量单元断言与真实 PostgreSQL 生命周期分开。
 * 实现方法：复用隔离库并在回滚事务内运行完整执行链。
 * 关键约束：合成测试数据；测试不连接开发或生产数据库。
 * 依赖与引用：ProductionTaskService；ProductionTaskMaterials；生产流程规划 §3.6。
 * 初始开发人员：JY
 * 当前责任人：JY
 * 初始开发时间：2026-12-21
 * 最近修改时间：2026-12-21
 * 最近修改人员：JY（Codex 辅助）
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261221-生产任务执行
 * 最近测试时间：待验证
 * 测试人员：待确认（Codex 自动化验证）
 * 测试状态：由管理模块测试及隔离 PostgreSQL 入口执行。
 * 测试范围与记录位置：ProductionTaskTest；tests/integration/order-adjustment-upgrade.sh。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.extra.spring.SpringUtil;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.web.service.ProductionPlanMaterialService;
import org.dromara.web.service.ProductionPlanMaterialService.ExecutionNeed;
import org.dromara.web.service.SelfOrderProductionSource;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import org.dromara.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.dromara.web.controller.ProductionTaskController.*;
import static org.mockito.Mockito.*;

import static org.junit.jupiter.api.Assertions.*;

class ProductionTaskTest {
    @Test
    void issuedQuantityUsesActualMaterialAndReceivedPredecessorBalance() {
        assertEquals(100,ProductionTaskService.available(600,300,250,400));
        assertEquals(0,ProductionTaskService.available(600,300,250,300));
        assertEquals(0,ProductionTaskService.available(600,300,null,400));
        assertEquals(30,ProductionTaskService.available(600,450,30,null));
        assertEquals(0,ProductionTaskService.available(600,600,30,null));
    }

    @Test
    void fullRouteAndStageOutsourcingProtectPlannedQuantity() {
        var group=Map.<String,Object>of("outsourcing",List.of(
            Map.of("scope","route","lineKey","spec","quantity",150),
            Map.of("scope","stage","lineKey","spec","stageKey","cut","quantity",20),
            Map.of("scope","operation","lineKey","spec","stageKey","cut","quantity",50),
            Map.of("scope","route","lineKey","other","quantity",60)));
        assertEquals(170,ProductionTaskService.outsourced(group,"spec","cut"));
        assertEquals(150,ProductionTaskService.outsourced(group,"spec","sew"));
        assertEquals(0,ProductionTaskService.outsourced(group,"unrelated","cut"));
    }

    @Test
    void issuedPendingReservationsAndUnitFractionsCannotBeUsedTwice() {
        assertEquals(25,ProductionTaskMaterials.remainingUnits(new BigDecimal("101.99"),new BigDecimal("2"),25));
        assertEquals(0,ProductionTaskMaterials.remainingUnits(new BigDecimal("1.99"),new BigDecimal("2"),0));
        assertEquals(0,ProductionTaskMaterials.remainingUnits(new BigDecimal("100"),new BigDecimal("2"),51));
    }

    @Test
    void completingRequiresAllAssignedPiecesReportedAndAllowsZeroQualifying() {
        assertThrows(ServiceException.class,() -> ProductionTaskService.qualifiedToComplete(10,6,6));
        assertThrows(ServiceException.class,() -> ProductionTaskService.qualifiedToComplete(10,10,11));
        assertThrows(ServiceException.class,() -> ProductionTaskService.qualifiedToComplete(10,10,null));
        assertEquals(8,ProductionTaskService.qualifiedToComplete(10,10,8));
        assertEquals(0,ProductionTaskService.qualifiedToComplete(10,10,0));
    }

    @Test
    @EnabledIfEnvironmentVariable(named="ZY_TEST_INSTANCE_NONCE",matches=".+")
    void warehouseAndTwoGroupsExecuteAPartialHandoffOnTheRealLedger() {
        var env=System.getenv();
        var ds=new DriverManagerDataSource(env.get("ZY_TEST_JDBC_URL"),env.get("ZY_TEST_DB_USER"),env.get("ZY_TEST_DB_PASSWORD"));
        var jdbc=new JdbcTemplate(ds);
        assertEquals(env.get("ZY_TEST_INSTANCE_NONCE"),jdbc.queryForObject("SELECT current_setting('zy.flyway_trial')",String.class));
        assertEquals("zy_flyway_scenario",jdbc.queryForObject("SELECT current_database()",String.class));
        var bom=mock(ProductionPlanMaterialService.class);
        when(bom.executionNeeds(anyMap(),anyMap(),anyMap(),eq("cut"),anySet(),anyMap())).thenReturn(
            List.of(new ExecutionNeed("test-fabric","【测试】面布","purchase",new BigDecimal("2"),"qa-v1")));
        when(bom.executionNeeds(anyMap(),anyMap(),anyMap(),eq("sew"),anySet(),anyMap())).thenReturn(List.of());
        var tasks=new ProductionTaskService(jdbc,bom,new ProductionTaskMaterials(jdbc));
        var mapper=JsonMapper.builder().build();
        var actor=new AtomicLong();
        try (var spring=mockStatic(SpringUtil.class); var login=mockStatic(LoginHelper.class); var permission=mockStatic(StpUtil.class)) {
            spring.when(() -> SpringUtil.getBean(JsonMapper.class)).thenReturn(mapper);
            login.when(LoginHelper::getUserId).thenAnswer(call -> actor.get());
            permission.when(() -> StpUtil.hasPermission(EXECUTE)).thenReturn(true);
            new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                long order=OrderTestFixtures.approvedOrder(jdbc);
                long cutter=scalar(jdbc,"SELECT created_by FROM biz_customer_order WHERE id=?",order);
                long sewer=OrderTestFixtures.salesperson(jdbc);
                actor.set(cutter);
                org(jdbc,-122001,0,"0","【测试】车间","车间");
                org(jdbc,-122002,-122001,"0,-122001","【测试】裁剪组","小组");
                org(jdbc,-122003,-122001,"0,-122001","【测试】缝制组","小组");
                jdbc.update("INSERT INTO sys_person_ext(user_id,group_id) VALUES (?,?),(?,?)",cutter,-122002,sewer,-122003);
                long scheme=scalar(jdbc,"INSERT INTO base_category_scheme(scheme_code,scheme_name) VALUES ('QA-TASK','【测试】任务') RETURNING scheme_id");
                long category=scalar(jdbc,"""
                    INSERT INTO base_category(scheme_id,category_code,category_name) VALUES (?,'QA-TASK','【测试】款式') RETURNING category_id
                    """,scheme);
                long style=scalar(jdbc,"""
                    INSERT INTO rd_style(internal_code,style_name,category_id,create_by)
                    VALUES ('QA-TASK','【测试】任务款',?,?) RETURNING style_id
                    """,category,cutter);
                long process=scalar(jdbc,"INSERT INTO rd_style_process_plan(style_id,created_by) VALUES (?,?) RETURNING id",style,cutter);
                long version=scalar(jdbc,"""
                    INSERT INTO rd_style_process_version(plan_id,version_no,state,document,created_by,updated_by)
                    VALUES (?,1,'published','{}',?,?) RETURNING id
                    """,process,cutter,cutter);
                for (String stageKey : List.of("cut","sew")) {
                    long stage=scalar(jdbc,"SELECT id FROM biz_production_stage WHERE legacy_key=?",stageKey);
                    long operation=scalar(jdbc,"""
                        INSERT INTO biz_production_operation(code,mnemonic_code,name,stage_id) VALUES (?,'QA',?,?) RETURNING id
                        ""","QA-TASK-"+stageKey,"【测试】"+stageKey,stage);
                    jdbc.update("INSERT INTO rd_style_process_node_ref(version_id,node_key,stage_id,operation_id) VALUES (?,?,?,?)",
                        version,stageKey,stage,operation);
                }
                var stages=List.of(Map.of("key","cut","name","裁剪","start","2026-12-21","end","2026-12-22"),
                    Map.of("key","sew","name","缝制","start","2026-12-22","end","2026-12-23"));
                long plan=scalar(jdbc,"""
                    INSERT INTO biz_production_plan(plan_no,order_id,order_revision,document,created_by,updated_by)
                    VALUES ('QA-TASK',?,1,?::jsonb,?,?) RETURNING id
                    """,order,JsonUtils.toJsonString(Map.of("outputConfirmedAt","2026-12-21","groups",
                        List.of(Map.of("poNumber","PO-1","deliveryIndex",0,"stages",stages,
                            "lines",List.of(Map.of("lineKey","spec","styleId",Long.toString(style),"production",10)))))),cutter,cutter);
                long schedule=scalar(jdbc,"""
                    INSERT INTO biz_production_work(work_no,kind,plan_id,order_id,document,created_by,updated_by)
                    VALUES ('QA-TASK','schedule',?,?,?::jsonb,?,?) RETURNING id
                    """,plan,order,JsonUtils.toJsonString(Map.of("stages",stages,"groups",List.of(Map.of("poNumber","PO-1","deliveryIndex",0)))),
                    cutter,cutter);
                long warehouse=scalar(jdbc,"""
                    INSERT INTO inv_warehouse(warehouse_code,warehouse_name,manager_user_id)
                    VALUES ('QA-TASK','【测试】仓库',?) RETURNING warehouse_id
                    """,cutter);
                var cut=new Issue(schedule,"PO-1",0,"cut","spec",-122001L,-122002L,10,version);
                var sew=new Issue(schedule,"PO-1",0,"sew","spec",-122001L,-122003L,6,version);
                assertThrows(ServiceException.class,() -> tasks.issue(cut));
                var receipt=tasks.receiveMaterial(new Receipt(plan,warehouse,"QA-REC","QA-BATCH","test-fabric","purchase",
                    new BigDecimal("22"),new BigDecimal("20"),"【测试】22 米实收，20 米合格"));
                var receiptId=Long.valueOf(receipt.get("id").toString());
                tasks.allocate(new Allocation(plan,receiptId,"PO-1",0,"cut","spec",new BigDecimal("20")));
                assertThrows(ServiceException.class,() -> tasks.allocate(new Allocation(plan,receiptId,"PO-1",0,"cut","spec",BigDecimal.ONE)));
                jdbc.update("UPDATE inv_warehouse SET status='1' WHERE warehouse_id=?",warehouse);
                assertThrows(ServiceException.class,() -> tasks.issue(cut));
                jdbc.update("UPDATE inv_warehouse SET status='0' WHERE warehouse_id=?",warehouse);
                long task=Long.parseLong(tasks.issue(cut).get("id").toString());
                assertThrows(ServiceException.class,() -> tasks.action(task,"start",action(1,null,null,null)));
                tasks.action(task,"issue-material",action(1,null,null,null));
                tasks.action(task,"return-material",action(2,null,null,null));
                tasks.action(task,"issue-material",action(3,null,null,null));
                tasks.action(task,"start",action(4,null,null,null));
                tasks.action(task,"report",action(5,6,null,null));
                assertThrows(ServiceException.class,() -> tasks.action(task,"complete",action(6,null,6,null)));
                tasks.action(task,"report",action(6,4,null,null));
                tasks.action(task,"complete",action(7,null,9,null));
                tasks.action(task,"transfer",action(8,7,null,-122003L));
                assertThrows(ServiceException.class,() -> tasks.issue(sew));
                assertThrows(ServiceException.class,() -> tasks.action(task,"receive",action(9,6,null,-122003L)));
                actor.set(sewer);
                tasks.action(task,"receive",action(9,6,null,-122003L));
                assertThrows(ServiceException.class,() -> tasks.action(task,"receive",action(9,1,null,-122003L)));
                assertEquals(6,tasks.issue(sew).get("quantity"));
                assertThrows(ServiceException.class,() -> tasks.issue(sew));
                assertEquals(3L,scalar(jdbc,"SELECT count(*) FROM biz_production_material_movement"));
                assertEquals(1,tasks.detail(task).get("receivableQuantity"));
                assertThrows(ServiceException.class,() -> ProductionTaskService.requireNoExecution(jdbc,plan));
            });
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named="ZY_TEST_INSTANCE_NONCE",matches=".+")
    void purchaseReceiptsFollowTheOriginalSelfOrderAccessOnReadAndAllocation() {
        var env=System.getenv();
        var ds=new DriverManagerDataSource(env.get("ZY_TEST_JDBC_URL"),env.get("ZY_TEST_DB_USER"),env.get("ZY_TEST_DB_PASSWORD"));
        var jdbc=new JdbcTemplate(ds);
        assertEquals(env.get("ZY_TEST_INSTANCE_NONCE"),jdbc.queryForObject("SELECT current_setting('zy.flyway_trial')",String.class));
        assertEquals("zy_flyway_scenario",jdbc.queryForObject("SELECT current_database()",String.class));
        var stock=new ProductionTaskMaterials(jdbc);
        var actor=new AtomicLong();
        var selfList=new AtomicBoolean();
        var selfReview=new AtomicBoolean();
        try (var login=mockStatic(LoginHelper.class); var permission=mockStatic(StpUtil.class)) {
            login.when(LoginHelper::getUserId).thenAnswer(call -> actor.get());
            permission.when(() -> StpUtil.hasPermission(SelfOrderProductionSource.LIST_PERMISSION)).thenAnswer(call -> selfList.get());
            permission.when(() -> StpUtil.hasPermission("order:self-order:review")).thenAnswer(call -> selfReview.get());
            new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                long order=OrderTestFixtures.approvedOrder(jdbc);
                long buyer=scalar(jdbc,"SELECT created_by FROM biz_customer_order WHERE id=?",order);
                long other=OrderTestFixtures.salesperson(jdbc);
                long company=OrderTestFixtures.company(jdbc);
                actor.set(buyer);
                // 有意令受限自主订单与目标客户订单共用数字主键，防止货权判断按数字混淆来源。
                long mine=OrderTestFixtures.company(jdbc);
                jdbc.update("""
                    INSERT INTO biz_self_order(id,order_no,company_id,target_date,document,created_by,status)
                    VALUES (?,'QA-TASK-PRIVATE',?,'2026-12-21','{}',?,'approved'),
                           (?,'QA-TASK-OWN',?,'2026-12-21','{}',?,'approved')
                    """,order,company,other,mine,company,buyer);
                long target=scalar(jdbc,"""
                    INSERT INTO biz_production_plan(plan_no,order_id,order_revision,po_number,document,created_by,updated_by)
                    VALUES ('QA-RECEIPT-CUSTOMER',?,1,'PO-1','{}',?,?) RETURNING id
                    """,order,buyer,buyer);
                long privatePlan=selfPlan(jdbc,order,other,"QA-RECEIPT-PRIVATE");
                long ownPlan=selfPlan(jdbc,mine,buyer,"QA-RECEIPT-OWN");
                long warehouse=scalar(jdbc,"""
                    INSERT INTO inv_warehouse(warehouse_code,warehouse_name,manager_user_id)
                    VALUES ('QA-RECEIPT','【测试】仓库',?) RETURNING warehouse_id
                    """,buyer);
                long privateReceipt=receipt(jdbc,privatePlan,warehouse,other,"QA-PRIVATE");
                long ownReceipt=receipt(jdbc,ownPlan,warehouse,buyer,"QA-OWN");
                long customerReceipt=receipt(jdbc,target,warehouse,buyer,"QA-CUSTOMER");
                var plan=new ProductionTaskService.Plan(target,order,null,1,true,Map.of(),Map.of());
                var need=List.of(new ExecutionNeed("qa-material","【测试】采购物料","purchase",BigDecimal.ONE,"qa-v1"));
                var privateAllocation=new Allocation(target,privateReceipt,"PO-1",null,"cut","spec",BigDecimal.ONE);
                var ownAllocation=new Allocation(target,ownReceipt,"PO-1",null,"cut","spec",BigDecimal.ONE);

                assertEquals(List.of(Long.toString(customerReceipt)),receiptIds(stock,target,order));
                assertThrows(ServiceException.class,() -> stock.allocate(ownAllocation,plan,need));
                selfList.set(true);
                assertEquals(List.of(Long.toString(customerReceipt),Long.toString(ownReceipt)),receiptIds(stock,target,order));
                assertThrows(ServiceException.class,() -> stock.allocate(privateAllocation,plan,need));
                assertEquals(0L,scalar(jdbc,"SELECT count(*) FROM biz_production_material_allocation WHERE plan_id=?",target));

                // 本人有权的采购批次仍可分给不同来源的客户投产；审核权限也可以访问授权范围内的原单。
                stock.allocate(ownAllocation,plan,need);
                selfReview.set(true);
                assertEquals(List.of(Long.toString(customerReceipt),Long.toString(ownReceipt),Long.toString(privateReceipt)),
                    receiptIds(stock,target,order));
                stock.allocate(privateAllocation,plan,need);
                assertEquals(2L,scalar(jdbc,"SELECT count(*) FROM biz_production_material_allocation WHERE plan_id=?",target));
            });
        }
    }

    private static List<String> receiptIds(ProductionTaskMaterials stock,long plan,long order) {
        return ProductionTaskService.maps(stock.read(plan,order).get("receipts")).stream()
            .map(row -> row.get("id").toString()).toList();
    }

    private static long selfPlan(JdbcTemplate jdbc,long order,long user,String number) {
        return scalar(jdbc,"""
            INSERT INTO biz_production_plan(plan_no,self_order_id,order_revision,document,created_by,updated_by)
            VALUES (?,?,1,'{"groups":[{"scopeKey":"self"}]}',?,?) RETURNING id
            """,number,order,user,user);
    }

    private static long receipt(JdbcTemplate jdbc,long plan,long warehouse,long user,String number) {
        return scalar(jdbc,"""
            INSERT INTO biz_production_material_receipt(plan_id,warehouse_id,receipt_no,batch_no,material_key,supply,
                received_quantity,qualified_quantity,remark,created_by)
            VALUES (?,?,?,?,'qa-material','purchase',20,20,'【测试】收货备注',?) RETURNING id
            """,plan,warehouse,number,number,user);
    }

    private static Action action(int revision,Integer quantity,Integer qualified,Long group) {
        return new Action(revision,quantity,qualified,"【测试】任务执行",group);
    }

    private static void org(JdbcTemplate jdbc,long id,long parent,String ancestors,String name,String category) {
        jdbc.update("""
            INSERT INTO sys_org(org_id,parent_id,ancestors,org_name,org_category,order_num,status,del_flag,create_time)
            VALUES (?,?,?,?,?,1,'0','0',now())
            """,id,parent,ancestors,name,category);
    }

    private static long scalar(JdbcTemplate jdbc,String sql,Object... args) {
        return jdbc.queryForObject(sql,Long.class,args);
    }

}
