<!--
文件版本：1.0.0
文件用途：维护客户经营品牌，供客户、款式和订单关联
功能目的：维护客户经营品牌，供客户、款式和订单关联。
设计思路：基础资料列表、列设置和导入复用公共组件。
实现方法：品牌名称必填，编码支持手填或按参数生成，启停和删除沿用业务权限。
关键约束：客户端保留现有请求和数据权限边界，界面显隐不代替服务端授权。
依赖与引用：FoundationTable、FoundationImport、/order/brands。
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
  功能目的：维护客户经营品牌，供客户、款式和订单关联。
  设计思路：基础资料列表、列设置和导入复用公共组件。
  实现方法：品牌名称必填，编码支持手填或按参数生成，启停和删除沿用业务权限。
  依赖：FoundationTable、FoundationImport、/order/brands。
-->
<script setup lang="ts">
import { useSavedRowAfterModalClose } from '../composables/useSavedRowHighlight'
import { onActivated, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { PlusOutlined, SearchOutlined, UploadOutlined, DownloadOutlined } from '@ant-design/icons-vue'
import message from 'ant-design-vue/es/message'
import Modal from 'ant-design-vue/es/modal'
import StandardStatusAction from '../components/StandardStatusAction.vue'
import { confirmStatusChange } from '../utils/statusConfirmation'
import Upload from 'ant-design-vue/es/upload'
import StandardListLayout from '../components/StandardListLayout.vue'
import FoundationTable from '../components/FoundationTable.vue'
import FoundationImport from '../components/FoundationImport.vue'
import BrandLogoPreview from '../components/BrandLogoPreview.vue'
import { downloadFoundationFile, foundationError, foundationRequest } from '../utils/foundation'
import { encodeCsv } from '../utils/csv'
import { can } from '../utils/perms'
import api from '../api'

type Brand = { id?: string; code: string; name: string; englishName: string; mnemonicCode: string; logoId?: string; status: string; remark: string }
const endpoint = '/order/brands'
const listTable = ref<InstanceType<typeof FoundationTable>>()
const empty = (): Brand => ({ code: '', name: '', englishName: '', mnemonicCode: '', status: '0', remark: '' })
const rows = ref<Brand[]>([])
const form = ref<Brand>(empty())
const keyword = ref('')
const status = ref<string>()
const applied = ref({ keyword: '', status: '' })
const loading = ref(false)
const saving = ref(false)
const opened = ref(false)
const saveFeedback = useSavedRowAfterModalClose(id => { void listTable.value?.highlightSavedRow?.(id) }, () => opened.value)
const importOpen = ref(false)
const exporting = ref(false)
const imageUrl = ref('')
const imageFile = ref<File>()
const autoCode = ref<boolean>()
const readOnly = () => !!form.value.id && !allowed('edit')
const allowed = (action: string) => can('system:brand:' + action)
const statuses = [{ label: '启用', value: '0' }, { label: '停用', value: '1' }]
const columns = [
  { key: 'code', title: '编码', width: 100 },
  { key: 'logo', title: '品牌标志', width: 86 },
  { key: 'name', title: '品牌名称', width: 170 },
  { key: 'englishName', title: '英文名称', width: 155 },
  { key: 'mnemonicCode', title: '助记码', width: 100 },
  { key: 'customerNames', title: '关联客户', width: 200 },
  { key: 'status', title: '状态', width: 95 },
  { key: 'remark', title: '备注', width: 210 },
  { key: 'createdBy', title: '创建人', width: 100 },
  { key: 'createdAt', title: '创建时间', width: 165 },
  { key: 'updatedBy', title: '最后修改人', width: 110 },
  { key: 'updatedAt', title: '最后修改时间', width: 165 },
]
const headers = ['编码', '品牌名称', '英文名称', '助记码', '状态', '备注']
const formatTime = (value: string | undefined) => value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '—'
let listRequest = 0

async function load() {
  const request = ++listRequest
  loading.value = true
  try {
    const entries = await foundationRequest<Brand[]>('get', endpoint, applied.value)
    if (request === listRequest) rows.value = entries
  } catch (error) {
    if (request === listRequest) message.error(foundationError(error))
  } finally {
    if (request === listRequest) loading.value = false
  }
}

function search() {
  applied.value = { keyword: keyword.value.trim(), status: status.value || '' }
  return load()
}

function reset() {
  keyword.value = ''
  status.value = undefined
  return search()
}

function releaseImage() {
  if (imageUrl.value) URL.revokeObjectURL(imageUrl.value)
  imageUrl.value = ''
}

async function readRule() {
  autoCode.value = undefined
  try {
    const rule = await foundationRequest<{ enabled: boolean }>('get', endpoint + '/code-rule')
    autoCode.value = rule.enabled
  } catch (error) {
    message.error(foundationError(error))
  }
}

async function edit(row?: Brand) {
  releaseImage()
  imageFile.value = undefined
  const target = row ? { ...row } : empty()
  form.value = target
  opened.value = true
  await readRule()
  if (row?.logoId && opened.value && form.value.id === row.id) {
    try {
      const logo = await api.get(endpoint + '/' + row.id + '/logo', { responseType: 'blob' }) as unknown as Blob
      if (opened.value && form.value.id === row.id && !imageFile.value && form.value.logoId) imageUrl.value = URL.createObjectURL(logo)
    } catch (error) {
      if (opened.value && form.value.id === row.id) message.error(foundationError(error))
    }
  }
}

function chooseImage(file: File) {
  if (file.size > 5 * 1024 * 1024 || !['image/png', 'image/jpeg'].includes(file.type)) {
    message.warning('请选择不超过 5 MB 的 PNG 或 JPEG 图片')
    return Upload.LIST_IGNORE
  }
  releaseImage()
  imageFile.value = file
  imageUrl.value = URL.createObjectURL(file)
  // 选择图片先更新本地预览，保存档案时才随表单上传。
  return Upload.LIST_IGNORE
}

function removeImage() {
  releaseImage()
  imageFile.value = undefined
  form.value.logoId = undefined
}

async function save() {
  if (saving.value || readOnly()) return
  if (!form.value.name.trim()) return message.warning('请填写品牌名称')
  if (!form.value.code.trim() && (form.value.id || autoCode.value === false)) return message.warning('请填写品牌编码')
  saving.value = true
  try {
    // 图片先上传至私有存储，成功后随品牌表单提交。品牌保存失败可直接重试。
    if (imageFile.value) {
      const data = new FormData()
      data.append('file', imageFile.value)
      const image = await foundationRequest<{ ossId: string }>('post', endpoint + '/logo', data)
      form.value.logoId = image.ossId
      imageFile.value = undefined
    }
    const id = form.value.id
    const savedId = await foundationRequest<string>(id ? 'put' : 'post', id ? `${endpoint}/${id}` : endpoint, form.value)
    const refreshed = load()
    saveFeedback.queueSavedRow(savedId ?? id, refreshed)
    opened.value = false
    message.success('品牌已保存')
    await refreshed
  } catch (error) {
    message.error(foundationError(error))
  } finally {
    saving.value = false
  }
}

/** 延续基础资料状态列行为，确认后提交单独的启停操作并刷新当前筛选结果。 */
function toggleStatus(row: Brand) {
  const id = row.id
  if (!id || !allowed('edit')) return
  const next = row.status === '0' ? '1' : '0'
  const action = next === '0' ? '启用' : '停用'
  return confirmStatusChange({
    title: action + '品牌',
    content: `确认${action}「${row.name}」吗？`,
    okText: '确认',
    cancelText: '取消',
    async onOk() {
      try {
        await foundationRequest('put', endpoint + '/' + id + '/status', { status: next })
        row.status = next
        message.success('已' + action)
        await load()
      } catch (error) {
        message.error(foundationError(error))
      }
    },
  })
}

function remove(row: Brand) {
  Modal.confirm({
    title: '删除品牌',
    content: `确定删除“${row.name}”？有业务引用的品牌可以停用。`,
    okText: '删除',
    okType: 'danger',
    cancelText: '取消',
    async onOk() {
      try {
        await foundationRequest('delete', endpoint + '/' + row.id)
        message.success('品牌已删除')
        await load()
      } catch (error) {
        message.error(foundationError(error))
      }
    },
  })
}

function parseImport(fields: string[]) {
  const [code = '', name = '', englishName = '', mnemonicCode = '', status = '', remark = ''] = fields
  if (!code && autoCode.value === false) throw new Error('系统已关闭自动编码，请填写编码')
  if (!name || name.length > 100) throw new Error('品牌名称必填，最多 100 字')
  if (status && status !== '启用' && status !== '停用') throw new Error('状态须填写启用或停用')
  return { code, name, englishName, mnemonicCode, status: status === '停用' ? '1' : '0', remark }
}

async function exportRows() {
  exporting.value = true
  try {
    const data = await foundationRequest<Brand[]>('get', endpoint + '/export', applied.value)
    downloadFoundationFile('品牌档案.csv', encodeCsv([headers, ...data.map(row =>
      [row.code, row.name, row.englishName, row.mnemonicCode, row.status === '0' ? '启用' : '停用', row.remark])], true))
  } catch (error) {
    message.error(foundationError(error))
  } finally {
    exporting.value = false
  }
}

watch(opened, visible => { if (!visible) releaseImage() })
onBeforeUnmount(releaseImage)
onMounted(load)
// 客户档案可能在另一个标签修改关联，回到品牌页时沿用筛选条件刷新列表。
let activated = false
onActivated(() => {
  if (activated) void load()
  activated = true
})
</script>

<template>
  <StandardListLayout>
    <template #filters>
      <label class="zy-filter-field"><span>关键词</span><a-input v-model:value="keyword" allow-clear placeholder="编码、名称或助记码" @press-enter="search" /></label>
      <label class="zy-filter-field"><span>状态</span><a-select v-model:value="status" :options="statuses" allow-clear placeholder="全部状态" style="width:116px" @change="search" /></label>
    </template>
    <FoundationTable ref="listTable" page-toolbar storage-key="brand_archive" :columns="columns" :rows="rows" :loading="loading" :action-width="132">
      <template #actions>
        <a-button v-if="allowed('add')" type="primary" @click="edit()"><template #icon><PlusOutlined /></template>新增</a-button>
        <a-button type="primary" @click="search"><template #icon><SearchOutlined /></template>查询</a-button>
        <a-button @click="reset">重置</a-button>
      </template>
      <template #toolbar-actions>
        <a-button v-if="allowed('add') && allowed('import')" @click="readRule().then(() => importOpen = true)"><template #icon><UploadOutlined /></template>导入</a-button>
        <a-button v-if="allowed('export')" :loading="exporting" @click="exportRows"><template #icon><DownloadOutlined /></template>导出</a-button>
      </template>
      <template #cell="{ column, row }">
        <StandardStatusAction v-if="column.key === 'status'" :checked="row.status === '0'" :disabled="!allowed('edit')"
          :aria-label="row.name + '状态'" :change-status="() => toggleStatus(row)" />
        <template v-else-if="column.key === 'logo'">
          <BrandLogoPreview v-if="row.logoId" :brand-id="row.id" :logo-id="row.logoId" :name="row.name" />
          <span v-else>—</span>
        </template>
        <span v-else-if="column.key === 'createdAt' || column.key === 'updatedAt'">{{ formatTime(row[column.key]) }}</span>
        <span v-else :title="row[column.key]">{{ row[column.key] || '—' }}</span>
      </template>
      <template #action="{ row }">
        <a-space>
          <a-button size="small" @click="edit(row)">{{ allowed('edit') ? '编辑' : '查看' }}</a-button>
          <a-button v-if="allowed('remove')" danger size="small" @click="remove(row)">删除</a-button>
        </a-space>
      </template>
    </FoundationTable>
  </StandardListLayout>
  <a-modal v-model:open="opened" :after-close="saveFeedback.highlightAfterClose" :title="form.id ? (readOnly() ? '查看品牌档案' : '编辑品牌档案') : '新增品牌档案'" :width="620" :mask-closable="false"
    :footer="readOnly() ? null : undefined" :closable="!saving" :keyboard="!saving" :confirm-loading="saving" :cancel-button-props="{ disabled: saving }" ok-text="保存" cancel-text="取消" @ok="save">
    <a-form layout="vertical" :disabled="saving || readOnly()">
      <a-row :gutter="16">
        <a-col :span="12"><a-form-item label="品牌编码" :required="!!form.id || autoCode === false"><a-input v-model:value="form.code" :maxlength="20" :placeholder="autoCode ? '留空按系统参数自动生成' : '填写品牌编码'" /></a-form-item></a-col>
        <a-col :span="12"><a-form-item label="品牌名称" required><a-input v-model:value="form.name" :maxlength="100" /></a-form-item></a-col>
        <a-col :span="12"><a-form-item label="英文名称"><a-input v-model:value="form.englishName" :maxlength="120" /></a-form-item></a-col>
        <a-col :span="12"><a-form-item label="助记码"><a-input v-model:value="form.mnemonicCode" :maxlength="100" placeholder="留空按品牌名称生成" /></a-form-item></a-col>
        <a-col :span="12"><a-form-item label="状态"><a-select v-model:value="form.status" :options="statuses" /></a-form-item></a-col>
        <a-col :span="12"><a-form-item label="品牌标志">
          <a-space align="center">
            <a-image v-if="imageUrl" :src="imageUrl" :width="48" alt="品牌标志" />
            <Upload v-if="!readOnly()" accept="image/png,image/jpeg" :disabled="saving" :show-upload-list="false" :before-upload="chooseImage">
              <a-button html-type="button" :disabled="saving">
                <template #icon><UploadOutlined /></template>
                {{ imageUrl || form.logoId ? '更换标志' : '上传标志' }}
              </a-button>
            </Upload>
            <a-button v-if="!readOnly() && (imageUrl || form.logoId)" size="small" type="link" danger @click="removeImage">移除</a-button>
          </a-space>
        </a-form-item></a-col>
      </a-row>
      <a-form-item label="备注"><a-textarea v-model:value="form.remark" :maxlength="500" :auto-size="{ minRows: 2, maxRows: 4 }" /></a-form-item>
    </a-form>
  </a-modal>
  <FoundationImport v-if="allowed('add') && allowed('import')" v-model:open="importOpen" title="品牌导入" :headers="headers"
    allow-empty-code protect-spreadsheet
    help="按 CSV 模板填写品牌。开启自动编码时，编码可留空。导入只新增，失败行可修正后重试。"
    :parse="parseImport" :submit="payload => foundationRequest('post', endpoint + '/import', payload)"
    :duplicate-key="payload => payload.code ? 'code:' + payload.code.toLowerCase() : 'name:' + payload.name.toLowerCase()" @done="load" />
</template>
