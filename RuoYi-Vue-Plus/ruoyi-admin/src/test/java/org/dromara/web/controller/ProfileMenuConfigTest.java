/*
 * 文件版本：1.0.0
 * 文件用途：回归工作台功能卡片第三档宽高
 * 功能目的：防止功能卡片的第三档宽高在保存个人偏好时被截短。
 * 设计思路：调用控制器保存当前账户的独立尺寸并校验参数
 * 实现方法：调用控制器保存当前账户的独立尺寸并校验参数
 * 关键约束：第三档高度和宽度按各自规则保存
 * 依赖与引用：ProfileController、frontend/src/components/FunctionCardGrid.vue 三格尺寸。
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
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
 * 功能目的：防止功能卡片的第三档宽高在保存个人偏好时被截短。
 * 实现方法：调用实际控制器，核对写入当前账号的顺序和两个独立尺寸。
 * 依赖：ProfileController、frontend/src/components/FunctionCardGrid.vue 三格尺寸。
 */
package org.dromara.web.controller;

import org.dromara.common.satoken.utils.LoginHelper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;

class ProfileMenuConfigTest {

    @Test
    void savesThirdHeightAndPositionAsCurrentUserPreferences() {
        var jdbc=mock(JdbcTemplate.class);
        var controller=new ProfileController(jdbc);
        try (var login=mockStatic(LoginHelper.class)) {
            login.when(LoginHelper::getUserId).thenReturn(17L);
            var result=controller.saveMenuConfig(Map.of(
                "menuKey","brands","sort",3,"cardW",314,"cardH",478,"isTop","1","inWorkbench","0"));
            assertEquals(200,result.getCode());
            verify(jdbc).update(contains("INSERT INTO sys_user_menu_config"),
                eq(17L),eq("brands"),eq(3),eq(314),eq(478),eq(314),eq("1"),eq("0"),eq("1"));
        }
    }
}
