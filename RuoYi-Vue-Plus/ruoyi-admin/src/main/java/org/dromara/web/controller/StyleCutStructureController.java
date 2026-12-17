/*
 * 文件用途：为研发模块的部件、裁剪类型、裁片目录及款式部件裁剪构成提供 REST 接口。
 * 文件版本：1.2.0
 * 功能目的：独立维护可复用的部件/裁片档案，并在一张款式配置中维护部件、裁剪类型和裁片分包构成。
 * 设计思路：基础目录分别管理，款式部件与其下裁剪结构在一个事务、一个修订号内整体维护；套装按独立子款维护。
 * 实现方法：以 JdbcTemplate 事务维护目录 CRUD、数字编码流水、名称拼音助记码、款式分类权限、分层关系、修订冲突和业务审计。
 * 关键约束：停用目录不得用于新增关系；已引用目录不能物理删除；每个裁片在同一部件裁剪类型下只属于一个分包组。
 * 依赖与引用：Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md；Docs/API/款式部件裁片API.md；sql/主建表.sql
 * 初始开发人员：Codex（智能体）
 * 初始开发时间：2026-11-25
 * 当前责任人：JY
 * 最近修改人员：Codex（智能体）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-15
 * 修改标记：ZY-ERP-20261215-构成反审核及引用明细；保留默认分类设置兼容
 * 最近测试时间：2026-12-15
 * 测试人员：Codex（智能体）
 * 测试状态：后端定向测试、打包及反审核开发环境实测通过
 * 测试范围与记录位置：Docs/项目记录/测试与验收清单.md
 */
package org.dromara.web.controller;

import org.dromara.system.domain.DefaultCategoryScheme;
import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.Charset;
import java.util.*;

/**
 * 款式部件与裁片构成的管理接口。
 * Management endpoints for reusable garment parts and style-specific cutting structures.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/rd/style-cut")
public class StyleCutStructureController {
    private static final String PIECE_RULE = "rd.piece.codeRule";
    private static final String PART_RULE = "rd.component.codeRule";
    private static final long PIECE_CODE_LOCK = 20261127031L;
    public record PieceCodeRule(boolean enabled, String prefix, int digits, long start) {}
    /** 部件与裁片共用规则格式；读取时验证参数，避免损坏配置影响发号。 */
    private PieceCodeRule partCodeRule() {
        var rows = jdbc.queryForList("SELECT config_value FROM sys_config WHERE config_key=?", String.class, PART_RULE);
        if (rows.isEmpty()) return new PieceCodeRule(true, "", 4, 1);
        try {
            var rule = JsonUtils.parseObject(rows.getFirst(), PieceCodeRule.class);
            validateComponentRule(rule);
            return rule;
        } catch (Exception e) { throw new ServiceException("部件编码规则无效，请在参数设置中修正"); }
    }
    private PieceCodeRule pieceCodeRule() {
        var rows = jdbc.queryForList("SELECT config_value FROM sys_config WHERE config_key=?", String.class, PIECE_RULE);
        if (rows.isEmpty()) return new PieceCodeRule(true, "", 4, 1);
        try {
            var rule = JsonUtils.parseObject(rows.getFirst(), PieceCodeRule.class);
            validatePieceRule(rule);
            return rule;
        } catch (Exception e) { throw new ServiceException("裁片编码规则无效，请在参数设置中修正"); }
    }
    static void validatePieceRule(PieceCodeRule rule) {
        validateCodeRule(rule, "裁片");
    }

    /** 部件和裁片使用相同编码规则约束，但错误提示必须指出当前资料类别。 */
    static void validateComponentRule(PieceCodeRule rule) {
        validateCodeRule(rule, "部件");
    }

    /** 统一校验前缀、补零宽度和起始号，确保读取、修改和发号使用同一边界。 */
    private static void validateCodeRule(PieceCodeRule rule, String label) {
        if (rule == null || rule.prefix() == null || !rule.prefix().matches("[A-Za-z0-9_.-]{0,10}") || rule.digits() < 1 || rule.digits() > 10 || rule.start() < 1 || rule.start() > 9999999999L) {
            throw new ServiceException(label + "编码规则无效：前缀最多10位，位数1至10，起始号1至9999999999");
        }
    }
    @GetMapping("/piece-code-rule")
    public R<PieceCodeRule> getPieceCodeRule() {
        StpUtil.checkPermissionOr("rd:pattern-piece:list", "rd:style-cut-composition:list", "system:config:list");
        return R.ok(pieceCodeRule());
    }
    @PostMapping("/piece-code-rule")
    @SaCheckPermission("system:config:edit")
    @Transactional(rollbackFor = Exception.class)
    @Log(title = "裁片编码规则", businessType = BusinessType.UPDATE)
    public R<Void> updatePieceCodeRule(@RequestBody PieceCodeRule input) {
        validatePieceRule(input);
        jdbc.execute("SELECT pg_advisory_xact_lock(" + PIECE_CODE_LOCK + ")");
        String before = JsonUtils.toJsonString(pieceCodeRule());
        String after = JsonUtils.toJsonString(input);
        int updated = jdbc.update("UPDATE sys_config SET config_value=?,update_by=?,update_time=now() WHERE config_key=?", after, LoginHelper.getUserId(), PIECE_RULE);
        if (updated != 1) throw new ServiceException("请先执行裁片编码规则数据库升级脚本");
        BusinessAudit.record("修改裁片编码规则", PIECE_RULE, "规则", Map.of("规则", before), Map.of("规则", after));
        return R.ok();
    }
    /** 部件编码参数的读取权限与目录或系统参数查询权限一致。 */
    @GetMapping("/component-code-rule")
    public R<PieceCodeRule> getComponentCodeRule() {
        StpUtil.checkPermissionOr("rd:component:list", "rd:style-cut-composition:list", "system:config:list");
        return R.ok(partCodeRule());
    }

    /** 与部件发号使用同一事务锁，规则修改不能与新增交错。 */
    @PostMapping("/component-code-rule")
    @SaCheckPermission("system:config:edit")
    @Transactional(rollbackFor = Exception.class)
    @Log(title = "部件编码规则", businessType = BusinessType.UPDATE)
    public R<Void> updateComponentCodeRule(@RequestBody PieceCodeRule input) {
        validateComponentRule(input);
        org.dromara.web.service.FoundationCodeHistory.lock(jdbc, "part");
        String before = JsonUtils.toJsonString(partCodeRule());
        String after = JsonUtils.toJsonString(input);
        int updated = jdbc.update("UPDATE sys_config SET config_value=?,update_by=?,update_time=now() WHERE config_key=?", after, LoginHelper.getUserId(), PART_RULE);
        if (updated != 1) throw new ServiceException("请先执行部件编码规则数据库升级脚本");
        BusinessAudit.record("修改部件编码规则", PART_RULE, "规则", Map.of("规则", before), Map.of("规则", after));
        return R.ok();
    }
    private static final Charset GB2312 = Charset.forName("GB2312");
    private static final int[] PINYIN_INITIAL_BOUNDARIES = {
        45217, 45253, 45761, 46318, 46826, 47010, 47297, 47614, 48119, 49062, 49324, 49896,
        50371, 50614, 50622, 50906, 51387, 51446, 52218, 52698, 52980, 53689, 54481
    };
    private static final char[] PINYIN_INITIALS = "abcdefghjklmnopqrstwxyz".toCharArray();

    private final JdbcTemplate jdbc;
    private final CategoryAccessService categories;

    /** 目录类型只允许三个服务端定义的对象，阻止客户端拼接表名或字段名。 */
    enum CatalogKind {
        PART("part", "部件", "rd_component_catalog", "component_id", "component_code", "component_mnemonic_code", "component_name", "component_id", "rd_component_catalog_code_seq", "rd:component:list", "rd:component:add", "rd:component:edit", "rd:component:remove"),
        CUT_TYPE("cutType", "裁剪类型", "rd_cut_type", "cut_type_id", "cut_type_code", "cut_type_mnemonic_code", "cut_type_name", "cut_type_id", "rd_cut_type_code_seq", "rd:cut-type:list", "rd:cut-type:add", "rd:cut-type:edit", "rd:cut-type:remove"),
        PIECE("piece", "裁片", "rd_pattern_piece_catalog", "piece_id", "piece_code", "piece_mnemonic_code", "piece_name", "piece_id", "rd_pattern_piece_catalog_code_seq", "rd:pattern-piece:list", "rd:pattern-piece:add", "rd:pattern-piece:edit", "rd:pattern-piece:remove");

        final String apiName;
        final String label;
        final String table;
        final String idColumn;
        final String codeColumn;
        final String mnemonicColumn;
        final String nameColumn;
        final String orderColumn;
        final String codeSequence;
        final String listPermission;
        final String addPermission;
        final String editPermission;
        final String removePermission;

        CatalogKind(String apiName, String label, String table, String idColumn, String codeColumn,
                    String mnemonicColumn, String nameColumn, String orderColumn,
                    String codeSequence, String listPermission, String addPermission, String editPermission,
                    String removePermission) {
            this.apiName = apiName;
            this.label = label;
            this.table = table;
            this.idColumn = idColumn;
            this.codeColumn = codeColumn;
            this.mnemonicColumn = mnemonicColumn;
            this.nameColumn = nameColumn;
            this.orderColumn = orderColumn;
            this.codeSequence = codeSequence;
            this.listPermission = listPermission;
            this.addPermission = addPermission;
            this.editPermission = editPermission;
            this.removePermission = removePermission;
        }

        static CatalogKind parse(String value) {
            return Arrays.stream(values()).filter(kind -> kind.apiName.equals(value)).findFirst()
                .orElseThrow(() -> new ServiceException("目录类型无效"));
        }

        /** 将写动作映射到该目录专属权限；只读列表不需要额外操作权限。 */
        String permissionFor(CatalogAction action) {
            return switch (action) {
                case READ -> null;
                case ADD -> addPermission;
                case EDIT -> editPermission;
                case REMOVE -> removePermission;
            };
        }
    }

    public record CatalogInput(String name, String mnemonicCode, Integer sortOrder, String remark, String code) {}
    public record StructureInput(Long revision, List<StylePartInput> parts, String remark) {
        public StructureInput(Long revision, List<StylePartInput> parts) { this(revision, parts, null); }
    }
    public record StylePartInput(Long id, Long componentId, Integer sortOrder, List<StylePartTypeInput> cutTypes) {}
    public record StylePartTypeInput(Long id, Long cutTypeId, Integer sortOrder, List<BundleInput> bundles) {}
    public record BundleInput(Long id, String name, Integer sortOrder, List<PieceInput> pieces) {}
    public record PieceInput(Long id, Long pieceId, Integer quantity, Integer sortOrder) {}

    /** 目录列表权限独立于写权限；写操作按新增、编辑、删除分别授权，状态切换归编辑。 */
    enum CatalogAction { READ, ADD, EDIT, REMOVE }

    /** 每次目录操作先校验该目录可见范围，再校验对应的单项维护权限。 */
    private static void checkCatalogPermission(CatalogKind type, CatalogAction action) {
        StpUtil.checkPermission(type.listPermission);
        String operationPermission = type.permissionFor(action);
        if (operationPermission != null) StpUtil.checkPermission(operationPermission);
    }

    /** 按单一资料类型查询目录，并让数字编码、助记码和名称都可搜索。 */
    @GetMapping("/catalog/{kind}")
    public R<List<Map<String, Object>>> catalog(@PathVariable String kind, @RequestParam(required = false) String keyword) {
        CatalogKind type = CatalogKind.parse(kind);
        checkCatalogPermission(type, CatalogAction.READ);
        boolean hasKeyword = keyword != null && !keyword.isBlank();
        String sql = catalogListSql(kind, hasKeyword);
        List<Map<String, Object>> rows = keyword == null || keyword.isBlank()
            ? jdbc.queryForList(sql)
            : jdbc.queryForList(sql, "%" + keyword.trim() + "%", "%" + keyword.trim() + "%", "%" + keyword.trim() + "%");
        for (Map<String, Object> row : rows) {
            row.put("selectable", "0".equals(Objects.toString(row.get("status"), "1")));
            row.put("referenceCount", referenceCount(type, Long.valueOf(row.get("id").toString())));
        }
        return R.ok(rows);
    }

    /**
     * 为目录列表生成固定白名单查询；仅裁剪类型资料额外回传创建和最后修改人员姓名。
     * 所有表列以目录表别名限定，避免连接 sys_user 后同名审计字段产生歧义。
     */
    static String catalogListSql(String kind, boolean hasKeyword) {
        CatalogKind type = CatalogKind.parse(kind);
        boolean includeAuditPeople = type == CatalogKind.CUT_TYPE;
        String createTime = includeAuditPeople
            ? "to_char(catalog.create_time AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD HH24:MI:SS')"
            : "catalog.create_time::text";
        String updateTime = includeAuditPeople
            ? "to_char(catalog.update_time AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD HH24:MI:SS')"
            : "catalog.update_time::text";
        String auditNames = includeAuditPeople
            ? ",COALESCE(NULLIF(creator.nick_name,''),creator.user_name) AS \"creatorName\",COALESCE(NULLIF(updater.nick_name,''),updater.user_name) AS \"updaterName\""
            : "";
        String userJoins = includeAuditPeople
            ? " LEFT JOIN sys_user creator ON creator.user_id=catalog.create_by LEFT JOIN sys_user updater ON updater.user_id=catalog.update_by"
            : "";
        return "SELECT catalog." + type.idColumn + "::text AS id,catalog." + type.codeColumn + " AS code,catalog." + type.mnemonicColumn
            + " AS \"mnemonicCode\",catalog." + type.nameColumn + " AS name,catalog.status,catalog.sort_order AS \"sortOrder\",catalog.remark,"
            + createTime + " AS \"createTime\", " + updateTime + " AS \"updateTime\"" + auditNames + " FROM " + type.table + " catalog" + userJoins
            + (hasKeyword ? " WHERE (catalog." + type.nameColumn + " ILIKE ? OR catalog." + type.codeColumn
                + " ILIKE ? OR catalog." + type.mnemonicColumn + " ILIKE ?)" : "")
            + " ORDER BY catalog.sort_order,catalog." + type.nameColumn + ",catalog." + type.idColumn;
    }

    /** 返回名称的拼音首字母预览，供录入页自动填充助记码且不产生资料写入。 */
    @GetMapping("/catalog/{kind}/mnemonic-preview")
    public R<String> mnemonicPreview(@PathVariable String kind, @RequestParam String name) {
        CatalogKind type = CatalogKind.parse(kind);
        checkCatalogPermission(type, CatalogAction.READ);
        String validatedName = validateName(name, type.label, maxNameLength(type));
        return R.ok("操作成功", pinyinInitials(validatedName));
    }

    /** 款式部件裁剪构成通过同一功能权限读取部件、裁剪类型和裁片选项，不要求目录维护权限。 */
    @GetMapping("/catalog-options/{kind}")
    public R<List<Map<String, Object>>> catalogOptions(@PathVariable String kind) {
        CatalogKind type = CatalogKind.parse(kind);
        StpUtil.checkPermission("rd:style-cut-composition:list");
        return R.ok(jdbc.queryForList("SELECT " + type.idColumn + "::text AS id," + type.codeColumn
            + " AS code," + type.mnemonicColumn + " AS \"mnemonicCode\"," + type.nameColumn + " AS name,status,sort_order AS \"sortOrder\" FROM "
            + type.table + " ORDER BY sort_order," + type.nameColumn + "," + type.idColumn));
    }

    /** 新增目录时从资料类型独立序列取短数字编码；助记码缺省按名称逐字生成。 */
    @PostMapping("/catalog/{kind}")
    @RepeatSubmit
    @Transactional(rollbackFor = Exception.class)
    @Log(title = "款式部件裁片目录", businessType = BusinessType.INSERT)
    public R<String> addCatalog(@PathVariable String kind, @RequestBody CatalogInput input) {
        CatalogKind type = CatalogKind.parse(kind);
        checkCatalogPermission(type, CatalogAction.ADD);
        String name = validateName(input == null ? null : input.name(), type.label, maxNameLength(type));
        int sort = validateSort(input.sortOrder());
        String remark = validateRemark(input.remark());
        if (nameExists(type, name, null)) throw new ServiceException(type.label + "名称已存在");

        long id = nextId(type);
        String code = input.code() == null || input.code().isBlank() ? nextCode(type) : validateCatalogCode(type, input.code());
        if (codeExists(type, code, null)) throw new ServiceException(type.label + "编码已存在");
        if (type == CatalogKind.PIECE) rememberPieceCode(code);
        String mnemonicCode = resolveMnemonic(input == null ? null : input.mnemonicCode(), name, null);
        jdbc.update("INSERT INTO " + type.table + "(" + type.idColumn + "," + type.codeColumn + "," + type.mnemonicColumn + "," + type.nameColumn
                + ",sort_order,remark,create_by) VALUES(?,?,?,?,?,?,?)",
            id, code, mnemonicCode, name, sort, remark, LoginHelper.getUserId());
        BusinessAudit.record("新增" + type.label, id, type.label + "名称", Map.of(), catalogSnapshot(type, id, false));
        return R.ok("操作成功", String.valueOf(id));
    }

    /** 修改编码时仍保留原目录ID及款式关系，并校验新编码唯一性。 */
    @PutMapping("/catalog/{kind}/{id}")
    @RepeatSubmit
    @Transactional(rollbackFor = Exception.class)
    @Log(title = "款式部件裁片目录", businessType = BusinessType.UPDATE)
    public R<Void> editCatalog(@PathVariable String kind, @PathVariable Long id, @RequestBody CatalogInput input) {
        CatalogKind type = CatalogKind.parse(kind);
        checkCatalogPermission(type, CatalogAction.EDIT);
        String name = validateName(input == null ? null : input.name(), type.label, maxNameLength(type));
        int sort = validateSort(input.sortOrder());
        String remark = validateRemark(input.remark());
        Map<String, Object> before = catalogSnapshot(type, id, true);
        if (before.isEmpty()) throw new ServiceException(type.label + "资料不存在");
        if (nameExists(type, name, id)) throw new ServiceException(type.label + "名称已存在");
        String oldMnemonicCode = Objects.toString(before.get("助记码"), "");
        String mnemonicCode = resolveMnemonic(input.mnemonicCode(), name, oldMnemonicCode);
        String code = input.code() == null ? Objects.toString(before.get("数字编码"), "") : validateCatalogCode(type, input.code());
        if (codeExists(type, code, id)) throw new ServiceException(type.label + "编码已存在");
        if (type == CatalogKind.PIECE) {
            // 先记住被改掉的编码，再记住新编码；两次操作和资料更新属于同一事务。
            rememberPieceCode(Objects.toString(before.get("数字编码"), ""));
            rememberPieceCode(code);
        }
        jdbc.update("UPDATE " + type.table + " SET " + type.nameColumn + "=?," + type.mnemonicColumn + "=?," + type.codeColumn + "=?,sort_order=?,remark=?,update_by=?,update_time=now() WHERE " + type.idColumn + "=?",
            name, mnemonicCode, code, sort, remark, LoginHelper.getUserId(), id);
        BusinessAudit.record("修改" + type.label, id, type.label + "名称", before, catalogSnapshot(type, id, false));
        return R.ok();
    }

    /** 停用不删除既有关系；读历史构成时仍返回其名称，新增或更换时不能再选。 */
    @PutMapping("/catalog/{kind}/{id}/status")
    @RepeatSubmit
    @Transactional(rollbackFor = Exception.class)
    @Log(title = "款式部件裁片目录状态", businessType = BusinessType.UPDATE)
    public R<Void> statusCatalog(@PathVariable String kind, @PathVariable Long id, @RequestBody Map<String, Object> body) {
        CatalogKind type = CatalogKind.parse(kind);
        checkCatalogPermission(type, CatalogAction.EDIT);
        String status = Objects.toString(body == null ? null : body.get("status"), "");
        if (!Set.of("0", "1").contains(status)) throw new ServiceException("状态无效");
        Map<String, Object> before = catalogSnapshot(type, id, true);
        if (before.isEmpty()) throw new ServiceException(type.label + "资料不存在");
        if (Objects.equals(status, Objects.toString(before.get("状态"), ""))) return R.ok();
        jdbc.update("UPDATE " + type.table + " SET status=?,update_by=?,update_time=now() WHERE " + type.idColumn + "=?",
            status, LoginHelper.getUserId(), id);
        BusinessAudit.record(("0".equals(status) ? "启用" : "停用") + type.label, id, type.label + "名称", before, catalogSnapshot(type, id, false));
        return R.ok();
    }

    /** 只有尚未被款式构成使用的目录项才允许物理删除；已使用记录应停用保留。 */
    @DeleteMapping("/catalog/{kind}/{id}")
    @RepeatSubmit
    @Transactional(rollbackFor = Exception.class)
    @Log(title = "款式部件裁片目录", businessType = BusinessType.DELETE)
    public R<Void> removeCatalog(@PathVariable String kind, @PathVariable Long id) {
        CatalogKind type = CatalogKind.parse(kind);
        checkCatalogPermission(type, CatalogAction.REMOVE);
        Map<String, Object> before = catalogSnapshot(type, id, true);
        if (before.isEmpty()) throw new ServiceException(type.label + "资料不存在");
        if (referenceCount(type, id) > 0) throw new ServiceException("该" + type.label + "已被款式配置引用，不能删除；如不再使用请停用");
        try {
            jdbc.update("DELETE FROM " + type.table + " WHERE " + type.idColumn + "=?", id);
        } catch (DataIntegrityViolationException e) {
            throw new ServiceException("该" + type.label + "已被业务记录引用，不能删除；如不再使用请停用");
        }
        BusinessAudit.record("删除" + type.label, id, type.label + "名称", before, Map.of("已删除", true));
        return R.ok();
    }

    /** 只返回分类权限内可用于配置的启用单款；套装的每个子款会各自出现在此列表。 */
    @GetMapping("/cut-composition/styles")
    @SaCheckPermission("rd:style-cut-composition:list")
    public R<List<Map<String, Object>>> cutCompositionStyles() {
        return R.ok(styleOptions());
    }

    /** 选款分类沿用款式分类权限及系统默认类型，避免依赖 BOM 功能授权。 */
    @GetMapping("/cut-composition/style-categories")
    @SaCheckPermission("rd:style-cut-composition:list")
    public R<Map<String, Object>> cutCompositionCategories() {
        var options = categories.options();
        @SuppressWarnings("unchecked")
        var rows = (List<Map<String, Object>>) options.get("rows");
        var configs = jdbc.queryForList("SELECT config_value FROM sys_config WHERE config_key='rd.style.defaultCategoryScheme'", String.class);
        String configured = DefaultCategoryScheme.from(configs.isEmpty() ? null : configs.getFirst()).schemeId();
        boolean invalid = !configured.isEmpty() && rows.stream().noneMatch(row -> configured.equals(Objects.toString(row.get("schemeId"), "")) && Boolean.TRUE.equals(row.get("selectable")));
        return R.ok(Map.of("rows", rows, "restricted", Boolean.TRUE.equals(options.get("restricted")), "schemeId", invalid ? "" : configured, "invalid", invalid));
    }

    /** 款式配置入口按当前人员的款式分类数据范围过滤。 */
    private List<Map<String, Object>> styleOptions() {
        StringBuilder sql = new StringBuilder("""
            SELECT s.style_id::text AS id,s.internal_code AS "styleCode",s.style_name AS "styleName",
                   s.production_mode AS "productionMode",s.status,s.category_id::text AS "categoryId",c.category_name AS "categoryName",
                   cu.customer_name AS "customerName", sc.document_code AS "documentCode", sc.document_status AS "documentStatus", sc.revision::text AS "documentRevision", (sc.revision>0) AS "configured",
                   COALESCE(NULLIF(creator.nick_name,''),creator.user_name) AS "creatorName",
                   to_char(sc.create_time AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD HH24:MI:SS') AS "createTime",
                   COALESCE(NULLIF(reviewer.nick_name,''),reviewer.user_name) AS "reviewerName",
                   to_char(sc.review_time AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD HH24:MI:SS') AS "reviewTime"
            FROM rd_style s JOIN base_category c ON c.category_id=s.category_id
            LEFT JOIN customer_master cu ON cu.customer_id=s.customer_id
            LEFT JOIN rd_style_cut_structure sc ON sc.style_id=s.style_id
            LEFT JOIN sys_user creator ON creator.user_id=sc.create_by
            LEFT JOIN sys_user reviewer ON reviewer.user_id=sc.review_by
            WHERE s.status='0' AND s.production_mode='single' AND
            """);
        List<Object> args = new ArrayList<>();
        categories.appendScope(sql, args, "s.category_id", categories.scope());
        return jdbc.queryForList(sql.append(" ORDER BY s.internal_code,s.style_id").toString(), args.toArray());
    }

    /** 读取单款的完整部件—裁剪类型—分包组—裁片关系树。 */
    @GetMapping("/cut-composition/{styleId}")
    @SaCheckPermission("rd:style-cut-composition:list")
    public R<Map<String, Object>> structure(@PathVariable Long styleId) {
        Map<String, Object> style = authorizedStyle(styleId, false);
        return R.ok(readStructure(styleId, style));
    }

    /**
     * 在锁定款式和统一修订头后保存完整配置树，允许同一事务内增删、替换和排序部件及其下级关系。
     */
    @PutMapping("/cut-composition/{styleId}")
    @RepeatSubmit
    @SaCheckPermission("rd:style-cut-composition:list")
    @Transactional(rollbackFor = Exception.class)
    @Log(title = "款式部件裁剪构成", businessType = BusinessType.UPDATE)
    public R<Map<String, Object>> saveStructure(@PathVariable Long styleId, @RequestBody StructureInput input) {
        if (input == null || input.revision() == null || input.parts() == null || input.parts().size() > 200) {
            throw new ServiceException("请刷新款式部件裁剪构成后再保存，部件数量不得超过200");
        }
        Map<String, Object> style = authorizedStyle(styleId, true);
        lockCutCompositionRevision(styleId, input.revision());

        Map<String, Object> before = structureAuditSnapshot(styleId);
        Map<Long, Long> existingParts = existingParts(styleId);
        Set<Long> keptParts = new HashSet<>();
        Set<Long> requestedComponentIds = new HashSet<>();
        // 先清掉本次快照中已移除的部件，使用户可以在同一保存中替换部件或移除后重加。
        Set<Long> requestedPartRelationIds = input.parts().stream().filter(Objects::nonNull).map(StylePartInput::id)
            .filter(Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        deleteRemoved("rd_style_cut_part", "style_id", styleId, requestedPartRelationIds);
        int totalCutTypes = 0;
        int totalBundles = 0;
        int totalPieces = 0;
        int partIndex = 0;
        for (StylePartInput part : input.parts()) {
            partIndex++;
            if (part == null || part.componentId() == null || part.cutTypes() == null || part.cutTypes().size() > 100) {
                throw new ServiceException("第" + partIndex + "个部件资料不完整");
            }
            if (part.id() != null && (!existingParts.containsKey(part.id()) || !Objects.equals(existingParts.get(part.id()), part.componentId()))) {
                throw new ServiceException("款式部件关系不属于当前款式或部件已被替换，请刷新后重试");
            }
            if (!requestedComponentIds.add(part.componentId())) throw new ServiceException("同一款式不能重复配置同一部件");
            int sort = normalizedSort(part.sortOrder(), partIndex - 1);
            boolean unchangedPart = part.id() != null && Objects.equals(existingParts.get(part.id()), part.componentId());
            requireSelectableCatalog(CatalogKind.PART, part.componentId(), unchangedPart);
            long partRelationId = savePart(styleId, part, sort, existingParts);
            keptParts.add(partRelationId);

            Map<Long, Long> existingTypes = existingTypes(styleId, partRelationId);
            totalCutTypes += part.cutTypes().size();
            if (totalCutTypes > 1_000) throw new ServiceException("单款裁剪构成最多配置1000条部件裁剪类型关系");
            Set<Long> keptTypes = new HashSet<>();
            Set<Long> requestedTypeIds = new HashSet<>();
            int typeIndex = 0;
            for (StylePartTypeInput cutType : part.cutTypes()) {
                typeIndex++;
                if (cutType == null || cutType.cutTypeId() == null || cutType.bundles() == null || cutType.bundles().isEmpty() || cutType.bundles().size() > 200) {
                    throw new ServiceException("部件「" + catalogName(CatalogKind.PART, part.componentId()) + "」下的裁剪类型必须至少配置一个分包组");
                }
                if (!requestedTypeIds.add(cutType.cutTypeId())) throw new ServiceException("同一部件下不能重复配置同一裁剪类型");
                int typeSort = normalizedSort(cutType.sortOrder(), typeIndex - 1);
                boolean unchangedType = cutType.id() != null && Objects.equals(existingTypes.get(cutType.id()), cutType.cutTypeId());
                requireSelectableCatalog(CatalogKind.CUT_TYPE, cutType.cutTypeId(), unchangedType);
                long typeRelationId = savePartType(partRelationId, cutType, typeSort, existingTypes);
                keptTypes.add(typeRelationId);

                Map<Long, Long> existingBundles = existingBundles(styleId, typeRelationId);
                Map<Long, Long> existingPieceRelations = existingPieces(typeRelationId);
                totalBundles += cutType.bundles().size();
                if (totalBundles > 1_000) throw new ServiceException("单款裁剪构成最多配置1000个分包组合组");
                Set<Long> keptBundles = new HashSet<>();
                Set<Long> requestedPieceIds = new HashSet<>();
                Set<Long> keptPieces = new HashSet<>();
                int bundleIndex = 0;
                for (BundleInput bundle : cutType.bundles()) {
                    bundleIndex++;
                    if (bundle == null || bundle.pieces() == null || bundle.pieces().isEmpty() || bundle.pieces().size() > 200) {
                        throw new ServiceException("分包组必须至少包含一个裁片，且单组最多200个裁片");
                    }
                    totalPieces += bundle.pieces().size();
                    if (totalPieces > 2_000) throw new ServiceException("单款裁剪构成最多配置2000条裁片关系");
                    int bundleSort = normalizedSort(bundle.sortOrder(), bundleIndex - 1);
                    long bundleId = saveBundle(typeRelationId, bundle, bundleSort, existingBundles);
                    keptBundles.add(bundleId);
                    int pieceIndex = 0;
                    for (PieceInput piece : bundle.pieces()) {
                        pieceIndex++;
                        if (piece == null || piece.pieceId() == null || piece.quantity() == null || piece.quantity() < 1 || piece.quantity() > 1000) {
                            throw new ServiceException("裁片数量必须为1至1000的整数");
                        }
                        if (!requestedPieceIds.add(piece.pieceId())) {
                            throw new ServiceException("裁片「" + catalogName(CatalogKind.PIECE, piece.pieceId()) + "」在同一部件裁剪类型下重复出现");
                        }
                        int pieceSort = normalizedSort(piece.sortOrder(), pieceIndex - 1);
                        boolean unchangedPiece = piece.id() != null && Objects.equals(existingPieceRelations.get(piece.id()), piece.pieceId());
                        requireSelectableCatalog(CatalogKind.PIECE, piece.pieceId(), unchangedPiece);
                        keptPieces.add(savePiece(typeRelationId, bundleId, piece, pieceSort, existingPieceRelations));
                    }
                }
                deleteRemoved("rd_style_cut_piece", "style_part_type_id", typeRelationId, keptPieces);
                deleteRemoved("rd_style_cut_bundle", "style_part_type_id", typeRelationId, keptBundles);
            }
            deleteRemoved("rd_style_cut_part_type", "style_part_id", partRelationId, keptTypes);
        }
        deleteRemoved("rd_style_cut_part", "style_id", styleId, keptParts);
        // 备注与构成树同事务保存；旧客户端未传字段时保留原值。
        if (input.remark() != null) jdbc.update("UPDATE rd_style_cut_structure SET remark=? WHERE style_id=?", validateRemark(input.remark()), styleId);
        incrementCutCompositionRevision(styleId);
        BusinessAudit.record("保存款式部件裁剪构成", styleId, Objects.toString(style.get("styleName"), "款式"), before, structureAuditSnapshot(styleId));
        return R.ok(readStructure(styleId, style));
    }

    /** 审核持锁核对身份、权限、单号和修订；绑定流程时拒绝直接审核，避免绕过后续审批。 */
    @PostMapping("/cut-composition/{styleId}/review")
    @SaCheckPermission({"rd:style-cut-composition:list", "rd:style-cut-composition:review"})
    @Transactional(rollbackFor = Exception.class)
    @Log(title = "审核款式部件裁剪构成", businessType = BusinessType.UPDATE, isSaveResponseData = false)
    public R<Map<String,Object>> reviewStructure(@PathVariable Long styleId, @RequestParam Long revision, @RequestParam String documentCode) {
        Map<String, Object> style = authorizedStyle(styleId, true);
        jdbc.query("SELECT style_id FROM rd_style WHERE style_id=? FOR UPDATE", rs -> {}, styleId);
        var rows = jdbc.queryForList("SELECT document_code,document_status,revision FROM rd_style_cut_structure WHERE style_id=? FOR UPDATE", styleId);
        if (rows.isEmpty()) throw new ServiceException("构成单不存在，请刷新列表");
        var row = rows.getFirst();
        if (!"draft".equals(row.get("document_status"))) throw new ServiceException("只有草稿可以审核");
        if (((Number) row.get("revision")).longValue() != revision || !Objects.equals(row.get("document_code"), documentCode)) throw new ServiceException("构成单已发生变化，请刷新后重试");
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtext(?))", Object.class, "approval-binding:style_cut_composition");
        Boolean bound = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM sys_approval_binding WHERE business_type=?)", Boolean.class, "style_cut_composition");
        if (Boolean.TRUE.equals(bound)) throw new ServiceException("已配置审批流程，暂不支持直接审核");
        Boolean hasParts = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM rd_style_cut_part WHERE style_id=?)", Boolean.class, styleId);
        if (!Boolean.TRUE.equals(hasParts)) throw new ServiceException("请先配置部件和裁片，再审核");
        Boolean incomplete = jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM rd_style_cut_part p WHERE p.style_id=? AND
              (NOT EXISTS(SELECT 1 FROM rd_style_cut_part_type t WHERE t.style_part_id=p.id)
               OR EXISTS(SELECT 1 FROM rd_style_cut_part_type t WHERE t.style_part_id=p.id AND
                  NOT EXISTS(SELECT 1 FROM rd_style_cut_bundle b JOIN rd_style_cut_piece c ON c.bundle_id=b.id WHERE b.style_part_type_id=t.id))))
            """, Boolean.class, styleId);
        if (Boolean.TRUE.equals(incomplete)) throw new ServiceException("部件及裁剪类型需配置裁片后才能审核");
        var before = structureAuditSnapshot(styleId);
        jdbc.update("UPDATE rd_style_cut_structure SET document_status='approved',review_by=?,review_time=now(),revision=revision+1,update_by=?,update_time=now() WHERE style_id=?", LoginHelper.getUserId(), LoginHelper.getUserId(), styleId);
        BusinessAudit.record("审核款式部件裁剪构成", styleId, Objects.toString(style.get("styleName"), "款式"), before, Map.of("单号", documentCode, "状态", "已审核"));
        return R.ok(readStructure(styleId, style));
    }

    public record CutReference(String type, String documentCode, Integer version) {}
    public record ReverseReviewResult(Map<String, Object> structure, List<CutReference> references) {}

    /** 工艺引用按部件或裁剪类型节点识别，生产引用按登记的实际来源查单号，不按相同款号猜测。 */
    private List<CutReference> cutReferences(Long styleId, String documentCode) {
        return jdbc.query("""
            SELECT '款式工艺方案' AS type, p.plan_no AS code, v.version_no AS version
            FROM rd_style_process_plan p JOIN rd_style_process_version v ON v.plan_id=p.id
            WHERE p.style_id=? AND EXISTS (
                SELECT 1 FROM jsonb_path_query(v.document,'$.nodes[*]') AS n(node)
                WHERE ((n.node->>'scope'='component' AND NULLIF(n.node->>'relationId','') IS NOT NULL)
                    OR (n.node->>'scope'='cut' AND NULLIF(n.node->>'cutTypeId','') IS NOT NULL))
                AND (v.document #>> '{composition,code}'=? OR EXISTS (
                    SELECT 1 FROM rd_style_cut_part_type t JOIN rd_style_cut_part part ON part.id=t.style_part_id
                    WHERE part.style_id=p.style_id AND (
                        (n.node->>'scope'='component' AND t.id::text=n.node->>'relationId')
                        OR (n.node->>'scope'='cut' AND t.cut_type_id::text=n.node->>'cutTypeId'))))
            )
            UNION ALL
            SELECT CASE WHEN work.id IS NULL THEN '投产计划'
                        WHEN work.kind='arrival' THEN '到料计划'
                        WHEN work.kind='schedule' THEN '生产排期'
                        WHEN work.kind='outsourcing' THEN '外协安排'
                        ELSE '生产分项单据' END,
                   COALESCE(plan.plan_no,work.work_no),NULL::integer
            FROM rd_style_cut_production_ref ref
            LEFT JOIN biz_production_plan plan ON plan.id=ref.plan_id
            LEFT JOIN biz_production_work work ON work.id=ref.work_id
            WHERE ref.style_id=?
            ORDER BY type,code,version
            """, (rs, index) -> new CutReference(rs.getString("type"), rs.getString("code"),
                rs.getObject("version", Integer.class)), styleId, documentCode, styleId);
    }

    /** 审核后纠错先退回草稿，单号和关系保留，已用的工艺方案或生产单据阻止退回。 */
    @PostMapping("/cut-composition/{styleId}/reverse-review")
    @SaCheckPermission({"rd:style-cut-composition:list","rd:style-cut-composition:reverse-review"})
    @Transactional(rollbackFor = Exception.class)
    @RepeatSubmit
    @Log(title = "反审核款式部件裁剪构成", businessType = BusinessType.UPDATE, isSaveResponseData = false)
    public R<ReverseReviewResult> reverseReview(@PathVariable Long styleId, @RequestParam Long revision, @RequestParam String documentCode) {
        var style = authorizedStyle(styleId, true);
        // 款式行与工艺方案写入互斥，构成行与生产引用登记互斥。先拿锁再判断占用。
        jdbc.query("SELECT style_id FROM rd_style WHERE style_id=? FOR UPDATE", rs -> {}, styleId);
        var rows = jdbc.queryForList("""
            SELECT document_code,document_status,revision,review_by,review_time
            FROM rd_style_cut_structure WHERE style_id=? FOR UPDATE
            """, styleId);
        if (rows.isEmpty()) throw new ServiceException("构成单不存在，请刷新列表");
        var row = rows.getFirst();
        if (!"approved".equals(row.get("document_status"))) throw new ServiceException("只有已审核构成单可以反审核");
        if (((Number) row.get("revision")).longValue() != revision || !Objects.equals(row.get("document_code"), documentCode)) {
            throw new ServiceException("构成单已发生变化，请刷新后重试");
        }
        // 构成单目前采用直接审核，保留流程绑定保护，避免绕过单据审批。
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtext(?))", Object.class, "approval-binding:style_cut_composition");
        var bound = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM sys_approval_binding WHERE business_type=?)",
            Boolean.class, "style_cut_composition");
        if (Boolean.TRUE.equals(bound)) throw new ServiceException("已配置审批流程，暂不支持直接反审核");
        var references = cutReferences(styleId, documentCode);
        if (!references.isEmpty()) return R.fail("构成单已被引用，无法反审核", new ReverseReviewResult(null,references));
        // 清除当前审核标记，保留原审核人、审核时间与修订于审计。关系明细直接沿用。
        jdbc.update("""
            UPDATE rd_style_cut_structure SET document_status='draft',review_by=NULL,review_time=NULL,
              revision=revision+1,update_by=?,update_time=now() WHERE style_id=?
            """, LoginHelper.getUserId(), styleId);
        var before = new LinkedHashMap<String, Object>();
        before.put("单号", documentCode);
        before.put("状态", "已审核");
        before.put("修订", revision);
        before.put("审核人ID", row.get("review_by"));
        before.put("审核时间", row.get("review_time"));
        BusinessAudit.record("反审核款式部件裁剪构成", styleId, "单号", before,
            Map.of("单号", documentCode, "状态", "草稿", "修订", revision+1));
        return R.ok(new ReverseReviewResult(readStructure(styleId, style),List.of()));
    }

    /** 删除草稿时锁定单据并核对修订，同时检查工艺和生产的实际引用。 */
    @DeleteMapping("/cut-composition/{styleId}")
    @SaCheckPermission({"rd:style-cut-composition:list", "rd:style-cut-composition:remove"})
    @Transactional(rollbackFor = Exception.class)
    @Log(title = "删除款式部件裁剪构成", businessType = BusinessType.DELETE)
    public R<Void> deleteStructure(@PathVariable Long styleId, @RequestParam Long revision, @RequestParam String documentCode) {
        Map<String, Object> style = authorizedStyle(styleId, true);
        jdbc.query("SELECT style_id FROM rd_style WHERE style_id=? FOR UPDATE", rs -> {}, styleId);
        var rows = jdbc.queryForList("SELECT document_code,document_status,revision FROM rd_style_cut_structure WHERE style_id=? FOR UPDATE", styleId);
        if (rows.isEmpty()) throw new ServiceException("构成单不存在，请刷新列表");
        var row = rows.getFirst();
        if (!"draft".equals(row.get("document_status"))) throw new ServiceException("只有未审核草稿可以删除");
        if (((Number) row.get("revision")).longValue() != revision || !Objects.equals(row.get("document_code"), documentCode)) throw new ServiceException("构成单已发生变化，请刷新后重试");
        var references = cutReferences(styleId, documentCode);
        if (!references.isEmpty()) {
            var codes = references.stream().map(CutReference::documentCode).distinct().limit(8).toList();
            throw new ServiceException("构成单已被以下单据引用：" + String.join("、", codes));
        }
        // 已按单据查询过生产登记；其他将来直接连接的外键仍使用原删除保护。
        Integer external = jdbc.queryForObject("""
            SELECT count(*) FROM pg_constraint WHERE contype='f'
            AND confrelid IN ('rd_style_cut_structure'::regclass,'rd_style_cut_part'::regclass,'rd_style_cut_part_type'::regclass,'rd_style_cut_bundle'::regclass,'rd_style_cut_piece'::regclass)
            AND conrelid NOT IN ('rd_style_cut_structure'::regclass,'rd_style_cut_part'::regclass,'rd_style_cut_part_type'::regclass,'rd_style_cut_bundle'::regclass,'rd_style_cut_piece'::regclass,'rd_style_cut_production_ref'::regclass)
            """, Integer.class);
        if (external != null && external > 0) throw new ServiceException("存在外部引用关系，请先核对业务引用后删除");
        Map<String, Object> before = new LinkedHashMap<>(structureAuditSnapshot(styleId)); before.put("单号", row.get("document_code"));
        jdbc.update("DELETE FROM rd_style_cut_part WHERE style_id=?", styleId);
        jdbc.update("DELETE FROM rd_style_cut_structure WHERE style_id=?", styleId);
        BusinessAudit.record("删除款式部件裁剪构成", styleId, Objects.toString(style.get("styleName"), "款式"), before, Map.of("已删除", true));
        return R.ok();
    }

    /** 首次保存时锁款式行并创建唯一修订头；整棵部件裁剪树共享同一并发版本。 */
    private void lockCutCompositionRevision(Long styleId, Long expectedRevision) {
        jdbc.query("SELECT style_id FROM rd_style WHERE style_id=? FOR UPDATE", rs -> {}, styleId);
        jdbc.update("INSERT INTO rd_style_cut_structure(style_id,revision,create_by,create_time) VALUES(?,0,?,now()) ON CONFLICT(style_id) DO NOTHING", styleId, LoginHelper.getUserId());
        long current = jdbc.queryForObject("SELECT revision FROM rd_style_cut_structure WHERE style_id=? FOR UPDATE", Long.class, styleId);
        // 款式行锁保护首次建单判断：已保存的单据必须有编辑权，首次保存需要新增权。
        StpUtil.checkPermission(compositionWritePermission(current));
        if (expectedRevision != current) throw new ServiceException("款式部件裁剪构成已被其他人员修改，请刷新后重新编辑");
        String state = jdbc.queryForObject("SELECT document_status FROM rd_style_cut_structure WHERE style_id=?", String.class, styleId);
        if (!"draft".equals(state)) throw new ServiceException("当前构成单不是草稿，不能直接修改");
    }

    /** 修订号为零表示尚未保存构成单。 */
    static String compositionWritePermission(long revision) {
        return revision == 0 ? "rd:style-cut-composition:add" : "rd:style-cut-composition:edit";
    }

    /** 任何一层部件或裁剪关系保存成功后都推进同一个配置修订号。 */
    private void incrementCutCompositionRevision(Long styleId) {
        jdbc.update("UPDATE rd_style_cut_structure SET revision=revision+1,update_by=?,update_time=now() WHERE style_id=?",
            LoginHelper.getUserId(), styleId);
    }

    /** 对样式的读写复用款式分类数据范围；写操作另外拒绝已停用款式。 */
    private Map<String, Object> authorizedStyle(Long styleId, boolean requireEnabled) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT style_id::text AS id,internal_code AS "styleCode",style_name AS "styleName",
                   production_mode AS "productionMode",status,category_id
            FROM rd_style WHERE style_id=?
            """, styleId);
        if (rows.isEmpty()) throw new ServiceException("款式不存在或无权访问");
        Map<String, Object> style = rows.getFirst();
        if (!categories.categoryAllowed(((Number) style.get("category_id")).longValue())) throw new ServiceException("款式不存在或无权访问");
        if (!"single".equals(style.get("productionMode"))) throw new ServiceException("套装的部件和裁片须按每个子款分别维护");
        if (requireEnabled && !"0".equals(style.get("status"))) throw new ServiceException("已停用款式不能新增或修改裁剪构成");
        style.remove("category_id");
        return style;
    }

    /** 读取稳定关系ID、目录快照名称和分包组，供列表与画布共同显示。 */
    private Map<String, Object> readStructure(Long styleId, Map<String, Object> style) {
        Long revision = jdbc.queryForObject("SELECT COALESCE((SELECT revision FROM rd_style_cut_structure WHERE style_id=?),0)", Long.class, styleId);
        List<Map<String, Object>> parts = jdbc.queryForList("""
            SELECT p.id::text AS id,p.component_id::text AS "componentId",c.component_code AS code,
                   c.component_mnemonic_code AS "mnemonicCode",
                   c.component_name AS name,c.status,p.sort_order AS "sortOrder"
            FROM rd_style_cut_part p JOIN rd_component_catalog c ON c.component_id=p.component_id
            WHERE p.style_id=? ORDER BY p.sort_order,p.id
            """, styleId);
        for (Map<String, Object> part : parts) {
            long partId = Long.parseLong(part.get("id").toString());
            List<Map<String, Object>> types = jdbc.queryForList("""
                SELECT t.id::text AS id,t.cut_type_id::text AS "cutTypeId",c.cut_type_code AS code,
                       c.cut_type_mnemonic_code AS "mnemonicCode",
                       c.cut_type_name AS name,c.status,t.sort_order AS "sortOrder"
                FROM rd_style_cut_part_type t JOIN rd_cut_type c ON c.cut_type_id=t.cut_type_id
                WHERE t.style_part_id=? ORDER BY t.sort_order,t.id
                """, partId);
            for (Map<String, Object> type : types) {
                long typeId = Long.parseLong(type.get("id").toString());
                List<Map<String, Object>> bundles = jdbc.queryForList("""
                    SELECT id::text AS id,bundle_name AS name,sort_order AS "sortOrder"
                    FROM rd_style_cut_bundle WHERE style_part_type_id=? ORDER BY sort_order,id
                    """, typeId);
                for (Map<String, Object> bundle : bundles) {
                    bundle.put("pieces", jdbc.queryForList("""
                        SELECT p.id::text AS id,p.piece_id::text AS "pieceId",c.piece_code AS code,
                               c.piece_mnemonic_code AS "mnemonicCode",
                               c.piece_name AS name,c.status,p.piece_quantity AS quantity,
                               p.sort_order AS "sortOrder"
                        FROM rd_style_cut_piece p JOIN rd_pattern_piece_catalog c ON c.piece_id=p.piece_id
                        WHERE p.bundle_id=? ORDER BY p.sort_order,p.id
                        """, Long.parseLong(bundle.get("id").toString())));
                }
                type.put("bundles", bundles);
            }
            part.put("cutTypes", types);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        var headers = jdbc.queryForList("SELECT document_code,document_status FROM rd_style_cut_structure WHERE style_id=?", styleId);
        result.put("documentCode", headers.isEmpty() ? "" : headers.getFirst().get("document_code"));
        result.put("documentStatus", headers.isEmpty() ? "draft" : headers.getFirst().get("document_status"));
        result.put("style", style);
        result.put("revision", String.valueOf(revision));
        result.put("remark", jdbc.queryForObject("SELECT COALESCE((SELECT remark FROM rd_style_cut_structure WHERE style_id=?),'')", String.class, styleId));
        result.put("parts", parts);
        return result;
    }

    /** 按款式范围汇总前后构成，完整记录关系及名称，便于审计页面直接读懂变更。 */
    private Map<String, Object> structureAuditSnapshot(Long styleId) {
        Map<String, Object> style = authorizedStyle(styleId, false);
        Map<String, Object> tree = readStructure(styleId, style);
        return Map.of("修订号", tree.get("revision"), "部件构成", tree.get("parts"), "备注", tree.get("remark"));
    }

    private Map<Long, Long> existingParts(Long styleId) {
        Map<Long, Long> rows = new HashMap<>();
        jdbc.query("SELECT id,component_id FROM rd_style_cut_part WHERE style_id=? FOR UPDATE",
            (RowCallbackHandler) rs -> rows.put(rs.getLong(1), rs.getLong(2)), styleId);
        return rows;
    }

    private Map<Long, Long> existingTypes(Long styleId, Long partRelationId) {
        Map<Long, Long> rows = new HashMap<>();
        jdbc.query("""
            SELECT t.id,t.cut_type_id FROM rd_style_cut_part_type t JOIN rd_style_cut_part p ON p.id=t.style_part_id
            WHERE p.style_id=? AND p.id=? FOR UPDATE OF t
            """, (RowCallbackHandler) rs -> rows.put(rs.getLong(1), rs.getLong(2)), styleId, partRelationId);
        return rows;
    }

    private Map<Long, Long> existingBundles(Long styleId, Long typeRelationId) {
        Map<Long, Long> rows = new HashMap<>();
        jdbc.query("""
            SELECT b.id,b.style_part_type_id FROM rd_style_cut_bundle b
            JOIN rd_style_cut_part_type t ON t.id=b.style_part_type_id
            JOIN rd_style_cut_part p ON p.id=t.style_part_id WHERE p.style_id=? AND t.id=? FOR UPDATE OF b
            """, (RowCallbackHandler) rs -> rows.put(rs.getLong(1), rs.getLong(2)), styleId, typeRelationId);
        return rows;
    }

    private Map<Long, Long> existingPieces(Long typeRelationId) {
        Map<Long, Long> rows = new HashMap<>();
        jdbc.query("SELECT id,piece_id FROM rd_style_cut_piece WHERE style_part_type_id=? FOR UPDATE",
            (RowCallbackHandler) rs -> rows.put(rs.getLong(1), rs.getLong(2)), typeRelationId);
        return rows;
    }

    private long savePart(Long styleId, StylePartInput input, int sort, Map<Long, Long> existing) {
        if (input.id() == null) {
            return jdbc.queryForObject("""
                INSERT INTO rd_style_cut_part(style_id,component_id,sort_order,create_by)
                VALUES(?,?,?,?) RETURNING id
                """, Long.class, styleId, input.componentId(), sort, LoginHelper.getUserId());
        }
        if (!existing.containsKey(input.id())) throw new ServiceException("部件关系不属于当前款式，请刷新后重试");
        if (!Objects.equals(existing.get(input.id()), input.componentId())) {
            throw new ServiceException("已保存的部件关系不能直接替换部件，请移除后重新添加，以保留关系身份");
        }
        jdbc.update("UPDATE rd_style_cut_part SET sort_order=?,update_by=?,update_time=now() WHERE id=? AND style_id=?",
            sort, LoginHelper.getUserId(), input.id(), styleId);
        return input.id();
    }

    private long savePartType(Long partId, StylePartTypeInput input, int sort, Map<Long, Long> existing) {
        if (input.id() == null) {
            return jdbc.queryForObject("""
                INSERT INTO rd_style_cut_part_type(style_part_id,cut_type_id,sort_order,create_by)
                VALUES(?,?,?,?) RETURNING id
                """, Long.class, partId, input.cutTypeId(), sort, LoginHelper.getUserId());
        }
        if (!existing.containsKey(input.id())) throw new ServiceException("裁剪类型关系不属于当前部件，请刷新后重试");
        if (!Objects.equals(existing.get(input.id()), input.cutTypeId())) {
            throw new ServiceException("已保存的部件裁剪类型关系不能直接替换，请移除后重新添加，以保留关系身份");
        }
        jdbc.update("UPDATE rd_style_cut_part_type SET sort_order=?,update_by=?,update_time=now() WHERE id=? AND style_part_id=?",
            sort, LoginHelper.getUserId(), input.id(), partId);
        return input.id();
    }

    private long saveBundle(Long typeId, BundleInput input, int sort, Map<Long, Long> existing) {
        String name = input.name() == null ? "" : input.name().trim();
        if (name.length() > 100) throw new ServiceException("分包组名称不能超过100字");
        if (input.id() == null) {
            return jdbc.queryForObject("""
                INSERT INTO rd_style_cut_bundle(style_part_type_id,bundle_name,sort_order,create_by)
                VALUES(?,?,?,?) RETURNING id
                """, Long.class, typeId, name, sort, LoginHelper.getUserId());
        }
        if (!existing.containsKey(input.id())) throw new ServiceException("分包组不属于当前款式裁剪类型，请刷新后重试");
        jdbc.update("UPDATE rd_style_cut_bundle SET bundle_name=?,sort_order=?,update_by=?,update_time=now() WHERE id=? AND style_part_type_id=?",
            name, sort, LoginHelper.getUserId(), input.id(), typeId);
        return input.id();
    }

    private long savePiece(Long typeId, Long bundleId, PieceInput input, int sort, Map<Long, Long> existing) {
        if (input.id() == null) {
            return jdbc.queryForObject("""
                INSERT INTO rd_style_cut_piece(style_part_type_id,bundle_id,piece_id,piece_quantity,sort_order,create_by)
                VALUES(?,?,?,?,?,?) RETURNING id
                """, Long.class, typeId, bundleId, input.pieceId(), input.quantity(), sort, LoginHelper.getUserId());
        }
        if (!Objects.equals(existing.get(input.id()), input.pieceId())) throw new ServiceException("裁片关系不属于当前款式裁剪类型，请刷新后重试");
        jdbc.update("""
            UPDATE rd_style_cut_piece SET bundle_id=?,piece_quantity=?,sort_order=?,update_by=?,update_time=now()
            WHERE id=? AND style_part_type_id=?
            """, bundleId, input.quantity(), sort, LoginHelper.getUserId(), input.id(), typeId);
        return input.id();
    }

    /** 删除本次完整构成中遗漏的关系；未来存在实裁/报工引用时由外键阻止破坏历史。 */
    private void deleteRemoved(String table, String ownerColumn, Long ownerId, Set<Long> keepIds) {
        List<Long> existing = jdbc.queryForList("SELECT id FROM " + table + " WHERE " + ownerColumn + "=? FOR UPDATE", Long.class, ownerId);
        for (Long id : existing) {
            if (!keepIds.contains(id)) jdbc.update("DELETE FROM " + table + " WHERE id=?", id);
        }
    }

    private long nextId(CatalogKind type) {
        String sequence = switch (type) {
            case PART -> "rd_component_catalog_component_id_seq";
            case CUT_TYPE -> "rd_cut_type_cut_type_id_seq";
            case PIECE -> "rd_pattern_piece_catalog_piece_id_seq";
        };
        return jdbc.queryForObject("SELECT nextval('" + sequence + "')", Long.class);
    }

    /** 部件和裁片按配置的前缀及历史流水生成编码。 */
    private String nextCode(CatalogKind type) {
        if (type == CatalogKind.PIECE) {
            jdbc.execute("SELECT pg_advisory_xact_lock(" + PIECE_CODE_LOCK + ")");
            org.dromara.web.service.FoundationCodeHistory.lock(jdbc, "piece");
            PieceCodeRule rule = pieceCodeRule();
            if (!rule.enabled()) throw new ServiceException("裁片自动编码已关闭，请手动填写编码");
            java.math.BigInteger maximum = pieceMaximum(rule.prefix()).max(java.math.BigInteger.valueOf(rule.start() - 1));
            java.math.BigInteger next = maximum.add(java.math.BigInteger.ONE);
            String serial = next.toString();
            String code = rule.prefix() + "0".repeat(Math.max(0, rule.digits() - serial.length())) + serial;
            if (code.length() > 20) throw new ServiceException("裁片编码超过20位，请调整编码规则");
            storePieceMaximum(rule.prefix(), next);
            return code;
        }
        String scope = type == CatalogKind.PART ? "part" : "cut-type";
        org.dromara.web.service.FoundationCodeHistory.lock(jdbc, scope);
        if (type == CatalogKind.PART) {
            PieceCodeRule rule = partCodeRule();
            if (!rule.enabled()) throw new ServiceException("部件自动编码已关闭，请手动填写编码");
            return org.dromara.web.service.FoundationCodeHistory.next(jdbc, scope, rule.prefix(), rule.digits(), 20, rule.start());
        }
        return org.dromara.web.service.FoundationCodeHistory.next(jdbc, scope, "", 4, 20);
    }

    /** 以精确前缀识别数字后缀，合并现存资料与持久流水，兼容手工录入和不同补零宽度。 */
    private java.math.BigInteger pieceMaximum(String prefix) {
        java.math.BigInteger maximum = java.math.BigInteger.ZERO;
        var counters = jdbc.queryForList("SELECT last_number FROM rd_piece_code_counter WHERE prefix_key=lower(?)", java.math.BigDecimal.class, prefix);
        if (!counters.isEmpty()) maximum = counters.getFirst().toBigIntegerExact();
        for (String value : jdbc.queryForList("SELECT code FROM base_code_history WHERE scope_key='piece' UNION SELECT piece_code FROM rd_pattern_piece_catalog", String.class)) {
            if (value == null || !value.regionMatches(true, 0, prefix, 0, prefix.length())) continue;
            String suffix = value.substring(prefix.length());
            if (suffix.matches("[0-9]+")) maximum = maximum.max(new java.math.BigInteger(suffix));
        }
        return maximum;
    }

    private void storePieceMaximum(String prefix, java.math.BigInteger maximum) {
        jdbc.update("INSERT INTO rd_piece_code_counter(prefix_key,last_number) VALUES(lower(?),?) ON CONFLICT(prefix_key) DO UPDATE SET last_number=greatest(rd_piece_code_counter.last_number,excluded.last_number)", prefix, new java.math.BigDecimal(maximum));
    }

    /** 人工填写当前前缀的编码时也推进流水，确保后续自动编码不回到该序号之前。 */
    private void rememberPieceCode(String code) {
        jdbc.execute("SELECT pg_advisory_xact_lock(" + PIECE_CODE_LOCK + ")");
        org.dromara.web.service.FoundationCodeHistory.lock(jdbc, "piece");
        String prefix = pieceCodeRule().prefix();
        if (!code.regionMatches(true, 0, prefix, 0, prefix.length())) return;
        String suffix = code.substring(prefix.length());
        if (suffix.matches("[0-9]+")) storePieceMaximum(prefix, pieceMaximum(prefix).max(new java.math.BigInteger(suffix)));
    }

    /** 人工编码保留前导零，数据库唯一索引同时处理并发提交。 */
    private static String validateCatalogCode(CatalogKind type, String value) {
        String code = value == null ? "" : value.trim();
        if (type == CatalogKind.PIECE || type == CatalogKind.PART) {
            if (!code.matches("[A-Za-z0-9_.-]{1,20}")) throw new ServiceException(type.label + "编码须为1至20位字母、数字、点、下划线或短横线");
            return code;
        }
        if (!code.matches("[0-9]{4,20}")) throw new ServiceException("数字编码须为4至20位数字");
        return code;
    }

    private boolean codeExists(CatalogKind type, String code, Long excludeId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM " + type.table + " WHERE lower(" + type.codeColumn + ")=lower(?) AND (?::bigint IS NULL OR " + type.idColumn + "<>?))", Boolean.class, code, excludeId, excludeId));
    }

    /** 编码至少四位，超过四位后自然扩展，保留字符串前导零。 */
    static String formatNumericCode(long value) {
        if (value < 1) throw new ServiceException("数字编码序号必须大于零");
        return String.format(Locale.ROOT, "%04d", value);
    }

    /**
     * 依据 GB2312 拼音分区生成全名称首字母；每个汉字都参与，英文转大写，数字保留，标点忽略。
     * 遇到当前字符表无法映射的汉字或字母时明确报错，避免生成漏字助记码。
     */
    static String pinyinInitials(String name) {
        StringBuilder result = new StringBuilder();
        for (int offset = 0; offset < name.length();) {
            int codePoint = name.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (codePoint < 128 && Character.isLetterOrDigit(codePoint)) {
                result.append(Character.toUpperCase((char) codePoint));
            } else if (Character.isIdeographic(codePoint)) {
                byte[] bytes = new String(Character.toChars(codePoint)).getBytes(GB2312);
                if (bytes.length != 2) throw new ServiceException("名称含有无法转换为拼音首字母的汉字，请手工填写助记码");
                int code = ((bytes[0] & 0xff) << 8) | (bytes[1] & 0xff);
                boolean mapped = false;
                for (int i = PINYIN_INITIAL_BOUNDARIES.length - 1; i >= 0; i--) {
                    if (code >= PINYIN_INITIAL_BOUNDARIES[i]) {
                        result.append(Character.toUpperCase(PINYIN_INITIALS[i]));
                        mapped = true;
                        break;
                    }
                }
                if (!mapped) throw new ServiceException("名称含有无法转换为拼音首字母的汉字，请手工填写助记码");
            } else if (Character.isLetterOrDigit(codePoint)) {
                throw new ServiceException("名称含有暂不支持转换的字母，请手工填写助记码");
            }
        }
        if (result.isEmpty()) throw new ServiceException("名称至少需要一个汉字、英文字母或数字才能生成助记码");
        return result.toString();
    }

    /** 新增留空时生成全名助记码；修改时省略字段保留旧值，显式留空表示按名称重新生成。 */
    static String resolveMnemonic(String input, String name, String existing) {
        if (input == null && existing != null && !existing.isBlank()) return existing;
        String value = input == null ? "" : input.trim();
        if (value.isEmpty()) return pinyinInitials(name);
        String normalized = value.toUpperCase(Locale.ROOT);
        if (normalized.length() > 100 || !normalized.matches("[A-Z0-9]+")) {
            throw new ServiceException("助记码仅允许100位以内的英文字母和数字");
        }
        return normalized;
    }

    private boolean nameExists(CatalogKind type, String name, Long excludeId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM " + type.table + " WHERE lower(" + type.nameColumn
            + ")=lower(?) AND (?::bigint IS NULL OR " + type.idColumn + "<>?))", Boolean.class, name, excludeId, excludeId));
    }

    private long referenceCount(CatalogKind type, Long id) {
        String sql = switch (type) {
            case PART -> "SELECT count(*) FROM rd_style_cut_part WHERE component_id=?";
            case CUT_TYPE -> "SELECT count(*) FROM rd_style_cut_part_type WHERE cut_type_id=?";
            case PIECE -> "SELECT count(*) FROM rd_style_cut_piece WHERE piece_id=?";
        };
        return jdbc.queryForObject(sql, Long.class, id);
    }

    private Map<String, Object> catalogSnapshot(CatalogKind type, Long id, boolean lock) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT " + type.codeColumn + " AS \"数字编码\"," + type.mnemonicColumn
            + " AS \"助记码\"," + type.nameColumn
            + " AS \"名称\",status AS \"状态\",sort_order AS \"排序\",remark AS \"备注\" FROM " + type.table + " WHERE " + type.idColumn + "=?"
            + (lock ? " FOR UPDATE" : ""), id);
        return rows.isEmpty() ? Map.of() : rows.getFirst();
    }

    private String catalogName(CatalogKind type, Long id) {
        List<String> values = jdbc.queryForList("SELECT " + type.nameColumn + " FROM " + type.table + " WHERE " + type.idColumn + "=?", String.class, id);
        if (values.isEmpty()) throw new ServiceException(type.label + "资料不存在");
        return values.getFirst();
    }

    /** 允许停用的原关系保留；新增或切换到其他目录记录时只允许引用启用项。 */
    private void requireSelectableCatalog(CatalogKind type, Long id, boolean unchangedReference) {
        List<String> statuses = jdbc.queryForList("SELECT status FROM " + type.table + " WHERE " + type.idColumn + "=?", String.class, id);
        if (statuses.isEmpty()) throw new ServiceException(type.label + "资料不存在");
        if (!"0".equals(statuses.getFirst()) && !unchangedReference) throw new ServiceException(type.label + "已停用，不能新增引用");
    }

    private static int maxNameLength(CatalogKind type) {
        return type == CatalogKind.PIECE ? 100 : 80;
    }

    private static String validateName(String value, String label, int maxLength) {
        String result = value == null ? "" : value.trim();
        if (result.isEmpty() || result.length() > maxLength) throw new ServiceException(label + "名称必填且不能超过" + maxLength + "字");
        return result;
    }

    private static int validateSort(Integer value) {
        if (value != null && (value < 0 || value > 1_000_000)) throw new ServiceException("排序值必须在0至1000000之间");
        return value == null ? 0 : value;
    }

    private static int normalizedSort(Integer value, int fallback) {
        return value == null ? fallback : validateSort(value);
    }

    private static String validateRemark(String value) {
        String result = value == null ? "" : value.trim();
        if (result.length() > 500) throw new ServiceException("备注不能超过500字");
        return result;
    }

}
