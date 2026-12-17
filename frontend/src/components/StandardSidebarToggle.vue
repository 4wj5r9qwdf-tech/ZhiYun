<!--
文件版本：1.0.0
文件用途：提供贴合主菜单边缘的树侧栏展开与收起手柄。
功能目的：让侧栏展开和收起时始终在同一位置找到操作入口。
设计思路：手柄保持窄外观，并提供比可见图形略宽的点击范围；状态由调用方控制。
实现方法：在列表分栏容器左侧定位按钮，依据折叠状态改变方向和无障碍说明。
关键约束：按钮只通知调用方切换，不改变树筛选、数据或权限；容器负责提供定位上下文。
依赖与引用：frontend/src/components/StandardListLayout.vue；Docs/规范/前端规范.md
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
文件用途：提供贴合主菜单边缘的树侧栏展开与收起手柄。
文件版本：1.0.0
功能目的：让侧栏展开和收起时始终在同一位置找到操作入口。
设计思路：手柄保持窄外观，并提供比可见图形略宽的点击范围；状态由调用方控制。
实现方法：在列表分栏容器左侧定位按钮，依据折叠状态改变方向和无障碍说明。
关键约束：按钮只通知调用方切换，不改变树筛选、数据或权限；容器负责提供定位上下文。
依赖与引用：frontend/src/components/StandardListLayout.vue；Docs/规范/前端规范.md
初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
修改标记：ZY-ERP-20261209-树侧栏折叠手柄
最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建和组件交互检查通过，浏览器目视待验收
-->
<script setup lang="ts">
withDefaults(defineProps<{ collapsed: boolean; controls: string; label?: string }>(), { label: '侧栏' })
const emit = defineEmits<{ toggle: [] }>()
</script>

<template>
  <button type="button" class="sidebar-toggle" :class="{ collapsed }" :aria-controls="controls" :aria-expanded="!collapsed" :aria-label="`${collapsed ? '展开' : '收起'}${label}`" :title="`${collapsed ? '展开' : '收起'}${label}`" @click="emit('toggle')">
    <span class="toggle-arrow" aria-hidden="true" />
  </button>
</template>

<style scoped>
/* 按页面水平留白回到主菜单边界；收起和展开时手柄不跳位。 */
.sidebar-toggle { position:absolute; top:50%; left:calc(0px - var(--zy-page-gutter, 12px)); z-index:6; display:flex; align-items:center; justify-content:flex-start; width:12px; height:42px; padding:0; border:0; background:transparent; transform:translateY(-50%); cursor:pointer; }
.sidebar-toggle::before { content:''; position:absolute; inset:0 3px 0 0; box-sizing:border-box; border:1px solid #dce3ee; border-left:0; border-radius:0 4px 4px 0; background:#fff; transition:border-color .15s,background-color .15s; }
.toggle-arrow { position:relative; width:0; height:0; margin-left:1px; border:3px solid transparent; border-right-color:#708196; }
.sidebar-toggle.collapsed .toggle-arrow { margin-left:3px; border-right-color:transparent; border-left-color:#708196; }
.sidebar-toggle:hover::before { border-color:#76a2ef; background:#f4f8ff; }
.sidebar-toggle:hover .toggle-arrow { border-right-color:#1e5eff; }
.sidebar-toggle.collapsed:hover .toggle-arrow { border-right-color:transparent; border-left-color:#1e5eff; }
.sidebar-toggle:focus-visible { outline:2px solid #80a4ff; outline-offset:-2px; }
</style>
