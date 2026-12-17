/*
 * 文件用途：验证需求计划缺少 BOM 时的来源提示。
 * 功能目的：让客户订单和投产范围中的缺项都能定位到具体 PO 与款式。
 * 实现方法：构造订单快照与共用算料缺项，核对文案、重复色码及历史数据回退。
 * 依赖与引用：MaterialDemandPlanService；物料需求计划功能任务。
 * 人员待确认；AI 辅助工具：Codex；最近修改时间：2026-12-11。
 */
package org.dromara.web.service;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class MaterialDemandMissingBomTest {
    @Test
    void namesTheMissingStyleAndPoWithoutChangingOtherIssues() {
        var document=Map.<String,Object>of("pos",List.of(
            Map.of("number","PO1","lines",List.of(Map.of("key","a","styleName","ST001 · 外套"),Map.of("key","b","styleId","55"))),
            Map.of("number","PO2","lines",List.of(Map.of("key","c","styleName","ST002 · 裤子")))));
        var rows=List.<Map<String,Object>>of(
            Map.of("po","PO1","lineKey","a","issue","缺少已审核 BOM"),
            Map.of("po","PO1","lineKey","b","issue","缺少已审核 BOM"),
            Map.of("po","PO2","lineKey","c","issue","缺少已审核 BOM"),
            Map.of("po","PO2","lineKey","d","issue","色码不完整"));
        var result=MaterialDemandPlanService.describeMissingBoms(rows,document);
        assertEquals("PO PO1 · ST001 · 外套 缺少已审核 BOM，请先建立并审核对应款式 BOM",result.get(0).get("issue"));
        assertTrue(result.get(1).get("issue").toString().contains("款式 ID 55"));
        assertTrue(result.get(2).get("issue").toString().contains("PO PO2 · ST002 · 裤子"));
        assertEquals("色码不完整",result.get(3).get("issue"));
        assertEquals("缺少已审核 BOM",rows.get(0).get("issue"));
    }
}
