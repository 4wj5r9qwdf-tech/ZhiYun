<!--
文件用途：客户订单与自主订单共用的三栏选款选规格弹窗。
文件版本：1.1.0
功能目的：从当前可用的款式选择单款或套装规格，按需显示品牌。
设计思路：共享分类树、款式搜索及规格勾选布局，调用方提供获准的款式及规格并负责加入订单。
实现方法：在款式卡片显示只读资料，已有调用页可独立启用品牌。
关键约束：款式、规格及品牌均来自调用页传入的数据。
依赖与引用：frontend/src/components/OrderSpecificationPickerTable.vue；Docs/功能任务/ZY-ERP-20261217-自主订单.md
初始开发人员：JY；初始开发时间：2026-12-17；当前责任人：JY
最近修改人员：待确认；AI辅助工具：Codex；最近修改时间：2026-12-18
修改标记：ZY-ERP-20261217-自主订单，款式候选按需显示品牌。
最近测试时间：2026-12-17；测试人员：待确认；测试状态：待复测
测试范围与记录位置：单款、套装选择与品牌，见自主订单任务记录。
-->
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import StandardTreePanel from './StandardTreePanel.vue'
import OrderSpecificationPickerTable from './OrderSpecificationPickerTable.vue'
import type { RawTreeNode } from '../utils/treePanel'

type StyleChoice = { id: string; styleCode: string; name?: string; styleName?: string; categoryId?: string; productionMode: string; brandName?: string | null }
type CategoryRow = { id: string; parentId?: string; schemeId: string; schemeName: string; name: string; selectable: boolean }
type Categories = { rows?: CategoryRow[]; restricted?: boolean; invalid?: boolean; schemeId?: string }

const props = defineProps<{
  open: boolean
  styles: StyleChoice[]
  categories?: Categories
  styleId?: string
  rows: InstanceType<typeof OrderSpecificationPickerTable>['$props']['rows']
  selected: string[]
  loading?: boolean
  error?: string
  showSku?: boolean
  showBrand?: boolean
  contextLabel?: string
  okText: string
}>()
const emit = defineEmits<{
  'select-style': [id: string]
  'update:selected': [keys: string[]]
  confirm: []
  cancel: []
}>()
const category = ref<string | null>(null)
const keyword = ref('')
watch(()=>props.open,open=>{
  if (!open) {
    category.value=null
    keyword.value=''
  }
})

const categoryRows = computed(()=>props.categories?.rows || [])
const categoryTree = computed(()=>{
  const schemes = new Map<string,RawTreeNode>()
  const nodes = new Map<string,RawTreeNode>()
  for (const row of categoryRows.value) {
    if (!schemes.has(row.schemeId)) {
      schemes.set(row.schemeId,{key:'scheme:'+row.schemeId,title:row.schemeName,selectable:false,children:[]})
    }
    nodes.set(row.id,{key:row.id,title:row.name,selectable:row.selectable,disabled:!row.selectable,children:[]})
  }
  for (const row of categoryRows.value) {
    const parent = nodes.get(row.parentId || '') || schemes.get(row.schemeId)
    parent?.children.push(nodes.get(row.id))
  }
  return [...schemes.values()]
})
const visibleStyles = computed(()=>{
  if (props.categories?.invalid) return []
  const byId = new Map(categoryRows.value.map(row=>[row.id,row]))
  const search = keyword.value.trim().toLowerCase()
  return props.styles.filter(style=>{
    if (![style.styleCode,style.name || style.styleName].some(term=>term?.toLowerCase().includes(search))) return false
    if (!category.value) return true
    let row = byId.get(style.categoryId || '')
    // 选中上级分类时也展示已获授权的下级款式。
    const visited = new Set<string>()
    while (row && !visited.has(row.id)) {
      if (row.id===category.value) return true
      visited.add(row.id)
      row=byId.get(row.parentId || '')
    }
    return false
  })
})
const selectedStyle = computed(()=>props.styles.find(style=>style.id===props.styleId))
const canConfirm = computed(()=>!props.loading && !props.error &&
  props.rows.some(row=>!row.disabledReason && props.selected.includes(row.key)))
</script>

<template>
  <a-modal :open="open" title="选择款式与规格" :width="1200" :body-style="{padding:'0'}"
    :mask-closable="false" :ok-text="okText" :ok-button-props="{disabled:!canConfirm}"
    @ok="emit('confirm')" @cancel="emit('cancel')">
    <div class="style-picker">
      <aside class="style-category-pane">
        <a-alert v-if="categories?.invalid" type="warning" show-icon message="款式默认分类类型不可用或不在可见范围，请检查系统参数和人员分类权限。" />
        <a-alert v-else-if="categories?.restricted" type="info" show-icon message="仅显示你有权限查看的分类和款式" />
        <StandardTreePanel v-if="open" title="款式分类" description="选择分类筛选款式"
          :nodes="categoryTree" :selected-key="category" @select="key=>category=key" />
      </aside>
      <div class="style-list-pane">
        <div class="picker-pane-title">选择款式 <span>{{ visibleStyles.length }}</span></div>
        <a-input v-model:value="keyword" allow-clear placeholder="搜索当前分类下的款号或款式名称" />
        <div class="style-results">
          <button v-for="style in visibleStyles" :key="style.id" type="button" class="style-result"
            :class="{active:styleId===style.id}" :aria-pressed="styleId===style.id" @click="emit('select-style',style.id)">
            <span>
              <strong>{{ style.styleCode }}</strong>
              <small>{{ style.name || style.styleName }}</small>
              <small v-if="showBrand">品牌：{{ style.brandName || '未指定' }}</small>
            </span>
            <a-tag>{{ style.productionMode==='single' ? '单款' : '套装' }}</a-tag>
          </button>
          <a-empty v-if="!visibleStyles.length" description="当前分类下没有可选款式" />
        </div>
      </div>
      <div class="style-picker-content">
        <template v-if="styleId">
          <div class="spec-heading">
            <div>
              <div class="picker-pane-title">{{ selectedStyle?.productionMode==='single' ? '选择颜色尺码' : '选择套装规格' }}</div>
              <p class="picker-hint">勾选后加入明细，再填写数量。</p>
            </div>
            <span class="selection-count">{{ contextLabel ? contextLabel+' · ' : '' }}已选 {{ selected.length }} 项</span>
          </div>
          <a-alert v-if="error" type="error" show-icon :message="error" />
          <OrderSpecificationPickerTable v-else :selected="selected" :rows="rows" :loading="loading"
            :is-set="selectedStyle?.productionMode!=='single'" :show-sku="showSku" @update:selected="emit('update:selected',$event)" />
        </template>
        <a-empty v-else description="请先选择款式" />
      </div>
    </div>
  </a-modal>
</template>

<style scoped>
.style-picker { display:grid; grid-template-columns:210px 300px minmax(0,1fr); height:min(620px,calc(100dvh - 180px)); min-height:280px; }
.style-category-pane { display:flex; flex-direction:column; min-height:0; overflow:hidden; border-right:1px solid #e5e7eb; }
.style-list-pane { display:flex; flex-direction:column; gap:12px; min-width:0; min-height:0; padding:18px 14px; border-right:1px solid #e5e7eb; background:#fafbfe; }
.style-picker-content { display:flex; flex-direction:column; gap:10px; min-width:0; min-height:0; overflow:auto; padding:18px; }
.picker-pane-title { font-size:14px; font-weight:600; color:#263854; }
.picker-pane-title > span { color:#98a5b5; font-size:12px; font-weight:400; }
.picker-hint { margin:5px 0 0; color:#75849b; font-size:12px; }
.style-results { display:flex; flex:1; min-height:0; flex-direction:column; gap:6px; overflow:auto; }
.style-result { display:flex; justify-content:space-between; align-items:center; gap:8px; width:100%; padding:9px 11px; text-align:left; background:#fff; border:1px solid #e5e7eb; border-radius:6px; cursor:pointer; }
.style-result.active { border-color:#1e5eff; background:#f0f5ff; }
.style-result span { display:flex; flex-direction:column; gap:3px; }
.style-result small { color:#75849b; }
.spec-heading { display:flex; align-items:flex-start; justify-content:space-between; gap:12px; }
.selection-count { color:#3971c5; font-size:12px; white-space:nowrap; }
@media(max-width:900px) { .style-picker { grid-template-columns:155px 210px minmax(0,1fr); } }
@media(max-width:650px) {
  .style-picker { grid-template-columns:1fr 1fr; grid-template-rows:minmax(100px,35%) minmax(0,1fr); }
  .style-picker-content { grid-column:1 / -1; border-top:1px solid #e5e7eb; padding:12px; }
  .style-list-pane { padding:10px; }
}
</style>
