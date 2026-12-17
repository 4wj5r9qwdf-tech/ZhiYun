/*
 * 文件版本：1.0.0
 * 文件用途：单款尺寸规格的数据结构与保存校验。
 * 功能目的：按测量部位和可用尺码保存标准尺寸、量法、公差和附图。
 * 设计思路：量法和默认公差由部位共用，尺码单元格可独立覆盖公差。
 * 实现方法：接受部分录入，对数值、同款尺码和附件归属做统一校验，保留部位标识与录入顺序。
 * 关键约束：对象标识、业务状态和授权结果以服务端为准，变更不得越过现有业务契约。
 * 依赖与引用：StyleController、sql/款式尺寸规格_20261216.sql。维护责任 JY，Codex 辅助，2026-12-16。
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
 * 文件用途：单款尺寸规格的数据结构与保存校验。
 * 功能目的：按测量部位和可用尺码保存标准尺寸、量法、公差和附图。
 * 设计思路：量法和默认公差由部位共用，尺码单元格可独立覆盖公差。
 * 实现方法：接受部分录入，对数值、同款尺码和附件归属做统一校验，保留部位标识与录入顺序。
 * 依赖：StyleController、sql/款式尺寸规格_20261216.sql。维护责任 JY，Codex 辅助，2026-12-16。
 */
package org.dromara.web.service;

import org.dromara.common.core.exception.ServiceException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public final class StyleMeasurements {
    private static final Set<String> UNITS = Set.of("cm", "mm", "in");
    private static final BigDecimal MAX_MEASUREMENT = BigDecimal.valueOf(99999);

    private StyleMeasurements() {}

    public record Document(String unit, List<Point> points) {}
    public record Point(String id, String name, String method, BigDecimal minusTolerance, BigDecimal plusTolerance,
                        String illustrationOssId, List<Value> values) {}
    public record Value(String sizeId, BigDecimal standard, BigDecimal minusTolerance, BigDecimal plusTolerance) {}

    public static Document empty() {
        return new Document("cm", List.of());
    }

    public static Document validate(Document document, Set<String> sizeIds, Set<String> imageIds) {
        String unit = Objects.toString(document.unit(), "cm");
        if (!UNITS.contains(unit)) throw new ServiceException("请选择有效的尺寸单位");
        var points = document.points();
        if (points == null || points.size() > 100) throw new ServiceException("尺寸规格最多维护 100 个测量部位");
        var names = new HashSet<String>();
        var pointIds = new HashSet<String>();
        var saved = new ArrayList<Point>();
        for (var point : points) {
            // 部位有稳定标识和独立名称，改名或移动行仍可供检验业务按部位关联。
            if (point == null || point.id() == null || !point.id().matches("[A-Za-z0-9_-]{1,64}") || !pointIds.add(point.id())) {
                throw new ServiceException("尺寸规格的测量部位标识无效或重复");
            }
            String name = Objects.toString(point.name(), "").trim();
            if (name.isEmpty() || name.length() > 80 || !names.add(name.toLowerCase(Locale.ROOT))) {
                throw new ServiceException("测量部位名称必填、不得重复，且最多 80 字");
            }
            String method = Objects.toString(point.method(), "").trim();
            if (method.length() > 500) throw new ServiceException("「" + name + "」的量法最多 500 字");
            if (point.illustrationOssId() != null && !imageIds.contains(point.illustrationOssId())) {
                throw new ServiceException("「" + name + "」请选择本款的图片作为测量示意图");
            }
            var minus = number(point.minusTolerance(), name, "默认下偏差", false);
            var plus = number(point.plusTolerance(), name, "默认上偏差", false);
            saved.add(new Point(point.id(), name, method, minus, plus, point.illustrationOssId(),
                validateValues(point.values(), sizeIds, name)));
        }
        return new Document(unit, saved);
    }

    private static List<Value> validateValues(List<Value> values, Set<String> sizeIds, String name) {
        if (values == null) return List.of();
        if (values.size() > sizeIds.size()) throw new ServiceException("「" + name + "」的尺寸只能按本款可用尺码填写");
        var used = new HashSet<String>();
        var saved = new ArrayList<Value>();
        for (var value : values) {
            if (value == null || value.sizeId() == null || !sizeIds.contains(value.sizeId()) || !used.add(value.sizeId())) {
                throw new ServiceException("「" + name + "」存在无效或重复的尺码");
            }
            var standard = number(value.standard(), name, "标准尺寸", true);
            var minus = number(value.minusTolerance(), name, "下偏差", false);
            var plus = number(value.plusTolerance(), name, "上偏差", false);
            // 空值保留「待补齐」或「沿用默认」语义；公差为 0 是有效的显式覆盖。
            if (standard != null || minus != null || plus != null) saved.add(new Value(value.sizeId(), standard, minus, plus));
        }
        return saved;
    }

    private static BigDecimal number(BigDecimal input, String part, String label, boolean positive) {
        if (input == null) return null;
        var decimal = input.stripTrailingZeros();
        if (decimal.signum() < 0 || (positive && decimal.signum() == 0) || decimal.scale() > 4
            || decimal.compareTo(MAX_MEASUREMENT) > 0) {
            throw new ServiceException("「" + part + "」的" + label + "须" + (positive ? "大于 0" : "大于等于 0")
                + "、不超过 99999，最多四位小数");
        }
        return decimal.scale() < 0 ? decimal.setScale(0) : decimal;
    }

    /** 旧调用方可以省略尺寸规格。删除尺码或附件时，同步解除对应关联，保留其余尺寸资料。 */
    public static Document retainReferences(Document current, Set<String> sizeIds, Set<String> imageIds) {
        var points = current.points().stream().map(point -> new Point(point.id(), point.name(), point.method(),
            point.minusTolerance(), point.plusTolerance(),
            point.illustrationOssId() != null && imageIds.contains(point.illustrationOssId()) ? point.illustrationOssId() : null,
            point.values().stream().filter(value -> sizeIds.contains(value.sizeId())).toList())).toList();
        return new Document(current.unit(), points);
    }
}
