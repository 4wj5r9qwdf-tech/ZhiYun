/*
 * 文件用途：为织云 ERP 的国家地区字典接口提供服务端 HTTP 接口。
 * 文件版本：1.0.0
 * 功能目的：为织云 ERP 的国家地区字典接口提供服务端 HTTP 接口。
 * 设计思路：控制器承接请求契约和权限入口，业务流程由服务层承载；写操作维护事务与审计。
 * 实现方法：校验参数和权限范围后调用服务/持久层，并通过项目统一响应返回。
 * 关键约束：接口权限、数据范围、异常和审计须与 API 契约一致。
 * 依赖与引用：Docs/API/API文档.md；Docs/规范/开发规范.md；Docs/项目记录/功能实现状态.md
 * 初始开发人员：JY（织云项目自研内容）
 * 初始开发时间：待追溯（不以补录时间代替原始开发时间）
 * 当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
 * 最近修改人员：JY
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-11-20
 * 修改标记：ZY-ERP-20261120-注释整理；补齐文件说明和业务逻辑注释，不改变运行行为
 * 最近测试时间：本次整理未执行功能测试
 * 测试人员：本次整理未执行
 * 测试状态：待功能回归；历史测试记录待追溯
 * 测试范围与记录位置：本次为注释/元信息整理；见 Docs/功能任务/ZY-ERP-20261120-既有功能注释整理.md
 */
package org.dromara.web.controller;

import org.dromara.system.controller.system.BusinessAudit;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.satoken.utils.LoginHelper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 国家/地区基础资料。编码创建后保持稳定，客户所在地区、订单目的地及发货目的地
 * 分别引用编码；停用只禁止新引用，不删除既有记录或改变已有业务快照。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/system/country-region")
public class CountryRegionController {
    private final JdbcTemplate jdbc;

    /** 已登录的业务表单可获取选择项；停用项携带状态，供已有引用正确显示。 */
    @SaCheckLogin
    @GetMapping("/options")
    public R<List<Map<String, Object>>> options() {
        return R.ok(jdbc.queryForList("SELECT country_code,name_zh,name_en,status FROM sys_country_region WHERE del_flag='0' ORDER BY CASE WHEN country_code='CN' THEN 0 ELSE 1 END,name_zh,country_code"));
    }

    /** 基础资料管理页读取完整目录；搜索在客户端对小规模基础资料进行。 */
    @SaCheckPermission("system:country:list")
    @GetMapping("/list")
    public R<List<Map<String, Object>>> list() {
        return options();
    }

    /** 新增时由维护人员指定稳定编码，系统初始化资料使用 ISO 两位编码。 */
    @SaCheckPermission("system:country:add")
    @Log(title="国家地区", businessType=BusinessType.INSERT)
    @org.springframework.transaction.annotation.Transactional
    @PostMapping
    public R<Void> add(@RequestBody Map<String, Object> body) {
        String code = value(body, "country_code"), zh = value(body, "name_zh"), en = value(body, "name_en");
        if (!code.matches("[A-Z][A-Z0-9_-]{1,11}")) return R.fail("编码须以大写字母开头，长度2至12位，可包含数字、下划线和短横线");
        String error = validateNames(zh, en);
        if (error != null) return R.fail(error);
        if (jdbc.queryForObject("SELECT count(*) FROM sys_country_region WHERE country_code=?", Long.class, code) > 0) return R.fail("国家/地区编码已存在");
        jdbc.update("INSERT INTO sys_country_region(country_code,name_zh,name_en,create_by) VALUES (?,?,?,?)", code, zh, en, LoginHelper.getUserId());
        BusinessAudit.record("新增国家或地区",code,"名称",java.util.Map.of(),auditSnapshot(code,false));
        return R.ok();
    }

    /** 修改名称，编码不可更改；已有客户名称快照保持原样，后续表单可显示当前名称。 */
    @SaCheckPermission("system:country:edit")
    @Log(title="国家地区", businessType=BusinessType.UPDATE)
    @org.springframework.transaction.annotation.Transactional
    @PutMapping("/{code}")
    public R<Void> edit(@PathVariable String code, @RequestBody Map<String, Object> body) {
        String zh = value(body, "name_zh"), en = value(body, "name_en");
        String error = validateNames(zh, en);
        if (error != null) return R.fail(error);
        var auditBefore = auditSnapshot(code,true);
        if (jdbc.update("UPDATE sys_country_region SET name_zh=?,name_en=?,update_by=?,update_time=now() WHERE country_code=? AND del_flag='0'", zh, en, LoginHelper.getUserId(), code) == 0) return R.fail("国家/地区不存在");
        BusinessAudit.record("修改国家或地区",code,"名称",auditBefore,auditSnapshot(code,false));
        return R.ok();
    }

    /** 软停用国家地区，历史客户和地址仍可读取。 */
    @SaCheckPermission("system:country:edit")
    @Log(title="国家地区状态", businessType=BusinessType.UPDATE)
    @org.springframework.transaction.annotation.Transactional
    @PutMapping("/{code}/status")
    public R<Void> status(@PathVariable String code, @RequestBody Map<String, Object> body) {
        String status = value(body, "status");
        if (!Set.of("0", "1").contains(status)) return R.fail("状态无效");
        var auditBefore = auditSnapshot(code,true);
        if (jdbc.update("UPDATE sys_country_region SET status=?,update_by=?,update_time=now() WHERE country_code=? AND del_flag='0'", status, LoginHelper.getUserId(), code) == 0) return R.fail("国家/地区不存在");
        BusinessAudit.record("变更国家或地区状态",code,"名称",auditBefore,auditSnapshot(code,false));
        return R.ok();
    }

    /** 删除前锁定国家、检查业务引用与下级地区；软删除保证初始化不会恢复被删除记录。 */
    @SaCheckPermission("system:country:remove")
    @Log(title="删除国家地区", businessType=BusinessType.DELETE)
    @org.springframework.transaction.annotation.Transactional(rollbackFor=Exception.class)
    @DeleteMapping("/{code}")
    public R<Void> delete(@PathVariable String code) {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(1765012201)",Object.class);
        var countries=jdbc.queryForList("SELECT name_zh,name_en,status FROM sys_country_region WHERE country_code=? AND del_flag='0' FOR UPDATE",code);
        if(countries.isEmpty()) return R.fail("国家/地区不存在");
        var country=countries.getFirst();
        // 旧地址可能只存名称；匹配到的历史值同样阻止删除，避免引用丢失。
        Boolean used=jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM customer_master WHERE country_region_code=? OR (nullif(btrim(country_region_code),'') IS NULL AND nullif(lower(btrim(country_region)),'') IN (lower(nullif(?,'')),lower(nullif(?,'')))))
                OR EXISTS(SELECT 1 FROM customer_address WHERE country_region_code=? OR (nullif(btrim(country_region_code),'') IS NULL AND nullif(lower(btrim(country_region)),'') IN (lower(nullif(?,'')),lower(nullif(?,'')))))
            """,Boolean.class,code,country.get("name_zh"),country.get("name_en"),code,country.get("name_zh"),country.get("name_en"));
        if(Boolean.TRUE.equals(used)) return R.fail("该国家/地区已被客户或地址使用，请先处理引用");
        // 行政区表尚未迁移的环境也可独立使用国家删除功能。
        String regionTable=jdbc.queryForObject("SELECT to_regclass('public.sys_administrative_region')::text",String.class);
        if(regionTable!=null && Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM sys_administrative_region WHERE country_code=?)",Boolean.class,code))) return R.fail("该国家/地区存在下级行政区，请先处理下级地区");
        // 客户订单的目的地区域保存在单据快照中，删除前检查其结构化编码。
        if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM biz_customer_order WHERE jsonb_path_exists(document, '$.**.destinationRegion ? (@.countryCode == $country)'::jsonpath, jsonb_build_object('country',?::text)))",Boolean.class,code))) return R.fail("该国家/地区已被订单引用，不能删除");
        var before=auditSnapshot(code,false);
        jdbc.update("UPDATE sys_country_region SET del_flag='1',update_by=?,update_time=now() WHERE country_code=?",LoginHelper.getUserId(),code);
        BusinessAudit.record("删除国家或地区",code,"名称",before,Map.of());
        return R.ok();
    }

    private String validateNames(String zh, String en) {
        if (zh.isBlank()) return "请输入中文名称";
        if (zh.length() > 100 || en.length() > 200) return "名称超过长度限制";
        return null;
    }
    private String value(Map<String, Object> body, String key) { return Objects.toString(body.get(key), "").trim(); }
    private java.util.Map<String,Object> auditSnapshot(Object id,boolean lock) {
        var row = BusinessAudit.snapshot(jdbc,"SELECT name_zh AS \"名称\", name_en AS \"英文名称\", status AS \"状态\" FROM sys_country_region WHERE country_code=?"+(lock ? " FOR UPDATE" : ""),id);
        return row;
    }
}
