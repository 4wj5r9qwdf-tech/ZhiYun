/*
 * 文件版本：1.0.0
 * 文件用途：验证款式控制器的生产模式与单款规格输入边界。
 * 功能目的：阻止套装请求携带会被忽略的颜色、尺码或排除组合数据。
 * 设计思路：直接检查模式校验规则，不连接数据库或写入款式记录。
 * 实现方法：验证单款允许完整规格，套装允许省略规格但拒绝任何非 null 单款规格集合。
 * 关键约束：完整写入契约不得静默忽略调用方提交的字段。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/controller/StyleController.java；Docs/API/款式档案API.md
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
 * 文件用途：验证款式控制器的生产模式与单款规格输入边界。
 * 文件版本：1.0.0
 * 功能目的：阻止套装请求携带会被忽略的颜色、尺码或排除组合数据。
 * 设计思路：直接检查模式校验规则，不连接数据库或写入款式记录。
 * 实现方法：验证单款允许完整规格，套装允许省略规格但拒绝任何非 null 单款规格集合。
 * 关键约束：完整写入契约不得静默忽略调用方提交的字段。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/controller/StyleController.java；Docs/API/款式档案API.md
 * 当前责任人：JY
 * 最近修改人员：Codex（智能体）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-11-21
 * 修改标记：ZY-ERP-20261121-款式模式字段契约；覆盖套装拒绝单款规格字段
 * 最近测试时间：2026-11-21
 * 测试人员：Codex（智能体）
 * 测试状态：通过（2 项生产模式契约测试）
 * 测试范围与记录位置：StyleControllerContractTest；Maven Surefire 报告
 */
package org.dromara.web.controller;

import cn.hutool.extra.spring.SpringUtil;
import cn.dev33.satoken.stp.StpUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.web.service.CategoryAccessService;
import org.dromara.web.mcp.StyleMcpTools;
import org.dromara.web.service.StyleMeasurements;
import org.dromara.web.service.StyleMeasurements.Document;
import org.dromara.web.service.StyleMeasurements.Point;
import org.dromara.web.service.StyleMeasurements.Value;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class StyleControllerContractTest {

    @Test
    void singleStyleCanSubmitSpecificationCollections() {
        assertDoesNotThrow(() -> StyleController.validateStyleSpecificationMode(
            "single", List.of(20001L), List.of(30001L), List.of()));
    }

    @Test
    void setStyleMustOmitSingleStyleSpecificationCollections() {
        assertDoesNotThrow(() -> StyleController.validateStyleSpecificationMode("combined", null, null, null));
        assertThrows(ServiceException.class, () -> StyleController.validateStyleSpecificationMode(
            "combined", List.of(), List.of(), List.of()));
        assertThrows(ServiceException.class, () -> StyleController.validateStyleSpecificationMode(
            "separate", null, null, List.of()));
    }

    @Test
    void measurementsKeepIndependentSizeStandardsAndZeroToleranceOverrides() {
        var m = new Value("10", new BigDecimal("68.000"), BigDecimal.ZERO, null);
        var l = new Value("20", new BigDecimal("70"), null, new BigDecimal("1.25"));
        var sizeTable = new Document("cm", List.of(chest(m,l,new Value("30",null,null,null))));
        var normalized = StyleMeasurements.validate(sizeTable, Set.of("10","20","30"), Set.of("42"));
        var point = normalized.points().getFirst();
        assertEquals(List.of(new Value("10",new BigDecimal("68"),BigDecimal.ZERO,null),l),point.values());
        assertEquals(new BigDecimal("0.5"),point.minusTolerance());
        assertEquals("42",point.illustrationOssId());
    }

    @Test
    void measurementsRejectForeignReferencesDuplicateSizesAndInvalidNumbers() {
        var m = new Value("10", new BigDecimal("68"), null, null);
        assertThrows(ServiceException.class, () -> StyleMeasurements.validate(new Document("cm", List.of(chest(m))), Set.of("20"), Set.of("42")));
        assertThrows(ServiceException.class, () -> StyleMeasurements.validate(new Document("cm", List.of(chest(m))), Set.of("10"), Set.of("99")));
        assertThrows(ServiceException.class, () -> StyleMeasurements.validate(new Document("cm", List.of(chest(m,m))), Set.of("10","20"), Set.of("42")));
        var negative = new Value("10", BigDecimal.TEN, BigDecimal.valueOf(-1), null);
        assertThrows(ServiceException.class, () -> StyleMeasurements.validate(new Document("cm", List.of(chest(negative))), Set.of("10"), Set.of("42")));
    }

    @Test
    void legacySavesRetainOtherMeasurementsWhenRemovingSizeOrImage() {
        var m = new Value("10", new BigDecimal("68"), null, null);
        var l = new Value("20", new BigDecimal("70"), null, null);
        var kept = StyleMeasurements.retainReferences(new Document("cm", List.of(chest(m,l))), Set.of("20"), Set.of());
        assertEquals(List.of(l),kept.points().getFirst().values());
        assertNull(kept.points().getFirst().illustrationOssId());
        assertEquals("chest",kept.points().getFirst().id());
    }

    @Test
    @EnabledIfEnvironmentVariable(named="ZY_STYLE_MEASUREMENT_TEST_DB",matches="1")
    void storesMeasurementsWithTheStyleAndPrunesRemovedSizesInPostgres() {
        var env=System.getenv();
        assertTrue(Set.of("localhost","127.0.0.1","::1").contains(env.get("DB_HOST")));
        var ds=new DriverManagerDataSource("jdbc:postgresql://"+env.get("DB_HOST")+":"+env.get("DB_PORT")+"/"+env.get("DB_NAME"),
            env.get("DB_USER"),env.get("DB_PASSWORD"));
        var jdbc=new JdbcTemplate(ds);
        var categories=mock(CategoryAccessService.class);
        // 业务写入在事务回滚环境验证。真实员工授权由 HTTP 测试单独覆盖。
        doAnswer(call -> {
            ((StringBuilder) call.getArgument(0)).append("TRUE");
            return null;
        }).when(categories).appendScope(any(),anyList(),anyString(),nullable(CategoryAccessService.Scope.class));
        when(categories.categoryAllowed(anyLong())).thenReturn(true);
        when(categories.categoryIsActive(anyLong())).thenReturn(true);
        var controller=new StyleController(jdbc,categories,null);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        try (var login=mockStatic(LoginHelper.class);var spring=mockStatic(SpringUtil.class);var permission=mockStatic(StpUtil.class)) {
            login.when(LoginHelper::getUserId).thenReturn(-1L);
            spring.when(()->SpringUtil.getBean(JsonMapper.class)).thenReturn(JsonMapper.builder().build());
            new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                long category=jdbc.queryForObject("SELECT category_id FROM base_category ORDER BY category_id LIMIT 1",Long.class);
                // 尺码由本测试创建，初始化后的空业务库也能验证保存及移除。
                var sizes = jdbc.queryForList("INSERT INTO sys_size(name) VALUES ('QA·S'), ('QA·M') RETURNING id", Long.class);
                String code="QA-SIZE-"+UUID.randomUUID();
                var value=new Value(sizes.getFirst().toString(),new BigDecimal("68"),BigDecimal.ZERO,null);
                var point=new Point("length","衣长","从肩点量至下摆",BigDecimal.ONE,BigDecimal.ONE,null,List.of(value));
                var table=new Document("cm",List.of(point));
                long styleId=Long.parseLong(controller.create(input(code,category,sizes,table)).getData());
                assertEquals(table,controller.configuration(styleId).getData().get("measurements"));
                // 旧客户端省略新增字段时保留尺寸资料，去掉对应尺码后才清理单元格。
                controller.update(styleId,input(code,category,sizes,null));
                assertEquals(table,controller.configuration(styleId).getData().get("measurements"));
                controller.update(styleId,input(code,category,List.of(sizes.getLast()),null));
                var saved=(Document)controller.configuration(styleId).getData().get("measurements");
                assertTrue(saved.points().getFirst().values().isEmpty());
                assertEquals(point.method(),saved.points().getFirst().method());
                // 在同一回滚事务实际调用 MCP 创建和更新，核对尺寸 JSON 转换及最终回读。
                var mcp=new StyleMcpTools(controller);
                var body=new java.util.LinkedHashMap<String,Object>();
                body.put("styleCode","QA-SIZE-MCP-"+UUID.randomUUID());
                body.put("name","测试MCP尺寸");
                body.put("categoryId",Long.toString(category));
                body.put("productionMode","single");
                body.put("colorIds",List.of());
                body.put("sizeIds",List.of(sizes.getFirst().toString()));
                body.put("excludedPairs",List.of());
                body.put("measurements",Map.of("unit","cm","points",List.of(Map.of(
                    "id","length","name","衣长","minusTolerance",0.5,
                    "values",List.of(Map.of("sizeId",sizes.getFirst().toString(),"standard",68))))));
                long mcpId=Long.parseLong((String)mcp.create(body).getData());
                var first=(Document)controller.configuration(mcpId).getData().get("measurements");
                assertEquals(0,new BigDecimal("68").compareTo(first.points().getFirst().values().getFirst().standard()));
                body.put("customerId",null);
                body.put("season",null);
                body.put("description",null);
                body.put("coverOssId",null);
                body.put("remark",null);
                body.put("sameHanger",false);
                body.put("measurements",Map.of("unit","cm","points",List.of(Map.of(
                    "id","length","name","衣长","values",List.of(Map.of(
                        "sizeId",sizes.getFirst().toString(),"standard",70,"minusTolerance",0))))));
                mcp.update(Long.toString(mcpId),body);
                var second=(Document)controller.configuration(mcpId).getData().get("measurements");
                assertEquals(0,new BigDecimal("70").compareTo(second.points().getFirst().values().getFirst().standard()));
                assertEquals(0,BigDecimal.ZERO.compareTo(second.points().getFirst().values().getFirst().minusTolerance()));
            });
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    private StyleController.StyleInput input(String code,long category,List<Long> sizes,Document measurements) {
        return new StyleController.StyleInput(code,"测试尺寸规格",null,category,"", "",null,"",null,
            "single",false,List.of(),new ArrayList<>(),new ArrayList<>(sizes),List.of(),null,List.of(),measurements);
    }

    private Point chest(Value... values) {
        return new Point("chest","胸围","腋下平量",new BigDecimal("0.5"),BigDecimal.ONE,"42",List.of(values));
    }
}
