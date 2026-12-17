<!--
文件版本：1.1.0
文件用途：展示功能模板的键盘操作说明。
功能目的：让用户能查到录入、查询、树和表格的键盘操作方式。
设计思路：按常见任务分组，明确多行输入和下拉选择的例外。
实现方法：使用文字与键帽展示，不绑定业务数据和接口。
关键约束：说明对应功能模板已接入的行为；其他业务页面按实际接入情况使用。
依赖与引用：frontend/src/views/SystemTemplate.vue；frontend/src/components/StandardFormKeyboardHint.vue
初始开发人员：JY
初始开发时间：2026-12-09
当前责任人：JY
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-17
修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
最近测试时间：2026-12-17
测试人员：待确认（Codex 辅助）
测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
既有文件头记录（仅供追溯）
-->
<!--
文件用途：展示功能模板的键盘操作说明。
文件版本：1.1.0
功能目的：让用户能查到录入、查询、树和表格的键盘操作方式。
设计思路：按常见任务分组，明确多行输入和下拉选择的例外。
实现方法：使用文字与键帽展示，不绑定业务数据和接口。
关键约束：说明对应功能模板已接入的行为；其他业务页面按实际接入情况使用。
依赖与引用：frontend/src/views/SystemTemplate.vue；frontend/src/components/StandardFormKeyboardHint.vue
初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
最近修改人员：JY
修改标记：ZY-ERP-20261209-新增表单键盘录入；ZY-ERP-20261209-业务新增表单键盘录入
最近测试时间：2026-12-09
本次键盘录入：JY（Codex 辅助），2026-12-09；范围与验证见 Docs/功能任务/ZY-ERP-20261209-业务新增表单键盘录入.md
-->
<template>
  <div class="keyboard-guide">
    <p>以下录入操作适用于已显示键盘提示的新增表单；其他功能以页面实际提示为准。</p>
    <dl>
      <div><dt>连续录入</dt><dd>单行输入框按 <kbd>Enter</kbd> 进入下一项；末项执行表单的保存或下一步。人员档案先进入下一页；订单和投产计划有多个 PO／批次时先进入下一项。</dd></div>
      <div><dt>保存与备注</dt><dd>在输入字段内按 <kbd>Ctrl</kbd> + <kbd>Enter</kbd> 保存或进入下一步（Mac 使用 ⌘ + Enter）。多行备注中单独按回车会换行。</dd></div>
      <div><dt>选择与移动</dt><dd>使用 <kbd>Tab</kbd> / <kbd>Shift</kbd> + <kbd>Tab</kbd> 移动；单选下拉框用方向键和回车确认后进入下一项。引用选择、开关以及日期、文件控件保留自身按键操作。</dd></div>
      <div><dt>查询与表格</dt><dd>查询输入框按回车查询；排序表头可按回车切换排序，列设置可用按钮调整列宽和顺序。</dd></div>
      <div><dt>组织树与图表</dt><dd>树使用方向键定位、展开或收起，回车或空格选中；图表可选择分组后查看明细。</dd></div>
    </dl>
  </div>
</template>

<style scoped>
.keyboard-guide { max-width:490px; color:#4d6078; font-size:13px; line-height:1.65; }.keyboard-guide p { margin:0 0 10px; color:#71839a; }.keyboard-guide dl { display:grid; gap:10px; margin:0; }.keyboard-guide dl > div { display:grid; grid-template-columns:80px minmax(0,1fr); gap:8px; }.keyboard-guide dt { color:#304760; font-weight:600; }.keyboard-guide dd { margin:0; }.keyboard-guide kbd { padding:1px 4px; border:1px solid #d9e1ec; border-radius:4px; background:#f6f8fb; color:#405671; font:inherit; font-size:12px; white-space:nowrap; }
</style>
