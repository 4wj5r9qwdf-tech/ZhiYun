/*
 * 文件用途：国家下级行政区管理与业务表单选项。
 * 功能目的：用户维护任意层级地区，供客户及业务地址引用。
 * 实现方法：用稳定 ID 和父级关系建树；写入持事务锁并检查循环、停用及引用。
 * 依赖与引用：sql/行政区层级_20261202.sql、Docs/规划/模块/模块-客户档案.md。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.annotation.SaCheckLogin;
import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.web.service.FoundationCodeHistory;
import org.dromara.system.controller.system.BusinessAudit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/system/administrative-regions")
@RequiredArgsConstructor
public class AdministrativeRegionController {
    private final JdbcTemplate jdbc;
    private static final String CODE_SCOPE = "administrative-region";
    private static final String CODE_RULE_KEY = "system.administrativeRegion.codeRule";
    public record Input(String countryCode, Long parentId, String name, String code) {}
    public record CodeRule(boolean enabled, String prefix, int digits, long start) {}
    private void validateRule(CodeRule rule) {
        if(rule==null || rule.prefix()==null || !rule.prefix().isEmpty() || rule.digits()<1 || rule.digits()>10 || rule.start()<1 || rule.start()>9999999999L)
            throw new ServiceException("行政区编码规则无效：请检查每级位数和起始号");
    }
    private CodeRule codeRule() {
        var values=jdbc.queryForList("SELECT config_value FROM sys_config WHERE config_key=?",String.class,CODE_RULE_KEY);
        if(values.isEmpty()) throw new ServiceException("行政区编码规则缺失，请先执行数据库升级");
        try {var rule=JsonUtils.parseObject(values.getFirst(),CodeRule.class);validateRule(rule);return rule;}
        catch(Exception e){throw new ServiceException("行政区编码规则无效，请在参数设置中修正");}
    }
    @SaCheckPermission("system:config:list") @GetMapping("/code-rule")
    public R<CodeRule> getCodeRule(){return R.ok(codeRule());}
    @SaCheckPermission("system:config:edit") @PostMapping("/code-rule") @Transactional @Log(title="行政区编码规则",businessType=BusinessType.UPDATE)
    public R<Void> updateCodeRule(@RequestBody CodeRule input){
        validateRule(input);lock();FoundationCodeHistory.lock(jdbc,CODE_SCOPE);
        String before=JsonUtils.toJsonString(codeRule()),after=JsonUtils.toJsonString(input);
        if(jdbc.update("UPDATE sys_config SET config_value=?,update_by=?,update_time=now() WHERE config_key=?",after,LoginHelper.getUserId(),CODE_RULE_KEY)!=1) throw new ServiceException("行政区编码规则缺失，请先执行数据库升级");
        BusinessAudit.record("修改行政区编码规则",CODE_RULE_KEY,"规则",Map.of("规则",before),Map.of("规则",after));return R.ok();
    }
    private void lock() { jdbc.queryForObject("SELECT pg_advisory_xact_lock(1765012201)", Object.class); }
    private Map<String,Object> get(Long id, boolean lock) {
        var rows=jdbc.queryForList("SELECT region_id::text AS id,country_code AS \"countryCode\",parent_id::text AS \"parentId\",region_name AS name,region_code AS code,status FROM sys_administrative_region WHERE region_id=?"+(lock?" FOR UPDATE":""),id);
        if(rows.isEmpty()) throw new ServiceException("行政区不存在");
        return rows.getFirst();
    }
    /** 所有状态可回显，选择器应禁止选择停用节点。 */
    @SaCheckLogin @GetMapping
    public R<List<Map<String,Object>>> list(@RequestParam String countryCode) {
        return R.ok(jdbc.queryForList("SELECT region_id::text AS id,country_code AS \"countryCode\",parent_id::text AS \"parentId\",region_name AS name,region_code AS code,status FROM sys_administrative_region WHERE country_code=? ORDER BY region_name,region_id",countryCode));
    }
    private String validate(Input in,Long id) {
        if(in==null || in.countryCode()==null || in.countryCode().isBlank()) throw new ServiceException("请选择国家或地区");
        String name=Objects.toString(in.name(),"").trim();
        if(name.isBlank() || name.length()>100) throw new ServiceException("行政区名称须为1至100字");
        var country=jdbc.queryForList("SELECT status FROM sys_country_region WHERE country_code=? AND del_flag='0' FOR SHARE",in.countryCode());
        if(country.isEmpty() || !"0".equals(country.getFirst().get("status"))) throw new ServiceException("国家不存在或已停用");
        if(in.parentId()!=null) {
            var parent=get(in.parentId(),true);
            if(!Objects.equals(parent.get("countryCode"),in.countryCode()) || !"0".equals(parent.get("status"))) throw new ServiceException("上级地区不属于该国家或已停用");
            if(id!=null && Boolean.TRUE.equals(jdbc.queryForObject("WITH RECURSIVE descendants AS (SELECT region_id FROM sys_administrative_region WHERE region_id=? UNION ALL SELECT r.region_id FROM sys_administrative_region r JOIN descendants d ON r.parent_id=d.region_id) SELECT EXISTS(SELECT 1 FROM descendants WHERE region_id=?)",Boolean.class,id,in.parentId()))) throw new ServiceException("不能移动到自身或下级地区");
        }
        if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM sys_administrative_region WHERE country_code=? AND parent_id IS NOT DISTINCT FROM ? AND lower(btrim(region_name))=lower(?) AND (?::bigint IS NULL OR region_id<>?))",Boolean.class,in.countryCode(),in.parentId(),name,id,id))) throw new ServiceException("同一上级下已有相同名称");
        // 编码可空；填写时按国家范围不区分大小写唯一，字符保存前只去掉首尾空格。
        String code=normalizeCode(in.code());
        if(code!=null && Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM sys_administrative_region WHERE country_code=? AND lower(region_code)=lower(?) AND (?::bigint IS NULL OR region_id<>?))",Boolean.class,in.countryCode(),code,id,id))) throw new ServiceException("该国家或地区下已有相同的行政区编码");
        return name;
    }
    private String normalizeCode(String value) {
        String code=Objects.toString(value,"").trim();
        if(code.length()>50) throw new ServiceException("行政区编码不能超过50个字符");
        return code.isEmpty()?null:code;
    }
    /** 自动发号只读取直属上级的历史，避免把孙级编码误认为本级流水。 */
    String nextRegionCode(Input input, CodeRule rule) {
        if(input.countryCode()==null || input.countryCode().isBlank()) throw new ServiceException("请选择国家或地区");
        String prefix=input.countryCode();
        if(input.parentId()!=null){
            var parent=get(input.parentId(),true);
            if(!Objects.equals(parent.get("countryCode"),input.countryCode()) || !"0".equals(parent.get("status"))) throw new ServiceException("上级地区不属于该国家或已停用");
            prefix=normalizeCode(Objects.toString(parent.get("code"),""));
            if(prefix==null)throw new ServiceException("上级行政区尚未填写编码，请先维护上级编码");
        }
        String scope="administrative-region:"+input.countryCode()+":"+(input.parentId()==null?"root":input.parentId());
        for(;;){
            String candidate=FoundationCodeHistory.next(jdbc,scope,prefix,rule.digits(),50,rule.start());
            // 旧版全局流水只能确认具体编码曾被使用，不能推断其所属上级；碰撞时保守跳过。
            boolean used=Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM base_code_history WHERE scope_key=? AND lower(code)=lower(?)) OR EXISTS(SELECT 1 FROM sys_administrative_region WHERE country_code=? AND lower(region_code)=lower(?))",Boolean.class,CODE_SCOPE,candidate,input.countryCode(),candidate));
            if(!used)return candidate;
            jdbc.update("INSERT INTO base_code_history(scope_key,code) VALUES(?,?) ON CONFLICT DO NOTHING",scope,candidate);
        }
    }
    @SaCheckPermission("system:country:add") @PostMapping @Transactional @Log(title="行政区",businessType=BusinessType.INSERT)
    public R<String> add(@RequestBody Input input) {
        lock(); FoundationCodeHistory.lock(jdbc,CODE_SCOPE);
        if(input==null) throw new ServiceException("请填写行政区信息");
        String code=normalizeCode(input.code());
        if(code==null){CodeRule rule=codeRule();if(!rule.enabled()) throw new ServiceException("行政区自动编码已关闭，请手动填写编码");code=nextRegionCode(input,rule);}
        Input actual=new Input(input.countryCode(),input.parentId(),input.name(),code);
        String name=validate(actual,null);
        Long id=jdbc.queryForObject("INSERT INTO sys_administrative_region(country_code,parent_id,region_name,region_code,create_by,update_by) VALUES(?,?,?,?,?,?) RETURNING region_id",Long.class,input.countryCode(),input.parentId(),name,code,LoginHelper.getUserId(),LoginHelper.getUserId());
        BusinessAudit.record("新增行政区",id,"名称",Map.of(),get(id,false)); return R.data(id.toString());
    }
    @SaCheckPermission("system:country:edit") @PutMapping("/{id}") @Transactional @Log(title="行政区",businessType=BusinessType.UPDATE)
    public R<Void> edit(@PathVariable Long id,@RequestBody Input input) {
        lock(); FoundationCodeHistory.lock(jdbc,CODE_SCOPE); var before=get(id,true);
        if(input==null || !Objects.equals(before.get("countryCode"),input.countryCode())) throw new ServiceException("行政区不能更换所属国家");
        boolean parentChanged=!Objects.equals(Objects.toString(before.get("parentId"),""),Objects.toString(input.parentId(),""));
        String oldCode=normalizeCode(Objects.toString(before.get("code"),"")),newCode=normalizeCode(input.code());
        if(parentChanged || !Objects.equals(oldCode,newCode)){
            boolean hasChildren=Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM sys_administrative_region WHERE parent_id=?)",Boolean.class,id));
            if(hasChildren && parentChanged)throw new ServiceException("该行政区有下级，不能直接调整上级地区");
            if(hasChildren && !Objects.equals(oldCode,newCode)){
                // 旧数据未编码时允许从上往下补齐；下级已有编码则不允许破坏现有编码链。
                boolean descendantsCoded=Boolean.TRUE.equals(jdbc.queryForObject("WITH RECURSIVE d AS (SELECT region_id,region_code FROM sys_administrative_region WHERE parent_id=? UNION ALL SELECT r.region_id,r.region_code FROM sys_administrative_region r JOIN d ON r.parent_id=d.region_id) SELECT EXISTS(SELECT 1 FROM d WHERE region_code IS NOT NULL)",Boolean.class,id));
                if(oldCode!=null || newCode==null || descendantsCoded)throw new ServiceException("该行政区有下级，不能直接修改编码");
            }
        }
        String name=validate(input,id);
        jdbc.update("UPDATE sys_administrative_region SET parent_id=?,region_name=?,region_code=?,update_by=?,update_time=now() WHERE region_id=?",input.parentId(),name,normalizeCode(input.code()),LoginHelper.getUserId(),id);
        BusinessAudit.record("修改行政区",id,"名称",before,get(id,false)); return R.ok();
    }
    @SaCheckPermission("system:country:edit") @PutMapping("/{id}/status") @Transactional @Log(title="行政区状态",businessType=BusinessType.UPDATE)
    public R<Void> status(@PathVariable Long id,@RequestBody Map<String,String> body) {
        lock(); var before=get(id,true); String status=body.get("status");
        if(status==null || !Set.of("0","1").contains(status)) throw new ServiceException("状态无效");
        if("0".equals(status) && before.get("parentId")!=null && !"0".equals(get(Long.valueOf(before.get("parentId").toString()),true).get("status"))) throw new ServiceException("请先启用上级地区");
        if("1".equals(status) && Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM sys_administrative_region WHERE parent_id=? AND status='0')",Boolean.class,id))) throw new ServiceException("请先停用下级地区");
        jdbc.update("UPDATE sys_administrative_region SET status=?,update_by=?,update_time=now() WHERE region_id=?",status,LoginHelper.getUserId(),id);
        BusinessAudit.record("变更行政区状态",id,"名称",before,get(id,false)); return R.ok();
    }
    @SaCheckPermission("system:country:remove") @DeleteMapping("/{id}") @Transactional @Log(title="行政区",businessType=BusinessType.DELETE)
    public R<Void> delete(@PathVariable Long id) {
        lock(); var before=get(id,true);
        if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM sys_administrative_region WHERE parent_id=?) OR EXISTS(SELECT 1 FROM customer_address WHERE administrative_region_id=?)",Boolean.class,id,id))) throw new ServiceException("存在下级或地址引用，不能删除");
        // 订单保存的是地区 ID 与名称快照；历史订单也构成删除引用。
        if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM biz_customer_order WHERE jsonb_path_exists(document, '$.**.destinationRegion ? (@.regionId == $region)'::jsonpath, jsonb_build_object('region',?::text)))",Boolean.class,id.toString()))) throw new ServiceException("行政区已被订单引用，不能删除");
        jdbc.update("DELETE FROM sys_administrative_region WHERE region_id=?",id);
        BusinessAudit.record("删除行政区",id,"名称",before,Map.of()); return R.ok();
    }
}
