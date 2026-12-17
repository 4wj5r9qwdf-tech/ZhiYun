/*
 * 文件版本：1.0.0
 * 文件用途：款式工艺要求的编制、审核发布、历史版本及引用反查。
 * 功能目的：逐条维护普通提示和松布控制，并追溯引用的方案与工序。
 * 设计思路：按款式分类范围授权，复用研发审核发布方式；审核后只读，修订复制新草稿。
 * 实现方法：按款式分类范围授权，复用研发审核发布方式；审核后只读，修订复制新草稿。
 * 关键约束：对象标识、业务状态和授权结果以服务端为准，变更不得越过现有业务契约。
 * 依赖与引用：StyleRequirementRules、CategoryAccessService、sql/款式工艺要求_20261215.sql。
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
 * 文件用途：款式工艺要求的编制、审核发布、历史版本及引用反查。
 * 功能目的：逐条维护普通提示和松布控制，并追溯引用的方案与工序。
 * 设计与实现：按款式分类范围授权，复用研发审核发布方式；审核后只读，修订复制新草稿。
 * 依赖：StyleRequirementRules、CategoryAccessService、sql/款式工艺要求_20261215.sql。
 * 维护责任 JY，Codex 辅助，2026-12-15。验证见款式工艺要求功能任务。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.redis.annotation.RepeatSubmit;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.web.service.CategoryAccessService;
import org.dromara.web.service.StyleRequirementRules;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;
import cn.dev33.satoken.annotation.SaMode;
import cn.dev33.satoken.stp.StpUtil;
import static org.dromara.system.service.ISysOssService.STYLE_COVER_PREFIX;

@RestController
@RequiredArgsConstructor
@RequestMapping("/rd/style-requirements")
public class StyleRequirementController {
    private static final String LIST="rd:style-requirement:list";
    private static final String ADD="rd:style-requirement:add";
    private static final String EDIT="rd:style-requirement:edit";
    private static final String REVIEW="rd:style-requirement:review";
    private final JdbcTemplate jdbc;
    private final CategoryAccessService categories;
    private final StyleRequirementRules rules;
    private final PrivateFileController privateFiles;

    public record Input(Long styleId,Long bomId,Integer revision,StyleRequirementRules.Content document) {}
    public record Revision(Integer revision) {}

    @GetMapping
    @SaCheckPermission(LIST)
    public R<List<Map<String,Object>>> list(@RequestParam(defaultValue="") String keyword,
            @RequestParam(required=false) Long styleId,@RequestParam(defaultValue="") String state) {
        var sql=new StringBuilder("""
            SELECT r.id::text id,r.code,s.internal_code AS "styleCode",s.style_name AS "styleName",
                   v.id::text AS "versionId",v.version_no AS "versionNo",v.document->>'name' name,v.state,
                   to_char(v.updated_at AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD HH24:MI:SS') AS "updatedAt"
            FROM rd_style_requirement r JOIN rd_style s ON s.style_id=r.style_id
            JOIN LATERAL (SELECT * FROM rd_style_requirement_version WHERE requirement_id=r.id ORDER BY version_no DESC LIMIT 1) v ON true
            WHERE
            """);
        var args=new ArrayList<Object>();
        categories.appendScope(sql,args,"s.category_id",categories.scope());
        if (styleId!=null) { sql.append(" AND r.style_id=?"); args.add(styleId); }
        if (!state.isBlank()) { sql.append(" AND v.state=?"); args.add(state); }
        if (!keyword.isBlank()) {
            sql.append(" AND strpos(lower(concat_ws(' ',r.code,s.internal_code,s.style_name,v.document->>'name')),lower(?))>0");
            args.add(keyword.trim());
        }
        return R.ok(jdbc.queryForList(sql.append(" ORDER BY v.updated_at DESC,r.id DESC").toString(),args.toArray()));
    }

    @GetMapping("/styles")
    @SaCheckPermission(LIST)
    public R<List<Map<String,Object>>> styles() {
        var sql=new StringBuilder("""
            SELECT s.style_id::text id,s.internal_code AS "styleCode",s.style_name AS "styleName",
                   c.category_name AS "categoryName"
            FROM rd_style s JOIN base_category c ON c.category_id=s.category_id
            WHERE s.status='0' AND s.production_mode='single' AND
            """);
        var args=new ArrayList<Object>();
        categories.appendScope(sql,args,"s.category_id",categories.scope());
        return R.ok(jdbc.queryForList(sql.append(" ORDER BY s.internal_code,s.style_id").toString(),args.toArray()));
    }

    @GetMapping("/stages")
    @SaCheckPermission(LIST)
    public R<List<StyleRequirementRules.Stage>> stages() {
        return R.ok(rules.stages());
    }

    // 复用私有款式文件命名空间，通用下载接口不暴露该前缀，按款式分类与引用关系读取。
    private static String prefix(long styleId) { return STYLE_COVER_PREFIX+"requirements/"+styleId+"/"; }

    @PostMapping(value="/styles/{styleId}/attachments",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @SaCheckPermission(value={ADD,EDIT},mode=SaMode.OR)
    public R<Map<String,Object>> upload(@PathVariable long styleId,@RequestParam("file") MultipartFile file) throws IOException {
        StpUtil.checkPermission(LIST);
        style(styleId,false);
        if (file.isEmpty() || file.getSize()>10L*1024*1024) throw new ServiceException("每个附件应在 10 MB 以内且不能为空");
        String name=Objects.toString(file.getOriginalFilename(),"").toLowerCase(Locale.ROOT);
        byte[] head;
        try (var in=file.getInputStream()) { head=in.readNBytes(8); }
        // 仅接收现场可预览的格式，文件签名与后缀必须一致。
        String mime;
        if (name.endsWith(".png") && Arrays.equals(head,new byte[]{(byte)137,80,78,71,13,10,26,10})) mime="image/png";
        else if ((name.endsWith(".jpg") || name.endsWith(".jpeg")) && head.length>=3
            && head[0]==(byte)255 && head[1]==(byte)216 && head[2]==(byte)255) mime="image/jpeg";
        else if (name.endsWith(".pdf") && Arrays.equals(Arrays.copyOf(head,5),new byte[]{37,80,68,70,45})) mime="application/pdf";
        else throw new ServiceException("请选择有效的 JPG、PNG 图片或 PDF 文件");
        return privateFiles.uploadPrivate(file,prefix(styleId),mime);
    }

    // 本人未保存的上传仅供本人预览。只有要求查询权限可看草稿，方案查询权限仅可读取已发布要求的附件。
    private Map<String,Object> attachment(long styleId,String id,boolean drafts) {
        long fileId;
        try { fileId=Long.parseLong(id); }
        catch (NumberFormatException e) { throw new ServiceException("附件编号无效"); }
        var rows=jdbc.queryForList("""
            SELECT o.original_name,o.file_name FROM sys_oss o
            WHERE o.oss_id=? AND o.service='minio-private' AND starts_with(o.file_name,?)
              AND ((? AND o.create_by=?) OR EXISTS (
                SELECT 1 FROM rd_style_requirement r JOIN rd_style_requirement_version v ON v.requirement_id=r.id
                CROSS JOIN LATERAL jsonb_array_elements(v.document->'entries') entry
                CROSS JOIN LATERAL jsonb_array_elements(entry->'attachments') f
                WHERE r.style_id=? AND (? OR v.state='published') AND f->>'ossId'=o.oss_id::text
              ))
            """,fileId,prefix(styleId),drafts,LoginHelper.getUserId(),styleId,drafts);
        if (rows.isEmpty()) throw new ServiceException("附件不可用，请核对款式及访问权限");
        return rows.getFirst();
    }

    @GetMapping("/styles/{styleId}/attachments/{ossId}")
    @SaCheckPermission(value={LIST,"rd:style-process:list"},mode=SaMode.OR)
    public ResponseEntity<byte[]> file(@PathVariable long styleId,@PathVariable String ossId) {
        style(styleId,false);
        var row=attachment(styleId,ossId,StpUtil.hasPermission(LIST));
        return privateFiles.streamFile(row.get("file_name").toString(),"requirement-attachment");
    }

    private static final String BOM_SQL="""
        SELECT b.id::text id,b.bom_code code,b.version,s.internal_code AS "styleCode"
        FROM rd_style_bom b JOIN rd_style s ON s.style_id=b.style_id
        WHERE b.status='released' AND (b.style_id=? OR
            EXISTS(SELECT 1 FROM rd_style_member m WHERE m.style_id=b.style_id AND m.child_id=?)) AND
        """;

    // 子款允许引用包含它的套装 BOM，只带出该子款用料，同时检查 BOM 所属款式分类权限。
    @GetMapping("/styles/{styleId}/boms")
    @SaCheckPermission(LIST)
    public R<List<Map<String,Object>>> boms(@PathVariable long styleId) {
        style(styleId,false);
        var sql=new StringBuilder(BOM_SQL);
        var args=new ArrayList<Object>(List.of(styleId,styleId));
        categories.appendScope(sql,args,"s.category_id",categories.scope());
        return R.ok(jdbc.queryForList(sql.append(" ORDER BY b.update_time DESC,b.version DESC").toString(),args.toArray()));
    }

    @GetMapping("/styles/{styleId}/boms/{bomId}/materials")
    @SaCheckPermission(LIST)
    public R<List<StyleRequirementRules.Material>> materials(@PathVariable long styleId,@PathVariable long bomId) {
        style(styleId,false);
        checkBom(styleId,bomId,false);
        return R.ok(rules.materials(bomId,styleId));
    }

    @GetMapping("/{id}/versions")
    @SaCheckPermission(LIST)
    public R<List<Map<String,Object>>> history(@PathVariable long id) {
        requirementStyle(id,false);
        return R.ok(jdbc.queryForList("""
            SELECT id::text id,version_no AS "versionNo",state,document->>'name' name,
                   to_char(published_at AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD HH24:MI:SS') AS "publishedAt"
            FROM rd_style_requirement_version WHERE requirement_id=? ORDER BY version_no DESC
            """,id));
    }

    @GetMapping("/{id}/versions/{versionId}")
    @SaCheckPermission(LIST)
    public R<Map<String,Object>> detail(@PathVariable long id,@PathVariable long versionId) {
        return R.ok(read(id,versionId,requirementStyle(id,false)));
    }

    @GetMapping("/{id}/references")
    @SaCheckPermission({LIST,"rd:style-process:list"})
    public R<List<Map<String,Object>>> references(@PathVariable long id,@RequestParam(required=false) Long versionId) {
        requirementStyle(id,false);
        // 返回每个实际引用条目和它所在节点，前端可按方案版本聚合。草稿和历史版都可追溯。
        return R.ok(jdbc.queryForList("""
            SELECT p.id::text AS "planId",p.plan_no AS "planNo",v.id::text AS "planVersionId",
                   v.version_no AS "planVersionNo",v.state,v.document->>'name' AS "planName",
                   q.version_no AS "requirementVersionNo",n.node->>'operationName' AS "operationName",
                   n.node->>'componentName' AS "componentName",n.node->>'cutTypeName' AS "cutTypeName",
                   ref.node_key AS "nodeKey",ref.entry_key AS "entryKey",entry.value->>'title' AS "entryTitle"
              FROM rd_style_process_requirement_ref ref
              JOIN rd_style_requirement_version q ON q.id=ref.requirement_version_id
              JOIN rd_style_requirement r ON r.id=q.requirement_id
              JOIN rd_style_process_version v ON v.id=ref.version_id
              JOIN rd_style_process_plan p ON p.id=v.plan_id AND p.style_id=r.style_id
              JOIN LATERAL jsonb_array_elements(v.document->'nodes') n(node) ON n.node->>'key'=ref.node_key
              JOIN LATERAL jsonb_array_elements(n.node->'requirements') entry(value) ON entry.value->>'key'=ref.entry_key
            WHERE r.id=? AND (?::bigint IS NULL OR q.id=?)
            ORDER BY q.version_no DESC,p.plan_no,v.version_no DESC,ref.node_key,ref.entry_key
            """,id,versionId,versionId));
    }

    @PostMapping
    @SaCheckPermission({LIST,ADD})
    @RepeatSubmit
    @Transactional
    @Log(title="款式工艺要求",businessType=BusinessType.INSERT,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> create(@RequestBody Input input) {
        if (input.styleId()==null) throw new ServiceException("请选择款式");
        var style=style(input.styleId(),true);
        var document=normalize(input.styleId(),input.bomId(),input.document(),false);
        long actor=LoginHelper.getUserId();
        long id=Objects.requireNonNull(jdbc.queryForObject(
            "INSERT INTO rd_style_requirement(style_id,created_by) VALUES (?,?) RETURNING id",Long.class,input.styleId(),actor));
        var after=read(id,insert(id,1,input.bomId(),JsonUtils.toJsonString(document),actor),style);
        audit("新增款式工艺要求",id,Map.of(),after);
        return R.ok(after);
    }

    @PutMapping("/{id}/versions/{versionId}")
    @SaCheckPermission({LIST,EDIT})
    @RepeatSubmit
    @Transactional
    @Log(title="款式工艺要求",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> save(@PathVariable long id,@PathVariable long versionId,@RequestBody Input input) {
        var style=requirementStyle(id,true);
        var before=draft(id,versionId,input.revision(),style);
        var document=normalize(styleId(style),input.bomId(),input.document(),false);
        jdbc.update("""
            UPDATE rd_style_requirement_version SET bom_id=?,document=?::jsonb,revision=revision+1,updated_by=?,updated_at=now()
            WHERE id=?
            """,input.bomId(),JsonUtils.toJsonString(document),LoginHelper.getUserId(),versionId);
        var after=read(id,versionId,style);
        audit("修改款式工艺要求",id,before,after);
        return R.ok(after);
    }

    @PostMapping("/{id}/versions/{versionId}/publish")
    @SaCheckPermission({LIST,REVIEW})
    @RepeatSubmit
    @Transactional
    @Log(title="款式工艺要求",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> publish(@PathVariable long id,@PathVariable long versionId,@RequestBody Revision input) {
        var style=requirementStyle(id,true);
        var before=draft(id,versionId,input.revision(),style);
        var content=inputFromSnapshot(before.get("document"));
        Long bomId=before.get("bomId")==null?null:Long.valueOf(before.get("bomId").toString());
        var document=normalize(styleId(style),bomId,content,true);
        long actor=LoginHelper.getUserId();
        jdbc.update("""
            UPDATE rd_style_requirement_version SET document=?::jsonb,state='published',revision=revision+1,
                updated_at=now(),updated_by=?,published_at=now(),published_by=? WHERE id=?
            """,JsonUtils.toJsonString(document),actor,actor,versionId);
        var after=read(id,versionId,style);
        audit("审核发布款式工艺要求",id,before,after);
        return R.ok(after);
    }

    @PostMapping("/{id}/revise")
    @SaCheckPermission({LIST,EDIT})
    @RepeatSubmit
    @Transactional
    @Log(title="款式工艺要求",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> revise(@PathVariable long id) {
        var style=requirementStyle(id,true);
        var latest=jdbc.queryForMap("""
            SELECT id,version_no,state,bom_id,document::text AS payload
            FROM rd_style_requirement_version WHERE requirement_id=? ORDER BY version_no DESC LIMIT 1
            """,id);
        long latestId=((Number)latest.get("id")).longValue();
        if ("draft".equals(latest.get("state"))) return R.ok(read(id,latestId,style));
        Long bomId=(Long)latest.get("bom_id");
        if (bomId!=null) checkBom(styleId(style),bomId,true);
        long newId=insert(id,((Number)latest.get("version_no")).intValue()+1,bomId,(String)latest.get("payload"),LoginHelper.getUserId());
        var after=read(id,newId,style);
        audit("修订款式工艺要求",id,read(id,latestId,style),after);
        return R.ok(after);
    }

    // 单据写入持有主档锁，串行分配修订版本及并发保存。历史版本的读取不依赖当前 BOM。
    private Map<String,Object> requirementStyle(long id,boolean write) {
        var ids=jdbc.queryForList("SELECT style_id FROM rd_style_requirement WHERE id=?"+(write?" FOR UPDATE":""),Long.class,id);
        if (ids.isEmpty()) throw new ServiceException("工艺要求不存在");
        return style(ids.getFirst(),write);
    }

    private Map<String,Object> style(long id,boolean write) {
        var rows=jdbc.queryForList("""
            SELECT style_id::text id,internal_code AS "styleCode",style_name AS "styleName",status,category_id,production_mode
            FROM rd_style WHERE style_id=?
            """+(write?" FOR SHARE":""),id);
        if (rows.isEmpty() || !categories.categoryAllowed(((Number)rows.getFirst().get("category_id")).longValue())) {
            throw new ServiceException("款式不存在或无权访问");
        }
        var row=rows.getFirst();
        if (!"single".equals(row.remove("production_mode")) || write && !"0".equals(row.get("status"))) {
            throw new ServiceException("请选择启用的单款或子款");
        }
        row.remove("category_id");
        return row;
    }

    private static long styleId(Map<String,Object> row) { return Long.parseLong(row.get("id").toString()); }

    private void checkBom(long styleId,long bomId,boolean lock) {
        var sql=new StringBuilder(BOM_SQL);
        var args=new ArrayList<Object>(List.of(styleId,styleId));
        categories.appendScope(sql,args,"s.category_id",categories.scope());
        sql.append(" AND b.id=?");
        args.add(bomId);
        if (lock) sql.append(" FOR SHARE OF b");
        if (jdbc.queryForList(sql.toString(),args.toArray()).isEmpty()) throw new ServiceException("请选择本款可用的已发布 BOM");
    }

    private Map<String,Object> normalize(long styleId,Long bomId,StyleRequirementRules.Content input,boolean publish) {
        if (input==null) throw new ServiceException("请填写工艺要求");
        if (bomId!=null) checkBom(styleId,bomId,true);
        var stages=new HashMap<String,String>();
        if (input.entries()!=null && input.entries().stream().anyMatch(e->e!=null && e.stageId()!=null && !e.stageId().isBlank())) {
            for (var stage:rules.stages()) stages.put(stage.id(),stage.name());
        }
        var files=new HashMap<String,StyleRequirementRules.Attachment>();
        return StyleRequirementRules.normalize(input,bomId==null?List.of():rules.materials(bomId,styleId),publish,stages,
            key->files.computeIfAbsent(key,fileId->new StyleRequirementRules.Attachment(fileId,
                attachment(styleId,fileId,true).get("original_name").toString(),Long.toString(styleId))));
    }

    private StyleRequirementRules.Content inputFromSnapshot(Object value) {
        var snapshot=JsonUtils.parseMap(JsonUtils.toJsonString(value));
        return new StyleRequirementRules.Content((String)snapshot.get("name"),(String)snapshot.get("remark"),
            StyleRequirementRules.entries(snapshot),null,null);
    }

    private long insert(long id,int no,Long bomId,String document,long actor) {
        return Objects.requireNonNull(jdbc.queryForObject("""
            INSERT INTO rd_style_requirement_version(requirement_id,version_no,bom_id,document,updated_by)
            VALUES (?,?,?,?::jsonb,?) RETURNING id
            """,Long.class,id,no,bomId,document,actor));
    }

    private Map<String,Object> draft(long id,long versionId,Integer revision,Map<String,Object> style) {
        var row=read(id,versionId,style);
        if (!"draft".equals(row.get("state"))) throw new ServiceException("已发布版本请先修订");
        if (!Objects.equals(row.get("revision"),revision)) throw new ServiceException("草稿已被修改，请重新打开后核对");
        return row;
    }

    private Map<String,Object> read(long id,long versionId,Map<String,Object> style) {
        var rows=jdbc.queryForList("""
            SELECT r.id::text id,r.code,v.id::text AS "versionId",v.version_no AS "versionNo",v.revision,v.state,
                   v.bom_id::text AS "bomId",b.bom_code AS "bomCode",b.version AS "bomVersion",v.document::text payload
            FROM rd_style_requirement r JOIN rd_style_requirement_version v ON v.requirement_id=r.id
            LEFT JOIN rd_style_bom b ON b.id=v.bom_id WHERE r.id=? AND v.id=?
            """,id,versionId);
        if (rows.isEmpty()) throw new ServiceException("工艺要求版本不存在");
        var row=rows.getFirst();
        var snapshot=JsonUtils.parseMap((String)row.remove("payload"));
        // 旧版只转换返回值，保留数据库历史原文与方案上已有的条目标识。
        snapshot.put("entries",StyleRequirementRules.entries(snapshot));
        snapshot.remove("fabrics");
        snapshot.remove("hints");
        row.put("document",snapshot);
        row.put("style",style);
        return row;
    }

    private static void audit(String action,long id,Map<String,Object> before,Map<String,Object> after) {
        BusinessAudit.record(action,id,"code",auditFields(before),auditFields(after));
    }

    private static Map<String,Object> auditFields(Map<String,Object> row) {
        if (row.isEmpty()) return Map.of();
        return Map.of("code",row.get("code"),"版本",row.get("versionNo"),"状态",row.get("state"),
            "BOM",Objects.toString(row.get("bomCode"),""),"工艺要求",row.get("document"));
    }
}
