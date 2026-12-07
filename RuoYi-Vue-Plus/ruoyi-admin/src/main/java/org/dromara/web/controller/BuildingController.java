/*
 * 文件用途：为织云 ERP 的厂房档案接口提供服务端 HTTP 接口。
 * 文件版本：1.1.0
 * 功能目的：为织云 ERP 的厂房档案接口提供服务端 HTTP 接口。
 * 设计思路：控制器承接请求契约和权限入口，业务流程由服务层承载；写操作维护事务与审计。
 * 实现方法：按授权范围筛选建筑及用途选项；业务参数保存分类类型 ID，读取时校验当前人员的可用类型。
 * 关键约束：接口权限、数据范围、异常和审计须与 API 契约一致。
 * 依赖与引用：Docs/API/API文档.md；Docs/规范/开发规范.md；Docs/项目记录/功能实现状态.md
 * 初始开发人员：JY（织云项目自研内容）
 * 初始开发时间：待追溯（不以补录时间代替原始开发时间）
 * 当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
 * 最近修改人员：Codex（智能体）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-07
 * 修改标记：ZY-ERP-20261207-兼容默认分类类型首次配置及全部授权分类
 * 最近测试时间：2026-12-07
 * 测试人员：Codex（智能体）
 * 测试状态：后端定向测试及打包通过
 * 测试范围与记录位置：Docs/项目记录/测试与验收清单.md
 */
package org.dromara.web.controller;

import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.system.domain.DefaultCategoryScheme;
import org.dromara.system.domain.SysConfig;
import org.dromara.system.mapper.SysConfigMapper;
import org.dromara.web.service.CategoryAccessService;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.constant.CacheNames;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.redis.utils.CacheUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 建筑档案管理（物理资产/固定资产，非部门）。
 * 口径（2026-10-25 定稿）：建筑=一栋楼/固定资产（面积/楼层/地址/建成年份），是"地"；
 *   部门(车间/组)=管人的组织，是"人"，坐落在建筑里。用途使用分类管理中的节点。
 *   组织关联继续使用 sys_org.building_id 指向建筑主键。
 * 表：sys_building。基础字段（编号/名称/楼层/占地/建筑面积/地址/建成年份/状态/备注）。
 *
 * @author 织云ERP
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/system/building")
public class BuildingController {

    static final String DEFAULT_CATEGORY_KEY = "system.building.defaultCategoryScheme";
    private static final String BUILDING_FIELDS = """
        SELECT b.plant_id,b.category_id::text AS category_id,coalesce(c.category_name,b.building_type) AS building_type,
               b.plant_code,b.plant_name,b.floor_info,b.land_area,b.building_area,b.address,b.built_year,
               b.status,b.remark,b.del_flag,b.create_by,b.create_time,b.update_by,b.update_time
        """;
    private static final String BUILDING_FROM = " FROM sys_building b LEFT JOIN base_category c ON c.category_id=b.category_id";

    private final JdbcTemplate jdbcTemplate;
    private final CategoryAccessService categories;
    private final SysConfigMapper configMapper;

    /**
     * 查询建筑列表并返回占用车间数；状态筛选与档案状态字典0/1/2一致，避免维修状态无法筛选。
     * Query buildings with their workshop counts; accept the persisted 0/1/2 lifecycle values.
     */
    @SaCheckPermission("system:building:list")
    @GetMapping("/list")
    public R<List<Map<String, Object>>> list(@RequestParam(required = false) String keyword,
                                             @RequestParam(required = false) String buildingType,
                                             @RequestParam(required = false) String status,
                                             @RequestParam(required = false) Long categoryId,
                                             @RequestParam(required = false) Long schemeId) {
        if (schemeId != null && schemeId <= 0) return R.fail("建筑分类类型编号无效");
        String statusFilter = status == null ? "" : status.trim();
        if (!statusFilter.isEmpty() && !java.util.Set.of("0", "1", "2").contains(statusFilter)) {
            return R.fail("建筑状态筛选只能是0（在用）、1（闲置）或2（维修）");
        }
        // 分类授权先于筛选和统计生效。旧接口按用途名称筛选时也只返回已授权建筑。
        StringBuilder sql = new StringBuilder(BUILDING_FIELDS
            + ", (SELECT count(*) FROM sys_org d WHERE d.building_id=b.plant_id AND d.del_flag='0') AS org_count"
            + BUILDING_FROM + " WHERE b.del_flag='0' AND ");
        List<Object> args = new ArrayList<>();
        categories.appendScope(sql, args, "b.category_id", categories.scope());
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (b.plant_code LIKE ? OR b.plant_name LIKE ? OR b.address LIKE ?)");
            String kw = "%" + keyword.trim() + "%";
            args.add(kw); args.add(kw); args.add(kw);
        }
        if (categoryId != null) {
            if (categoryId <= 0) return R.fail("建筑用途分类ID无效");
            sql.append(" AND b.category_id = ?");
            args.add(categoryId);
        } else if (buildingType != null && !buildingType.isBlank()) {
            sql.append(" AND coalesce(c.category_name,b.building_type) = ?");
            args.add(buildingType.trim());
        }
        if (schemeId != null) {
            sql.append(" AND c.scheme_id = ?");
            args.add(schemeId);
        }
        if (!statusFilter.isEmpty()) {
            sql.append(" AND b.status = ?");
            args.add(statusFilter);
        }
        sql.append(" ORDER BY coalesce(c.category_name,b.building_type), b.plant_id");
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), args.toArray());
        return R.ok(rows);
    }

    /** 返回当前员工可见的节点及树形路径，保留既有选项接口的数组结构。 */
    @SaCheckPermission("system:building:list")
    @GetMapping("/category-options")
    public R<List<?>> categoryOptions() {
        return R.ok(buildingCategoryOptions());
    }

    private List<?> buildingCategoryOptions() {
        return (List<?>) categories.options().get("rows");
    }

    public record CategoryScheme(String value, String label) {}

    public record DefaultCategory(String schemeId, boolean unavailable, List<?> options, List<CategoryScheme> schemes, boolean configured) {}

    /** 返回可用分类类型及其可见节点。默认类型无可用节点时回退到人员授权范围。 */
    @SaCheckPermission(value = {"system:config:list", "system:building:list"}, mode = SaMode.OR)
    @GetMapping("/default-category")
    public R<DefaultCategory> defaultCategory() {
        List<?> options = buildingCategoryOptions();
        List<CategoryScheme> schemes = categorySchemes(options);
        DefaultCategoryScheme setting = DefaultCategoryScheme.from(defaultCategoryValue(findDefaultCategoryConfig()));
        String schemeId = setting.schemeId();
        boolean unavailable = !schemeId.isEmpty() && schemes.stream().noneMatch(scheme -> schemeId.equals(scheme.value()));
        return R.ok(new DefaultCategory(unavailable ? "" : schemeId, unavailable, options, schemes, setting.configured()));
    }

    /** 保存建筑档案使用的默认分类类型，空字符串表示清除，日志记录前后类型。 */
    @SaCheckPermission("system:config:edit")
    @Log(title = "建筑默认分类类型", businessType = BusinessType.UPDATE)
    @Transactional(rollbackFor = Exception.class)
    @PostMapping("/default-category")
    public R<Void> updateDefaultCategory(@RequestBody Map<String, Object> body) {
        if (!(body.get("schemeId") instanceof String submitted)) {
            return R.fail("请提交分类类型ID，清除默认分类类型时提交空字符串");
        }
        String schemeId = submitted.trim();
        // 参数键可能尚无记录，事务锁也覆盖不同管理员同时首次选择不同分类类型的情况。
        jdbcTemplate.queryForObject("SELECT pg_advisory_xact_lock(hashtext(?))", Object.class, DEFAULT_CATEGORY_KEY);
        SysConfig config = findDefaultCategoryConfig();
        String oldValue = defaultCategoryValue(config);
        if (Boolean.TRUE.equals(body.get("initialOnly")) && DefaultCategoryScheme.from(oldValue).configured()) {
            return R.fail(409, "默认分类类型已设置，已加载当前配置");
        }
        List<CategoryScheme> schemes = categorySchemes(buildingCategoryOptions());
        if (!schemeId.isEmpty() && schemes.stream().noneMatch(scheme -> schemeId.equals(scheme.value()))) {
            return R.fail("请选择启用且有可用分类的分类类型");
        }
        String value = DefaultCategoryScheme.storedValue(schemeId);
        if (oldValue.equals(value)) return R.ok();

        if (config == null) {
            config = new SysConfig();
            config.setConfigName("建筑默认分类类型");
            config.setConfigKey(DEFAULT_CATEGORY_KEY);
            config.setConfigValue(value);
            config.setConfigType("Y");
            config.setRemark("建筑档案默认分类类型，可选择全部授权分类");
            configMapper.insert(config);
        } else {
            config.setConfigValue(value);
            configMapper.updateById(config);
        }
        BusinessAudit.record("修改建筑默认分类类型", DEFAULT_CATEGORY_KEY, "参数名称",
            Map.of("参数名称", "建筑默认分类类型", "默认分类类型", schemeAuditLabel(schemes, oldValue)),
            Map.of("参数名称", "建筑默认分类类型", "默认分类类型", schemeAuditLabel(schemes, value)));
        CacheUtils.evict(CacheNames.SYS_CONFIG, DEFAULT_CATEGORY_KEY);
        return R.ok();
    }

    private SysConfig findDefaultCategoryConfig() {
        return configMapper.selectOne(Wrappers.<SysConfig>lambdaQuery()
            .eq(SysConfig::getConfigKey, DEFAULT_CATEGORY_KEY));
    }

    private static String defaultCategoryValue(SysConfig config) {
        return config == null ? "" : Objects.toString(config.getConfigValue(), "").trim();
    }

    /** 由实际可用的分类节点汇总类型，避免将仅作路径展示的祖先当成可用类型。 */
    private static List<CategoryScheme> categorySchemes(List<?> options) {
        Map<String, CategoryScheme> schemes = new java.util.LinkedHashMap<>();
        for (Object option : options) {
            if (option instanceof Map<?, ?> node && Boolean.TRUE.equals(node.get("selectable"))) {
                String id = node.get("schemeId").toString();
                schemes.putIfAbsent(id, new CategoryScheme(id, node.get("schemeName").toString()));
            }
        }
        return List.copyOf(schemes.values());
    }

    private static String schemeAuditLabel(List<CategoryScheme> schemes, String stored) {
        DefaultCategoryScheme setting = DefaultCategoryScheme.from(stored);
        if (!setting.configured()) return "未设置";
        String id = setting.schemeId();
        if (id.isEmpty()) return "全部授权分类类型";
        return schemes.stream().filter(scheme -> id.equals(scheme.value()))
            .findFirst().map(scheme -> scheme.label() + "（" + id + "）").orElse("不可用分类类型 " + id);
    }

    /** 查询单栋建筑档案，包含用途、面积、楼层和地址信息。 / Read one building with its usage, area, floor and address details. */
    // 查看权限覆盖详情；保留历史 query 授权，且详情和列表一样排除已删除记录。
    @SaCheckPermission(value = {"system:building:list", "system:building:query"}, mode = cn.dev33.satoken.annotation.SaMode.OR)
    @GetMapping("/{plantId}")
    public R<Map<String, Object>> getInfo(@PathVariable Long plantId) {
        StringBuilder sql = new StringBuilder(BUILDING_FIELDS + BUILDING_FROM + " WHERE b.plant_id=? AND b.del_flag='0' AND ");
        List<Object> params = new ArrayList<>(List.of(plantId));
        categories.appendScope(sql, params, "b.category_id", categories.scope());
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql.toString(), params.toArray());
        return rows.isEmpty() ? R.fail("建筑不存在或无权查看") : R.ok(rows.getFirst());
    }

    /**
     * 新增建筑。
     * body: categoryId、plantCode、plantName(必填)、floorInfo、landArea、buildingArea、address、builtYear、status、remark
     */
    @SaCheckPermission("system:building:add")
    @Log(title = "建筑档案", businessType = BusinessType.INSERT)
    @org.springframework.transaction.annotation.Transactional
    @PostMapping
    public R<Void> add(@RequestBody Map<String, Object> body) {
        String name = str(body.get("plantName"));
        if (name == null || name.isBlank()) {
            return R.fail("建筑名称不能为空");
        }
        Usage usage = resolveUsage(body, null);
        if (usage == null) return R.fail("请选择有权使用且已启用的建筑用途分类");
        Long plantId = System.currentTimeMillis();
        jdbcTemplate.update(
            "INSERT INTO sys_building (plant_id, category_id, building_type, plant_code, plant_name, floor_info, land_area, building_area, " +
            "  address, built_year, status, remark, del_flag, create_time) " +
            "VALUES (?,?,?,?,?,?,?,?,?,?::int,?,?,'0',now())",
            plantId, usage.id(), usage.name(), str(body.get("plantCode")), name, str(body.get("floorInfo")),
            body.get("landArea"), body.get("buildingArea"), str(body.get("address")),
            body.get("builtYear"), str(body.getOrDefault("status", "0")), str(body.get("remark")));
        BusinessAudit.record("新增建筑",plantId,"名称",java.util.Map.of(),auditSnapshot(plantId));
        return R.ok();
    }

    /** 更新建筑档案并记录前后快照供业务审计。 / Update a building and retain before/after snapshots for business audit. */
    @SaCheckPermission("system:building:edit")
    @Log(title = "建筑档案", businessType = BusinessType.UPDATE)
    @org.springframework.transaction.annotation.Transactional
    @PutMapping
    public R<Void> edit(@RequestBody Map<String, Object> body) {
        Object idRaw = body.get("plantId");
        if (!(idRaw instanceof Number)) {
            return R.fail("建筑ID不能为空");
        }
        Long plantId = ((Number) idRaw).longValue();
        String name = str(body.get("plantName"));
        if (name == null || name.isBlank()) {
            return R.fail("建筑名称不能为空");
        }
        Map<String, Object> current = lockAccessibleBuilding(plantId);
        if (current == null) return R.fail("建筑不存在或无权修改");
        Long previous = (Long) current.get("category_id");
        Usage usage = resolveUsage(body, previous);
        if (usage == null) return R.fail("请选择有权使用且已启用的建筑用途分类");
        var auditBefore = auditSnapshot(plantId);
        jdbcTemplate.update(
            "UPDATE sys_building SET category_id=?, building_type=?, plant_code=?, plant_name=?, floor_info=?, land_area=?, building_area=?, " +
            "  address=?, built_year=?::int, status=?, remark=?, update_time=now() WHERE plant_id=?",
            usage.id(), usage.name(), str(body.get("plantCode")), name, str(body.get("floorInfo")),
            body.get("landArea"), body.get("buildingArea"), str(body.get("address")),
            body.get("builtYear"), str(body.getOrDefault("status", "0")), str(body.get("remark")), plantId);
        BusinessAudit.record("修改建筑",plantId,"名称",auditBefore,auditSnapshot(plantId));
        return R.ok();
    }

    /** 软删除未被车间使用的建筑；仍有关联时拒绝删除以保护组织数据。 / Soft-delete only unused buildings and preserve linked organization data. */
    @SaCheckPermission("system:building:remove")
    @Log(title = "建筑档案", businessType = BusinessType.DELETE)
    @org.springframework.transaction.annotation.Transactional
    @DeleteMapping("/{plantId}")
    public R<Void> remove(@PathVariable Long plantId) {
        if (lockAccessibleBuilding(plantId) == null) return R.fail("建筑不存在或无权删除");
        Long used = jdbcTemplate.queryForObject(
            "SELECT count(*) FROM sys_org WHERE building_id=? AND del_flag='0'", Long.class, plantId);
        if (used != null && used > 0) {
            return R.fail("该建筑下还关联着车间/部门，先解除关联再删除");
        }
        var auditBefore = auditSnapshot(plantId);
        jdbcTemplate.update("UPDATE sys_building SET del_flag='1', update_time=now() WHERE plant_id=?", plantId);
        BusinessAudit.record("删除建筑",plantId,"名称",auditBefore,auditSnapshot(plantId));
        return R.ok();
    }

    /** 先按人员分类范围锁定建筑，再执行业务检查，防止利用写接口绕过目录权限。 */
    private Map<String, Object> lockAccessibleBuilding(Long id) {
        StringBuilder sql = new StringBuilder("SELECT b.category_id FROM sys_building b WHERE b.plant_id=? AND b.del_flag='0' AND ");
        List<Object> args = new ArrayList<>(List.of(id));
        categories.appendScope(sql, args, "b.category_id", categories.scope());
        return jdbcTemplate.queryForList(sql.append(" FOR UPDATE").toString(), args.toArray()).stream().findFirst().orElse(null);
    }

    private record Usage(Long id, String name) {}

    /** 使用稳定节点 ID 保存。旧名称仅在授权范围内匹配唯一节点，优先保留历史引用。 */
    private Usage resolveUsage(Map<String, Object> body, Long previous) {
        Object submitted = body.get("categoryId");
        String legacy = Objects.toString(body.get("buildingType"), "").trim();
        Long id = null;
        if (submitted != null && !submitted.toString().isBlank()) {
            try {
                id = Long.valueOf(submitted.toString());
            } catch (NumberFormatException ignored) {
                return null;
            }
            if (id <= 0) return null;
        }
        List<Map<String, Object>> matches;
        if (id != null || legacy.isEmpty()) {
            Long selected = id != null ? id : previous;
            if (selected == null) return null;
            matches = jdbcTemplate.queryForList("""
                SELECT category_id,category_name,scheme_id FROM base_category
                WHERE category_id=? AND del_flag='0'
                """, selected);
        } else {
            // 旧编辑请求优先保留原同名节点，避免多个类型的同名用途引起重分类。
            matches = jdbcTemplate.queryForList("""
                SELECT category_id,category_name,scheme_id FROM base_category
                WHERE lower(category_name)=lower(?) AND del_flag='0'
                """, legacy).stream().filter(row -> categories.categoryAllowed((Long) row.get("category_id"))).toList();
            var retained = matches.stream().filter(row -> Objects.equals(row.get("category_id"), previous)).findFirst();
            if (retained.isPresent()) matches = List.of(retained.get());
        }
        if (matches.size() != 1) return null;
        Map<String, Object> match = matches.getFirst();
        Long matchedId = (Long) match.get("category_id");
        // 使用实际所属分类类型的锁与分类维护串行，原分类保留和重新选择分别校验。
        if (jdbcTemplate.queryForList("SELECT scheme_id FROM base_category_scheme WHERE scheme_id=? AND del_flag='0' FOR SHARE",
            match.get("scheme_id")).isEmpty()) return null;
        if (!categories.categoryAllowed(matchedId) ||
            (!Objects.equals(previous, matchedId) && !categories.categoryIsActive(matchedId))) return null;
        return new Usage(matchedId, match.get("category_name").toString());
    }

    /**
     * 将请求值转换为可空字符串；保留数字文本，供表单与审计字段统一处理。
     * Convert a request value to a nullable string while preserving numeric text for form and audit handling.
     */
    private String str(Object o) {
        if (o == null) return null;
        return o instanceof Number ? o.toString() : String.valueOf(o);
    }
    /** 截取用途 ID 与当时名称，改分类时可查看实际前后归属。 */
    private Map<String,Object> auditSnapshot(Long id) {
        return BusinessAudit.snapshot(jdbcTemplate, """
            SELECT b.plant_name AS "名称",b.category_id::text AS "用途分类ID",
                   coalesce(c.category_name,b.building_type) AS "建筑用途",b.plant_code AS "建筑编码",
                   b.floor_info AS "楼层",b.land_area AS "占地面积",b.building_area AS "建筑面积",
                   b.address AS "地址",b.built_year AS "建成年份",b.status AS "状态",b.remark AS "备注",b.del_flag AS "删除标记"
            """ + BUILDING_FROM + " WHERE b.plant_id=?", id);
    }
}
