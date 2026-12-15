/*
 * 文件用途：款式工艺要求结构化校验与工序引用。
 * 功能目的：松布时长可执行，提示和适用物料随发布版本保存。
 * 设计思路：引用使用版本和条目标识；款式、发布状态及条目内容由服务端重新取值。
 * 实现方法：每条要求独立编号、按录入顺序保存。松布控制可关联多种面料；旧版按原键读取，不改写历史。
 * 依赖：款式工艺要求_20261215.sql、款式 BOM 版本。维护责任 JY，Codex 辅助，2026-12-15。
 * 验证见 Docs/功能任务/ZY-ERP-20261215-款式工艺要求.md。
 */
package org.dromara.web.service;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class StyleRequirementRules {
    private final JdbcTemplate jdbc;
    private static final Set<String> FABRIC_TYPES = Set.of("面布","面料","里布","里料","衬布","网眼","罗纹","坯布");

    public record Material(String key, String materialId, String variantId, String colorId, String materialName,
                           String spec, String color, String usageType, boolean fabricCandidate) {}
    public record Fabric(String key, String state, BigDecimal hours, String note) {}
    public record Hint(String key, String title, String message, String quality) {}
    public record FabricSnapshot(Material material, String state, BigDecimal hours, String note) {}
    // 旧版两组数组只用于读取存量单据、备份及旧客户端提交，保存统一写入有序 entries。
    public record Content(String name, String remark, List<Entry> entries, List<Fabric> fabrics, List<Hint> hints) {}
    public record Attachment(String ossId,String fileName,String styleId) {}
    public record Entry(String key,String type,String title,String stageId,String stageName,
                        String message,String quality,String attention,String prompt,List<Attachment> attachments,
                        List<Material> materials,String state,BigDecimal hours) {}
    public record Stage(String id,String name) {}
    public record Version(String id, String requirementId, String code, int versionNo, String name, List<Entry> entries) {}

    public static String field(String raw,int length,String label,boolean required) {
        String value=Objects.toString(raw,"").trim();
        if (required && value.isEmpty()) throw new ServiceException("请填写"+label);
        if (value.length()>length) throw new ServiceException(label+"最多"+length+"字");
        return value;
    }

    // BOM 的旧序列化为平铺条目，新版本可包含 rule 对象，统一读取物料变体和实际物料颜色。
    public List<Material> materials(long bomId,long styleId) {
        return jdbc.query("""
            WITH items AS (
                SELECT item,COALESCE(item->'rule',item) rule
                FROM rd_style_bom b CROSS JOIN LATERAL jsonb_array_elements(b.rules) item
                WHERE b.id=? AND b.status='released'
            )
            SELECT DISTINCT rule->>'materialId' material,
                   COALESCE(rule->>'materialVariantId','') variant,COALESCE(rule->>'materialColorId','') color,
                   COALESCE(NULLIF(item->>'material',''),rule->>'materialId') label,COALESCE(item->>'materialSpec','') spec,
                   COALESCE(item->>'materialColor','') color_name,COALESCE(rule->>'usageType','') usage_type,
                   COALESCE(item->>'materialCategory','') category
            FROM items WHERE rule->>'childId'=? AND COALESCE(rule->>'omitted','false')<>'true'
              AND NULLIF(rule->>'materialId','') IS NOT NULL
              ORDER BY material,variant,color,usage_type,label,category
            """, (rs,i) -> {
                String material=rs.getString("material"), variant=rs.getString("variant"), color=rs.getString("color");
                String usage=rs.getString("usage_type");
                // 老 BOM 未填用途时用已保存的分类名称做候选建议；自定义分类也能从 BOM 手动补入。
                String category=rs.getString("category").replaceFirst("^.*/","").trim();
                boolean candidate=FABRIC_TYPES.contains(usage) || FABRIC_TYPES.contains(category);
                return new Material("F:"+material+":"+variant+":"+color,material,variant,color,rs.getString("label"),
                    rs.getString("spec"),rs.getString("color_name"),usage.isBlank()?category:usage,candidate);
            }, bomId,Long.toString(styleId)).stream()
            .collect(Collectors.toMap(Material::key,Function.identity(),(existing,duplicate)->existing.fabricCandidate()?existing:duplicate,LinkedHashMap::new))
            .values().stream().toList();
    }

    // 工段用于查找和分类，引用松布控制仍按工序的真实业务关联判定。
    public List<Stage> stages() {
        return jdbc.query("SELECT id::text,name FROM biz_production_stage WHERE status='0' ORDER BY sort_order,id",
            (rs,i)->new Stage(rs.getString(1),rs.getString(2)));
    }

    // 历史快照的物料键同时承担了引用键。只在读取时适配，旧方案引用及已发布版本保持原值。
    public static List<Entry> entries(Map<String,Object> document) {
        if (document.get("entries")!=null) return JsonUtils.parseArray(JsonUtils.toJsonString(document.get("entries")),Entry.class);
        var result=new ArrayList<Entry>();
        for (var row:JsonUtils.parseArray(JsonUtils.toJsonString(document.getOrDefault("fabrics",List.of())),FabricSnapshot.class)) {
            result.add(legacyControl(row.material(),row.state(),row.hours(),row.note()));
        }
        for (var hint:JsonUtils.parseArray(JsonUtils.toJsonString(document.getOrDefault("hints",List.of())),Hint.class)) {
            result.add(legacyHint(hint));
        }
        return result;
    }

    private static Entry legacyControl(Material material,String state,BigDecimal hours,String note) {
        return new Entry(material.key(),"fabric",material.materialName()+"松布要求",null,null,note,"","","view",
            List.of(),List.of(material),state,hours);
    }

    private static Entry legacyHint(Hint hint) {
        return new Entry(hint.key(),"hint",hint.title(),null,null,hint.message(),hint.quality(),"","view",List.of(),List.of(),null,null);
    }

    // 旧页面传的是物料键而非物料快照；不信任客户端传入的名称、颜色或规格。
    private static List<Entry> inputEntries(Content input,Map<String,Material> catalog) {
        if (input.entries()!=null) {
            if (input.fabrics()!=null || input.hints()!=null) throw new ServiceException("请刷新页面后按条目保存工艺要求");
            return input.entries();
        }
        var result=new ArrayList<Entry>();
        if (input.fabrics()!=null) for (var row:input.fabrics()) {
            if (row==null || !catalog.containsKey(row.key())) throw new ServiceException("面料已变化，请重新选择");
            result.add(legacyControl(catalog.get(row.key()),row.state(),row.hours(),row.note()));
        }
        if (input.hints()!=null) for (var hint:input.hints()) {
            if (hint==null) throw new ServiceException("操作提示无效");
            result.add(legacyHint(hint));
        }
        return result;
    }

    public static Map<String,Object> normalize(Content input,List<Material> materials,boolean publish,
            Map<String,String> stages,Function<String,Attachment> fileLookup) {
        if (input==null) throw new ServiceException("请填写工艺要求");
        var catalog=materials.stream().collect(Collectors.toMap(Material::key,Function.identity()));
        var rows=inputEntries(input,catalog);
        if (rows.size()>500) throw new ServiceException("每个版本最多维护 500 条要求");
        if (publish && rows.isEmpty()) throw new ServiceException("请至少添加一条工艺要求");
        var entries=new ArrayList<Entry>();
        var keys=new HashSet<String>();
        var assigned=new HashMap<String,String>();
        // 每个键只对应一条要求。复制使用新键，改名和调序仍可沿用原工序引用。
        for (var row:rows) {
            if (row==null || row.key()==null || !row.key().matches("[a-zA-Z0-9_:-]{1,80}") || !keys.add(row.key())) {
                throw new ServiceException("工艺要求标识无效或重复");
            }
            boolean control="fabric".equals(row.type());
            if (!control && !"hint".equals(row.type())) throw new ServiceException("请选择普通提示或松布控制");
            String title=field(row.title(),120,"要求名称",true);
            String message=field(row.message(),2000,"操作要点",false);
            String quality=field(row.quality(),1000,"质量标准",false);
            String attention=field(row.attention(),1000,"注意事项",false);
            String prompt=Objects.toString(row.prompt(),"view");
            if (!Set.of("view","first","always","confirm").contains(prompt)) throw new ServiceException("提示方式无效");
            String stageId=field(row.stageId(),20,"所属工段",false);
            if (!stageId.isEmpty() && !stages.containsKey(stageId)) throw new ServiceException("「"+title+"」的工段已停用，请重新选择");
            // 附件元数据由私有文件记录回填，禁止通过输入文件名或其他款式的 ID 冒用附件。
            var files=new ArrayList<Attachment>();
            if (row.attachments()!=null) {
                if (row.attachments().size()>10) throw new ServiceException("每条要求最多上传 10 个附件");
                var fileIds=new HashSet<String>();
                for (var file:row.attachments()) {
                    if (file==null || file.ossId()==null || !fileIds.add(file.ossId())) throw new ServiceException("要求附件无效或重复");
                    files.add(fileLookup.apply(file.ossId()));
                }
            }
            var targets=new ArrayList<Material>();
            String state=null;
            BigDecimal hours=null;
            if (control) {
                if (row.materials()==null || row.materials().isEmpty()) throw new ServiceException("请为「"+title+"」选择适用面料");
                for (var choice:row.materials()) {
                    var target=choice==null?null:catalog.get(choice.key());
                    if (target==null) throw new ServiceException("「"+title+"」含有不属于本款 BOM 的面料");
                    // 同一规格和颜色的面料只能匹配一个控制，含明确无需松布的情形。
                    String prior=assigned.putIfAbsent(target.key(),title);
                    if (prior!=null) throw new ServiceException("「"+target.materialName()+"」已关联「"+prior+"」，请勿重复设置松布控制");
                    targets.add(target);
                }
                state=Objects.toString(row.state(),"pending");
                if (!Set.of("pending","required","skip").contains(state)) throw new ServiceException("请选择有效的松布要求");
                if (publish && "pending".equals(state)) throw new ServiceException("请确认「"+title+"」是否需要松布");
                // 仅需要松布时保存正数小时；草稿允许待确认，已发布的控制必须可用于逐卷计算。
                hours="required".equals(state)?row.hours():null;
                if ((hours!=null && (hours.signum()<=0 || hours.compareTo(BigDecimal.valueOf(99999))>0 || hours.stripTrailingZeros().scale()>2))
                    || (publish && "required".equals(state) && hours==null)) {
                    throw new ServiceException("「"+title+"」请填写大于 0、最多 99999 且最多两位小数的静置小时数");
                }
            } else if (publish && message.isEmpty() && quality.isEmpty() && attention.isEmpty() && files.isEmpty()) {
                throw new ServiceException("请补充「"+title+"」的提示内容或附件");
            }
            entries.add(new Entry(row.key(),row.type(),title,stageId,stages.getOrDefault(stageId,""),message,quality,attention,
                prompt,files,targets,state,hours));
        }
        // 不生成隐式要求，已选用 BOM 的松布控制仍须逐项核对。普通提示完全独立于 BOM。
        if (publish && !assigned.isEmpty()) for (var item:materials) {
            if (item.fabricCandidate() && !assigned.containsKey(item.key())) {
                throw new ServiceException("「"+item.materialName()+" "+item.spec()+" "+item.color()+"」尚未设置松布控制，请明确需要或无需松布");
            }
        }
        return new LinkedHashMap<>(Map.of("name",field(input.name(),120,"要求单名称",true),
            "remark",field(input.remark(),500,"版本说明",false),"entries",entries));
    }

    // 只读正式版本。调用方已核对款式分类授权，跨款传入版本 ID 查询不到。
    public List<Version> published(long styleId) {
        return jdbc.query(PUBLISHED_SQL+" ORDER BY r.id DESC,v.version_no DESC", (rs,i)->version(rs),styleId);
    }

    public Version requireVersion(long styleId,long id) {
        var rows=jdbc.query(PUBLISHED_SQL+" AND v.id=?", (rs,i)->version(rs),styleId,id);
        if (rows.isEmpty()) throw new ServiceException("请选择本款已发布的工艺要求版本");
        return rows.getFirst();
    }

    private static final String PUBLISHED_SQL="""
        SELECT v.id,r.id,r.code,v.version_no,v.document::text
        FROM rd_style_requirement_version v JOIN rd_style_requirement r ON r.id=v.requirement_id
        WHERE r.style_id=? AND v.state='published'
        """;

    private Version version(java.sql.ResultSet rs) throws java.sql.SQLException {
        var document=JsonUtils.parseMap(rs.getString(5));
        return new Version(rs.getString(1),rs.getString(2),rs.getString(3),rs.getInt(4),
            Objects.toString(document.get("name"),""),entries(document));
    }

    public static List<Entry> resolve(Version version,List<String> keys,String action) {
        if (keys==null || keys.isEmpty()) return List.of();
        if (version==null || keys.size()>500) throw new ServiceException("请先选择工艺要求版本");
        var byKey=version.entries().stream().collect(Collectors.toMap(Entry::key,Function.identity()));
        var seen=new HashSet<String>();
        var matches=new ArrayList<Entry>();
        for (var key:keys) {
            var entry=byKey.get(key);
            if (entry==null || !seen.add(key)) throw new ServiceException("工序引用的工艺要求无效或重复");
            if ("fabric".equals(entry.type()) && !"relax".equals(action) && !"spread".equals(action)) {
                throw new ServiceException("面料松布要求只能挂到已关联松布或拉布业务的工序");
            }
            matches.add(entry);
        }
        return matches;
    }
}
