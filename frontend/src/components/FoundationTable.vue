<!--
文件用途：为织云 ERP 页面提供可复用的基础资料表格展示或交互能力。
文件版本：1.1.0
功能目的：为织云 ERP 页面提供可复用的基础资料表格展示或交互能力。
设计思路：以属性接收调用页面提供的数据和配置，以事件返回用户操作；组件不决定业务授权。
实现方法：封装列配置和分页，业务顺序模式按传入顺序连续展示，并允许自定义行事件和序号。主列表填满父容器，单据内嵌表格可设置明确的表体高度上限。
关键约束：不能绕过调用页或服务端的数据权限。
依赖与引用：Docs/规范/前端规范.md；frontend/src/components/StandardColumnSettings.vue；frontend/src/utils/tableColumnLayout.ts
初始开发人员：JY（织云项目自研内容）
初始开发时间：待追溯（不以补录时间代替原始开发时间）
当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
最近修改人员：JY
AI辅助工具：Codex（智能体）
最近修改时间：2026-12-15
修改标记：ZY-ERP-20261214-款式工艺方案有序明细；ZY-ERP-20261117-物料需求计划；支持单据内嵌明细表
最近测试时间：2026-12-11
测试责任人：JY；AI辅助执行：Codex
测试状态：构建及开发环境浏览器验证通过
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261117-物料需求计划.md
-->
<script setup lang="ts">
/**
 * 基础档案复用表格：沿用功能模板工具栏、列设置、拖拽列宽/顺序、序号与满高分页。
 * Shared foundation table following the approved template, with per-user column preferences.
 */
import '../assets/standard-list-fill.css'
import { computed, inject, nextTick, onMounted, onBeforeUnmount, ref, watch, type Ref } from 'vue'
import { CloseOutlined } from '@ant-design/icons-vue'
import message from 'ant-design-vue/es/message'
import { compareTableValues, estimateTableColumnWidth, fitTableColumns } from '../utils/tableColumnLayout'
import StandardColumnSettings from './StandardColumnSettings.vue'
export type FoundationColumn = { key: string; title: string; width?: number; minWidth?: number; numeric?: boolean; defaultVisible?: boolean; serverSortable?: boolean; filters?: { text: string; value: string }[]; filterMultiple?: boolean; serverFilterable?: boolean }
type Direction = 'ascend' | 'descend'
const props = defineProps<{ storageKey: string; columns: FoundationColumn[];
  /** 连续编排的本地明细由业务页维护顺序，禁用分页和按列重排。普通列表及服务端分页不变。 */
  orderedRows?: boolean; customRow?: (row:any,index?:number)=>Record<string,unknown>;
  rows: any[]; loading?: boolean; selectedKeys?: string[]; actionWidth?: number; actionMinWidth?: number; pageToolbar?: boolean; compactColumnSettings?: boolean; compactColumnWidths?: boolean; bodyMaxHeight?: string | number; serverTotal?: number; serverPage?: number; serverPageSize?: number; serverSort?: { key: string; order?: Direction }; serverFilters?: Record<string, string[]>; filterResetKey?: string | number }>()
// 单据内嵌表格没有固定高度的父容器，按行内容自然展开，达到上限才在表体滚动。
const fillsParent = computed(() => props.bodyMaxHeight === undefined)
defineSlots<{ index?(props:{row:any;index:number}):any; empty?():any; actions(): any; 'toolbar-actions'?(): any; action(props: {row:any}): any; cell(props: {column:any;row:any}): any }>()
// 标准列表可将表格工具栏放到左右分栏上方。 / Mount the table toolbar above the split layout.
const pageToolbarTarget = inject<Ref<HTMLElement | undefined>>('standard-list-table-toolbar', ref())
const emit = defineEmits<{ (e: 'update:selectedKeys', keys: string[]): void; (e:'pageChange', page:number, size:number):void; (e:'sortChange', key:string, order?:Direction):void; (e:'filterChange', filters:Record<string, string[]>):void }>()
let stopResize: (() => void) | undefined
let suppressClickUntil = 0
const state = ref<{ key: string; visible: boolean; width: number }[]>([])
const actionWidth = ref(props.actionWidth ?? 220)
const tableRoot = ref<HTMLElement>()
const manualWidths = ref(false)
// 手动宽度作为用户偏好保留；视口不足时只压缩当前显示宽度，视口恢复后还原偏好。
// Keep user widths as preferences; temporarily compress them to fit, then restore when space returns.
const preferredWidths = ref<Record<string, number>>({})
const preferredActionWidth = ref<number>()
let widthObserver: ResizeObserver | undefined
const page = ref(1), pageSize = ref(20), dragged = ref('')
const clientFilters = ref<Record<string, string[]>>({})
const internalServerFilters = ref<Record<string, string[]>>({})
const activeFilters = computed(() => props.serverTotal === undefined ? clientFilters.value : (props.serverFilters ?? internalServerFilters.value))
const activeFilterTags = computed(() => Object.entries(activeFilters.value).flatMap(([key,values]) => {
  const column=props.columns.find(item=>item.key===key)
  if(!column?.filters || (props.serverTotal!==undefined && !column.serverFilterable)) return []
  return values.map(value=>({key,value,title:column.title,label:column.filters?.find(option=>String(option.value)===String(value))?.text ?? String(value)}))
}))
// 仍按完整本地数据集筛选；列被隐藏时已选条件继续生效，并在表格上方明确展示。
const displayedRows = computed(() => props.serverTotal !== undefined ? props.rows : props.rows.filter(row => Object.entries(clientFilters.value).every(([key,values]) => !values.length || values.includes(String(row[key] ?? '')))))
const preferenceKey = computed(() => `${props.storageKey}:${localStorage.getItem('userId') || 'anon'}`)
const minimumWidth=(key:string)=>{
  const definition=props.columns.find(column=>column.key===key)
  // 密集明细按中英文字符分别估算标题宽度，仍为排序控件和单元格边距留空间。
  if(props.compactColumnWidths){
    const textWidth=Array.from(definition?.title||key).reduce((sum,char)=>sum+(/[^\x00-\xff]/.test(char)?14:8),0)
    return Math.max(80,definition?.minWidth||0,textWidth+38)
  }
  return Math.max(90,definition?.minWidth||0,Array.from(definition?.title||key).length*16+48)
}
// 调用方可按操作按钮实际宽度设置下限；未设置时保持公共表格原有行为。
const actionMinimumWidth=()=>Math.max(0,props.actionMinWidth ?? Math.min(120,props.actionWidth ?? 220))
/** 恢复当前用户列偏好，新增列自动补齐。 / Restore only known columns and append newly introduced fields. */
function restore() {
  try { manualWidths.value = localStorage.getItem(`${preferenceKey.value}:manual-widths`) === '1' || !!localStorage.getItem(`${preferenceKey.value}:action-width`) } catch { manualWidths.value = false }
  try { actionWidth.value = Math.max(120,actionMinimumWidth(), Number(localStorage.getItem(`${preferenceKey.value}:action-width`)) || props.actionWidth || 220) } catch { actionWidth.value = Math.max(actionMinimumWidth(),props.actionWidth ?? 220) }
  let saved: typeof state.value = []
  try { saved = JSON.parse(localStorage.getItem(preferenceKey.value) || '[]') } catch { /* 损坏偏好回退默认。 / Fall back on corrupt preferences. */ }
  if (!Array.isArray(saved)) saved = []
  const keys = new Set(props.columns.map(c => c.key))
  state.value = saved.filter(c => c && typeof c.key === 'string' && keys.delete(c.key)).map(c => ({ key: c.key, visible: c.visible !== false, width: Math.max(80, Number(c.width) || 160) }))
  props.columns.filter(c => keys.has(c.key)).forEach(c => state.value.push({ key: c.key, visible: c.defaultVisible !== false, width: c.width || 160 }))
  // 旧偏好可能隐藏了全部列；至少恢复一列，避免只剩固定操作列。
  if(state.value.length && !state.value.some(c=>c.visible)) state.value[0]!.visible=true
  preferredWidths.value = manualWidths.value ? Object.fromEntries(state.value.map(c => [c.key, c.width])) : {}
  preferredActionWidth.value = manualWidths.value ? actionWidth.value : undefined
  void scheduleAutoFit()
}
/** 持久化仅保存视图设置，失败不影响业务。 / Persist non-sensitive per-user view preferences. */
function persist() {
  try {
    const saved = manualWidths.value
      ? state.value.map(({ key, visible, width }) => ({ key, visible, width: preferredWidths.value[key] ?? width }))
      : state.value.map(({ key, visible }) => ({ key, visible }))
    localStorage.setItem(preferenceKey.value, JSON.stringify(saved))
  } catch { /* 存储不可用不阻塞业务。 / Storage is optional. */ }
}
/** 按外层列表容器宽度自适应，避免读取被表格内容撑大的滚动体宽度。 / Fit to the outer list viewport, never to the content-expanded scroll body. */
async function scheduleAutoFit() {
  await nextTick()
  // 滚动体可能按列宽扩展，不能用它测视口，否则会把已有溢出继续均分放大。
  // The scroll body may expand with its columns; measuring it would amplify existing overflow.
  const available=Math.max(0,(tableRoot.value?.clientWidth || 0)-20)
  if(!available)return
  const visible=state.value.filter(c=>c.visible)
  const fixed=(props.selectedKeys?48:0)+64
  const operationMinimum=actionMinimumWidth()
  // 手动偏好始终保存在 preferredWidths；压缩结果只用于当前视口，不回写偏好。
  const widths=fitTableColumns([
    ...visible.map(c=>{const definition=props.columns.find(d=>d.key===c.key)!;return { key:c.key, min:minimumWidth(c.key), preferred:manualWidths.value ? (preferredWidths.value[c.key] ?? c.width) : estimateTableColumnWidth(definition.title,props.serverTotal===undefined ? props.rows.slice(0,50).map(row=>row[c.key]) : [],definition.width), grow:true }}),
    {key:'__action',min:operationMinimum,preferred:manualWidths.value ? (preferredActionWidth.value ?? actionWidth.value) : (props.actionWidth ?? 220)},
  ],available-fixed,!manualWidths.value)
  visible.forEach(c=>{c.width=widths[c.key]})
  actionWidth.value=widths.__action
}
/** 重置到列定义默认值。 / Reset the current view to configured defaults. */
function resetColumns() { try { localStorage.removeItem(preferenceKey.value); localStorage.removeItem(`${preferenceKey.value}:action-width`);localStorage.removeItem(`${preferenceKey.value}:manual-widths`) } catch { /* 继续恢复内存默认值。 / Continue with in-memory defaults. */ }; restore() }
/** 仅恢复自动列宽，保留用户选择的列与顺序。 */
function autoColumns() {
  manualWidths.value=false; preferredWidths.value={}; preferredActionWidth.value=undefined
  try { localStorage.removeItem(`${preferenceKey.value}:manual-widths`); localStorage.removeItem(`${preferenceKey.value}:action-width`) } catch { /* 不影响当前显示。 */ }
  persist(); void scheduleAutoFit()
}
/** 至少保留一列数据，避免误操作后表格只剩序号和操作。 */
function setVisible(key:string, visible:boolean) {
  const item=state.value.find(c=>c.key===key); if(!item)return
  if(!visible && state.value.filter(c=>c.visible).length===1) { message.warning('请至少保留一列数据'); return }
  item.visible=visible; persist(); void scheduleAutoFit()
}
/** 调整列顺序，拖拽和设置面板共用。 / Reorder columns consistently from both controls. */
function move(from: number, to: number) { if (from < 0 || to < 0 || to >= state.value.length) return; const [item] = state.value.splice(from, 1); if (item) state.value.splice(to, 0, item); persist() }
// 列设置里的按钮与拖拽共用偏好；空间不足时只临时压缩显示，不覆盖期望宽度。
function adjustColumnWidth(key:string,delta:number) {
  const item=state.value.find(column=>column.key===key)
  if(!item || !item.visible)return
  if(!manualWidths.value){preferredWidths.value=Object.fromEntries(state.value.map(column=>[column.key,column.width]));preferredActionWidth.value=actionWidth.value}
  manualWidths.value=true
  item.width=Math.max(minimumWidth(key),Math.round((preferredWidths.value[key] ?? item.width)+delta))
  preferredWidths.value[key]=item.width
  try{localStorage.setItem(`${preferenceKey.value}:manual-widths`,'1')}catch{/* 偏好不可写时仍可调整当前视图。 */}
  persist();void scheduleAutoFit()
}
function adjustActionWidth(delta:number) {
  if(!manualWidths.value){preferredWidths.value=Object.fromEntries(state.value.map(column=>[column.key,column.width]));preferredActionWidth.value=actionWidth.value}
  manualWidths.value=true
  actionWidth.value=Math.max(actionMinimumWidth(),Math.round((preferredActionWidth.value ?? actionWidth.value)+delta))
  preferredActionWidth.value=actionWidth.value
  try{localStorage.setItem(`${preferenceKey.value}:manual-widths`,'1');localStorage.setItem(`${preferenceKey.value}:action-width`,String(actionWidth.value))}catch{/* 偏好不可写时仍可调整当前视图。 */}
  persist();void scheduleAutoFit()
}
/** 将表头右缘拖动转换为可持久化列宽。 / Resize from the header edge without triggering sorting. */
function resize(key: string, event: MouseEvent) {
  const cell = event.currentTarget as HTMLElement
  if (event.clientX < cell.getBoundingClientRect().right - 14) return
  const item = state.value.find(c => c.key === key); if (!item) return
  if(!manualWidths.value){preferredWidths.value=Object.fromEntries(state.value.map(c=>[c.key,c.width]));preferredActionWidth.value=actionWidth.value}
  manualWidths.value=true;try{localStorage.setItem(`${preferenceKey.value}:manual-widths`,'1')}catch{/* 存储不可用不阻塞拖动。 / Resizing works without storage. */}
  const origin = event.clientX, width = item.width
  const minimum=minimumWidth(key)
  const onMove = (e: MouseEvent) => { item.width = Math.max(minimum, width + e.clientX - origin) }
  stopResize?.()
  const onUp = () => { document.removeEventListener('mousemove', onMove); document.removeEventListener('mouseup', onUp); stopResize=undefined; suppressClickUntil=Date.now()+300; preferredWidths.value[key]=item.width;persist();void scheduleAutoFit() }
  stopResize=onUp
  document.addEventListener('mousemove', onMove); document.addEventListener('mouseup', onUp); event.preventDefault(); event.stopPropagation()
}
/** 操作列宽度按用户保存，适配不同页面的按钮数量。 / Persist the operation column width per user and page. */
function resizeAction(event: MouseEvent) {
  const cell=event.currentTarget as HTMLElement
  if(event.clientX<cell.getBoundingClientRect().right-14)return
  if(!manualWidths.value){preferredWidths.value=Object.fromEntries(state.value.map(c=>[c.key,c.width]));preferredActionWidth.value=actionWidth.value}
  manualWidths.value=true;try{localStorage.setItem(`${preferenceKey.value}:manual-widths`,'1')}catch{/* 存储不可用不阻塞拖动。 / Resizing works without storage. */}
  const origin=event.clientX, width=actionWidth.value
  const onMove=(e:MouseEvent)=>{actionWidth.value=Math.max(actionMinimumWidth(),width+e.clientX-origin)}
  stopResize?.()
  const onUp=()=>{document.removeEventListener('mousemove',onMove);document.removeEventListener('mouseup',onUp);stopResize=undefined;preferredActionWidth.value=actionWidth.value;persist();try{localStorage.setItem(`${preferenceKey.value}:action-width`,String(actionWidth.value))}catch{/* 不影响列表使用。 / Storage is optional. */}void scheduleAutoFit()}
  stopResize=onUp;document.addEventListener('mousemove',onMove);document.addEventListener('mouseup',onUp);event.preventDefault();event.stopPropagation()
}
const continuous = computed(() => props.orderedRows && props.serverTotal === undefined)
const columns = computed(() => [
  { key: 'index', title: continuous.value ? '顺序' : '序号', width: 64, fixed: 'left' as const, customHeaderCell: () => ({ class: 'zy-th-noresize' }) },
  ...state.value.filter(c => c.visible).map(c => {
    const definition = props.columns.find(d => d.key === c.key)!
    const server=props.serverTotal !== undefined
    const canFilter=Boolean(definition.filters?.length && (!server || definition.serverFilterable))
    return { key: c.key, dataIndex: c.key, title: definition.title, width: c.width, ellipsis: true,
      sorter: continuous.value ? undefined : !server ? (a: any, b: any) => compareTableValues(a[c.key],b[c.key],definition.numeric) : definition.serverSortable || undefined,
      ...(server && definition.serverSortable && props.serverSort ? { sortOrder: props.serverSort.key === c.key ? props.serverSort.order ?? null : null } : {}),
      ...(canFilter ? { filters:definition.filters, filterMultiple:definition.filterMultiple !== false,
        filteredValue:activeFilters.value[c.key] || null,
        ...(!server ? { onFilter:(value:any,row:any)=>String(row[c.key] ?? '')===String(value) } : {}) } : {}),
      customHeaderCell: () => ({ draggable: true, onClickCapture: (event: MouseEvent) => { if(Date.now()<suppressClickUntil){event.preventDefault();event.stopPropagation()} }, onMousedown: (event: MouseEvent) => resize(c.key, event),
        onDragstart: () => { dragged.value = c.key }, onDragover: (event: DragEvent) => event.preventDefault(),
        onDrop: () => { move(state.value.findIndex(s => s.key === dragged.value), state.value.findIndex(s => s.key === c.key)); dragged.value = '' } }) }
  }),
  { key: 'action', title: '操作', width: actionWidth.value, fixed: 'right' as const, customHeaderCell: () => ({ class: 'ops-th', onMousedown: resizeAction }) },
])
// 只有显式接入的服务端列上报排序，普通列表仍用原来的本地比较。
function tableChanged(_pagination: unknown, filters: Record<string, (string | number | boolean)[] | null>, sorter: any, extra: { action: string }) {
  if (extra.action === 'filter') {
    const server=props.serverTotal !== undefined
    const allowed=new Set(props.columns.filter(c=>c.filters?.length && (!server || c.serverFilterable)).map(c=>c.key))
    // 当前隐藏的列不会包含在表格回传中，保留其筛选；用户可通过上方条件标签移除。
    const visibleKeys=new Set(state.value.filter(c=>c.visible).map(c=>c.key))
    const next:Record<string,string[]>=Object.fromEntries(Object.entries(activeFilters.value).filter(([key])=>allowed.has(key) && !visibleKeys.has(key)))
    for(const [key,values] of Object.entries(filters || {})) if(allowed.has(key) && values?.length) next[key]=values.map(String)
    if(!server){clientFilters.value=next;page.value=1} else if(!props.serverFilters) internalServerFilters.value=next
    emit('filterChange',next)
  }
  if (extra.action !== 'sort' || props.serverTotal === undefined) return
  const key = String(sorter?.columnKey || '')
  if (props.columns.some(column => column.key === key && column.serverSortable)) emit('sortChange', key, sorter.order)
}
/** 移除单项或全部列筛选，服务端模式始终通知调用方重新查询。 */
function removeFilter(key?:string,value?:string) {
  const next=Object.fromEntries(Object.entries(activeFilters.value).map(([k,values])=>[k,[...values]])) as Record<string,string[]>
  if(key && value !== undefined) { next[key]=(next[key] || []).filter(item=>item!==value); if(!next[key].length) delete next[key] }
  else for(const k of Object.keys(next)) delete next[k]
  if(props.serverTotal===undefined){clientFilters.value=next;page.value=1} else if(!props.serverFilters) internalServerFilters.value=next
  emit('filterChange',next)
}
const selection = computed(() => props.selectedKeys ? { selectedRowKeys: props.selectedKeys, preserveSelectedRowKeys: true, onChange: (keys: (string | number)[]) => emit('update:selectedKeys', keys.map(String)) } : undefined)
watch(preferenceKey, restore, { immediate: true })
watch(() => props.rows, () => { if (props.serverTotal === undefined) { page.value = 1; if(!manualWidths.value) void scheduleAutoFit() } })
watch(() => props.columns, () => {
  restore()
  if(props.serverTotal===undefined) {
    const allowed=new Set(props.columns.filter(column=>column.filters).map(column=>column.key))
    const next=Object.fromEntries(Object.entries(clientFilters.value).filter(([key])=>allowed.has(key)))
    if(Object.keys(next).length!==Object.keys(clientFilters.value).length) { clientFilters.value=next;page.value=1;emit('filterChange',next) }
  }
})
watch(() => Boolean(props.selectedKeys), () => { void scheduleAutoFit() })
watch(() => props.filterResetKey, () => { removeFilter() })
onMounted(async()=>{await nextTick();if(tableRoot.value){widthObserver=new ResizeObserver(()=>{void scheduleAutoFit()});widthObserver.observe(tableRoot.value)}void scheduleAutoFit()})
onBeforeUnmount(() => {stopResize?.();widthObserver?.disconnect()})
</script>
<template>
  <div ref="tableRoot" class="foundation-table" :class="{ 'foundation-table--fill': fillsParent }">
    <Teleport :to="pageToolbarTarget || 'body'" :disabled="!pageToolbar || !pageToolbarTarget">
    <div class="foundation-actions">
      <slot name="actions" />
      <span class="spacer" />
      <slot name="toolbar-actions" />
      <StandardColumnSettings :compact="compactColumnSettings" :action-width="manualWidths ? (preferredActionWidth ?? actionWidth) : actionWidth"
        :items="state.map(col=>({key:col.key,title:props.columns.find(c=>c.key===col.key)?.title || col.key,visible:col.visible,width:manualWidths ? (preferredWidths[col.key] ?? col.width) : col.width}))"
        @visible="setVisible" @adjust="adjustColumnWidth" @move="move" @adjust-action="adjustActionWidth" @auto="autoColumns" @reset="resetColumns" />
    </div>
    </Teleport>
    <div v-if="activeFilterTags.length" class="active-filters"><span>列筛选</span><button v-for="tag in activeFilterTags" :key="`${tag.key}:${tag.value}`" type="button" :aria-label="`移除${tag.title}筛选：${tag.label}`" @click="removeFilter(tag.key,tag.value)">{{ tag.title }}：{{ tag.label }} <CloseOutlined aria-hidden="true" /></button><a-button type="link" size="small" @click="removeFilter()">清除列筛选</a-button></div>
    <a-table :class="fillsParent ? 'zy-fill-table' : 'zy-bounded-table'" :columns="columns" :data-source="displayedRows" :loading="loading" row-key="id" :custom-row="customRow" size="middle" table-layout="fixed" :row-selection="selection"
      :scroll="{ x: (selection ? 48 : 0)+64+actionWidth+state.filter(c=>c.visible).reduce((sum,c)=>sum+c.width,0), y: bodyMaxHeight ?? '100%' }"
      :pagination="continuous ? false : { current:serverTotal === undefined ? page : serverPage, pageSize:serverTotal === undefined ? pageSize : serverPageSize, total:serverTotal, showSizeChanger:true, showQuickJumper:true, showTotal:(total:number)=>`共 ${total} 条`, onChange:(p:number,size:number)=>{if(serverTotal === undefined){page=p;pageSize=size}else emit('pageChange',p,size)} }" @change="tableChanged">
      <template v-if="$slots.empty" #emptyText><slot name="empty" /></template>
      <template #bodyCell="{ column,record,index }"><slot v-if="column.key==='index'" name="index" :row="record" :index="index">{{ ((serverTotal === undefined ? page : (serverPage || 1))-1)*(serverTotal === undefined ? pageSize : (serverPageSize || 20))+index+1 }}</slot><slot v-else-if="column.key==='action'" name="action" :row="record" /><slot v-else name="cell" :column="column" :row="record"><span>{{ record[String(column.key)] ?? '—' }}</span></slot></template>
    </a-table>
  </div>
</template>
<style scoped>
.foundation-table{min-height:0;display:flex;flex-direction:column}
.foundation-table--fill{height:100%}
.foundation-actions{display:flex;gap:8px;align-items:center;flex-wrap:wrap;margin-bottom:12px}.spacer{flex:1}.column-setting{display:flex;justify-content:space-between;align-items:center;gap:8px;padding:2px 0}.column-controls{display:inline-flex;align-items:center;gap:4px;flex:none}
.column-hint{max-width:340px;margin-bottom:8px;color:#728196;font-size:12px;line-height:1.5}
.active-filters{display:flex;align-items:center;flex-wrap:wrap;gap:6px;margin:0 0 8px;color:#8190a2;font-size:12px}.active-filters button:not(.ant-btn){display:inline-flex;align-items:center;gap:4px;padding:3px 7px;border:1px solid #d7e6ff;border-radius:5px;background:#f3f7ff;color:#315fa9;cursor:pointer}.active-filters button:not(.ant-btn):focus-visible{outline:2px solid #80a4ff;outline-offset:2px}
/* Ant Design Vue uses ::after to draw fixed-column shadows. Keep resize handles off that pseudo-element to prevent duplicate header dividers after HMR. */
.foundation-table :deep(th.ant-table-cell:not(.zy-th-noresize):not(.ops-th):not(.ant-table-cell-fix-left-first):not(.ant-table-cell-fix-left-last):not(.ant-table-cell-fix-right-first):not(.ant-table-cell-fix-right-last)){position:relative}
.foundation-table :deep(th.ant-table-cell:not(.zy-th-noresize):not(.ops-th):not(.ant-table-cell-fix-left-first):not(.ant-table-cell-fix-left-last):not(.ant-table-cell-fix-right-first):not(.ant-table-cell-fix-right-last)::after){content:'';position:absolute;right:0;top:0;width:12px;height:100%;cursor:col-resize}
</style>
