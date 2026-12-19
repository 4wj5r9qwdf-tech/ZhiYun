<!--
文件版本：1.0.0
文件用途：织云对比工作台的 hiprint 设计画布。
功能目的：支持 hiprint 版式编辑、预览和浏览器打印
设计思路：异步装载 hiprint 并注册当前业务类型的中文字段
实现方法：同步画布纸张、注册明细列并生成预览和版式快照
关键约束：打印只从操作入口触发；真实记录沿用来源接口的数据范围
依赖与引用：frontend/src/utils/hiprint.ts；frontend/src/utils/printComparison.ts
初始开发人员：待追溯
初始开发时间：2026-12-16
当前责任人：待确认
最近修改人员：待确认
AI辅助工具：Codex
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-历史代码首轮审查，通过 zhiyun-review Skill 复审补齐文件头。
最近测试时间：2026-12-19
测试人员：待确认
测试状态：完成隔离工作树结构检查，回归和构建结果汇总见审查记录。
测试范围与记录位置：hiprint 设计器构建；Docs/功能任务/ZY-ERP-20261216-正式打印模板.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
-->
<script setup lang="ts">
import { getCurrentInstance, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import jquery from 'jquery'
import DOMPurify from 'dompurify'
import printCssUrl from 'vue-plugin-hiprint/dist/print-lock.css?url'
import { loadHiprint } from '../utils/hiprint'
import { printDefinition, type Layout, type PrintKind, type PrintSource, type PrintValues } from '../utils/printComparison'

type Column = { title:string; field:string; width:number; checked:boolean }
type HipOptions = { field?:string; title?:string; textType?:string; top?:number; left?:number; width?:number; height?:number;
  columns?:Column[][]; fields?:{text:string;field:string}[]; [key:string]:unknown }
type HipElement = { options:HipOptions; printElementType:{title:string;type:string;[key:string]:unknown} }
type Panel = { width:number; height:number; paperHeader?:number; paperFooter?:number; printElements:HipElement[]; [key:string]:unknown }
type Design = { panels:Panel[] }
type HipTemplate = InstanceType<Awaited<ReturnType<typeof loadHiprint>>['hiprint']['PrintTemplate']>
const props = defineProps<{kind:PrintKind;source:PrintSource;frame:Layout['frame'];initial?:unknown}>()
const emit = defineEmits<{ready:[boolean];error:[string];select:[string|null];change:[]}>()
const instance = getCurrentInstance()!.uid
const canvasId = 'print-compare-hip-canvas-' + instance
const settingsId = 'print-compare-hip-properties-' + instance
const palette = ref<HTMLElement>()
let library: Awaited<ReturnType<typeof loadHiprint>>
let template: HipTemplate | undefined
let alive = true
let printCss:HTMLLinkElement | undefined
const mm = (value:number)=>Math.round(value*72/25.4*100)/100
const catalog = ()=>printDefinition(props.kind)
const deep = <T,>(item:T):T=>JSON.parse(JSON.stringify(item)) as T
const elements = [
  ['text','文字'], ['longText','长文字'], ['image','图片'], ['hline','横线'], ['vline','竖线'], ['rect','矩形'],
]
const fieldOptions = ()=>catalog().fields.map((item)=>({field:item.key,text:item.label}))

function makeField(key:string, x:number, y:number, width:number, code?:string, heading=false):HipElement {
  const title=catalog().fields.find((item)=>item.key===key)?.label || key
  return {options:{field:key,fields:fieldOptions(),title,hideTitle:true,left:mm(x),top:mm(y),width:mm(width),height:mm(code==='image'?32:code?12:8),
    fontSize:heading?20:props.kind==='label'?8:10,textType:code === 'qrcode' ? 'qrcode' : code === 'barcode' ? 'barcode' : undefined,
    fontFamily:'sans-serif',color:heading?'#194bae':'#172943'},
  printElementType:code==='image' ? {title:'图片',type:'image'} : {title:'文字',type:'text'}}
}
function makeTable(keys:string[],x:number,y:number,width:number):HipElement {
  return {options:{field:'lines',left:mm(x),top:mm(y),width:mm(width),height:mm(30),tableHeaderRepeat:true,columns:[
    keys.map((key)=>({title:catalog().columns.find((item)=>item.key===key)!.label,field:key,width:mm(width)/keys.length,checked:true})),
  ],fields:catalog().columns.map((item)=>({field:item.key,text:item.label}))},printElementType:{title:'明细表',type:'table'}}
}

function frame(panel:Panel) {
  const [top,,bottom]=props.frame.margins
  Object.assign(panel,{width:props.frame.width,height:props.frame.height,paperHeader:mm(top),
    paperFooter:mm(props.frame.height-bottom),paperNumberDisabled:true})
}
function defaults():Design {
  const [top,right,,left]=props.frame.margins
  const width=props.frame.width-left-right
  const half=width/2
  let list:HipElement[]
  if(props.kind==='label'){
    list=[makeField('title',left,top,50),makeField('name',left,top+9,47),
      makeField('spec',left,top+16,47),makeField('unit',left,top+22,32),
      makeField('code',left+width-21,top+9,18,'qrcode'),makeField('code',left,top+29,width-2,'barcode')]
  }else if(props.kind==='order'){
    list=[makeField('title',left,top,width,undefined,true),makeField('company',left,top+15,width),makeField('orderNo',left,top+31,half),
      makeField('customer',left+half,top+31,half),makeField('date',left,top+43,half),makeField('due',left+half,top+43,half),
      makeField('remark',left,top+55,width),makeTable(catalog().defaultColumns,left,top+70,width)]
  }else{
    const archive=catalog().fields.filter((item)=>item.key!=='title'&&!item.image)
    list=[makeField('title',left,top,width,undefined,true),...archive.map((item,index)=>
      makeField(item.key,left+(index%2)*half,top+20+Math.floor(index/2)*11,half-2))]
    const picture=catalog().fields.find((item)=>item.image)
    const bottomFields=top+24+Math.ceil(archive.length/2)*11
    if(picture) list.push(makeField(picture.key,left,bottomFields,60,'image'))
    if(catalog().defaultColumns.length) list.push(makeTable(catalog().defaultColumns,left,bottomFields,width))
  }
  const panel: Panel={width:0,height:0,printElements:list}
  frame(panel)
  return {panels:[panel]}
}

function clean(value: unknown):unknown {
  if (Array.isArray(value)) return value.map(clean)
  if (value && typeof value==='object') {
    // 可视化试用中的模板只包含版式数据。移除引擎可解释执行的高级表达式与预览实值。
    return Object.fromEntries(Object.entries(value).filter(([key])=>
      !/formatter|styler|^(?:customScript|rowsColumnsMerge|paperNumberFormat|testData|testValue)$/i.test(key)).map(([key,item])=>[key,clean(item)]))
  }
  return value
}
function snapshot() { return template && clean(template.getJson()) as Design }
function build(design:Design) {
  const canvas=jquery('#'+canvasId)
  canvas.empty()
  jquery('#'+settingsId).empty()
  // 设计状态的示例值来自当前记录，保存与渲染时都使用清理过的版式。
  const sampleDesign=deep(design)
  for (const panel of sampleDesign.panels) {
    for (const item of panel.printElements) {
      const key=item.options.field
      if (key && key !== 'lines' && item.printElementType.type!=='image' && props.source.values[key] !== undefined) {
        item.options.testData=escapeText(props.source.values[key])
      }
    }
  }
  const next=new library.hiprint.PrintTemplate({template:sampleDesign,fields:fieldOptions(),settingContainer:'#'+settingsId,history:true,onDataChanged:()=>emit('change')})
  // hiprint 的表格输入初始化早于纸张插入，用不可见纸张提供本画布首屏的测量基准。
  const measure=document.createElement('div')
  measure.className='hiprint-printPaper'
  measure.style.cssText='transform:scale(1);position:absolute;visibility:hidden'
  canvas[0].appendChild(measure)
  try { next.design('#'+canvasId,{grid:true}) }
  finally { measure.remove() }
  template=next
}
function escapeText(value:string) {
  return value.replace(/[&<>"']/g,(character)=>({ '&':'&amp;', '<':'&lt;', '>':'&gt;', '"':'&quot;', "'":'&#39;' })[character]!)
}
function outputData() {
  const escapeRecord=(record:PrintValues)=>Object.fromEntries(Object.entries(record).map(([key,value])=>[key,escapeText(value)]))
  return {...escapeRecord(props.source.values),lines:props.source.rows.map(escapeRecord)}
}
function renderer() {
  const design=snapshot()
  if (!design) throw Error('设计器尚未就绪')
  return new library.hiprint.PrintTemplate({template:design})
}
async function preview() {
  const markup = renderer().getHtml(outputData()).toArray().map((node)=>node.outerHTML).join('')
  return {html:DOMPurify.sanitize(markup,{ADD_ATTR:['style']})}
}
async function print() { renderer().print(outputData()) }
function add(key:string,code?:string) {
  const design=snapshot()
  const panel=design?.panels[0]
  if (!panel || !design) return
  const [top,right,bottom,left]=props.frame.margins
  const y=Math.max(top,Math.min(top+15+panel.printElements.length*3,props.frame.height-bottom-15))
  panel.printElements.push(makeField(key,left+2,y,Math.min(code?44:77,props.frame.width-left-right-4),code))
  build(design)
  emit('change')
}
function tableColumns(keys:string[]) {
  const design=snapshot()
  const panel=design?.panels[0]
  if (!panel || !design) return
  const table=panel.printElements.find((item)=>item.options.field==='lines')
  const [top,right,,left]=props.frame.margins
  const replacement=makeTable(keys,left,top+70,props.frame.width-left-right)
  if (table) Object.assign(table.options,{columns:replacement.options.columns,fields:replacement.options.fields})
  else panel.printElements.push(replacement)
  build(design)
  emit('change')
}
function resize() {
  const design=snapshot()
  if (!design) return
  design.panels.forEach(frame)
  build(design)
  emit('change')
}
onMounted(async()=>{
  try {
    library=await loadHiprint()
    if(!alive) return
    await nextTick()
    printCss=document.createElement('link')
    printCss.rel='stylesheet'
    printCss.media='print'
    printCss.href=printCssUrl
    document.head.appendChild(printCss)
    library.hiprint.init({providers:[library.defaultElementTypeProvider()]})
    if(palette.value) library.hiprint.PrintElementTypeManager.buildByHtml(jquery(palette.value).find('.ep-draggable-item'))
    build(props.initial ? deep(props.initial as Design) : defaults())
    emit('ready',true)
  } catch(error){ emit('error',error instanceof Error ? error.message : 'hiprint 设计器加载失败') }
})
watch(()=>props.source,()=>{const design=snapshot();if(design) build(design)},{deep:true})
onBeforeUnmount(()=>{alive=false;printCss?.remove();template=undefined})
defineExpose({snapshot,add,tableColumns,resize,preview,print})
</script>

<template>
  <div class="hip-editor">
    <div class="hip-stage">
      <div ref="palette" class="hip-palette" aria-label="通用元件">
        <button v-for="[key,label] in elements" :key="key" type="button" class="ep-draggable-item" :tid="'defaultModule.'+key">{{ label }}</button>
      </div>
      <div class="hip-scroll"><div :id="canvasId" /></div>
    </div>
    <aside class="hip-settings"><div class="hip-settings-title">元件属性</div><div :id="settingsId" /></aside>
  </div>
</template>

<style scoped>
.hip-editor { height:100%;display:grid;grid-template-columns:minmax(0,1fr) 300px; }
.hip-stage { min-height:0;display:grid;grid-template-rows:auto minmax(0,1fr);background:#edf2f8; }
.hip-palette { display:flex;gap:6px;padding:8px 10px;background:white;border-bottom:1px solid #dce5f0;flex-wrap:wrap; }
.hip-palette button { background:#f6f9ff;color:#244775;border:1px solid #d9e4f2;border-radius:5px;padding:4px 8px;cursor:grab; }
.hip-scroll,.hip-settings { overflow:auto;min-height:0;padding:10px; }
.hip-settings { border-left:1px solid #dce5f0; }
.hip-settings-title { margin-bottom:12px;font-weight:600; }
</style>
