<!--
文件用途：为织云 ERP 页面提供可复用的EditorSectionNav展示或交互能力。
文件版本：1.0.1
功能目的：为织云 ERP 页面提供可复用的EditorSectionNav展示或交互能力。
设计思路：以属性接收调用页面提供的数据和配置，以事件返回用户操作；组件不决定业务授权。
实现方法：编号按钮通过 select 返回当前分区。可选择紧凑引导，省略无关的表单必填提示。
关键约束：不能绕过调用页或服务端的数据权限。
依赖与引用：Docs/规范/前端规范.md；frontend/src/views/SystemTemplate.vue
初始开发人员：JY（织云项目自研内容）
初始开发时间：待追溯（不以补录时间代替原始开发时间）
当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
最近修改人员：JY
AI辅助工具：Codex（智能体）
最近修改时间：2026-12-15
修改标记：ZY-ERP-20261214-款式工艺方案紧凑分区；ZY-ERP-20261209-公共树面板与选择器优化；强化分区导航当前状态和焦点
最近测试时间：2026-12-09
测试责任人：JY；AI辅助执行：Codex
测试状态：构建及组件检查通过，浏览器目视待验收
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261209-功能模板样式扩展.md
-->
<script setup lang="ts">
/** 左侧编号导航仅定位表单分区，不限制用户的填写顺序。 */
defineProps<{ compact?: boolean; eyebrow?: string; title: string; description?: string; sections: { key: string; title: string; hint: string }[]; active: string }>()
defineEmits<{ select: [key: string] }>()
</script>

<template>
  <aside class="editor-section-nav" :class="{compact}" :aria-label="compact ? title : '表单分区导航'">
    <div class="nav-intro"><span v-if="eyebrow">{{ eyebrow }}</span><strong>{{ title }}</strong><p v-if="description">{{ description }}</p></div>
    <nav><button v-for="(section, index) in sections" :key="section.key" type="button" :class="{ active: active === section.key }" :aria-current="active === section.key ? 'location' : undefined" @click="$emit('select', section.key)"><b>{{ String(index + 1).padStart(2, '0') }}</b><span>{{ section.title }}<small>{{ section.hint }}</small></span></button></nav>
    <div v-if="!compact" class="nav-footer">带 <span>*</span> 的项目为必填项</div>
  </aside>
</template>

<style scoped>
.editor-section-nav { display:flex; flex-direction:column; min-height:0; overflow:auto; padding:24px 14px 20px; background:#fff; border-right:1px solid #edf0f5; }
.nav-intro { padding:0 10px 18px; border-bottom:1px solid #edf0f5; }
.nav-intro > span { display:block; color:#527bc0; font-size:12px; font-weight:600; }
.nav-intro strong { display:block; margin-top:10px; color:#263854; font-size:16px; }
.nav-intro p { margin:10px 0 0; color:#8998ad; font-size:12px; line-height:1.6; }
nav { display:grid; gap:4px; margin-top:16px; }
nav button { display:flex; align-items:center; gap:12px; padding:9px; border:1px solid transparent; border-radius:8px; background:transparent; text-align:left; color:#344660; font-weight:600; cursor:pointer; }
nav button:hover { background:#f5f8fd; } nav button.active { border-color:#d7e5ff; color:#245ec1; background:#eef4ff; } nav button:focus-visible { outline:2px solid #80a4ff; outline-offset:2px; }
nav b { display:grid; place-items:center; width:32px; height:32px; flex:none; border-radius:9px; background:#edf3ff; color:#3970ce; font-size:12px; }
nav button.active b { color:#fff; background:#3975da; }
nav small { display:block; margin-top:2px; color:#94a1b4; font-size:12px; font-weight:400; }
.nav-footer { margin:auto 10px 0; padding-top:16px; color:#91a0b4; font-size:12px; }
.nav-footer span { color:#e45c5c; }
.compact{padding:12px 10px}
.compact .nav-intro{padding:0 9px 9px}
.compact .nav-intro strong{margin:0;font-size:14px}
.compact nav{margin-top:8px;grid-template-columns:minmax(0,1fr)}
.compact nav button{font-size:13px;overflow-wrap:anywhere;gap:9px;padding:7px}
.compact nav small{color:#637998}
@media(max-width:760px) { .editor-section-nav { padding:8px; border-right:0; border-bottom:1px solid #edf0f5; } .nav-intro,.nav-footer { display:none; } nav { display:flex; overflow-x:auto; margin:0; } nav button { white-space:nowrap; } nav small { display:none; } }
</style>
