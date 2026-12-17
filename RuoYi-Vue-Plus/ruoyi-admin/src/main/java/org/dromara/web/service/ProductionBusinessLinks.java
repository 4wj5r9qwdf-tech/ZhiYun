/*
 * 文件版本：1.0.0
 * 文件用途：生产业务关联的定义、档案识别、完整性检查与整体保存。
 * 功能目的：按工序内部标识识别企业自定义的业务动作，给工艺版本提供可追溯的业务含义。
 * 设计思路：企业选择工序，所属工段随档案带出。两个入口共用同一张关联表。
 * 实现方法：先锁关联修订，再锁工序与工段。统一维护只更新有变化的动作，单条维护仅修改目标工序。
 * 关键约束：对象标识、业务状态和授权结果以服务端为准，变更不得越过现有业务契约。
 * 依赖与引用：sql/生产业务关联设置_20261215.sql、ProductionCatalogController、StyleProcessPlanController。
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
 * 文件用途：生产业务关联的定义、档案识别、完整性检查与整体保存。
 * 功能目的：按工序内部标识识别企业自定义的业务动作，给工艺版本提供可追溯的业务含义。
 * 设计思路：企业选择工序，所属工段随档案带出。两个入口共用同一张关联表。
 * 实现方法：先锁关联修订，再锁工序与工段。统一维护只更新有变化的动作，单条维护仅修改目标工序。
 * 依赖与引用：sql/生产业务关联设置_20261215.sql、ProductionCatalogController、StyleProcessPlanController。
 * 维护责任 JY，Codex 辅助，2026-12-15。验证见生产业务关联设置功能任务。
 */
package org.dromara.web.service;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.system.controller.system.BusinessAudit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@RequiredArgsConstructor
public class ProductionBusinessLinks {
    private final JdbcTemplate jdbc;

    public record Action(String key, String name, String usage) {}
    public record Choice(String id, String code, String name, String stageId, String stageName, String mnemonicCode) {}
    public record Selection(List<String> ids, String defaultId) {}
    public record Settings(int revision, Map<String,Selection> operations) {}
    public record View(List<Action> actions, List<Choice> operations, Settings settings) {}

    // 业务键与企业的档案编号、名称、排序及历史排期标识均无关。两种打码使用不同的业务单据。
    static final List<Action> ACTIONS = List.of(
        new Action("relax","松布","松布登记"),
        new Action("spread","拉布","拉布记录"),
        new Action("cut","实裁","实裁单"),
        new Action("inspect_pieces","裁片检验","裁片检验记录"),
        new Action("label_pieces","裁片打码","打码单"),
        new Action("bundle","分包","分包报工"),
        new Action("hang","上吊挂","吊挂上线"),
        new Action("offload","吊挂下线","缝制完成"),
        new Action("count_label","点数打码","点数打码单"),
        new Action("inspect_garment","成衣检验","成品检验记录"),
        new Action("pack","包装","包装记录"));

    /** 参数读取持有共享锁，写入持有排他锁，保证修订号与关联内容一致。 */
    private static int revision(JdbcTemplate jdbc, boolean write) {
        return jdbc.queryForObject("SELECT revision FROM biz_production_link_revision WHERE singleton" +
            (write ? " FOR UPDATE" : " FOR SHARE"), Integer.class);
    }

    /** 工序维护可选动作与参数页完全一致，档案页无须读取整套参数。 */
    public static List<Action> actions() { return ACTIONS; }

    public static String actionName(String key) {
        return ACTIONS.stream().filter(a -> a.key().equals(key)).findFirst().map(Action::name).orElse("");
    }

    @Transactional
    public View read() {
        return view(revision(jdbc, false), false);
    }

    private View view(int revision, boolean lock) {
        // 工段仅取自档案。新关联必须同时启用工序和所属工段，不限定工段名称或业务类型。
        String sql = """
            SELECT o.id,o.code,o.name,o.stage_id,s.name,o.mnemonic_code
              FROM biz_production_operation o JOIN biz_production_stage s ON s.id=o.stage_id
             WHERE o.status='0' AND s.status='0'
             ORDER BY s.sort_order,s.code,o.sort_order,o.code,o.id
            """;
        var operations = jdbc.query(sql + (lock ? " FOR SHARE OF o,s" : ""),
            (rs,i) -> new Choice(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getString(5),rs.getString(6)));
        var selections = new LinkedHashMap<String,Selection>();
        ACTIONS.forEach(action -> selections.put(action.key(), new Selection(new ArrayList<>(), "")));
        jdbc.query("SELECT action_key,operation_id,is_default FROM biz_production_operation_link ORDER BY operation_id", rs -> {
            String key = rs.getString(1), id = rs.getString(2);
            var selection = selections.get(key);
            selection.ids().add(id);
            if (rs.getBoolean(3)) selections.put(key, new Selection(selection.ids(), id));
        });
        return new View(ACTIONS, operations, new Settings(revision,selections));
    }

    /** 完整提交，显式空值表示解除。缺项或版本不一致时不能用旧页面覆盖新配置。 */
    @Transactional
    public View save(Settings input, long actor) {
        int current = revision(jdbc, true);
        if (input.revision() != current) throw new ServiceException("生产业务关联已被修改，请重新读取后核对");
        var before = view(current, true);
        validate(input, before);
        // 先移除变更过的动作，再写入新选择，允许在一次提交中交换两道工序。其余行原样保留。
        var changed = input.operations().keySet().stream()
            .filter(key -> !input.operations().get(key).equals(before.settings().operations().get(key))).toList();
        if (changed.isEmpty()) return before;
        for (var key : changed) jdbc.update("DELETE FROM biz_production_operation_link WHERE action_key=?",key);
        var batch = new ArrayList<Object[]>();
        for (var key : changed) {
            var selection = input.operations().get(key);
            for (var id : selection.ids()) batch.add(new Object[]{Long.valueOf(id),key,id.equals(selection.defaultId())});
        }
        if (!batch.isEmpty()) jdbc.batchUpdate("INSERT INTO biz_production_operation_link(operation_id,action_key,is_default) VALUES (?,?,?)",batch);
        advance(actor);
        var after = view(current + 1, false);
        BusinessAudit.record("修改生产业务关联","production.links","设置",audit(before),audit(after));
        return after;
    }

    static void validate(Settings input, View source) {
        if (input.operations()==null || !source.settings().operations().keySet().equals(input.operations().keySet())) {
            throw new ServiceException("请重新读取并完整提交工序业务关联");
        }
        var byId = new HashMap<String,Choice>();
        source.operations().forEach(item -> byId.put(item.id(),item));
        var used = new HashSet<String>();
        for (var action : ACTIONS) {
            var selection = input.operations().get(action.key());
            if (selection==null || selection.ids()==null || selection.defaultId()==null) throw new ServiceException(action.name()+"关联内容不完整");
            if (selection.ids().isEmpty() ? !selection.defaultId().isEmpty() : !selection.ids().contains(selection.defaultId())) {
                throw new ServiceException(action.name()+"须从已关联工序中指定一个默认工序");
            }
            for (String id : selection.ids()) {
                var item = byId.get(id);
                if (item==null) throw new ServiceException(action.name()+"所选工序不存在或已停用");
                if (!used.add(id)) throw new ServiceException(item.name()+"已重复关联，请核对业务动作");
            }
        }
    }

    // 审计按业务名称记录实际档案和默认项，管理员无需从数据库主键推断变更内容。
    private static Map<String,Object> audit(View view) {
        var fields = new LinkedHashMap<String,Object>();
        fields.put("设置","生产业务关联设置");
        var labels = new HashMap<String,String>();
        view.operations().forEach(item -> labels.put(item.id(),item.code()+" · "+item.name()));
        ACTIONS.forEach(action -> {
            var selected = view.settings().operations().get(action.key());
            fields.put("工序·"+action.name(),selected.ids().stream()
                .map(id -> labels.getOrDefault(id,id)+(selected.defaultId().equals(id)?"（默认）":"")).toList());
        });
        return fields;
    }

    private void advance(long actor) {
        jdbc.update("UPDATE biz_production_link_revision SET revision=revision+1,updated_by=?,updated_at=now() WHERE singleton",actor);
    }

    /** 省略整个字段即保留原设置，空键明确表示解除。新增工序没有旧关联，不会替换既有默认项。 */
    public record Change(String key, Integer revision) {}

    public void lockForChange(Change change, boolean creating) {
        if (change.key()==null || (!change.key().isEmpty() && actionName(change.key()).isEmpty())) {
            throw new ServiceException("请选择有效的关联业务");
        }
        int current = revision(jdbc,true);
        if (!creating && !Objects.equals(change.revision(),current)) {
            throw new ServiceException("业务关联已被修改，请刷新工序资料并重新核对");
        }
    }

    /** 由工序保存事务调用，持有修订锁和档案锁。变更失败时连同工序资料一并回滚。 */
    public void changeOperation(long id, Change change, long actor) {
        var existing = jdbc.queryForList("SELECT action_key,is_default FROM biz_production_operation_link WHERE operation_id=?",id);
        String previous = existing.isEmpty() ? "" : (String)existing.getFirst().get("action_key");
        if (previous.equals(change.key())) return;
        if (!previous.isEmpty()) {
            // 移除默认项后仅剩一道时自动接替。多道可选时要求人员在集中设置中明确指定。
            var remaining = jdbc.queryForList("SELECT operation_id FROM biz_production_operation_link WHERE action_key=? AND operation_id<>?",
                Long.class, previous,id);
            boolean replacing = Boolean.TRUE.equals(existing.getFirst().get("is_default"));
            if (replacing && remaining.size()>1) {
                throw new ServiceException("请先在参数设置中为「"+actionName(previous)+"」指定其他默认工序");
            }
            jdbc.update("DELETE FROM biz_production_operation_link WHERE operation_id=?",id);
            if (replacing && remaining.size()==1) {
                // 关联表仅授予应用新增和删除权限，沿用整组维护的写入方式。
                jdbc.update("DELETE FROM biz_production_operation_link WHERE operation_id=?",remaining.getFirst());
                jdbc.update("INSERT INTO biz_production_operation_link(operation_id,action_key,is_default) VALUES (?,?,true)",remaining.getFirst(),previous);
            }
        }
        if (!change.key().isEmpty()) {
            // 只有首道工序自动成为默认，后续新增或连续录入均保留已有默认设置。
            jdbc.update("""
                INSERT INTO biz_production_operation_link(operation_id,action_key,is_default)
                VALUES (?,?,NOT EXISTS(SELECT 1 FROM biz_production_operation_link WHERE action_key=?))
                """,id,change.key(),change.key());
        }
        advance(actor);
    }

    /** 工艺节点直接按工序 ID 识别业务；所属工段取自工序资料，历史版本仍保留旧快照。 */
    public static void identify(JdbcTemplate jdbc, List<Map<String,Object>> operations) {
        if (operations.isEmpty()) return;
        var actions = new HashMap<String,Action>();
        jdbc.query("SELECT operation_id,action_key FROM biz_production_operation_link", rs -> {
            String id = rs.getString(1), key = rs.getString(2);
            ACTIONS.stream().filter(a -> a.key().equals(key)).findFirst().ifPresent(action -> actions.put(id,action));
        });
        operations.forEach(operation -> operation.put("businessAction",actions.get(operation.get("id"))));
    }

    /** 只保护实际的工序引用。停用工段时检查下属工序，旧工段设置不参与判断。 */
    public static void checkUnlinked(JdbcTemplate jdbc, boolean stage, long id) {
        var keys = jdbc.queryForList(stage ? """
            SELECT DISTINCT l.action_key FROM biz_production_operation_link l
            JOIN biz_production_operation o ON o.id=l.operation_id WHERE o.stage_id=?
            """ : "SELECT action_key FROM biz_production_operation_link WHERE operation_id=?",String.class,id);
        if (keys.isEmpty()) return;
        var names = ACTIONS.stream().filter(a -> keys.contains(a.key())).map(Action::name).toList();
        throw new ServiceException((stage ? "该工段下的工序" : "该工序")+"已关联「"+String.join("、",names)+"」，请先在工序资料或参数设置中解除关联");
    }
}
