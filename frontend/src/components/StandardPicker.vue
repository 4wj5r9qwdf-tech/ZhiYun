<!--
文件用途：为织云 ERP 页面提供可复用的通用业务对象选择器展示或交互能力。
文件版本：1.2.0
功能目的：为织云 ERP 页面提供可复用的通用业务对象选择器展示或交互能力。
设计思路：以属性接收调用页面提供的数据和配置，以事件返回用户操作；组件不决定业务授权。
实现方法：封装稳定视觉结构与通用交互，由业务页面传入数据并处理事件。
关键约束：不能绕过调用页或服务端的数据权限。
依赖与引用：Docs/规范/前端规范.md；frontend/src/views/SystemTemplate.vue；frontend/src/components/StandardTreePanel.vue
初始开发人员：JY（织云项目自研内容）
初始开发时间：待追溯（不以补录时间代替原始开发时间）
当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
最近修改人员：待确认
AI辅助工具：Codex（智能体）
最近修改时间：2026-12-12
修改标记：ZY-ERP-20261212-支持同一个弹窗切换资料类型
本次业务选择器统一：JY（Codex 辅助），2026-12-09；测试与范围见 Docs/功能任务/ZY-ERP-20261209-业务选择器统一.md
最近测试时间：2026-12-12
测试责任人：待确认；AI辅助执行：Codex
测试状态：前端构建及开发环境投产选单浏览器验证通过；用户验收待完成
测试范围与记录位置：投产选单的来源切换、单选与临时选择，见 Docs/功能任务/ZY-ERP-20261207-生产计划.md
-->
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import message from 'ant-design-vue/es/message'
import { CloseOutlined, SearchOutlined } from '@ant-design/icons-vue'
import StandardTreePanel from './StandardTreePanel.vue'
import { isComposingKey } from '../utils/keyboard'

/**
 * 通用资料选择弹窗。
 * tree 和 items 由业务页面提供；组件不请求接口、不决定数据权限，也不保存业务数据。
 * modelValue 保存稳定的字符串 ID；multiple 控制单选/多选；columns、filters 插槽和
 * itemFilter 允许业务追加展示列与筛选条件，筛选不会改变其他页面的选择规则。
 * remote 模式由调用页负责搜索及分页；只缓存已选记录，确认后可由业务异步决定何时关闭。
 */
type TreeNode = { orgId: string; orgName: string; children?: TreeNode[] }
type Item = { id: string; name: string; orgId: string; orgIds?: string[]; searchText?: string; selectedLabel?: string; disabled?: boolean }
const props = withDefaults(defineProps<{ open: boolean; title: string; tree: TreeNode[]; items: Item[]; modelValue: string[]; selectionScope?: string; multiple?: boolean; treeTitle?: string; hideTree?: boolean; searchPlaceholder?: string; allowEmpty?: boolean; dimDisabledRows?: boolean; bordered?: boolean; width?: string | number; pageSize?: number; pageSizeOptions?: string[]; itemFilter?: (item: Item) => boolean; columns?: { title: string; dataIndex: string; key: string; width?: number }[]; treeLoading?: boolean; treeError?: string; itemsLoading?: boolean; confirmDisabled?: boolean; rowSelect?: boolean; showSelectedFilter?: boolean; description?: string; emptyDescription?: string; tableScrollX?: string | number; remote?: boolean; remoteKeyword?: string; remotePage?: number; remoteTotal?: number; remoteError?: string; closeDisabled?: boolean; keepOpenOnConfirm?: boolean; okText?: string }>(), { multiple: false })
const emit = defineEmits<{ (e: 'update:open', value: boolean): void; (e: 'update:modelValue', value: string[]): void; (e: 'confirm', value: string[], items: Item[]): void; (e: 'retry'): void; (e: 'update:remoteKeyword', value: string): void; (e: 'search'): void; (e: 'reset'): void; (e: 'pageChange', page: number): void }>()
const keyword = ref('')
const orgId = ref<string | null>(null)
// selected 是弹窗内的临时副本；勾选、翻页或关闭弹窗都不会直接改动父页面的值。
const selected = ref<string[]>([])
// 服务端分页仅缓存已选资料供跨页展示和回填；每次打开都清空，未选行不长期保留。
const remoteSelected = ref<Map<string, Item>>(new Map())
const currentPage = ref(1)
const currentPageSize = ref(props.pageSize || 8)
const selectedOnly = ref(false)
// 首次直接以打开状态挂载或之后重新打开时，都从父页面当前值建立临时副本。
// 搜索、树范围和分页同时复位；关闭前的临时变更不回写父页面。
// 切换资料类型时也清空远程选择缓存，防止两种单据的相同主键互相误选。
watch([() => props.open, () => props.selectionScope], ([open]) => {
  if (!open) return
  keyword.value = ''
  orgId.value = null
  remoteSelected.value = new Map()
  selected.value = [...props.modelValue]
  selectedOnly.value = false
  currentPage.value = 1
  currentPageSize.value = props.pageSize || 8
}, { immediate: true })
watch([selected, () => props.items], () => {
  if (!props.remote || !props.open) return
  const retained = new Map<string, Item>()
  for (const id of selected.value) {
    const item = props.items.find(row => row.id === id) || remoteSelected.value.get(id)
    if (item) retained.set(id, item)
  }
  remoteSelected.value = retained
}, { immediate: true, flush: 'sync' })
/** 递归查找所选组织，并收集本节点及全部下级 ID；找不到节点时返回 null。 */
function descendants(nodes: TreeNode[], id: string): string[] | null {
  for (const node of nodes) {
    if (node.orgId === id) { const collect = (n: TreeNode): string[] => [n.orgId, ...(n.children || []).flatMap(collect)]; return collect(node) }
    const found = descendants(node.children || [], id); if (found) return found
  }
  return null
}
// 选择器接收到更新后的树时，已消失的节点不能继续显示为当前筛选范围。
watch(() => props.tree, nodes => { if(orgId.value && !descendants(nodes,orgId.value)) orgId.value=null })
// 树节点筛选包含下级；人员可能同时属于行政组织与生产小组，任一归属路径命中即可展示。
// 名称搜索及业务传入的 itemFilter 在树筛选结果上继续收窄，不负责替代服务端权限校验。
const matchingItems = computed(() => { if (props.remote) return props.items; const ids = orgId.value ? descendants(props.tree, orgId.value) : null; const search=keyword.value.trim().toLocaleLowerCase(); return props.items.filter(item => (!ids || (item.orgIds || [item.orgId]).some(id => ids.includes(id))) && (item.searchText ?? item.name).toLocaleLowerCase().includes(search) && (!props.itemFilter || props.itemFilter(item))) })
// 本地“只看已选”叠加当前范围；远程已选可能来自其他页，因此单独展示缓存的已选记录。
const selectedRecords = computed(() => selected.value.map(id => props.items.find(item => item.id === id) || remoteSelected.value.get(id)).filter((item): item is Item => Boolean(item)))
const filtered = computed(() => selectedOnly.value ? (props.remote ? selectedRecords.value : matchingItems.value.filter(item => selected.value.includes(item.id))) : matchingItems.value)
// 已选项独立于当前筛选结果，切换搜索、组织和分页时保留，并允许逐项移除。
// 查询或分类变化时回到第一页，跨页已选内容保持不变。
watch(filtered, () => { currentPage.value = 1 })

const selectedItems = computed(() => selected.value.map(id => { const item = props.items.find(candidate => candidate.id === id) || remoteSelected.value.get(id); return { id, name: item?.selectedLabel || item?.name || id } }))
/** 确认时一次性回传选中 ID；未选择时提示，取消则只关闭弹窗并丢弃临时选择。 */
function confirm() {
  if (props.confirmDisabled) return
  if (!props.allowEmpty && !selected.value.length) { message.warning('请选择一项'); return }
  // 远程页面无法在已选缓存中找到完整对象时，不得把孤立 ID 当作可用业务资料回填。
  if (props.remote && selectedRecords.value.length !== selected.value.length) { message.warning('所选资料已失效，请重新选择'); return }
  emit('update:modelValue', [...selected.value]); emit('confirm', [...selected.value], [...selectedRecords.value])
  if (!props.keepOpenOnConfirm) emit('update:open', false)
}
function searchRemote(event?: KeyboardEvent) { if (!event || !isComposingKey(event)) { selectedOnly.value = false; emit('search') } }
function resetRemote() { selectedOnly.value = false; emit('reset') }
/** 在弹窗临时选择中追加可用项，取消弹窗仍不修改外部表单。 */
function addSelected(ids: string[]) { selected.value = [...new Set([...selected.value, ...ids.filter(id => props.items.some(item => item.id === id && !item.disabled))])] }
/** 整行选择由调用方显式启用；单选替换，多选切换，禁用项不能被选择。 */
function toggleRow(item: Item) {
  if (item.disabled) return
  if (!props.multiple) { selected.value = [item.id]; return }
  selected.value = selected.value.includes(item.id) ? selected.value.filter(id => id !== item.id) : [...selected.value, item.id]
}
function rowEvents(item: Item) {
  if (!props.rowSelect) return {}
  return {
    tabindex: item.disabled ? -1 : 0,
    'aria-label': `${item.name}${item.disabled ? '，不可选择' : '，按回车或空格选择'}`,
    'aria-selected': selected.value.includes(item.id),
    onClick: (event: MouseEvent) => {
      // 行内按钮、链接及原有单复选框保留自身语义，避免一次点击切换两次。
      if ((event.target as HTMLElement | null)?.closest('button,a,input,label,.ant-checkbox,.ant-radio,.ant-checkbox-wrapper,.ant-radio-wrapper,[role="checkbox"],[role="radio"],[data-picker-ignore]')) return
      toggleRow(item)
    },
    onKeydown: (event: KeyboardEvent) => {
      if (event.target !== event.currentTarget || event.repeat || isComposingKey(event) || event.ctrlKey || event.metaKey || event.altKey || (event.key !== 'Enter' && event.key !== ' ')) return
      event.preventDefault(); toggleRow(item)
    },
  }
}
</script>

<template>
  <a-modal :open="open" :title="title" :width="width || '760px'" :body-style="{ maxHeight:'min(72vh, 760px)', overflowY:'auto', overflowX:'hidden' }" :mask-closable="false" :keyboard="false" :closable="!closeDisabled" :ok-button-props="{ disabled: confirmDisabled }" :cancel-button-props="{ disabled: closeDisabled }" :ok-text="okText || '确定'" cancel-text="取消" @ok="confirm" @cancel="!closeDisabled && emit('update:open', false)">
    <slot name="before-search" />
    <p v-if="description" class="picker-description">{{ description }}</p>
    <div class="picker-layout">
      <aside v-if="!hideTree && !remote" class="picker-tree"><StandardTreePanel v-if="open" :title="treeTitle || '组织架构'" :nodes="tree" :loading="treeLoading" :error="treeError" key-field="orgId" title-field="orgName" :selected-key="orgId" @select="orgId = $event" @retry="emit('retry')" /></aside>
      <main class="picker-main"><div class="picker-search">
        <a-input :value="remote ? remoteKeyword : keyword" allow-clear :aria-label="searchPlaceholder || '搜索名称'" :placeholder="searchPlaceholder || '搜索名称'" @update:value="value => remote ? emit('update:remoteKeyword', value) : keyword = value" @press-enter="remote && searchRemote($event)"><template #prefix><SearchOutlined style="color:#9aa8b8" /></template></a-input>
        <a-button v-if="remote" type="primary" :loading="itemsLoading" @click="searchRemote()">查询</a-button>
        <a-button v-if="remote" :disabled="itemsLoading" @click="resetRemote">重置</a-button>
      </div>
        <div v-if="$slots.filters" class="picker-filters"><slot name="filters" :add-selected="addSelected" /></div>
        <div v-if="showSelectedFilter" class="picker-results-bar"><div class="picker-view-tabs" aria-label="选择结果范围"><button type="button" :aria-pressed="!selectedOnly" :class="{ active: !selectedOnly }" @click="selectedOnly = false">全部结果 <span>{{ remote ? (remoteTotal || 0) : matchingItems.length }}</span></button><button type="button" :aria-pressed="selectedOnly" :class="{ active: selectedOnly }" @click="selectedOnly = true">只看已选 <span>{{ selected.length }}</span></button></div><span>{{ remote && selectedOnly ? '已选不受当前查询范围限制' : multiple ? '可多选，跨页保留' : '请选择一项' }}</span></div>
        <p v-if="tableScrollX" class="picker-scroll-hint">左右滑动可查看完整信息</p>
        <a-alert v-if="remote && remoteError" type="error" show-icon :message="remoteError"><template #action><a-button size="small" @click="emit('retry')">重试</a-button></template></a-alert>
        <a-table
          v-else
          :bordered="bordered"
          :loading="itemsLoading"
          :columns="columns || [{ title: '名称', dataIndex: 'name', key: 'name' }]"
          :data-source="filtered"
          :scroll="tableScrollX ? { x: tableScrollX } : undefined"
          :custom-row="rowEvents"
          row-key="id"
          size="small"
          :row-class-name="(item: Item) => [dimDisabledRows && item.disabled ? 'picker-row-disabled' : '', rowSelect && !item.disabled ? 'picker-row-interactive' : ''].filter(Boolean).join(' ')"
          :pagination="{
            current: remote && !selectedOnly ? (remotePage || 1) : currentPage,
            total: remote && !selectedOnly ? (remoteTotal || 0) : undefined,
            pageSize: currentPageSize,
            showSizeChanger: !remote && !!pageSizeOptions,
            pageSizeOptions,
            showTotal: (n: number) => `共 ${n} 条`,
            onChange: (page: number, size: number) => { if (remote && !selectedOnly) emit('pageChange', page); else { currentPage = page; currentPageSize = size } },
            onShowSizeChange: (_page: number, size: number) => { currentPage = 1; currentPageSize = size },
          }"
          :row-selection="{
            type: multiple ? 'checkbox' : 'radio',
            selectedRowKeys: selected,
            preserveSelectedRowKeys: true,
            getCheckboxProps: (item: Item) => ({ disabled: item.disabled }),
            onChange: (keys: (string | number)[]) => selected = keys.map(String),
          }"
        >
          <template #emptyText><a-empty :description="selectedOnly ? '当前条件下没有符合条件的已选项' : (emptyDescription || '当前条件下没有可显示的结果')" :image="false" /></template>
          <template v-if="$slots.cell" #bodyCell="{ column, record, text }">
            <slot name="cell" :column="column" :item="record" :text="text">{{ text }}</slot>
          </template>
        </a-table>
        <div class="picker-selected"><div class="picker-selected-heading"><span>已选 <strong>{{ selected.length }}</strong> 项<span v-if="!selected.length" class="picker-selected-hint">请在列表中选择后确认</span></span><button v-if="selected.length" type="button" class="picker-clear" @click="selected = []">清空已选</button></div><div v-if="selectedItems.length" class="picker-selected-items"><a-tag v-for="item in selectedItems" :key="item.id">{{ item.name }} <button type="button" class="picker-remove" :aria-label="`移除 ${item.name}`" :title="`移除 ${item.name}`" @click="selected = selected.filter(id => id !== item.id)"><CloseOutlined aria-hidden="true" /></button></a-tag></div></div>
      </main>
    </div>
  </a-modal>
</template>
<style scoped>
.picker-description { margin: -2px 0 14px; color:#78899d; font-size:12px; line-height:1.5; }
.picker-main :deep(.picker-row-disabled > td) { color: #a8adb5; background: #f7f8fa; }
.picker-main :deep(.picker-row-disabled:hover > td) { background: #f7f8fa !important; }
.picker-main :deep(.picker-row-interactive) { cursor:pointer; }.picker-main :deep(.picker-row-interactive:focus-visible) { outline:2px solid #80a4ff; outline-offset:-2px; }
.picker-layout { display: flex; gap: 14px; min-height: 360px; }
.picker-tree { flex: 0 0 220px; height:min(58vh, 520px); border: 1px solid #e8edf5; border-radius: 9px; overflow:hidden; }
.picker-main { flex: 1; min-width: 0; }
.picker-search { display:flex; align-items:center; gap:8px; margin-bottom:12px; }.picker-search .ant-input-affix-wrapper { flex:1; min-width:0; }
.picker-filters { margin-bottom: 12px; }
.picker-scroll-hint { display:none; margin:0 0 6px; color:#96a4b4; font-size:11px; }
.picker-results-bar { display:flex; align-items:center; justify-content:space-between; flex-wrap:wrap; gap:4px 8px; margin:0 0 8px; color:#8a99ab; font-size:12px; }.picker-view-tabs { display:flex; flex-wrap:wrap; gap:4px; }.picker-view-tabs button { padding:5px 8px; border:0; border-radius:6px; background:transparent; color:#687b92; cursor:pointer; }.picker-view-tabs button.active { background:#edf4ff; color:#245ec1; font-weight:600; }.picker-view-tabs button span { margin-left:3px; font-variant-numeric:tabular-nums; }.picker-view-tabs button:focus-visible { outline:2px solid #80a4ff; outline-offset:2px; }
.picker-selected { padding:10px 12px; margin-top:10px; border:1px solid #e8edf5; border-radius:8px; background:#f9fbfe; color:#52657c; font-size:12px; }.picker-selected-heading { display:flex; justify-content:space-between; align-items:center; gap:8px; }.picker-selected-heading strong { color:#1e5eff; font-size:14px; }.picker-selected-hint { margin-left:10px; color:#77889d; }.picker-selected-items { display:flex; flex-wrap:wrap; gap:6px; max-height:110px; overflow:auto; margin-top:8px; }.picker-selected-items :deep(.ant-tag) { display:inline-flex; align-items:center; gap:4px; max-width:100%; margin:0; }.picker-clear,.picker-remove { border:0; background:transparent; cursor:pointer; }.picker-clear { flex:none; padding:3px 5px; color:#3d6fb8; }.picker-remove { display:inline-flex; align-items:center; justify-content:center; padding:3px; color:#748398; }.picker-clear:hover,.picker-remove:hover { color:#1e5eff; }.picker-clear:focus-visible,.picker-remove:focus-visible { outline:2px solid #80a4ff; outline-offset:2px; }
@media (max-width: 640px) { .picker-layout { display: block; } .picker-tree { height:210px; margin-bottom: 12px; }.picker-results-bar > span { display:none; }.picker-scroll-hint { display:block; } }
</style>
