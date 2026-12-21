/*
 * 文件版本：1.7.0
 * 文件用途：生产计划单内物料到料明细的算料与排期核对。
 * 功能目的：按计划投产量展开已审核 BOM，并核对预计到料对 PO 与工段的覆盖。
 * 设计思路：物料、规格、颜色、库存单位相同可合计，来源 PO、交付批次和供料责任单独保留。
 * 实现方法：复用 BOM 展开，用十进制累计到料分配。服务端统一生成预计齐料日和异常。
 * 关键约束：到料可按物料专属单位填写；需求、分配和排期均以折合库存数量为准。
 * 依赖与引用：../controller/StyleBomController.java；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员：待确认
 * 初始开发时间：2026-12-12
 * 当前责任人：待确认
 * 最近修改人员：JY（Codex 辅助）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-21
 * 修改标记：ZY-ERP-20261221-自主投产分项，沿用已存配套及采购用料。
 * 最近测试时间：2026-12-21
 * 测试人员：待确认（Codex 自动化验证）
 * 测试状态：Codex 执行已有定向回归；新增路径待组合复测。
 * 测试范围与记录位置：ProductionPlanMaterialTest、ProductionScheduleBomBasisTest，Maven Surefire 报告。
 * 既有文件头记录（仅供追溯）
 */
/*
 * 文件用途：生产计划单内物料到料明细的算料与排期核对。
 * 文件版本：1.6.0
 * 功能目的：按计划投产量展开已审核 BOM，并核对预计到料对 PO 与工段的覆盖。
 * 设计思路：物料、规格、颜色、库存单位相同可合计，来源 PO、交付批次和供料责任单独保留。
 * 实现方法：复用 BOM 展开，用十进制累计到料分配。服务端统一生成预计齐料日和异常。
 * 关键约束：到料可按物料专属单位填写；需求、分配和排期均以折合库存数量为准。
 * 依赖与引用：../controller/StyleBomController.java；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员、当前责任人、最近修改人员：待确认
 * 初始开发时间、最近修改时间：2026-12-12
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261212-按 PO 隔离计划备料额度，显式选择共用。验证见生产计划任务文档。
 * 最近测试时间、测试人员及结果：见任务文档。
 */
package org.dromara.web.service;

import cn.hutool.crypto.digest.DigestUtil;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.web.controller.ProductionPlanController.SourceKey;
import org.dromara.web.controller.ProductionPlanController.Stage;
import org.dromara.web.controller.StyleBomController;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ProductionPlanMaterialService {
    private static final String CUSTOMER = "customer";
    private static final String PURCHASE = "purchase";
    private static final String MIXED = "mixed";
    private final JdbcTemplate jdbc;
    private final StyleBomController boms;
    private final JsonMapper mapper;

    public record Allocation(SourceKey target, BigDecimal quantity) {}
    public record BatchEntry(String unitId, BigDecimal quantity, BigDecimal estimatedInventoryQuantity) {}
    public record Batch(LocalDate date, String supply, BigDecimal quantity, List<Allocation> allocations, BatchEntry entry,
                        String batchKey) {
        public Batch(LocalDate date, String supply, BigDecimal quantity, List<Allocation> allocations, BatchEntry entry) {
            this(date,supply,quantity,allocations,entry,null);
        }
    }
    public record ArrivalUnit(String unitId, String name, String mode, String inventoryFactor, boolean purchase, boolean usage) {}
    public record Arrangement(String key, String stageKey, List<Batch> batches) {}
    public record Need(SourceKey target, String supply, String quantity) {}
    public record Row(String key, String material, String spec, String color, String unit, String category,
                      String suggestedStage, String required, List<Need> needs, List<String> bomVersions) {}
    public record Issue(SourceKey target, String message) {}
    public record Schedule(SourceKey target, LocalDate ready, List<String> risks) {}
    /** id 用于穿透精确单据，version 才是款式 BOM 的实际版本号。 */
    public record BomReference(String id, String version, String styleCode, String styleName) {}
    public record Preview(List<Row> rows, List<Issue> issues, List<Schedule> schedules,
                          Map<String,LocalDate> materialReady, String basis, Map<String,List<ArrivalUnit>> units,
                          Map<String,BomReference> bomReferences) {}
    private record NeedKey(SourceKey target, String supply) {}
    private record DatedAllocation(LocalDate date, String supply, BigDecimal quantity) {}
    private record SharedBatch(String materialId, LocalDate date, String supply) {}

    /** 订单级、PO 级及历史色码的默认来源与客户订单算料保持一致。 */
    public static String supply(Map<?,?> po, Map<?,?> order, Map<?,?> line) {
        for (Object value : List.of(text(po,"supply"),text(order,"supply"),text(line,"supply"))) {
            if (Set.of(CUSTOMER,PURCHASE,MIXED).contains(value)) return value.toString();
        }
        return CUSTOMER;
    }

    public Preview preview(Map<?,?> order, List<Map<String,Object>> groups, List<Stage> stages,
                           List<Arrangement> arrangements, boolean strict) {
        var demands = new LinkedHashMap<String,Demand>();
        var issues = new ArrayList<Issue>();
        var stageKeys = new HashSet<String>();
        stages.forEach(stage -> stageKeys.add(stage.key()));
        // 正算按 PO 和供料归并，底层每行用料与反算使用同一展开过程。
        for (var line : expand(order,groups,false,issues)) {
            for (var item : line.materials()) {
                var demand = demands.computeIfAbsent(item.key(),key -> new Demand(key,item.detail()));
                demand.needs.merge(new NeedKey(line.target(),item.supply()),item.quantity(),BigDecimal::add);
                demand.versions.add(item.version());
                demand.usageTypes.add(text(item.detail(),"usageType"));
            }
        }
        var byMaterial = new LinkedHashMap<String,Arrangement>();
        for (var arrangement : arrangements) {
            if (arrangement == null || arrangement.key() == null || byMaterial.putIfAbsent(arrangement.key(),arrangement) != null) {
                throw new ServiceException("物料到料安排缺少物料，或物料重复");
            }
            if (!demands.containsKey(arrangement.key())) {
                throw new ServiceException("投产或 BOM 已变化，请重新带出用料并核对已有安排");
            }
            if (arrangement.stageKey() != null && !stageKeys.contains(arrangement.stageKey())) {
                throw new ServiceException("到料安排引用了已移除的工段，请重新选择");
            }
        }
        var schedules = new ArrayList<Schedule>();
        var materialReady = new LinkedHashMap<String,LocalDate>();
        var incompleteMaterials = new HashSet<String>();
        var unitsByMaterial = new LinkedHashMap<String,List<ArrivalUnit>>();
        var unitCache = new HashMap<List<Long>,List<ArrivalUnit>>();
        var sharedBatches = new HashMap<String,SharedBatch>();
        for (var demand : demands.values()) {
            Long materialId = id(demand.detail,"materialId");
            Long inventoryUnitId = id(demand.detail,"unitId");
            // 缺少历史单位标识的用料行仍可按库存数量排期，只有完整关联的档案才能提供换算选项。
            List<ArrivalUnit> units = materialId == null || inventoryUnitId == null ? List.of()
                : unitCache.computeIfAbsent(List.of(materialId,inventoryUnitId),key -> arrivalUnits(key.get(0),key.get(1)));
            unitsByMaterial.put(demand.key,units);
            var arrangement = byMaterial.get(demand.key);
            if (arrangement != null && arrangement.batches() != null) {
                var seen = new HashSet<String>();
                for (var batch : arrangement.batches()) {
                    validateUnitEntry(demand.label(),batch,units);
                    validateSharedBatch(demand,batch,seen,sharedBatches);
                }
            }
        }
        for (var group : groups) {
            var target = target(group);
            var effectiveStages = group.get("stages") instanceof List<?> items ? items : List.of();
            var risk = new LinkedHashSet<String>();
            boolean complete = issues.stream().noneMatch(issue -> issue.target().equals(target));
            LocalDate ready = null;
            for (var demand : demands.values()) {
                if (!demand.needs(target)) continue;
                var arrangement = byMaterial.get(demand.key);
                var arrivals = demand.arrivals(target,arrangement);
                var date = demand.readyDate(target,arrivals);
                if (date == null) {
                    complete = false;
                    incompleteMaterials.add(demand.key);
                } else {
                    if (ready == null || date.isAfter(ready)) ready = date;
                    materialReady.merge(demand.key,date,(previous,current)->previous.isAfter(current)?previous:current);
                }
                String stageKey = arrangement != null && arrangement.stageKey() != null
                    ? arrangement.stageKey() : demand.suggestedStage(stageKeys);
                var stage = effectiveStages.stream().filter(Stage.class::isInstance).map(Stage.class::cast)
                    .filter(row -> row.key().equals(stageKey)).findFirst();
                if (stage.isEmpty()) risk.add(demand.label()+"未安排用料工段");
                else if (date == null) risk.add(stage.get().name()+" · "+demand.label()+" 到料待安排");
                else if (stage.get().start() != null && date.isAfter(stage.get().start())) {
                    risk.add(stage.get().name()+" · "+demand.label()+" 预计 "+date+" 齐料，晚于开工");
                }
            }
            if (strict) {
                if (!complete) throw new ServiceException(target.poNumber()+" 物料仍有缺项、未足量分配、未确定来源或未填到料日期");
                if (!risk.isEmpty()) throw new ServiceException(target.poNumber()+" "+risk.getFirst());
            }
            schedules.add(new Schedule(target,complete ? ready : null,List.copyOf(risk)));
        }
        var rows = demands.values().stream().map(demand -> demand.row(stageKeys)).toList();
        incompleteMaterials.forEach(materialReady::remove);
        // 只比较算料依据，日期和分配调整无需重新载入 BOM 明细。
        var basis = DigestUtil.sha256Hex(mapper.writeValueAsString(List.of(rows,issues)));
        // 展示资料单独返回，不改变历史算料依据或旧快照中承载 BOM 主键的 bomVersions。
        return new Preview(rows,issues,schedules,materialReady,basis,unitsByMaterial,bomReferences(rows));
    }

    /** 一次查询本次用料涉及的全部版本；同款或同版本号的不同单据仍按主键分别追溯。 */
    private Map<String,BomReference> bomReferences(List<Row> rows) {
        var ids = rows.stream().flatMap(row -> row.bomVersions().stream()).distinct().map(Long::valueOf).toList();
        if (ids.isEmpty()) return Map.of();
        String placeholders = String.join(",",Collections.nCopies(ids.size(),"?"));
        var result = new LinkedHashMap<String,BomReference>();
        for (var row : jdbc.queryForList("""
            SELECT b.id::text AS id,b.version::text AS version,s.internal_code AS "styleCode",s.style_name AS "styleName"
            FROM rd_style_bom b JOIN rd_style s ON s.style_id=b.style_id WHERE b.id IN (
            """+placeholders+")",ids.toArray())) {
            String id = Objects.toString(row.get("id"),"");
            result.put(id,new BomReference(id,Objects.toString(row.get("version"),""),
                Objects.toString(row.get("styleCode"),""),Objects.toString(row.get("styleName"),"")));
        }
        return result;
    }

    /** 服装 BOM 当前是线性用量。反算以一件或一套展开，实际投产量保存时再走正常 BOM 展开。 */
    public ProductionPlanCapacity.Result estimateCapacity(Map<?,?> order, List<Map<String,Object>> groups,
                                                          List<ProductionPlanCapacity.Supply> supplies, String strategy,
                                                          List<SourceKey> priority) {
        return estimateCapacity(order,groups,supplies,strategy,priority,new HashMap<>());
    }

    /** 补充 BOM 中才出现的物料名称，方便核对未被需求单覆盖的缺口。 */
    public ProductionPlanCapacity.Result estimateCapacity(Map<?,?> order,List<Map<String,Object>> groups,
        List<ProductionPlanCapacity.Supply> supplies,String strategy,List<SourceKey> priority,Map<String,String> labels) {
        return ProductionPlanCapacity.suggest(capacityLines(order,groups,labels),supplies,strategy,priority);
    }

    /** 按色码展开单件需求，供通用反算及按需求单分 PO 反算共用。 */
    public List<ProductionPlanCapacity.Line> capacityLines(Map<?,?> order,List<Map<String,Object>> groups,Map<String,String> labels) {
        var issues = new ArrayList<Issue>();
        var items = expand(order,groups,true,issues);
        if (!issues.isEmpty()) {
            var issue = issues.getFirst();
            throw new ServiceException(issue.target().poNumber()+" · "+issue.message());
        }
        for (var line:items) for (var item:line.materials()) {
            var detail=item.detail();
            labels.putIfAbsent(item.key(),String.join(" · ",List.of(text(detail,"material"),text(detail,"materialSpec"),
                text(detail,"materialColor"),text(detail,"unit")).stream().filter(value->!value.isBlank()).toList()));
        }
        return items.stream().map(line -> new ProductionPlanCapacity.Line(line.target(),line.lineKey(),
            line.label(),line.production(),line.materials().stream().map(item ->
                new ProductionPlanCapacity.Requirement(item.key(),item.supply(),item.quantity())).toList())).toList();
    }

    /** 实际执行沿用每件 BOM 展开。工段归属不完整时返回无法核实，避免漏领。 */
    public record ExecutionNeed(String materialKey, String label, String supply, BigDecimal perUnit, String bomBasis) {}

    public List<ExecutionNeed> executionNeeds(Map<?,?> order, Map<String,Object> group, Map<String,Object> line,
                                              String stageKey, Set<String> stages, Map<String,String> assignedStages) {
        var selected = new LinkedHashMap<>(group);
        selected.put("lines", List.of(line));
        var issues = new ArrayList<Issue>();
        var expanded = expand(order, List.of(selected), true, issues);
        if (!issues.isEmpty() || expanded.isEmpty()) return null;
        var materials = expanded.getFirst().materials();
        var demands = new LinkedHashMap<String,Demand>();
        for (var item : materials) {
            if (MIXED.equals(item.supply())) return null;
            var demand = demands.computeIfAbsent(item.key(), key -> new Demand(key,item.detail()));
            demand.usageTypes.add(text(item.detail(),"usageType"));
        }
        // 首次用料工段取到料计划的明确指定，无法推断的用途须先维护。
        var requirements = new LinkedHashMap<List<String>,ExecutionNeed>();
        for (var item : materials) {
            var demand = demands.get(item.key());
            String stage = assignedStages.getOrDefault(item.key(),demand.suggestedStage(stages));
            if (!stages.contains(Objects.toString(stage,""))) return null;
            if (!stageKey.equals(stage)) continue;
            var identity = List.of(item.key(),item.supply());
            requirements.merge(identity,new ExecutionNeed(item.key(),demand.label(),item.supply(),item.quantity(),item.version()),
                (left,right) -> new ExecutionNeed(left.materialKey(),left.label(),left.supply(),
                    left.perUnit().add(right.perUnit()),left.bomBasis()));
        }
        return List.copyOf(requirements.values());
    }

    private record LineMaterial(String key, String supply, BigDecimal quantity, String version, Map<?,?> detail) {}
    private record LineMaterials(SourceKey target, String lineKey, String label, int production, List<LineMaterial> materials) {}

    /** 按投产来源、色码和 BOM 位置展开；自主订单的物料统一按自采跟进。 */
    private List<LineMaterials> expand(Map<?,?> order,List<Map<String,Object>> groups,boolean perPiece,List<Issue> issues) {
        var result = new ArrayList<LineMaterials>();
        var versions = new HashMap<Long,Optional<Long>>();
        var ordersByPo = new HashMap<String,Map<?,?>>();
        for (var po : objects(order.get("pos"))) ordersByPo.put(text(po,"number"),po);
        for (var group : groups) {
            var target = target(group);
            boolean self = "SELF_ORDER".equals(group.get("sourceType"));
            var po = ordersByPo.getOrDefault(target.poNumber(),Map.of());
            var originals = new HashMap<String,Map<?,?>>();
            for (var line : objects(po.get("lines"))) originals.put(text(line,"key"),line);
            for (var line : objects(group.get("lines"))) {
                int production = ((Number) line.get("production")).intValue();
                // 零投产仍可占用订单承接量，然而这行不产生用料。
                if (production == 0) continue;
                String lineKey = text(line,"lineKey");
                var original = originals.getOrDefault(lineKey,Map.of());
                String label = String.join(" / ",List.of(text(line,"styleName"),text(line,"colorName"),text(line,"sizeName"))
                    .stream().filter(value -> !value.isBlank()).toList());
                Long styleId = id(line,"styleId");
                var version = styleId == null ? Optional.<Long>empty() : versions.computeIfAbsent(styleId,boms::latestReleasedBom);
                if (version.isEmpty()) {
                    issues.add(new Issue(target,label+" 缺少已审核 BOM"));
                    continue;
                }
                Map<String,Object> bom;
                try {
                    var sourceSpec = original.isEmpty()?line:original;
                    Long setSpecId = id(sourceSpec,"setSpecId");
                    int count = perPiece?1:production;
                    // 到料和反算共用原订单配套。缺少来源的历史行也不能改用款式档案凑出数量。
                    bom = StyleBomController.isOrderSet(setSpecId,sourceSpec.get("productionMode"))
                        ? boms.previewFromOrderSetSnapshot(version.get(),styleId,count,
                            self?selfOrderConfiguration(sourceSpec):original.get("configuration"))
                        // 自主单款与独立子款均使用已承接的色码，即使档案后来停用。
                        : self ? boms.previewFromOrderSnapshot(version.get(),styleId,count,false,
                            List.of(new StyleBomController.Selection(styleId,id(line,"colorId"),id(line,"sizeId"),1)))
                        : boms.preview(version.get(),count,setSpecId,id(line,"colorId"),id(line,"sizeId")).getData();
                } catch (ServiceException error) {
                    issues.add(new Issue(target,label+"："+error.getMessage()));
                    continue;
                }
                // 普通正算保留可算的部分，反算由调用者检查缺项并拒绝生成虚高的建议。
                if (bom.get("gaps") instanceof Collection<?> gaps) {
                    for (var gap : gaps) issues.add(new Issue(target,label+"："+gap));
                }
                var details = new ArrayList<LineMaterial>();
                for (var detail : objects(bom.get("details"))) {
                    var quantity = new BigDecimal(text(detail,"quantity"));
                    if (quantity.signum() <= 0) continue;
                    String key = String.join(":",List.of(text(detail,"materialId"),text(detail,"materialVariantId"),
                        text(detail,"materialColorId"),text(detail,"unitId")));
                    String source = self?PURCHASE:supply(po,order,original);
                    if (!self && !MIXED.equals(source) && order.get("sources") instanceof Map<?,?> overrides) {
                        String override = text(overrides,lineKey+":"+version.get()+":"+text(detail,"slotId"));
                        if (CUSTOMER.equals(override) || PURCHASE.equals(override)) source = override;
                    }
                    details.add(new LineMaterial(key,source,quantity,version.get().toString(),detail));
                }
                if (perPiece && details.isEmpty()) issues.add(new Issue(target,label+" 缺少可反算的物料用量"));
                result.add(new LineMaterials(target,lineKey,label,production,List.copyOf(details)));
            }
        }
        return result;
    }

    /** 自主投产已复制审核时的配套子款，不读取当前商品配套档案。 */
    static List<Map<String,Object>> selfOrderConfiguration(Map<?,?> line) {
        return objects(line.get("children")).stream().map(child -> {
            Map<String,Object> selection=new LinkedHashMap<>();
            selection.put("childId",child.get("styleId"));
            for (var field:List.of("colorId","sizeId","quantity")) selection.put(field,child.get(field));
            return selection;
        }).toList();
    }

    /** 只带出当前物料启用的采购或辅助单位。库存单位变化时不能沿用对旧库存单位的系数。 */
    private List<ArrivalUnit> arrivalUnits(Long materialId,Long inventoryUnitId) {
        return jdbc.query("""
            SELECT a.unit_id::text,u.unit_name,a.conversion_mode,trim_scale(a.inventory_factor)::text,
                   a.purchase_enabled,a.usage_enabled
            FROM inv_material_aux_unit a JOIN inv_material m ON m.material_id=a.material_id
            JOIN base_unit u ON u.unit_id=a.unit_id
            WHERE a.material_id=? AND m.inventory_unit_id=? AND m.del_flag='0'
              AND u.status='0' AND u.del_flag='0' AND (a.purchase_enabled OR a.usage_enabled)
              AND (a.conversion_mode='VARIABLE' OR (a.conversion_mode='FIXED' AND a.inventory_factor>0))
            ORDER BY a.purchase_enabled DESC,u.sort_order,u.unit_id
            """,(rs,index)->new ArrivalUnit(rs.getString(1),rs.getString(2),rs.getString(3),
                rs.getString(4),rs.getBoolean(5),rs.getBoolean(6)),materialId,inventoryUnitId);
    }

    /** 历史库存口径直接读取；替代单位按当前物料换算复核，避免提交过期或错误的库存数量。 */
    private void validateUnitEntry(String label,Batch batch,List<ArrivalUnit> units) {
        if (batch == null) throw new ServiceException("到料批次不能为空");
        var entry = batch.entry();
        if (entry == null) return;
        var unit = units.stream().filter(option -> option.unitId().equals(entry.unitId())).findFirst()
            .orElseThrow(() -> new ServiceException(label+"的录入单位已变更，请重新带出用料或改用库存单位"));
        checkQuantity(entry.quantity());
        checkQuantity(entry.estimatedInventoryQuantity());
        // 实际换算没有固定系数，只有用户填写预计折合量后才有可用的计划库存量。
        BigDecimal expected = null;
        if (entry.quantity() != null) {
            expected = "FIXED".equals(unit.mode())
                ? entry.quantity().multiply(new BigDecimal(unit.inventoryFactor()))
                : entry.estimatedInventoryQuantity();
        }
        checkQuantity(expected);
        if (expected == null ? batch.quantity() != null : batch.quantity() == null || expected.compareTo(batch.quantity()) != 0) {
            throw new ServiceException(label+"的折合库存量与单位录入不一致，请重新核对换算");
        }
        if (expected == null && batch.allocations() != null && batch.allocations().stream()
            .anyMatch(allocation -> allocation != null && allocation.quantity() != null && allocation.quantity().signum()>0)) {
            throw new ServiceException(label+"需先填写预计折合库存量，再分配给 PO");
        }
    }

    /** 共用到料批次限定在同一物料，日期和供料来源一致，每个颜色规格最多一条。 */
    private void validateSharedBatch(Demand demand,Batch batch,Set<String> seen,Map<String,SharedBatch> batches) {
        String key = batch.batchKey();
        // 旧草稿及确认快照没有批次标识，仍可按原来逐物料明细的方式查看和处理。
        if (key == null) return;
        if (!key.matches("[0-9a-f]{32}") || !seen.add(key)) throw new ServiceException(demand.label()+"的到料批次重复或无效");
        var current = new SharedBatch(text(demand.detail,"materialId"),batch.date(),batch.supply());
        var previous = batches.putIfAbsent(key,current);
        if (previous != null && !previous.equals(current)) {
            throw new ServiceException("同一到料批次的各规格颜色须使用同一物料、到料日期和供料来源");
        }
    }

    private static final class Demand {
        private final String key;
        private final Map<?,?> detail;
        private final Map<NeedKey,BigDecimal> needs = new LinkedHashMap<>();
        private final Set<String> usageTypes = new LinkedHashSet<>();
        private final Set<String> versions = new LinkedHashSet<>();

        Demand(String key, Map<?,?> detail) { this.key=key; this.detail=detail; }
        String label() { return text(detail,"material"); }
        boolean needs(SourceKey target) { return needs.keySet().stream().anyMatch(need -> need.target().equals(target)); }
        BigDecimal need(SourceKey target,String supply) { return needs.getOrDefault(new NeedKey(target,supply),BigDecimal.ZERO); }

        String suggestedStage(Set<String> stageKeys) {
            // 只对用途明确的物料提供参考工段。辅料、标识等由排期人员选择首次用料工段。
            String stage = usageTypes.equals(Set.of("包装")) ? "finish"
                : Set.of("面布","里布","衬布","网眼").containsAll(usageTypes) ? "cut" : null;
            return stage != null && stageKeys.contains(stage) ? stage : null;
        }

        Row row(Set<String> stageKeys) {
            var detailNeeds = needs.entrySet().stream().map(entry -> new Need(entry.getKey().target(),entry.getKey().supply(),
                display(entry.getValue()))).toList();
            var total = needs.values().stream().reduce(BigDecimal.ZERO,BigDecimal::add);
            return new Row(key,label(),text(detail,"materialSpec"),text(detail,"materialColor"),text(detail,"unit"),
                text(detail,"materialCategory"),suggestedStage(stageKeys),display(total),detailNeeds,List.copyOf(versions));
        }

        List<DatedAllocation> arrivals(SourceKey target, Arrangement arrangement) {
            if (arrangement == null || arrangement.batches() == null) return List.of();
            var result = new ArrayList<DatedAllocation>();
            for (var batch : arrangement.batches()) {
                if (batch == null) throw new ServiceException("到料批次不能为空");
                checkQuantity(batch.quantity());
                if (batch.supply() != null && !Set.of(CUSTOMER,PURCHASE).contains(batch.supply())) {
                    throw new ServiceException(label()+"到料批次的供料来源无效");
                }
                BigDecimal total = BigDecimal.ZERO;
                var allocated = new HashSet<SourceKey>();
                for (var allocation : batch.allocations() == null ? List.<Allocation>of() : batch.allocations()) {
                    if (allocation == null || allocation.target() == null || !needs(allocation.target()) || !allocated.add(allocation.target())) {
                        throw new ServiceException(label()+"有重复或不属于本物料的 PO 分配");
                    }
                    checkQuantity(allocation.quantity());
                    if (allocation.quantity() == null) continue;
                    total=total.add(allocation.quantity());
                    if (!allocation.target().equals(target) || allocation.quantity().signum() == 0) continue;
                    if (batch.supply() != null && need(target,batch.supply()).signum() == 0 && need(target,MIXED).signum() == 0) {
                        throw new ServiceException(label()+"供料来源不符合 "+target.poNumber()+" 的物料需求");
                    }
                    if (batch.date() != null && batch.supply() != null && batch.quantity() != null) {
                        result.add(new DatedAllocation(batch.date(),batch.supply(),allocation.quantity()));
                    }
                }
                if (batch.quantity() != null && total.compareTo(batch.quantity()) > 0) {
                    throw new ServiceException(label()+"的 PO 分配量合计超过本批预计到料量");
                }
            }
            return result;
        }

        LocalDate readyDate(SourceKey target,List<DatedAllocation> arrivals) {
            BigDecimal customer=BigDecimal.ZERO,purchase=BigDecimal.ZERO;
            BigDecimal fixedCustomer=need(target,CUSTOMER),fixedPurchase=need(target,PURCHASE),mixed=need(target,MIXED);
            // 先逐个日期核足纯客供、纯自采，再用各自剩余的分配覆盖混合来源需求。
            for (var arrival : arrivals.stream().sorted(Comparator.comparing(DatedAllocation::date)).toList()) {
                if (CUSTOMER.equals(arrival.supply())) customer=customer.add(arrival.quantity());
                else purchase=purchase.add(arrival.quantity());
                if (customer.compareTo(fixedCustomer)>=0 && purchase.compareTo(fixedPurchase)>=0
                    && customer.subtract(fixedCustomer).add(purchase.subtract(fixedPurchase)).compareTo(mixed)>=0) return arrival.date();
            }
            return null;
        }
    }

    private static void checkQuantity(BigDecimal value) {
        // BOM 的 8 位单耗可乘 12 位单位系数，允许完整回填精确试算量。
        if (value != null && (value.signum() < 0 || value.stripTrailingZeros().scale() > 20
            || value.precision()-(long)value.scale() > 30)) throw new ServiceException("预计到料和分配须填写有效的非负数量，最多 20 位小数");
    }
    private static String display(BigDecimal value) { return value.stripTrailingZeros().toPlainString(); }
    private static SourceKey target(Map<?,?> row) {
        return new SourceKey(text(row,"poNumber"),row.get("deliveryIndex") instanceof Number index ? index.intValue() : null);
    }
    private static String text(Map<?,?> map,String key) { return Objects.toString(map.get(key),""); }
    private static Long id(Map<?,?> map,String key) { return text(map,key).isBlank() ? null : Long.valueOf(text(map,key)); }
    private static List<Map<?,?>> objects(Object value) {
        var rows = new ArrayList<Map<?,?>>();
        if (value instanceof Collection<?> values) for (var row : values) if (row instanceof Map<?,?> map) rows.add(map);
        return rows;
    }
}
