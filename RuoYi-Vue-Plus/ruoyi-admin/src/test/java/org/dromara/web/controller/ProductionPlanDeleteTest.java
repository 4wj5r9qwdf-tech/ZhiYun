/*
 * 文件版本：1.0.0
 * 文件用途：回归验证生产计划单列表的删除接口。
 * 功能目的：保护已确认计划和并发修改，核对删除标记及审计字段。
 * 设计思路：隔离登录、数据库和审计依赖，直接调用生产控制器验证状态边界。
 * 实现方法：分别构造草稿、已取消、已确认及旧修订号的计划快照。
 * 关键约束：只执行逻辑删除，原单据状态和快照继续留存。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/controller/ProductionPlanController.java；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员：待确认
 * 初始开发时间：2026-12-09
 * 当前责任人：待确认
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
 * 文件用途：回归验证生产计划单列表的删除接口。
 * 文件版本：1.0.0
 * 功能目的：保护已确认计划和并发修改，核对删除标记及审计字段。
 * 设计思路：隔离登录、数据库和审计依赖，直接调用生产控制器验证状态边界。
 * 实现方法：分别构造草稿、已取消、已确认及旧修订号的计划快照。
 * 关键约束：只执行逻辑删除，原单据状态和快照继续留存。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/controller/ProductionPlanController.java；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员、当前责任人、最近修改人员：待确认
 * 初始开发时间、最近修改时间：2026-12-09
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261207-生产计划列表删除
 * 最近测试时间、测试人员及结果：见任务文档。
 */
package org.dromara.web.controller;

import cn.hutool.extra.spring.SpringUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductionPlanDeleteTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ProductionPlanController controller = new ProductionPlanController(jdbc,null,null);

    @BeforeAll
    static void provideJsonMapper() {
        // 使用真实 JSON 解析快照，测试仅替代 Spring 提供映射器的入口。
        var mapper = JsonMapper.builder().build();
        try (var spring = mockStatic(SpringUtil.class)) {
            spring.when(() -> SpringUtil.getBean(JsonMapper.class)).thenReturn(mapper);
            JsonUtils.getJsonMapper();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"draft","cancelled"})
    void marksPlanDeletedAndRecordsAuditWithoutChangingOriginalStatus(String status) {
        givenPlan(status);
        try (var login = mockStatic(LoginHelper.class); var audit = mockStatic(BusinessAudit.class)) {
            login.when(LoginHelper::getUserId).thenReturn(3L);
            assertEquals(200,controller.delete(9L,2).getCode());
            verify(jdbc).update(contains("SET deleted_at=now(),deleted_by=?"),eq(3L),eq(3L),eq(9L));
            var before = new LinkedHashMap<String,Object>();
            before.put("planNo","PP-TEST");
            before.put("status",status);
            before.put("revision",2);
            before.put("productionTotal",12);
            before.put("cancelReason",null);
            before.put("计划编制方式","按投产量算料");
            before.put("已删除",false);
            var after = new LinkedHashMap<>(before);
            after.put("revision",3);
            after.put("已删除",true);
            audit.verify(() -> BusinessAudit.record("删除生产计划",9L,"planNo",before,after));
        }
    }

    @Test
    void rejectsDeletingConfirmedPlan() {
        givenPlan("confirmed");
        assertEquals("仅草稿和已取消的生产计划可删除",
            assertThrows(ServiceException.class,() -> controller.delete(9L,2)).getMessage());
        verify(jdbc,never()).update(anyString(),eq(3L),eq(3L),eq(9L));
    }

    @Test
    void rejectsDeletingAtAnOldRevision() {
        givenPlan("draft");
        assertEquals("计划版本已变化，请刷新后重试",
            assertThrows(ServiceException.class,() -> controller.delete(9L,1)).getMessage());
        verify(jdbc,never()).update(anyString(),eq(3L),eq(3L),eq(9L));
    }

    private void givenPlan(String status) {
        when(jdbc.queryForList(contains("SELECT order_id"),eq(Long.class),eq(9L))).thenReturn(List.of(7L));
        when(jdbc.queryForList(contains("FOR UPDATE OF p"),eq(9L))).thenReturn(List.of(new LinkedHashMap<>(Map.of(
            "status",status,"document","{}","revision",2,"planNo","PP-TEST","productionTotal",12))));
    }
}
