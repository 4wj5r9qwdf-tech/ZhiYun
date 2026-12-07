<!-- 订单地区选择只保存标识，名称由服务端生成单据快照。 -->
<script setup lang="ts">
import AdministrativeRegionSelect from './AdministrativeRegionSelect.vue'
type Country={country_code:string;name_zh:string;name_en:string;status:string}
type Place={countryCode?:string;regionId?:string;countryName?:string;regionPath?:string;snapshotKey?:string}
const props=defineProps<{modelValue?:Place|null;countries:Country[];disabled?:boolean}>()
const emit=defineEmits<{(e:'update:modelValue',value:Place):void}>()
function setCountry(value:unknown){emit('update:modelValue',{countryCode:typeof value==='string'?value:'',regionId:''})}
function setRegion(value:string|undefined){emit('update:modelValue',{...props.modelValue,countryCode:props.modelValue?.countryCode||'',regionId:value||''})}
</script>
<template>
  <div v-if="disabled">{{ [modelValue?.countryName,modelValue?.regionPath].filter(Boolean).join(' / ') || '未指定地区' }}</div>
  <a-space v-else wrap>
    <a-select :value="modelValue?.countryCode || undefined" :options="countries.filter(c=>c.status==='0' || c.country_code===modelValue?.countryCode).map(c=>({value:c.country_code,label:c.name_zh,disabled:c.status!=='0'}))" show-search option-filter-prop="label" allow-clear placeholder="国家/地区" style="width:160px" @change="setCountry" />
    <AdministrativeRegionSelect :model-value="modelValue?.regionId" :country-code="modelValue?.countryCode" style="min-width:240px" @update:model-value="setRegion" />
  </a-space>
</template>
