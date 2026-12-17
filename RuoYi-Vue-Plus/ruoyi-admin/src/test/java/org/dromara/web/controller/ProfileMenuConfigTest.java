/*
 * 功能目的：防止功能卡片的第三档宽高在保存个人偏好时被截短。
 * 实现方法：调用实际控制器，核对写入当前账号的顺序和两个独立尺寸。
 * 依赖：ProfileController、FunctionCardGrid.vue 三格尺寸。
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
