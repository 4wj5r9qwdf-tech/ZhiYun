/*
 * 文件版本：1.0.0
 * 文件用途：维护款式工艺方案、草稿、正式版本及只读历史。
 * 功能目的：配置工序顺序、适用对象、前序依赖、工时及计价。
 * 设计思路：方案关联款式；每个版本保存路线快照，工序引用表保护档案。
 * 实现方法：服务端重新验证节点、权限、构成关系和版本修订，事务内保存和记录业务审计。
 * 关键约束：对象标识、业务状态和授权结果以服务端为准，变更不得越过现有业务契约。
 * 依赖与引用：CategoryAccessService；sql/款式工艺方案_20261214.sql；生产流程规划 §15.4。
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
 * 文件用途：维护款式工艺方案、草稿、正式版本及只读历史。
 * 功能目的：配置工序顺序、适用对象、前序依赖、工时及计价。
 * 设计思路：方案关联款式；每个版本保存路线快照，工序引用表保护档案。
 * 实现方法：服务端重新验证节点、权限、构成关系和版本修订，事务内保存和记录业务审计。
 * 依赖：CategoryAccessService；sql/款式工艺方案_20261214.sql；生产流程规划 §15.4。
 * 2026-12-15，Codex：按版本读取要求，工序提示与整版松布控制分别提供。测试见款式工艺要求任务。
 * 初始开发：2026-12-14，最近修改：2026-12-15，Codex 辅助。测试见工艺方案任务单。
 * 2026-12-15，Codex 辅助：接入 ProductionBusinessLinks，验证见生产业务关联设置功能任务。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.web.service.ProductionBusinessLinks;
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

import java.math.BigDecimal;
import java.util.*;

@RestController
@RequestMapping("/rd/style-process")
@RequiredArgsConstructor
public class StyleProcessPlanController {
    private static final String LIST = "rd:style-process:list";
    private static final String ADD = "rd:style-process:add";
    private static final String EDIT = "rd:style-process:edit";
    private static final String REVIEW = "rd:style-process:review";
    private static final Set<String> TIME_UNITS = Set.of("秒", "分钟", "小时");
    private final JdbcTemplate jdbc;
    private final CategoryAccessService categories;
    private final StyleRequirementRules requirementRules;

    public record Price(String mode, String unit, String quantitySource, BigDecimal rate) {}
    public record Node(String key, Long operationId, String scope, Long relationId, Long cutTypeId, String execution,
                       String quantityBasis, BigDecimal standardMinutes, Boolean report, String reportTarget, String accounting,
                       List<String> predecessors, List<Price> prices, String equipment, String instruction, String quality, List<String> requirementKeys) {}
    // 分包仅供工艺人员核对。包名允许留空，客户端按同一部件内的合包顺序显示默认名。
    public record AreaPiece(String id, String name, Integer quantity, String bundleId, String bundleName) {}
    public record Change(String action, List<String> from, List<String> to, String detail) {}
    public record Document(String name, String capability, String remark, List<Node> nodes, List<Change> changes, Long requirementVersionId) {}
    public record Create(Long styleId, Long sourceId, Document document) {}
    public record Save(Integer revision, Document document) {}
    public record Publish(Integer revision) {}

    /** 列表每个方案一行，并提供最近发布版供复制及引用。 */
    @GetMapping
    @SaCheckPermission(LIST)
    public R<List<Map<String,Object>>> list(@RequestParam(defaultValue="") String keyword,
            @RequestParam(required=false) Long styleId, @RequestParam(required=false) String state) {
        var query = new StringBuilder("""
            SELECT p.id::text id,p.plan_no AS "planNo",s.style_id::text AS "styleId",s.internal_code AS "styleCode",
              s.style_name AS "styleName",v.document->>'name' name,v.id::text AS "versionId",
              v.version_no AS "versionNo",v.state,pub.id::text AS "publishedId",
              pub.version_no AS "publishedNo",pub.name AS "publishedName",to_char(v.updated_at AT TIME ZONE 'Asia/Shanghai',
              'YYYY-MM-DD HH24:MI:SS') AS "updateTime"
            FROM rd_style_process_plan p JOIN rd_style s ON s.style_id=p.style_id
            JOIN LATERAL (SELECT * FROM rd_style_process_version WHERE plan_id=p.id ORDER BY version_no DESC LIMIT 1) v ON true
            LEFT JOIN LATERAL (SELECT id,version_no,document->>'name' AS name FROM rd_style_process_version WHERE plan_id=p.id AND state='published'
                ORDER BY version_no DESC LIMIT 1) pub ON true WHERE
            """);
        var args = new ArrayList<Object>();
        categories.appendScope(query,args,"s.category_id",categories.scope());
        if (!keyword.isBlank()) {
            query.append(" AND strpos(lower(concat_ws(' ',p.plan_no,s.internal_code,s.style_name,v.document->>'name')),lower(?))>0");
            args.add(keyword.trim());
        }
        if (styleId != null) { query.append(" AND s.style_id=?"); args.add(styleId); }
        if (state != null) { query.append(" AND v.state=?"); args.add(state); }
        return R.ok(jdbc.queryForList(query.append(" ORDER BY v.updated_at DESC,p.id DESC").toString(),args.toArray()));
    }

    /** 单款及子款沿用款式分类权限，套装本身由其子款分别编制。 */
    @GetMapping("/styles")
    @SaCheckPermission(LIST)
    public R<List<Map<String,Object>>> styles() {
        var sql = new StringBuilder("""
            SELECT s.style_id::text id,s.internal_code AS "styleCode",s.style_name AS "styleName",
                   c.category_name AS "categoryName"
            FROM rd_style s JOIN base_category c ON c.category_id=s.category_id
            WHERE s.status='0' AND s.production_mode='single' AND
            """);
        var args = new ArrayList<Object>();
        categories.appendScope(sql,args,"s.category_id",categories.scope());
        return R.ok(jdbc.queryForList(sql.append(" ORDER BY s.internal_code,s.style_id").toString(),args.toArray()));
    }

    /** 工艺角色读取可引用档案及该款构成；档案维护使用各自权限。 */
    @GetMapping("/options/{styleId}")
    @SaCheckPermission(LIST)
    public R<Map<String,Object>> options(@PathVariable Long styleId) {
        var currentStyle = style(styleId,false);
        var operations = jdbc.queryForList(OPERATION_SQL + " WHERE o.status='0' AND s.status='0' ORDER BY s.sort_order,o.sort_order,o.code");
        ProductionBusinessLinks.identify(jdbc,operations);
        return R.ok(Map.of("style",currentStyle,"composition",composition(styleId),
            "areas",areas(styleId,false),"operations",operations));
    }

    // 工艺方案设计者可取同款已发布要求的可引用内容。跨到要求单、反查其他方案时仍校验各功能权限。
    @GetMapping("/requirements/{styleId}")
    @SaCheckPermission(LIST)
    public R<List<StyleRequirementRules.Version>> requirementOptions(@PathVariable long styleId) {
        style(styleId,false);
        return R.ok(requirementRules.published(styleId));
    }

    /** 从指定正式版本读取工序提示，不解析未接入的生产任务或实物包码。 */
    @GetMapping("/{id}/versions/{versionId}/operations/{nodeKey}/guidance")
    @SaCheckPermission(LIST)
    public R<Map<String,Object>> guidance(@PathVariable long id,@PathVariable long versionId,@PathVariable String nodeKey) {
        var style=planStyle(id,false);
        var row=detailRow(id,versionId,style);
        if (!"published".equals(row.get("state"))) throw new ServiceException("请使用已发布的工艺方案版本");
        var document=readDocument(JsonUtils.toJsonString(row.get("document")));
        var node=objectList(document.get("nodes")).stream().filter(item->nodeKey.equals(item.get("key"))).findFirst()
            .orElseThrow(()->new ServiceException("当前版本无此工序"));
        var result=new LinkedHashMap<String,Object>();
        for (var key:List.of("key","operationName","stageName","cutTypeName","componentName","instruction","quality","requirements")) {
            result.put(key,node.get(key));
        }
        result.put("requirementVersion",document.get("requirementVersion"));
        // 现场提示按工序人工引用。松布、拉布还应获得该方案采用版本的全部控制，避免漏选提示造成漏检。
        // 仅按历史节点的业务动作和固定版本取值，不按工序名称猜测，也不回读当前最新版本。
        var action=node.get("businessAction");
        if (action instanceof Map<?,?> identity && ("relax".equals(identity.get("key")) || "spread".equals(identity.get("key")))) {
            var requirement=document.get("requirementVersionId");
            var controls=requirement==null ? List.<StyleRequirementRules.Entry>of() :
                requirementRules.requireVersion(Long.parseLong(style.get("id").toString()),Long.parseLong(requirement.toString()))
                    .entries().stream().filter(item->"fabric".equals(item.type())).toList();
            // 空列表表示尚无可匹配的规则；实际布卷必须匹配到 skip 才表示明确无需松布。
            result.put("relaxationControls",controls);
        }
        return R.ok(result);
    }

    @GetMapping("/{id}/versions")
    @SaCheckPermission(LIST)
    public R<List<Map<String,Object>>> versions(@PathVariable long id) {
        planStyle(id,false);
        return R.ok(jdbc.queryForList("""
            SELECT id::text id,version_no AS "versionNo",state,document->>'name' name,source_id::text AS "sourceId",
                   to_char(published_at AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD HH24:MI:SS') AS "publishedTime"
              FROM rd_style_process_version WHERE plan_id=? ORDER BY version_no DESC
            """,id));
    }

    @GetMapping("/{id}/versions/{versionId}")
    @SaCheckPermission(LIST)
    public R<Map<String,Object>> detail(@PathVariable long id,@PathVariable long versionId) {
        return R.ok(detailRow(id,versionId,planStyle(id,false)));
    }

    /** 复制已发布方案时按目标款的部件和裁剪类型匹配，无法对应的范围在表单提示重选。 */
    @GetMapping("/copy/{versionId}")
    @SaCheckPermission({LIST,ADD})
    @Transactional(readOnly=true)
    public R<Map<String,Object>> copy(@PathVariable long versionId,@RequestParam long styleId) {
        // 复制只是生成表单数据，真正保存时再锁定目标款并重新验证。
        var targetStyle = style(styleId,false);
        if (!"0".equals(targetStyle.get("status"))) throw new ServiceException("请选择启用的款式");
        var source = publishedSource(versionId);
        var document = readDocument((String)source.get("payload"));
        var sourceAreas = objectList(document.get("nodes"));
        var targets = areas(styleId,false);
        for (var node : sourceAreas) {
            if (!"component".equals(node.get("scope"))) continue;
            var equivalent = targets.stream().filter(a -> Boolean.TRUE.equals(a.get("selectable"))
                && Objects.equals(a.get("componentId"),node.get("componentId"))
                && Objects.equals(a.get("cutTypeId"),node.get("cutTypeId"))).findFirst();
            node.put("relationId",equivalent.map(a -> a.get("id")).orElse(null));
        }
        // 跨款具体工价及标准工时请按当前款核定，工序位置及依赖可继续复用。
        if (styleId != ((Number)source.get("style_id")).longValue()) {
            for (var node : sourceAreas) {
                node.put("prices",List.of());
                node.put("standardMinutes",null);
                node.remove("requirementKeys");
                node.remove("requirements");
            }
            // 工艺要求属于原款，跨款只复制工序结构及本地文字，重新选择目标款正式版本。
            document.remove("requirementVersionId");
            document.remove("requirementVersion");
            document.remove("firstPieceRequirements");
            document.remove("sewingInspectionRequirements");
        }
        document.put("nodes",sourceAreas);
        document.put("areas",targets);
        document.put("composition",composition(styleId));
        document.put("changes",List.of());
        return R.ok(document);
    }

    @PostMapping
    @SaCheckPermission({LIST,ADD})
    @Transactional
    @RepeatSubmit
    @Log(title="款式工艺方案",businessType=BusinessType.INSERT,isSaveRequestData=false)
    public R<Map<String,Object>> create(@RequestBody Create input) {
        var style = style(input.styleId(),true);
        if (input.sourceId()!=null) publishedSource(input.sourceId());
        var document = normalize(input.styleId(),input.document(),false);
        long actor = LoginHelper.getUserId();
        long id = Objects.requireNonNull(jdbc.queryForObject(
            "INSERT INTO rd_style_process_plan(style_id,created_by) VALUES (?,?) RETURNING id",Long.class,input.styleId(),actor));
        long versionId = insertVersion(id,1,input.sourceId(),document,actor);
        storeReferences(versionId,document);
        var after = detailRow(id,versionId,style);
        BusinessAudit.record("新增款式工艺方案",id,"planNo",Map.of(),audit(after));
        return R.ok(after);
    }

    @PutMapping("/{id}/versions/{versionId}")
    @SaCheckPermission({LIST,EDIT})
    @Transactional
    @RepeatSubmit
    @Log(title="款式工艺方案",businessType=BusinessType.UPDATE,isSaveRequestData=false)
    public R<Map<String,Object>> save(@PathVariable long id,@PathVariable long versionId,@RequestBody Save input) {
        var style = planStyle(id,true);
        var before = draftForWrite(id,versionId,input.revision(),style);
        var document = normalize(styleId(style),input.document(),false);
        jdbc.update("""
            UPDATE rd_style_process_version SET document=?::jsonb,revision=revision+1,updated_by=?,updated_at=now()
             WHERE id=?
            """,JsonUtils.toJsonString(document),LoginHelper.getUserId(),versionId);
        storeReferences(versionId,document);
        var after = detailRow(id,versionId,style);
        BusinessAudit.record("保存工艺方案草稿",id,"planNo",audit(before),audit(after));
        return R.ok(after);
    }

    /** 原发布版本保留，同一方案只创建一份待修订草稿。 */
    @PostMapping("/{id}/revise")
    @SaCheckPermission({LIST,EDIT})
    @Transactional
    @RepeatSubmit
    @Log(title="款式工艺方案",businessType=BusinessType.UPDATE,isSaveRequestData=false)
    public R<Map<String,Object>> revise(@PathVariable long id) {
        var style = planStyle(id,true);
        var latest = jdbc.queryForMap("SELECT id,version_no,state,document::text AS payload FROM rd_style_process_version WHERE plan_id=? ORDER BY version_no DESC LIMIT 1",id);
        long previousId = ((Number)latest.get("id")).longValue();
        if ("draft".equals(latest.get("state"))) return R.ok(detailRow(id,previousId,style));
        var document = readDocument((String)latest.get("payload"));
        document.put("changes",List.of());
        long versionId = insertVersion(id,((Number)latest.get("version_no")).intValue()+1,previousId,document,LoginHelper.getUserId());
        storeReferences(versionId,document);
        var after = detailRow(id,versionId,style);
        BusinessAudit.record("新建工艺方案修订",id,"planNo",audit(detailRow(id,previousId,style)),audit(after));
        return R.ok(after);
    }

    /** 沿用研发资料的审核入口，审核发布前重新校验当前可用工序、构成及依赖。 */
    @PostMapping("/{id}/versions/{versionId}/publish")
    @SaCheckPermission({LIST,REVIEW})
    @Transactional
    @RepeatSubmit
    @Log(title="审核发布款式工艺方案",businessType=BusinessType.UPDATE,isSaveRequestData=false)
    public R<Map<String,Object>> publish(@PathVariable long id,@PathVariable long versionId,@RequestBody Publish input) {
        var style = planStyle(id,true);
        var before = draftForWrite(id,versionId,input.revision(),style);
        var request = JsonUtils.parseObject(JsonUtils.toJsonString(before.get("document")),Document.class);
        var document = normalize(styleId(style),request,true);
        long actor = LoginHelper.getUserId();
        jdbc.update("""
            UPDATE rd_style_process_version SET document=?::jsonb,state='published',revision=revision+1,
                published_by=?,published_at=now(),updated_by=?,updated_at=now() WHERE id=?
            """,JsonUtils.toJsonString(document),actor,actor,versionId);
        storeReferences(versionId,document);
        var after=detailRow(id,versionId,style);
        BusinessAudit.record("审核发布工艺方案",id,"planNo",audit(before),audit(after));
        return R.ok(after);
    }

    /** 版本明细只读取当前款式权限内的记录，发布快照不向实时档案回查显示值。 */
    private Map<String,Object> detailRow(long id,long versionId,Map<String,Object> style) {
        var rows=jdbc.queryForList("""
            SELECT p.id::text id,p.plan_no AS "planNo",v.id::text AS "versionId",v.version_no AS "versionNo",v.state,
               v.revision,v.source_id::text AS "sourceId",v.document::text payload,
               sp.plan_no AS "sourcePlanNo",sv.version_no AS "sourceVersionNo",
               to_char(v.published_at AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD HH24:MI:SS') AS "publishedTime"
              FROM rd_style_process_plan p JOIN rd_style_process_version v ON v.plan_id=p.id
              LEFT JOIN rd_style_process_version sv ON sv.id=v.source_id LEFT JOIN rd_style_process_plan sp ON sp.id=sv.plan_id
             WHERE p.id=? AND v.id=?
            """,id,versionId);
        if (rows.isEmpty()) throw new ServiceException("工艺版本不存在");
        var row=rows.getFirst();
        row.put("document",readDocument((String)row.remove("payload")));
        row.put("style",style);
        return row;
    }

    private Map<String,Object> draftForWrite(long id,long version,Integer revision,Map<String,Object> style) {
        var row=detailRow(id,version,style);
        if (!"draft".equals(row.get("state"))) throw new ServiceException("已发布版本请先新建修订");
        if (!Objects.equals(row.get("revision"),revision)) throw new ServiceException("草稿已改变，请刷新后重试");
        return row;
    }

    /** 同一方案先锁方案，再锁款式；草稿编辑、审核和建立新版本使用同一顺序。 */
    private Map<String,Object> planStyle(long id,boolean write) {
        var ids=jdbc.queryForList("SELECT style_id FROM rd_style_process_plan WHERE id=?"+(write?" FOR UPDATE":""),Long.class,id);
        if (ids.isEmpty()) throw new ServiceException("工艺方案不存在");
        return style(ids.getFirst(),write);
    }

    private Map<String,Object> style(Long id,boolean write) {
        var rows=jdbc.queryForList("""
            SELECT style_id::text id,internal_code AS "styleCode",style_name AS "styleName",category_id,status,production_mode
            FROM rd_style WHERE style_id=?
            """+(write?" FOR SHARE":""),id);
        if (rows.isEmpty() || !categories.categoryAllowed(((Number)rows.getFirst().get("category_id")).longValue())) {
            throw new ServiceException("款式不存在或无权访问");
        }
        var row=rows.getFirst();
        if (!"single".equals(row.remove("production_mode"))) throw new ServiceException("套装按子款分别维护工艺方案");
        if (write && !"0".equals(row.get("status"))) throw new ServiceException("请选择启用的款式");
        row.remove("category_id");
        return row;
    }

    private Map<String,Object> publishedSource(long versionId) {
        var rows=jdbc.queryForList("""
            SELECT p.style_id,v.document::text payload FROM rd_style_process_version v JOIN rd_style_process_plan p ON p.id=v.plan_id
             WHERE v.id=? AND v.state='published'
            """,versionId);
        if (rows.isEmpty()) throw new ServiceException("请选择已发布的工艺版本");
        var source=rows.getFirst();
        style(((Number)source.get("style_id")).longValue(),false);
        return source;
    }

    private Map<String,Object> composition(Long styleId) {
        var rows=jdbc.queryForList("""
            SELECT document_code AS code,document_status AS status,revision::text revision FROM rd_style_cut_structure WHERE style_id=?
            """,styleId);
        return rows.isEmpty()?Map.of():rows.getFirst();
    }

    /** 以裁剪构成为准读取全部部件及其裁片，空工序部件也进入工艺版本的构成快照。 */
    private List<Map<String,Object>> areas(Long styleId,boolean lock) {
        var rows=jdbc.queryForList("""
            SELECT t.id::text id,p.component_id::text AS "componentId",t.cut_type_id::text AS "cutTypeId",
                   c.component_name AS "componentName",ct.cut_type_name AS "cutTypeName",
                   c.component_name || ' / ' || ct.cut_type_name AS name,
                   (c.status='0' AND ct.status='0') AS selectable, (ct.status='0') AS "cutTypeEnabled",
                   COALESCE((
                     SELECT jsonb_agg(jsonb_build_object('id',piece.id::text,'name',catalog.piece_name,
                         'quantity',piece.piece_quantity,'bundleId',bundle.id::text,'bundleName',bundle.bundle_name)
                         ORDER BY bundle.sort_order,bundle.id,piece.sort_order,piece.id)
                     FROM rd_style_cut_piece piece
                     JOIN rd_style_cut_bundle bundle ON bundle.id=piece.bundle_id
                     JOIN rd_pattern_piece_catalog catalog ON catalog.piece_id=piece.piece_id
                     WHERE piece.style_part_type_id=t.id
                   ),'[]'::jsonb)::text AS "piecesJson"
            FROM rd_style_cut_part p JOIN rd_style_cut_part_type t ON t.style_part_id=p.id
            JOIN rd_component_catalog c ON c.component_id=p.component_id JOIN rd_cut_type ct ON ct.cut_type_id=t.cut_type_id
            WHERE p.style_id=? ORDER BY ct.sort_order,ct.cut_type_id,p.sort_order,t.sort_order,t.id
            """+(lock?" FOR SHARE OF p,t,c,ct":""),styleId);
        for (var row:rows) row.put("pieces",JsonUtils.parseArray((String)row.remove("piecesJson"),AreaPiece.class));
        return rows;
    }

    private static final String OPERATION_SQL = """
        SELECT o.id::text id,o.code,o.name,s.id::text AS "stageId",s.name AS "stageName",s.sort_order AS "stageOrder",
               o.supports_time AS "supportsTime",o.supports_count AS "supportsCount"
        FROM biz_production_operation o JOIN biz_production_stage s ON s.id=o.stage_id
        """;

    /** 工艺方案输入校验及快照生成共用，发布时增加完整性校验。 */
    private Map<String,Object> normalize(Long styleId,Document input,boolean publishing) {
        if (input==null) throw new ServiceException("请填写工艺方案");
        var name=limited(input.name(),120,"方案名称",true);
        var nodes=input.nodes()==null?List.<Node>of():input.nodes();
        if (nodes.size()>500 || (publishing && nodes.isEmpty())) throw new ServiceException("请设置工序，单个方案最多500道");
        checkGraph(nodes);
        var composition=composition(styleId);
        var areaRows=areas(styleId,true);
        var areas=byId(areaRows);
        var enabledTypes=new HashMap<String,Map<String,Object>>();
        for (var area:areaRows) {
            if (Boolean.TRUE.equals(area.get("cutTypeEnabled"))) enabledTypes.put((String)area.get("cutTypeId"),area);
        }
        var operations=new HashMap<String,Map<String,Object>>();
        for (var operation:nodes.stream().map(Node::operationId).filter(Objects::nonNull).distinct().sorted().toList()) {
            var rows=jdbc.queryForList(OPERATION_SQL+" WHERE o.id=? AND o.status='0' AND s.status='0' FOR SHARE OF s,o",operation);
            if (!rows.isEmpty()) operations.put(operation.toString(),rows.getFirst());
        }
        // 一次匹配本版全部节点；识别动作不改变裁剪范围、前序、工价或是否报工。
        ProductionBusinessLinks.identify(jdbc,new ArrayList<>(operations.values()));
        var reqVersion=input.requirementVersionId()==null?null:requirementRules.requireVersion(styleId,input.requirementVersionId());
        var snapshots=new ArrayList<Map<String,Object>>();
        for (var node:nodes) {
            var operation=operations.get(Objects.toString(node.operationId(),""));
            if (operation==null) throw new ServiceException("路线包含已停用或不存在的工序，请更换后保存");
            var row=snapshot(node,operation,areas,enabledTypes,composition,publishing);
            var action=(ProductionBusinessLinks.Action)operation.get("businessAction");
            row.put("requirements",StyleRequirementRules.resolve(reqVersion,node.requirementKeys(),action==null?"":action.key()));
            snapshots.add(row);
        }
        var changes=input.changes()==null?List.<Change>of():input.changes();
        if (changes.size()>500) throw new ServiceException("操作记录超过500条，请先提交本次方案");
        for (var change:changes) {
            if (change==null) throw new ServiceException("调整记录无效");
            limited(change.action(),20,"调整类型",true);
            limited(change.detail(),500,"调整说明",false);
            if (change.from()!=null && change.from().size()>500 || change.to()!=null && change.to().size()>500) {
                throw new ServiceException("调整涉及的工序过多");
            }
        }
        var document=new LinkedHashMap<String,Object>(Map.of("name",name,"capability",limited(input.capability(),200,"适用能力",false),
            "remark",limited(input.remark(),500,"备注",false),"nodes",snapshots,"changes",changes,"composition",composition,"areas",areaRows));
        if (reqVersion!=null) {
            document.put("requirementVersionId",reqVersion.id());
            document.put("requirementVersion",Map.of("id",reqVersion.id(),"requirementId",reqVersion.requirementId(),
                "code",reqVersion.code(),"versionNo",reqVersion.versionNo(),"name",reqVersion.name()));
            // 首件与每日巡检由方案冻结要求版本，后续生产任务直接读取对应快照。
            document.put("firstPieceRequirements",reqVersion.entries().stream()
                .filter(entry -> "first_piece".equals(entry.type())).toList());
            document.put("sewingInspectionRequirements",reqVersion.entries().stream()
                .filter(entry -> "sewing_inspection".equals(entry.type())).toList());
        }
        return document;
    }

    /** 依赖只允许指向当前版本中更早的节点，拒绝失效引用、环路和重复节点键。 */
    static void checkGraph(List<Node> nodes) {
        var earlier=new HashSet<String>();
        for (var node:nodes) {
            if (node==null || node.key()==null || !node.key().matches("[A-Za-z0-9_-]{1,80}") || earlier.contains(node.key())) {
                throw new ServiceException("工序节点标识无效或重复");
            }
            var predecessors=node.predecessors()==null?List.<String>of():node.predecessors();
            if (!earlier.containsAll(predecessors) || new HashSet<>(predecessors).size()!=predecessors.size()) {
                throw new ServiceException("请修正前序关系，前序须为同版本中更早的工序且不能重复");
            }
            earlier.add(node.key());
        }
    }

    private Map<String,Object> snapshot(Node node,Map<String,Object> operation,Map<String,Map<String,Object>> areas,
            Map<String,Map<String,Object>> enabledTypes,Map<String,Object> composition,boolean publishing) {
        var scope=option(node.scope(),Set.of("cut","component","garment"),"适用对象");
        var execution=option(node.execution(),Set.of("manual","hanger"),"执行方式");
        var basis=option(Objects.toString(node.quantityBasis(),""),Set.of("","received","inspection"),"数量基准");
        var accounting=option(Objects.toString(node.accounting(),"person"),Set.of("person","team"),"核算对象");
        boolean report=Boolean.TRUE.equals(node.report());
        var reportTargets=switch (scope) {
            case "cut" -> Set.of("roll","table","cutOrder");
            case "component" -> Set.of("workPackage");
            default -> Set.of("garment","finishBatch");
        };
        String reportTarget=Objects.toString(node.reportTarget(),"");
        if (report && (publishing || !reportTarget.isBlank())) option(reportTarget,reportTargets,"报工对象");
        // 部件节点的裁剪类型由构成关系决定。裁剪节点可只绑定类型，整款通用节点兼容旧版本。
        boolean componentScope="component".equals(scope);
        boolean typedCut="cut".equals(scope) && node.cutTypeId()!=null;
        var area=componentScope?areas.get(Objects.toString(node.relationId(),"")):null;
        var cutType=typedCut?enabledTypes.get(node.cutTypeId().toString()):area;
        if (componentScope && (area==null || !Boolean.TRUE.equals(area.get("selectable")))) {
            throw new ServiceException(operation.get("name")+"须选择本款部件裁剪构成中的有效部件及裁剪类型");
        }
        if (typedCut && cutType==null) throw new ServiceException(operation.get("name")+"须选择本款部件裁剪构成中的有效裁剪类型");
        if ((componentScope || typedCut) && publishing && !"approved".equals(composition.get("status"))) {
            throw new ServiceException("发布前请先审核本款的部件裁剪构成");
        }
        if (node.standardMinutes()!=null) amount(node.standardMinutes(),"标准工时");
        if (publishing && node.standardMinutes()==null) throw new ServiceException("请填写"+operation.get("name")+"的标准工时");
        var prices=node.prices()==null?List.<Price>of():node.prices();
        var modes=new HashSet<String>();
        for (var price:prices) {
            if (price==null) throw new ServiceException("计价明细无效");
            var mode=option(price.mode(),Set.of("time","count"),"计价方式");
            boolean supported=Boolean.TRUE.equals(operation.get("time".equals(mode)?"supportsTime":"supportsCount"));
            if (!supported || !modes.add(mode) || !Boolean.TRUE.equals(node.report())) {
                throw new ServiceException(operation.get("name")+"的计价方式与工序能力或报工设置不一致");
            }
            var unit=limited(price.unit(),30,"计价单位",true);
            if ("time".equals(mode)!=TIME_UNITS.contains(unit)) throw new ServiceException("计价方式与计价单位不一致");
            limited(price.quantitySource(),100,"工作量来源",true);
            amount(price.rate(),"工价");
        }
        var snapshot=readDocument(JsonUtils.toJsonString(node));
        snapshot.put("scope",scope);
        snapshot.put("execution",execution);
        snapshot.put("accounting",accounting);
        snapshot.put("report",report);
        snapshot.put("reportTarget",report ? reportTarget : "");
        snapshot.put("quantityBasis",basis);
        snapshot.put("operationId",operation.get("id"));
        snapshot.put("operationCode",operation.get("code"));
        snapshot.put("operationName",operation.get("name"));
        snapshot.put("stageId",operation.get("stageId"));
        snapshot.put("stageName",operation.get("stageName"));
        snapshot.put("stageOrder",operation.get("stageOrder"));
        // 只保存服务端识别结果，历史版从自身快照展示，后续修改参数不追改。
        snapshot.put("businessAction",operation.get("businessAction"));
        snapshot.put("relationId",componentScope?area.get("id"):null);
        snapshot.put("cutTypeId",cutType==null?null:cutType.get("cutTypeId"));
        snapshot.put("cutTypeName",cutType==null?null:cutType.get("cutTypeName"));
        if (componentScope) {
            snapshot.put("componentId",area.get("componentId"));
            snapshot.put("componentName",area.get("componentName"));
        }
        snapshot.put("prices",prices);
        snapshot.put("predecessors",node.predecessors()==null?List.of():node.predecessors());
        snapshot.put("equipment",limited(node.equipment(),200,"机台与站位",false));
        snapshot.put("instruction",limited(node.instruction(),2000,"工艺要求",false));
        snapshot.put("quality",limited(node.quality(),500,"质量要求",false));
        return snapshot;
    }

    private long insertVersion(long id,int number,Long sourceId,Map<String,Object> document,long actor) {
        return Objects.requireNonNull(jdbc.queryForObject("""
            INSERT INTO rd_style_process_version(plan_id,version_no,source_id,document,created_by,updated_by)
            VALUES (?,?,?,?::jsonb,?,?) RETURNING id
            """,Long.class,id,number,sourceId,JsonUtils.toJsonString(document),actor,actor));
    }

    /** 草稿的增删改和引用表在同一事务提交，已发布的引用记录一直保留。 */
    private void storeReferences(long versionId,Map<String,Object> document) {
        jdbc.update("DELETE FROM rd_style_process_node_ref WHERE version_id=?",versionId);
        var args=new ArrayList<Object[]>();
        for (var node:objectList(document.get("nodes"))) {
            args.add(new Object[]{versionId,node.get("key"),Long.valueOf(node.get("stageId").toString()),
                Long.valueOf(node.get("operationId").toString())});
        }
        if (!args.isEmpty()) jdbc.batchUpdate("INSERT INTO rd_style_process_node_ref(version_id,node_key,stage_id,operation_id) VALUES (?,?,?,?)",args);
        // 工序引用随节点删除级联撤下。修订草稿保留原引用，发布版不被草稿重绑追改。
        if (document.get("requirementVersionId")==null) return;
        long requirementVersionId=Long.parseLong(document.get("requirementVersionId").toString());
        var refs=new ArrayList<Object[]>();
        for (var node:objectList(document.get("nodes"))) {
            if (node.get("requirementKeys") instanceof List<?> keys) {
                for (var key:keys) refs.add(new Object[]{versionId,node.get("key"),requirementVersionId,key});
            }
        }
        if (!refs.isEmpty()) jdbc.batchUpdate("""
            INSERT INTO rd_style_process_requirement_ref(version_id,node_key,requirement_version_id,entry_key)
            VALUES (?,?,?,?)
            """,refs);
    }

    private static Map<String,Object> audit(Map<String,Object> row) {
        return Map.of("planNo",row.get("planNo"),"版本",row.get("versionNo"),"状态",row.get("state"),"工艺路线",row.get("document"));
    }

    private static Map<String,Map<String,Object>> byId(List<Map<String,Object>> rows) {
        var result=new HashMap<String,Map<String,Object>>();
        for(var row:rows) result.put((String)row.get("id"),row);
        return result;
    }

    private static Long styleId(Map<String,Object> style) { return Long.valueOf((String)style.get("id")); }
    private static Map<String,Object> readDocument(String json) { return JsonUtils.parseMap(json); }
    @SuppressWarnings("unchecked")
    private static List<Map<String,Object>> objectList(Object value) {
        return value instanceof List<?> ? (List<Map<String,Object>>) value : List.of();
    }
    private static String limited(String value,int max,String label,boolean required) {
        var text=value==null?"":value.trim();
        if (required && text.isEmpty()) throw new ServiceException("请填写"+label);
        if (text.length()>max) throw new ServiceException(label+"不能超过"+max+"字");
        return text;
    }
    private static String option(String value,Set<String> options,String label) {
        if (value==null || !options.contains(value)) throw new ServiceException("请选择有效的"+label);
        return value;
    }
    private static void amount(BigDecimal value,String label) {
        if (value==null || value.signum()<0 || value.scale()>8 || value.compareTo(new BigDecimal("99999999"))>0) {
            throw new ServiceException(label+"须为非负数，最多8位小数");
        }
    }
}
