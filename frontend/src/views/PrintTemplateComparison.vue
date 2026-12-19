<!--
文件版本：2.1.2
文件用途：织云正式打印模板列表、新建向导、设计器和真实数据预览。
功能目的：集中维护打印模板，并在同一页面设计和预览。
设计思路：模板按设计引擎和业务来源保存在服务器，数据权限沿用各功能的现有接口。
实现方法：两个入口复用同一工作流。新建先选业务来源；编辑时另选真实记录供预览和打印。
关键约束：模板维护权限和业务源读取权限分别判断；预览数据不写入模板
依赖与引用：frontend/src/utils/printComparison.ts；frontend/src/components/PrintPdfmeEditor.vue；frontend/src/components/PrintHiprintEditor.vue
初始开发人员：待追溯
初始开发时间：2026-12-16
当前责任人：待确认
最近修改人员：待确认
AI辅助工具：Codex
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-历史代码首轮审查，补齐文件头。2026-12-16，列表请求失败时显示中文提示和重试入口。
修改标记：ZY-ERP-20261219-历史代码首轮审查，上传固定底稿时提示动态元件的输出限制。
最近测试时间：2026-12-19
测试人员：待确认
测试状态：完成隔离工作树结构检查，回归和构建结果汇总见审查记录。
测试范围与记录位置：模板列表、设计器和业务记录预览构建；Docs/功能任务/ZY-ERP-20261216-正式打印模板.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
-->
<script setup lang="ts">
import { computed, defineAsyncComponent, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { Modal, message } from 'ant-design-vue'
import { PAGE_SIZE_PRESETS } from '@pdfme/common'
import { isAxiosError } from 'axios'
import { useRoute, useRouter } from 'vue-router'
import cssUrl from 'vue-plugin-hiprint/dist/print-lock.css?url'
import FoundationTable from '../components/FoundationTable.vue'
import StandardListLayout from '../components/StandardListLayout.vue'
import { can } from '../utils/perms'
import { businessPermissions, loadBusinessPrintSource, loadPrintRecords, passComparisonSource, printDefinition,
  readTemplate, readTemplates, registeredKinds, removeTemplate, takeComparisonSource, writeTemplate,
  type Engine, type Layout, type PrintKind, type PrintRecord, type PrintSource, type SavedTemplate } from '../utils/printComparison'

const props=defineProps<{engine:Engine}>()
const route=useRoute()
const router=useRouter()
const owner=sessionStorage.getItem('userId') || ''
const engineName=props.engine
const otherEngine=props.engine==='pdfme'?'hiprint':'pdfme'
const currentRoute=props.engine==='pdfme'?'PrintPdfmeComparison':'PrintHiprintComparison'
const engines={
  pdfme:defineAsyncComponent(()=>import('../components/PrintPdfmeEditor.vue')),
  hiprint:defineAsyncComponent(()=>import('../components/PrintHiprintEditor.vue')),
}
type Surface = {
  snapshot:()=>unknown; add:(key:string,code?:string)=>void; bind?:(key:string|null)=>void;
  tableColumns:(keys:string[])=>void; resize:()=>void; print:()=>Promise<void>;
  selectedTableColumns?:()=>string[]|undefined;
  preview:()=>Promise<{blob?:Blob;html?:string}>;
  importDesign?:(value:unknown)=>Promise<void>; replaceBackground?:(file:File)=>Promise<void>; clearBackground?:()=>Promise<void>;
  openNative?:(mode:'viewer'|'form'|'repeat'|'fonts'|'expression'|'help')=>Promise<void>; downloadPdf?:(name:string,fillable?:boolean)=>Promise<void>;
}
const surface=ref<Surface>()
const kind=ref<PrintKind>('order')
const definition=computed(()=>printDefinition(kind.value))
const names=registeredKinds.map(({value,label})=>({value,label}))
const titles=Object.fromEntries(names.map(({value,label})=>[value,label]))
const active=ref<SavedTemplate>()
const stage=ref<'list'|'design'>('list')
const editName=ref('')
const canEdit=computed(()=>can('system:print-template:'+(active.value?'edit':'add')))
const defaultFrame=(value:PrintKind):Layout['frame']=>{
  const [width,height]=printDefinition(value).size
  return {width,height,margins:value==='label'?[2,3,2,3]:[12,12,12,12]}
}
const frame=ref(defaultFrame('order'))
const paperOpen=ref(false)
const paperDraft=ref(defaultFrame('order'))
const initial=ref<unknown>()
const editorKey=ref(0)
const ready=ref(false)
const error=ref('')
const busy=ref(false)
const dirty=ref(false)
const fieldSearch=ref('')
const binding=ref<string|null>(null)
const pdf=ref('')
const html=ref('')
const fixedPaper=ref(false)
const pdfFileInput=ref<HTMLInputElement>()
const pdfImport=ref<'template'|'background'>('template')
const wizardOpen=ref(false)
const newName=ref('')
const newSource=ref<PrintKind>()
const listRows=ref<SavedTemplate[]>([])
const listPage=ref(1)
const listPageSize=ref(20)
const listTotal=ref(0)
const listLoading=ref(false)
const listError=ref('')
const filterSource=ref<PrintKind>()
const filterName=ref('')
const listColumns=[
  {key:'name',title:'模板名称',width:260},
  {key:'businessType',title:'业务来源',width:150},
  {key:'updatedBy',title:'最后修改人',width:130},
  {key:'updatedAt',title:'最后修改时间',width:180},
]
const recordOpen=ref(false)
const recordQuery=ref('')
const recordPage=ref(1)
const recordTotal=ref(0)
const recordLoading=ref(false)
const recordRows=ref<PrintRecord[]>([])
const record=ref<PrintRecord>()
const recordSource=ref<PrintSource>()
const columnsOpen=ref(false)
const columns=ref<string[]>([])
const source=computed<PrintSource>(()=>recordSource.value ?? {
  values:Object.fromEntries(definition.value.fields.map((item)=>[item.key,item.image?'':item.key==='code'&&kind.value==='label'?'SAMPLE-001':item.label])),
  rows:[],
})
const displayedFields=computed(()=>definition.value.fields.filter((item)=>item.label.includes(fieldSearch.value.trim())))
const labelPresets=[{label:'80 × 50 标签',width:80,height:50},
  {label:'60 × 40 标签',width:60,height:40},{label:'100 × 60 标签',width:100,height:60}]
const pagePresets=props.engine==='pdfme'
  ? [...Object.entries(PAGE_SIZE_PRESETS).flatMap(([name,{width,height}])=>[
    {label:name+' 纵向',width,height},{label:name+' 横向',width:height,height:width},
  ]),...labelPresets]
  : [{label:'A4 纵向',width:210,height:297},{label:'A4 横向',width:297,height:210},
    {label:'A3',width:297,height:420},{label:'A5',width:148,height:210},...labelPresets]
const paperSides=['上','右','下','左']
let listRequest=0
let recordRequest=0
let templateRequest=0
let searchRequest=0

function errorText(err:unknown,fallback:string){
  if(isAxiosError(err)) {
    if(err.code==='ECONNABORTED' || err.code==='ETIMEDOUT') return fallback+'，请求超时，请重试。'
    if(err.code==='ERR_NETWORK' || [502,503,504].includes(err.response?.status ?? 0)) return fallback+'，暂时无法连接服务，请重试。'
    return fallback+'，请重试。'
  }
  return err instanceof Error?err.message:fallback
}
function notify(err:unknown,fallback:string){message.error(errorText(err,fallback))}
function closePreview(){
  if(pdf.value) URL.revokeObjectURL(pdf.value)
  pdf.value=''
  html.value=''
}
function copyFrame(value:Layout['frame']):Layout['frame']{
  return {width:value.width,height:value.height,margins:[...value.margins] as Layout['frame']['margins']}
}
function guardChange(action:()=>void) {
  if(dirty.value) Modal.confirm({title:'模板修改尚未保存',content:'确定离开设计页吗？',onOk:action})
  else action()
}
async function loadList(reset=false){
  if(reset) listPage.value=1
  const request=++listRequest
  listError.value=''
  listLoading.value=true
  try{
    const result=await readTemplates(props.engine,filterSource.value||'',filterName.value.trim(),listPage.value,listPageSize.value)
    if(request===listRequest){listRows.value=result.rows;listTotal.value=result.total}
  }catch(err){if(request===listRequest) listError.value=errorText(err,'无法查询打印模板')}
  finally{if(request===listRequest) listLoading.value=false}
}
function changePage(page:number,size:number){listPage.value=page;listPageSize.value=size;void loadList()}
function resetList(){
  filterName.value=''
  filterSource.value=undefined
  void loadList(true)
}
function startNew(){
  newName.value=''
  newSource.value=filterSource.value
  wizardOpen.value=true
}
function setupDesign(businessType:PrintKind,name:string,saved?:SavedTemplate){
  ++recordRequest
  closePreview()
  kind.value=businessType
  active.value=saved
  editName.value=name
  frame.value=saved ? copyFrame(saved.paper) : defaultFrame(businessType)
  fixedPaper.value=false
  initial.value=saved?.design
  record.value=undefined
  recordSource.value=undefined
  searchRequest++
  ready.value=false
  error.value=''
  binding.value=null
  fieldSearch.value=''
  dirty.value=false
  stage.value='design'
  editorKey.value++
  const fromRealRecord = incomingRecord()
  if(fromRealRecord) void pickRecord(fromRealRecord)
}
function createDesign(){
  const name=newName.value.trim()
  if(!name || !newSource.value){message.warning('请输入模板名称并选择业务来源');return}
  wizardOpen.value=false
  setupDesign(newSource.value,name)
  dirty.value=true
}
async function edit(item:SavedTemplate){
  const request=++templateRequest
  busy.value=true
  try{
    const saved=await readTemplate(item.id)
    if(request===templateRequest) setupDesign(saved.businessType,saved.name,saved)
  }catch(err){if(request===templateRequest) notify(err,'无法读取打印模板')}
  finally{if(request===templateRequest) busy.value=false}
}
function remove(item:SavedTemplate){
  Modal.confirm({title:'删除打印模板',content:'确定删除“'+item.name+'”？',okType:'danger',okText:'删除',async onOk(){
    try{await removeTemplate(item);message.success('模板已删除');await loadList()}
    catch(err){notify(err,'模板删除失败');return Promise.reject(err)}
  }})
}
function back(){
  guardChange(()=>{
    ++recordRequest
    closePreview()
    dirty.value=false
    stage.value='list'
    void loadList()
  })
}
async function save(){
  if(busy.value || !canEdit.value) return
  if(!editName.value.trim()) return message.warning('请输入模板名称')
  const document=surface.value?.snapshot()
  if(!document) return message.warning('设计器尚未加载')
  busy.value=true
  try{
    const result=await writeTemplate(props.engine,{name:editName.value.trim(),kind:kind.value,frame:copyFrame(frame.value),document},active.value)
    active.value=result
    editName.value=result.name
    dirty.value=false
    message.success('打印模板已保存')
  }catch(err){notify(err,'模板保存失败')}
  finally{busy.value=false}
}

function exportLayout(native=false){
  const design=surface.value?.snapshot()
  if(!design) return message.warning('设计器尚未加载')
  const payload=native ? design : {engine:props.engine,businessType:kind.value,name:editName.value,paper:copyFrame(frame.value),design}
  const url=URL.createObjectURL(new Blob([JSON.stringify(payload,null,2)],{type:'application/json'}))
  const link=document.createElement('a')
  link.href=url
  link.download=(editName.value||definition.value.label)+(native?'-原生':'-'+props.engine)+'.json'
  link.click()
  setTimeout(()=>URL.revokeObjectURL(url),1000)
}
function updatePaper(value:Layout['frame'],fixed:boolean){frame.value=copyFrame(value);fixedPaper.value=fixed}
function choosePdfFile(format:'template'|'background'){
  pdfImport.value=format
  if(pdfFileInput.value){
    pdfFileInput.value.accept=format==='template'?'.json,application/json':'.pdf,application/pdf'
    pdfFileInput.value.click()
  }
}
function readPdfFile(event:Event){
  const input=event.target as HTMLInputElement
  const file=input.files?.[0]
  input.value=''
  if(!file || !surface.value || !canEdit.value) return
  const format=pdfImport.value
  const editor=surface.value
  const apply=async()=>{
    if(surface.value!==editor) return
    busy.value=true
    try{
      if(format==='background') await editor.replaceBackground?.(file)
      else {
        if(file.size>12_000_000) throw Error('PDF 模板超过 12 MB')
        const value=JSON.parse(await file.text())
        if(value?.engine && (value.engine!=='pdfme' || value.businessType!==kind.value))
          throw Error('请选择同一业务来源的 PDF 模板文件')
        await editor.importDesign?.(value?.engine ? value.design : value)
      }
      closePreview()
      message.success('已应用到设计页，请保存模板')
    }catch(err){notify(err,'无法读取 PDF 模板文件')}
    finally{busy.value=false}
  }
  Modal.confirm({title:format==='template'?'导入版式并替换当前设计':'设置 PDF 底稿',
    content:format==='template'?'导入文件中的元件和纸张设置会应用到当前模板。':
      '现有元件会按页叠在底稿上，原固定页眉页脚设置会被替换。底稿页数和尺寸固定，含表格、列表或设为「扩展」的文字时，需要改为可分页纸张才能输出。',onOk:apply})
}
function clearPdfBackground(){
  Modal.confirm({title:'改为可分页纸张',content:'移除底稿并保留已添加的元件。表格、列表和设为「扩展」的文字可按纸张自动分页。',async onOk(){
    try{await surface.value?.clearBackground?.();closePreview()}
    catch(err){notify(err,'无法移除底稿')}
  }})
}
async function downloadPdf(fillable=false){
  if(busy.value) return
  busy.value=true
  const suffix=fillable?'-可填写':recordSource.value?'':'-样张'
  try{await surface.value?.downloadPdf?.((editName.value||definition.value.label)+suffix,fillable)}
  catch(err){notify(err,'无法生成 PDF')}
  finally{busy.value=false}
}
function showPaper(){paperDraft.value=copyFrame(frame.value);paperOpen.value=true}
function usePreset(index:unknown){
  const preset=pagePresets[Number(index)]
  if(!preset) return
  paperDraft.value.width=preset.width
  paperDraft.value.height=preset.height
  if(preset.height<=60) paperDraft.value.margins=[2,3,2,3]
}
async function applyPaper(){
  const {width,height,margins:[top,right,bottom,left]}=paperDraft.value
  if(![width,height,top,right,bottom,left].every(Number.isFinite)||width<20||width>1000||height<20||height>1000 ||
    [top,right,bottom,left].some((item)=>item<0)||top+bottom+8>=height||left+right+8>=width){
    message.warning('请核对纸张宽高和四边边距，留出至少 8 mm 的内容区域')
    return
  }
  frame.value=copyFrame(paperDraft.value)
  await nextTick()
  surface.value?.resize()
  paperOpen.value=false
}
function showColumns(){columns.value=[...(surface.value?.selectedTableColumns?.() ?? definition.value.defaultColumns)];columnsOpen.value=true}
function applyColumns(){
  if(!columns.value.length) return message.warning('请至少选择一个明细字段')
  surface.value?.tableColumns(columns.value)
  columnsOpen.value=false
}
function setBinding(key:string|null){
  try{surface.value?.bind?.(key)}
  catch(err){notify(err,'请先选中画布中的元件')}
}
async function findRecords(reset=false){
  if(reset) recordPage.value=1
  const search=++searchRequest
  recordLoading.value=true
  try{
    const data=await loadPrintRecords(kind.value,recordQuery.value.trim(),recordPage.value)
    if(search===searchRequest){recordRows.value=data.rows;recordTotal.value=data.total}
  }catch(err){if(search===searchRequest) notify(err,'无法查询业务记录')}
  finally{if(search===searchRequest) recordLoading.value=false}
}
function openRecords(){
  if(!can(businessPermissions[kind.value]))return message.warning('当前账号没有该业务资料的查看权限')
  recordQuery.value=''
  recordOpen.value=true
  void findRecords(true)
}
async function pickRecord(item:PrintRecord){
  const request=++recordRequest
  recordLoading.value=true
  try{
    const data=await loadBusinessPrintSource(kind.value,item)
    if(request!==recordRequest) return
    record.value={...item,label:kind.value==='order'&&data.values.orderNo ? [data.values.orderNo,data.values.customer].filter(Boolean).join(' · ') : item.label}
    recordSource.value=data
    recordOpen.value=false
    closePreview()
  }catch(err){if(request===recordRequest) notify(err,'无法读取业务记录')}
  finally{if(request===recordRequest) recordLoading.value=false}
}
async function run(mode:'preview'|'print'){
  if(busy.value || !surface.value) return
  if(!recordSource.value) return message.warning('请先选择一条真实业务记录')
  busy.value=true
  try{
    if(mode==='print') await surface.value.print()
    else {
      const result=await surface.value.preview()
      closePreview()
      if(result.blob) pdf.value=URL.createObjectURL(result.blob)
      if(result.html) html.value=`<!doctype html><meta charset="utf-8"><link rel="stylesheet" href="${cssUrl}"><style>body{background:#e9eef5;margin:0;padding:22px}.hiprint-printPaper{margin:0 auto 18px;background:white;box-shadow:0 2px 12px #0002}</style>${result.html}`
    }
  }catch(err){notify(err,'未能生成打印稿，请检查模板')}
  finally{busy.value=false}
}
let transferredRecord:PrintRecord|undefined
let transferredType:PrintKind|undefined
function incomingRecord(){
  const id=route.query.orderId
  if(kind.value==='order' && id!==undefined){
    // 客户订单的打印入口明确指定单据，不能回退到上一次对照的记录。
    if(typeof id==='string' && /^\d+$/.test(id) && can(businessPermissions.order))
      return {id,label:'客户订单',data:{}}
    return undefined
  }
  if(transferredType===kind.value) return transferredRecord
}
function switchEngine(){
  guardChange(()=>{
    passComparisonSource({owner,engine:otherEngine,kind:kind.value,record:record.value})
    dirty.value=false
    stage.value='list'
    closePreview()
    void router.push({name:otherEngine==='pdfme'?'PrintPdfmeComparison':'PrintHiprintComparison',
      query:{businessType:kind.value,...(kind.value==='order' && record.value ? {orderId:record.value.id}:{}),compare:String(Date.now())}})
  })
}
watch(()=>[route.name,route.query.businessType,route.query.orderId,route.query.compare] as const,([routeName,businessType,orderId])=>{
  if(routeName!==currentRoute) return
  // 对照记录只用于该次引擎跳转；普通进入和重新进入都要清掉上一次的来源。
  const transfer=route.query.compare ? takeComparisonSource(owner,props.engine) : undefined
  transferredRecord=transfer?.record
  transferredType=transfer?.kind
  const value=orderId?'order':transfer?.kind || businessType
  if(registeredKinds.some((item)=>item.value===value)) filterSource.value=value as PrintKind
  else filterSource.value=undefined
  if(value && stage.value==='design'){
    guardChange(()=>{stage.value='list';dirty.value=false;closePreview();void loadList(true)})
  } else if(stage.value==='list') void loadList(true)
},{immediate:true})
onBeforeUnmount(()=>{listRequest++;recordRequest++;templateRequest++;searchRequest++;closePreview()})
</script>

<template>
  <StandardListLayout v-if="stage==='list'">
    <template #filters>
      <label class="zy-filter-field"><span>模板名称</span><a-input v-model:value="filterName" allow-clear placeholder="搜索模板名称" @press-enter="loadList(true)" /></label>
      <label class="zy-filter-field"><span>业务来源</span><a-select v-model:value="filterSource" :options="names" allow-clear placeholder="全部来源" style="width:170px" @change="loadList(true)" /></label>
    </template>
    <a-alert v-if="listError" class="print-list-error" type="error" :message="listError" show-icon>
      <template #action><a-button size="small" @click="loadList()">重试</a-button></template>
    </a-alert>
    <FoundationTable page-toolbar :storage-key="'print_template_'+engine" :columns="listColumns" :rows="listRows" :loading="listLoading" :action-width="160"
      :server-total="listTotal" :server-page="listPage" :server-page-size="listPageSize" @page-change="changePage">
      <template #actions>
        <a-button v-if="can('system:print-template:add')" type="primary" @click="startNew">新建模板</a-button>
        <a-button type="primary" @click="loadList(true)">查询</a-button><a-button @click="resetList">重置</a-button>
      </template>
      <template #cell="{column,row}">
        <span v-if="column.key==='businessType'">{{titles[row.businessType] || row.businessType}}</span>
        <span v-else-if="column.key==='updatedAt'">{{String(row.updatedAt || '').replace('T',' ').slice(0,19)}}</span>
        <span v-else>{{row[column.key] || '—'}}</span>
      </template>
      <template #action="{row}">
        <a-space>
          <a-button size="small" :disabled="busy" @click="edit(row)">{{can('system:print-template:edit')?'编辑':'查看'}}</a-button>
          <a-button v-if="can('system:print-template:remove')" size="small" danger @click="remove(row)">删除</a-button>
        </a-space>
      </template>
    </FoundationTable>
  </StandardListLayout>

  <section v-else class="compare-page">
    <header class="compare-header">
      <a-button :disabled="busy" @click="back">返回列表</a-button>
      <a-input v-if="canEdit" v-model:value="editName" aria-label="模板名称" placeholder="模板名称" :maxlength="100" style="width:230px" @change="dirty=true" />
      <h1 v-else>{{editName}}</h1>
      <a-tag color="blue">{{definition.label}}</a-tag><span class="muted">{{engineName}}</span>
      <span v-if="dirty" class="muted">未保存</span>
      <a-space class="compare-actions">
        <a-button :disabled="busy" @click="switchEngine">用 {{otherEngine}} 对照</a-button>
        <a-button v-if="pdf || html" @click="closePreview">返回设计</a-button>
        <a-button v-if="canEdit" type="primary" :disabled="!ready || busy" @click="save">保存模板</a-button>
        <a-button :disabled="!ready || busy" @click="exportLayout()">导出模板</a-button>
        <a-button :disabled="!ready" :loading="busy" @click="run('preview')">预览</a-button>
        <a-button :disabled="!ready" :loading="busy" @click="run('print')">浏览器打印</a-button>
        <a-dropdown v-if="engine==='pdfme'" :trigger="['click']">
          <a-button :disabled="!ready || busy">更多 PDF 功能</a-button>
          <template #overlay>
            <a-menu>
              <a-menu-item key="viewer" @click="surface?.openNative?.('viewer')">原生预览</a-menu-item>
              <a-menu-item key="form" @click="surface?.openNative?.('form')">表单试填</a-menu-item>
              <a-menu-item key="download" @click="downloadPdf()">{{recordSource?'下载打印 PDF':'下载 PDF 样张'}}</a-menu-item>
              <a-menu-item key="fillable" @click="downloadPdf(true)">下载可填写 PDF</a-menu-item>
              <a-menu-divider />
              <a-menu-item key="export" @click="exportLayout(true)">导出原生模板 JSON</a-menu-item>
              <a-menu-item v-if="canEdit" key="import" @click="choosePdfFile('template')">导入模板 JSON</a-menu-item>
              <a-menu-item v-if="canEdit" key="base" @click="choosePdfFile('background')">上传 PDF 底稿</a-menu-item>
              <a-menu-item v-if="canEdit && fixedPaper" key="clear" @click="clearPdfBackground">改为可分页纸张</a-menu-item>
              <a-menu-item v-if="canEdit && !fixedPaper" key="repeat" @click="surface?.openNative?.('repeat')">固定页眉页脚</a-menu-item>
              <a-menu-item v-if="canEdit" key="expression" @click="surface?.openNative?.('expression')">计算文字</a-menu-item>
              <a-menu-item v-if="canEdit" key="fonts" @click="surface?.openNative?.('fonts')">模板字体和色彩</a-menu-item>
              <a-menu-divider />
              <a-menu-item key="help" @click="surface?.openNative?.('help')">设计操作说明</a-menu-item>
            </a-menu>
          </template>
        </a-dropdown>
        <input v-if="engine==='pdfme'" ref="pdfFileInput" type="file" hidden @change="readPdfFile" />
      </a-space>
    </header>
    <div class="compare-toolbar">
      <a-button :disabled="!ready || !canEdit || fixedPaper" @click="showPaper">{{fixedPaper?'PDF 底稿 · 固定纸张':'纸张和边距'}} · {{frame.width.toFixed(1).replace(/\.0$/,'')}} × {{frame.height.toFixed(1).replace(/\.0$/,'')}} mm</a-button>
      <a-button :loading="recordLoading" @click="openRecords">选择{{kind==='label'?'物料':definition.label}}</a-button>
      <span class="muted">{{record?.label || '预览与打印前请选择实际业务记录'}}</span>
    </div>
    <a-alert v-if="error" type="error" :message="error" show-icon />
    <!-- 预览与设计共用同一块区域。隐藏设计区时保留尺寸，避免 pdfme 将零宽度当成浏览器宽度。 -->
    <div class="compare-body">
      <div class="compare-content" :class="{ 'compare-content-hidden': pdf || html }" :inert="!!(pdf || html)">
        <aside class="compare-fields">
          <strong>业务字段</strong>
          <a-input v-model:value="fieldSearch" allow-clear placeholder="搜索字段" aria-label="搜索字段" />
          <button v-for="item in displayedFields" :key="item.key" type="button" :disabled="!ready || busy || !canEdit" class="add-field" @click="surface?.add(item.key,item.image?'image':undefined)">
            <span>{{item.label}}</span><span aria-hidden="true">＋</span>
          </button>
          <a-button v-if="definition.columns.length" block :disabled="!ready || !canEdit" @click="showColumns">设置明细列</a-button>
          <a-space v-if="kind==='label'" wrap>
            <a-button size="small" :disabled="!ready || !canEdit" @click="surface?.add('code','barcode')">插入条码</a-button>
            <a-button size="small" :disabled="!ready || !canEdit" @click="surface?.add('code','qrcode')">插入二维码</a-button>
          </a-space>
        </aside>
        <div class="compare-workspace">
          <div v-if="engine==='pdfme'" class="compare-bind">
            <span>选中元件后，在右侧调整样式</span>
            <a-select :value="binding ?? undefined" placeholder="绑定业务字段" aria-label="绑定业务字段"
              :disabled="binding===null || !canEdit" :options="[{value:'',label:'固定内容'},...definition.fields.map((item)=>({value:item.key,label:item.label}))]"
              style="width:155px" @change="(key)=>setBinding(key?String(key):null)" />
            <span v-if="recordSource?.rows.length" class="muted">明细共 {{ recordSource.rows.length }} 行，点「预览」查看完整分页</span>
          </div>
          <div v-else class="compare-bind">从左侧添加业务字段，也可在右侧元件属性里选择字段</div>
          <div class="compare-surface">
            <component :is="engines[engine]" :key="editorKey" ref="surface" :kind="kind" :source="source" :initial="initial" :frame="frame"
              :record-selected="!!recordSource" @paper="updatePaper" @save="save" @ready="ready=$event" @error="error=$event" @select="binding=$event" @change="dirty=canEdit" />
            <div v-if="!ready && !error" class="compare-loading"><a-spin /> 正在加载设计器</div>
          </div>
        </div>
      </div>
      <iframe v-if="pdf" :src="pdf" class="compare-preview" title="PDF 预览" />
      <iframe v-if="html" :srcdoc="html" sandbox="" class="compare-preview" title="单据预览" />
    </div>
  </section>

  <a-modal v-model:open="wizardOpen" title="新建打印模板" ok-text="进入设计" @ok="createDesign">
    <a-form layout="vertical">
      <a-form-item label="模板名称" required><a-input v-model:value="newName" :maxlength="100" placeholder="例如 客户订单客户版" /></a-form-item>
      <a-form-item label="业务来源" required><a-select v-model:value="newSource" :options="names" placeholder="选择单据或基础资料功能" /></a-form-item>
    </a-form>
  </a-modal>
  <a-modal v-model:open="paperOpen" title="纸张和边距" @ok="applyPaper">
    <a-form layout="vertical">
      <a-form-item label="纸张预设"><a-select placeholder="选择预设或输入宽高" :options="pagePresets.map((item,index)=>({label:item.label,value:index}))" @select="usePreset" /></a-form-item>
      <a-space><a-form-item label="宽度（mm）"><a-input-number v-model:value="paperDraft.width" :min="20" :max="1000" /></a-form-item><a-form-item label="高度（mm）"><a-input-number v-model:value="paperDraft.height" :min="20" :max="1000" /></a-form-item></a-space>
      <a-space wrap><a-form-item v-for="(side,index) in paperSides" :key="side" :label="side+'边距（mm）'"><a-input-number v-model:value="paperDraft.margins[index]" :min="0" /></a-form-item></a-space>
    </a-form>
  </a-modal>
  <a-modal v-model:open="columnsOpen" title="设置明细列" @ok="applyColumns">
    <a-select v-model:value="columns" mode="multiple" style="width:100%" placeholder="按打印顺序选择字段" :options="definition.columns.map((item)=>({value:item.key,label:item.label}))" />
  </a-modal>
  <a-modal v-model:open="recordOpen" :title="'选择'+(kind==='label'?'物料':definition.label)" :footer="null" width="650px">
    <a-input-search v-model:value="recordQuery" placeholder="按编号或名称搜索" enter-button="查询" @search="findRecords(true)" />
    <a-list :data-source="recordRows" :loading="recordLoading" class="order-source-list">
      <template #renderItem="{item}"><a-list-item><a-button type="link" @click="pickRecord(item)">{{item.label}}</a-button></a-list-item></template>
    </a-list>
    <a-pagination v-model:current="recordPage" :total="recordTotal" :page-size="20" :show-size-changer="false" @change="findRecords()" />
  </a-modal>
</template>
<style scoped>
.print-list-error { flex-shrink:0;margin-bottom:10px; }
.compare-page { height: max(680px, calc(100vh - 145px)); display:flex;flex-direction:column;border:1px solid #dce5f0;border-radius:10px;overflow:hidden;background:white;color:#172943; }
.compare-header,.compare-toolbar { display:flex;align-items:center;flex-wrap:wrap;gap:9px;padding:10px 14px;border-bottom:1px solid #dce5f0; }
.compare-header h1 { margin:0;font-size:17px;font-weight:650; }
.compare-actions { margin-left:auto; }
.compare-toolbar { background:#f6f8fc; }
.compare-body { display:grid;grid-template: minmax(0,1fr) / minmax(0,1fr);flex:1;min-height:0; }
.compare-content,.compare-preview { grid-area:1 / 1; }
.compare-content { display:grid;grid-template-columns:175px minmax(0,1fr);min-height:0; }
.compare-content-hidden { visibility:hidden; }
.compare-fields { display:flex; flex-direction:column;gap:5px;min-height:0;overflow:auto;padding:11px;border-right:1px solid #dce5f0; }
.compare-fields strong { margin-bottom:3px; }
.add-field { display:flex;align-items:center;justify-content:space-between;background:white;border:0;border-radius:5px;padding:5px 7px;text-align:left;cursor:pointer;color:#172943; }
.add-field:hover { background:#edf3ff; }
.add-field span:last-child { color:#2458e6; }
.add-field:disabled { opacity:.55;cursor:default; }
/* 工作区按外层网格分配宽度，避免 pdfme 缓存的像素宽度反过来撑大设计区。 */
.compare-workspace { display:grid;grid-template:auto minmax(0,1fr) / minmax(0,1fr);min-width:0;min-height:0; }
.compare-bind { display:flex;align-items:center;gap:10px;padding:6px 12px;border-bottom:1px solid #e0e7f0;color:#536a87;font-size:12px; }
.compare-surface { position:relative;min-height:0; }
.compare-loading { position:absolute;inset:0;display:flex;align-items:center;justify-content:center;gap:10px;background:#f5f8fcc9; }
.compare-preview { width:100%;height:100%;min-height:0;border:0;background:#eef3f9; }
.muted, footer { color:#536a87;font-size:12px; }
footer { padding:6px 12px;border-top:1px solid #e1e8f2; }
.order-source-list { margin:10px 0;max-height:390px;overflow:auto; }
.label-details { display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:0 12px; }
</style>
