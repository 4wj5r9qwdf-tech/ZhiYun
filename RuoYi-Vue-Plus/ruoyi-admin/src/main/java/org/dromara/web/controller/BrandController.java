/*
 * 文件版本：1.0.0
 * 文件用途：维护订单业务中的客户经营品牌。
 * 功能目的：维护订单业务中的客户经营品牌
 * 设计思路：款式与客户引用品牌主键，订单保留当时名称；档案编码沿用公共历史流水。
 * 实现方法：独立划分查询、维护和导入导出权限，图片沿用私有附件服务。
 * 关键约束：对象标识、业务状态和授权结果以服务端为准，变更不得越过现有业务契约。
 * 依赖与引用：sql/品牌档案_20261216.sql、FoundationCodeHistory、PrivateFileController。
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
 * 文件用途：维护订单业务中的客户经营品牌。
 * 设计思路：款式与客户引用品牌主键，订单保留当时名称；档案编码沿用公共历史流水。
 * 实现方法：独立划分查询、维护和导入导出权限，图片沿用私有附件服务。
 * 依赖：sql/品牌档案_20261216.sql、FoundationCodeHistory、PrivateFileController。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.web.service.FoundationCodeHistory;
import org.dromara.web.service.CategoryAccessService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.*;

@RestController
@RequestMapping("/order/brands")
@RequiredArgsConstructor
public class BrandController {
    static final String LOGO_PREFIX = "brand/logo/";
    private static final String RULE_KEY = "sales.brand.codeRule";
    private static final String SELECT = """
        SELECT b.id::text id,b.code,b.name,b.english_name AS "englishName", b.mnemonic_code AS "mnemonicCode",
          b.logo_id::text AS "logoId",b.status,b.remark,b.created_at AS "createdAt",b.updated_at AS "updatedAt",
          creator.nick_name AS "createdBy",editor.nick_name AS "updatedBy"
        FROM biz_brand b LEFT JOIN sys_user creator ON creator.user_id=b.created_by
        LEFT JOIN sys_user editor ON editor.user_id=b.updated_by
        """;
    private final JdbcTemplate jdbc;
    private final PrivateFileController files;
    private final CategoryAccessService categories;

    public record Input(String code,String name,String englishName,String mnemonicCode,Long logoId,String status,String remark) {}
    public record StatusInput(String status) {}
    public record CodeRule(boolean enabled,String prefix,int digits,long start) {}

    @GetMapping
    @SaCheckPermission("system:brand:list")
    public R<List<Map<String,Object>>> list(@RequestParam(defaultValue="") String keyword,@RequestParam(defaultValue="") String status) {
        var rows = jdbc.queryForList(SELECT+"""
            WHERE (?='' OR b.status=?) AND (strpos(lower(b.code),lower(?))>0
                OR strpos(lower(b.name),lower(?))>0 OR strpos(lower(b.english_name),lower(?))>0
                OR strpos(lower(b.mnemonic_code),lower(?))>0) ORDER BY b.code,b.id
            """,status,status,keyword,keyword,keyword,keyword);
        // 品牌查看权限只开放品牌主档。关联客户名称仍按客户列表权限及分类授权过滤。
        if (!rows.isEmpty() && StpUtil.hasPermission("system:customer:list")) {
            var args = new ArrayList<Object>();
            args.add("{"+String.join(",",rows.stream().map(row -> row.get("id").toString()).toList())+"}");
            var sql = new StringBuilder("""
                SELECT r.brand_id::text AS id,string_agg(c.customer_name,'、' ORDER BY c.customer_name,c.customer_id) AS names
                FROM biz_customer_brand r JOIN customer_master c ON c.customer_id=r.customer_id
                WHERE r.brand_id=ANY(?::bigint[]) AND
                """);
            categories.appendScope(sql,args,"c.category_id",categories.scope());
            var names = new HashMap<String,Object>();
            for (var group : jdbc.queryForList(sql.append(" GROUP BY r.brand_id").toString(),args.toArray()))
                names.put(group.get("id").toString(),group.get("names"));
            for (var row : rows) row.put("customerNames",names.get(row.get("id").toString()));
        }
        return R.ok(rows);
    }

    @GetMapping("/options")
    @SaCheckPermission(value={"system:brand:list","system:customer:list","system:customer:add","system:customer:edit",
        "rd:style:list","order:customer-order:list","order:customer-order:add","order:customer-order:edit"}, mode=SaMode.OR)
    public R<List<Map<String,Object>>> options() {
        return R.ok(jdbc.queryForList("SELECT id::text value,name label,code,status FROM biz_brand ORDER BY code,id"));
    }

    @GetMapping("/export")
    @SaCheckPermission({"system:brand:list","system:brand:export"})
    @Log(title="品牌档案",businessType=BusinessType.EXPORT)
    public R<List<Map<String,Object>>> export(@RequestParam(defaultValue="") String keyword,@RequestParam(defaultValue="") String status) {
        return list(keyword,status);
    }

    @PostMapping
    @Transactional
    @SaCheckPermission({"system:brand:list","system:brand:add"})
    @Log(title="品牌档案",businessType=BusinessType.INSERT)
    public R<String> create(@RequestBody Input input) { return R.ok(null,save(null,input)); }

    @PostMapping("/import")
    @Transactional
    @SaCheckPermission({"system:brand:list","system:brand:add","system:brand:import"})
    @Log(title="品牌档案",businessType=BusinessType.IMPORT)
    public R<String> importRow(@RequestBody Input input) { return R.ok(null,save(null,input)); }

    @PutMapping("/{id}")
    @Transactional
    @SaCheckPermission({"system:brand:list","system:brand:edit"})
    @Log(title="品牌档案",businessType=BusinessType.UPDATE)
    public R<String> update(@PathVariable long id,@RequestBody Input input) { return R.ok(null,save(id,input)); }

    /** 列表开关独立更新启停状态，保留档案字段并记录实际操作。 */
    @PutMapping("/{id}/status")
    @Transactional
    @SaCheckPermission({"system:brand:list","system:brand:edit"})
    @Log(title="品牌档案启停",businessType=BusinessType.UPDATE)
    public R<Void> setStatus(@PathVariable long id,@RequestBody StatusInput input) {
        String status=input.status();
        if (!"0".equals(status) && !"1".equals(status)) throw new ServiceException("品牌状态无效");
        // 编码历史触发器会取得同一把锁，先取编码锁再取行锁，与编辑和删除保持相同顺序。
        FoundationCodeHistory.lock(jdbc,"brand");
        var before=one(id,true);
        if (status.equals(before.get("status"))) return R.ok();
        jdbc.update("UPDATE biz_brand SET status=?,updated_by=?,updated_at=now() WHERE id=?",
            status,LoginHelper.getUserId(),id);
        BusinessAudit.record("0".equals(status)?"启用品牌":"停用品牌",id,"name",before,one(id,false));
        return R.ok();
    }

    @DeleteMapping("/{id}")
    @Transactional
    @SaCheckPermission({"system:brand:list","system:brand:remove"})
    @Log(title="品牌档案",businessType=BusinessType.DELETE)
    public R<Void> remove(@PathVariable long id) {
        FoundationCodeHistory.lock(jdbc,"brand");
        var before=one(id,true);
        boolean used=Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM biz_customer_brand WHERE brand_id=?)
                OR EXISTS (SELECT 1 FROM rd_style WHERE brand_id=?)
                OR EXISTS (SELECT 1 FROM biz_customer_order o WHERE jsonb_path_exists(o.document,
                    '$.pos[*].lines[*] ? (@.brandId == $id)', jsonb_build_object('id',?::text)))
                OR EXISTS (SELECT 1 FROM biz_self_order o WHERE jsonb_path_exists(o.document,
                    '$.lines[*] ? (@.brandId == $id)', jsonb_build_object('id',?::text)))
            """,Boolean.class,id,id,id,id));
        if (used) throw new ServiceException("品牌已有客户、款式或订单引用，可停用");
        jdbc.update("DELETE FROM biz_brand WHERE id=?",id);
        BusinessAudit.record("删除品牌",id,"name",before,Map.of("已删除",true));
        return R.ok();
    }

    @GetMapping("/code-rule")
    public R<CodeRule> codeRule() {
        StpUtil.checkPermissionOr("system:brand:list","system:config:list");
        return R.ok(rule());
    }

    @PostMapping("/code-rule")
    @Transactional
    @SaCheckPermission({"system:config:list","system:config:edit"})
    @Log(title="品牌档案编码规则",businessType=BusinessType.UPDATE)
    public R<Void> saveRule(@RequestBody CodeRule rule) {
        if (rule.prefix()==null || !rule.prefix().matches("[A-Za-z0-9_.-]{0,10}") || rule.digits()<1 || rule.digits()>10
            || rule.start()<1 || rule.start()>9999999999L) throw new ServiceException("品牌编码规则无效");
        FoundationCodeHistory.lock(jdbc,"brand");
        var before=rule();
        jdbc.update("UPDATE sys_config SET config_value=?,update_by=?,update_time=now() WHERE config_key=?",
            JsonUtils.toJsonString(rule),LoginHelper.getUserId(),RULE_KEY);
        BusinessAudit.record("品牌自动编码规则",RULE_KEY,"规则",Map.of("规则",before),Map.of("规则",rule));
        return R.ok();
    }

    @PostMapping("/logo")
    @SaCheckPermission(value={"system:brand:add","system:brand:edit"},mode=SaMode.OR)
    public R<Map<String,Object>> upload(@RequestParam MultipartFile file) throws IOException {
        StpUtil.checkPermission("system:brand:list");
        byte[] signature;
        try (var stream=file.getInputStream()) { signature=stream.readNBytes(8); }
        boolean png=Arrays.equals(signature,new byte[]{(byte)137,80,78,71,13,10,26,10});
        boolean jpg=signature.length>=3 && signature[0]==(byte)255 && signature[1]==(byte)216 && signature[2]==(byte)255;
        if (file.getSize()>5*1024*1024 || !png && !jpg) throw new ServiceException("请选择不超过5 MB的PNG或JPEG图片");
        return files.uploadPrivate(file,LOGO_PREFIX,png?"image/png":"image/jpeg");
    }

    @GetMapping("/{id}/logo")
    @SaCheckPermission("system:brand:list")
    public ResponseEntity<byte[]> logo(@PathVariable long id) {
        var rows=jdbc.queryForList("""
            SELECT f.file_name FROM biz_brand b JOIN sys_oss f ON f.oss_id=b.logo_id
            WHERE b.id=? AND f.service='minio-private' AND starts_with(f.file_name,?)
            """,String.class,id,LOGO_PREFIX);
        return rows.isEmpty()?ResponseEntity.notFound().build():files.streamFile(rows.getFirst(),"brand-logo");
    }

    private CodeRule rule() {
        return JsonUtils.parseObject(jdbc.queryForObject("SELECT config_value FROM sys_config WHERE config_key=?",String.class,RULE_KEY),CodeRule.class);
    }

    private Map<String,Object> one(long id,boolean lock) {
        if (lock && jdbc.queryForList("SELECT id FROM biz_brand WHERE id=? FOR UPDATE",Long.class,id).isEmpty())
            throw new ServiceException("品牌不存在");
        return jdbc.queryForMap(SELECT+" WHERE b.id=?",id);
    }

    private String field(String value,int max,String label) {
        String normalized=Objects.toString(value,"").trim();
        if (normalized.length()>max) throw new ServiceException(label+"超过"+max+"字");
        return normalized;
    }

    private String save(Long id,Input input) {
        FoundationCodeHistory.lock(jdbc,"brand");
        var before=id==null?Map.<String,Object>of():one(id,true);
        String code=field(input.code(),20,"编码"),name=field(input.name(),100,"品牌名称");
        if (name.isEmpty()) throw new ServiceException("请填写品牌名称");
        if (code.isEmpty()) {
            var rule=rule();
            if (id!=null || !rule.enabled()) throw new ServiceException("请填写品牌编码");
            code=FoundationCodeHistory.next(jdbc,"brand",rule.prefix(),rule.digits(),20,rule.start());
        }
        if (!code.matches("[A-Za-z0-9_.-]+")) throw new ServiceException("品牌编码仅支持字母、数字、点、下划线和连字符");
        String english=field(input.englishName(),120,"英文名称");
        String mnemonic=StyleCutStructureController.resolveMnemonic(input.mnemonicCode(),name,(String)before.get("mnemonicCode"));
        String status=Objects.toString(input.status(),"0"),remark=field(input.remark(),500,"备注");
        if (!Set.of("0","1").contains(status)) throw new ServiceException("品牌状态无效");
        Long user=LoginHelper.getUserId(),logo=input.logoId();
        // 已保存图片可保留，新图只接收当前员工通过品牌入口上传的私有对象。
        if (logo!=null && !logo.toString().equals(Objects.toString(before.get("logoId"),""))
            && jdbc.queryForList("""
                SELECT oss_id FROM sys_oss WHERE oss_id=? AND create_by=? AND service='minio-private'
                    AND starts_with(file_name,?) FOR SHARE
                """,Long.class,logo,user,LOGO_PREFIX).isEmpty()) throw new ServiceException("品牌图片无效");
        Long saved=id;
        try {
            if (id==null) saved=jdbc.queryForObject("""
                INSERT INTO biz_brand(code,name,english_name,mnemonic_code,logo_id,status,remark,created_by,updated_by)
                VALUES (?,?,?,?,?,?,?,?,?) RETURNING id
                """,Long.class,code,name,english,mnemonic,logo,status,remark,user,user);
            else jdbc.update("""
                UPDATE biz_brand SET code=?,name=?,english_name=?,mnemonic_code=?,logo_id=?,status=?,remark=?,updated_by=?,updated_at=now()
                WHERE id=?
                """,code,name,english,mnemonic,logo,status,remark,user,id);
        } catch (DuplicateKeyException error) { throw new ServiceException("品牌名称或编码重复"); }
        BusinessAudit.record(id==null?"新增品牌":"修改品牌",saved,"name",before,one(saved,false));
        return saved.toString();
    }
}
