<!--
文件版本：1.0.0
文件用途：两种订单的整单工艺方案入口，按单款和套装子款去重。
功能目的：按整单访问有权限的单款工艺方案
设计思路：单个款式直接跳转，多个款式通过共享弹窗选择
实现方法：从单款行及套装子款快照提取可用标识并按款式去重
关键约束：检查工艺方案权限；业务表单可在标签切回后继续编辑
依赖与引用：frontend/src/utils/styleProcessRoutes.ts；frontend/src/utils/perms.ts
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
测试范围与记录位置：客户订单整单工艺方案入口；Docs/功能任务/ZY-ERP-20261217-自主订单.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
-->
<script setup lang="ts">
import {computed,ref} from 'vue'
import {useRouter} from 'vue-router'
import {can} from '../utils/perms'

type Line={productionMode:string;styleId:string;styleName:string;styleCode?:string;
  configuration?:{childId:string;childLabel?:string;childCode?:string;childName?:string}[]}
const props=defineProps<{lines:Line[];busy:boolean}>()
const router=useRouter()
function labelFor(code?:string,name?:string){
  return [code,name].filter(Boolean).join(' · ')
}
const processStylePicker = ref(false)
const processStyles = computed(() => {
  const styles = new Map<string, string>()
  function addStyle(id: string | number | undefined, label: string | undefined) {
    if (id == null || id === '') return
    const key=String(id)
    // 同款可能出现在多个 PO、多个色码或多个套装中，只提供一次选择。
    if (!styles.get(key)) styles.set(key,label || '')
  }
  for (const line of props.lines) {
    if (line.productionMode==='single') addStyle(line.styleId,labelFor(line.styleCode,line.styleName))
    else for (const child of line.configuration || []) addStyle(child.childId,child.childLabel || labelFor(child.childCode,child.childName))
  }
  return Array.from(styles, ([id,label]) => ({id,label:label || id}))
})
function openProcessStyle(styleId: string) {
  processStylePicker.value=false
  return router.push({name:'StyleProcessPlanManage',query:{styleId}})
}
function openOrderProcess() {
  if (processStyles.value.length===1) return openProcessStyle(processStyles.value[0]!.id)
  if (processStyles.value.length>1) processStylePicker.value=true
}
</script>
<template>
<a-button v-if="processStyles.length && can('rd:style-process:list')" :disabled="busy" @click="openOrderProcess">工艺方案</a-button>
    <a-modal v-model:open="processStylePicker" title="选择查看工艺方案的款式" :footer="null">
      <a-list :data-source="processStyles" class="order-process-styles">
        <template #renderItem="{item}">
          <a-list-item><a-button @click="openProcessStyle(item.id)">{{ item.label }}</a-button></a-list-item>
        </template>
      </a-list>
    </a-modal>
</template>
<style scoped>
.order-process-styles { max-height:360px; overflow:auto; }
</style>
