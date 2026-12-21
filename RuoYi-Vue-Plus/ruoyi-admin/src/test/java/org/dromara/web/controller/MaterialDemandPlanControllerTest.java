/*
 * 修改标记：ZY-ERP-20261221-自主投产物料需求，验证自主范围、同编号客户隔离及订单授权。
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 测试人员：待确认（Codex 自动化验证）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 测试状态：后端结果见本次统一投产组合验证。
 * 文件版本：1.1.0
 * 文件用途：验证物料需求计划控制器对嵌套请求字段和 ID 类型的处理。
 * 功能目的：确保请求中的业务 ID 保持十进制字符串，且空集合准确对应无变更。
 * 设计思路：先以 Jackson 3 反序列化真实 JSON 请求，再验证明细 ID 转换和参数校验。
 * 实现方法：覆盖大整数字符串、数值型和非法 ID 拒绝、null 与空列表行为。
 * 关键约束：Jackson 不得先把大整数转为 Long/Double 后再校验来源类型。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/controller/MaterialDemandPlanController.java；Docs/API/物料需求计划API.md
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
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-21
 * 修改标记：ZY-ERP-20261221-统一投产第二批，验证自主投产不得读取或写入客户正式需求关联。
 * 最近测试时间：待复测
 * 测试人员：待确认（自动化验证见任务记录）
 * 测试状态：待复测，见 OrderAdjustmentContractTest、MaterialDemandPlanControllerTest。
 */
/*
 * 文件用途：验证物料需求计划控制器对嵌套请求字段和 ID 类型的处理。
 * 文件版本：1.0.0
 * 功能目的：确保请求中的业务 ID 保持十进制字符串，且空集合准确对应无变更。
 * 设计思路：先以 Jackson 3 反序列化真实 JSON 请求，再验证明细 ID 转换和参数校验。
 * 实现方法：覆盖大整数字符串、数值型和非法 ID 拒绝、null 与空列表行为。
 * 关键约束：Jackson 不得先把大整数转为 Long/Double 后再校验来源类型。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/controller/MaterialDemandPlanController.java；Docs/API/物料需求计划API.md
 * 当前责任人：JY
 * 最近修改人员：Codex（智能体）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261117-物料需求计划；覆盖数量调整 ID 的字符串约束及取消动作的 SQL 参数绑定
 * 最近测试时间：2026-12-09
 * 测试人员：Codex（智能体）
 * 测试状态：通过（4 项控制器契约测试）
 * 测试范围与记录位置：Maven Surefire 报告
 */
package org.dromara.web.controller;

import cn.dev33.satoken.stp.StpUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.web.service.BusinessApprovalWorkflowService;
import org.dromara.web.service.CategoryAccessService;
import org.dromara.web.service.MaterialDemandPlanService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.dromara.common.satoken.utils.LoginHelper;

/** 物料需求计划列表的可选筛选参数须兼容内部调用传入的 null。 / Verify null-safe optional filters on material demand plan lists. */
class MaterialDemandPlanControllerTest {

    /** 已审核且算料完成的同范围需求才能被生产调度新引用。 */
    @Test
    void productionRequiresApprovedReadyDemandInScope() {
        var source=Map.<String,Object>of("orderId","10");
        var valid=new LinkedHashMap<String,Object>(Map.of("orderId","10","status","approved","calculationStatus","ready"));
        assertEquals(true,MaterialDemandPlanController.isSelectableDemand(25L,source,valid));
        valid.put("status","draft");
        assertEquals(false,MaterialDemandPlanController.isSelectableDemand(25L,source,valid));
        valid.put("status","approved");valid.put("calculationStatus","outdated");
        assertEquals(false,MaterialDemandPlanController.isSelectableDemand(25L,source,valid));
        valid.put("calculationStatus","ready");valid.put("outputPlanId","26");
        assertEquals(false,MaterialDemandPlanController.isSelectableDemand(25L,source,valid));
        valid.put("outputPlanId","25");
        assertEquals(true,MaterialDemandPlanController.isSelectableDemand(25L,source,valid));
        valid.put("reverseApprovalPending",true);
        assertEquals(false,MaterialDemandPlanController.isSelectableDemand(25L,source,valid));
        valid.put("reverseApprovalPending",false);
        valid.put("orderId","11");
        assertEquals(false,MaterialDemandPlanController.isSelectableDemand(25L,source,valid));
    }

    @Test
    void selfDemandSelectionRequiresItsProductionAndOwner() {
        var source=Map.<String,Object>of("selfOrderId","10");
        var ownDemand=Map.<String,Object>of("selfOrderId","10","status","approved","calculationStatus","ready","outputPlanId","25");
        var customerDemand=Map.<String,Object>of("orderId","10","status","approved","calculationStatus","ready","outputPlanId","25");
        assertEquals(true,MaterialDemandPlanController.isSelectableDemand(25L,source,ownDemand));
        assertEquals(false,MaterialDemandPlanController.isSelectableDemand(26L,source,ownDemand));
        assertEquals(false,MaterialDemandPlanController.isSelectableDemand(25L,source,customerDemand));

        var jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(),any(Object[].class))).thenReturn(List.of(source));
        var controller=new MaterialDemandPlanController(jdbc,null,null,null);
        try (var session=mockStatic(LoginHelper.class); var permissions=mockStatic(StpUtil.class)) {
            session.when(LoginHelper::getUserId).thenReturn(7L);
            var readError=assertThrows(ServiceException.class,()->controller.forProduction(25L));
            var writeError=assertThrows(ServiceException.class,()->controller.selectForProduction(25L,
                new MaterialDemandPlanController.DemandSelection(1,"77")));
            assertEquals("自主订单不存在或不可访问",readError.getMessage());
            assertEquals(readError.getMessage(),writeError.getMessage());
        }
    }

    /** 计划明细 ID 在 JSON 中必须是十进制字符串，数值节点和非法字符串拒绝。 / Require decimal-string item IDs and reject numeric JSON values. */
    @Test
    void quantityChangesRequireStringIds() {
        var mapper = JsonMapper.builder().build();
        // 使用与 HTTP 转换器同代的 Jackson 3 反序列化，再验证大整数 ID 不经数值转换。
        var stringId = mapper.readValue("""
            {"itemId":"2114531897794859001","plannedQuantity":"120.50000000"}
            """, MaterialDemandPlanController.QuantityItemRequest.class);
        assertEquals(List.of(new MaterialDemandPlanService.QuantityChange(2114531897794859001L, new BigDecimal("120.50000000"))),
            MaterialDemandPlanController.quantityChanges(List.of(stringId)));

        var numericId = mapper.readValue("""
            {"itemId":12,"plannedQuantity":"1"}
            """, MaterialDemandPlanController.QuantityItemRequest.class);
        assertThrows(ServiceException.class, () -> MaterialDemandPlanController.quantityChanges(List.of(numericId)));
        var invalidId = new MaterialDemandPlanController.QuantityItemRequest(
            "+12", BigDecimal.ONE);
        assertThrows(ServiceException.class, () -> MaterialDemandPlanController.quantityChanges(List.of(invalidId)));
        assertThrows(ServiceException.class, () -> MaterialDemandPlanController.quantityChanges(List.of(
            new MaterialDemandPlanController.QuantityItemRequest("0", BigDecimal.ONE))));
    }

    /** 空明细列表按服务层既有行为表示无变更，不要求数量调整原因。 / Preserve the service's no-op behavior for absent or empty changes. */
    @Test
    void absentQuantityChangesRemainNoOp() {
        assertNull(MaterialDemandPlanController.quantityChanges(null));
        assertEquals(List.of(), MaterialDemandPlanController.quantityChanges(List.of()));
    }

    /** 通过真实的命名参数展开验证取消原因以及旧状态校验的绑定位置。 */
    @Test
    void cancellingDraftBindsReasonAndUsesOriginalRevision() throws Exception {
        var jdbc=mock(JdbcTemplate.class);
        var plans=mock(MaterialDemandPlanService.class);
        var controller=new MaterialDemandPlanController(jdbc,plans,mock(BusinessApprovalWorkflowService.class),mock(CategoryAccessService.class));
        var before=Map.<String,Object>of("status","draft","revision",2,"items",List.of());
        var after=new LinkedHashMap<String,Object>(Map.of("status","cancelled","revision",3,"planNo","MRP-TEST"));
        when(plans.detail(21L,true)).thenReturn(before);
        when(plans.detail(21L,false)).thenReturn(after);

        var connection=mock(Connection.class);
        var statement=mock(PreparedStatement.class);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(jdbc.update(any(PreparedStatementCreator.class))).thenAnswer(call -> {
            PreparedStatementCreator binding=call.getArgument(0);
            binding.createPreparedStatement(connection);
            return 1;
        });

        try (var session=mockStatic(LoginHelper.class); var permissions=mockStatic(StpUtil.class);
             var audit=mockStatic(BusinessAudit.class)) {
            session.when(LoginHelper::getUserId).thenReturn(51L);
            var result=controller.transition(21L,new MaterialDemandPlanController.Action(2,"cancel"," 调整采购安排 "));
            assertEquals("cancelled",result.getData().get("status"));
            permissions.verify(() -> StpUtil.checkPermission("order:material-demand-plan:cancel"));
            audit.verify(() -> BusinessAudit.record("取消物料需求计划",21L,"计划单号",
                Map.of("计划单号","MRP-TEST","状态","draft","修订号",2),
                Map.of("计划单号","MRP-TEST","状态","cancelled","修订号",3,"原因","调整采购安排")));
        }
        verify(statement).setString(1,"cancelled");
        verify(statement).setString(12,"cancel");
        verify(statement).setString(13,"调整采购安排");
        verify(statement).setObject(16,21L);
        verify(statement).setObject(17,2);
        verify(statement).setString(18,"draft");
    }

    /** MCP 等内部 Java 调用绕过 HTTP 默认值时，空参数仍须表示不过滤。 / Null direct-call arguments must mean no filter, just like omitted HTTP parameters. */
    @Test
    void listWithNullFiltersBuildsUnfilteredQuery() {
        RecordingJdbcTemplate jdbc = new RecordingJdbcTemplate();
        MaterialDemandPlanController controller = new MaterialDemandPlanController(
            jdbc, mock(MaterialDemandPlanService.class), mock(BusinessApprovalWorkflowService.class), mock(CategoryAccessService.class));

        try (var session = mockStatic(LoginHelper.class); var permissions=mockStatic(StpUtil.class)) {
            controller.list(null, null, null, null, 1, 20);
        }

        assertEquals(1, jdbc.calls.size());
        assertEquals(List.of("", "%%", "%%", "%%", "%%", "%%", "", "", "", "", "", "%%", false, 20, 0L), jdbc.calls.getFirst().args());
        assertEquals(true, jdbc.calls.getFirst().sql().contains("AND p.self_order_id IS NULL"));
        assertEquals(true, jdbc.calls.getFirst().sql().contains("AND (?='' OR p.status=?)"));
        assertEquals(true, jdbc.calls.getFirst().sql().contains("AND (?='' OR p.calculation_status=?)"));
    }

    /** 记录列表查询 SQL 和绑定参数，不依赖数据库或计划测试数据。 / Capture the list query without database or plan fixtures. */
    private static final class RecordingJdbcTemplate extends JdbcTemplate {
        private final List<SqlCall> calls = new ArrayList<>();

        /** 返回固定总数，便于断言控制器查询参数而不启动数据库。 / Return a fixed count so controller bindings can be asserted without a database. */
        @Override
        public <T> T queryForObject(String sql, Class<T> type, Object... args) {
            return type.cast(0L);
        }

        /** 记录分页 SQL 与参数，模拟空列表结果。 / Capture paged SQL and parameters while returning an empty result set. */
        @Override
        public List<Map<String, Object>> queryForList(String sql, Object... args) {
            calls.add(new SqlCall(sql, Arrays.asList(args.clone())));
            return List.of();
        }
    }

    private record SqlCall(String sql, List<Object> args) {
    }
}
