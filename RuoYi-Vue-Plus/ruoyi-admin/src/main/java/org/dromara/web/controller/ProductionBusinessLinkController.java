/*
 * 文件版本：1.0.0
 * 文件用途：生产业务关联设置接口。
 * 功能目的：在业务参数中同时维护工段和工序关联。
 * 设计思路：复用参数查看与修改权限，普通工艺人员无需取得参数编辑权。
 * 实现方法：读取和保存由 ProductionBusinessLinks 统一校验，登录人由服务端取值。
 * 关键约束：对象标识、业务状态和授权结果以服务端为准，变更不得越过现有业务契约。
 * 依赖与引用：ProductionBusinessLinks、sql/生产业务关联设置_20261215.sql。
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
 * 文件用途：生产业务关联设置接口。
 * 功能目的：在业务参数中同时维护工段和工序关联。
 * 设计思路：复用参数查看与修改权限，普通工艺人员无需取得参数编辑权。
 * 实现方法：读取和保存由 ProductionBusinessLinks 统一校验，登录人由服务端取值。
 * 依赖与引用：ProductionBusinessLinks、sql/生产业务关联设置_20261215.sql。
 * 维护责任 JY，Codex 辅助，2026-12-15。验证见生产业务关联设置功能任务。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.web.service.ProductionBusinessLinks;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/production/business-links")
public class ProductionBusinessLinkController {
    private final ProductionBusinessLinks links;

    @GetMapping
    @SaCheckPermission("system:config:list")
    public R<ProductionBusinessLinks.View> read() {
        return R.ok(links.read());
    }

    // 整套配置一次提交，只记录业务差异，避免将候选档案列表写入日志。
    @PutMapping
    @SaCheckPermission({"system:config:list","system:config:edit"})
    @Log(title="生产业务关联设置", businessType=BusinessType.UPDATE, isSaveRequestData=false, isSaveResponseData=false)
    public R<ProductionBusinessLinks.View> save(@RequestBody ProductionBusinessLinks.Settings input) {
        return R.ok(links.save(input,LoginHelper.getUserId()));
    }
}
