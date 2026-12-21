/*
 * 修改标记：ZY-ERP-20261221-自主投产物料需求，公共算料使用原规格字符串行键，兼容客户 UUID 和自主来源。
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 测试人员：待确认（Codex 自动化验证）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 测试状态：后端结果见本次统一投产组合验证。
 * 文件版本：1.0.2
 * 文件用途：客户订单与物料需求计划共用的 BOM 算料。
 * 功能目的：从已审核 BOM 和订单规格生成用量、供料及采购单位参考。
 * 设计思路：只计算并返回快照，订单与需求计划各自决定是否保存及执行审批。
 * 实现方法：只计算并返回快照，订单与需求计划各自决定是否保存及执行审批。
 * 关键约束：缺少 BOM 或规格仅返回缺项；严格模式阻止不完整用量。查询不写订单或库存。
 * 依赖与引用：StyleBomController；Docs/功能任务/ZY-ERP-20261117-物料需求计划.md
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
 * 当前责任人：待确认
 * 最近修改人员：待确认
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-套装历史配套，订单预算和正式需求按 PO 与来源行选择历史配套。
 * 最近测试时间：2026-12-19
 * 测试人员：待确认
 * 测试状态：隔离 PostgreSQL 定向回归，见 Surefire 报告。
 * 测试范围与记录位置：OutputDemandBomBasisTest、OrderBudgetDemandBasisTest，Maven Surefire 报告。
 */
/*
 * 文件用途：订单及订单口径需求单共用的 BOM 算料。
 * 文件版本：1.0.0
 * 功能目的：从已审核 BOM 和订单规格生成用量、供料及采购单位参考。
 * 设计及实现：只计算并返回快照，订单与需求计划各自决定是否保存及执行审批。
 * 关键约束：缺少 BOM 或规格仅返回缺项；严格模式阻止不完整用量。查询不写订单或库存。
 * 依赖与引用：StyleBomController；Docs/功能任务/ZY-ERP-20261117-物料需求计划.md
 * 初始和最近修改时间：2026-12-09；人员待确认；AI 辅助工具 Codex；测试见任务记录。
 */
package org.dromara.web.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.web.controller.StyleBomController;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
public class OrderMaterialCalculation {
    private final JdbcTemplate jdbc;
    private final StyleBomController boms;

    /** 投产计划传入实际投产条目，按原 PO 与款式规格键定位订单行。 */
    public record SourceLine(String poNumber,String lineKey) {}
    public record DemandQuantity(int quantity,Integer deliveryIndex,LocalDate dueDate) {}

    // 算料只读规格和供料。客户键仍由录单入口校验 UUID，自主投产键保留原规格与子款关系。
    @JsonIgnoreProperties(ignoreUnknown=true)
    private record Input(List<Po> pos,String supply,Map<String,String> sources) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    private record Po(String number,LocalDate due,String supply,List<Line> lines) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    private record Line(String key,Long styleId,Long colorId,Long sizeId,Long setSpecId,Integer quantity,String supply) {}

    /** 校验订单与 PO 默认值，空值用于继承或读取旧单。 */
    public static String supplyMode(String value) {
        if (value==null || value.isBlank()) return null;
        if (!Set.of("customer","purchase","mixed").contains(value)) throw new ServiceException("供料安排无效");
        return value;
    }

    /** 复用已审核 BOM 的规格匹配与库存单位换算，并记录每行计划来源。 */
    public List<Map<String,Object>> calculate(Map<String,Object> document,boolean complete) {
        return calculate(document,complete,null,null);
    }

    /** 按各批承接数量展开。投产快照已指定版本时，每个参与算料的款式必须有对应的已发布版本。 */
    public List<Map<String,Object>> calculate(Map<String,Object> document,boolean complete,Map<SourceLine,List<DemandQuantity>> quantities,
                                              Map<Long,Long> outputBomVersions) {
        // 输入模型只承载规格与数量，套装配套从受信任的订单文档单独索引，录单请求无法注入。
        var input = JsonUtils.parseObject(JsonUtils.toJsonString(document),Input.class);
        boolean self="SELF_ORDER".equals(document.get("sourceType"));
        var savedLines = savedLines(document);
        var result = new ArrayList<Map<String,Object>>();
        var purchaseUnits = new HashMap<String,List<Map<String,Object>>>();
        var releasedVersions = new HashMap<Long,Optional<Long>>();
        int matchedScopes=0;
        for (var po : input.pos()==null?List.<Po>of():input.pos()) for (var line : po.lines()==null?List.<Line>of():po.lines()) {
            var source = new SourceLine(po.number(),Objects.toString(line.key(),""));
            var scopes=quantities==null?List.of(new DemandQuantity(line.quantity(),null,po.due()))
                :quantities.getOrDefault(source,List.of());
            if (scopes.isEmpty()) continue;
            matchedScopes+=scopes.size();
            // 同款不同 PO 或颜色共享版本。已有投产依据的款式缺项时阻断，防止同一需求混入新版本。
            var version = outputBomVersions==null ? releasedVersions.computeIfAbsent(line.styleId(), boms::latestReleasedBom)
                : Optional.ofNullable(outputBomVersions.get(line.styleId()));
            if (version.isEmpty()) {
                if (outputBomVersions!=null)
                    throw new ServiceException("PO "+po.number()+" 的款式 "+line.styleId()+" 缺少投产 BOM 版本，请从投产计划重新带出用料并保存");
                if (complete) throw new ServiceException("PO "+po.number()+" 有款式缺少已审核 BOM");
                result.add(Map.of("po",po.number(),"lineKey",line.key(),"issue","缺少已审核 BOM"));
                continue;
            }
            Long bomId = version.orElseThrow();
            var savedLine = savedLines.getOrDefault(source,Map.of());
            for (var scope:scopes) {
                // 子款色码与件数由历史订单固定，单款仍按订单自身的颜色和尺码匹配。
                Map<String,Object> preview;
                if (StyleBomController.isOrderSet(line.setSpecId(),savedLine.get("productionMode"))) {
                    preview=boms.previewFromOrderSetSnapshot(bomId,line.styleId(),scope.quantity(),savedLine.get("configuration"));
                } else if (self) {
                    // 自主单款及拆分子款的配色配码已随审核投产固化，档案后来停用规格不替换原规格。
                    if (line.colorId()==null || line.sizeId()==null || line.colorId()<=0 || line.sizeId()<=0)
                        throw new ServiceException("自主投产规格缺少原订单颜色或尺码，请核对投产范围");
                    var selection=new StyleBomController.Selection(line.styleId(),line.colorId(),line.sizeId(),1);
                    preview=boms.previewFromOrderSnapshot(bomId,line.styleId(),scope.quantity(),false,List.of(selection));
                } else {
                    preview=boms.preview(bomId,scope.quantity(),line.setSpecId(),line.colorId(),line.sizeId()).getData();
                }
                if (complete && preview.get("gaps") instanceof Collection<?> gaps && !gaps.isEmpty())
                    throw new ServiceException("PO "+po.number()+" 的用料不完整："+gaps);
                var item = new LinkedHashMap<String,Object>(preview);
                // 优先采用 PO 设置，再继承订单设置，旧单仍可读取原规格默认值。
                String defaultSupply = supplyMode(po.supply());
                if (defaultSupply==null) defaultSupply=supplyMode(input.supply());
                if (defaultSupply==null) defaultSupply=Objects.requireNonNullElse(line.supply(),"customer");
                if (preview.get("details") instanceof List<?> details) {
                    for (Object detail : details) {
                        @SuppressWarnings("unchecked")
                        var material = (Map<String,Object>) detail;
                        String key = line.key()+":"+bomId+":"+material.get("slotId");
                        // 混合供料允许两种入库来源，实际来源保留到收货确认。
                        String supply = "mixed".equals(defaultSupply) ? "mixed" : input.sources()==null ? null : input.sources().get(key);
                        if (supply==null) supply=defaultSupply;
                        if (complete && !"customer".equals(supply) && !"purchase".equals(supply) && !"mixed".equals(supply))
                            throw new ServiceException("PO "+po.number()+" 有物料尚未安排供料方式");
                        material.put("sourceKey",key);
                        material.put("supply",Objects.toString(supply,""));
                        addPurchaseUnits(material,purchaseUnits);
                    }
                }
                item.put("po",po.number());
                item.put("lineKey",line.key());
                item.put("bomId",bomId.toString());
                // 订单试算保留既有快照契约；仅投产口径追加批次、交期及实际算料基数。
                if (quantities!=null) {
                    item.put("deliveryIndex",scope.deliveryIndex());
                    item.put("sourceDueDate",scope.dueDate());
                    item.put("calculationQuantity",scope.quantity());
                }
                result.add(item);
            }
        }
        if (quantities!=null && matchedScopes!=quantities.values().stream().mapToInt(List::size).sum())
            throw new ServiceException("投产范围内的订单规格已变化，请核对来源");
        return result;
    }

    /** 配套按来源 PO 和明细键索引，避免同一订单不同 PO 的规格串用。 */
    private Map<SourceLine,Map<?,?>> savedLines(Map<String,Object> document) {
        var result = new HashMap<SourceLine,Map<?,?>>();
        if (document.get("pos") instanceof List<?> pos) {
            for (Object value : pos) {
                if (!(value instanceof Map<?,?> po) || !(po.get("lines") instanceof List<?> lines)) continue;
                for (Object row : lines) {
                    if (row instanceof Map<?,?> line) {
                        result.put(new SourceLine(Objects.toString(po.get("number"),""),Objects.toString(line.get("key"),"")),line);
                    }
                }
            }
        }
        return result;
    }

    /** 自主订单预览以订单规格为来源；套装配套由自主订单服务端从快照读取。 */
    public record SelfOrderLine(Long styleId,String lineKey,String label,int quantity,boolean set,
                                List<StyleBomController.Selection> selections) {}

    /** 只读试算。某一规格缺 BOM、配套或规则时返回该行缺项，其他规格继续计算。 */
    public List<Map<String,Object>> previewSelfOrder(List<SelfOrderLine> lines) {
        var purchaseUnits = new HashMap<String,List<Map<String,Object>>>();
        var releasedVersions = new HashMap<Long,Optional<Long>>();
        var result = new ArrayList<Map<String,Object>>();
        for (var line : lines) {
            var item = new LinkedHashMap<String,Object>();
            item.put("lineKey",line.lineKey());
            item.put("label",line.label());
            item.put("quantity",line.quantity());
            item.put("unit",line.set() ? "套" : "件");
            if (line.selections().isEmpty()) {
                item.put("issue","订单规格快照不完整，请核对款式色码或套装配套");
            } else {
                var bomId = releasedVersions.computeIfAbsent(line.styleId(),boms::latestReleasedBom);
                if (bomId.isEmpty()) {
                    item.put("issue","缺少已审核 BOM");
                } else {
                    try {
                        item.putAll(boms.previewFromOrderSnapshot(bomId.get(),line.styleId(),line.quantity(),line.set(),line.selections()));
                        if (item.get("details") instanceof List<?> details) {
                            for (Object detail : details) {
                                @SuppressWarnings("unchecked")
                                var material = (Map<String,Object>) detail;
                                addPurchaseUnits(material,purchaseUnits);
                            }
                        }
                    } catch (ServiceException e) {
                        item.put("issue",e.getMessage());
                    }
                }
            }
            result.add(item);
        }
        return result;
    }

    private void addPurchaseUnits(Map<String,Object> material, Map<String,List<Map<String,Object>>> purchaseUnits) {
        // 采购单位按物料配置；浮动换算不预估采购件数。
        String materialId=Objects.toString(material.get("materialId"),"");
        var units=purchaseUnits.computeIfAbsent(materialId, ignored -> jdbc.queryForList("""
            SELECT a.unit_id::text AS "unitId",u.unit_name AS "unitName",u.decimal_places AS "unitPlaces",a.conversion_mode AS mode,
                   trim_scale(a.inventory_factor)::text AS "inventoryFactor"
            FROM inv_material_aux_unit a JOIN base_unit u ON u.unit_id=a.unit_id
            WHERE a.material_id=? AND a.purchase_enabled=true AND u.status='0' AND u.del_flag='0'
            ORDER BY u.sort_order,u.unit_id
            """,Long.valueOf(materialId)));
        var suggestions=new ArrayList<Map<String,Object>>();
        for (var unit : units) {
            var suggestion=new LinkedHashMap<>(unit);
            Object factor=unit.get("inventoryFactor");
            if ("FIXED".equals(unit.get("mode")) && factor!=null && new BigDecimal(factor.toString()).signum()>0) {
                var inventoryQty=new BigDecimal(material.get("quantity").toString());
                var unitFactor=new BigDecimal(factor.toString());
                // 换算值只作采购参考，保留精度且不按包装取整。
                var converted=inventoryQty.divide(unitFactor,8,RoundingMode.HALF_UP);
                suggestion.put("quantity",converted.stripTrailingZeros().toPlainString());
                suggestion.put("approximate",converted.multiply(unitFactor).compareTo(inventoryQty)!=0);
            } else suggestion.put("quantity",null);
            suggestions.add(suggestion);
        }
        material.put("purchaseUnits",suggestions);
    }
}
