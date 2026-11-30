/*
 * 文件用途：向受控智能体暴露裁片资料目录和裁片自动编码规则 MCP 能力。
 * 文件版本：1.0.0
 * 功能目的：让有权限的员工通过智能体查询、维护裁片主档及其自动编码参数。
 * 设计思路：仅开放已通过用户验收的裁片资料范围，不暴露部件、裁剪类型或款式构成；沿用 REST 控制器的权限、事务、编码校验和业务审计。
 * 实现方法：每个工具按当前员工身份校验权限，校验十进制字符串 ID 后调用既有目录控制器方法。
 * 关键约束：写入前智能体必须向员工展示目标和影响并取得本次明确确认；被款式构成引用的裁片不可物理删除。
 * 依赖与引用：Docs/API/款式部件裁片API.md；Docs/Skills/裁片资料/SKILL.md；Docs/AI/织云AI集成总体规划.md
 * 初始开发人员：Codex（智能体）
 * 初始开发时间：2026-11-27
 * 当前责任人：JY
 * 最近修改人员：Codex（智能体）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-11-29
 * 修改标记：ZY-ERP-20261127-裁片资料验收后MCP接入；ZY-ERP-20261129-补齐编码字符串与助记码大小写契约
 * 最近测试时间：2026-11-29
 * 测试人员：Codex（智能体）
 * 测试状态：MCP 静态契约、Spring AI Skill 回调测试及后端打包通过；开发服务健康检查早于本轮打包，当前包未重启，认证 tools/list 与写调用待员工会话核验
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md 第六节
 */
package org.dromara.web.mcp;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.web.controller.StyleCutStructureController;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

/** 受控裁片资料 MCP 适配器；目录控制器仍负责业务校验、事务和审计。 / Controlled pattern-piece MCP adapter. */
@Component
@RequiredArgsConstructor
public class StyleCutPieceMcpTools {
    private final StyleCutStructureController controller;

    /** 按编码、助记码或名称查询裁片目录。 / Search the piece catalog by code, mnemonic or name. */
    @McpTool(name = "pattern_piece_catalog_list", description = "查询裁片资料目录，返回数字编码、助记码、名称、状态、引用数及排序；需要 rd:pattern-piece:list 权限")
    public R<?> list(
        @McpToolParam(description = "可选关键词；省略、空串或纯空格表示不筛选；MCP 参数不传JSON null；同时搜索数字编码、助记码和名称", required = false)
        String keyword) {
        StpUtil.checkPermission("rd:pattern-piece:list");
        return controller.catalog("piece", keyword);
    }

    /** 新增裁片；未提供编码时使用裁片自动编码规则。 / Create a piece, using its saved auto-code rule when code is blank. */
    @McpTool(name = "pattern_piece_catalog_create", description = "新增裁片资料；调用前展示业务编码（字符串，手工值或将生成的规则）、名称、助记码、排序和备注并取得员工本次明确确认；需要 rd:pattern-piece:list 与 rd:pattern-piece:edit 权限")
    public R<?> create(
        @McpToolParam(description = "必填裁片名称；最多100字，同目录不区分大小写唯一") String name,
        @McpToolParam(description = "可选业务编码字符串；省略或空串时按裁片自动编码规则生成；自动编码关闭时必须填写；1至20位字母、数字、点、下划线或短横线，保留前导零", required = false) String code,
        @McpToolParam(description = "可选助记码；省略或空串时按名称生成拼音首字母；非空值接受1至100位英文字母或数字，保存时统一转大写", required = false) String mnemonicCode,
        @McpToolParam(description = "可选排序；省略时默认0，范围0至1000000", required = false) Integer sortOrder,
        @McpToolParam(description = "可选备注；省略或空串保存为空；MCP 参数不传JSON null；最多500字", required = false) String remark) {
        StpUtil.checkPermission("rd:pattern-piece:list");
        StpUtil.checkPermission("rd:pattern-piece:edit");
        return controller.addCatalog("piece", new StyleCutStructureController.CatalogInput(
            name, mnemonicCode, sortOrder, remark, code));
    }

    /** 修改裁片主档；省略编码或助记码时保留原值。 / Update a piece while preserving omitted code or mnemonic values. */
    @McpTool(name = "pattern_piece_catalog_update", description = "修改裁片资料；调用前读取并展示当前值、目标值及款式构成引用影响并取得员工本次明确确认；需要 rd:pattern-piece:list 与 rd:pattern-piece:edit 权限")
    public R<?> update(
        @McpToolParam(description = "裁片ID，正十进制字符串；从 pattern_piece_catalog_list 结果复制") String id,
        @McpToolParam(description = "必填新裁片名称；最多100字，同目录不区分大小写唯一") String name,
        @McpToolParam(description = "可选新业务编码字符串；省略表示保留原编码；提供时为1至20位字母、数字、点、下划线或短横线，保留前导零", required = false) String code,
        @McpToolParam(description = "可选新助记码；省略表示保留原值，空串表示按新名称重新生成；非空值接受1至100位英文字母或数字，保存时统一转大写", required = false) String mnemonicCode,
        @McpToolParam(description = "必填排序；范围0至1000000；需从查询结果传回或明确设置") Integer sortOrder,
        @McpToolParam(description = "必填备注；空串表示清空；最多500字") String remark) {
        StpUtil.checkPermission("rd:pattern-piece:list");
        StpUtil.checkPermission("rd:pattern-piece:edit");
        Long pieceId = McpInputValidator.requirePositiveId(id, "裁片ID");
        return controller.editCatalog("piece", pieceId, new StyleCutStructureController.CatalogInput(
            name, mnemonicCode, sortOrder, remark, code));
    }

    /** 启用或停用裁片；停用保留既有款式关系。 / Enable or disable a piece while preserving its existing style relations. */
    @McpTool(name = "pattern_piece_catalog_set_status", description = "启用或停用裁片；调用前展示编码、名称、当前/目标状态及对新款式引用的影响，并取得员工本次明确确认；需要 rd:pattern-piece:list 与 rd:pattern-piece:edit 权限")
    public R<?> setStatus(
        @McpToolParam(description = "裁片ID，正十进制字符串；从 pattern_piece_catalog_list 结果复制") String id,
        @McpToolParam(description = "目标状态：字符串0启用、字符串1停用") String status) {
        StpUtil.checkPermission("rd:pattern-piece:list");
        StpUtil.checkPermission("rd:pattern-piece:edit");
        Long pieceId = McpInputValidator.requirePositiveId(id, "裁片ID");
        String flag = McpInputValidator.requireBinaryFlag(status, "裁片状态");
        return controller.statusCatalog("piece", pieceId, java.util.Map.of("status", flag));
    }

    /** 删除未被款式构成引用的裁片；被引用时服务端拒绝。 / Delete an unreferenced piece; the server rejects referenced records. */
    @McpTool(name = "pattern_piece_catalog_delete", description = "物理删除未被款式构成引用的裁片；调用前展示编码、名称和引用数并取得员工本次明确确认；引用数大于0时删除会被拒绝，需要 rd:pattern-piece:list 与 rd:pattern-piece:edit 权限")
    public R<?> delete(
        @McpToolParam(description = "裁片ID，正十进制字符串；从 pattern_piece_catalog_list 结果复制") String id) {
        StpUtil.checkPermission("rd:pattern-piece:list");
        StpUtil.checkPermission("rd:pattern-piece:edit");
        return controller.removeCatalog("piece", McpInputValidator.requirePositiveId(id, "裁片ID"));
    }

    /** 查询已保存的裁片自动编码规则。 / Read the saved pattern-piece auto-code rule. */
    @McpTool(name = "pattern_piece_code_rule_get", description = "读取裁片自动编码规则；需要 rd:pattern-piece:list、rd:style-cut-composition:list 或 system:config:list 任一权限")
    public R<?> getCodeRule() {
        StpUtil.checkPermissionOr("rd:pattern-piece:list", "rd:style-cut-composition:list", "system:config:list");
        return controller.getPieceCodeRule();
    }

    /** 修改裁片自动编码规则；流水按前缀延续且只影响后续新增。 / Update future piece generation; preserve each prefix's counter history. */
    @McpTool(name = "pattern_piece_code_rule_set", description = "修改裁片自动编码规则；调用前展示旧规则和完整新规则，说明只影响后续新增、按前缀接续历史序号并且不回收已用编号，取得员工本次明确确认；需要 system:config:edit 权限")
    public R<?> setCodeRule(
        @McpToolParam(description = "是否自动生成编码：true开启、false关闭") boolean enabled,
        @McpToolParam(description = "编码前缀；空串表示无前缀，最多10位字母、数字、点、下划线或短横线") String prefix,
        @McpToolParam(description = "序号补零位数，1至10；序号超过位数时自然扩展") int digits,
        @McpToolParam(description = "当前前缀的起始号，正整数1至9999999999；新前缀从此号起步，已有前缀接续历史最大序号") long start) {
        StpUtil.checkPermission("system:config:edit");
        return controller.updatePieceCodeRule(new StyleCutStructureController.PieceCodeRule(
            enabled, prefix, digits, start));
    }
}
