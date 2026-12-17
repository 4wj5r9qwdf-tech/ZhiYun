/*
 * 文件版本：1.0.0
 * 文件用途：款式工艺要求结构化校验与工序引用。
 * 功能目的：校验操作提示、松布控制、首件确认和缝制巡检的版本内容。
 * 设计思路：引用使用版本和条目标识；款式、发布状态及条目内容由服务端重新取值。
 * 实现方法：要求按录入顺序保存；首件和巡检随方案保存为任务要求；旧版沿用原键。
 * 关键约束：对象标识、业务状态和授权结果以服务端为准，变更不得越过现有业务契约。
 * 依赖与引用：sql/款式工艺要求_20261215.sql、款式 BOM 版本。维护责任 JY，Codex 辅助，2026-12-15。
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
 * 文件用途：款式工艺要求结构化校验与工序引用。
 * 功能目的：校验操作提示、松布控制、首件确认和缝制巡检的版本内容。
 * 设计思路：引用使用版本和条目标识；款式、发布状态及条目内容由服务端重新取值。
 * 实现方法：要求按录入顺序保存；首件和巡检随方案保存为任务要求；旧版沿用原键。
 * 依赖：sql/款式工艺要求_20261215.sql、款式 BOM 版本。维护责任 JY，Codex 辅助，2026-12-15。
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
    public record SewingInspection(BigDecimal minDaily,List<String> targets) {}
    public record Entry(String key,String type,String title,String stageId,String stageName,
                        String message,String quality,String attention,String prompt,List<Attachment> attachments,
                        List<Material> materials,String state,BigDecimal hours,BigDecimal trialQuantity,
                        List<String> trialDimensions,String trialGroupMode,SewingInspection sewingInspection) {}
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
            List.of(),List.of(material),state,hours,null,null,null,null);
    }

    private static Entry legacyHint(Hint hint) {
        return new Entry(hint.key(),"hint",hint.title(),null,null,hint.message(),hint.quality(),"","view",List.of(),List.of(),null,null,null,null,null,null);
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
            boolean firstPiece="first_piece".equals(row.type());
            boolean inspection="sewing_inspection".equals(row.type());
            if (!control && !firstPiece && !inspection && !"hint".equals(row.type())) throw new ServiceException("请选择有效的要求类型");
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
            BigDecimal trialQuantity=null;
            List<String> trialDimensions=null;
            String trialGroupMode=null;
            SewingInspection sewingInspection=null;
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
            } else if (firstPiece) {
                // 首件按生产组完整试做。保留正整数件数，不继承松布或工序提示的参数。
                try {
                    int quantity=row.trialQuantity()==null?0:row.trialQuantity().intValueExact();
                    if (quantity<=0) throw new ArithmeticException();
                    trialQuantity=BigDecimal.valueOf(quantity);
                } catch (ArithmeticException ex) {
                    throw new ServiceException("「"+title+"」的试做件数必须为正整数");
                }
                trialDimensions=normalizeTrialDimensions(row.trialDimensions(),title);
                // 旧版本按组办理。代表组的具体人选与覆盖范围由实际任务的生产分配确定。
                trialGroupMode=Objects.toString(row.trialGroupMode(),"per_group");
                if (!Set.of("per_group","shared").contains(trialGroupMode)) {
                    throw new ServiceException("「"+title+"」的生产组确认方式无效");
                }
                prompt="view";
            } else if (inspection) {
                sewingInspection=normalizeSewingInspection(row.sewingInspection(),title);
                prompt="view";
            } else if (publish && message.isEmpty() && quality.isEmpty() && attention.isEmpty() && files.isEmpty()) {
                throw new ServiceException("请补充「"+title+"」的提示内容或附件");
            }
            entries.add(new Entry(row.key(),row.type(),title,stageId,stages.getOrDefault(stageId,""),message,quality,attention,
                prompt,files,targets,state,hours,trialQuantity,trialDimensions,trialGroupMode,sewingInspection));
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

    // PO、颜色和尺码可独立细分；组别是单独的确认方式。固定保存顺序以便版本对比。
    private static List<String> normalizeTrialDimensions(List<String> input,String title) {
        if (input==null || input.isEmpty()) return List.of();
        var available=List.of("po","color","size");
        var selected=new HashSet<>(input);
        if (selected.contains(null) || selected.size()!=input.size() || !available.containsAll(selected)) {
            throw new ServiceException("「"+title+"」的首件确认范围包含无效或重复的选项");
        }
        return available.stream().filter(selected::contains).toList();
    }

    private static SewingInspection normalizeSewingInspection(SewingInspection input,String title) {
        int count;
        // 每日最低次数以有效巡检记录计，独立于记录内的抽查件数。
        try {
            count=input==null || input.minDaily()==null?0:input.minDaily().intValueExact();
        } catch (ArithmeticException ex) {
            count=0;
        }
        if (count<=0) throw new ServiceException("「"+title+"」的每日最低巡检次数必须为正整数");
        var available=List.of("operation","garment");
        var targets=input.targets();
        if (targets==null || targets.isEmpty()) throw new ServiceException("请为「"+title+"」选择巡检对象");
        var selected=new HashSet<>(targets);
        if (selected.contains(null) || selected.size()!=targets.size() || !available.containsAll(selected)) {
            throw new ServiceException("「"+title+"」的巡检对象包含无效或重复的选项");
        }
        // 统一快照中的对象顺序，方便比对工艺版本。
        return new SewingInspection(BigDecimal.valueOf(count),available.stream().filter(selected::contains).toList());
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
            // 首件属于整组的试做要求。即使客户端直接传入条目键，也不能把它挂到工序。
            if ("first_piece".equals(entry.type())) throw new ServiceException("首件确认适用于生产组，无需挂到单道工序");
            // 巡检次数属于任务。现场允许选择实际抽查的工序，由执行记录保存该关联。
            if ("sewing_inspection".equals(entry.type())) throw new ServiceException("缝制巡检按生产任务设置，现场登记时选择巡检工序");
            if ("fabric".equals(entry.type()) && !"relax".equals(action) && !"spread".equals(action)) {
                throw new ServiceException("面料松布要求只能挂到已关联松布或拉布业务的工序");
            }
            matches.add(entry);
        }
        return matches;
    }
}
