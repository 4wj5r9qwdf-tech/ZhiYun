/*
 * 文件版本：1.2.0
 * 文件用途：按预计供料量计算生产计划的整数投产建议。
 * 功能目的：按 PO 优先顺序或订单配比试算可投产量，并说明供料限制。
 * 设计思路：共用库存单位的物料余额按来源分开核对，纯客供和纯自采先满足，剩余覆盖混合需求。
 * 实现方法：使用已审核 BOM 的单位用量和十进制运算，按数量单调性查找可行规模。
 * 关键约束：预计量用于评估和正式计划校验，仓库实际库存占用另由库存业务负责。
 * 依赖与引用：ProductionPlanMaterialService.java；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员：待确认
 * 初始开发时间：2026-12-12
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
 * 文件用途：按预计供料量计算生产计划的整数投产建议。
 * 文件版本：1.2.0
 * 功能目的：按 PO 优先顺序或订单配比试算可投产量，并说明供料限制。
 * 设计思路：共用库存单位的物料余额按来源分开核对，纯客供和纯自采先满足，剩余覆盖混合需求。
 * 实现方法：使用已审核 BOM 的单位用量和十进制运算，按数量单调性查找可行规模。
 * 关键约束：预计量用于评估和正式计划校验，仓库实际库存占用另由库存业务负责。
 * 依赖与引用：ProductionPlanMaterialService.java；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员、当前责任人、最近修改人员：待确认
 * 初始开发时间、最近修改时间：2026-12-12
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261212-按 PO 隔离计划备料额度，显式选择共用。验证见生产计划任务文档。
 * 最近测试时间、测试人员及结果：见任务文档。
 */
package org.dromara.web.service;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.web.controller.ProductionPlanController.SourceKey;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.IntPredicate;

public final class ProductionPlanCapacity {
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    // 统一比例保留九位小数；结果逐行向下取整，配比受整件约束时保留余料给人工调整。
    private static final int RATIO_SCALE = 1_000_000_000;
    private static final String CUSTOMER = "customer";
    private static final String PURCHASE = "purchase";
    private static final String MIXED = "mixed";

    private ProductionPlanCapacity() {}

    /** 空数量表示未核实；明确填零表示已确认没有该来源的预计可用量。 */
    // 需求单可保存未拆分客供/自采的混合备料量，仅用于覆盖混合需求。
    public record Supply(String key, String customer, String purchase, String mixed) {
        public Supply(String key,String customer,String purchase) { this(key,customer,purchase,null); }
    }
    public record Requirement(String key, String supply, BigDecimal perPiece) {}
    public record Line(SourceKey target, String lineKey, String label, int targetQuantity, List<Requirement> materials) {}
    public record Suggestion(SourceKey target, String lineKey, String label, int targetQuantity, int production) {}
    public record Shortage(String key, String customer, String purchase, String mixed, boolean unverified) {}
    public record Result(List<Suggestion> lines, List<Shortage> shortages) {}

    /** 保存草稿也复核录入范围，防止重复物料口径或异常精度进入计划快照。 */
    public static List<Supply> validateSupplies(List<Supply> input) {
        if (input == null) return List.of();
        var keys = new HashSet<String>();
        for (var row : input) {
            if (row == null || row.key()==null || !row.key().matches("[0-9]{1,19}:[0-9]{0,19}:[0-9]{0,19}:[0-9]{1,19}")
                || !keys.add(row.key())) {
                throw new ServiceException("预计供料存在无效或重复的物料明细");
            }
            validateQuantity(row.customer());
            validateQuantity(row.purchase());
            validateQuantity(row.mixed());
        }
        return List.copyOf(input);
    }

    /** 审核前按最新正算结果校核，可用量必须覆盖保存的投产量和各供料来源。 */
    public static void validateProduction(List<ProductionPlanMaterialService.Row> rows,
                                          List<ProductionPlanMaterialService.Arrangement> arrangements,List<Supply> input) {
        var demand = new LinkedHashMap<String,Amounts>();
        for (var row : rows) {
            // 正算的需求已包含套装、色码、用量系数和实际投产数，此处只合并来源。
            for (var need : row.needs()) add(demand,row.key(),need.supply(),new BigDecimal(need.quantity()));
        }
        var available=index(input);
        requireCovered(rows,demand,available,"的预计可用料不足或待核实，请核对投产数量");

        var assigned = new LinkedHashMap<String,Amounts>();
        for (var row : arrangements) {
            for (var batch : row.batches()==null?List.<ProductionPlanMaterialService.Batch>of():row.batches()) {
                // 到料核对已校验来源和时间。这里只核算实际分给 PO 的量，允许本批有未分配余料。
                if (batch.date()==null || batch.supply()==null || batch.quantity()==null || batch.allocations()==null) continue;
                var allocated=batch.allocations().stream().map(ProductionPlanMaterialService.Allocation::quantity)
                    .filter(Objects::nonNull).reduce(ZERO,BigDecimal::add);
                add(assigned,row.key(),batch.supply(),allocated);
            }
        }
        // 混合需求虽然可用两侧料，审核时仍须保证到料安排使用的客供和自采各自有数量依据。
        requireCovered(rows,assigned,available,"的到料分配超过该供料来源的预计可用量，请核对客供和自采");
    }

    private static void requireCovered(List<ProductionPlanMaterialService.Row> rows,Map<String,Amounts> demand,
                                       Map<String,Available> available,String problem) {
        var gaps=shortages(demand,available);
        if (gaps.isEmpty()) return;
        String key=gaps.getFirst().key();
        var material=rows.stream().filter(row -> row.key().equals(key)).findFirst().orElseThrow();
        throw new ServiceException(material.material()+problem);
    }

    public static Result suggest(List<Line> requested, List<Supply> input, String strategy, List<SourceKey> priority) {
        return suggestWithBalances(requested,index(validateSupplies(input)),strategy,priority);
    }

    /** 已按 PO 或共享范围分配的内部物料键不对外开放，由需求试算构建。 */
    static Result suggestDemand(List<Line> requested,Map<String,Supply> input,String strategy) {
        var available=new HashMap<String,Available>();
        input.forEach((key,row)->available.put(key,available(row)));
        return suggestWithBalances(requested,available,strategy,List.of());
    }

    private static Result suggestWithBalances(List<Line> requested,Map<String,Available> available,
                                               String strategy,List<SourceKey> priority) {
        var lines = orderLines(requested,strategy,priority);
        var needs = new LinkedHashMap<String,Amounts>();
        // 缺口按经办人给出的原目标计算，应用减量之前仍能看出限制哪一种料。
        for (var line : lines) accumulate(needs,line,line.targetQuantity());
        int[] feasible = "ratio".equals(strategy) ? byRatio(lines,available) : byPriority(lines,available);
        var suggestions = new ArrayList<Suggestion>();
        for (int i=0;i<lines.size();i++) {
            var line = lines.get(i);
            suggestions.add(new Suggestion(line.target(),line.lineKey(),line.label(),line.targetQuantity(),feasible[i]));
        }
        return new Result(List.copyOf(suggestions),shortages(needs,available));
    }

    private static List<Line> orderLines(List<Line> lines,String strategy,List<SourceKey> priority) {
        if (!"priority".equals(strategy) && !"ratio".equals(strategy)) throw new ServiceException("请选择反算分配方式");
        if (!"priority".equals(strategy) || priority==null || priority.isEmpty()) return lines;
        var rank = new HashMap<SourceKey,Integer>();
        var targets = new HashSet<>(lines.stream().map(Line::target).toList());
        for (var target : priority) {
            if (!targets.contains(target) || rank.putIfAbsent(target,rank.size())!=null) {
                throw new ServiceException("反算优先顺序含重复或不在本单的 PO／交付批次");
            }
        }
        // 保留同一 PO／批次内原色码顺序；未指定优先级的来源跟在显式选择之后。
        return lines.stream().sorted(Comparator.comparingInt(line -> rank.getOrDefault(line.target(),rank.size()))).toList();
    }

    private static int[] byPriority(List<Line> lines,Map<String,Available> available) {
        var chosen = new int[lines.size()];
        var used = new HashMap<String,Amounts>();
        for (int i=0;i<lines.size();i++) {
            var line = lines.get(i);
            // 每次只检查当前行涉及的物料，前序已选用量仍占用同一份余额。
            var lineNeeds = new HashMap<String,Amounts>();
            accumulate(lineNeeds,line,1);
            chosen[i] = maximum(line.targetQuantity(),quantity -> lineNeeds.entrySet().stream().allMatch(entry -> {
                var total = used.getOrDefault(entry.getKey(),Amounts.NONE).plus(entry.getValue().times(quantity));
                return shortage(entry.getKey(),total,available.get(entry.getKey()))==null;
            }));
            accumulate(used,line,chosen[i]);
        }
        return chosen;
    }

    private static int[] byRatio(List<Line> lines,Map<String,Available> available) {
        int ratio = maximum(RATIO_SCALE,value -> {
            var trial = new HashMap<String,Amounts>();
            for (var line : lines) accumulate(trial,line,scale(line.targetQuantity(),value));
            return trial.entrySet().stream().allMatch(entry -> shortage(entry.getKey(),entry.getValue(),
                available.get(entry.getKey()))==null);
        });
        return lines.stream().mapToInt(line -> scale(line.targetQuantity(),ratio)).toArray();
    }

    private static int scale(int target,int ratio) {
        // 两个整数先提升为 long，避免乘法溢出；非负数量的整数除法即向下取整。
        return (int)((long)target*ratio/RATIO_SCALE);
    }

    private static int maximum(int upper,IntPredicate feasible) {
        int low=0,high=upper;
        while (low<high) {
            // 取上中点；当区间只剩两个量时仍能推进，零件始终可行。
            int middle=low+(high-low+1)/2;
            if (feasible.test(middle)) low=middle;
            else high=middle-1;
        }
        return low;
    }

    private static void accumulate(Map<String,Amounts> demand,Line line,int quantity) {
        if (quantity==0) return;
        for (var item : line.materials()) {
            add(demand,item.key(),item.supply(),item.perPiece().multiply(BigDecimal.valueOf(quantity)));
        }
    }

    private static void add(Map<String,Amounts> demand,String key,String supply,BigDecimal quantity) {
        var amount = switch (supply) {
            case CUSTOMER -> new Amounts(quantity,ZERO,ZERO);
            case PURCHASE -> new Amounts(ZERO,quantity,ZERO);
            case MIXED -> new Amounts(ZERO,ZERO,quantity);
            default -> throw new IllegalStateException("未知供料类别");
        };
        demand.merge(key,amount,Amounts::plus);
    }

    private static List<Shortage> shortages(Map<String,Amounts> demand,Map<String,Available> available) {
        return demand.entrySet().stream()
            .map(entry -> shortage(entry.getKey(),entry.getValue(),available.get(entry.getKey())))
            .filter(Objects::nonNull).toList();
    }

    private static Shortage shortage(String key,Amounts demand,Available supply) {
        BigDecimal customer = supply==null?null:supply.customer();
        BigDecimal purchase = supply==null?null:supply.purchase();
        // 先保留专用需求；任一来源短缺不能用另一种来源补，只有混合需求能用两边的余量。
        BigDecimal customerBalance = Objects.requireNonNullElse(customer,ZERO).subtract(demand.customer());
        BigDecimal purchaseBalance = Objects.requireNonNullElse(purchase,ZERO).subtract(demand.purchase());
        BigDecimal customerGap = customerBalance.negate().max(ZERO);
        BigDecimal purchaseGap = purchaseBalance.negate().max(ZERO);
        BigDecimal mixedAvailable = supply==null?ZERO:Objects.requireNonNullElse(supply.mixed(),ZERO);
        BigDecimal mixedGap = demand.mixed().subtract(customerBalance.max(ZERO)).subtract(purchaseBalance.max(ZERO))
            .subtract(mixedAvailable).max(ZERO);
        if (customerGap.signum()==0 && purchaseGap.signum()==0 && mixedGap.signum()==0) return null;
        // 未核实的来源只标在它能覆盖的缺口，避免客供缺料被无关的自采空值掩盖。
        boolean unverified = customer==null && customerGap.signum()>0 || purchase==null && purchaseGap.signum()>0
            || mixedGap.signum()>0 && (customer==null || purchase==null);
        return new Shortage(key,decimal(customerGap),decimal(purchaseGap),decimal(mixedGap),unverified);
    }

    private static Map<String,Available> index(List<Supply> supplies) {
        var result = new HashMap<String,Available>();
        // 十进制字符串原样保存，计算入口只转换一次，避免浏览器浮点截断高精度用量。
        for (var row : supplies) result.put(row.key(),available(row));
        return result;
    }

    private static Available available(Supply row) {
        return new Available(parseQuantity(row.customer()),parseQuantity(row.purchase()),parseQuantity(row.mixed()));
    }

    private static void validateQuantity(String value) {
        if (value!=null && !value.matches("[0-9]{1,30}(\\.[0-9]{1,20})?")) {
            throw new ServiceException("预计供料须为非负数量，整数最多 30 位，小数最多 20 位");
        }
    }

    private static BigDecimal parseQuantity(String value) { return value==null?null:new BigDecimal(value); }
    private static String decimal(BigDecimal value) { return value.stripTrailingZeros().toPlainString(); }
    private record Available(BigDecimal customer,BigDecimal purchase,BigDecimal mixed) {}

    private record Amounts(BigDecimal customer,BigDecimal purchase,BigDecimal mixed) {
        private static final Amounts NONE = new Amounts(ZERO,ZERO,ZERO);
        Amounts plus(Amounts other) {
            return new Amounts(customer.add(other.customer),purchase.add(other.purchase),mixed.add(other.mixed));
        }
        Amounts times(int quantity) {
            var count = BigDecimal.valueOf(quantity);
            return new Amounts(customer.multiply(count),purchase.multiply(count),mixed.multiply(count));
        }
    }
}
