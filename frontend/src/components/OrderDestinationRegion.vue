<!--
文件版本：1.1.0
文件用途：订单国家/地区和行政区选择
功能目的：处理地区联动和历史名称回显
设计思路：编辑态选择稳定标识，只读态显示服务器快照
实现方法：切换国家时清空原行政区；按调用方需要分栏显示
关键约束：保留当前已停用国家的标签但不可重选；不在本组件生成名称快照
依赖与引用：frontend/src/components/AdministrativeRegionSelect.vue
初始开发人员：待追溯
初始开发时间：待追溯
当前责任人：待确认
最近修改人员：待确认
AI辅助工具：Codex
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-历史代码首轮审查，通过 zhiyun-review Skill 复审补齐文件头。
最近测试时间：2026-12-19
测试人员：待确认
测试状态：完成隔离工作树结构检查，回归和构建结果汇总见审查记录。
测试范围与记录位置：订单及 PO 地区继承和回读；Docs/功能任务/ZY-ERP-20261217-自主订单.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
-->
<script setup lang="ts">
import AdministrativeRegionSelect from './AdministrativeRegionSelect.vue'
type Country={country_code:string;name_zh:string;name_en:string;status:string}
type Place={countryCode?:string;regionId?:string;countryName?:string;regionPath?:string;snapshotKey?:string}
const props=defineProps<{modelValue?:Place|null;countries:Country[];disabled?:boolean;horizontal?:boolean}>()
const emit=defineEmits<{(e:'update:modelValue',value:Place):void}>()
function setCountry(value:unknown){emit('update:modelValue',{countryCode:typeof value==='string'?value:'',regionId:''})}
function setRegion(value:string|undefined){emit('update:modelValue',{...props.modelValue,countryCode:props.modelValue?.countryCode||'',regionId:value||''})}
</script>
<template>
  <div v-if="disabled && !horizontal">{{ [modelValue?.countryName,modelValue?.regionPath].filter(Boolean).join(' / ') || '未指定地区' }}</div>
  <div v-else class="destination-region" :class="{ horizontal }">
    <template v-if="disabled">
      <div class="destination-region-value">{{ modelValue?.countryName || '未指定国家/地区' }}</div>
      <div class="destination-region-value">{{ modelValue?.regionPath || '未指定行政区' }}</div>
    </template>
    <template v-else>
      <a-select :value="modelValue?.countryCode || undefined" :options="countries.filter(c=>c.status==='0' || c.country_code===modelValue?.countryCode).map(c=>({value:c.country_code,label:c.name_zh,disabled:c.status!=='0'}))" show-search option-filter-prop="label" allow-clear placeholder="国家/地区" @change="setCountry" />
      <AdministrativeRegionSelect :model-value="modelValue?.regionId" :country-code="modelValue?.countryCode" @update:model-value="setRegion" />
    </template>
  </div>
</template>
<style scoped>
.destination-region { display:flex;flex-wrap:wrap;gap:8px; }
.destination-region > :first-child { width:160px; }
.destination-region > :nth-child(2) { min-width:240px; }
.destination-region.horizontal { display:grid;grid-template-columns:minmax(110px, 0.65fr) minmax(0, 1.35fr);gap:12px; }
.destination-region.horizontal > * { width:100%;min-width:0; }
.destination-region-value { min-height:32px;display:flex;align-items:center;color:#344660;overflow-wrap:anywhere; }
@media (max-width:760px) { .destination-region.horizontal { grid-template-columns:1fr; } }
</style>
