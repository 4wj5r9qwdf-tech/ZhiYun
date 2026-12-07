<!--
文件用途：业务档案首次打开时提供默认分类类型设置引导。
文件版本：1.0.0
功能目的：有参数编辑权限的员工可以在档案页保存分类类型或全部授权分类。
设计思路：页面提供已读配置状态和人员授权分类；组件统一处理提示、会话暂缓及首次保存。
实现方法：调用对应档案与参数设置共用的写入接口，提交成功或检测到他人配置后通知页面回读。
关键约束：仅初次未配置才弹出；暂缓只记录会话；保存权限由服务端执行。
依赖与引用：Docs/地基/分类引用与人员分类权限.md；frontend/src/utils/defaultCategorySetup.ts
初始开发人员：Codex（智能体）
初始开发时间：2026-12-07
当前责任人：项目维护人员
最近修改人员：Codex（智能体）
最近修改时间：2026-12-07
修改标记：ZY-ERP-20261207-档案首次配置分类类型
最近测试时间：2026-12-07
测试人员：Codex（智能体）
测试状态：四页管理员与只读角色的隔离浏览器验证通过。
测试范围与记录位置：Docs/项目记录/测试与验收清单.md
-->
<script setup lang="ts">
import { computed, onActivated, onDeactivated, ref } from 'vue'
import message from 'ant-design-vue/es/message'
import api from '../api'
import { can } from '../utils/perms'
import {
  deferCategorySetup, defaultCategorySetupRevision, isCategorySetupDeferred,
  type CategorySetupFeature,
} from '../utils/defaultCategorySetup'

const props = defineProps<{
  feature: CategorySetupFeature
  configured: boolean | null
  categories: { schemeId: string; schemeName: string; selectable: boolean }[]
}>()
const emit = defineEmits<{ saved: [] }>()
const features = {
  building: { label: '建筑档案', endpoint: '/system/building/default-category' },
  customer: { label: '客户档案', endpoint: '/system/config/customer-default-category' },
  style: { label: '款式档案', endpoint: '/system/config/style-default-category' },
  material: { label: '物料档案', endpoint: '/system/config/material-default-category' },
}
const active = ref(true)
const dismissed = ref(isCategorySetupDeferred(props.feature))
const selected = ref<string>()
const saving = ref<'scheme' | 'all' | null>(null)
const options = computed(() => [...new Map(props.categories.filter(node => node.selectable)
  .map(node => [node.schemeId, { value: node.schemeId, label: node.schemeName }])).values()])
const open = computed(() => active.value && props.configured === false && !dismissed.value && can('system:config:edit'))

// 页签缓存时通过激活状态控制传送到页面根节点的弹窗。
onActivated(() => { active.value = true })
onDeactivated(() => { active.value = false })

function postpone() {
  if (saving.value) return
  deferCategorySetup(props.feature)
  dismissed.value = true
}

async function save(schemeId: string) {
  if (!open.value || saving.value) return
  saving.value = schemeId ? 'scheme' : 'all'
  try {
    // 首次保存由服务端在参数锁内判定，遇到其他管理员已设置时回读最新值。
    const response: any = await api.post(features[props.feature].endpoint, { schemeId, initialOnly: true })
    if (response.code !== 200 && response.code !== 409) throw new Error(response.msg || '保存默认分类类型失败')
    dismissed.value = true
    defaultCategorySetupRevision.value++
    emit('saved')
    if (response.code === 409) message.info(response.msg || '默认分类类型已由其他管理员设置')
    else message.success('默认分类类型已保存')
  } catch (error: any) {
    message.error(error?.response?.data?.msg || error.message || '保存默认分类类型失败')
  } finally {
    saving.value = null
  }
}
</script>

<template>
  <a-modal :open="open" :title="features[feature].label + ' · 选择默认分类类型'"
    :mask-closable="false" :closable="!saving" :keyboard="!saving" @cancel="postpone">
    <p>选择此功能默认使用的分类类型。保存后，设置对本系统生效，可在「参数设置」中修改。</p>
    <a-select v-model:value="selected" :options="options" :disabled="Boolean(saving)"
      aria-label="默认分类类型" placeholder="请选择分类类型" show-search option-filter-prop="label" style="width:100%" />
    <template #footer>
      <a-button :disabled="Boolean(saving)" @click="postpone">稍后设置</a-button>
      <a-button :loading="saving === 'all'" :disabled="saving === 'scheme'" @click="save('')">使用全部授权分类</a-button>
      <a-button type="primary" :loading="saving === 'scheme'" :disabled="!selected || saving === 'all'"
        @click="selected && save(selected)">保存设置</a-button>
    </template>
  </a-modal>
</template>
