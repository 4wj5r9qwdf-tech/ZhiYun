<!--
文件版本：1.0.0
文件用途：参数设置内的生产业务关联窗口。
功能目的：从企业工序资料选择松布等业务动作的工序。
设计思路：直接选择工序并按档案显示所属工段，单条和集中维护共用关联与默认项。
实现方法：使用公共权限、请求和 Ant 表格、弹窗，整体保存携带修订号。
关键约束：仅处理组件收到的参数及事件，业务保存和权限校验由调用方与服务端共同负责。
依赖与引用：frontend/src/views/SystemMonitor.vue、ProductionBusinessLinkController、生产业务关联设置功能任务。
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
既有文件头记录（仅供追溯）
-->
<!--
文件用途：参数设置内的生产业务关联窗口。
功能目的：从企业工序资料选择松布等业务动作的工序。
设计思路：直接选择工序并按档案显示所属工段，单条和集中维护共用关联与默认项。
实现方法：使用公共权限、请求和 Ant 表格、弹窗，整体保存携带修订号。
依赖与引用：frontend/src/views/SystemMonitor.vue、ProductionBusinessLinkController、生产业务关联设置功能任务。
维护责任 JY，Codex 辅助，2026-12-15。测试记录见功能任务。
-->
<script setup lang="ts">
import { computed, ref } from 'vue'
import { Modal, message } from 'ant-design-vue'
import { foundationError, foundationRequest } from '../utils/foundation'
import { can } from '../utils/perms'

type Action = { key: string; name: string; usage: string }
type Choice = { id: string; code: string; name: string; stageId: string; stageName: string; mnemonicCode?: string }
type Selection = { ids: string[]; defaultId: string }
type Settings = { revision: number; operations: Record<string,Selection> }
type View = { actions: Action[]; operations: Choice[]; settings: Settings }
const endpoint = '/production/business-links'
const open = ref(false)
const busy = ref(false)
const error = ref('')
const source = ref<View>()
const draft = ref<Settings>()
const editable = computed(() => can('system:config:edit') && !busy.value)
const changed = computed(() => !!draft.value && JSON.stringify(draft.value) !== JSON.stringify(source.value?.settings))
const actionCount = computed(() => Object.values(draft.value?.operations ?? {}).filter(item => item.ids.length).length)
const missing = computed(() => source.value?.actions.find(action => {
  const selection = draft.value?.operations[action.key]
  return selection?.ids.length && !selection.ids.includes(selection.defaultId)
}))
const actionColumns = [
  {title:'业务动作',key:'action',width:145}, {title:'关联工序（可多选）',key:'operations'},
  {title:'所属工段',key:'stage',width:150}, {title:'默认工序',key:'default',width:215},
]
const byId = computed(() => new Map(source.value?.operations.map(item => [item.id,item])))
// 同一业务可跨工段；同一工段只显示一次，保留选择顺序方便核对。
function stageNames(key: string) {
  return [...new Set(draft.value!.operations[key]!.ids.map(id => byId.value.get(id)?.stageName ?? '档案不可用'))].join('、') || '—'
}

// 每次打开重新读取资料，避免在研发新增工序后必须刷新整个参数页。
async function load() {
  busy.value = true
  error.value = ''
  try {
    const data = await foundationRequest<View>('get',endpoint)
    source.value = data
    draft.value = JSON.parse(JSON.stringify(data.settings))
  } catch (cause) {
    error.value = foundationError(cause)
  } finally { busy.value = false }
}
function show() {
  open.value = true
  source.value = undefined
  draft.value = undefined
  void load()
}

// 关闭、重读可能丢失选择，必须确认后才修改临时设置。
function discard(reload: boolean) {
  if (busy.value) return
  const done = () => { if (reload) void load(); else open.value = false }
  if (!changed.value) return done()
  Modal.confirm({title:'放弃未保存的关联修改？',content:'未保存的工序和默认项修改都会丢失。',
    okText:reload ? '放弃并重读' : '放弃修改',cancelText:'继续编辑',onOk:done})
}
// 工序按实际工段分组，候选支持工段名、工序名称、编码和助记码搜索。
const groups = computed(() => {
  const result = new Map<string,{label:string; items:Choice[]}>()
  for (const item of source.value?.operations ?? []) {
    if (!result.has(item.stageId)) result.set(item.stageId,{label:item.stageName,items:[]})
    result.get(item.stageId)!.items.push(item)
  }
  return [...result.values()]
})
const occupied = computed(() => new Map(Object.entries(draft.value?.operations ?? {})
  .flatMap(([key,item]) => item.ids.map(id => [id,key] as const))))
function operationOptions(key: string) {
  return groups.value.map(group => ({label:group.label, options:group.items.map(item => {
    const owner = occupied.value.get(item.id)
    const disabled = !!owner && owner !== key
    const label = item.code+' · '+item.name
    return {value:item.id,label:label+(disabled ? '（已关联）' : ''),disabled,
      search:[group.label,label,item.mnemonicCode].join(' ')}
  })}))
}
function defaultOptions(key: string) {
  return draft.value!.operations[key]!.ids.map(id => {
    const item = byId.value.get(id)
    return {value:id,label:item ? item.code+' · '+item.name : '档案不可用'}
  })
}
function changeOperations(key: string, ids: string[]) {
  if (!editable.value || !draft.value) return
  const previous = draft.value.operations[key].defaultId
  // 只余一个时自动确定，多选后若原默认项被移除则等待明确指定。
  draft.value.operations[key] = {ids,defaultId:ids.length === 1 ? ids[0]! : ids.includes(previous) ? previous : ''}
}
async function save() {
  if (!changed.value || !editable.value || !draft.value) return
  if (missing.value) {
    message.warning('请为「'+missing.value.name+'」选择默认工序')
    return
  }
  busy.value = true
  error.value = ''
  try {
    source.value = await foundationRequest<View>('put',endpoint,draft.value)
    open.value = false
    message.success('生产业务关联已保存')
  } catch (cause) {
    // 网络失败或并发冲突保留临时修改，允许用户核对后自行重读。
    error.value = foundationError(cause)
  } finally { busy.value = false }
}
</script>

<template>
  <a-button type="primary" @click="show">{{ can('system:config:edit') ? '设置关联' : '查看关联' }}</a-button>
  <a-modal :open="open" title="生产业务关联设置" centered width="min(1060px, 96vw)" :mask-closable="false"
    :closable="!busy" :keyboard="false" :body-style="{maxHeight:'70vh',overflowY:'auto'}" @cancel="discard(false)">
    <a-alert v-if="error" type="error" show-icon :message="error" />
    <a-spin :spinning="busy">
      <div v-if="source && draft" class="links">
        <p><strong>已关联 {{ actionCount }} 项业务</strong>　选择工序后自动显示所属工段。仅选一道时自动设为默认，普通工序可留空。</p>
        <a-table row-key="key" size="small" :columns="actionColumns" :data-source="source.actions" :pagination="false" :scroll="{x:880,y:'51vh'}">
          <template #bodyCell="{column, record}">
            <template v-if="column.key==='action'"><strong>{{ record.name }}</strong><small>{{ record.usage }}</small></template>
            <span v-else-if="column.key==='stage'">{{ stageNames(record.key) }}</span>
            <a-select v-else-if="column.key==='operations'" :aria-label="record.name+'关联工序'" mode="multiple"
              :value="draft.operations[record.key]!.ids" :options="operationOptions(record.key)" :disabled="!editable"
              allow-clear show-search option-filter-prop="search" placeholder="选择工序，支持编码、名称或助记码"
              not-found-content="无匹配工序，请核对工序及所属工段是否启用" @change="changeOperations(record.key,$event as string[])" />
            <a-select v-else-if="draft.operations[record.key]!.ids.length>1" :aria-label="record.name+'默认工序'"
              :value="draft.operations[record.key]!.defaultId || undefined" placeholder="请选择默认工序"
              :options="defaultOptions(record.key)" :disabled="!editable" :status="draft.operations[record.key]!.defaultId ? undefined : 'error'"
              @change="draft.operations[record.key]!.defaultId=$event as string" />
            <span v-else-if="draft.operations[record.key]!.ids.length">{{ defaultOptions(record.key)[0]?.label }}</span>
            <span v-else class="muted">未关联</span>
          </template>
        </a-table>
      </div>
      <div v-else-if="busy" style="height:140px" />
    </a-spin>
    <template #footer>
      <div class="links-footer">
        <span>关联用于识别业务动作，不改动已发布的工艺方案。</span>
        <a-space>
          <a-button :disabled="busy" @click="discard(true)">重新读取</a-button>
          <a-button :disabled="busy" @click="discard(false)">{{ changed ? '取消' : '关闭' }}</a-button>
          <a-button v-if="can('system:config:edit')" type="primary" :disabled="!changed" :loading="busy" @click="save">保存关联</a-button>
        </a-space>
      </div>
    </template>
  </a-modal>
</template>

<style scoped>
.links p,.muted,.links small,.links-footer span { color:#64748b; font-size:13px; }
.links small { display:block; font-size:12px; }
.links :deep(.ant-select) { width:100%; }
.links :deep(.ant-table-cell) { padding:10px 12px; overflow-wrap:anywhere; }
.links p { margin:8px 0 12px; }
.links p strong { color:#1d52cc; }
.links-footer { display:flex; align-items:center; justify-content:space-between; gap:8px; flex-wrap:wrap; text-align:left; }
</style>
