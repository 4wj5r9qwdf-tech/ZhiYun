/*
 * 文件用途：验证建筑列表状态筛选、用途分类和默认分类类型参数。
 * 文件版本：1.1.0
 * 功能目的：核对状态枚举、用途归属及默认分类类型的授权回退。
 * 设计思路：用模拟的查询和分类授权调用控制器，不连接真实数据库。
 * 实现方法：校验筛选绑定和失败短路；覆盖节点 ID 混用、无权节点拒绝及不可用默认类型回退。
 * 关键约束：状态编码 0/1/2 见档案字段矩阵；默认项须指向有可用节点的授权类型。
 * 依赖与引用：BuildingController.java；Docs/API/建筑档案API.md
 * 当前责任人：JY
 * 最近修改人员：Codex（智能体）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-07
 * 修改标记：ZY-ERP-20261207-兼容默认分类类型首次配置及全部授权分类
 * 最近测试时间：2026-12-07
 * 测试人员：Codex（智能体）
 * 测试状态：后端定向测试及打包通过
 * 测试范围与记录位置：Docs/项目记录/测试与验收清单.md
 */
package org.dromara.web.controller;

import org.junit.jupiter.api.Test;
import org.dromara.system.domain.SysConfig;
import org.dromara.system.mapper.SysConfigMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.dromara.web.service.CategoryAccessService;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import org.mockito.ArgumentCaptor;

class BuildingControllerTest {

    @Test
    void listBindsClassificationTypeAndMaintenanceStatus() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(java.util.List.of());
        BuildingController controller = new BuildingController(jdbcTemplate, new CategoryAccessService(jdbcTemplate), mock(SysConfigMapper.class));

        var result = controller.list(null, null, "2", null, 51L);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> parameters = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).queryForList(sql.capture(), parameters.capture());
        assertTrue(sql.getValue().contains("AND b.status = ?"));
        assertTrue(sql.getValue().contains("AND c.scheme_id = ?"));
        assertArrayEquals(new Object[] {51L, "2"}, parameters.getValue());
        assertEquals(0, result.getData().size());
    }

    @Test
    void listRejectsUnknownStatusBeforeQuerying() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        BuildingController controller = new BuildingController(jdbcTemplate, mock(CategoryAccessService.class), mock(SysConfigMapper.class));

        var result = controller.list(null, null, "3", null, null);

        assertTrue(result.getMsg().contains("0（在用）、1（闲置）或2（维修）"));
        verifyNoInteractions(jdbcTemplate);
    }
    @Test
    void categoryOptionsPreserveAuthorizedNodesFromDifferentSchemes() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CategoryAccessService access = mock(CategoryAccessService.class);
        Map<String, Object> building = Map.of("schemeId", "51",
            "id", "9007199254740993", "name", "门卫室", "selectable", true);
        var rows = List.of(building, Map.of("schemeId", "5", "id", "8"));
        when(access.options()).thenReturn(Map.of("rows", rows));
        assertEquals(rows, new BuildingController(jdbc, access, mock(SysConfigMapper.class)).categoryOptions().getData());
    }

    @Test
    void addRejectsCategoryOutsideEmployeeGrants() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CategoryAccessService access = mock(CategoryAccessService.class);
        long categoryId = 9007199254740993L;
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("WHERE category_id=?"), org.mockito.ArgumentMatchers.eq(categoryId)))
            .thenReturn(List.of(Map.of("category_id", categoryId, "scheme_id", 51L)));
        when(jdbc.queryForList(org.mockito.ArgumentMatchers.contains("FOR SHARE"), org.mockito.ArgumentMatchers.eq(51L)))
            .thenReturn(List.of(Map.of("scheme_id", 51L)));
        var result = new BuildingController(jdbc, access, mock(SysConfigMapper.class))
            .add(Map.of("plantName", "门卫室", "categoryId", Long.toString(categoryId)));
        assertTrue(result.getMsg().contains("请选择"));
        verify(access).categoryAllowed(categoryId);
    }

    @Test
    void defaultCategoryExposesOnlyAnAuthorizedActiveSelection() {
        CategoryAccessService access = mock(CategoryAccessService.class);
        SysConfigMapper configMapper = mock(SysConfigMapper.class);
        SysConfig config = new SysConfig();
        String id = "9007199254740993";
        config.setConfigValue(id);
        when(configMapper.selectOne(any())).thenReturn(config);
        Map<String, Object> selectable = Map.of("id", "8", "schemeId", id, "schemeName", "资产分类", "selectable", true);
        Map<String, Object> navigationOnly = Map.of("id", "8", "schemeId", id, "schemeName", "资产分类", "selectable", false);
        when(access.options()).thenReturn(Map.of("rows", List.of(selectable)), Map.of("rows", List.of(navigationOnly)));
        BuildingController controller = new BuildingController(mock(JdbcTemplate.class), access, configMapper);

        var schemes = List.of(new BuildingController.CategoryScheme(id, "资产分类"));
        assertEquals(new BuildingController.DefaultCategory(id, false, List.of(selectable), schemes, true), controller.defaultCategory().getData());
        assertEquals(new BuildingController.DefaultCategory("", true, List.of(navigationOnly), List.of(), true), controller.defaultCategory().getData());
    }

    @Test
    void savingDefaultCategoryRejectsNodeIdInPlaceOfTypeId() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        CategoryAccessService access = mock(CategoryAccessService.class);
        SysConfigMapper configMapper = mock(SysConfigMapper.class);
        when(access.options()).thenReturn(Map.of("rows", List.of(Map.of("id", "8", "schemeId", "5", "schemeName", "资产分类", "selectable", true))));
        BuildingController controller = new BuildingController(jdbc, access, configMapper);

        assertTrue(controller.updateDefaultCategory(Map.of("schemeId", "8")).getMsg().contains("分类类型"));
        verify(configMapper).selectOne(any());
        verifyNoMoreInteractions(configMapper);
    }

    @Test
    void distinguishesAFirstVisitFromAnExplicitAllSelectionAndPreventsOverwritingIt() {
        CategoryAccessService access = mock(CategoryAccessService.class);
        SysConfigMapper configMapper = mock(SysConfigMapper.class);
        when(access.options()).thenReturn(Map.of("rows", List.of()));
        SysConfig config = new SysConfig();
        config.setConfigValue("");
        when(configMapper.selectOne(any())).thenReturn(config);
        BuildingController controller = new BuildingController(mock(JdbcTemplate.class), access, configMapper);

        assertEquals(new BuildingController.DefaultCategory("", false, List.of(), List.of(), false), controller.defaultCategory().getData());
        config.setConfigValue("ALL");
        assertEquals(new BuildingController.DefaultCategory("", false, List.of(), List.of(), true), controller.defaultCategory().getData());
        assertEquals(409, controller.updateDefaultCategory(Map.of("schemeId", "", "initialOnly", true)).getCode());
    }
}
