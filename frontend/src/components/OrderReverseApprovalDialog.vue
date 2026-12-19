<!--
文件用途：订单反审核原因弹窗。
文件版本：1.0.0
功能目的：客户订单和自主订单共用反审核原因录入、提交和等待状态。
设计思路：页面传入本单据的流程与影响说明，服务端执行并校验反审核。
实现方法：弹窗统一管理原因长度和忙碌状态，提交事件交给业务页面。
关键约束：请求期间保护正在处理的内容，失败时保留输入供经办人核对。
依赖与引用：../views/CustomerOrderManage.vue、../views/SelfOrderManage.vue
初始开发人员：待确认；初始开发时间：2026-12-18；当前责任人：待确认
最近修改人员：待确认；AI辅助工具：Codex；最近修改时间：2026-12-18
修改标记：ZY-ERP-20261217-自主订单，共用反审核原因弹窗。
最近测试时间：2026-12-18；测试人员：待确认；测试状态：DOM 回归和构建通过；测试范围与记录位置：自主订单任务记录。
-->
<script setup lang="ts">
defineProps<{ title:string; message:string; description:string; busy:boolean; okText?:string }>()
const open = defineModel<boolean>('open', { required:true })
const reason = defineModel<string>('reason', { required:true })
defineEmits<{ submit:[] }>()
</script>

<template>
  <a-modal :open="open" :title="title" :ok-text="okText || '提交审批'" cancel-text="取消"
    :confirm-loading="busy" :mask-closable="false" :keyboard="!busy" :closable="!busy"
    :ok-button-props="{ disabled: !reason.trim() || busy }" :cancel-button-props="{ disabled: busy }"
    @ok="$emit('submit')" @cancel="!busy && (open = false)">
    <a-alert type="info" show-icon :message="message" :description="description" />
    <a-form-item label="反审核原因" required style="margin-top:16px">
      <a-textarea v-model:value="reason" aria-label="反审核原因" :maxlength="500" :rows="4" :disabled="busy"
        show-count placeholder="请说明申请反审核的原因" />
    </a-form-item>
  </a-modal>
</template>
