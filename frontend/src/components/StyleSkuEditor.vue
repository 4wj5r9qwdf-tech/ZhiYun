<!--
文件版本：1.0.0
文件用途：维护款式规格启停，并在同表录入和生成成品 SKU 编码。
功能目的：为已保存规格维护货品 SKU 编码
设计思路：只以服务端已保存的有效规格作为候选，历史行与候选同表展示。
实现方法：按单款或套装合并候选与历史 SKU，分别处理规格启停、编码修改与生成
关键约束：规格启停随款式草稿保存；既有 SKU 不因停用而清除
依赖与引用：frontend/src/views/StyleManage.vue；frontend/src/utils/foundation.ts
初始开发人员：待追溯
初始开发时间：2026-12-17
当前责任人：待确认
最近修改人员：待确认
AI辅助工具：Codex
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-历史代码首轮审查，通过 zhiyun-review Skill 复审补齐文件头。
最近测试时间：2026-12-19
测试人员：待确认
测试状态：完成隔离工作树结构检查，回归和构建结果汇总见审查记录。
测试范围与记录位置：规格启停、编码保留与候选行；Docs/功能任务/ZY-ERP-20261108-款式档案.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
-->
<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import message from 'ant-design-vue/es/message'
import Modal from 'ant-design-vue/es/modal'
import StandardStatusAction from './StandardStatusAction.vue'
import { foundationError, foundationRequest } from '../utils/foundation'

interface SkuRow {
  id?: string
  code?: string
  specKey: string
  colorName: string
  sizeName: string
  eligible: boolean
  previousCodes?: string[]
  colorId?: string
  sizeId?: string
  included?: boolean
  setSpecId?: string
}

type Option = { value: string; label: string; disabled?: boolean }
const props = defineProps<{ styleId?: string; isSet: boolean; readonly: boolean; dirty?: boolean;
  colors?: Option[]; sizes?: Option[]; excludedPairs?: { colorId: string; sizeId: string }[];
  setSpecs?: { id?: string; colorName: string; sizeName: string; disabled?: boolean }[]; savingStyle?: boolean }>()
const emit = defineEmits<{
  togglePair: [colorId: string, sizeId: string, included: boolean]
  toggleSetSpec: [id: string, included: boolean]
}>()
const busy = ref(false)
const rows = ref<SkuRow[]>([])
const selectedKeys = ref<string[]>([])
const query = ref('')
const loaded = ref(false)
const codeDrafts = reactive(new Map<string, { value: string; previous: string | null; error?: string }>())
const savingCodes = reactive(new Set<string>())
let codeQueue = Promise.resolve()
const actionBusy = computed(() => busy.value || savingCodes.size > 0)
const base = '/rd/style/' + props.styleId + '/skus'
const columns = [
  { title: props.isSet ? '套装配色' : '颜色', dataIndex: 'colorName', ellipsis: true },
  { title: props.isSet ? '套装尺码' : '尺码', dataIndex: 'sizeName', ellipsis: true },
  { title: 'SKU 编码', dataIndex: 'code', width: 224 },
  { title: '规格状态', key: 'status', width: 134 },
]
const displayRows = computed<SkuRow[]>(() => {
  const existing = new Map(rows.value.map(row => [row.specKey, row]))
  const result: SkuRow[] = []
  function append(specKey: string, spec: Pick<SkuRow, 'colorName' | 'sizeName' | 'included' | 'colorId' | 'sizeId' | 'setSpecId'>) {
    const saved = existing.get(specKey)
    result.push({ ...saved, ...spec, specKey, eligible: !!saved?.eligible,
      colorName: (!props.isSet && saved?.colorName) || spec.colorName,
      sizeName: (!props.isSet && saved?.sizeName) || spec.sizeName })
    existing.delete(specKey)
  }
  if (props.isSet) {
    for (const spec of props.setSpecs || []) {
      if (!spec.id) continue
      append(`set:${spec.id}`, {
        setSpecId: spec.id, colorName: spec.colorName, sizeName: spec.sizeName, included: !spec.disabled,
      })
    }
  } else {
    for (const color of props.colors || []) for (const size of props.sizes || []) {
      append(`single:${color.value}:${size.value}`, {
        colorId: color.value, sizeId: size.value, colorName: color.label, sizeName: size.label,
        included: !props.excludedPairs?.some(pair => pair.colorId === color.value && pair.sizeId === size.value),
      })
    }
  }
  // 已移出款式的规格仍可查询编码和曾用码。
  result.push(...[...existing.values()].filter(row => row.id))
  return result
})
const filtered = computed(() => {
  const term = query.value.trim().toLowerCase()
  return displayRows.value.filter(row =>
    [row.code, row.colorName, row.sizeName, ...(row.previousCodes || [])].some(value => value?.toLowerCase().includes(term)))
})
const candidates = computed(() => displayRows.value.filter(row => row.included && row.eligible && !row.id))
const selection = computed(() => props.readonly ? undefined : {
  selectedRowKeys: selectedKeys.value,
  preserveSelectedRowKeys: true,
  onChange: (keys: (string | number)[]) => { selectedKeys.value = keys.map(String) },
  getCheckboxProps: (row: SkuRow) => ({ disabled: actionBusy.value || props.dirty || !!row.id || !row.included || !row.eligible }),
})

async function load() {
  if (!props.styleId) { loaded.value = true; return }
  busy.value = true
  try {
    rows.value = await foundationRequest<SkuRow[]>('get', base)
    selectedKeys.value = []
    codeDrafts.clear()
    loaded.value = true
  } catch (error) {
    message.error(foundationError(error))
  } finally {
    busy.value = false
  }
}
onMounted(load)

function updateCodeDraft(row: SkuRow, value: string) {
  const draft = codeDrafts.get(row.specKey)
  codeDrafts.set(row.specKey, { value, previous: draft ? draft.previous : row.code ?? null })
}

function saveCode(row: SkuRow) {
  const key = row.specKey
  const draft = codeDrafts.get(key)
  if (!draft || busy.value || savingCodes.has(key) || props.readonly || (!row.id && props.dirty)) return
  const code = draft.value.trim()
  if (code === (draft.previous ?? '')) {
    codeDrafts.delete(key)
    return
  }
  if (!/^[A-Za-z0-9_.-]{1,160}$/.test(code)) {
    draft.error = '请输入 1–160 位字母、数字、点、连字符或下划线'
    return
  }
  draft.error = undefined
  savingCodes.add(key)
  // 连续编辑多行时按提交顺序应用整表响应，避免慢请求覆盖新结果。
  codeQueue = codeQueue.then(async () => {
    try {
      rows.value = await foundationRequest<SkuRow[]>('put', base + '/code', { specKey: key, code, currentCode: draft.previous })
      selectedKeys.value = selectedKeys.value.filter(selected => selected !== key)
      codeDrafts.delete(key)
      message.success('SKU 编码已保存')
    } catch (error) {
      draft.error = foundationError(error)
      message.error(draft.error)
    } finally {
      savingCodes.delete(key)
    }
  })
}

function generate(keys: string[]) {
  Modal.confirm({
    title: '批量生成成品 SKU',
    content: `为选定的 ${keys.length} 个规格分配成品 SKU 编码？`,
    okText: '生成',
    cancelText: '取消',
    async onOk() {
      if (actionBusy.value) return
      busy.value = true
      try {
        rows.value = await foundationRequest<SkuRow[]>('post', base, { keys })
        selectedKeys.value = []
        message.success('成品 SKU 已更新')
      } catch (error) {
        message.error(foundationError(error))
        throw error
      } finally {
        busy.value = false
      }
    },
  })
}

// 启停是规格草稿变更，随款式表单保存。
function toggleSpecification(row: SkuRow, enabled: boolean) {
  if (props.readonly || actionBusy.value || props.savingStyle) return
  selectedKeys.value = selectedKeys.value.filter(key => key !== row.specKey)
  if (row.setSpecId) emit('toggleSetSpec', row.setSpecId, enabled)
  else if (row.colorId && row.sizeId) emit('togglePair', row.colorId, row.sizeId, enabled)
}
</script>

<template>
  <div class="style-sku">
    <div class="style-sku-heading">
      <div><strong>规格明细</strong><span>启用规格 {{ displayRows.filter(row => row.included).length }} 项 · 已发码 {{ displayRows.filter(row => row.id).length }} 项</span></div>
      <a-button v-if="styleId" size="small" :disabled="actionBusy" :loading="busy" @click="load">刷新</a-button>
    </div>
    <div class="style-sku-body">
      <a-alert v-if="dirty || !styleId" class="style-sku-alert" type="info" show-icon message="保存规格后可录入新 SKU 或批量生成。" />
      <div class="style-sku-toolbar">
        <a-input v-model:value="query" :disabled="false" allow-clear placeholder="搜索 SKU、颜色或尺码" />
        <small v-if="styleId" class="style-sku-save-hint">停用后新单不可选，原 SKU 编码和历史订单保留。</small>
        <a-space v-if="!readonly">
          <a-button :disabled="!selectedKeys.length || actionBusy || dirty || !styleId" @click="generate([...selectedKeys])">生成选中 {{ selectedKeys.length }} 项</a-button>
          <a-button type="primary" :disabled="!candidates.length || actionBusy || dirty || !styleId"
            @click="generate(candidates.map(row => row.specKey))">生成全部缺少项</a-button>
        </a-space>
      </div>
      <a-table :columns="columns" :data-source="filtered" row-key="specKey" :row-selection="selection"
        :loading="busy" size="small" :pagination="{ pageSize: 8, hideOnSinglePage: true, showSizeChanger: false }">
        <template #emptyText>{{ loaded ? '暂无匹配的规格或历史 SKU' : '规格未加载' }}</template>
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'code'">
            <div class="style-sku-code">
              <a-input v-if="!readonly && styleId && (record.id || record.eligible)" size="small" :maxlength="160"
                :value="codeDrafts.get(record.specKey)?.value ?? record.code ?? ''"
                :disabled="busy || savingCodes.has(record.specKey) || (!record.id && dirty)"
                :aria-label="`${record.colorName} ${record.sizeName} SKU 编码`"
                :title="record.previousCodes?.length ? '曾用编码：' + record.previousCodes.join('、') : record.code"
                :status="codeDrafts.get(record.specKey)?.error ? 'error' : undefined"
                placeholder="输入 SKU"
                @update:value="updateCodeDraft(record as SkuRow, $event)"
                @blur="saveCode(record as SkuRow)"
                @press-enter.stop.prevent="saveCode(record as SkuRow)"
                @keydown.esc.stop="codeDrafts.delete(record.specKey)" />
              <span v-else :title="record.previousCodes?.length ? '曾用编码：' + record.previousCodes.join('、') : undefined">{{ record.code || '—' }}</span>
              <small v-if="codeDrafts.get(record.specKey)?.error" class="style-sku-code-error" role="alert">{{ codeDrafts.get(record.specKey)?.error }}</small>
            </div>
          </template>
          <template v-if="column.key === 'status'">
            <a-tag v-if="record.included === undefined">规格已移除</a-tag>
            <a-tag v-else-if="readonly">{{ record.included ? '启用' : '停用' }}</a-tag>
            <StandardStatusAction v-else :checked="record.included" :disabled="actionBusy || savingStyle"
              :aria-label="`${record.colorName} ${record.sizeName} 规格启停`"
              :change-status="checked => toggleSpecification(record as SkuRow, checked)" />
          </template>
        </template>
      </a-table>
    </div>
  </div>
</template>

<style scoped>
.style-sku { margin-top:16px; }
.style-sku-heading { display:flex; align-items:center; justify-content:space-between; gap:12px; margin-bottom:8px; }
.style-sku-heading strong { color:#243a5a; }
.style-sku-heading span { margin-left:10px; color:#73849c; font-size:12px; }
.style-sku-body { border:1px solid #e4ebf5; border-radius:6px; padding:10px; }
.style-sku-alert { margin-bottom:10px; }
.style-sku-toolbar { display:flex; justify-content:space-between; flex-wrap:wrap; gap:8px; margin-bottom:8px; }
.style-sku-toolbar > .ant-input-affix-wrapper { width:240px; max-width:100%; }
.style-sku-code { display:grid; gap:4px; font-variant-numeric:tabular-nums; overflow-wrap:anywhere; }
.style-sku-code-error { color:#c62828; }
.style-sku-save-hint { align-self:center; color:#65778e; }
</style>
