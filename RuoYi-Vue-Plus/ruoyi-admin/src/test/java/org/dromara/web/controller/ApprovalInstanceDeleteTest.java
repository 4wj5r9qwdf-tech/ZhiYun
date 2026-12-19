/*
 * 文件版本：1.0.0
 * 文件用途：验证审批实例管理直接删除对业务单据和引擎记录的影响。
 * 功能目的：防止直接删除使审批中的单据或历史审批记录失去流程依据。
 * 设计思路：从织云实例管理控制器调用真实 LiteFlow 删除链和 Warm-Flow 持久层。
 * 实现方法：仅用独立 PostgreSQL 初始化库，按用例在回滚事务中造数、删除并回读。
 * 关键约束：限制连接本机隔离库，使用测试替身模拟普通发起人。
 * 依赖与引用：sql/初始化ERP开发库.sql；Docs/项目记录/2026-12-19-审批实例与套装历史配套.md
 * 初始开发人员：待确认
 * 初始开发时间：2026-12-19
 * 当前责任人：待确认
 * 最近修改人员：待确认
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-审批实例与套装历史配套，回归审批实例的直接删除边界。
 * 最近测试时间：2026-12-19
 * 测试人员：待确认
 * 测试状态：隔离 PostgreSQL 直接删除回归 15 项通过，已核对合成记录回滚。
 * 测试范围与记录位置：Docs/项目记录/2026-12-19-审批实例与套装历史配套.md
 */
package org.dromara.web.controller;

import cn.hutool.extra.spring.SpringUtil;
import com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.yomahub.liteflow.flow.FlowBus;
import com.yomahub.liteflow.spi.spring.SpringAware;
import com.yomahub.liteflow.springboot.config.LiteflowMainAutoConfiguration;
import com.yomahub.liteflow.springboot.config.LiteflowPropertyAutoConfiguration;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.common.liteflow.component.NoopComponent;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.warm.flow.spring.boot.config.FlowAutoConfig;
import org.dromara.workflow.api.WorkflowService;
import org.dromara.workflow.api.event.ProcessDeleteEvent;
import org.dromara.workflow.controller.FlwInstanceController;
import org.dromara.workflow.handler.FlowProcessEventHandler;
import org.dromara.workflow.liteflow.instance.InstanceDeleteEventComponent;
import org.dromara.workflow.liteflow.instance.InstanceDeleteExecuteComponent;
import org.dromara.workflow.liteflow.instance.InstanceDeleteExistsComponent;
import org.dromara.workflow.liteflow.instance.InstanceDeleteLoadComponent;
import org.dromara.workflow.mapper.FlwCategoryMapper;
import org.dromara.workflow.mapper.FlwInstanceMapper;
import org.dromara.workflow.service.IFlwTaskService;
import org.dromara.workflow.service.impl.FlwInstanceServiceImpl;
import org.dromara.workflow.service.impl.WorkflowServiceImpl;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

@EnabledIfEnvironmentVariable(named = "ZY_APPROVAL_DELETE_TEST_DB", matches = "1")
class ApprovalInstanceDeleteTest {

    private static final String FLOW_CODE = "QA-instance-delete";
    private static final List<Integer> RUNNING_ROWS = List.of(1, 1, 1, 1, 1);
    private static final List<Integer> HISTORY_ROWS = List.of(1, 0, 1, 0, 1);
    private static final List<Integer> NO_ROWS = List.of(0, 0, 0, 0, 0);
    private static AnnotationConfigApplicationContext context;
    private static ConfigurableListableBeanFactory previousBeanFactory;
    private static ApplicationContext previousApplicationContext;
    private static ApplicationContext previousWarmFlowContext;
    private static ApplicationContext previousLiteFlowContext;
    private static JdbcTemplate jdbc;
    private static FlwInstanceController controller;
    private static DeleteEvents events;

    @BeforeAll
    static void initializeIsolatedWorkflow() {
        Map<String, String> env = System.getenv();
        // 只接受隔离验证脚本为临时 PostgreSQL 实例设置的连接。
        assertEquals("127.0.0.1", env.get("DB_HOST"));
        assertEquals("zy_accept", env.get("DB_NAME"));
        assertEquals("zy_local_only", env.get("DB_USER"));
        previousApplicationContext = SpringUtils.context();
        previousBeanFactory = previousApplicationContext == null ? null : SpringUtil.getConfigurableBeanFactory();
        previousWarmFlowContext = org.dromara.warm.plugin.modes.sb.utils.SpringUtil.getApplicationContext();
        previousLiteFlowContext = SpringAware.getApplicationContext();
        context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("isolated-workflow", Map.of(
            "warm-flow.enabled", true, "warm-flow.timer-enabled", false,
            "liteflow.rule-source", "classpath:liteflow/instance-chain.el.xml")));
        context.registerBean(DataSource.class, () -> new DriverManagerDataSource(
            "jdbc:postgresql://" + env.get("DB_HOST") + ":" + env.get("DB_PORT") + "/" + env.get("DB_NAME"),
            env.get("DB_USER"), env.get("DB_PASSWORD")));
        context.register(WorkflowTestConfiguration.class);
        context.refresh();
        jdbc = context.getBean(JdbcTemplate.class);
        controller = context.getBean(FlwInstanceController.class);
        events = context.getBean(DeleteEvents.class);
    }

    @AfterAll
    static void closeWorkflow() {
        if (context != null) {
            context.close();
            // 独立上下文关闭后恢复公共查找入口，避免把已关闭的上下文留给同一 JVM 的其他测试。
            if (previousLiteFlowContext == null) {
                FlowBus.cleanCache();
            }
            var spring = new SpringUtil();
            spring.postProcessBeanFactory(previousBeanFactory);
            spring.setApplicationContext(previousApplicationContext);
            new SpringAware().setApplicationContext(previousLiteFlowContext);
            new org.dromara.warm.plugin.modes.sb.utils.SpringUtil().setApplicationContext(previousWarmFlowContext);
        }
    }

    @ParameterizedTest
    @CsvSource({
        "customer_order, false",
        "customer_order, true",
        "material_demand_plan, false",
        "material_demand_plan, true",
        "customer_order_unapprove, false",
        "customer_order_unapprove, true",
        "material_demand_plan_unapprove, false",
        "material_demand_plan_unapprove, true"
    })
    void rejectsRunningAndHistoricalBusinessApprovals(String businessType, boolean history) {
        inRollbackTransaction(fixture -> {
            var instance = fixture.instance(history, UUID.randomUUID().toString());
            String linkState = history ? "approved" : "pending";
            boolean reversal = businessType.endsWith("_unapprove");
            String documentState = history || reversal ? "approved" : "submitted";
            long documentId = fixture.link(instance, businessType, documentState, linkState, instance.id());
            assertEquals(history ? HISTORY_ROWS : RUNNING_ROWS, instance.rows(false));

            assertProtected(() -> deleteByInstanceId(history, instance.id()));
            assertEquals(history ? HISTORY_ROWS : RUNNING_ROWS, instance.rows(false));
            assertEquals(documentState, fixture.documentStatus(businessType, documentId));
            assertEquals(linkState, linkState(instance));
            if (reversal) {
                assertEquals(linkState, jdbc.queryForObject("""
                    SELECT state FROM biz_document_reversal_request WHERE instance_id=?
                    """, String.class, instance.id()));
            }
            assertTrue(events.businessKeys.isEmpty());
        });
    }

    @Test
    void rejectsWholeHistoricalBatchBeforeAnyDeleteEventOrDataChange() {
        inRollbackTransaction(fixture -> {
            var standalone = fixture.instance(true, UUID.randomUUID().toString());
            var linked = fixture.instance(true, UUID.randomUUID().toString());
            fixture.link(linked, "customer_order", "approved", "approved", linked.id());

            assertProtected(() -> deleteByInstanceId(true, standalone.id(), linked.id()));
            assertEquals(HISTORY_ROWS, standalone.rows(false));
            assertEquals(HISTORY_ROWS, linked.rows(false));
            assertTrue(events.businessKeys.isEmpty());
        });
    }

    @Test
    void checksBusinessKeyBeforeTheLinkReceivesTheInstanceId() {
        inRollbackTransaction(fixture -> {
            // REST 按业务 ID 的旧入口接受数值；用数值字符串构造该入口可加载的关联。
            var instance = fixture.instance(false, Long.toString(IdWorker.getId()));
            fixture.link(instance, "customer_order", "submitted", "starting", null);

            assertProtected(() -> controller.deleteByBusinessIds(List.of(Long.parseLong(instance.businessKey()))));
            assertEquals(RUNNING_ROWS, instance.rows(false));
            assertEquals("starting", linkState(instance));
            assertTrue(events.businessKeys.isEmpty());
        });
    }

    @Test
    void rejectsDeletionByWorkflowServiceBusinessKey() {
        inRollbackTransaction(fixture -> {
            var instance = fixture.instance(false, UUID.randomUUID().toString());
            fixture.link(instance, "customer_order", "submitted", "pending", instance.id());
            WorkflowService workflows = context.getBean(WorkflowService.class);

            assertProtected(() -> workflows.deleteInstance(List.of(instance.businessKey())));
            assertEquals(RUNNING_ROWS, instance.rows(false));
            assertTrue(events.businessKeys.isEmpty());
        });
    }

    @Test
    void checksAllIdsUsedByTheDeletionEvenWhenAnInstanceIsAlreadyLogicallyDeleted() {
        inRollbackTransaction(fixture -> {
            var standalone = fixture.instance(true, UUID.randomUUID().toString());
            var linked = fixture.instance(true, UUID.randomUUID().toString());
            fixture.link(linked, "customer_order", "approved", "approved", linked.id());
            jdbc.update("UPDATE flow_instance SET del_flag='1' WHERE id=?", linked.id());

            assertProtected(() -> deleteByInstanceId(true, standalone.id(), linked.id()));
            assertEquals(HISTORY_ROWS, standalone.rows(false));
            // 原实例已逻辑删除，但混批仍不能继续清除其抄送和历史记录。
            assertEquals(List.of(0, 0, 1, 0, 1), linked.rows(false));
            assertTrue(events.businessKeys.isEmpty());
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void standaloneDeletionStillPublishesTheEventAndRemovesPersonnelAndTasks(boolean history) {
        inRollbackTransaction(fixture -> {
            var standalone = fixture.instance(history, UUID.randomUUID().toString());

            assertEquals(200, deleteByInstanceId(history, standalone.id()));
            assertEquals(NO_ROWS, standalone.rows(false));
            assertEquals(List.of(standalone.businessKey()), events.businessKeys);
        });
    }

    @Test
    void preservesOwnershipCheckBeforeCheckingBusinessLinks() {
        inRollbackTransaction(fixture -> {
            var instance = fixture.instance(false, UUID.randomUUID().toString());
            fixture.link(instance, "customer_order", "submitted", "pending", instance.id());

            fixture.actor = IdWorker.getId();
            assertEquals("权限不足，无法删除流程实例信息!", assertThrows(ServiceException.class,
                () -> deleteByInstanceId(false, instance.id())).getMessage());
            assertEquals(RUNNING_ROWS, instance.rows(false));
            assertTrue(events.businessKeys.isEmpty());
        });
    }

    private static int deleteByInstanceId(boolean history, Long... ids) {
        return (history ? controller.deleteHisByInstanceIds(List.of(ids))
            : controller.deleteByInstanceIds(List.of(ids))).getCode();
    }

    private static void assertProtected(Runnable operation) {
        assertTrue(assertThrows(ServiceException.class, operation::run).getMessage().contains("已关联业务审批，不能直接删除"));
    }

    private static String linkState(InstanceFixture instance) {
        return jdbc.queryForObject("SELECT state FROM sys_approval_business_instance WHERE business_key=?",
            String.class, instance.businessKey());
    }

    private void inRollbackTransaction(Consumer<Fixture> test) {
        events.businessKeys.clear();
        var fixture = new Fixture();
        new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            fixture.initializeDocumentAndDefinition();
            // 只模拟当前人员。控制器业务、Spring 事务、事件和两个工作流引擎均走实际实现。
            try (var login = mockStatic(LoginHelper.class)) {
                login.when(LoginHelper::getUserIdStr).thenAnswer(ignored -> Long.toString(fixture.actor));
                test.accept(fixture);
            }
        });
        // 在事务外核对物理记录清理，内容包含逻辑删除行和反审核申请。
        for (var instance : fixture.instances) {
            assertEquals(NO_ROWS, instance.rows(true));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM sys_approval_business_instance WHERE business_key=?",
                Integer.class, instance.businessKey()));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM biz_document_reversal_request WHERE instance_id=?",
                Integer.class, instance.id()));
        }
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM biz_customer_order WHERE id=?",
            Integer.class, fixture.orderId));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM biz_material_demand_plan WHERE order_id=?",
            Integer.class, fixture.orderId));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM flow_definition WHERE id=?",
            Integer.class, fixture.definitionId));
    }

    private static final class Fixture {
        private final long definitionId = IdWorker.getId();
        private final List<InstanceFixture> instances = new ArrayList<>();
        private long orderId;
        private long owner;
        private long actor;

        private void initializeDocumentAndDefinition() {
            orderId = OrderTestFixtures.approvedOrder(jdbc);
            owner = jdbc.queryForObject("SELECT created_by FROM biz_customer_order WHERE id=?", Long.class, orderId);
            actor = owner;
            jdbc.update("INSERT INTO flow_definition(id,flow_code,flow_name,version) VALUES (?,?,'【测试】审批删除','1')",
                definitionId, FLOW_CODE);
        }

        private InstanceFixture instance(boolean history, String businessKey) {
            var instance = new InstanceFixture(IdWorker.getId(), businessKey, IdWorker.getId(), IdWorker.getId());
            instances.add(instance);
            jdbc.update("""
                INSERT INTO flow_instance(id,definition_id,business_id,node_type,node_code,flow_status,create_by)
                VALUES (?,?,?,1,'review',?,?)
                """, instance.id(), definitionId, businessKey, history ? "finish" : "waiting", Long.toString(owner));
            if (!history) {
                jdbc.update("""
                    INSERT INTO flow_task(id,definition_id,instance_id,node_code,node_type,flow_status)
                    VALUES (?,?,?,'review',1,'pending')
                    """, instance.task(), definitionId, instance.id());
                jdbc.update("INSERT INTO flow_user(id,type,processed_by,associated) VALUES (?,'1',?,?)",
                    IdWorker.getId(), Long.toString(owner), instance.task());
            }
            // 抄送人员挂在历史任务主键上，核对历史删除路径不会先清除抄送。
            jdbc.update("""
                INSERT INTO flow_his_task(id,definition_id,instance_id,task_id,node_code,skip_type,flow_status)
                VALUES (?,?,?,?,'review','NONE','copy')
                """, instance.copy(), definitionId, instance.id(), instance.task());
            jdbc.update("INSERT INTO flow_user(id,type,processed_by,associated) VALUES (?,'4',?,?)",
                IdWorker.getId(), Long.toString(owner), instance.copy());
            return instance;
        }

        private long link(InstanceFixture instance, String businessType, String documentState, String linkState, Long linkedId) {
            long documentId = orderId;
            if (businessType.startsWith("material_demand_plan")) {
                documentId = jdbc.queryForObject("""
                    INSERT INTO biz_material_demand_plan(order_id,order_revision,plan_no,status,workflow_instance_id,created_by)
                    VALUES (?,1,?,?,?,?) RETURNING id
                    """, Long.class, orderId, "QA-" + instance.id(), documentState,
                    businessType.endsWith("_unapprove") ? null : linkedId, owner);
            } else {
                jdbc.update("UPDATE biz_customer_order SET status=? WHERE id=?", documentState, orderId);
            }
            jdbc.update("""
                INSERT INTO sys_approval_business_instance(business_key,business_type,business_id,business_revision,
                    flow_code,instance_id,state,initiator_id)
                VALUES (?,?,?,1,?,?,?,?)
                """, instance.businessKey(), businessType, documentId, FLOW_CODE, linkedId, linkState, owner);
            if (businessType.endsWith("_unapprove")) {
                jdbc.update("""
                    INSERT INTO biz_document_reversal_request(business_type,business_id,business_revision,instance_id,
                        requested_by,reason,state)
                    VALUES (?,?,1,?,?,'【测试】申请反审核',?)
                    """, businessType, documentId, linkedId, owner, linkState);
            }
            return documentId;
        }

        private String documentStatus(String businessType, long documentId) {
            return jdbc.queryForObject(businessType.startsWith("material_demand_plan")
                ? "SELECT status FROM biz_material_demand_plan WHERE id=?"
                : "SELECT status FROM biz_customer_order WHERE id=?", String.class, documentId);
        }
    }

    private record InstanceFixture(long id, String businessKey, long task, long copy) {
        List<Integer> rows(boolean includeDeleted) {
            // 按实例、待办、历史、办理人、抄送人的顺序回读，事务外额外核对逻辑删除标记的记录。
            return jdbc.queryForObject("""
                SELECT (SELECT count(*) FROM flow_instance WHERE id=? AND (? OR del_flag='0')),
                       (SELECT count(*) FROM flow_task WHERE instance_id=? AND (? OR del_flag='0')),
                       (SELECT count(*) FROM flow_his_task WHERE instance_id=? AND (? OR del_flag='0')),
                       (SELECT count(*) FROM flow_user WHERE associated=? AND (? OR del_flag='0')),
                       (SELECT count(*) FROM flow_user WHERE associated=? AND (? OR del_flag='0'))
                """, (rs, row) -> List.of(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5)),
                id, includeDeleted, id, includeDeleted, id, includeDeleted, task, includeDeleted, copy, includeDeleted);
        }
    }

    static final class DeleteEvents {
        private final List<String> businessKeys = new ArrayList<>();

        @EventListener
        void onDelete(ProcessDeleteEvent event) {
            businessKeys.add(event.getBusinessId());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @ImportAutoConfiguration({ MybatisPlusAutoConfiguration.class, FlowAutoConfig.class,
        LiteflowPropertyAutoConfiguration.class, LiteflowMainAutoConfiguration.class })
    @Import({ SpringUtils.class, FlwInstanceController.class, FlwInstanceServiceImpl.class, WorkflowServiceImpl.class,
        DeleteEvents.class,
        InstanceDeleteLoadComponent.class, InstanceDeleteExistsComponent.class, InstanceDeleteEventComponent.class,
        InstanceDeleteExecuteComponent.class, NoopComponent.class, FlowProcessEventHandler.class })
    static class WorkflowTestConfiguration {
        @Bean
        PlatformTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource dataSource) {
            return new JdbcTemplate(dataSource);
        }

        @Bean
        NamedParameterJdbcTemplate namedParameterJdbcTemplate(JdbcTemplate jdbcTemplate) {
            return new NamedParameterJdbcTemplate(jdbcTemplate);
        }

        @Bean
        IFlwTaskService flwTaskService() {
            return mock(IFlwTaskService.class);
        }

        @Bean
        FlwInstanceMapper flwInstanceMapper() {
            return mock(FlwInstanceMapper.class);
        }

        @Bean
        FlwCategoryMapper flwCategoryMapper() {
            return mock(FlwCategoryMapper.class);
        }
    }
}
