/*
 * 文件用途：验证款式部件裁剪构成 API 权限边界、短数字编码格式和全名称助记码规则。
 * 文件版本：1.1.0
 * 功能目的：确保目录数字编码保留四位前导零，助记码覆盖名称中每个汉字。
 * 设计思路：用反射核对 REST 路径和权限注解；编码生成规则测试不依赖数据库。
 * 实现方法：覆盖统一款式配置 API、四位/扩位数字编码、中文首字母和混合字符助记码。
 * 关键约束：帽子生成 MZ、袖子生成 XZ；数字编码不使用资料主键拼接。
 * 依赖与引用：StyleCutStructureController.java；Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md
 * 初始开发人员：Codex（智能体）
 * 初始开发时间：2026-11-25
 * 当前责任人：JY
 * 最近修改人员：Codex（智能体）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-11-29
 * 修改标记：ZY-ERP-20261127-基础资料数字编码与全名称助记码；ZY-ERP-20261129-核对部件与裁片编码规则错误类别
 * 最近测试时间：2026-11-29
 * 测试人员：Codex（开发自测）
 * 测试状态：本轮目标 Maven 测试 7 项通过，0 失败、0 错误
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
import static org.junit.jupiter.api.Assertions.assertThrows;

class StyleCutStructureControllerTest {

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

    @Test
    void styleConfigurationHasOneReadAndWriteRouteWithUnifiedPermission() throws Exception {
        assertEndpoint("structure", GetMapping.class, "/cut-composition/{styleId}", "rd:style-cut-composition:list");
        assertEndpoint("saveStructure", PutMapping.class, "/cut-composition/{styleId}", "rd:style-cut-composition:list", "rd:style-cut-composition:edit");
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
