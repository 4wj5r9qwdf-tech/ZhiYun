/*
 * 文件版本：1.0.0
 * 文件用途：提供织云打印模板的列表、详情、新建、修改及删除接口。
 * 功能目的：持久化可复用模板并记录维护审计。
 * 设计思路：模板管理和业务数据查询使用各自的权限。
 * 实现方法：以参数化 PostgreSQL 查询存储模板，校验结构并按修订号处理并发。
 * 关键约束：模板保存版式、底稿、字体和字段绑定。审计只保存操作元数据。
 * 依赖与引用：sql/打印模板_20261216.sql；Docs/功能任务/ZY-ERP-20261216-正式打印模板.md
 * 初始开发人员：待追溯
 * 初始开发时间：2026-12-16
 * 当前责任人：待确认
 * 最近修改人员：Codex（整合）
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261216-正式打印模板，整合打印模板维护。
 * 最近测试时间：2026-12-19
 * 测试人员：Codex（整合）
 * 测试状态：隔离 PostgreSQL 及 Maven 契约测试通过。
 * 测试范围与记录位置：BusinessPrintTemplateControllerTest 的参数校验与 PostgreSQL 回读，见 Maven Surefire 报告。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.satoken.utils.LoginHelper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@RestController
@RequiredArgsConstructor
@RequestMapping("/system/print-templates")
@SaCheckPermission("system:print-template:list")
public class BusinessPrintTemplateController {
    private final JdbcTemplate jdbc;

    private static final Set<String> ENGINES = Set.of("hiprint", "pdfme");
    private static final Set<String> SOURCES = Set.of("order", "customer", "brand", "style", "material", "label");
    private static final Set<String> SCRIPT_OPTIONS = Set.of("customscript", "rowscolumnsmerge", "papernumberformat");
    private static final Set<String> PROTOTYPE_KEYS = Set.of("__proto__", "prototype", "constructor");
    private static final Pattern HTML_MARKUP = Pattern.compile("<[\\p{Alpha}!/?][^>]*>");
    private static final int PDFME_DESIGN_BYTES = 12_000_000;
    private static final int HIPRINT_DESIGN_BYTES = 1_200_000;
    private static final String SELECT_SUMMARY = """
        SELECT t.id::text AS id, t.engine, t.business_type AS "businessType", t.template_name AS name,
               t.revision, t.create_time AS "createdAt", t.update_time AS "updatedAt",
               coalesce(u.nick_name,'') AS "updatedBy"
        """;
    private static final String TABLE_FROM = """
         FROM sys_business_print_template t LEFT JOIN sys_user u ON u.user_id=t.update_by
        """;

    public record TemplateInput(@NotBlank @Size(max=100) String name, @NotBlank String engine,
                                @NotBlank String businessType, @NotNull Map<String,Object> paper,
                                @NotNull Map<String,Object> design, Integer revision) {}

    @GetMapping
    public R<Map<String,Object>> list(@RequestParam String engine, @RequestParam(defaultValue="") String businessType,
                                    @RequestParam(defaultValue="") @Size(max=100) String keyword,
                                    @RequestParam(defaultValue="1") int pageNum,
                                    @RequestParam(defaultValue="20") int pageSize) {
        checkType(engine,businessType,true);
        // 搜索、页数和总数使用同一条件，功能类型与引擎独立筛选。
        var filter = " WHERE t.engine=? AND (?='' OR t.business_type=?) AND strpos(lower(t.template_name),lower(?))>0";
        var search = keyword.strip();
        var size = Math.clamp(pageSize,1,100);
        var offset = (Math.max((long)pageNum,1)-1)*size;
        var total = jdbc.queryForObject("SELECT count(*)"+TABLE_FROM+filter,Long.class,engine,businessType,businessType,search);
        var rows = jdbc.queryForList(SELECT_SUMMARY+TABLE_FROM+filter+" ORDER BY t.update_time DESC,t.id DESC LIMIT ? OFFSET ?",
            engine,businessType,businessType,search,size,offset);
        return R.ok(Map.of("rows",rows,"total",total == null ? 0 : total));
    }

    @GetMapping("/{id}")
    public R<Map<String,Object>> detail(@PathVariable Long id) {
        var rows = jdbc.queryForList(SELECT_SUMMARY+",t.paper::text AS paper,t.design::text AS design"+TABLE_FROM+" WHERE t.id=?",id);
        if (rows.isEmpty()) throw new ServiceException("模板不存在或已删除");
        var row = rows.getFirst();
        row.put("paper",JsonUtils.parseMap(row.get("paper").toString()));
        row.put("design",JsonUtils.parseMap(row.get("design").toString()));
        return R.ok(row);
    }

    @PostMapping
    @SaCheckPermission({"system:print-template:list","system:print-template:add"})
    @Log(title="打印模板",businessType=BusinessType.INSERT,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> create(@Valid @RequestBody TemplateInput input) {
        validate(input);
        var owner = LoginHelper.getUserId();
        try {
            Long id = jdbc.queryForObject("""
                INSERT INTO sys_business_print_template(engine,business_type,template_name,paper,design,create_by,update_by)
                VALUES (?,?,?,?::jsonb,?::jsonb,?,?) RETURNING id
                """,Long.class,input.engine(),input.businessType(),input.name().strip(),JsonUtils.toJsonString(input.paper()),
                JsonUtils.toJsonString(input.design()),owner,owner);
            return detail(id);
        } catch (DuplicateKeyException e) {
            throw new ServiceException("同一业务和设计器下已有同名模板");
        }
    }

    @PutMapping("/{id}")
    @SaCheckPermission({"system:print-template:list","system:print-template:edit"})
    @Log(title="打印模板",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> update(@PathVariable Long id,@Valid @RequestBody TemplateInput input) {
        if (input.revision() == null || input.revision() < 1) throw new ServiceException("请重新打开模板后保存");
        validate(input);
        try {
            // 已建立模板保持来源与引擎；修订号可阻止两个打开的窗口互相覆盖。
            int count = jdbc.update("""
                UPDATE sys_business_print_template SET template_name=?,paper=?::jsonb,design=?::jsonb,
                    revision=revision+1,update_by=?,update_time=now()
                WHERE id=? AND engine=? AND business_type=? AND revision=?
                """,input.name().strip(),JsonUtils.toJsonString(input.paper()),JsonUtils.toJsonString(input.design()),
                LoginHelper.getUserId(),id,input.engine(),input.businessType(),input.revision());
            if (count == 0) throw new ServiceException("模板已变更或被删除，请刷新列表后重新编辑");
            return detail(id);
        } catch (DuplicateKeyException e) {
            throw new ServiceException("同一业务和设计器下已有同名模板");
        }
    }

    @DeleteMapping("/{id}")
    @SaCheckPermission({"system:print-template:list","system:print-template:remove"})
    @Log(title="打印模板",businessType=BusinessType.DELETE)
    public R<Void> remove(@PathVariable Long id,@RequestParam int revision) {
        if (jdbc.update("DELETE FROM sys_business_print_template WHERE id=? AND revision=?",id,revision) == 0)
            throw new ServiceException("模板已变更或被删除，请刷新列表");
        return R.ok();
    }

    private static void checkType(String engine,String source,boolean allowEmpty) {
        if (!ENGINES.contains(engine) || !(SOURCES.contains(source) || (allowEmpty && source.isEmpty())))
            throw new ServiceException("设计器或业务来源无效");
    }

    private static void validate(TemplateInput input) {
        checkType(input.engine(),input.businessType(),false);
        var paper=input.paper();
        double width=number(paper.get("width")),height=number(paper.get("height"));
        if (width<20 || height<20 || width>1000 || height>1000
            || !(paper.get("margins") instanceof List<?> margins) || margins.size()!=4)
            throw new ServiceException("纸张宽度、高度或页边距无效");
        double top=number(margins.get(0)),right=number(margins.get(1)),bottom=number(margins.get(2)),left=number(margins.get(3));
        if (top<0 || right<0 || bottom<0 || left<0 || top+bottom+8>=height || left+right+8>=width)
            throw new ServiceException("页边距须留出足够的打印区域");

        boolean hiprint="hiprint".equals(input.engine());
        String key=hiprint ? "panels" : "schemas";
        if (!(input.design().get(key) instanceof List<?> pages) || pages.isEmpty() || pages.size()>100)
            throw new ServiceException("模板缺少设计页面或页面数量超限");
        if (!hiprint && input.design().get("basePdf") instanceof String basePdf && !basePdf.startsWith("data:application/pdf;base64,"))
            throw new ServiceException("请使用本地上传的 PDF 底稿");
        checkSafeLayout(input.design(),0,hiprint);
        // PDF 原生模板支持嵌入底稿和字体，容量按 JSON 编码后的 UTF-8 字节计算。
        if (JsonUtils.toJsonString(input.design()).getBytes(java.nio.charset.StandardCharsets.UTF_8).length > (hiprint ? HIPRINT_DESIGN_BYTES : PDFME_DESIGN_BYTES))
            throw new ServiceException(hiprint ? "模板文件过大，请压缩模板中的图片" : "PDF 模板超过 12 MB，请压缩底稿、图片或字体");
    }

    private static double number(Object raw) {
        if (raw instanceof Number n && Double.isFinite(n.doubleValue())) return n.doubleValue();
        throw new ServiceException("纸张和边距须填写有效数字");
    }

    /** hiprint 在设计画布中使用 HTML 并可执行部分设置项，正式共享模板只接受普通排版数据。 */
    private static void checkSafeLayout(Object value,int depth,boolean rejectMarkup) {
        if (depth>32) throw new ServiceException("模板结构层级过深");
        if (rejectMarkup && value instanceof String text && HTML_MARKUP.matcher(text).find())
            throw new ServiceException("请使用文本、图片或表格元件，模板字段不能包含 HTML 标签");
        if (value instanceof Map<?,?> map) for (var item:map.entrySet()) {
            var key=item.getKey().toString().toLowerCase(Locale.ROOT);
            var entryValue=item.getValue();
            if (PROTOTYPE_KEYS.contains(key) ||
                ((key.contains("formatter") || key.contains("styler") || SCRIPT_OPTIONS.contains(key)) &&
                    entryValue != null && !entryValue.toString().isBlank()))
                throw new ServiceException("共享模板不能包含可执行脚本");
            checkSafeLayout(entryValue,depth+1,rejectMarkup);
        }
        else if (value instanceof List<?> items) for (var item:items) checkSafeLayout(item,depth+1,rejectMarkup);
    }
}
