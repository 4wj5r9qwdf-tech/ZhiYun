<!--
文件版本：1.0.0
文件用途：在功能模板中展示新增、筛选和状态图标等公共组件的可操作示例。
功能目的：帮助设计及开发人员比较不同页面形式，并体验完整的填写、查询和反馈流程。
设计思路：沿用织云列表及表单风格；示例独立使用内存数据，公共组件不绑定演示数据。
实现方法：通过侧边新增、分步填写、展开式与抽屉式筛选组合公共组件；保存和查询更新当前示例。
关键约束：示例不调用业务接口、不保存真实业务数据；实际业务须实现权限、校验和数据持久化。
依赖与引用：Docs/规范/前端规范.md；frontend/src/components/StandardFormDrawer.vue；frontend/src/components/StandardStepFormModal.vue；frontend/src/components/StandardFilterPanel.vue；frontend/src/components/StandardFilterDrawer.vue；frontend/src/components/StandardIconButton.vue；frontend/src/components/StandardStatusBadge.vue；frontend/src/components/StandardEmptyState.vue
初始开发人员：JY
初始开发时间：2026-12-09
当前责任人：JY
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
文件用途：在功能模板中展示新增、筛选和状态图标等公共组件的可操作示例。
文件版本：1.0.0
功能目的：帮助设计及开发人员比较不同页面形式，并体验完整的填写、查询和反馈流程。
设计思路：沿用织云列表及表单风格；示例独立使用内存数据，公共组件不绑定演示数据。
实现方法：通过侧边新增、分步填写、展开式与抽屉式筛选组合公共组件；保存和查询更新当前示例。
关键约束：示例不调用业务接口、不保存真实业务数据；实际业务须实现权限、校验和数据持久化。
依赖与引用：Docs/规范/前端规范.md；frontend/src/components/StandardFormDrawer.vue；frontend/src/components/StandardStepFormModal.vue；frontend/src/components/StandardFilterPanel.vue；frontend/src/components/StandardFilterDrawer.vue；frontend/src/components/StandardIconButton.vue；frontend/src/components/StandardStatusBadge.vue；frontend/src/components/StandardEmptyState.vue
初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
修改标记：ZY-ERP-20261209-新增表单键盘录入；侧边与分步示例启用连续录入
最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建与组件交互检查通过，浏览器目视待验收；测试范围见功能任务记录
-->
<script setup lang="ts">
import { computed, nextTick, reactive, ref } from 'vue'
import type { FormInstance } from 'ant-design-vue'
import message from 'ant-design-vue/es/message'
import { AppstoreOutlined, FilterOutlined, ReloadOutlined, SearchOutlined, SettingOutlined, InboxOutlined, PlusOutlined, CheckCircleOutlined } from '@ant-design/icons-vue'
import StandardFormDrawer from '../components/StandardFormDrawer.vue'
import StandardStepFormModal from '../components/StandardStepFormModal.vue'
import StandardFilterPanel from '../components/StandardFilterPanel.vue'
import StandardFilterDrawer from '../components/StandardFilterDrawer.vue'
import StandardStatusBadge from '../components/StandardStatusBadge.vue'
import StandardIconButton from '../components/StandardIconButton.vue'
import StandardEmptyState from '../components/StandardEmptyState.vue'
import { isComposingKey } from '../utils/keyboard'
import { focusFirstFormError } from '../utils/formKeyboard'

defineProps<{ open: boolean }>()
const emit = defineEmits<{ 'update:open': [value: boolean]; 'open-section-form': [] }>()
const activeTab = ref('create')

type DemoRecord = { id: number; code: string; name: string; type: string; owner: string; status: string; remark: string }
type DemoForm = { code: string; name: string; type: string | undefined; owner: string; remark: string }
type DemoFilters = { keyword: string; type: string | undefined; status: string | undefined; owner: string }
const typeOptions = ['生产资料', '客户资料', '物料资料'].map(value => ({ label: value, value }))
const statusOptions = ['启用', '停用'].map(value => ({ label: value, value }))
const records = ref<DemoRecord[]>([
  { id: 1, code: 'DEMO001', name: '示例工序资料', type: '生产资料', owner: '张三', status: '启用', remark: '' },
  { id: 2, code: 'DEMO002', name: '示例面料资料', type: '物料资料', owner: '李四', status: '启用', remark: '' },
  { id: 3, code: 'DEMO003', name: '示例客户资料', type: '客户资料', owner: '王五', status: '停用', remark: '' },
  { id: 4, code: 'DEMO004', name: '示例包装资料', type: '物料资料', owner: '张三', status: '启用', remark: '' },
])
let nextDemoId = 5
const blankForm = (): DemoForm => ({ code: '', name: '', type: undefined, owner: '', remark: '' })
const quickForm = reactive<DemoForm>(blankForm())
const stepForm = reactive<DemoForm>(blankForm())
const quickOpen = ref(false)
const stepOpen = ref(false)
const quickSaving = ref(false)
const stepBusy = ref(false)
const quickFormRef = ref<FormInstance>()
const stepFormRef = ref<FormInstance>()
const quickFormRoot = ref<HTMLElement>()
const stepFormRoot = ref<HTMLElement>()
const stepCurrent = ref(0)
const steps = [{ title: '基础信息', description: '填写编码与名称' }, { title: '补充信息', description: '设置负责人' }, { title: '确认内容', description: '检查后保存' }]
const requiredRules = { code: [{ required: true, whitespace: true, message: '请输入编码' }], name: [{ required: true, whitespace: true, message: '请输入名称' }], type: [{ required: true, message: '请选择类型' }], owner: [{ required: true, whitespace: true, message: '请输入负责人' }] }
const quickDirty = computed(() => Object.values(quickForm).some(value => (value || '').trim() !== ''))
const stepDirty = computed(() => Object.values(stepForm).some(value => (value || '').trim() !== ''))

// 每次打开新示例都从空表单开始；演示表单不读取或影响真实业务资料。
async function openQuick() {
  Object.assign(quickForm, blankForm()); quickOpen.value = true
  await nextTick(); quickFormRef.value?.clearValidate(); quickFormRoot.value?.querySelector<HTMLInputElement>('input:not([disabled])')?.focus()
}
async function openStep() {
  Object.assign(stepForm, blankForm()); stepCurrent.value = 0; stepOpen.value = true
  await nextTick(); stepFormRef.value?.clearValidate(); focusStep()
}
// 切换步骤后把焦点放到首个字段；确认页没有字段时定位到最终保存按钮。
function focusStep() {
  const first=stepFormRoot.value?.querySelector<HTMLElement>('input:not([disabled]),textarea:not([disabled])')
  if(first)first.focus()
  else stepFormRoot.value?.closest('.step-form')?.querySelector<HTMLButtonElement>('.step-footer .ant-btn-primary')?.focus()
}
function codeExists(code: string) { return records.value.some(record => record.code.toLowerCase() === code.trim().toLowerCase()) }
function addRecord(form: DemoForm) {
  records.value.unshift({ ...form, id: nextDemoId++, code: form.code.trim(), name: form.name.trim(), type: form.type || '', owner: form.owner.trim(), status: '启用' })
  message.success('已保存到示例数据，可在查询方式中查看')
}
async function saveQuick(continueAdding: boolean) {
  if(quickSaving.value)return
  quickSaving.value=true
  try {
    try { await quickFormRef.value?.validate() } catch { await focusFirstFormError(quickFormRoot.value);return }
    if (codeExists(quickForm.code)) { message.error('示例编码已存在，请更换编码'); return }
    addRecord(quickForm)
    // 连续新增仅在保存成功后保留可复用字段，清空唯一编码和名称并回到首项。
    if (continueAdding) { quickForm.code = ''; quickForm.name = ''; await nextTick(); quickFormRef.value?.clearValidate(); quickFormRoot.value?.querySelector<HTMLInputElement>('input:not([disabled])')?.focus() }
    else quickOpen.value = false
  } finally { quickSaving.value=false }
}
async function nextStep() {
  if(stepBusy.value)return
  stepBusy.value=true
  try {
    try { await stepFormRef.value?.validate(stepCurrent.value === 0 ? ['code', 'name', 'type'] : ['owner']) } catch { await focusFirstFormError(stepFormRoot.value);return }
    if (stepCurrent.value === 0 && codeExists(stepForm.code)) { message.error('示例编码已存在，请更换编码'); return }
    stepCurrent.value = Math.min(stepCurrent.value + 1, steps.length - 1)
  } finally { stepBusy.value=false }
  await nextTick();focusStep()
}
async function previousStep() { if(stepBusy.value)return;stepCurrent.value=Math.max(0,stepCurrent.value-1);await nextTick();focusStep() }
function saveStep() {
  if(stepBusy.value)return
  // 提交时再次检查编码，避免填写期间其他示例创建了相同编码。
  if (codeExists(stepForm.code)) { message.error('示例编码已存在，请返回修改'); stepCurrent.value = 0; return }
  addRecord(stepForm); stepOpen.value = false
}

// 输入条件和已应用条件分开，避免用户修改输入后列表范围悄悄改变。
const blankFilters = (): DemoFilters => ({ keyword: '', type: undefined, status: undefined, owner: '' })
const draftFilters = reactive<DemoFilters>(blankFilters())
const drawerFilters = reactive<DemoFilters>(blankFilters())
const appliedFilters = ref<DemoFilters>(blankFilters())
const filtersExpanded = ref(false)
const filterDrawerOpen = ref(false)
const filterTags = computed(() => {
  const f = appliedFilters.value
  return [
    ...(f.keyword ? [{ key: 'keyword', label: '关键词', value: f.keyword }] : []),
    ...(f.type ? [{ key: 'type', label: '类型', value: f.type }] : []),
    ...(f.status ? [{ key: 'status', label: '状态', value: f.status }] : []),
    ...(f.owner ? [{ key: 'owner', label: '负责人', value: f.owner }] : []),
  ]
})
const filteredRecords = computed(() => {
  const f = appliedFilters.value
  return records.value.filter(row =>
    (!f.keyword || `${row.code} ${row.name}`.toLowerCase().includes(f.keyword.toLowerCase())) &&
    (!f.type || row.type === f.type) && (!f.status || row.status === f.status) &&
    (!f.owner || row.owner.includes(f.owner)))
})
function applyFilters() { appliedFilters.value = { ...draftFilters, keyword: draftFilters.keyword.trim(), owner: draftFilters.owner.trim() } }
// 组字期间的回车交给输入法；组字结束后才应用当前区域的筛选。
function filterOnEnter(event:KeyboardEvent, drawer=false) { if(!isComposingKey(event)) { if(drawer) applyDrawerFilters(); else applyFilters() } }
function resetFilters() { Object.assign(draftFilters, blankFilters()); applyFilters() }
function removeFilter(key: string) {
  // 只移除选中的已应用条件；其他尚未提交的输入保持草稿，不能被顺带应用。
  const next = { ...appliedFilters.value }
  if (key === 'keyword' || key === 'owner') { next[key] = ''; draftFilters[key] = '' }
  if (key === 'type' || key === 'status') { next[key] = undefined; draftFilters[key] = undefined }
  appliedFilters.value = next
}
function openFilterDrawer() { Object.assign(drawerFilters, appliedFilters.value); filterDrawerOpen.value = true }
function applyDrawerFilters() { Object.assign(draftFilters, drawerFilters); applyFilters(); filterDrawerOpen.value = false }
const queryColumns = [{ title: '编码', dataIndex: 'code', key: 'code' }, { title: '名称', dataIndex: 'name', key: 'name' }, { title: '类型', dataIndex: 'type', key: 'type' }, { title: '负责人', dataIndex: 'owner', key: 'owner' }, { title: '状态', dataIndex: 'status', key: 'status' }]
function openSectionForm() { emit('update:open', false); emit('open-section-form') }
</script>

<template>
  <a-modal :open="open" :width="'min(1120px, 96vw)'" :footer="null" :body-style="{ padding: 0 }" :mask-closable="false" class="showcase-modal" @cancel="emit('update:open', false)">
    <template #title><span class="modal-title">界面样式示例</span></template>
    <div class="showcase">
      <div class="showcase-intro">
        <div><span class="intro-eyebrow"><AppstoreOutlined /> 功能模板</span><h2>为不同场景选择合适的界面</h2><p>体验填写、筛选和状态展示，示例内容仅在当前页面中保留。</p></div>
        <div class="intro-decoration" aria-hidden="true"><span /><span /><span /></div>
      </div>
      <a-tabs v-model:active-key="activeTab" class="showcase-tabs">
        <a-tab-pane key="create" tab="新增方式">
          <div class="section-heading"><div><h3>选择填写方式</h3><p>根据字段关系和操作频率选择，不按字段数量机械划分。</p></div><span class="section-count">3 种样式</span></div>
          <div class="pattern-grid">
            <article class="pattern-card">
              <div class="pattern-preview drawer-preview" aria-hidden="true"><div class="preview-list"><i /><i /><i /></div><div class="preview-drawer"><b /><i /><i /><em /></div></div>
              <div class="pattern-copy"><span class="pattern-tag">快速录入</span><h4>侧边抽屉</h4><p>保留当前列表，适合填写简洁资料或快速补充信息。</p><a-button @click="openQuick"><PlusOutlined /> 体验侧边新增</a-button></div>
            </article>
            <article class="pattern-card">
              <div class="pattern-preview step-preview" aria-hidden="true"><div class="mini-steps"><i>1</i><span /><i>2</i><span /><i>3</i></div><div class="mini-form"><b /><i /><i /></div></div>
              <div class="pattern-copy"><span class="pattern-tag mint">按顺序填写</span><h4>分步填写</h4><p>把有先后关系的内容分成几步，最后集中确认。</p><a-button @click="openStep">体验分步新增</a-button></div>
            </article>
            <article class="pattern-card">
              <div class="pattern-preview section-preview" aria-hidden="true"><div class="mini-nav"><b /><i /><i /><i /></div><div class="mini-sections"><b /><i /><i /><b /><i /></div></div>
              <div class="pattern-copy"><span class="pattern-tag violet">自由定位</span><h4>分区导航</h4><p>把相关字段放在一起，左侧导航可随时定位。</p><a-button @click="openSectionForm">体验分区新增</a-button></div>
            </article>
          </div>
        </a-tab-pane>
        <a-tab-pane key="query" tab="查询方式">
          <div class="section-heading"><div><h3>让查询条件更清楚</h3><p>试试展开筛选或打开筛选抽屉，结果会随已应用条件更新。</p></div><a-button @click="openFilterDrawer"><FilterOutlined /> 筛选抽屉<span v-if="filterTags.length">（{{ filterTags.length }}）</span></a-button></div>
          <StandardFilterPanel v-model:expanded="filtersExpanded" :filters="filterTags" @search="applyFilters" @reset="resetFilters" @remove="removeFilter">
            <label class="sample-filter"><span>关键词</span><a-input v-model:value="draftFilters.keyword" allow-clear placeholder="搜索编码或名称" @press-enter="filterOnEnter"><template #prefix><SearchOutlined /></template></a-input></label>
            <label class="sample-filter"><span>类型</span><a-select v-model:value="draftFilters.type" allow-clear placeholder="全部类型" :options="typeOptions" /></label>
            <template #advanced>
              <label class="sample-filter"><span>状态</span><a-select v-model:value="draftFilters.status" allow-clear placeholder="全部状态" :options="statusOptions" /></label>
              <label class="sample-filter"><span>负责人</span><a-input v-model:value="draftFilters.owner" allow-clear placeholder="输入负责人" @press-enter="filterOnEnter" /></label>
            </template>
          </StandardFilterPanel>
          <div class="result-card"><div class="result-heading"><div><strong>示例查询结果</strong><span>共 {{ filteredRecords.length }} 条</span></div><small>数据仅供演示</small></div>
            <a-table v-if="filteredRecords.length" :columns="queryColumns" :data-source="filteredRecords" :pagination="false" row-key="id" size="small" :scroll="{ x: 520 }">
              <template #bodyCell="{ column, record }"><StandardStatusBadge v-if="column.key === 'status'" :text="record.status" :tone="record.status === '启用' ? 'success' : 'neutral'" /></template>
            </a-table>
            <StandardEmptyState v-else title="没有找到符合条件的记录" description="可以减少筛选条件，或重置后重新查询。" action-text="重置筛选" @action="resetFilters"><template #icon><SearchOutlined /></template></StandardEmptyState>
          </div>
        </a-tab-pane>
        <a-tab-pane key="details" tab="图标与状态">
          <div class="section-heading"><div><h3>小细节，让操作更清晰</h3><p>图标提供用途提示；状态同时使用文字和颜色传达信息。</p></div></div>
          <div class="detail-grid">
            <section class="detail-card"><div class="detail-card-heading"><span class="detail-mark blue"><SettingOutlined /></span><div><h4>工具图标</h4><p>适合刷新、设置等辅助操作</p></div></div>
              <div class="icon-samples"><div><StandardIconButton label="刷新示例" @click="message.success('示例已刷新')"><ReloadOutlined /></StandardIconButton><span>刷新</span></div><div><StandardIconButton label="筛选示例" @click="activeTab = 'query'"><FilterOutlined /></StandardIconButton><span>筛选</span></div><div><StandardIconButton label="设置示例" active @click="message.info('这是设置按钮示例')"><SettingOutlined /></StandardIconButton><span>选中</span></div><div><StandardIconButton label="不可用示例" disabled><InboxOutlined /></StandardIconButton><span>不可用</span></div></div>
              <p class="detail-note">鼠标悬停可查看用途，键盘也可以聚焦操作。</p>
            </section>
            <section class="detail-card"><div class="detail-card-heading"><span class="detail-mark green"><CheckCircleOutlined /></span><div><h4>状态标记</h4><p>颜色与文字一起说明当前状态</p></div></div>
              <div class="status-samples"><StandardStatusBadge text="草稿" /><StandardStatusBadge text="进行中" tone="info" /><StandardStatusBadge text="已完成" tone="success" /><StandardStatusBadge text="待处理" tone="warning" /><StandardStatusBadge text="异常" tone="danger" /></div>
              <p class="detail-note">实际状态名称和业务含义由对应功能决定。</p>
            </section>
          </div>
          <section class="empty-sample"><div><h4>空结果提示</h4><p>告诉用户当前情况，并给出下一步操作。</p></div><StandardEmptyState title="暂无符合条件的记录" description="调整条件后，可以再次查询。" action-text="查看筛选示例" @action="activeTab = 'query'"><template #icon><SearchOutlined /></template></StandardEmptyState></section>
        </a-tab-pane>
      </a-tabs>
    </div>
  </a-modal>

  <StandardFormDrawer v-model:open="quickOpen" title="侧边新增示例" description="填写后保存到示例数据；可连续新增。" :dirty="quickDirty" :loading="quickSaving" show-continue keyboard-entry @submit="saveQuick">
    <div class="form-intro"><strong>基础信息</strong><span>带 * 的项目为必填</span></div>
    <p class="continue-hint">保存并新增后保留类型、负责人和备注，编码与名称重新填写。</p>
    <div ref="quickFormRoot"><a-form ref="quickFormRef" name="template-quick-form" :model="quickForm" :rules="requiredRules" layout="vertical">
      <a-form-item label="编码" name="code"><a-input v-model:value="quickForm.code" placeholder="请输入示例编码" :maxlength="40" /></a-form-item>
      <a-form-item label="名称" name="name"><a-input v-model:value="quickForm.name" placeholder="请输入示例名称" :maxlength="80" /></a-form-item>
      <a-form-item label="类型" name="type"><a-select v-model:value="quickForm.type" :options="typeOptions" placeholder="请选择类型" /></a-form-item>
      <a-form-item label="负责人" name="owner"><a-input v-model:value="quickForm.owner" placeholder="请输入负责人" :maxlength="40" /></a-form-item>
      <a-form-item label="备注" name="remark"><a-textarea v-model:value="quickForm.remark" placeholder="可填写补充说明" :rows="3" :maxlength="200" show-count /></a-form-item>
    </a-form></div>
  </StandardFormDrawer>

  <StandardStepFormModal v-model:open="stepOpen" title="分步新增示例" :steps="steps" :current="stepCurrent" :dirty="stepDirty" :loading="stepBusy" keyboard-entry @previous="previousStep" @next="nextStep" @submit="saveStep">
    <div ref="stepFormRoot"><a-form ref="stepFormRef" name="template-step-form" :model="stepForm" :rules="requiredRules" layout="vertical">
      <template v-if="stepCurrent === 0"><div class="form-intro"><strong>基础信息</strong><span>先确定资料的基本内容</span></div><div class="form-grid"><a-form-item label="编码" name="code"><a-input v-model:value="stepForm.code" placeholder="请输入示例编码" :maxlength="40" /></a-form-item><a-form-item label="名称" name="name"><a-input v-model:value="stepForm.name" placeholder="请输入示例名称" :maxlength="80" /></a-form-item></div><a-form-item label="类型" name="type"><a-select v-model:value="stepForm.type" :options="typeOptions" placeholder="请选择类型" /></a-form-item></template>
      <template v-else-if="stepCurrent === 1"><div class="form-intro"><strong>补充信息</strong><span>设置负责人与其他说明</span></div><a-form-item label="负责人" name="owner"><a-input v-model:value="stepForm.owner" placeholder="请输入负责人" :maxlength="40" /></a-form-item><a-form-item label="备注" name="remark"><a-textarea v-model:value="stepForm.remark" placeholder="可填写补充说明" :rows="3" :maxlength="200" show-count /></a-form-item></template>
      <template v-else><div class="form-intro"><strong>确认填写内容</strong><span>检查无误后保存</span></div><dl class="review-grid"><div><dt>编码</dt><dd>{{ stepForm.code }}</dd></div><div><dt>名称</dt><dd>{{ stepForm.name }}</dd></div><div><dt>类型</dt><dd>{{ stepForm.type }}</dd></div><div><dt>负责人</dt><dd>{{ stepForm.owner }}</dd></div><div class="review-wide"><dt>备注</dt><dd>{{ stepForm.remark || '未填写' }}</dd></div></dl></template>
    </a-form></div>
  </StandardStepFormModal>

  <StandardFilterDrawer v-model:open="filterDrawerOpen" @reset="Object.assign(drawerFilters, blankFilters())" @apply="applyDrawerFilters">
    <p class="filter-drawer-intro">填写需要的条件，点击“应用筛选”后更新结果。</p><a-form layout="vertical">
      <a-form-item label="关键词"><a-input v-model:value="drawerFilters.keyword" allow-clear placeholder="搜索编码或名称" @press-enter="filterOnEnter($event, true)" /></a-form-item>
      <a-form-item label="类型"><a-select v-model:value="drawerFilters.type" allow-clear :options="typeOptions" placeholder="全部类型" /></a-form-item>
      <a-form-item label="状态"><a-select v-model:value="drawerFilters.status" allow-clear :options="statusOptions" placeholder="全部状态" /></a-form-item>
      <a-form-item label="负责人"><a-input v-model:value="drawerFilters.owner" allow-clear placeholder="输入负责人" @press-enter="filterOnEnter($event, true)" /></a-form-item>
    </a-form>
  </StandardFilterDrawer>
</template>

<style scoped>
.modal-title { color:#22344e; font-size:16px; }
.showcase { max-height:min(76vh, 780px); overflow-y:auto; padding:0 24px 24px; }
.showcase-intro { display:flex; justify-content:space-between; align-items:center; gap:20px; padding:22px 24px; border:1px solid #e1ebff; border-radius:12px; background:linear-gradient(120deg,#f5f9ff 0%,#eef5ff 70%,#e9f2ff 100%); }
.intro-eyebrow { display:inline-flex; align-items:center; gap:6px; color:#4778ca; font-size:12px; font-weight:600; }
.showcase-intro h2 { margin:8px 0 6px; color:#203451; font-size:19px; line-height:1.4; }.showcase-intro p { margin:0; color:#74859c; font-size:13px; line-height:1.6; }
.intro-decoration { display:flex; align-items:flex-end; gap:6px; flex:none; padding-right:10px; }.intro-decoration span { width:20px; height:30px; border-radius:5px; background:#d6e5ff; }.intro-decoration span:nth-child(2) { height:44px; background:#bcd3ff; }.intro-decoration span:nth-child(3) { height:60px; background:#8eb4ff; }
.showcase-tabs :deep(.ant-tabs-nav) { margin:10px 0 20px; }.showcase-tabs :deep(.ant-tabs-tab) { padding:12px 3px; }
.section-heading { display:flex; align-items:flex-start; justify-content:space-between; gap:12px; margin-bottom:16px; }.section-heading h3 { margin:0; color:#233750; font-size:15px; }.section-heading p { margin:5px 0 0; color:#8795a8; font-size:12px; line-height:1.6; }.section-count { flex:none; color:#8795a8; font-size:12px; }
.pattern-grid { display:grid; grid-template-columns:repeat(3,minmax(0,1fr)); gap:14px; }.pattern-card { overflow:hidden; border:1px solid #e8edf5; border-radius:10px; background:#fff; transition:border-color .15s,box-shadow .15s; }.pattern-card:hover { border-color:#c3d6fb; box-shadow:0 6px 18px rgba(50,82,130,.08); }
.pattern-preview { position:relative; height:124px; overflow:hidden; background:#f5f8fe; }.pattern-copy { padding:15px; }.pattern-copy h4 { margin:9px 0 5px; color:#263b56; font-size:15px; }.pattern-copy p { min-height:40px; margin:0 0 14px; color:#7f8fa4; font-size:12px; line-height:1.6; }.pattern-tag { display:inline-block; padding:2px 7px; border-radius:5px; color:#376fc4; background:#edf4ff; font-size:11px; }.pattern-tag.mint { color:#298064; background:#eaf8f1; }.pattern-tag.violet { color:#735bb4; background:#f1edfc; }
.preview-list { position:absolute; inset:20px 46% 18px 18px; display:grid; gap:6px; }.preview-list i { border-radius:4px; background:#e3ebf7; }.preview-drawer { position:absolute; top:10px; right:16px; bottom:0; width:47%; padding:12px; border-radius:8px 8px 0 0; background:#fff; box-shadow:0 3px 12px #b5c8e24d; }.preview-drawer b,.preview-drawer i,.preview-drawer em,.mini-form b,.mini-form i,.mini-nav b,.mini-nav i,.mini-sections b,.mini-sections i { display:block; height:7px; margin-bottom:8px; border-radius:3px; background:#e7edf6; }.preview-drawer b,.mini-form b,.mini-nav b,.mini-sections b { width:48%; background:#b9cef0; }.preview-drawer em { width:42%; margin:14px 0 0 auto; background:#6e9eff; }
.mini-steps { display:flex; align-items:center; justify-content:center; padding:20px 25px 12px; }.mini-steps i { display:grid; place-items:center; width:23px; height:23px; border-radius:50%; color:#fff; background:#6797f0; font-size:10px; font-style:normal; }.mini-steps span { width:30px; height:2px; background:#cbdcf7; }.mini-form { width:65%; margin:auto; padding:10px; border-radius:7px; background:#fff; }.mini-form i:last-child { width:75%; }
.mini-nav { position:absolute; top:14px; bottom:0; left:18%; width:26%; padding:11px; border-radius:7px 0 0 0; background:#e5efff; }.mini-nav i { width:90%; background:#cbdcf7; }.mini-sections { position:absolute; top:14px; right:18%; bottom:0; width:38%; padding:11px; border-radius:0 7px 0 0; background:#fff; }.mini-sections b { width:38%; height:5px; }.mini-sections i { height:6px; }
.sample-filter { display:inline-flex; align-items:center; gap:7px; color:#526279; white-space:nowrap; }.sample-filter :deep(.ant-input-affix-wrapper),.sample-filter :deep(.ant-select) { width:180px; }.sample-filter :deep(.anticon) { color:#91a0b4; }
.result-card { margin-top:14px; overflow:hidden; border:1px solid #e8edf5; border-radius:10px; }.result-heading { display:flex; justify-content:space-between; align-items:center; gap:8px; padding:14px 16px; }.result-heading strong { color:#283b56; }.result-heading span { margin-left:10px; color:#8190a4; font-size:12px; }.result-heading small { color:#98a5b4; }
.detail-grid { display:grid; grid-template-columns:1fr 1fr; gap:14px; }.detail-card,.empty-sample { padding:18px; border:1px solid #e8edf5; border-radius:10px; background:#fff; }.detail-card-heading { display:flex; align-items:center; gap:10px; }.detail-mark { display:grid; place-items:center; width:38px; height:38px; border-radius:10px; font-size:17px; }.detail-mark.blue { color:#3d78cf; background:#edf4ff; }.detail-mark.green { color:#268b63; background:#eaf8f1; }.detail-card h4,.empty-sample h4 { margin:0; color:#293e59; font-size:14px; }.detail-card-heading p,.empty-sample > div > p { margin:4px 0 0; color:#90a0b2; font-size:12px; }.icon-samples { display:flex; gap:18px; flex-wrap:wrap; margin-top:20px; }.icon-samples > div { display:flex; align-items:center; flex-direction:column; gap:6px; color:#7b8b9f; font-size:12px; }.status-samples { display:flex; gap:8px; flex-wrap:wrap; margin-top:23px; }.detail-note { margin:16px 0 0; color:#94a1b1; font-size:12px; }.empty-sample { display:flex; align-items:center; justify-content:space-between; gap:16px; margin-top:14px; }.empty-sample :deep(.empty-state) { padding:4px 30px; }
.form-intro { display:flex; justify-content:space-between; align-items:center; gap:8px; margin:0 0 18px; }.form-intro strong { color:#263a55; font-size:14px; }.form-intro span { color:#9aa7b7; font-size:12px; }.continue-hint { margin:-6px 0 18px; color:#8190a4; font-size:12px; line-height:1.6; }.form-grid,.review-grid { display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); gap:0 16px; }.review-grid { margin:0; padding:16px; border:1px solid #e8edf5; border-radius:8px; background:#f9fbfe; }.review-grid div { padding:7px 0; }.review-grid dt { color:#8b99ab; font-size:12px; }.review-grid dd { margin:5px 0 0; color:#30435b; overflow-wrap:anywhere; }.review-wide { grid-column:1/-1; }.filter-drawer-intro { margin:0 0 22px; color:#8190a4; font-size:13px; line-height:1.6; }
@media(max-width:780px) { .pattern-grid { grid-template-columns:1fr; }.pattern-card { display:grid; grid-template-columns:140px minmax(0,1fr); }.pattern-preview { height:100%; min-height:140px; }.pattern-copy p { min-height:0; }.detail-grid { grid-template-columns:1fr; }.showcase { padding:0 14px 18px; }.intro-decoration { display:none; }.empty-sample { align-items:flex-start; flex-direction:column; }.form-grid { grid-template-columns:1fr; } }
</style>
