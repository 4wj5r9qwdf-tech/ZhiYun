<!--
文件用途：为织云 ERP 页面提供可复用的基础资料表格展示或交互能力。
文件版本：1.0.0
功能目的：为织云 ERP 页面提供可复用的基础资料表格展示或交互能力。
设计思路：以属性接收调用页面提供的数据和配置，以事件返回用户操作；组件不决定业务授权。
实现方法：封装稳定视觉结构与通用交互，由业务页面传入数据并处理事件。
关键约束：不能绕过调用页或服务端的数据权限。
依赖与引用：Docs/规范/前端规范.md；frontend/src/views/SystemTemplate.vue
初始开发人员：JY（织云项目自研内容）
初始开发时间：待追溯（不以补录时间代替原始开发时间）
当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
最近修改人员：Codex（智能体）
AI辅助工具：Codex（智能体）
最近修改时间：2026-12-01
修改标记：ZY-ERP-20261201-手动列宽溢出时按最小列宽自适应压缩
最近测试时间：2026-12-01
测试人员：Codex（开发自测）
测试状态：前端生产构建通过；列宽溢出与恢复逻辑待页面验收
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md
-->
<script setup lang="ts">
/**
 * 基础档案复用表格：沿用功能模板工具栏、列设置、拖拽列宽/顺序、序号与满高分页。
 * Shared foundation table following the approved template, with per-user column preferences.
 */
import '../assets/standard-list-fill.css'
import { computed, inject, nextTick, onMounted, onBeforeUnmount, ref, watch, type Ref } from 'vue'
export type FoundationColumn = { key: string; title: string; width?: number; minWidth?: number; numeric?: boolean; defaultVisible?: boolean }
const props = defineProps<{ storageKey: string; columns: FoundationColumn[]; rows: any[]; loading?: boolean; selectedKeys?: string[]; actionWidth?: number; pageToolbar?: boolean; serverTotal?: number; serverPage?: number; serverPageSize?: number }>()
defineSlots<{ actions(): any; action(props: {row:any}): any; cell(props: {column:any;row:any}): any }>()
// 标准列表可将表格工具栏放到左右分栏上方。 / Mount the table toolbar above the split layout.
const pageToolbarTarget = inject<Ref<HTMLElement | undefined>>('standard-list-table-toolbar', ref())
const emit = defineEmits<{ (e: 'update:selectedKeys', keys: string[]): void; (e:'pageChange', page:number, size:number):void }>()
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
const page = ref(1), pageSize = ref(20), settings = ref(false), dragged = ref('')
const preferenceKey = computed(() => `${props.storageKey}:${localStorage.getItem('userId') || 'anon'}`)
/** 恢复当前用户列偏好，新增列自动补齐。 / Restore only known columns and append newly introduced fields. */
function restore() {
  try { manualWidths.value = localStorage.getItem(`${preferenceKey.value}:manual-widths`) === '1' || !!localStorage.getItem(`${preferenceKey.value}:action-width`) } catch { manualWidths.value = false }
  try { actionWidth.value = Math.max(120, Number(localStorage.getItem(`${preferenceKey.value}:action-width`)) || props.actionWidth || 220) } catch { actionWidth.value = props.actionWidth ?? 220 }
  let saved: typeof state.value = []
  try { saved = JSON.parse(localStorage.getItem(preferenceKey.value) || '[]') } catch { /* 损坏偏好回退默认。 / Fall back on corrupt preferences. */ }
  if (!Array.isArray(saved)) saved = []
  const keys = new Set(props.columns.map(c => c.key))
  state.value = saved.filter(c => keys.delete(c.key)).map(c => ({ key: c.key, visible: c.visible !== false, width: Math.max(80, Number(c.width) || 160) }))
  props.columns.filter(c => keys.has(c.key)).forEach(c => state.value.push({ key: c.key, visible: c.defaultVisible !== false, width: c.width || 160 }))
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
  const minWidth=(key:string)=>{
    const definition=props.columns.find(c=>c.key===key)
    return Math.max(90,definition?.minWidth||0,Array.from(definition?.title||key).length*16+48)
  }
  const fixed=(props.selectedKeys?48:0)+64
  if(!manualWidths.value){
    const operation=props.actionWidth ?? 220
    const required=fixed+operation+visible.reduce((sum,c)=>sum+minWidth(c.key),0)
    const extra=visible.length?Math.max(0,Math.floor((available-2-required)/visible.length)):0
    state.value.forEach(c=>{c.width=minWidth(c.key)+(c.visible?extra:0)})
    actionWidth.value=operation
    return
  }

  // 用户的手动列宽优先保留；只在可见列超出视口时按各列可压缩空间同比收窄。
  // Preserve custom widths unless visible columns overflow; then shrink proportionally to each column's slack.
  const operationPreferred=Math.max(120,preferredActionWidth.value ?? actionWidth.value)
  const widths=visible.map(c=>({
    key:c.key,
    preferred:Math.max(minWidth(c.key),preferredWidths.value[c.key] ?? c.width),
    minimum:minWidth(c.key),
  }))
  const total=fixed+operationPreferred+widths.reduce((sum,c)=>sum+c.preferred,0)
  if(total<=available){
    widths.forEach(c=>{const item=state.value.find(s=>s.key===c.key);if(item)item.width=c.preferred})
    actionWidth.value=operationPreferred
    return
  }

  const operationMinimum=120
  const shrinkables=[...widths.map(c=>({key:c.key,preferred:c.preferred,minimum:c.minimum})),{key:'__action',preferred:operationPreferred,minimum:operationMinimum}]
  const capacity=shrinkables.reduce((sum,c)=>sum+Math.max(0,c.preferred-c.minimum),0)
  const amount=Math.min(total-available,capacity)
  let remaining=amount
  shrinkables.forEach((column,index)=>{
    const slack=Math.max(0,column.preferred-column.minimum)
    const reduction=index===shrinkables.length-1
      ? Math.min(slack,remaining)
      : Math.min(slack,Math.floor(amount*(slack/Math.max(1,capacity))))
    column.preferred-=reduction
    remaining-=reduction
  })
  // 整数取整后如仍有少量溢出，按列顺序继续缩到各自下限。
  for(const column of shrinkables){
    if(remaining<=0)break
    const reduction=Math.min(remaining,column.preferred-column.minimum)
    column.preferred-=reduction
    remaining-=reduction
  }
  widths.forEach(c=>{const item=state.value.find(s=>s.key===c.key);if(item)item.width=shrinkables.find(s=>s.key===c.key)?.preferred??c.minimum})
  actionWidth.value=shrinkables.find(c=>c.key==='__action')?.preferred??operationMinimum
}
/** 重置到列定义默认值。 / Reset the current view to configured defaults. */
function resetColumns() { try { localStorage.removeItem(preferenceKey.value); localStorage.removeItem(`${preferenceKey.value}:action-width`);localStorage.removeItem(`${preferenceKey.value}:manual-widths`) } catch { /* 继续恢复内存默认值。 / Continue with in-memory defaults. */ }; restore() }
/** 调整列顺序，拖拽和设置面板共用。 / Reorder columns consistently from both controls. */
function move(from: number, to: number) { if (from < 0 || to < 0 || to >= state.value.length) return; const [item] = state.value.splice(from, 1); if (item) state.value.splice(to, 0, item); persist() }
/** 将表头右缘拖动转换为可持久化列宽。 / Resize from the header edge without triggering sorting. */
function resize(key: string, event: MouseEvent) {
  const cell = event.currentTarget as HTMLElement
  if (event.clientX < cell.getBoundingClientRect().right - 14) return
  const item = state.value.find(c => c.key === key); if (!item) return
  if(!manualWidths.value){preferredWidths.value=Object.fromEntries(state.value.map(c=>[c.key,c.width]));preferredActionWidth.value=actionWidth.value}
  manualWidths.value=true;try{localStorage.setItem(`${preferenceKey.value}:manual-widths`,'1')}catch{/* 存储不可用不阻塞拖动。 / Resizing works without storage. */}
  const origin = event.clientX, width = item.width
  const onMove = (e: MouseEvent) => { item.width = Math.max(80, width + e.clientX - origin) }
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
  const onMove=(e:MouseEvent)=>{actionWidth.value=Math.max(120,width+e.clientX-origin)}
  stopResize?.()
  const onUp=()=>{document.removeEventListener('mousemove',onMove);document.removeEventListener('mouseup',onUp);stopResize=undefined;preferredActionWidth.value=actionWidth.value;persist();try{localStorage.setItem(`${preferenceKey.value}:action-width`,String(actionWidth.value))}catch{/* 不影响列表使用。 / Storage is optional. */}void scheduleAutoFit()}
  stopResize=onUp;document.addEventListener('mousemove',onMove);document.addEventListener('mouseup',onUp);event.preventDefault();event.stopPropagation()
}
const columns = computed(() => [
  { key: 'index', title: '序号', width: 64, fixed: 'left' as const, customHeaderCell: () => ({ class: 'zy-th-noresize' }) },
  ...state.value.filter(c => c.visible).map(c => {
    const definition = props.columns.find(d => d.key === c.key)!
    return { key: c.key, dataIndex: c.key, title: definition.title, width: c.width, ellipsis: true,
      sorter: props.serverTotal === undefined ? (a: any, b: any) => definition.numeric ? Number(a[c.key] || 0) - Number(b[c.key] || 0) : String(a[c.key] ?? '').localeCompare(String(b[c.key] ?? ''), 'zh-CN') : undefined,
      customHeaderCell: () => ({ draggable: true, onClickCapture: (event: MouseEvent) => { if(Date.now()<suppressClickUntil){event.preventDefault();event.stopPropagation()} }, onMousedown: (event: MouseEvent) => resize(c.key, event),
        onDragstart: () => { dragged.value = c.key }, onDragover: (event: DragEvent) => event.preventDefault(),
        onDrop: () => { move(state.value.findIndex(s => s.key === dragged.value), state.value.findIndex(s => s.key === c.key)); dragged.value = '' } }) }
  }),
  { key: 'action', title: '操作', width: actionWidth.value, fixed: 'right' as const, customHeaderCell: () => ({ class: 'ops-th', onMousedown: resizeAction }) },
])
const selection = computed(() => props.selectedKeys ? { selectedRowKeys: props.selectedKeys, preserveSelectedRowKeys: true, onChange: (keys: (string | number)[]) => emit('update:selectedKeys', keys.map(String)) } : undefined)
watch(preferenceKey, restore, { immediate: true })
watch(() => props.rows, () => { if (props.serverTotal === undefined) page.value = 1 })
onMounted(async()=>{await nextTick();if(tableRoot.value){widthObserver=new ResizeObserver(()=>{void scheduleAutoFit()});widthObserver.observe(tableRoot.value)}void scheduleAutoFit()})
onBeforeUnmount(() => {stopResize?.();widthObserver?.disconnect()})
</script>
<template>
  <div ref="tableRoot" class="foundation-table">
    <Teleport :to="pageToolbarTarget || 'body'" :disabled="!pageToolbar || !pageToolbarTarget">
    <div class="foundation-actions">
      <slot name="actions" />
      <span class="spacer" />
      <a-dropdown v-model:open="settings" :trigger="['click']">
        <a-button>⚙ 列设置</a-button>
        <template #overlay><a-card :body-style="{ padding: '12px' }" style="min-width:240px">
          <div class="column-hint">拖动表头右边缘可调整列宽，恢复默认可重新自适应。</div>
          <div v-for="(col,index) in state" :key="col.key" class="column-setting"><a-checkbox v-model:checked="col.visible" @change="persist();scheduleAutoFit()">{{ props.columns.find(c => c.key === col.key)?.title }}</a-checkbox><span><a-button type="text" size="small" :disabled="index===0" @click="move(index,index-1)">↑</a-button><a-button type="text" size="small" :disabled="index===state.length-1" @click="move(index,index+1)">↓</a-button></span></div>
          <a-divider style="margin:8px 0" /><a-space><a-button size="small" @click="resetColumns">恢复默认</a-button><a-button type="primary" size="small" @click="settings=false">完成</a-button></a-space>
        </a-card></template>
      </a-dropdown>
    </div>
    </Teleport>
    <a-table class="zy-fill-table" :columns="columns" :data-source="rows" :loading="loading" row-key="id" size="middle" table-layout="fixed" :row-selection="selection" :scroll="{ x: (selection ? 48 : 0)+64+actionWidth+state.filter(c=>c.visible).reduce((sum,c)=>sum+c.width,0), y: '100%' }" :pagination="{ current:serverTotal === undefined ? page : serverPage, pageSize:serverTotal === undefined ? pageSize : serverPageSize, total:serverTotal, showSizeChanger:true, showQuickJumper:true, showTotal:(total:number)=>`共 ${total} 条`, onChange:(p:number,size:number)=>{if(serverTotal === undefined){page=p;pageSize=size}else emit('pageChange',p,size)} }">
      <template #bodyCell="{ column,record,index }"><template v-if="column.key==='index'">{{ ((serverTotal === undefined ? page : (serverPage || 1))-1)*(serverTotal === undefined ? pageSize : (serverPageSize || 20))+index+1 }}</template><slot v-else-if="column.key==='action'" name="action" :row="record" /><slot v-else name="cell" :column="column" :row="record"><span>{{ record[String(column.key)] ?? '—' }}</span></slot></template>
    </a-table>
  </div>
</template>
<style scoped>
.foundation-table{height:100%;min-height:0;display:flex;flex-direction:column}.foundation-actions{display:flex;gap:8px;align-items:center;flex-wrap:wrap;margin-bottom:12px}.spacer{flex:1}.column-setting{display:flex;justify-content:space-between;align-items:center;gap:16px}
.column-hint{max-width:240px;margin-bottom:8px;color:#86909c;font-size:12px;line-height:1.5}
/* Ant Design Vue uses ::after to draw fixed-column shadows. Keep resize handles off that pseudo-element to prevent duplicate header dividers after HMR. */
.foundation-table :deep(th.ant-table-cell:not(.zy-th-noresize):not(.ops-th):not(.ant-table-cell-fix-left-first):not(.ant-table-cell-fix-left-last):not(.ant-table-cell-fix-right-first):not(.ant-table-cell-fix-right-last)){position:relative}
.foundation-table :deep(th.ant-table-cell:not(.zy-th-noresize):not(.ops-th):not(.ant-table-cell-fix-left-first):not(.ant-table-cell-fix-left-last):not(.ant-table-cell-fix-right-first):not(.ant-table-cell-fix-right-last)::after){content:'';position:absolute;right:0;top:0;width:12px;height:100%;cursor:col-resize}
</style>
