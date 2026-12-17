/*
 * 文件版本：1.2.0
 * 文件用途：生产模块工段与工序资料接口。
 * 功能目的：维护排期引用的工段，以及款式工艺使用的基础工序。
 * 设计思路：两类档案分别授权，工序导入导出复用新增和列表查询；写入和引用检查在事务内完成。
 * 实现方法：两类档案分别授权，工序导入导出复用新增和列表查询；写入和引用检查在事务内完成。
 * 关键约束：业务编码可编辑，引用使用内部标识；已使用工段不能删除；修改和删除须匹配修订号。
 * 依赖与引用：sql/工段工序资料维护及编码参数_20261212.sql；FoundationCodeHistory；Docs/规划/系统与流程/生产流程规划.md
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
 * 文件用途：生产模块工段与工序资料接口。
 * 文件版本：1.2.0
 * 功能目的：维护排期引用的工段，以及款式工艺使用的基础工序。
 * 设计与实现：两类档案分别授权，工序导入导出复用新增和列表查询；写入和引用检查在事务内完成。
 * 关键约束：业务编码可编辑，引用使用内部标识；已使用工段不能删除；修改和删除须匹配修订号。
 * 依赖与引用：sql/工段工序资料维护及编码参数_20261212.sql；FoundationCodeHistory；Docs/规划/系统与流程/生产流程规划.md
 * 初始开发及最近修改时间：2026-12-12；AI 辅助：Codex；责任人待确认。
 * 测试范围及结果：见 Docs/功能任务/ZY-ERP-20261207-生产计划.md。
 * 2026-12-15，Codex 辅助：接入 ProductionBusinessLinks，验证见生产业务关联设置功能任务。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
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
import org.dromara.web.service.FoundationCodeHistory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@RestController
@RequiredArgsConstructor
@RequestMapping("/production/catalog")
public class ProductionCatalogController {
    private final JdbcTemplate jdbc;
    private final ProductionBusinessLinks links;

    // 固定表名与权限键，不接受以请求参数拼接表名。
    enum Kind {
        STAGE("stage", "工段"), OPERATION("operation", "工序");

        final String key;
        final String label;
        final String table;

        Kind(String key, String label) {
            this.key=key;
            this.label=label;
            this.table="biz_production_"+key;
        }

        static Kind parse(String key) {
            return switch (key) {
                case "stage" -> STAGE;
                case "operation" -> OPERATION;
                default -> throw new ServiceException("未知的生产资料类型");
            };
        }

        void check(String action) {
            StpUtil.checkPermission("production:"+key+":list");
            if (!"list".equals(action)) StpUtil.checkPermission("production:"+key+":"+action);
        }

        String codeScope() {
            return "production-" + key;
        }

        String configKey() {
            return "production." + key + ".codeRule";
        }
    }

    public record Input(Integer revision, String code, String name, String mnemonicCode, Integer sortOrder, String status,
                        String remark, Boolean defaultSchedule, Long stageId, List<String> pricingModes,
                        ProductionBusinessLinks.Change businessLink) {}
    public record CodeRule(Boolean enabled, String prefix, Integer digits, Long start) {}
    public record StatusInput(Integer revision, String status) {}

    @GetMapping("/{kind}")
    public R<List<Map<String,Object>>> list(@PathVariable String kind, @RequestParam(defaultValue="") String keyword,
                                           @RequestParam(required=false) String status, @RequestParam(required=false) Long stageId) {
        var type=Kind.parse(kind);
        type.check("list");
        // 关键词按字面匹配编码、名称及助记码。工序支持按关联工段、状态缩小查询范围。
        var query=new StringBuilder(selectSql(type)).append(" WHERE true");
        var args=new ArrayList<Object>();
        if (!keyword.isBlank()) {
            query.append(" AND (strpos(lower(d.code),lower(?))>0 OR strpos(lower(d.name),lower(?))>0 OR strpos(lower(d.mnemonic_code),lower(?))>0)");
            for (int i=0;i<3;i++) args.add(keyword.trim());
        }
        if (status!=null) {
            query.append(" AND d.status=?");
            args.add(validateStatus(status));
        }
        if (type==Kind.OPERATION && stageId!=null) {
            query.append(" AND d.stage_id=?");
            args.add(stageId);
        }
        query.append(type==Kind.OPERATION ? " ORDER BY s.sort_order,s.id,d.sort_order,d.code,d.id" :
            " ORDER BY d.sort_order,d.code,d.id");
        var rows=jdbc.queryForList(query.toString(),args.toArray());
        if (type==Kind.OPERATION) rows.forEach(ProductionCatalogController::describeAction);
        return R.ok(rows);
    }

    /** 仅提供系统内置业务名称，读取不赋予维护关联的权限。 */
    @GetMapping("/operation/business-options")
    @SaCheckPermission("production:operation:list")
    public R<List<ProductionBusinessLinks.Action>> businessOptions() {
        return R.ok(ProductionBusinessLinks.actions());
    }

    private static void describeAction(Map<String,Object> row) {
        row.put("businessName",ProductionBusinessLinks.actionName((String)row.get("businessKey")));
    }

    /** 工序登记可以读取工段选项，含停用项目供旧工序回显和列表筛选。 */
    @GetMapping("/operation/stage-options")
    @SaCheckPermission("production:operation:list")
    public R<List<Map<String,Object>>> stageOptions() {
        return R.ok(jdbc.queryForList("SELECT id::text AS id,code,name,status FROM biz_production_stage ORDER BY sort_order,code,id"));
    }

    /** 连续新增可提前看到编码建议。此接口不占用序号，未手改的建议在保存时重新分配。 */
    @GetMapping("/operation/next-code")
    @SaCheckPermission({"production:operation:list", "production:operation:add"})
    public R<Map<String,Object>> nextOperationCode() {
        var rule = readCodeRule(Kind.OPERATION);
        return R.ok(Map.of("enabled", rule.enabled(), "code", rule.enabled() ? nextCode(Kind.OPERATION, rule) : ""));
    }

    /** 导出与列表使用相同筛选，另外校验导出权限并记录操作。 */
    @GetMapping("/operation/export")
    @SaCheckPermission({"production:operation:list", "production:operation:export"})
    @Log(title="工序资料导出",businessType=BusinessType.EXPORT,isSaveResponseData=false)
    public R<List<Map<String,Object>>> exportOperations(@RequestParam(defaultValue="") String keyword,
            @RequestParam(required=false) String status, @RequestParam(required=false) Long stageId) {
        return list("operation", keyword, status, stageId);
    }

    /** 导入逐行新增。单行沿用新增权限、发号、工段状态校验及事务，失败不会覆盖现有资料。 */
    @PostMapping("/operation/import")
    @SaCheckPermission({"production:operation:list", "production:operation:add", "production:operation:import"})
    @Transactional
    @RepeatSubmit
    @Log(title="工序资料导入",businessType=BusinessType.INSERT,isSaveRequestData=false)
    public R<Map<String,Object>> importOperation(@RequestBody Input input) {
        return R.ok(save(Kind.OPERATION, null, input));
    }

    /** 档案表单与参数设置读取同一份实际配置。 */
    @GetMapping("/{kind}/code-rule")
    public R<CodeRule> codeRule(@PathVariable String kind) {
        var type = Kind.parse(kind);
        StpUtil.checkPermissionOr("production:" + kind + ":list", "system:config:list");
        return R.ok(readCodeRule(type));
    }

    /** 使用与该资料发号相同的锁，避免保存过程中跨规则分配序号。 */
    @PostMapping("/{kind}/code-rule")
    @SaCheckPermission({"system:config:list", "system:config:edit"})
    @Transactional
    @Log(title="生产资料自动编码规则",businessType=BusinessType.UPDATE)
    public R<Void> saveCodeRule(@PathVariable String kind, @RequestBody CodeRule rule) {
        var type = Kind.parse(kind);
        if (!validRule(rule)) {
            throw new ServiceException("编码规则无效：前缀最多10位，序号位数1至10，起始号1至9999999999");
        }
        FoundationCodeHistory.lock(jdbc, type.codeScope());
        String key = type.configKey();
        String before = configValue(key);
        String after = JsonUtils.toJsonString(rule);
        int updated = jdbc.update("UPDATE sys_config SET config_value=?,update_by=?,update_time=now() WHERE config_key=?",
            after, LoginHelper.getUserId(), key);
        if (updated != 1) throw new ServiceException("缺少唯一的" + type.label + "自动编码参数");
        BusinessAudit.record("修改" + type.label + "自动编码规则", key, "规则",
            Map.of("规则", before), Map.of("规则", after));
        return R.ok();
    }

    @PostMapping("/{kind}")
    @RepeatSubmit
    @Transactional
    @Log(title="生产基础资料",businessType=BusinessType.INSERT,isSaveRequestData=false)
    public R<Map<String,Object>> create(@PathVariable String kind,@RequestBody Input input) {
        var type=Kind.parse(kind);
        type.check("add");
        return R.ok(save(type,null,input));
    }

    @PutMapping("/{kind}/{id}")
    @RepeatSubmit
    @Transactional
    @Log(title="生产基础资料",businessType=BusinessType.UPDATE,isSaveRequestData=false)
    public R<Map<String,Object>> update(@PathVariable String kind,@PathVariable Long id,@RequestBody Input input) {
        var type=Kind.parse(kind);
        type.check("edit");
        return R.ok(save(type,id,input));
    }

    /** 状态列只修改状态和审计字段，修订号防止覆盖同时发生的编辑。 */
    @PutMapping("/{kind}/{id}/status")
    @RepeatSubmit
    @Transactional
    @Log(title="生产基础资料启停",businessType=BusinessType.UPDATE,isSaveRequestData=false)
    public R<Map<String,Object>> setStatus(@PathVariable String kind, @PathVariable Long id, @RequestBody StatusInput input) {
        var type = Kind.parse(kind);
        type.check("edit");
        var before = readForWrite(type, id, input.revision());
        String status = validateStatus(input.status());
        if (status.equals(before.get("status"))) return R.ok(before);
        // 快捷停用与编辑表单共用关联保护，避免留下无法识别的业务动作。
        if ("1".equals(status)) ProductionBusinessLinks.checkUnlinked(jdbc, type == Kind.STAGE, id);
        if (type == Kind.OPERATION && "0".equals(status)) {
            validateStage(Long.valueOf((String) before.get("stageId")), status, before);
        }
        jdbc.update("UPDATE " + type.table +
            " SET status=?,updated_by=?,updated_at=now(),revision=revision+1 WHERE id=?", status, LoginHelper.getUserId(), id);
        var after = read(type,id,false);
        BusinessAudit.record(("0".equals(status) ? "启用" : "停用") + type.label, id, "name", before, after);
        return R.ok(after);
    }

    /** 删除独立授权。工段检查所属工序和计划快照，外键继续保护直接引用。 */
    @DeleteMapping("/{kind}/{id}")
    @RepeatSubmit
    @Transactional
    @Log(title="生产基础资料删除",businessType=BusinessType.DELETE)
    public R<Void> remove(@PathVariable String kind, @PathVariable Long id, @RequestParam Integer revision) {
        var type = Kind.parse(kind);
        type.check("remove");
        FoundationCodeHistory.lock(jdbc, type.codeScope());
        var before = readForWrite(type, id, revision);
        ProductionBusinessLinks.checkUnlinked(jdbc, type == Kind.STAGE, id);
        if (type == Kind.STAGE) checkStageRemoval(id);
        try {
            jdbc.update("DELETE FROM " + type.table + " WHERE id=?", id);
        } catch (DataIntegrityViolationException conflict) {
            throw new ServiceException("该" + type.label + "已被业务资料引用，请停用");
        }
        BusinessAudit.record("删除" + type.label, id, "name", before, Map.of("已删除", true));
        return R.ok();
    }

    private Map<String,Object> save(Kind type,Long id,Input input) {
        // 发号、手工改号和删除统一先锁编码范围，再锁档案，和历史触发器保持同一顺序。
        FoundationCodeHistory.lock(jdbc, type.codeScope());
        // 只有显式提交关联变更时额外检查参数双权限。先锁关联再锁档案，与集中维护顺序一致。
        var change=input.businessLink();
        if (change!=null) {
            if (type!=Kind.OPERATION) throw new ServiceException("仅工序资料支持关联业务");
            StpUtil.checkPermission("system:config:list");
            StpUtil.checkPermission("system:config:edit");
            links.lockForChange(change,id==null);
        }
        Map<String,Object> before=id==null?Map.of():readForWrite(type,id,input.revision());
        String code = saveCode(type, id, input.code(), before);
        String name=bounded(input.name(),type==Kind.STAGE?80:100,type.label+"名称");
        if (name.isBlank()) throw new ServiceException("请填写"+type.label+"名称");
        String mnemonic=StyleCutStructureController.resolveMnemonic(input.mnemonicCode(),name,(String)before.get("mnemonicCode"));
        int order=input.sortOrder()==null?0:input.sortOrder();
        if (order<0) throw new ServiceException("排序不能小于零");
        String status=validateStatus(input.status()==null?"0":input.status());
        // 工序调至其他启用工段时关联跟随工序。停用必须先解除，支持一次提交解除并停用。
        if ("1".equals(status)) {
            if (change!=null && !change.key().isEmpty()) throw new ServiceException("停用的工序不能关联业务");
            if (id!=null && change==null) ProductionBusinessLinks.checkUnlinked(jdbc,type==Kind.STAGE,id);
        }
        String remark=bounded(input.remark(),500,"备注");
        List<String> modes=input.pricingModes()==null?List.of():input.pricingModes();
        if (type==Kind.OPERATION) {
            if (modes.stream().anyMatch(mode->!"time".equals(mode)&&!"count".equals(mode))) {
                throw new ServiceException("请选择有效的计价方式");
            }
            // 建立新关联时即使原工段未变也必须核对其启用状态。
            validateStage(input.stageId(),status,change!=null && !change.key().isEmpty() ? Map.of() : before);
        }
        long actor=LoginHelper.getUserId();
        // 内部主键独立于编码。手工改号不会改变工序归属及生产单据引用。
        var args=new ArrayList<Object>(List.of(code,name,mnemonic,order,status,remark));
        String fields;
        if (type==Kind.STAGE) {
            fields="default_schedule";
            args.add(Boolean.TRUE.equals(input.defaultSchedule()));
        } else {
            fields="stage_id,supports_time,supports_count";
            args.add(input.stageId());
            args.add(modes.contains("time"));
            args.add(modes.contains("count"));
        }
        long savedId;
        try {
            if (id==null) {
                String placeholders=type==Kind.STAGE?"?":"?,?,?";
                args.addAll(List.of(actor,actor));
                savedId=Objects.requireNonNull(jdbc.queryForObject("INSERT INTO "+type.table+
                    " (code,name,mnemonic_code,sort_order,status,remark,"+fields+
                    ",created_by,updated_by) VALUES (?,?,?,?,?,?,"+placeholders+",?,?) RETURNING id",Long.class,args.toArray()));
            } else {
                savedId=id;
                String assignments=type==Kind.STAGE?"default_schedule=?":"stage_id=?,supports_time=?,supports_count=?";
                args.addAll(List.of(actor,savedId));
                jdbc.update("UPDATE "+type.table+" SET code=?,name=?,mnemonic_code=?,sort_order=?,status=?,remark=?,"+assignments+
                    ",updated_by=?,updated_at=now(),revision=revision+1 WHERE id=?",args.toArray());
            }
        } catch (DuplicateKeyException conflict) {
            // 资料名称唯一约束由数据库收口，工序名称只要求在所属工段内唯一。
            throw new ServiceException(type==Kind.STAGE?"工段名称已存在":"该工段已有同名工序");
        }
        if (change!=null) links.changeOperation(savedId,change,actor);
        var after=read(type,savedId,false);
        BusinessAudit.record((id==null?"新增":"修改")+type.label,savedId,"name",before,after);
        return after;
    }

    private Map<String,Object> readForWrite(Kind type, long id, Integer revision) {
        var before = read(type, id, true);
        if (!Objects.equals(before.get("revision"), revision)) throw new ServiceException("资料已被修改，请刷新后重试");
        return before;
    }

    /** 缺省编码在新增时自动发号，修改时兼容原来没有提交编码的调用方。 */
    private String saveCode(Kind type, Long id, String input, Map<String,Object> before) {
        String code = input == null ? "" : input.trim();
        if (input == null && id != null) return (String) before.get("code");
        if (code.isEmpty() && id == null) {
            var rule = readCodeRule(type);
            if (!rule.enabled()) throw new ServiceException(type.label + "自动编码已关闭，请手动填写编码");
            code = nextCode(type, rule);
        }
        if (!code.matches("[A-Za-z0-9_.-]{1,20}")) {
            throw new ServiceException(type.label + "编码须为1至20位字母、数字、点、下划线或短横线");
        }
        boolean exists = Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM " + type.table +
            " WHERE lower(code)=lower(?) AND id IS DISTINCT FROM ?::bigint)", Boolean.class,code,id));
        if (exists) throw new ServiceException(type.label + "编码已存在");
        return code;
    }

    /** 预览和正式发号共享前缀与历史规则。正式调用在编码范围锁内执行。 */
    private String nextCode(Kind type, CodeRule rule) {
        try {
            return FoundationCodeHistory.next(jdbc, type.codeScope(), rule.prefix(), rule.digits(), 20, rule.start());
        } catch (IllegalStateException error) {
            throw new ServiceException(error.getMessage());
        }
    }

    private String configValue(String key) {
        var values = jdbc.queryForList("SELECT config_value FROM sys_config WHERE config_key=?", String.class,key);
        if (values.size() != 1) throw new ServiceException("自动编码参数未正确初始化，请检查参数设置");
        return values.getFirst();
    }

    private CodeRule readCodeRule(Kind type) {
        String value = configValue(type.configKey());
        try {
            var rule = JsonUtils.parseObject(value, CodeRule.class);
            if (validRule(rule)) return rule;
        } catch (RuntimeException ignored) {
            // 无法解析时给出和字段校验失败相同的修复入口。
        }
        throw new ServiceException(type.label + "自动编码规则无效，请在参数设置中修正");
    }

    private static boolean validRule(CodeRule rule) {
        return rule != null && rule.enabled() != null && rule.prefix() != null && rule.prefix().matches("[A-Za-z0-9_.-]{0,10}")
            && rule.digits() != null && rule.digits() >= 1 && rule.digits() <= 10
            && rule.start() != null && rule.start() >= 1 && rule.start() <= 9999999999L;
    }

    private void checkStageRemoval(long id) {
        String legacyKey = jdbc.queryForObject("SELECT legacy_key FROM biz_production_stage WHERE id=?",String.class,id);
        // 旧单没有显式工段快照时仍使用这三个预置标识回读。
        if (legacyKey != null) throw new ServiceException("该工段用于兼容历史单据，请停用");
        if (Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM biz_production_operation WHERE stage_id=?)",Boolean.class,id))) {
            throw new ServiceException("该工段已被工序资料引用，请停用");
        }
        // 投产和分项单据按稳定标识保留工段定义、日期覆盖与到料/外协明细。
        String stageKey = "stage-" + id;
        var referenced = jdbc.queryForObject("""
            SELECT EXISTS(
              SELECT 1 FROM biz_production_plan
              WHERE jsonb_path_exists(document, 'strict $.** ? (@.key == $key || @.stageKey == $key)', jsonb_build_object('key', ?::text), true)
              UNION ALL
              SELECT 1 FROM biz_production_work
              WHERE jsonb_path_exists(document, 'strict $.** ? (@.key == $key || @.stageKey == $key)', jsonb_build_object('key', ?::text), true)
            )
            """,Boolean.class,stageKey,stageKey);
        if (Boolean.TRUE.equals(referenced)) throw new ServiceException("该工段已被生产单据引用，请停用");
    }

    private void validateStage(Long stageId,String status,Map<String,Object> before) {
        if (stageId==null) throw new ServiceException("请选择所属工段");
        // 共享锁与工段停用串行。旧工序保留原工段供编辑；新增归属或重新启用须使用启用的工段。
        var stages=jdbc.queryForList("SELECT status FROM biz_production_stage WHERE id=? FOR SHARE",String.class,stageId);
        if (stages.isEmpty()) throw new ServiceException("所属工段不存在");
        boolean entering=!stageId.toString().equals(before.get("stageId")) ||
            "0".equals(status) && "1".equals(before.get("status"));
        if (entering && !"0".equals(stages.getFirst())) throw new ServiceException("所属工段已停用，请选择启用的工段");
    }

    private Map<String,Object> read(Kind type,long id,boolean lock) {
        var rows=jdbc.queryForList(selectSql(type)+" WHERE d.id=?"+(lock?" FOR UPDATE OF d":""),id);
        if (rows.isEmpty()) throw new ServiceException(type.label+"资料不存在");
        if (type==Kind.OPERATION) describeAction(rows.getFirst());
        return rows.getFirst();
    }

    private static String selectSql(Kind type) {
        String fields=type==Kind.STAGE? "d.default_schedule AS \"defaultSchedule\"":
            """
            d.stage_id::text AS "stageId",s.code AS "stageCode",s.name AS "stageName",s.status AS "stageStatus",
            d.supports_time AS "supportsTime",d.supports_count AS "supportsCount",
            l.action_key AS "businessKey",l.is_default AS "businessDefault",
            (SELECT revision FROM biz_production_link_revision WHERE singleton) AS "linkRevision"
            """;
        String stageJoin=type==Kind.OPERATION?" JOIN biz_production_stage s ON s.id=d.stage_id"+
            " LEFT JOIN biz_production_operation_link l ON l.operation_id=d.id":"";
        return """
            SELECT d.id::text AS id,d.code,d.mnemonic_code AS "mnemonicCode",d.name,d.sort_order AS "sortOrder",
                   d.status,d.remark,d.revision,COALESCE(NULLIF(c.nick_name,''),c.user_name,
                       CASE WHEN d.created_by IS NULL THEN '系统初始化' END) AS "creatorName",
                   COALESCE(NULLIF(u.nick_name,''),u.user_name) AS "updaterName",
                   to_char(d.created_at AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD HH24:MI:SS') AS "createTime",
                   to_char(d.updated_at AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD HH24:MI:SS') AS "updateTime",
            """+fields+" FROM "+type.table+" d"+stageJoin+
            " LEFT JOIN sys_user c ON c.user_id=d.created_by LEFT JOIN sys_user u ON u.user_id=d.updated_by";
    }

    private static String bounded(String value,int max,String label) {
        String normalized=value==null?"":value.trim();
        if (normalized.length()>max) throw new ServiceException(label+"不能超过"+max+"字");
        return normalized;
    }

    private static String validateStatus(String status) {
        if (!"0".equals(status) && !"1".equals(status)) throw new ServiceException("请选择有效的状态");
        return status;
    }
}
