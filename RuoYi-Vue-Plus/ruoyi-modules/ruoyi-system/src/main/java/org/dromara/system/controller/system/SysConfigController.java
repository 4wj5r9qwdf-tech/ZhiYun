/*
 * 文件用途：承载织云 ERP 对上游框架“SysConfigController”能力的项目扩展或适配。
 * 文件版本：1.0.0
 * 功能目的：承载织云 ERP 对上游框架“SysConfigController”能力的项目扩展或适配。
 * 设计思路：保留上游框架结构和原版权，仅在必要扩展点接入织云组织、权限、审批、审计或 AI 契约。
 * 实现方法：沿用既有框架接口和服务，在本项目改动处完成适配；具体影响以关联任务和代码为准。
 * 关键约束：必须保留原作者和许可证声明；JY 仅登记实际项目改造责任。
 * 依赖与引用：Docs/规范/开发规范.md；Docs/规范/多人协作与任务交接.md；Docs/项目记录/功能实现状态.md
 * 初始开发人员：上游原作者/许可证：保留源文件既有声明；本项目改造责任人：JY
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
package org.dromara.system.controller.system;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.PageResult;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.constant.CacheNames;
import org.dromara.common.excel.utils.ExcelBuilder;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.redis.annotation.RepeatSubmit;
import org.dromara.common.web.core.BaseController;
import org.dromara.system.domain.bo.SysConfigBo;
import org.dromara.system.domain.vo.SysConfigVo;
import org.dromara.system.domain.DefaultCategoryScheme;
import org.dromara.system.domain.SysConfig;
import org.dromara.system.mapper.SysConfigMapper;
import org.dromara.system.service.ISysConfigService;
import org.dromara.common.redis.utils.CacheUtils;
import org.dromara.common.json.utils.JsonUtils;
import org.springframework.validation.annotation.Validated;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 参数配置 信息操作处理
 *
 * @author Lion Li
 */
@Validated
@RequiredArgsConstructor
@RestController
@RequestMapping("/system/config")
public class SysConfigController extends BaseController {
    public static final String STYLE_SKU_CODE_MODE = "rd.style.sku.codeMode";

    private final ISysConfigService configService;
    private final SysConfigMapper configMapper;
    private final JdbcTemplate jdbcTemplate;

    /** 独立读取 SKU 参数，避免受框架参数列表分页影响。 */
    @SaCheckPermission("system:config:list")
    @GetMapping("/style-sku-code-mode")
    public R<Map<String,String>> styleSkuCodeMode() {
        SysConfig config = configMapper.selectOne(new LambdaQueryWrapper<SysConfig>()
            .eq(SysConfig::getConfigKey, STYLE_SKU_CODE_MODE));
        if (config == null) return R.fail("未找到成品 SKU 自动编码参数，请先执行数据库迁移");
        return R.ok(Map.of("mode",Objects.toString(config.getConfigValue(),"")));
    }

    /** 只更新后续批量发码使用的模式，现有 SKU 保留原码。 */
    @SaCheckPermission("system:config:edit")
    @Log(title = "成品 SKU 自动编码", businessType = BusinessType.UPDATE)
    @PostMapping("/style-sku-code-mode")
    public R<Void> updateStyleSkuCodeMode(@RequestBody Map<String,String> input) {
        String mode = Objects.toString(input.get("mode"), "");
        if (!Set.of("sequence","styleSpec").contains(mode)) return R.fail("成品 SKU 编码模式无效");
        boolean updated = configMapper.lambdaUpdate().set(SysConfig::getConfigValue, mode)
            .eq(SysConfig::getConfigKey, STYLE_SKU_CODE_MODE).update();
        if (!updated) return R.fail("未找到成品 SKU 自动编码参数，请先执行数据库迁移");
        CacheUtils.evict(CacheNames.SYS_CONFIG, STYLE_SKU_CODE_MODE);
        return R.ok();
    }

    /**
     * 分页查询参数配置列表。
     *
     * @param config    查询条件
     * @param pageQuery 分页参数
     * @return 参数配置分页结果
     */
    @SaCheckPermission("system:config:list")
    @GetMapping("/list")
    public R<PageResult<SysConfigVo>> list(SysConfigBo config, PageQuery pageQuery) {
        return R.ok(configService.selectPageConfigList(config, pageQuery));
    }

    /**
     * 导出参数配置列表。
     *
     * @param config   查询条件
     * @param response HTTP 响应
     */
    @Log(title = "参数管理", businessType = BusinessType.EXPORT)
    @SaCheckPermission("system:config:export")
    @PostMapping("/export")
    public void export(SysConfigBo config, HttpServletResponse response) {
        List<SysConfigVo> list = configService.selectConfigList(config);
        ExcelBuilder.of(list, SysConfigVo.class).sheetName("参数数据").toResponse(response);
    }

    /**
     * 根据参数编号获取详细信息
     *
     * @param configId 参数ID
     * @return 参数配置详情
     */
    @SaCheckPermission("system:config:query")
    @GetMapping(value = "/{configId}")
    public R<SysConfigVo> getInfo(@PathVariable Long configId) {
        return R.ok(configService.selectConfigById(configId));
    }

    /**
     * 根据参数键名查询参数值
     *
     * @param configKey 参数Key
     * @return 参数值
     */
    @GetMapping(value = "/configKey/{configKey}")
    public R<String> getConfigKey(@PathVariable String configKey) {
        return R.data(configService.selectConfigByKey(configKey));
    }

    /**
     * 新增参数配置。
     *
     * @param config 参数配置
     * @return 操作结果
     */
    @SaCheckPermission("system:config:add")
    @Log(title = "参数管理", businessType = BusinessType.INSERT)
    @RepeatSubmit()
    @PostMapping
    public R<Void> add(@Validated @RequestBody SysConfigBo config) {
        if (!configService.checkConfigKeyUnique(config)) {
            return R.fail("新增参数'" + config.getConfigName() + "'失败，参数键名已存在");
        }
        configService.insertConfig(config);
        return R.ok();
    }

    /**
     * 修改参数配置。
     *
     * @param config 参数配置
     * @return 操作结果
     */
    @SaCheckPermission("system:config:edit")
    @Log(title = "参数管理", businessType = BusinessType.UPDATE)
    @RepeatSubmit()
    @PutMapping
    public R<Void> edit(@Validated @RequestBody SysConfigBo config) {
        if (!configService.checkConfigKeyUnique(config)) {
            return R.fail("修改参数'" + config.getConfigName() + "'失败，参数键名已存在");
        }
        configService.updateConfig(config);
        return R.ok();
    }

    /**
     * 根据参数键名修改参数配置。
     *
     * @param config 参数配置
     * @return 操作结果
     */
    @SaCheckPermission("system:config:edit")
    @Log(title = "参数管理", businessType = BusinessType.UPDATE)
    @RepeatSubmit()
    @PutMapping("/updateByKey")
    public R<Void> updateByKey(@RequestBody SysConfigBo config) {
        configService.updateConfig(config);
        return R.ok();
    }

    /** 只更新尺码自动编码规则值，避免通用参数接口覆盖同一配置记录的其他字段。 / Update only the size-code rule so the generic config editor cannot overwrite unrelated fields. */
    @SaCheckPermission("system:config:edit")
    @Log(title = "尺码自动编码规则", businessType = BusinessType.UPDATE)
    @PostMapping("/size-code-rule")
    public R<Void> updateSizeCodeRule(@RequestBody Map<String, Object> rule) {
        Object enabled = rule.get("enabled");
        Object prefix = rule.get("prefix");
        Object digits = rule.get("digits");
        if (!(enabled instanceof Boolean) || !(prefix instanceof String prefixValue)
            || prefixValue.isBlank() || prefixValue.trim().length() > 30
            || !(digits instanceof Number number) || number.intValue() < 1 || number.intValue() > 10
            || number.doubleValue() != number.intValue()) {
            return R.fail("尺码自动编码规则无效，请检查开关、前缀和数字位数");
        }
        try {
            String value = JsonUtils.toJsonString(Map.of(
                "enabled", enabled, "prefix", prefixValue.trim(), "digits", number.intValue()));
            boolean updated = configMapper.lambdaUpdate()
                .set(SysConfig::getConfigValue, value)
                .eq(SysConfig::getConfigKey, "system.code.size")
                .update();
            if (!updated) return R.fail("未找到尺码自动编码规则参数");
            CacheUtils.evict(CacheNames.SYS_CONFIG, "system.code.size");
            return R.ok();
        } catch (Exception e) {
            return R.fail("保存尺码自动编码规则失败");
        }
    }

    /** 只更新尺码组编码规则值，保留参数记录的其他业务元数据。 / Update only the size-group code rule and preserve the remaining config metadata. */
    @SaCheckPermission("system:config:edit")
    @Log(title = "尺码组自动编码规则", businessType = BusinessType.UPDATE)
    @Transactional(rollbackFor = Exception.class)
    @PostMapping("/size-group-code-rule")
    public R<Void> updateSizeGroupCodeRule(@RequestBody Map<String, Object> rule) {
        Object enabled = rule.get("enabled");
        Object prefix = rule.get("prefix");
        Object digits = rule.get("digits");
        if (!(enabled instanceof Boolean) || !(prefix instanceof String prefixValue)
            || prefixValue.isBlank() || prefixValue.trim().length() > 30
            || !(digits instanceof Number number) || number.intValue() < 1 || number.intValue() > 10
            || number.doubleValue() != number.intValue()) {
            return R.fail("尺码组自动编码规则无效，请检查开关、前缀和数字位数");
        }
        try {
            String value = JsonUtils.toJsonString(Map.of(
                "enabled", enabled, "prefix", prefixValue.trim(), "digits", number.intValue()));
            boolean updated = configMapper.lambdaUpdate()
                .set(SysConfig::getConfigValue, value)
                .eq(SysConfig::getConfigKey, "system.code.sizeGroup")
                .update();
            if (!updated) {
                SysConfig config = new SysConfig();
                config.setConfigName("尺码组自动编码规则");
                config.setConfigKey("system.code.sizeGroup");
                config.setConfigValue(value);
                config.setConfigType("Y");
                config.setRemark("尺码组自动编码开关、编号前缀及数字位数");
                configMapper.insert(config);
            }
            CacheUtils.evict(CacheNames.SYS_CONFIG, "system.code.sizeGroup");
            return R.ok();
        } catch (Exception e) {
            return R.fail("保存尺码组自动编码规则失败");
        }
    }

    /** 保存库区、货架和货位的层级编码规则，并使参数缓存与业务审计保持同步。 / Save hierarchical location-code rules and synchronize config cache and audit. */
    @SaCheckPermission("system:config:edit")
    @Log(title = "仓库布局编码规则", businessType = BusinessType.UPDATE)
    @Transactional(rollbackFor = Exception.class)
    @PostMapping("/warehouse-layout-code-rule")
    public R<Void> updateWarehouseLayoutCodeRule(@RequestBody Map<String, Object> rule) {
        Object enabled = rule.get("enabled");
        if (!(enabled instanceof Boolean)) return R.fail("仓库布局编码规则开关无效");
        Map<String, Object> saved = new java.util.LinkedHashMap<>();
        saved.put("enabled", enabled);
        for (String level : List.of("zone", "rack", "bin")) {
            Object prefix = rule.get(level + "Prefix"), digits = rule.get(level + "Digits");
            if (!(prefix instanceof String text) || !text.matches("[A-Za-z0-9]{1,8}")
                || !(digits instanceof Number number) || number.intValue() < 1 || number.intValue() > 6
                || number.doubleValue() != number.intValue()) {
                return R.fail("库区、货架和货位前缀须为1到8位字母或数字，序号位数须为1到6位");
            }
            saved.put(level + "Prefix", text.toUpperCase(java.util.Locale.ROOT));
            saved.put(level + "Digits", number.intValue());
        }
        try {
            String configKey = "inventory.warehouseLayout.codeRule";
            SysConfig previous = configMapper.selectOne(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey, configKey));
            String value = JsonUtils.toJsonString(saved);
            boolean updated = configMapper.lambdaUpdate().set(SysConfig::getConfigValue, value)
                .eq(SysConfig::getConfigKey, configKey).update();
            if (!updated) {
                SysConfig config = new SysConfig();
                config.setConfigName("仓库布局自动编码规则");
                config.setConfigKey(configKey);
                config.setConfigValue(value);
                config.setConfigType("Y");
                config.setRemark("仓库布局编码开关、库区/货架/货位前缀及序号位数");
                configMapper.insert(config);
            }
            SysConfig current = configMapper.selectOne(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey, configKey));
            Map<String, Object> before = previous == null ? Map.of() : warehouseLayoutRuleAudit(previous.getConfigValue());
            BusinessAudit.record(previous == null ? "新增仓库布局编码规则" : "修改仓库布局编码规则",
                current == null ? null : current.getConfigId(), "参数名称", before, warehouseLayoutRuleAudit(value));
            CacheUtils.evict(CacheNames.SYS_CONFIG, configKey);
            return R.ok();
        } catch (Exception e) {
            return R.fail("保存仓库布局编码规则失败");
        }
    }
    /** 生成仓库布局编码规则的业务审计前后值。 / Build before-and-after audit values for warehouse-layout code rules. */

    private Map<String, Object> warehouseLayoutRuleAudit(String value) {
        Map<String, Object> rule = JsonUtils.parseMap(value);
        Map<String, Object> audit = new java.util.LinkedHashMap<>();
        audit.put("参数名称", "仓库布局自动编码规则");
        audit.put("自动生成", Boolean.TRUE.equals(rule.get("enabled")) ? "开启" : "关闭");
        audit.put("库区前缀", rule.get("zonePrefix")); audit.put("库区序号位数", rule.get("zoneDigits"));
        audit.put("货架前缀", rule.get("rackPrefix")); audit.put("货架序号位数", rule.get("rackDigits"));
        audit.put("货位前缀", rule.get("binPrefix")); audit.put("货位序号位数", rule.get("binDigits"));
        return audit;
    }

    /** 保存仓库编码自动生成规则，并刷新后续新建时读取的系统参数。 / Save the warehouse-code generation rule used by subsequent warehouse creation. */
    @SaCheckPermission("system:config:edit")
    @Log(title = "仓库编码规则", businessType = BusinessType.UPDATE)
    @Transactional(rollbackFor = Exception.class)
    @PostMapping("/warehouse-code-rule")
    public R<Void> updateWarehouseCodeRule(@RequestBody Map<String, Object> rule) {
        Object enabled = rule.get("enabled"), prefix = rule.get("prefix"), digits = rule.get("digits");
        if (!(enabled instanceof Boolean) || !(prefix instanceof String text) || !text.matches("[A-Za-z0-9]{1,12}")
            || !(digits instanceof Number number) || number.intValue() < 1 || number.intValue() > 10 || number.doubleValue() != number.intValue()) {
            return R.fail("仓库编码规则无效：前缀须为1到12位字母或数字，序号位数须为1到10位");
        }
        String key = "inventory.warehouse.codeRule";
        try {
            SysConfig previous = configMapper.selectOne(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey, key));
            String value = JsonUtils.toJsonString(Map.of("enabled", enabled, "prefix", text.toUpperCase(java.util.Locale.ROOT), "digits", number.intValue()));
            boolean updated = configMapper.lambdaUpdate().set(SysConfig::getConfigValue, value).eq(SysConfig::getConfigKey, key).update();
            if (!updated) {
                SysConfig config = new SysConfig();
                config.setConfigName("仓库自动编码规则"); config.setConfigKey(key); config.setConfigValue(value);
                config.setConfigType("Y"); config.setRemark("仓库编码自动生成开关、前缀及序号位数");
                configMapper.insert(config);
            }
            SysConfig current = configMapper.selectOne(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey, key));
            BusinessAudit.record(previous == null ? "新增仓库编码规则" : "修改仓库编码规则",
                current == null ? null : current.getConfigId(), "参数名称",
                previous == null ? Map.of() : warehouseCodeRuleAudit(previous.getConfigValue()), warehouseCodeRuleAudit(value));
            CacheUtils.evict(CacheNames.SYS_CONFIG, key);
            return R.ok();
        } catch (Exception e) { return R.fail("保存仓库自动编码规则失败"); }
    }
    /** 生成仓库编码规则的业务审计前后值。 / Build before-and-after audit values for warehouse code rules. */

    private Map<String, Object> warehouseCodeRuleAudit(String value) {
        Map<String, Object> rule = JsonUtils.parseMap(value);
        Map<String, Object> audit = new java.util.LinkedHashMap<>();
        audit.put("参数名称", "仓库自动编码规则");
        audit.put("自动生成", Boolean.TRUE.equals(rule.get("enabled")) ? "开启" : "关闭");
        audit.put("仓库编码前缀", rule.get("prefix")); audit.put("序号位数", rule.get("digits"));
        return audit;
    }

    /** 保存分类编码规则；前缀动态取类型编码，记录实际参数前后值并清除配置缓存。 / Save the rule, audit its effective values, and evict cached configuration. */
    @SaCheckPermission("system:config:edit")
    @Log(title = "分类编码规则", businessType = BusinessType.UPDATE)
    @Transactional(rollbackFor = Exception.class)
    @PostMapping("/category-code-rule")
    public R<Void> updateCategoryCodeRule(@RequestBody Map<String, Object> rule) {
        Object enabled=rule.get("enabled"), separator=rule.get("separator"), digits=rule.get("digits");
        if(!(enabled instanceof Boolean) || !(separator instanceof String separatorValue)
            || !Set.of("-","_",".","").contains(separatorValue)
            || !(digits instanceof Number number) || number.intValue()<1 || number.intValue()>8 || number.doubleValue()!=number.intValue()) {
            return R.fail("分类编码规则无效：请检查自动生成开关、分隔符和1到8位序号长度");
        }
        String key="base.category.codeRule";
        try {
            SysConfig previous=configMapper.selectOne(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey,key));
            String value=JsonUtils.toJsonString(Map.of("enabled",enabled,"separator",separatorValue,"digits",number.intValue()));
            boolean updated=configMapper.lambdaUpdate().set(SysConfig::getConfigValue,value).eq(SysConfig::getConfigKey,key).update();
            if(!updated) {
                SysConfig config=new SysConfig(); config.setConfigName("分类编码自动生成规则"); config.setConfigKey(key);
                config.setConfigValue(value); config.setConfigType("Y"); config.setRemark("分类类型编码前缀、分类编码自动生成开关、分隔符及序号位数");
                configMapper.insert(config);
            }
            SysConfig current=configMapper.selectOne(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey,key));
            BusinessAudit.record(previous==null?"新增分类编码规则":"修改分类编码规则",current==null?null:current.getConfigId(),"参数名称",
                previous==null?Map.of():categoryCodeRuleAudit(previous.getConfigValue()),categoryCodeRuleAudit(value));
            CacheUtils.evict(CacheNames.SYS_CONFIG,key);
            return R.ok();
        } catch(Exception e) { return R.fail("保存分类编码自动生成规则失败"); }
    }

    /** 保存物料自动编码规则并清理缓存；自动生成只提供建议值，保存时后端仍会重分配未编辑建议。 / Persist the editable material-code rule and evict cached configuration. */
    @SaCheckPermission("system:config:edit")
    @Log(title = "物料编码规则", businessType = BusinessType.UPDATE)
    @Transactional(rollbackFor = Exception.class)
    @PostMapping("/material-code-rule")
    public R<Void> updateMaterialCodeRule(@RequestBody Map<String, Object> rule) {
        Object enabled=rule.get("enabled"),prefix=rule.get("prefix"),digits=rule.get("digits");
        if(!(enabled instanceof Boolean)||!(prefix instanceof String p)||p.isBlank()||p.trim().length()>30||!p.trim().matches("[A-Za-z0-9_.-]+")
            ||!(digits instanceof Number n)||n.intValue()<1||n.intValue()>10||n.doubleValue()!=n.intValue())return R.fail("物料编码规则无效，请检查自动生成开关、编码前缀和序号位数");
        String key="inventory.material.codeRule";
        try{
            SysConfig previous=configMapper.selectOne(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey,key));
            String value=JsonUtils.toJsonString(Map.of("enabled",enabled,"prefix",p.trim().toUpperCase(Locale.ROOT),"digits",n.intValue()));
            boolean updated=configMapper.lambdaUpdate().set(SysConfig::getConfigValue,value).eq(SysConfig::getConfigKey,key).update();
            if(!updated){SysConfig config=new SysConfig();config.setConfigName("物料自动编码规则");config.setConfigKey(key);config.setConfigValue(value);config.setConfigType("Y");config.setRemark("物料编码自动生成开关、前缀和序号位数；建议编码可以人工修改");configMapper.insert(config);}
            SysConfig current=configMapper.selectOne(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey,key));
            BusinessAudit.record(previous==null?"新增物料编码规则":"修改物料编码规则",current==null?null:current.getConfigId(),"参数名称",previous==null?Map.of():materialCodeRuleAudit(previous.getConfigValue()),materialCodeRuleAudit(value));
            CacheUtils.evict(CacheNames.SYS_CONFIG,key);return R.ok();
        }catch(Exception e){return R.fail("保存物料自动编码规则失败");}
    }

    /** 将规则转成可读审计字段。 / Convert a persisted rule to readable audit values. */
    private Map<String,Object> materialCodeRuleAudit(String value){Map<String,Object> rule=JsonUtils.parseMap(value);Map<String,Object> audit=new LinkedHashMap<>();audit.put("参数名称","物料自动编码规则");audit.put("自动生成",Boolean.TRUE.equals(rule.get("enabled"))?"开启":"关闭");audit.put("编码前缀",rule.get("prefix"));audit.put("序号位数",rule.get("digits"));return audit;}

    /** 设置物料档案的默认分类类型，由业务参数页和首次配置弹窗共用。 */
    @SaCheckPermission("system:config:edit")
    @Log(title = "物料默认分类类型", businessType = BusinessType.UPDATE)
    @Transactional(rollbackFor = Exception.class)
    @PostMapping("/material-default-category")
    public R<Void> updateMaterialDefaultCategory(@RequestBody Map<String, Object> body) {
        return saveDefaultCategory(body, "inventory.material.defaultCategoryScheme", "物料默认分类类型");
    }

    /** 设置下线日期相对默认交期的自然日提前量；既有订单日期保持不变。 / Set the calendar-day lead time before default due dates without changing existing orders. */
    @SaCheckPermission("system:config:edit")
    @Log(title="订单默认下线日期",businessType=BusinessType.UPDATE)
    @Transactional(rollbackFor=Exception.class)
    @PostMapping("/order-offline-lead-days")
    public R<Void> updateOrderOfflineLeadDays(@RequestBody Map<String,Object> body) {
        int days;
        try { days=Integer.parseInt(Objects.toString(body.get("days"),"")); }
        catch (NumberFormatException e) { return R.fail("提前天数须为整数"); }
        if (days<0 || days>3650) return R.fail("提前天数须在 0 至 3650 天之间");
        String key="order.customer.offlineLeadDays", value=Integer.toString(days);
        SysConfig previous=configMapper.selectOne(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey,key));
        String old=previous==null ? "0" : previous.getConfigValue();
        if (previous==null) { SysConfig config=new SysConfig(); config.setConfigName("客户订单默认下线提前天数"); config.setConfigKey(key); config.setConfigValue(value); config.setConfigType("Y"); config.setRemark("默认下线日期比 PO 默认交期提前的自然日天数，日期可人工修改"); configMapper.insert(config); }
        else if (!Objects.equals(old,value)) configMapper.lambdaUpdate().set(SysConfig::getConfigValue,value).eq(SysConfig::getConfigKey,key).update();
        if (previous==null || !Objects.equals(old,value)) { BusinessAudit.record("设置订单默认下线日期",key,"业务参数",Map.of("提前天数",old),Map.of("提前天数",value)); CacheUtils.evict(CacheNames.SYS_CONFIG,key); }
        return R.ok();
    }

    /** 保存全系统字段显示精度，不影响计价、结算或历史原值。 / Save presentation precision only. */
    @SaCheckPermission("system:config:edit")
    @Log(title="数字显示精度",businessType=BusinessType.UPDATE)
    @Transactional(rollbackFor=Exception.class)
    @PostMapping("/display-decimals")
    public R<Void> updateDisplayDecimals(@RequestBody Map<String,Object> body) {
        Set<String> fields = Set.of("bomUsage", "purchasePrice", "costPrice", "percentage");
        if (body == null || !fields.equals(body.keySet()) || body.values().stream()
                .anyMatch(v -> !(v instanceof Integer n) || n < 0 || n > 8)) {
            return R.fail("四项显示位数均须为 0 至 8 的整数");
        }
        String key = "system.display.decimals";
        SysConfig row = configMapper.selectOne(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey, key));
        String value = JsonUtils.toJsonString(body);
        String old = row == null ? "" : row.getConfigValue();
        if (row == null) {
            row = new SysConfig();
            row.setConfigName("数字显示精度");
            row.setConfigKey(key);
            row.setConfigType("Y");
            row.setConfigValue(value);
            configMapper.insert(row);
        } else {
            row.setConfigValue(value);
            configMapper.updateById(row);
        }
        BusinessAudit.record("设置数字显示精度", key, "业务参数", Map.of("显示规则", old), body);
        CacheUtils.evict(CacheNames.SYS_CONFIG, key);
        return R.ok();
    }

    /** 设置款式档案的默认分类类型，由业务参数页和首次配置弹窗共用。 */
    @SaCheckPermission("system:config:edit")
    @Log(title = "款式默认分类类型", businessType = BusinessType.UPDATE)
    @Transactional(rollbackFor = Exception.class)
    @PostMapping("/style-default-category")
    public R<Void> updateStyleDefaultCategory(@RequestBody Map<String, Object> body) {
        return saveDefaultCategory(body, "rd.style.defaultCategoryScheme", "款式默认分类类型");
    }

    /** 设置客户档案的默认分类类型，由业务参数页和首次配置弹窗共用。 */
    @SaCheckPermission("system:config:edit")
    @Log(title = "客户默认分类类型", businessType = BusinessType.UPDATE)
    @Transactional(rollbackFor = Exception.class)
    @PostMapping("/customer-default-category")
    public R<Void> updateCustomerDefaultCategory(@RequestBody Map<String, Object> body) {
        return saveDefaultCategory(body, "sales.customer.defaultCategoryScheme", "客户默认分类类型");
    }

    private R<Void> saveDefaultCategory(Map<String, Object> body, String key, String name) {
        if (body.get("schemeId") == null) return R.fail("请选择分类类型，或明确选择全部授权分类");
        String raw = body.get("schemeId").toString().trim();
        // 两个管理员可能同时打开首次设置。参数键的事务锁覆盖尚未建行的状态。
        jdbcTemplate.queryForObject("SELECT pg_advisory_xact_lock(hashtext(?))", Object.class, key);
        SysConfig previous = configMapper.selectOne(new LambdaQueryWrapper<SysConfig>().eq(SysConfig::getConfigKey, key));
        String previousValue = previous == null ? "" : previous.getConfigValue();
        if (Boolean.TRUE.equals(body.get("initialOnly")) && DefaultCategoryScheme.from(previousValue).configured()) {
            return R.fail(409, "默认分类类型已设置，已加载当前配置");
        }
        if (!raw.isEmpty()) {
            long schemeId;
            try { schemeId = Long.parseLong(raw); }
            catch (NumberFormatException e) { return R.fail("分类类型编号无效"); }
            if (schemeId <= 0) return R.fail("分类类型编号无效");
            if (jdbcTemplate.queryForList("SELECT scheme_id FROM base_category_scheme WHERE scheme_id=? AND status='0' AND del_flag='0' FOR SHARE", schemeId).isEmpty()) {
                return R.fail("所选分类类型已停用或不存在");
            }
            raw = Long.toString(schemeId);
        }
        String value = DefaultCategoryScheme.storedValue(raw);
        if (Objects.equals(previousValue, value)) return R.ok();
        if (previous == null) {
            SysConfig config = new SysConfig();
            config.setConfigName(name);
            config.setConfigKey(key);
            config.setConfigValue(value);
            config.setConfigType("Y");
            config.setRemark("档案页面默认分类类型，可选择全部授权分类");
            configMapper.insert(config);
        } else {
            configMapper.lambdaUpdate().set(SysConfig::getConfigValue, value).eq(SysConfig::getConfigKey, key).update();
        }
        BusinessAudit.record("设置" + name, key, "参数名称",
            Map.of("参数名称", name, "分类类型", schemeName(previousValue)),
            Map.of("参数名称", name, "分类类型", schemeName(value)));
        CacheUtils.evict(CacheNames.SYS_CONFIG, key);
        return R.ok();
    }

    /** 审计区分历史空值与用户明确选择全部，记录类型名称便于回查。 */
    private String schemeName(String stored) {
        DefaultCategoryScheme setting = DefaultCategoryScheme.from(stored);
        if (!setting.configured()) return "未设置";
        if (setting.schemeId().isEmpty()) return "全部授权分类";
        try {
            Long id = Long.valueOf(setting.schemeId());
            List<String> names = jdbcTemplate.queryForList("SELECT scheme_name FROM base_category_scheme WHERE scheme_id=?", String.class, id);
            return names.isEmpty() ? "已失效分类类型" : names.getFirst();
        } catch (NumberFormatException e) {
            return "已失效分类类型";
        }
    }

    /** 将编码规则转换为可读审计字段。 / Map the rule to business-readable audit fields. */
    private Map<String,Object> categoryCodeRuleAudit(String value) {
        Map<String,Object> rule=JsonUtils.parseMap(value); Map<String,Object> audit=new LinkedHashMap<>();
        audit.put("参数名称","分类编码自动生成规则");
        audit.put("自动生成",Boolean.TRUE.equals(rule.get("enabled"))?"开启":"关闭");
        audit.put("分类类型编码前缀","按当前分类类型动态生成");
        audit.put("分隔符",rule.get("separator")); audit.put("序号位数",rule.get("digits"));
        return audit;
    }

    /**
     * 删除参数配置
     *
     * @param configIds 参数ID串
     * @return 操作结果
     */
    @SaCheckPermission("system:config:remove")
    @Log(title = "参数管理", businessType = BusinessType.DELETE)
    @DeleteMapping("/{configIds}")
    public R<Void> remove(@PathVariable Long[] configIds) {
        configService.deleteConfigByIds(Arrays.asList(configIds));
        return R.ok();
    }

    /**
     * 刷新参数缓存。
     *
     * @return 操作结果
     */
    @SaCheckPermission("system:config:remove")
    @Log(title = "参数管理", businessType = BusinessType.CLEAN)
    @DeleteMapping("/refreshCache")
    public R<Void> refreshCache() {
        configService.resetConfigCache();
        return R.ok();
    }
}
