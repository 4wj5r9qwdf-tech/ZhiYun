<!--
文件版本：1.1.0
文件用途：展示引用对象并提供选择、移除的公共表单控件。
功能目的：让单选和多选引用显示清楚的名称、当前选择及明确的操作入口。
设计思路：控件只展示调用方传入的对象；选择弹窗、业务数据和权限由调用方负责。
实现方法：通过选择与移除事件返回用户操作；使用标签展示多选，可按业务约束隐藏清除并允许点击字段选择。
关键约束：不自行查询数据或修改引用；业务保存时仍须校验对象是否有效及可用。
依赖与引用：frontend/src/components/StandardPicker.vue；frontend/src/views/SystemTemplate.vue；Docs/规范/前端规范.md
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
文件用途：展示引用对象并提供选择、移除的公共表单控件。
文件版本：1.1.0
功能目的：让单选和多选引用显示清楚的名称、当前选择及明确的操作入口。
设计思路：控件只展示调用方传入的对象；选择弹窗、业务数据和权限由调用方负责。
实现方法：通过选择与移除事件返回用户操作；使用标签展示多选，可按业务约束隐藏清除并允许点击字段选择。
关键约束：不自行查询数据或修改引用；业务保存时仍须校验对象是否有效及可用。
依赖与引用：frontend/src/components/StandardPicker.vue；frontend/src/views/SystemTemplate.vue；Docs/规范/前端规范.md
初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
修改标记：ZY-ERP-20261209-引用选择字段交互扩展；新增表单录入时使选择按钮参与焦点顺序
最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：本次焦点和校验检查通过，浏览器实测待完成；生产计划测试见原任务记录
-->
<script setup lang="ts">
import { SearchOutlined, CloseOutlined } from '@ant-design/icons-vue'

withDefaults(defineProps<{
  label: string
  items: { id: string; name: string }[]
  placeholder?: string
  multiple?: boolean
  disabled?: boolean
  clearable?: boolean
  fieldClickable?: boolean
}>(), { placeholder: '请选择', multiple: false, disabled: false, clearable: true, fieldClickable: false })
const emit = defineEmits<{ choose: []; remove: [id: string] }>()
</script>

<template>
  <!-- 业务页面可启用整框选择；禁用时不响应，子按钮阻止冒泡避免重复触发。 -->
  <div class="reference-field" :class="{ disabled, clickable: fieldClickable && !disabled }" @click="fieldClickable && !disabled && emit('choose')">
    <div v-if="items.length" class="reference-values">
      <template v-if="multiple">
        <span v-for="item in items" :key="item.id" class="reference-tag">{{ item.name }}<button v-if="!disabled && clearable" type="button" :aria-label="`移除${label}：${item.name}`" :title="`移除${item.name}`" @click.stop="emit('remove', item.id)"><CloseOutlined /></button></span>
      </template>
      <template v-else><span class="reference-single">{{ items[0].name }}</span><button v-if="!disabled && clearable" type="button" class="clear-reference" :aria-label="`清除${label}`" :title="`清除${label}`" @click.stop="emit('remove', items[0].id)"><CloseOutlined /></button></template>
    </div>
    <span v-else class="reference-placeholder">{{ placeholder }}</span>
    <a-button size="small" data-form-entry :disabled="disabled" :aria-label="`选择${label}`" @click.stop="emit('choose')"><SearchOutlined />选择</a-button>
  </div>
</template>

<style scoped>
.reference-field { display:flex; align-items:center; gap:8px; min-height:36px; padding:4px 6px 4px 10px; border:1px solid #d9d9d9; border-radius:6px; background:#fff; }
.reference-field:focus-within { border-color:#1e5eff; box-shadow:0 0 0 2px #1e5eff19; }
.reference-field.disabled { background:#f5f5f5; }
.reference-field.clickable { cursor:pointer; }
.reference-values { display:flex; flex:1; align-items:center; flex-wrap:wrap; gap:5px; min-width:0; }
.reference-single { overflow:hidden; color:#26384e; text-overflow:ellipsis; white-space:nowrap; }
.reference-placeholder { flex:1; min-width:0; overflow:hidden; color:#b9c0c9; text-overflow:ellipsis; white-space:nowrap; }
.reference-tag { display:inline-flex; align-items:center; gap:4px; max-width:100%; padding:2px 6px; border:1px solid #d7e6ff; border-radius:4px; color:#315fa9; background:#f3f7ff; line-height:1.4; }
.reference-tag button,.clear-reference { display:inline-grid; place-items:center; padding:2px; border:0; background:transparent; color:#8191a6; cursor:pointer; }
.reference-tag button:hover,.clear-reference:hover { color:#1e5eff; }.reference-field :deep(.ant-btn) { flex:none; }
</style>
