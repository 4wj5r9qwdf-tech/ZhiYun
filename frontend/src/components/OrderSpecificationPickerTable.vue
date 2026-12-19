<!--
文件版本：1.0.0
文件用途：客户订单与自主订单的规格勾选表。
功能目的：勾选单款颜色尺码或套装规格，数量统一在订单明细录入。
设计思路：从父组件接收规格、勾选状态和不可操作原因
实现方法：展示配套、SKU 和选中行，向父组件发送所选规格键
关键约束：只勾选可用组合；正式数量在订单明细录入
依赖与引用：frontend/src/components/OrderStyleSpecificationPicker.vue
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
测试范围与记录位置：单款和套装勾选及不可用行；Docs/功能任务/ZY-ERP-20261217-自主订单.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
-->
<script setup lang="ts">
import { computed } from 'vue'

type Choice = {
  key: string
  colorName: string
  sizeName: string
  skuCode?: string | null
  disabledReason?: string
}

const props = defineProps<{
  rows: Choice[]
  selected: string[]
  loading?: boolean
  showSku?: boolean
  isSet?: boolean
}>()
const emit = defineEmits<{ 'update:selected': [keys: string[]] }>()

const columns = computed(() => [
  { title: props.isSet ? '套装配色' : '颜色', dataIndex: 'colorName' },
  { title: props.isSet ? '套装尺码' : '尺码', dataIndex: 'sizeName' },
  ...(props.showSku ? [{ title: '成品 SKU', dataIndex: 'skuCode', width: 180 }] : []),
])
const selection = computed(() => ({
  selectedRowKeys: props.selected,
  onChange: (keys: (string|number)[]) => emit('update:selected', keys.map(String)),
  getCheckboxProps: (row: Choice) => ({
    disabled: !!row.disabledReason || props.loading,
    'aria-label': `${row.colorName} ${row.sizeName} ${row.disabledReason || '选择规格'}`,
  }),
}))
</script>

<template>
  <a-table class="order-specification-picker-table" size="small" row-key="key" :columns="columns"
    :data-source="rows" :loading="loading" :row-selection="selection" :pagination="false" :scroll="{ y: 340 }">
    <template #emptyText>此款没有可选规格</template>
    <template #bodyCell="{column,record}">
      <template v-if="column.dataIndex==='skuCode'">
        <span v-if="record.skuCode">{{ record.skuCode }}</span>
        <span v-else>未编码</span>
      </template>
      <template v-else-if="column.dataIndex==='sizeName'">
        {{ record.sizeName }}
        <a-tag v-if="record.disabledReason" class="order-spec-picked">{{ record.disabledReason }}</a-tag>
      </template>
    </template>
  </a-table>
</template>

<style scoped>
.order-spec-picked { margin-inline-start: 8px; }
</style>
