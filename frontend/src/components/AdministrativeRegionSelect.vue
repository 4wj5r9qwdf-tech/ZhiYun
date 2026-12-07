<!-- 共用行政区选择：可停在任何层级，停用项只用于已有值回显。 -->
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { message } from 'ant-design-vue'
import api from '../api'
const props=defineProps<{modelValue?:string|null;countryCode?:string|null}>()
const emit=defineEmits<{(e:'update:modelValue',v:string|undefined):void;(e:'change',path:string):void}>()
type Region={id:string;parentId:string|null;name:string;status:string}
const rows=ref<Region[]>([]),loading=ref(false)
const tree=computed(()=>{
  const nodes=new Map(rows.value.map(r=>[r.id,{title:r.name,pathLabel:r.name,value:r.id,key:r.id,disabled:r.status!=='0',children:[] as any[]}]))
  const roots:any[]=[]
  for(const r of rows.value){const n=nodes.get(r.id)!,p=r.parentId?nodes.get(r.parentId):undefined;(p?p.children:roots).push(n)}
  const stack=roots.map(node=>({node,path:''}))
  while(stack.length){const {node,path}=stack.pop()!;node.pathLabel=path?`${path} / ${node.title}`:node.title;for(const child of node.children)stack.push({node:child,path:node.pathLabel})}
  return roots
})
let sequence=0
watch(()=>props.countryCode,async country=>{const current=++sequence;rows.value=[];if(!country)return;loading.value=true;try{const result:any=await api.get('/system/administrative-regions',{params:{countryCode:country}});if(result.code!==200)throw Error(result.msg);if(current===sequence)rows.value=result.data||[]}catch(e:any){if(current===sequence)message.error(e.message||'地区加载失败')}finally{if(current===sequence)loading.value=false}},{immediate:true})
function change(id:string|undefined){emit('update:modelValue',id);const lookup=new Map(rows.value.map(r=>[r.id,r]));const labels:string[]=[],visited=new Set<string>();let current=id;while(current&&!visited.has(current)){visited.add(current);const row=lookup.get(current);if(!row)break;labels.unshift(row.name);current=row.parentId||undefined}emit('change',labels.join(' / '))}
</script>
<template><a-tree-select :value="modelValue || undefined" :tree-data="tree" :loading="loading" :disabled="!countryCode" allow-clear show-search tree-node-filter-prop="title" tree-node-label-prop="pathLabel" tree-default-expand-all placeholder="选择已维护的行政区（选填）" @change="change" /></template>
