<!--
文件版本：1.0.0
文件用途：客户订单和自主订单共用规格汇总、筛选与勾选批量录入。
功能目的：在统一栏核对件数、套数和批量录入范围
设计思路：汇总使用整组明细，选中计数提示筛选外的规格
实现方法：把筛选和选择状态交还父组件，提交批量数量时由父组件校验
关键约束：只读态不展示更改数量的操作；数量限制与订单明细一致
依赖与引用：frontend/src/views/CustomerOrderManage.vue；frontend/src/views/SelfOrderManage.vue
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
测试范围与记录位置：件套汇总、筛选范围与批量录入；Docs/功能任务/ZY-ERP-20261217-自主订单.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
-->
<script setup lang="ts">
import { computed, ref } from 'vue'
import message from 'ant-design-vue/es/message'
type Option={value:string;label:string}
const props=defineProps<{
  summary:{pieces:number;sets:number;missing:number};styleCount:number;lineCount:number
  colors:Option[];sizes:Option[];visibleKeys:string[];readonly:boolean;busy?:boolean
  scope:string;quantityLabel:string
}>()
const color=defineModel<string>('color')
const size=defineModel<string>('size')
const selection=defineModel<string[]>('selection',{required:true})
const emit=defineEmits<{apply:[quantity:number,hidden:number]}>()
const quantity=ref<number>()
const visibleCount=computed(()=>{
  const selected=new Set(selection.value)
  return props.visibleKeys.filter(key=>selected.has(key)).length
})
const hidden=computed(()=>selection.value.length-visibleCount.value)
// 全选仅改变筛选内的行。保留筛选外的选择，批量确认前明确告知范围。
function selectVisible(checked:boolean) {
  const keys=new Set(selection.value)
  for (const key of props.visibleKeys) checked ? keys.add(key) : keys.delete(key)
  selection.value=[...keys]
}
function apply(){
  if (props.readonly || props.busy || !selection.value.length) return
  const n=quantity.value
  if (n==null || !Number.isInteger(n) || n<1 || n>10000000) {
    message.warning('请输入 1 至 10000000 的整数数量')
    return
  }
  emit('apply',n,hidden.value)
}
</script>
<template>
  <div v-if="lineCount" class="order-spec-summary" :aria-label="scope+'数量汇总'">
    <span>{{ scope }}全部</span><span>{{ styleCount }} 款</span><span>{{ lineCount }} 个规格</span>
    <span v-if="summary.pieces">单款 <b>{{ summary.pieces }}</b> 件</span>
    <span v-if="summary.sets">套装 <b>{{ summary.sets }}</b> 套</span>
    <span v-if="summary.missing" class="order-spec-missing">{{ summary.missing }} 项数量待填写</span>
  </div>
  <div class="line-batch-toolbar" data-form-keyboard-ignore>
    <div class="line-filters">
      <span>筛选规格</span>
      <a-select v-model:value="color" :disabled="!!busy" allow-clear show-search option-filter-prop="label" placeholder="全部颜色" :options="colors" />
      <a-select v-model:value="size" :disabled="!!busy" allow-clear show-search option-filter-prop="label" placeholder="全部尺码" :options="sizes" />
      <a-button v-if="color || size" type="link" @click="color=undefined; size=undefined">清除筛选</a-button>
      <small>套装按子款配套筛选</small>
    </div>
    <div v-if="!readonly" class="line-batch-actions">
      <a-checkbox :checked="!!visibleKeys.length && visibleCount===visibleKeys.length" :indeterminate="visibleCount>0 && visibleCount<visibleKeys.length"
        :disabled="busy || !visibleKeys.length" @change="e=>selectVisible(e.target.checked)">全选筛选结果</a-checkbox>
      <span>已勾选 <strong>{{ selection.length }}</strong> 项<template v-if="hidden">（含筛选外 {{ hidden }} 项）</template></span>
      <a-button type="link" size="small" :disabled="busy || !selection.length" @click="selection=[]">清空勾选</a-button>
      <a-input-number v-model:value="quantity" :disabled="busy" :min="1" :max="10000000" :precision="0" :placeholder="quantityLabel" />
      <a-button :disabled="busy || !selection.length" @click="apply">设置数量</a-button>
      <slot />
    </div>
  </div>
</template>
<style scoped>
.order-spec-summary { display:flex; flex-wrap:wrap; align-items:center; gap:8px 20px; margin-bottom:10px; padding:9px 12px; background:#f3f7ff; border:1px solid #e3ecfc; border-radius:6px; color:#536985; font-size:13px; }
.order-spec-summary b { color:#1e5eff; font-weight:600; }
.order-spec-missing { color:#b76a00; }
.line-batch-toolbar { display:flex; flex-wrap:wrap; align-items:center; justify-content:space-between; gap:10px 16px; margin-bottom:10px; padding:10px 12px; border:1px solid #e8edf5; border-radius:6px; background:#fafbfe; }
.line-filters,.line-batch-actions { display:flex; flex-wrap:wrap; align-items:center; gap:8px; }
.line-filters > span,.line-batch-actions > span { color:#4a5970; font-size:13px; }
.line-filters :deep(.ant-select) { width:140px; }
.line-filters small { color:#8998ad; }
.line-batch-actions strong { color:#1e5eff; }
.line-batch-actions :deep(.ant-input-number) { width:110px; }
</style>
