<!--
文件版本：1.3.1
文件用途：研发模块的工段及工序基础资料。
功能目的：在标准基础资料列表中维护默认排期工段与工序计价能力。
设计思路：工序页使用标准列表侧栏按工段筛选；直接新增默认选择当前启用工段。
实现方法：工序页使用标准列表侧栏按工段筛选；直接新增默认选择当前启用工段。
关键约束：仅保存并新增携带刚保存的业务字段；编辑、启停和删除使用资料修订号。
依赖与引用：frontend/src/components/StandardListLayout.vue；frontend/src/components/FoundationTable.vue；frontend/src/components/FoundationImport.vue；Docs/功能任务/ZY-ERP-20261207-生产计划.md
初始开发人员：待追溯
初始开发时间：2026-12-12
当前责任人：待确认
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
文件用途：研发模块的工段及工序基础资料。
文件版本：1.3.1
功能目的：在标准基础资料列表中维护默认排期工段与工序计价能力。
设计与实现：工序页使用标准列表侧栏按工段筛选；直接新增默认选择当前启用工段。
关键约束：仅保存并新增携带刚保存的业务字段；编辑、启停和删除使用资料修订号。
依赖与引用：frontend/src/components/StandardListLayout.vue；frontend/src/components/FoundationTable.vue；frontend/src/components/FoundationImport.vue；Docs/功能任务/ZY-ERP-20261207-生产计划.md
初始开发时间：2026-12-12；最近修改时间：2026-12-15；AI 辅助：Codex；责任人待确认。
修改说明：与生产业务关联设置共用工序关联，所属工段由档案提供。
测试范围及结果：见 Docs/功能任务/ZY-ERP-20261207-生产计划.md。
-->
<script setup lang="ts">
import StandardStatusAction from '../components/StandardStatusAction.vue'
import { confirmStatusChange } from '../utils/statusConfirmation'
import { computed, nextTick, onActivated, ref, watch } from 'vue'
import { DownloadOutlined,PlusOutlined,SearchOutlined,UploadOutlined } from '@ant-design/icons-vue'
import message from 'ant-design-vue/es/message'
import Modal from 'ant-design-vue/es/modal'
import StandardListLayout from '../components/StandardListLayout.vue'
import FoundationTable, {type FoundationColumn} from '../components/FoundationTable.vue'
import FoundationImport from '../components/FoundationImport.vue'
import StandardFormKeyboardHint from '../components/StandardFormKeyboardHint.vue'
import { downloadFoundationFile,foundationError,foundationRequest } from '../utils/foundation'
import { encodeCsv } from '../utils/csv'
import { can } from '../utils/perms'

type Kind='stage'|'operation'
type Mode='time'|'count'
type Status='0'|'1'
type StageOption={id:string;code:string;name:string;status:Status}
type CatalogRow=StageOption & {
  mnemonicCode:string; sortOrder:number; remark:string; revision:number
  defaultSchedule?:boolean; stageId?:string; stageCode?:string; stageName?:string; stageStatus?:Status
  supportsTime?:boolean; supportsCount?:boolean
  businessKey?:string; businessName?:string; businessDefault?:boolean; linkRevision?:number
}
type CatalogForm={
  id?:string; code?:string; revision?:number; name:string; mnemonicCode:string; sortOrder:number; status:Status; remark:string
  defaultSchedule:boolean; stageId?:string; pricingModes:Mode[]
  businessKey?:string; businessName?:string; linkRevision?:number
}
const props=defineProps<{kind:Kind}>()
const isOperation=computed(()=>props.kind==='operation')
const title=computed(()=>isOperation.value?'工序资料':'工段资料')
const label=computed(()=>isOperation.value?'工序':'工段')
const endpoint=computed(()=>'/production/catalog/'+props.kind)
const allowed=(operation:'list'|'add'|'edit'|'remove'|'import'|'export')=>can('production:'+props.kind+':list') && can('production:'+props.kind+':'+operation)
// 工序增改权限不包含修改系统参数权限。无参数权限时仍可查看当前行的业务并保存其他字段。
const canLink=computed(()=>isOperation.value && can('system:config:list') && can('system:config:edit'))
const originalBusiness=ref('')
const businessOptions=ref<{value:string;label:string}[]>([])
async function loadBusinessOptions() {
  if (!canLink.value || businessOptions.value.length) return
  try {
    const options=await foundationRequest<{key:string;name:string;usage:string}[]>('get','/production/catalog/operation/business-options')
    businessOptions.value=options.map(item=>({value:item.key,label:item.name+' · '+item.usage}))
  } catch (error) { message.error(foundationError(error)) }
}
const canImport=computed(()=>isOperation.value && allowed('add') && allowed('import'))
const canExport=computed(()=>isOperation.value && allowed('export'))
const statusOptions=[{value:'0',label:'启用'},{value:'1',label:'停用'}]
const pricingOptions=[{value:'time',label:'计时'},{value:'count',label:'计数'}]
const rows=ref<CatalogRow[]>([])
const stages=ref<StageOption[]>([])
const stageOptions=computed(()=>stages.value.map(stage=>({
  value:stage.id,label:stage.code+' · '+stage.name+(stage.status==='1'?'（已停用）':''),
})))
const dialogStageOptions=computed(()=>stageOptions.value.map((option,index)=>({
  ...option,disabled:stages.value[index]?.status==='1' && option.value!==originalStageId.value,
})))
const columns=computed<FoundationColumn[]>(()=>[
  {key:'code',title:'编码',width:110},
  {key:'name',title:label.value+'名称',width:190},
  {key:'mnemonicCode',title:'助记码',width:115},
  ...(isOperation.value?[
    {key:'stageName',title:'所属工段',width:165},
    {key:'businessName',title:'关联业务',width:155},
    {key:'pricingModes',title:'支持计价方式',width:160},
  ]:[{key:'defaultSchedule',title:'默认排期',width:110}]),
  {key:'sortOrder',title:'排序',width:100,numeric:true},
  {key:'status',title:'状态',width:96},
  {key:'remark',title:'备注',width:230},
  {key:'creatorName',title:'创建人',width:110},
  {key:'createTime',title:'创建时间',width:165},
  {key:'updaterName',title:'最后修改人',width:110},
  {key:'updateTime',title:'最后修改时间',width:165},
])
const keyword=ref('')
const statusFilter=ref<Status>()
const stageFilter=ref<string>()
const allOperationsKey='all-operations'
const sidebarCollapsed=ref(false)
const expandedStageKeys=ref<(string|number)[]>([allOperationsKey])
const selectedStage=computed(()=>stages.value.find(stage=>stage.id===stageFilter.value))
const stageTree=computed(()=>[{
  key:allOperationsKey,
  title:'全部工序',
  children:stages.value.map(stage=>({key:stage.id,title:stage.name,disabledStage:stage.status==='1'})),
}])
const stagesLoaded=ref(false)
const loading=ref(false)
const saving=ref(false)
const open=ref(false)
const autoCodeEnabled=ref<boolean>()
const originalStageId=ref<string>()
const codeInput=ref<{focus:(options?:{cursor:'all'})=>void}>()
const nameInput=ref<{focus:(options?:{cursor:'all'})=>void}>()
const emptyForm=():CatalogForm=>({code:'',name:'',mnemonicCode:'',sortOrder:0,status:'0',remark:'',defaultSchedule:false,stageId:undefined,pricingModes:[]})
const form=ref<CatalogForm>(emptyForm())
const reusedOperation=ref(false)
const suggestedCode=ref('')
let codeTouched=false
const importOpen=ref(false)
const importPreparing=ref(false)
const importAutoCode=ref<boolean>()
const exporting=ref(false)
const csvHeaders=['工序编码','工序名称','所属工段编码','助记码','支持计价方式','排序','状态','备注']
const previewFields=[{index:2,title:'所属工段编码',width:130}]
const codePattern=/^[A-Za-z0-9_.-]{1,20}$/
type CatalogFilters={keyword:string;status?:Status;stageId?:string}
let appliedFilters:CatalogFilters={keyword:''}
let queryId=0
let stageQueryId=0

/** 两页各用自己的最新查询结果，避免路由变化后旧请求覆盖列表。 */
async function load() {
  if (!allowed('list')) return
  const request=++queryId
  const filters={keyword:keyword.value.trim(),status:statusFilter.value,stageId:stageFilter.value}
  loading.value=true
  try {
    const result=await foundationRequest<CatalogRow[]>('get',endpoint.value,filters)
    if (request===queryId) {
      rows.value=result || []
      appliedFilters=filters
    }
  } catch (error) {
    if (request===queryId) message.error(foundationError(error))
  } finally {
    if (request===queryId) loading.value=false
  }
}

async function loadStages() {
  if (!isOperation.value || !allowed('list')) return false
  const request=++stageQueryId
  try {
    const result=await foundationRequest<StageOption[]>('get','/production/catalog/operation/stage-options')
    if (request!==stageQueryId || !isOperation.value) return false
    stages.value=result || []
    stagesLoaded.value=true
    // 工段在别处被移除时回到全部。停用工段仍保留在树中，供查询已有工序。
    if (stageFilter.value && !selectedStage.value) selectStage([allOperationsKey])
    return true
  } catch (error) {
    if (request===stageQueryId && isOperation.value) message.error(foundationError(error))
    return false
  }
}

/** 选中节点只改变工段范围，继续使用关键词和状态筛选。 */
function selectStage(keys:(string|number)[]) {
  const selected=keys[0]
  if (selected===undefined) return
  const next=selected===allOperationsKey ? undefined : String(selected)
  if (next===stageFilter.value) return
  stageFilter.value=next
  void load()
}

function reset() {
  keyword.value=''
  statusFilter.value=undefined
  stageFilter.value=undefined
  expandedStageKeys.value=[allOperationsKey]
  void load()
}

function edit(row?:CatalogRow) {
  if (!allowed(row?'edit':'add')) return
  originalStageId.value=row?.stageId
  originalBusiness.value=row?.businessKey || ''
  void loadBusinessOptions()
  open.value=true
  if (!row && isOperation.value) {
    prepareOperation()
    return
  }
  const modes:Mode[]=[]
  if (row?.supportsTime) modes.push('time')
  if (row?.supportsCount) modes.push('count')
  form.value=row ? {...row,defaultSchedule:!!row.defaultSchedule,pricingModes:modes} : emptyForm()
  autoCodeEnabled.value=undefined
  if (!row) {
    const draft=form.value
    // 只用于新增表单提示，保存取后端当时的有效参数。
    void foundationRequest<{enabled:boolean}>('get',endpoint.value+'/code-rule').then(rule=>{
      if (form.value===draft) autoCodeEnabled.value=rule.enabled
    }).catch(()=>{ /* 参数读取失败时仍可手工填写，并由保存接口校验。 */ })
  }
  void loadStages()
}

/** 直接新增取树中当前启用工段；连续新增沿用刚保存的工段和其他业务字段。 */
function prepareOperation(previous?:CatalogForm) {
  // 连续新增保留刚选的业务，但不继承旧工序的默认身份或修订号。
  originalBusiness.value=''
  const reuse=previous!==undefined
  const stage=selectedStage.value
  form.value=previous
    ? {...previous,id:undefined,revision:undefined,linkRevision:undefined,code:''}
    : {...emptyForm(),stageId:stage?.status==='0' ? stage.id : undefined}
  const draft=form.value
  reusedOperation.value=reuse
  autoCodeEnabled.value=undefined
  suggestedCode.value=''
  codeTouched=false
  void loadStages().then(loaded=>{
    if (loaded && form.value===draft && draft.stageId && !stages.value.some(stage=>stage.id===draft.stageId && stage.status==='0')) {
      draft.stageId=undefined
    }
  })
  void foundationRequest<{enabled:boolean;code:string}>('get',endpoint.value+'/next-code').then(rule=>{
    if (!open.value || form.value!==draft) return
    autoCodeEnabled.value=rule.enabled
    if (!codeTouched) {
      suggestedCode.value=rule.code
      draft.code=rule.code
    }
    if (!rule.enabled && reuse && !saving.value) codeInput.value?.focus({cursor:'all'})
  }).catch(()=>{ /* 建议读取失败时仍可手填或由保存接口重新校验发号。 */ })
}

/** 新建与编辑分别提交权限对应接口；旧工段仍可回显，归属校验由后端执行。 */
async function save(andAdd=false) {
  if (saving.value || !allowed(form.value.id?'edit':'add')) return
  const data=form.value
  if (!data.name.trim()) { message.warning('请填写'+label.value+'名称'); return }
  const code=data.code?.trim() || ''
  if (!code && (data.id || autoCodeEnabled.value===false)) { message.warning('请填写'+label.value+'编码'); return }
  if (code && !codePattern.test(code)) {
    message.warning('编码须为1至20位字母、数字、点、下划线或短横线')
    return
  }
  if (isOperation.value && !data.stageId) { message.warning('请选择所属工段'); return }
  const businessKey=data.businessKey || ''
  if (isOperation.value && businessKey && data.status==='1') {
    message.warning('请先解除关联业务再停用工序')
    return
  }
  // 仅提交手动变动，避免旧窗口用原选择覆盖另一入口刚保存的关联。
  const businessLink=canLink.value && businessKey!==originalBusiness.value ? {key:businessKey,revision:data.linkRevision} : undefined
  const url=endpoint.value
  let nextDraft:CatalogForm|undefined
  saving.value=true
  try {
    // 未手改的建议不作为手工编码提交，服务端在事务锁内分配实际序号。
    const automatic=isOperation.value && !data.id && !codeTouched && code===suggestedCode.value
    const saved=await foundationRequest<CatalogRow>(data.id?'put':'post',data.id?url+'/'+data.id:url,{...data,businessLink,code:automatic?'':code})
    if (endpoint.value===url && form.value===data) {
      if (andAdd && isOperation.value && !data.id) {
        // 同一个新增窗口里继续录入，使用本次保存结果，不写入跨弹窗的草稿。
        prepareOperation({...data,name:saved.name,remark:saved.remark,sortOrder:saved.sortOrder})
        nextDraft=form.value
      } else open.value=false
      message.success('已保存'+label.value+'资料')
      await load()
    }
  } catch (error) {
    if (endpoint.value===url) message.error(foundationError(error))
  } finally {
    saving.value=false
    if (nextDraft) {
      await nextTick()
      if (open.value && form.value===nextDraft) {
        const target=autoCodeEnabled.value===false ? codeInput.value : nameInput.value
        target?.focus({cursor:'all'})
      }
    }
  }
}

/** 上传前读取工段和规则，所有待导入行在服务端按当前权限与规则再次校验。 */
async function openImport() {
  if (!canImport.value || importPreparing.value) return
  importPreparing.value=true
  try {
    const [loaded,codeRule]=await Promise.all([
      loadStages(),
      foundationRequest<{enabled:boolean}>('get',endpoint.value+'/code-rule').catch(()=>undefined),
    ])
    if (!loaded || !canImport.value) return
    importAutoCode.value=codeRule?.enabled
    importOpen.value=true
  } finally { importPreparing.value=false }
}

function parseOperation(fields:string[]) {
  const [code='',name='',stageCode='',mnemonicCode='',pricing='',order='',status='',remark='']=fields
  if (!code && importAutoCode.value===false) throw new Error('工序自动编码已关闭，请填写工序编码')
  if (code && !codePattern.test(code)) throw new Error('工序编码须为1至20位字母、数字、点、下划线或短横线')
  if (!name || name.length>100) throw new Error('工序名称必填，最多100字')
  const stage=stages.value.find(item=>item.code.toLowerCase()===stageCode.toLowerCase())
  if (!stage) throw new Error('请填写已存在的所属工段编码')
  if (stage.status==='1') throw new Error('所属工段已停用，请填写启用的工段编码')
  if (mnemonicCode && !/^[A-Za-z0-9]{1,100}$/.test(mnemonicCode)) throw new Error('助记码仅允许100位以内的英文字母和数字')
  const pricingModes:Mode[]=pricing ? pricing.split(/[、,，]/).map(part=>{
    const mode=pricingOptions.find(option=>option.label===part.trim())
    if (!mode) throw new Error('计价方式仅支持计时和计数，多项用顿号分隔')
    return mode.value as Mode
  }) : []
  if (order && (!/^\d+$/.test(order) || Number(order)>2147483647)) throw new Error('排序须为0至2147483647的整数')
  if (status && status!=='启用' && status!=='停用') throw new Error('状态须为启用或停用')
  if (remark.length>500) throw new Error('备注最多500字')
  return {code,name,stageId:stage.id,mnemonicCode,pricingModes,sortOrder:Number(order),status:status==='停用'?'1':'0',remark}
}

function importOperation(payload:Record<string,unknown>) {
  return foundationRequest('post','/production/catalog/operation/import',payload)
}

/** 导出当前已应用筛选下的完整清单，列与导入模板一致。 */
async function exportOperations() {
  if (!canExport.value || loading.value || exporting.value) return
  exporting.value=true
  try {
    const data=await foundationRequest<CatalogRow[]>('get','/production/catalog/operation/export',appliedFilters)
    const lines=data.map(row=>[
      row.code,row.name,row.stageCode ?? '',row.mnemonicCode,
      [row.supportsTime?'计时':'',row.supportsCount?'计数':''].filter(Boolean).join('、'),
      String(row.sortOrder),row.status==='0'?'启用':'停用',row.remark ?? '',
    ])
    downloadFoundationFile('工序资料.csv',encodeCsv([csvHeaders,...lines],true))
  } catch (error) {
    message.error(foundationError(error))
  } finally { exporting.value=false }
}

/** 启停和删除都以当前行修订号为准，确认弹窗内展示服务端拒绝原因。 */
function toggleStatus(row:CatalogRow) {
  if (!allowed('edit')) return
  const status=row.status==='0'?'1':'0'
  const action=status==='0'?'启用':'停用'
  const url=endpoint.value+'/'+row.id+'/status'
  return confirmStatusChange({
    title:action+label.value,
    content:'确认'+action+'「'+row.name+'」吗？',
    okText:'确认',cancelText:'取消',
    async onOk() {
      try {
        await foundationRequest('put',url,{status,revision:row.revision})
        message.success('已'+action)
      } catch (error) { message.error(foundationError(error)) }
      await load()
    },
  })
}

function remove(row:CatalogRow) {
  if (!allowed('remove')) return
  const url=endpoint.value+'/'+row.id+'?revision='+row.revision
  Modal.confirm({
    title:'删除'+label.value,
    content:'确认删除「'+row.name+'」吗？删除后无法恢复。',
    okText:'确认删除',cancelText:'取消',okButtonProps:{danger:true},
    async onOk() {
      try {
        await foundationRequest('delete',url)
        message.success('资料已删除')
      } catch (error) { message.error(foundationError(error)) }
      await load()
    },
  })
}

watch(()=>props.kind,()=>{
  open.value=false
  importOpen.value=false
  appliedFilters={keyword:''}
  rows.value=[]
  stages.value=[]
  stagesLoaded.value=false
  reset()
  void loadStages()
},{immediate:true})
onActivated(()=>{
  void loadStages()
  // 从参数设置切回已缓存的工序页时刷新当前查询，保留未提交的表单。
  if (isOperation.value && !loading.value && !open.value) void load()
})
</script>

<template>
  <StandardListLayout v-model:collapsed="sidebarCollapsed">
    <template #filters>
      <label class="zy-filter-field"><span>关键词</span><a-input v-model:value="keyword" allow-clear placeholder="编码、名称或助记码" @press-enter="load" /></label>
      <label class="zy-filter-field"><span>状态</span><a-select v-model:value="statusFilter" allow-clear
        placeholder="全部状态" :options="statusOptions" style="width:116px" @change="load" /></label>
      <a-tag v-if="isOperation && sidebarCollapsed && selectedStage" closable
        @close="selectStage([allOperationsKey])">工段 · {{ selectedStage.name }}</a-tag>
    </template>
    <template v-if="isOperation" #sidebar>
      <div class="stage-tree-heading">工段</div>
      <a-tree class="stage-tree" block-node aria-label="工段筛选" :tree-data="stageTree"
        :selected-keys="[stageFilter ?? allOperationsKey]" v-model:expanded-keys="expandedStageKeys" @select="selectStage">
        <template #title="{ title: nodeTitle, disabledStage }">
          <span class="stage-tree-label" :title="nodeTitle">{{ nodeTitle }}</span>
          <a-tag v-if="disabledStage" class="stage-tree-status">已停用</a-tag>
        </template>
      </a-tree>
      <a-empty v-if="stagesLoaded && !stages.length" description="暂无工段" :image-style="{height:'40px'}" />
    </template>
    <FoundationTable :key="kind" page-toolbar :storage-key="'production_catalog_'+kind" :columns="columns"
      :rows="rows" :loading="loading" :action-width="136" :compact-column-widths="isOperation">
      <template #actions>
        <a-button v-if="allowed('add')" type="primary" @click="edit()"><template #icon><PlusOutlined /></template>新增</a-button>
        <a-button type="primary" @click="load"><template #icon><SearchOutlined /></template>查询</a-button>
        <a-button @click="reset">重置</a-button>
      </template>
      <template #toolbar-actions>
        <a-button v-if="canImport" :loading="importPreparing" @click="openImport"><template #icon><UploadOutlined /></template>导入</a-button>
        <a-button v-if="canExport" :disabled="loading" :loading="exporting" @click="exportOperations"><template #icon><DownloadOutlined /></template>导出</a-button>
      </template>
      <template #cell="{column,row}">
        <StandardStatusAction v-if="column.key==='status'" :checked="row.status==='0'" :disabled="!allowed('edit')"
          :aria-label="row.name+'状态'" :change-status="() => toggleStatus(row)" />
        <span v-else-if="column.key==='defaultSchedule'">{{ row.defaultSchedule?'是':'否' }}</span>
        <a-space v-else-if="column.key==='businessName'" :size="4">
          {{ row.businessName || '—' }}<a-tag v-if="row.businessDefault" color="blue">默认</a-tag>
        </a-space>
        <a-space v-else-if="column.key==='pricingModes'" :size="0" wrap>
          <a-tag v-if="row.supportsTime" color="blue">计时</a-tag><a-tag v-if="row.supportsCount" color="cyan">计数</a-tag>
          <span v-if="!row.supportsTime && !row.supportsCount">—</span>
        </a-space>
        <span v-else-if="column.key==='stageName'">{{ row.stageName }}<span v-if="row.stageStatus==='1'">（已停用）</span></span>
        <span v-else :title="row[column.key]">{{ row[column.key] ?? '—' }}</span>
      </template>
      <template #action="{row}">
        <a-space :size="6">
          <a-button v-if="allowed('edit')" size="small" @click="edit(row)">编辑</a-button>
          <a-button v-if="allowed('remove')" size="small" danger @click="remove(row)">删除</a-button>
        </a-space>
      </template>
    </FoundationTable>
  </StandardListLayout>

  <a-modal v-model:open="open" :title="(form.id?'编辑':'新增')+title" :width="550" :mask-closable="false"
    :closable="!saving" :keyboard="!saving" centered :body-style="{maxHeight:'70vh',overflowY:'auto'}">
    <a-form layout="vertical" :model="form" :disabled="saving" v-business-form-keyboard="{enabled:open && !form.id && !saving,submit:()=>save()}">
      <StandardFormKeyboardHint v-if="!form.id" action="保存" />
      <div v-if="isOperation && !form.id" class="operation-continue">
        <span>{{ reusedOperation ? '已带入刚保存的工序内容。请修改工序名称或所属工段后保存。' : '连续录入时可用「保存并新增」，新一条会带入本次内容。' }}</span>
        <a-button v-if="reusedOperation" type="link" size="small" :disabled="saving" @click="prepareOperation()">清空内容</a-button>
      </div>
      <a-row :gutter="12">
        <a-col :span="12"><a-form-item label="编码" :required="!!form.id || autoCodeEnabled===false">
          <a-input ref="codeInput" v-model:value="form.code" :maxlength="20" :placeholder="form.id || autoCodeEnabled===false?'请输入编码':'可手填，留空时按自动编码规则生成'" @input="codeTouched=true" />
        </a-form-item></a-col>
        <a-col :span="12"><a-form-item :label="label+'名称'" required><a-input ref="nameInput" v-model:value="form.name" :maxlength="isOperation?100:80" /></a-form-item></a-col>
        <a-col :span="12"><a-form-item label="助记码"><a-input v-model:value="form.mnemonicCode" :maxlength="100" placeholder="留空按名称生成" /></a-form-item></a-col>
        <a-col :span="12"><a-form-item label="排序"><a-input-number v-model:value="form.sortOrder" :min="0" :max="2147483647" :precision="0" style="width:100%" /></a-form-item></a-col>
        <a-col v-if="isOperation" :span="12"><a-form-item label="所属工段" required>
          <a-select v-model:value="form.stageId" show-search option-filter-prop="label" placeholder="选择工段" :options="dialogStageOptions" />
        </a-form-item></a-col>
        <a-col v-if="isOperation" :span="12"><a-form-item label="支持计价方式"><a-checkbox-group v-model:value="form.pricingModes" :options="pricingOptions" /></a-form-item></a-col>
        <a-col v-else :span="12"><a-form-item label="默认排期"><a-checkbox v-model:checked="form.defaultSchedule">新计划默认带入</a-checkbox></a-form-item></a-col>
        <a-col v-if="isOperation" :span="12"><a-form-item label="关联业务">
          <a-select v-if="canLink && businessOptions.length" v-model:value="form.businessKey" allow-clear show-search
            option-filter-prop="label" :options="businessOptions" placeholder="普通工序可留空" :disabled="form.status==='1' && !form.businessKey" />
          <a-input v-else :value="form.businessName || '未关联'" readonly :title="canLink ? '正在读取业务选项' : '需参数设置编辑权限才能修改'" />
        </a-form-item></a-col>
        <a-col :span="12"><a-form-item label="状态"><a-select v-model:value="form.status" :options="statusOptions" /></a-form-item></a-col>
        <a-col :span="24"><a-form-item label="备注"><a-textarea v-model:value="form.remark" :rows="2" :maxlength="500" /></a-form-item></a-col>
      </a-row>
    </a-form>
    <template #footer>
      <a-button :disabled="saving" @click="open=false">取消</a-button>
      <a-button v-if="isOperation && !form.id" :loading="saving" @click="save(true)">保存并新增</a-button>
      <a-button type="primary" :loading="saving" @click="save()">保存</a-button>
    </template>
  </a-modal>
  <FoundationImport v-if="canImport" v-model:open="importOpen" title="工序导入" :headers="csvHeaders"
    :preview-fields="previewFields" allow-empty-code protect-spreadsheet
    help="下载 CSV 模板，按启用的工段编码填写所属工段。开启自动编码时工序编码可留空。计价方式可填计时、计数或同时填写两项。导入只新增，失败行可下载修正后重试。"
    :parse="parseOperation" :submit="importOperation"
    :duplicate-key="payload=>payload.code ? 'code:'+payload.code.toLowerCase() : 'name:'+payload.stageId+':'+payload.name.toLowerCase()"
    @done="load" />
</template>

<style scoped>
.operation-continue { display:flex; justify-content:space-between; align-items:center; gap:8px; margin-bottom:10px; color:#62758f; }
.stage-tree-heading { padding:12px 14px; border-bottom:1px solid #f0f2f5; font-weight:600; }
.stage-tree { padding:8px; }
.stage-tree :deep(.ant-tree-title) { display:flex; align-items:center; gap:6px; min-width:0; }
.stage-tree-label { min-width:0; overflow:hidden; white-space:nowrap; text-overflow:ellipsis; }
.stage-tree-status { flex:none; margin-inline-end:0; }
</style>
