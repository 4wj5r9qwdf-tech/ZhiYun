/*
 * 文件版本：1.0.0
 * 文件用途：生产执行的收货验收、库存分配及领退流水。
 * 功能目的：按仓库、真实收货单号、批次、物料来源与工段范围核对实物。
 * 设计思路：收货合格量先分配到指定规格；授权库管按任务明确发退料。
 * 实现方法：投产行锁保护任务范围；收货行锁保护跨计划分配。
 * 关键约束：预计到料绝不作实物账，已用量保留；批次冲销需要释放其全部分配。
 * 依赖与引用：ProductionTaskService；ProductionPlanMaterialService；生产流程规划 §3.6。
 * 初始开发人员：JY
 * 当前责任人：JY
 * 初始开发时间：2026-12-21
 * 最近修改时间：2026-12-21
 * 最近修改人员：JY（Codex 辅助）
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261221-生产任务执行
 * 最近测试时间：待验证
 * 测试人员：待确认（Codex 自动化验证）
 * 测试状态：SQL 隔离升级通过，Java 流程以隔离运行结果为准。
 * 测试范围与记录位置：ProductionTaskTest；tests/integration/order-adjustment-upgrade.sh。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.web.service.ProductionPlanMaterialService.ExecutionNeed;
import org.dromara.web.service.SelfOrderProductionSource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

import static org.dromara.web.controller.ProductionTaskController.Allocation;
import static org.dromara.web.controller.ProductionTaskController.Receipt;
import static org.dromara.web.controller.ProductionTaskService.*;

@Component
@RequiredArgsConstructor
class ProductionTaskMaterials {
    private final JdbcTemplate jdbc;
    private static final String FREE = "a.quantity-a.issued_quantity-a.released_quantity";
    private static final String MATCH = """
        a.plan_id=? AND a.po_number=? AND a.delivery_index IS NOT DISTINCT FROM ? AND a.stage_key=?
            AND a.line_key=? AND r.material_key=? AND r.supply=? AND a.bom_basis=? AND r.voided_at IS NULL
        """;
    private static final String WAREHOUSE = "w.del_flag='0' AND w.status='0' AND (? OR w.manager_user_id=?)";
    private static final String RECEIPT_SOURCE = """
        (p.self_order_id IS NULL OR EXISTS (
            SELECT 1 FROM biz_self_order o WHERE o.id=p.self_order_id AND (o.created_by=? OR ?)))
        """;

    Integer capacity(long planId,Scope scope,int limit,List<ExecutionNeed> needed) {
        if (needed==null) return null;
        var difference=jdbc.queryForObject("""
            SELECT COALESCE(sum(quantity),0)::int FROM biz_production_task WHERE plan_id=? AND
                COALESCE(po_number,'')=? AND delivery_index IS NOT DISTINCT FROM ? AND stage_key=? AND line_key=?
                AND status='issued' AND NOT material_issued
            """,Integer.class,planId,scope.po(),scope.delivery(),scope.stage(),scope.line());
        int reserved=needed.isEmpty()?0:difference;
        for (var item : needed) limit=Math.min(limit,remainingUnits(balance(planId,scope,item),item.perUnit(),reserved));
        return limit;
    }

    static int remainingUnits(BigDecimal quantity,BigDecimal perUnit,int reserved) {
        var available=quantity.divide(perUnit,0,RoundingMode.DOWN).subtract(BigDecimal.valueOf(reserved));
        return available.max(BigDecimal.ZERO).min(BigDecimal.valueOf(Integer.MAX_VALUE)).intValueExact();
    }

    List<Map<String,Object>> optionNeeds(long planId,Scope scope,List<ExecutionNeed> required) {
        if (required==null) return null;
        return required.stream().map(item -> Map.<String,Object>of("materialKey",item.materialKey(),"label",item.label(),"supply",item.supply(),
            "perUnit",item.perUnit(),"allocatedQuantity",balance(planId,scope,item))).toList();
    }

    private BigDecimal balance(long planId,Scope scope,ExecutionNeed item) {
        return jdbc.queryForObject("SELECT COALESCE(sum("+FREE+"),0) FROM biz_production_material_allocation a"
            +" JOIN biz_production_material_receipt r ON r.id=a.receipt_id JOIN inv_warehouse w ON w.warehouse_id=r.warehouse_id"
            +" WHERE w.del_flag='0' AND w.status='0' AND "+MATCH,BigDecimal.class,args(planId,scope,item));
    }

    Map<String,Object> read(long planId,Long customerOrderId) {
        // 采购批次可共享库存余额，自主订单原收货单号、批号和备注仍按原单访问范围显示。
        var access = StpUtil.hasPermission(SelfOrderProductionSource.LIST_PERMISSION)
            ? SelfOrderProductionSource.access() : new SelfOrderProductionSource.Access(null,false);
        var receipts=jdbc.queryForList("""
            SELECT r.id::text AS id,r.warehouse_id::text AS "warehouseId",r.receipt_no AS "receiptNo",r.batch_no AS "batchNo",
                r.material_key AS "materialKey",r.supply,r.received_quantity AS "receivedQuantity",
                r.qualified_quantity AS "qualifiedQuantity",r.remark,r.voided_at AS "voidedAt",
                r.qualified_quantity-COALESCE((SELECT sum(a.quantity-a.released_quantity)
                    FROM biz_production_material_allocation a WHERE a.receipt_id=r.id),0) AS "availableQuantity"
            FROM biz_production_material_receipt r JOIN inv_warehouse w ON w.warehouse_id=r.warehouse_id
            JOIN biz_production_plan p ON p.id=r.plan_id
            WHERE (r.plan_id=? OR r.supply='purchase' OR p.order_id=?) AND
            """+WAREHOUSE+" AND "+RECEIPT_SOURCE+" ORDER BY r.id DESC",planId,customerOrderId,
            LoginHelper.isSuperAdmin(),LoginHelper.getUserId(),access.userId(),access.all());
        var allocations=jdbc.queryForList("""
            SELECT a.id::text AS id,a.receipt_id::text AS "receiptId",a.po_number AS "poNumber",
                a.delivery_index AS "deliveryIndex",a.stage_key AS "stageKey",a.line_key AS "lineKey",
                a.quantity,a.issued_quantity AS "issuedQuantity",a.released_quantity AS "releasedQuantity",
                a.released_at AS "releasedAt",r.material_key AS "materialKey",r.supply
            FROM biz_production_material_allocation a JOIN biz_production_material_receipt r ON r.id=a.receipt_id
            JOIN inv_warehouse w ON w.warehouse_id=r.warehouse_id WHERE a.plan_id=? AND
            """+WAREHOUSE+" ORDER BY a.id DESC",planId,LoginHelper.isSuperAdmin(),LoginHelper.getUserId());
        var warehouses=jdbc.queryForList("SELECT w.warehouse_id::text AS value,w.warehouse_name AS label FROM inv_warehouse w WHERE "
            +WAREHOUSE+" ORDER BY w.warehouse_name",LoginHelper.isSuperAdmin(),LoginHelper.getUserId());
        return Map.of("receipts",receipts,"allocations",allocations,"warehouses",warehouses);
    }

    long receive(Receipt input) {
        requireWarehouse(input.warehouseId());
        String receipt=limited(input.receiptNo(),100,"收货单号",true);
        String batch=limited(input.batchNo(),100,"实物批号",true);
        String remark=limited(input.remark(),500,"收货及验收说明",true);
        BigDecimal received=decimal(input.receivedQuantity(),false);
        BigDecimal qualified=decimal(input.qualifiedQuantity(),true);
        if (qualified.compareTo(received)>0) throw new ServiceException("合格数量不得超过实收数量");
        try {
            return jdbc.queryForObject("""
                INSERT INTO biz_production_material_receipt(plan_id,warehouse_id,receipt_no,batch_no,material_key,supply,
                    received_quantity,qualified_quantity,remark,created_by)
                VALUES (?,?,?,?,?,?,?,?,?,?) RETURNING id
                """,Long.class,input.planId(),input.warehouseId(),receipt,batch,input.materialKey(),input.supply(),
                received,qualified,remark,LoginHelper.getUserId());
        } catch (DuplicateKeyException exception) {
            throw new ServiceException("该仓库的收货单、批号及物料来源已登记");
        }
    }

    long allocate(Allocation input,Plan plan,List<ExecutionNeed> needs) {
        var receipt=receipt(input.receiptId()==null?0L:input.receiptId(),true);
        // 数据库主键不能绕过来源授权。获取收货批次锁后，先验原单权限，再读取余额或写入分配。
        Long selfOrderId=id(receipt,"self_order_id");
        if (selfOrderId!=null) {
            if (!StpUtil.hasPermission(SelfOrderProductionSource.LIST_PERMISSION)) {
                throw new ServiceException("实物收货批次不存在或不可访问");
            }
            SelfOrderProductionSource.requireAccess(jdbc,selfOrderId);
        }
        if (receipt.get("voided_at")!=null) throw new ServiceException("实物收货批次已冲销");
        // 客供实物保留货权，仅允许同一客户订单内部调配，不能用其他订单的客供充账。
        if ("customer".equals(receipt.get("supply")) && !Objects.equals(plan.orderId(),id(receipt,"order_id"))) {
            throw new ServiceException("客供实物只能在所属客户订单内分配");
        }
        var match=needs==null?Optional.<ExecutionNeed>empty():needs.stream()
            .filter(need -> need.materialKey().equals(receipt.get("material_key")) && need.supply().equals(receipt.get("supply"))).findFirst();
        var need=match.orElseThrow(() -> new ServiceException("该实物批次物料或供料来源与目标范围 BOM 不符"));
        BigDecimal amount=decimal(input.quantity(),false);
        var already=jdbc.queryForObject("""
            SELECT COALESCE(sum(quantity-released_quantity),0) FROM biz_production_material_allocation WHERE receipt_id=?
            """,BigDecimal.class,input.receiptId());
        if (amount.add(already).compareTo((BigDecimal)receipt.get("qualified_quantity"))>0) {
            throw new ServiceException("分配数量超过当前实物批次未分配的合格量");
        }
        return jdbc.queryForObject("""
            INSERT INTO biz_production_material_allocation(plan_id,receipt_id,po_number,delivery_index,stage_key,
                line_key,bom_basis,quantity,created_by) VALUES (?,?,?,?,?,?,?,?,?) RETURNING id
            """,Long.class,plan.id(),input.receiptId(),clean(input.poNumber()),input.deliveryIndex(),input.stageKey(),input.lineKey(),
            need.bomBasis(),amount,LoginHelper.getUserId());
    }

    long allocationPlan(long allocationId) {
        return one(jdbc.queryForList("SELECT plan_id FROM biz_production_material_allocation WHERE id=?",Long.class,allocationId),"物料分配不存在");
    }

    long receiptPlan(long receiptId) {
        return one(jdbc.queryForList("SELECT plan_id FROM biz_production_material_receipt WHERE id=?",Long.class,receiptId),"实物收货批次不存在");
    }

    void release(long allocationId,String reason) {
        String explanation=limited(reason,500,"释放原因",true);
        var allocation=one(jdbc.queryForList("SELECT a.* FROM biz_production_material_allocation a WHERE id=?",
            allocationId),"物料分配不存在");
        // 与其他计划重新分配同一收货批次串行化。
        receipt(id(allocation,"receipt_id"),true);
        long planId=id(allocation,"plan_id");
        var scope=new Scope(text(allocation,"po_number"),(Integer)allocation.get("delivery_index"),text(allocation,"stage_key"),text(allocation,"line_key"));
        var reserved=jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM biz_production_task WHERE plan_id=? AND COALESCE(po_number,'')=?
                AND delivery_index IS NOT DISTINCT FROM ? AND stage_key=? AND line_key=? AND status='issued' AND NOT material_issued)
            """,Boolean.class,planId,scope.po(),scope.delivery(),scope.stage(),scope.line());
        if (Boolean.TRUE.equals(reserved)) throw new ServiceException("该范围仍有待领任务，请先发料或取消未开工任务");
        int changed=jdbc.update("""
            UPDATE biz_production_material_allocation SET released_quantity=quantity-issued_quantity,
                release_reason=?,released_by=?,released_at=now() WHERE id=? AND quantity-issued_quantity>released_quantity
            """,explanation,LoginHelper.getUserId(),allocationId);
        if (changed!=1) throw new ServiceException("该分配没有可释放的未领数量");
    }

    void voidReceipt(long id,String reason) {
        String explanation=limited(reason,500,"冲销原因",true);
        var current=receipt(id,true);
        if (current.get("voided_at")!=null || Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM biz_production_material_allocation WHERE receipt_id=? AND quantity>released_quantity)
            """,Boolean.class,id))) throw new ServiceException("该批次已冲销或仍有有效分配和领料");
        jdbc.update("""
            UPDATE biz_production_material_receipt SET voided_by=?,voided_at=now(),void_reason=? WHERE id=?
            """,LoginHelper.getUserId(),explanation,id);
    }

    void issue(long planId,Scope scope,Map<String,Object> snapshot,int quantity,long eventId) {
        for (var row : maps(snapshot.get("materials"))) {
            var item=JsonUtils.parseObject(JsonUtils.toJsonString(row),ExecutionNeed.class);
            BigDecimal remaining=item.perUnit().multiply(BigDecimal.valueOf(quantity));
            // 同一投产的分配已串行化。普通库管只可在本人管理的仓库办理发料。
            var rows=jdbc.queryForList("SELECT a.id,("+FREE+") AS free FROM biz_production_material_allocation a "
                +" JOIN biz_production_material_receipt r ON r.id=a.receipt_id JOIN inv_warehouse w ON w.warehouse_id=r.warehouse_id "
                +" WHERE "+MATCH+" AND "+WAREHOUSE+" AND "+FREE+">0 ORDER BY r.created_at,a.id",
                append(args(planId,scope,item),LoginHelper.isSuperAdmin(),LoginHelper.getUserId()));
            for (var stock : rows) {
                if (remaining.signum()==0) break;
                BigDecimal take=remaining.min((BigDecimal)stock.get("free"));
                movement(eventId,id(stock,"id"),take);
                remaining=remaining.subtract(take);
            }
            if (remaining.signum()>0) throw new ServiceException(item.label()+"在当前可办理仓库的有效分配不足，未保存本次发料");
        }
    }

    void returnMaterial(long taskId,long eventId) {
        var rows=jdbc.queryForList("""
            SELECT m.allocation_id AS id,r.warehouse_id,sum(m.quantity) AS quantity
            FROM biz_production_material_movement m JOIN biz_production_task_event e ON e.id=m.event_id
            JOIN biz_production_material_allocation a ON a.id=m.allocation_id
            JOIN biz_production_material_receipt r ON r.id=a.receipt_id
            WHERE e.task_id=? GROUP BY m.allocation_id,r.warehouse_id HAVING sum(m.quantity)>0 ORDER BY m.allocation_id
            """,taskId);
        if (rows.isEmpty()) throw new ServiceException("未查询到可退回的实际领料");
        for (var row : rows) {
            requireWarehouse(id(row,"warehouse_id"));
            movement(eventId,id(row,"id"),((BigDecimal)row.get("quantity")).negate());
        }
    }

    private void movement(long eventId,long allocationId,BigDecimal amount) {
        jdbc.update("UPDATE biz_production_material_allocation SET issued_quantity=issued_quantity+? WHERE id=?",amount,allocationId);
        jdbc.update("INSERT INTO biz_production_material_movement(event_id,allocation_id,quantity) VALUES (?,?,?)",
            eventId,allocationId,amount);
    }

    private Map<String,Object> receipt(long id,boolean lock) {
        var receipt=one(jdbc.queryForList("""
            SELECT r.*,p.order_id,p.self_order_id FROM biz_production_material_receipt r JOIN biz_production_plan p ON p.id=r.plan_id
            WHERE r.id=?
            """+(lock?" FOR UPDATE OF r":""),id),"实物收货批次不存在");
        requireWarehouse(id(receipt,"warehouse_id"));
        return receipt;
    }

    private void requireWarehouse(Long id) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM inv_warehouse w WHERE w.warehouse_id=? AND "
            +WAREHOUSE+")",Boolean.class,id,LoginHelper.isSuperAdmin(),LoginHelper.getUserId()))) {
            throw new ServiceException("仓库未启用或不在当前库管管理范围");
        }
    }

    private static Object[] args(long planId,Scope scope,ExecutionNeed item) {
        return new Object[]{planId,scope.po(),scope.delivery(),scope.stage(),scope.line(),item.materialKey(),item.supply(),item.bomBasis()};
    }

    private static Object[] append(Object[] current,Object... tail) {
        var all=new ArrayList<>(Arrays.asList(current));
        all.addAll(Arrays.asList(tail));
        return all.toArray();
    }

    private static BigDecimal decimal(BigDecimal value,boolean allowZero) {
        if (value==null || value.signum()<0 || !allowZero && value.signum()==0 || value.stripTrailingZeros().scale()>6
            || value.compareTo(new BigDecimal("1000000000000"))>0) {
            throw new ServiceException("请填写有效的库存单位数量，最多支持 6 位小数");
        }
        return value;
    }
}
