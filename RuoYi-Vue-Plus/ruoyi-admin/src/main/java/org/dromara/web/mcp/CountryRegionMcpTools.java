/*
 * 文件用途：向受控智能体暴露国家/地区与多级行政区资料 MCP 能力。
 * 文件版本：1.0.0
 * 功能目的：让具备对应权限的员工通过智能体查询和维护国家/地区、行政区树及行政区自动编码规则。
 * 设计思路：MCP 入口逐项执行员工权限检查，再委托 REST 控制器复用其事务、唯一性、引用保护和审计逻辑；行政区仍以稳定 ID 关联，业务编码只作可读编码。
 * 实现方法：国家目录和行政区目录分别提供查询、新增、编辑、启停、删除；行政区新增省略编码时复用按国家/直属上级前缀递增的服务端规则。
 * 关键约束：查看、新增、编辑、删除和参数设置权限分别校验；任何工具不得绕过服务端引用校验；写入前向员工展示目标及影响并取得本次明确确认。
 * 依赖与引用：CountryRegionController.java；AdministrativeRegionController.java；Docs/API/国家地区API.md；Docs/Skills/国家地区/SKILL.md；Docs/AI/织云AI集成总体规划.md
 * 初始开发人员：Codex（智能体）
 * 初始开发时间：2026-12-05
 * 当前责任人：JY
 * 最近修改人员：Codex（智能体）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-05
 * 修改标记：ZY-ERP-20261205-国家地区Skill与MCP补齐
 * 最近测试时间：2026-12-05
 * 测试人员：Codex（智能体）
 * 测试状态：Maven 后端打包通过；未运行测试及员工会话下 MCP 运行时验证
 * 测试范围与记录位置：Docs/API/国家地区API.md；Docs/项目记录/测试与验收清单.md
 */
package org.dromara.web.mcp;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.web.controller.AdministrativeRegionController;
import org.dromara.web.controller.CountryRegionController;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/** 国家/地区及其行政区层级的受控 MCP 适配器。 / Controlled MCP adapter for countries and administrative regions. */
@Component
@RequiredArgsConstructor
public class CountryRegionMcpTools {
    private final CountryRegionController countryController;
    private final AdministrativeRegionController regionController;

    /** 查询国家/地区目录，停用记录保留在结果中以支持历史值识别。 / List countries, including disabled entries for historical identification. */
    @McpTool(name = "country_region_list", description = "查询国家/地区目录，返回 country_code、name_zh、name_en、status；停用记录仅用于历史回显，不用于新选择；需要 system:country:list 权限")
    public R<?> countryList() {
        StpUtil.checkPermission("system:country:list");
        return countryController.list();
    }

    /** 新增国家或地区；由维护人员提供稳定编码。 / Create a country or region with a staff-supplied stable code. */
    @McpTool(name = "country_region_create", description = "新增国家/地区资料；调用前展示编码、中文名和英文名（如有）并取得员工本次明确确认；编码创建后不可更改；需要 system:country:add 权限")
    public R<?> countryCreate(
        @McpToolParam(description = "稳定国家/地区编码；2至12位，大写字母开头，可含大写字母、数字、下划线或短横线；中国通常使用CN；保存后不可更改") String countryCode,
        @McpToolParam(description = "必填中文名称，1至100字符") String nameZh,
        @McpToolParam(description = "可选英文名称，最多200字符；省略或空串表示不填写", required = false) String nameEn) {
        StpUtil.checkPermission("system:country:add");
        Map<String, Object> body = new HashMap<>();
        body.put("country_code", countryCode);
        body.put("name_zh", nameZh);
        body.put("name_en", nameEn);
        return countryController.add(body);
    }

    /** 修改国家/地区名称，不修改稳定编码。 / Rename a country or region without changing its stable code. */
    @McpTool(name = "country_region_update", description = "修改国家/地区中文、英文名称；countryCode为路径编码且不可修改；调用前展示当前值和目标值并取得员工本次明确确认；需要 system:country:edit 权限")
    public R<?> countryUpdate(
        @McpToolParam(description = "country_region_list 返回的稳定国家/地区编码") String countryCode,
        @McpToolParam(description = "新中文名称，必填，1至100字符") String nameZh,
        @McpToolParam(description = "新英文名称；必填传参，空串表示清除，最多200字符") String nameEn) {
        StpUtil.checkPermission("system:country:edit");
        Map<String, Object> body = new HashMap<>();
        body.put("name_zh", nameZh);
        body.put("name_en", nameEn);
        return countryController.edit(countryCode, body);
    }

    /** 启用或停用国家/地区；不改动历史客户或单据快照。 / Enable or disable a country without rewriting historical records. */
    @McpTool(name = "country_region_set_status", description = "启用或停用国家/地区；调用前展示编码、名称、当前和目标状态，并说明停用仅阻止新选择、不会改写历史记录，取得员工本次明确确认；需要 system:country:edit 权限")
    public R<?> countrySetStatus(
        @McpToolParam(description = "country_region_list 返回的稳定国家/地区编码") String countryCode,
        @McpToolParam(description = "目标状态字符串：0启用、1停用") String status) {
        StpUtil.checkPermission("system:country:edit");
        Map<String, Object> body = new HashMap<>();
        body.put("status", status);
        return countryController.status(countryCode, body);
    }

    /** 删除未被客户、地址、订单或行政区引用的国家/地区。 / Delete only an unreferenced country or region. */
    @McpTool(name = "country_region_delete", description = "软删除国家/地区；调用前展示编码和名称，并说明此工具不提供引用清单、服务端会检查客户、客户地址、订单目的地及下级行政区引用且被引用时拒绝；取得员工本次明确确认；需要 system:country:remove 权限")
    public R<?> countryDelete(
        @McpToolParam(description = "目标国家/地区稳定编码；优先从 country_region_list 取得，也可使用员工本次明确提供的编码；不得猜测") String countryCode) {
        StpUtil.checkPermission("system:country:remove");
        return countryController.delete(countryCode);
    }

    /** 查询指定国家的行政区扁平记录，父子关系由 parentId 表示。 / List a country's flat region records linked by parentId. */
    @McpTool(name = "administrative_region_list", description = "查询指定国家的全部行政区；结果是平铺数组，使用 parentId 还原任意深度树；停用节点保留用于历史回显，不得新选；需要 system:country:list 权限")
    public R<?> administrativeRegionList(
        @McpToolParam(description = "country_region_list 返回的国家/地区编码，例如CN") String countryCode) {
        StpUtil.checkPermission("system:country:list");
        return regionController.list(countryCode);
    }

    /** 新增行政区；未传编码时由服务端按国家或上级前缀生成。 / Create a region, letting the server generate its hierarchical code when omitted. */
    @McpTool(name = "administrative_region_create", description = "新增行政区；调用前展示国家、上级、名称和编码规则，说明省略code时服务端自动生成编码，并取得员工本次明确确认；需要 system:country:add 权限")
    public R<?> administrativeRegionCreate(
        @McpToolParam(description = "所属国家/地区编码，先从 country_region_list 结果取得") String countryCode,
        @McpToolParam(description = "行政区名称，必填，1至100字符；同一上级下忽略大小写唯一") String name,
        @McpToolParam(description = "可选上级行政区ID，十进制字符串；省略或空串表示新增一级行政区；须来自 administrative_region_list", required = false) String parentId,
        @McpToolParam(description = "可选业务编码字符串；省略或空串时按编码规则自动生成；规则前缀来自国家编码或上级行政区编码，每个直属上级单独递增；手工编码最多50字符，同一国家不区分大小写唯一；MCP参数不传JSON null", required = false) String code) {
        StpUtil.checkPermission("system:country:add");
        Long parent = McpInputValidator.optionalPositiveId(parentId, "上级行政区ID");
        return regionController.add(new AdministrativeRegionController.Input(countryCode, parent, name, code));
    }

    /** 更新行政区完整字段；国家归属不可更换，根节点 parentId 用空串表示。 / Replace region fields while keeping its country fixed. */
    @McpTool(name = "administrative_region_update", description = "修改行政区名称、上级和编码；所属国家不可更换；调用前读取当前地区及下级/地址/订单影响，展示完整新值并取得员工本次明确确认；有下级时不能直接改上级或已有编码；需要 system:country:edit 权限")
    public R<?> administrativeRegionUpdate(
        @McpToolParam(description = "行政区ID，正十进制字符串；从 administrative_region_list 结果复制") String id,
        @McpToolParam(description = "原所属国家/地区编码；必须与当前记录一致") String countryCode,
        @McpToolParam(description = "新上级行政区ID，十进制字符串；空串表示一级行政区；不得设为自身或下级") String parentId,
        @McpToolParam(description = "新行政区名称，必填，1至100字符") String name,
        @McpToolParam(description = "最终行政区编码；保留当前编码或传空串清空，最长50字符；有下级时不能修改已有编码") String code) {
        StpUtil.checkPermission("system:country:edit");
        Long regionId = McpInputValidator.requirePositiveId(id, "行政区ID");
        Long parent = McpInputValidator.optionalPositiveId(parentId, "上级行政区ID");
        return regionController.edit(regionId, new AdministrativeRegionController.Input(countryCode, parent, name, code));
    }

    /** 启停行政区并遵循父子状态约束。 / Change region status while preserving parent-child status rules. */
    @McpTool(name = "administrative_region_set_status", description = "启用或停用行政区；调用前展示编码、名称、当前/目标状态及对子级和新地址选择的影响，取得员工本次明确确认；启用前上级须启用，停用前须先停用所有启用子级；需要 system:country:edit 权限")
    public R<?> administrativeRegionSetStatus(
        @McpToolParam(description = "行政区ID，正十进制字符串；从 administrative_region_list 结果复制") String id,
        @McpToolParam(description = "目标状态字符串：0启用、1停用") String status) {
        StpUtil.checkPermission("system:country:edit");
        Long regionId = McpInputValidator.requirePositiveId(id, "行政区ID");
        McpInputValidator.requireBinaryFlag(status, "行政区状态");
        return regionController.status(regionId, Map.of("status", status));
    }

    /** 删除未被下级、地址或订单目的地引用的行政区。 / Delete only a region without children or business references. */
    @McpTool(name = "administrative_region_delete", description = "物理删除行政区；调用前展示编码和名称，并说明此工具不提供引用清单、服务端会检查下级、客户地址和订单目的地引用且有引用时拒绝；取得员工本次明确确认；需要 system:country:remove 权限")
    public R<?> administrativeRegionDelete(
        @McpToolParam(description = "目标行政区正十进制ID；优先从 administrative_region_list 取得，也可使用员工本次明确提供的ID；不得猜测") String id) {
        StpUtil.checkPermission("system:country:remove");
        return regionController.delete(McpInputValidator.requirePositiveId(id, "行政区ID"));
    }

    /** 查询行政区自动编码配置。 / Read the saved administrative-region code rule. */
    @McpTool(name = "administrative_region_code_rule_get", description = "读取行政区自动编码规则，返回enabled、prefix、digits、start；prefix必须为空，实际编码前缀按国家或上级行政区推导；需要 system:config:list 权限")
    public R<?> administrativeRegionCodeRuleGet() {
        StpUtil.checkPermission("system:config:list");
        return regionController.getCodeRule();
    }

    /** 修改行政区自动编码规则；已发出的编码及历史序号不重编、不回收。 / Update future region numbering without reusing historical codes. */
    @McpTool(name = "administrative_region_code_rule_set", description = "修改行政区自动编码规则；调用前展示当前值与完整目标规则，并说明规则只影响后续新增、已有编码不重编、已用序号不回收，取得员工本次明确确认；需要 system:config:edit 权限")
    public R<?> administrativeRegionCodeRuleSet(
        @McpToolParam(description = "是否自动生成编码；true开启，false关闭") boolean enabled,
        @McpToolParam(description = "规则前缀必须为空字符串；每级前缀自动取国家编码或直属上级行政区编码") String prefix,
        @McpToolParam(description = "每级序号位数，1至10；不足时左侧补零，超出位数自然扩展") int digits,
        @McpToolParam(description = "序号起始号，1至9999999999；已有历史序号优先，已用编码不会重发") long start) {
        StpUtil.checkPermission("system:config:edit");
        return regionController.updateCodeRule(new AdministrativeRegionController.CodeRule(enabled, prefix, digits, start));
    }
}
