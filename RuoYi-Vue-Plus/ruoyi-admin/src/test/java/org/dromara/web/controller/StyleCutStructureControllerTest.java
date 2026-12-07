/*
 * 文件用途：验证款式部件裁剪构成 API 权限边界、短数字编码格式和全名称助记码规则。
 * 文件版本：1.2.0
 * 功能目的：确保目录数字编码规则、助记码规则和裁剪类型审计字段查询契约正确。
 * 设计思路：用反射核对 REST 路径和权限注解，并用无数据库单测验证编码与查询 SQL 契约。
 * 实现方法：覆盖统一款式配置 API、编码规则、中文首字母及裁剪类型与其他目录的审计字段差异。
 * 关键约束：帽子生成 MZ、袖子生成 XZ；数字编码不使用资料主键拼接。
 * 依赖与引用：StyleCutStructureController.java；Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md
 * 初始开发人员：Codex（智能体）
 * 初始开发时间：2026-11-25
 * 当前责任人：JY
 * 最近修改人员：Codex（智能体）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-01
 * 修改标记：ZY-ERP-20261201-基础目录新增编辑删除权限拆分
 * 最近测试时间：待本轮验证
 * 测试人员：Codex（开发自测）
 * 测试状态：本文件目标 Maven 测试 9 项通过，0 失败、0 错误
 * 测试范围与记录位置：本文件；Maven Surefire 报告；Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md 第六节
 */
package org.dromara.web.controller;

import org.dromara.common.core.exception.ServiceException;
import cn.dev33.satoken.annotation.SaCheckPermission;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.DeleteMapping;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StyleCutStructureControllerTest {

    /** 各基础目录新增、编辑/启停、删除映射到互不混用的权限点；列表另受 list 权限保护。 */
    @Test
    void eachCatalogOperationUsesItsOwnPermission() {
        for (String[] catalog : java.util.List.of(
            new String[] {"part", "rd:component"},
            new String[] {"cutType", "rd:cut-type"},
            new String[] {"piece", "rd:pattern-piece"})) {
            var kind = StyleCutStructureController.CatalogKind.parse(catalog[0]);
            assertEquals(catalog[1] + ":add", kind.permissionFor(StyleCutStructureController.CatalogAction.ADD));
            assertEquals(catalog[1] + ":edit", kind.permissionFor(StyleCutStructureController.CatalogAction.EDIT));
            assertEquals(catalog[1] + ":remove", kind.permissionFor(StyleCutStructureController.CatalogAction.REMOVE));
            assertNull(kind.permissionFor(StyleCutStructureController.CatalogAction.READ));
        }
    }

    @Test
    void componentAndPieceRulesUseCategorySpecificErrorsAndRequireConfigEditPermission() throws Exception {
        StyleCutStructureController.validatePieceRule(new StyleCutStructureController.PieceCodeRule(true, "BJ", 4, 1));
        ServiceException pieceError = assertThrows(ServiceException.class,
            () -> StyleCutStructureController.validatePieceRule(new StyleCutStructureController.PieceCodeRule(true, "BJ", 0, 1)));
        assertEquals("裁片编码规则无效：前缀最多10位，位数1至10，起始号1至9999999999", pieceError.getMessage());
        ServiceException componentError = assertThrows(ServiceException.class,
            () -> StyleCutStructureController.validateComponentRule(new StyleCutStructureController.PieceCodeRule(true, "BJ", 0, 1)));
        assertEquals("部件编码规则无效：前缀最多10位，位数1至10，起始号1至9999999999", componentError.getMessage());
        assertThrows(ServiceException.class, () -> StyleCutStructureController.validatePieceRule(new StyleCutStructureController.PieceCodeRule(true, "BJ", 4, 0)));
        assertEndpoint("updateComponentCodeRule", PostMapping.class, "/component-code-rule", "system:config:edit");
    }

    @Test
    void mnemonicCodesIncludeEveryChineseCharacterInitial() {
        assertEquals("QP", StyleCutStructureController.pinyinInitials("前片"));
        assertEquals("MZ", StyleCutStructureController.pinyinInitials("帽子"));
        assertEquals("XZ", StyleCutStructureController.pinyinInitials("袖子"));
        assertEquals("SQP", StyleCutStructureController.pinyinInitials("上前片"));
        assertEquals("AL", StyleCutStructureController.pinyinInitials("A领"));
        assertEquals("A1L", StyleCutStructureController.pinyinInitials("A-1领"));
    }

    @Test
    void numericCodesKeepLeadingZeroAndExpandAfterFourDigits() {
        assertEquals("0001", StyleCutStructureController.formatNumericCode(1));
        assertEquals("9999", StyleCutStructureController.formatNumericCode(9999));
        assertEquals("10000", StyleCutStructureController.formatNumericCode(10000));
    }

    @Test
    void mnemonicCanBeEditedAndOmittedEditsKeepTheCurrentValue() {
        assertEquals("CUSTOM9", StyleCutStructureController.resolveMnemonic("custom9", "帽子", null));
        assertEquals("MZ", StyleCutStructureController.resolveMnemonic("", "帽子", null));
        assertEquals("KEEP", StyleCutStructureController.resolveMnemonic(null, "新名称", "KEEP"));
        assertThrows(ServiceException.class, () -> StyleCutStructureController.resolveMnemonic("not valid", "帽子", null));
    }

    @Test
    void mnemonicCodeRequiresAtLeastOneSupportedCharacter() {
        assertThrows(ServiceException.class, () -> StyleCutStructureController.pinyinInitials("-"));
    }

    /** 裁剪类型列表应返回可读审计人员姓名；其他共用目录列表不扩展这些字段。 */
    @Test
    void cutTypeCatalogListIncludesCreatorAndUpdaterNames() {
        String cutTypeSql = StyleCutStructureController.catalogListSql("cutType", false);
        assertTrue(cutTypeSql.contains("AS \"creatorName\""));
        assertTrue(cutTypeSql.contains("AS \"updaterName\""));
        assertTrue(cutTypeSql.contains("sys_user creator ON creator.user_id=catalog.create_by"));
        assertTrue(cutTypeSql.contains("sys_user updater ON updater.user_id=catalog.update_by"));
        assertTrue(cutTypeSql.contains("AS \"createTime\""));
        assertTrue(cutTypeSql.contains("AS \"updateTime\""));

        String componentSql = StyleCutStructureController.catalogListSql("part", false);
        assertFalse(componentSql.contains("creatorName"));
        assertFalse(componentSql.contains("updaterName"));
        assertFalse(componentSql.contains("JOIN sys_user"));
    }

    @Test
    void styleConfigurationHasOneReadAndWriteRouteWithUnifiedPermission() throws Exception {
        assertEndpoint("structure", GetMapping.class, "/cut-composition/{styleId}", "rd:style-cut-composition:list");
        assertEndpoint("saveStructure", PutMapping.class, "/cut-composition/{styleId}", "rd:style-cut-composition:list");
        assertEquals("rd:style-cut-composition:add", StyleCutStructureController.compositionWritePermission(0));
        assertEquals("rd:style-cut-composition:edit", StyleCutStructureController.compositionWritePermission(1));
    }

    @Test
    void documentDeleteHasIndependentPermission() throws Exception {
        assertEndpoint("deleteStructure", DeleteMapping.class, "/cut-composition/{styleId}", "rd:style-cut-composition:list", "rd:style-cut-composition:remove");
    }

    /** 通过实际 MVC 路径和后端注解验证款式所有层级只由同一组功能权限保护。 */
    private static void assertEndpoint(String methodName, Class<? extends java.lang.annotation.Annotation> mappingType,
                                       String expectedPath, String... expectedPermissions) throws Exception {
        Method method = java.util.Arrays.stream(StyleCutStructureController.class.getDeclaredMethods())
            .filter(candidate -> candidate.getName().equals(methodName)).findFirst().orElseThrow();
        Object mapping = method.getAnnotation(mappingType);
        String[] paths = (String[]) mappingType.getMethod("value").invoke(mapping);
        assertEquals(expectedPath, paths[0]);
        assertEquals(java.util.List.of(expectedPermissions), java.util.List.of(method.getAnnotation(SaCheckPermission.class).value()));
    }
}
