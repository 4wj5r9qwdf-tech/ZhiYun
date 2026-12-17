<!--
文件版本：1.0.0
文件用途：维护国家下级行政区及父子关系
功能目的：维护国家下级行政区及父子关系
设计思路：维护列表、筛选树、编辑表单、启停与键盘录入
实现方法：维护列表、筛选树、编辑表单、启停与键盘录入
关键约束：以稳定 ID 维护层级，循环、权限和业务校验由服务端负责
依赖与引用：frontend/src/views/CountryRegionManage.vue
初始开发人员：待追溯
初始开发时间：待追溯
当前责任人：待确认
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-17
修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
最近测试时间：2026-12-17
测试人员：待确认（Codex 辅助）
测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
-->
<!-- 国家下级地区维护；层级通过稳定父级 ID 构建，服务端执行权限与循环校验。 本次键盘录入：JY（Codex 辅助），2026-12-09；范围与验证见 Docs/功能任务/ZY-ERP-20261209-业务新增表单键盘录入.md
-->
<script setup lang="ts">
import StandardStatusAction from './StandardStatusAction.vue'
import { confirmStatusChange } from '../utils/statusConfirmation'
// 新增模式下提供可发现的键盘录入提示。
import StandardFormKeyboardHint from './StandardFormKeyboardHint.vue'
import { computed, ref, watch } from 'vue'
import { message, Modal } from 'ant-design-vue'
import api from '../api'
import { can } from '../utils/perms'
const props=defineProps<{open:boolean; countryCode:string; countryName:string}>()
const emit=defineEmits<{(e:'update:open',value:boolean):void}>()
type Region={id:string;parentId:string|null;name:string;code:string|null;status:string}
const rows=ref<Region[]>([]),loading=ref(false),saving=ref(false),formOpen=ref(false),editing=ref<string>(),name=ref(''),code=ref(''),parentId=ref<string>()
const tree=computed(()=>{
  const map=new Map(rows.value.map(r=>[r.id,{title:r.name,value:r.id,key:r.id,disabled:r.status!=='0',children:[] as any[]}]))
  const roots:any[]=[]
  for(const r of rows.value){const node=map.get(r.id)!;const parent=r.parentId ? map.get(r.parentId):undefined;(parent?parent.children:roots).push(node)}
  return roots
})
// 左侧树用于筛选，包含停用节点，便于管理人员重新启用。
type RegionTree=Region & {key:string;children?:RegionTree[]}
const expandedKeys=ref<string[]>([])
const selectedId=ref<string | null>(null)
const regionTree=computed<RegionTree[]>(()=>{
  const nodes=new Map<string,RegionTree>(rows.value.map(row=>[row.id,{...row,key:row.id}]))
  const roots:RegionTree[]=[]
  for(const row of rows.value){const node=nodes.get(row.id)!,parent=row.parentId?nodes.get(row.parentId):undefined;if(parent){(parent.children ||= []).push(node)}else roots.push(node)}
  return roots
})
// 按树的先序展开成普通表格行，保持上级在前、下级紧随，且同级顺序与左树一致。
const orderedRows=computed(()=>{
  const result:Array<Region & {depth:number}>=[]
  const pending=regionTree.value.slice().reverse().map(node=>({node,depth:0}))
  while(pending.length){
    const {node,depth}=pending.pop()!
    const {children,key,...row}=node
    result.push({...row,depth})
    if(children)for(let i=children.length-1;i>=0;i--)pending.push({node:children[i]!,depth:depth+1})
  }
  return result
})
// 选择地区时截取该节点及其完整子树，未选择时显示全部地区。
const displayRows=computed(()=>{
  const all=orderedRows.value
  if(!selectedId.value)return all
  const start=all.findIndex(row=>row.id===selectedId.value)
  if(start<0)return []
  let end=start+1
  while(end<all.length && all[end]!.depth>all[start]!.depth)end++
  return all.slice(start,end)
})
const regionNames=computed(()=>new Map(rows.value.map(row=>[row.id,row.name])))
function parentName(row:Region){return row.parentId ? (regionNames.value.get(row.parentId)||'—') : props.countryName}
let loadSequence=0
async function load(){if(!props.countryCode)return;const current=++loadSequence;loading.value=true;try{const r:any=await api.get('/system/administrative-regions',{params:{countryCode:props.countryCode}});if(r.code!==200)throw Error(r.msg);if(current===loadSequence)rows.value=r.data||[]}catch(e:any){if(current===loadSequence)message.error(e.message||'加载地区失败')}finally{if(current===loadSequence)loading.value=false}}
// 弹窗可能以打开状态首次挂载，必须立即加载；切换国家时先清空旧数据，避免显示其他国家的行政区。
watch(()=>[props.open,props.countryCode],()=>{
  rows.value=[]
  expandedKeys.value=[]
  selectedId.value=null
  if(props.open && props.countryCode){void load()}
  else {loadSequence++;loading.value=false}
},{immediate:true})
function expandAll(){const parents=new Set(rows.value.map(row=>row.parentId).filter(Boolean));expandedKeys.value=rows.value.filter(row=>parents.has(row.id)).map(row=>row.id)}
function openForm(row?:Region,parent?:string){editing.value=row?.id;name.value=row?.name||'';code.value=row?.code||'';parentId.value=row?.parentId||parent||undefined;formOpen.value=true}
async function save(){if(saving.value)return;if(!name.value.trim()){message.warning('请填写地区名称');return}saving.value=true;try{const body={countryCode:props.countryCode,parentId:parentId.value||null,name:name.value.trim(),code:code.value.trim()||null};const r:any=editing.value?await api.put('/system/administrative-regions/'+editing.value,body):await api.post('/system/administrative-regions',body);if(r.code!==200)throw Error(r.msg);formOpen.value=false;message.success('保存成功');if(parentId.value && !expandedKeys.value.includes(parentId.value))expandedKeys.value=[...expandedKeys.value,parentId.value];await load()}catch(e:any){message.error(e?.response?.data?.msg||e.message||'保存失败')}finally{saving.value=false}}
function changeStatus(row:Region){return confirmStatusChange({title:`${row.status==='0'?'停用':'启用'}「${row.name}」？`,async onOk(){const r:any=await api.put('/system/administrative-regions/'+row.id+'/status',{status:row.status==='0'?'1':'0'});if(r.code!==200)throw Error(r.msg);await load()}})}
function remove(row:Region){Modal.confirm({title:`删除「${row.name}」？`,content:'存在下级或业务引用时不能删除。',okButtonProps:{danger:true},async onOk(){const r:any=await api.delete('/system/administrative-regions/'+row.id);if(r.code!==200)throw Error(r.msg);if(selectedId.value===row.id)selectedId.value=null;await load()}})}
</script>
<template>
  <a-modal :open="open" :title="`${countryName} · 行政区管理`" :width="1100" :body-style="{overflowX:'hidden'}" :footer="null" @cancel="emit('update:open',false)">
    <div class="region-toolbar"><a-button v-if="can('system:country:add')" type="primary" @click="openForm()">新增行政区</a-button><span>选择左侧地区，查看该地区及其下级</span></div>
    <div class="region-layout">
      <aside class="region-sidebar">
        <div class="region-sidebar-head"><strong>行政区划</strong><a v-if="selectedId" @click="selectedId=null">重置</a></div>
        <div class="region-tree-actions"><a @click="expandAll">展开全部</a><a @click="expandedKeys=[]">收起全部</a></div>
        <div class="region-tree-body">
          <a-tree v-if="regionTree.length" :tree-data="regionTree" :field-names="{title:'name',key:'id',children:'children'}" block-node :expanded-keys="expandedKeys" :selected-keys="selectedId ? [selectedId] : []" @expand="keys => expandedKeys = keys.map(String)" @select="keys => selectedId = keys.length ? String(keys[0]) : null">
            <template #title="{name,status}"><span>{{ name }}</span><span v-if="status!=='0'" class="region-disabled">停用</span></template>
          </a-tree>
          <a-empty v-else :description="loading ? '正在加载' : '暂无行政区'" :image="undefined" />
        </div>
      </aside>
      <div class="region-main">
        <div class="region-list-head"><strong :title="selectedId ? regionNames.get(selectedId) : '全部行政区'">{{ selectedId ? regionNames.get(selectedId) : '全部行政区' }}</strong><span>共 {{ displayRows.length }} 条</span></div>
    <a-table :data-source="displayRows" :loading="loading" row-key="id" size="small" table-layout="fixed" :pagination="false" :scroll="{y:'calc(60vh - 135px)'}">
      <a-table-column title="地区名称" key="name"><template #default="{record}"><div class="region-name" :style="{paddingLeft: `${Math.min(record.depth * 12, 36)}px`}"><span class="region-ellipsis" :title="record.name">{{ record.name }}</span></div></template></a-table-column>
      <a-table-column title="行政区编码" key="code"><template #default="{record}"><span class="region-ellipsis" :title="record.code || undefined">{{ record.code || '—' }}</span></template></a-table-column>
      <a-table-column title="上级地区" key="parent"><template #default="{record}"><span class="region-ellipsis" :title="parentName(record)">{{ parentName(record) }}</span></template></a-table-column>
      <a-table-column title="状态" key="status" :width="100"><template #default="{record}"><StandardStatusAction :checked="record.status==='0'" :disabled="!can('system:country:edit')" :change-status="() => changeStatus(record)" /></template></a-table-column>
      <a-table-column title="操作" key="action" :width="240"><template #default="{record}"><a-space><a-button v-if="can('system:country:edit')" type="primary" size="small" @click="openForm(record)">编辑</a-button><a-button v-if="can('system:country:add')" size="small" :disabled="record.status!=='0'" @click="openForm(undefined,record.id)">新增下级</a-button><a-button v-if="can('system:country:remove')" danger size="small" @click="remove(record)">删除</a-button></a-space></template></a-table-column>
    </a-table>
      </div>
    </div>
    <a-modal :open="formOpen" :title="editing?'编辑行政区':'新增行政区'" :confirm-loading="saving" @ok="save" @cancel="formOpen=false"><a-form layout="vertical" v-business-form-keyboard="{ enabled: formOpen && !editing && !saving && can('system:country:add'), submit: save }"><StandardFormKeyboardHint v-if="formOpen && !editing && !saving && can('system:country:add')" action="保存" /><a-form-item label="上级地区" extra="不选择时为一级行政区；选择上级后为该地区的下级。有下级的地区不能直接调整上级。"><a-tree-select v-model:value="parentId" :tree-data="tree" allow-clear tree-default-expand-all placeholder="不选择则直属国家" /></a-form-item><a-form-item label="地区名称" required><a-input v-model:value="name" :maxlength="100" /></a-form-item><a-form-item label="行政区编码" :extra="editing ? '同一国家内不能重复；有下级时不能直接修改已有编码。' : '留空以上级编码为前缀自动生成，也可手动填写；关闭自动生成后必须填写。'"><a-input v-model:value="code" :maxlength="50" :placeholder="editing ? '请输入编码' : '留空自动生成或手动填写'" /></a-form-item></a-form></a-modal>
  </a-modal>
</template>
<style scoped>
.region-toolbar{display:flex;align-items:center;gap:14px;margin-bottom:14px;color:#8291a8;font-size:12px}
.region-layout{display:flex;gap:12px;height:min(60vh,560px);min-height:300px}
.region-sidebar,.region-main{min-width:0;border:1px solid #e8edf5;border-radius:8px;background:#fff}
.region-sidebar{width:230px;flex:none;display:flex;flex-direction:column}
.region-sidebar-head,.region-list-head{display:flex;align-items:center;justify-content:space-between;padding:12px 14px;border-bottom:1px solid #edf0f5}
.region-sidebar-head strong,.region-list-head strong{font-size:14px;color:#263957}
.region-tree-actions{display:flex;gap:14px;padding:10px 14px 4px;font-size:12px}
.region-tree-body{overflow:auto;flex:1;padding:4px 8px 12px}
/* 树节点保持单行，层级较深时由树区域横向滚动，不挤压地区名称。 */
.region-tree-body :deep(.ant-tree){width:max-content;min-width:100%}
.region-tree-body :deep(.ant-tree-treenode){white-space:nowrap}
.region-disabled{margin-left:6px;color:#a5aebc;font-size:12px}
.region-main{flex:1;overflow:hidden}
.region-list-head strong{min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.region-list-head span{flex:none;color:#8898ad;font-size:12px}
/* 表格名称、编码和上级均单行省略；悬停可查看完整内容。 */
.region-name{display:flex;min-width:0}
.region-ellipsis{display:block;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
@media (max-width:700px){.region-sidebar{width:150px}.region-toolbar span{display:none}}
</style>
