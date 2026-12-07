/*
 * 文件用途：向受控智能体暴露裁剪类型基础资料 MCP 能力。
 * 文件版本：1.0.0
 * 功能目的：让当前有权限的员工通过智能体查询和维护可复用的裁剪类型目录。
 * 设计思路：MCP 仅做输入与权限边界适配；编码、名称唯一性、引用保护、事务和业务审计继续由统一目录控制器负责。
 * 实现方法：查询使用 list 权限，新增、编辑/启停、删除分别使用 add、edit、remove 权限；校验 ID 与状态后调用既有目录控制器方法。
 * 关键约束：新增空编码时沿用裁剪类型固定数字序列（4 位起步，最多20位），不开放编码规则设置；被款式构成引用的资料不可删除。
 * 依赖与引用：StyleCutStructureController.java；Docs/API/款式部件裁片API.md；Docs/Skills/裁剪类型资料/SKILL.md；Docs/AI/织云AI集成总体规划.md
 * 当前责任人：JY
 * 最近修改人员：Codex（智能体）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-01
 * 修改标记：ZY-ERP-20261201-裁剪类型资料验收后补齐MCP能力；ZY-ERP-20261201-目录新增编辑删除权限拆分
 * 最近测试时间：2026-12-01
 * 测试人员：Codex（开发自测）
 * 测试状态：MCP 静态契约、Skill ToolCallback 读取测试和后端打包通过；开发服务已重启且 /hello 正常；认证工具发现与员工权限实调待员工会话核验
 */
package org.dromara.web.mcp;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.web.controller.StyleCutStructureController;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 裁剪类型 MCP 适配器；基础资料控制器继续执行最终业务权限、校验、事务和审计。 / MCP adapter for cutting-type records. */
@Component
@RequiredArgsConstructor
public class StyleCutTypeMcpTools {
    private final StyleCutStructureController controller;

    /** 查询当前员工有权查看的裁剪类型，并可按数字编码、助记码或名称筛选。 / List accessible cutting types by code, mnemonic or name. */
    @McpTool(name = "cut_type_catalog_list", description = "查询裁剪类型资料目录，返回数字编码、助记码、名称、状态、引用数、排序及创建/修改审计信息；需要 rd:cut-type:list 权限")
    public R<?> list(
        @McpToolParam(description = "可选关键词；省略、空串或纯空格表示不筛选；MCP 参数不传 JSON null；同时匹配数字编码、助记码和名称", required = false)
        String keyword) {
        StpUtil.checkPermission("rd:cut-type:list");
        return controller.catalog("cutType", keyword);
    }

    /** 新增裁剪类型；空编码由既有四位起步的纯数字序列生成。 / Create a cutting type using its fixed numeric sequence when code is blank. */
    @McpTool(name = "cut_type_catalog_create", description = "新增裁剪类型资料；调用前展示编码（手工数字编码或将生成的4位起步流水）、名称、助记码、排序和备注并取得员工本次明确确认；需要 rd:cut-type:list 与 rd:cut-type:add 权限")
    public R<?> create(
        @McpToolParam(description = "必填裁剪类型名称；最多80字，同目录不区分大小写唯一") String name,
        @McpToolParam(description = "可选数字编码字符串；省略或空串时由服务端按裁剪类型流水生成，4位起步且超过后自然扩展；手工值须为4至20位纯数字并保留前导零；MCP 参数不传 JSON null", required = false) String code,
        @McpToolParam(description = "可选助记码；省略或空串时按名称生成拼音首字母；非空值须为1至100位英文字母或数字，保存时统一转大写；MCP 参数不传 JSON null", required = false) String mnemonicCode,
        @McpToolParam(description = "可选排序；省略时默认0，范围0至1000000", required = false) Integer sortOrder,
        @McpToolParam(description = "可选备注；省略或空串保存为空，最多500字；MCP 参数不传 JSON null", required = false) String remark) {
        StpUtil.checkPermission("rd:cut-type:list");
        StpUtil.checkPermission("rd:cut-type:add");
        return controller.addCatalog("cutType", new StyleCutStructureController.CatalogInput(
            name, mnemonicCode, sortOrder, remark, code));
    }

    /** 修改裁剪类型；省略编码或助记码分别保留当前值，助记码显式留空会按名称重算。 / Update a cutting type while preserving omitted values. */
    @McpTool(name = "cut_type_catalog_update", description = "修改裁剪类型资料；调用前读取并展示当前值、目标值及其款式构成引用影响并取得员工本次明确确认；需要 rd:cut-type:list 与 rd:cut-type:edit 权限")
    public R<?> update(
        @McpToolParam(description = "裁剪类型ID，正十进制字符串；从 cut_type_catalog_list 结果复制") String id,
        @McpToolParam(description = "必填新裁剪类型名称；最多80字，同目录不区分大小写唯一") String name,
        @McpToolParam(description = "可选新数字编码字符串；省略表示保留原编码；提供时须为4至20位纯数字，保留前导零；MCP 参数不传 JSON null", required = false) String code,
        @McpToolParam(description = "可选新助记码；省略表示保留原值，空串表示按新名称重新生成；非空值须为1至100位英文字母或数字，保存时统一转大写；MCP 参数不传 JSON null", required = false) String mnemonicCode,
        @McpToolParam(description = "必填排序；范围0至1000000；需从查询结果传回或明确设置") Integer sortOrder,
        @McpToolParam(description = "必填备注；空串表示清空；最多500字") String remark) {
        StpUtil.checkPermission("rd:cut-type:list");
        StpUtil.checkPermission("rd:cut-type:edit");
        Long cutTypeId = McpInputValidator.requirePositiveId(id, "裁剪类型ID");
        return controller.editCatalog("cutType", cutTypeId, new StyleCutStructureController.CatalogInput(
            name, mnemonicCode, sortOrder, remark, code));
    }

    /** 启停裁剪类型；停用阻止新引用但保留现有款式历史关系。 / Enable or disable a type without removing existing references. */
    @McpTool(name = "cut_type_catalog_set_status", description = "启用或停用裁剪类型；调用前展示编码、名称、当前/目标状态及停用对新款式引用的影响，并取得员工本次明确确认；需要 rd:cut-type:list 与 rd:cut-type:edit 权限")
    public R<?> setStatus(
        @McpToolParam(description = "裁剪类型ID，正十进制字符串；从 cut_type_catalog_list 结果复制") String id,
        @McpToolParam(description = "目标状态：字符串0启用、字符串1停用") String status) {
        StpUtil.checkPermission("rd:cut-type:list");
        StpUtil.checkPermission("rd:cut-type:edit");
        Long cutTypeId = McpInputValidator.requirePositiveId(id, "裁剪类型ID");
        String flag = McpInputValidator.requireBinaryFlag(status, "裁剪类型状态");
        return controller.statusCatalog("cutType", cutTypeId, Map.of("status", flag));
    }

    /** 删除未被款式构成引用的裁剪类型；控制器会重新检查引用数并记录审计。 / Delete an unreferenced type; the controller rechecks references and records audit. */
    @McpTool(name = "cut_type_catalog_delete", description = "物理删除未被款式构成引用的裁剪类型；调用前展示编码、名称和引用数并取得员工本次明确确认；引用数大于0时服务端拒绝删除，需 rd:cut-type:list 与 rd:cut-type:remove 权限")
    public R<?> delete(
        @McpToolParam(description = "裁剪类型ID，正十进制字符串；从 cut_type_catalog_list 结果复制") String id) {
        StpUtil.checkPermission("rd:cut-type:list");
        StpUtil.checkPermission("rd:cut-type:remove");
        return controller.removeCatalog("cutType", McpInputValidator.requirePositiveId(id, "裁剪类型ID"));
    }
}
