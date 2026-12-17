<!--
文件版本：1.0.0
文件用途：款式工艺方案的公共编排操作栏。
功能目的：列表与画布共用同一组勾选、权限和批量入口。
设计思路：不持有草稿；按钮仅依据可见勾选数控制入口，业务校验仍由单据页执行。
实现方法：通过事件交回单据页的编排操作
关键约束：仅处理组件收到的参数及事件，业务保存和权限校验由调用方与服务端共同负责。
依赖与引用：frontend/src/views/StyleProcessPlanManage.vue。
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
文件用途：款式工艺方案的公共编排操作栏。
功能目的：列表与画布共用同一组勾选、权限和批量入口。
设计思路：不持有草稿；按钮仅依据可见勾选数控制入口，业务校验仍由单据页执行。
实现方法：通过事件交回单据页的编排操作。依赖与引用：frontend/src/views/StyleProcessPlanManage.vue。
最近修改：2026-12-15，Codex 辅助。
-->
<script setup lang="ts">
import { PlusOutlined } from '@ant-design/icons-vue'
defineProps<{ count:number; disabled:boolean }>()
defineEmits<{ add:[]; predecessors:[]; transform:[mode:'拆分'|'合并'|'替换']; remove:[] }>()
</script>
<template>
  <a-space wrap :size="6">
    <span v-if="count">已选 {{ count }} 道</span>
    <a-button size="small" type="primary" :disabled="disabled" @click="$emit('add')"><PlusOutlined />添加工序</a-button>
    <a-button size="small" :disabled="!count" @click="$emit('predecessors')">批量设置前序</a-button>
    <a-button size="small" :disabled="count!==1" @click="$emit('transform','替换')">替换</a-button>
    <a-button size="small" :disabled="count!==1" @click="$emit('transform','拆分')">拆分</a-button>
    <a-button size="small" :disabled="count<2" @click="$emit('transform','合并')">合并</a-button>
    <a-button size="small" danger :disabled="!count" @click="$emit('remove')">移除</a-button>
  </a-space>
</template>
