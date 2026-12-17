<!--
文件版本：1.0.0
文件用途：为公共表格提供与功能模板一致的列设置面板。
功能目的：统一列显隐、列宽、顺序、自动列宽与恢复默认的交互。
设计思路：面板只显示状态和发出操作，不维护表格数据与偏好。
实现方法：复用紧凑显隐列表和列宽控制，序号等固定列可单独设置宽度；调用方负责持久化、宽度下限和布局。
关键约束：列设置仅改变显示；固定列的排序限制由调用方提供。
依赖与引用：FoundationTable.vue；StandardColumnVisibilityList.vue；StandardColumnWidthControl.vue。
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
文件用途：为公共表格提供与功能模板一致的列设置面板。
功能目的：统一列显隐、列宽、顺序、自动列宽与恢复默认的交互。
设计思路：面板只显示状态和发出操作，不维护表格数据与偏好。
实现方法：复用紧凑显隐列表和列宽控制，序号等固定列可单独设置宽度；调用方负责持久化、宽度下限和布局。
关键约束：列设置仅改变显示；固定列的排序限制由调用方提供。
依赖与引用：FoundationTable.vue；StandardColumnVisibilityList.vue；StandardColumnWidthControl.vue。
初始开发人员、责任人：待确认；AI辅助工具：Codex；开发时间：2026-12-11；测试状态：见功能任务记录。
-->
<script setup lang="ts">
import { ref } from 'vue'
import { SettingOutlined } from '@ant-design/icons-vue'
import StandardColumnVisibilityList from './StandardColumnVisibilityList.vue'
import StandardColumnWidthControl from './StandardColumnWidthControl.vue'
type SettingItem={key:string;title:string;visible:boolean;width:number;moveLocked?:boolean}
const props=defineProps<{items:SettingItem[];compact?:boolean;indexColumn?:{title:string;width:number};actionWidth?:number}>()
const emit=defineEmits<{visible:[key:string,visible:boolean];adjust:[key:string,delta:number];move:[from:number,to:number];adjustIndex:[delta:number];adjustAction:[delta:number];auto:[];reset:[]}>()
const open=ref(false),advanced=ref(false)
function canMove(index:number,delta:number){const target=index+delta;return target>=0 && target<props.items.length && !props.items[index]?.moveLocked && !props.items[target]?.moveLocked}
</script>
<template>
  <a-dropdown v-model:open="open" :trigger="['click']">
    <a-button><SettingOutlined />列设置</a-button>
    <template #overlay><a-card :body-style="{padding:'12px'}" class="standard-column-settings">
      <div class="column-hint">{{ compact && !advanced ? '勾选需要显示的列；可展开更多设置调整列宽和顺序。' : '可拖动表头，或使用 − / + 调整列宽。数字是显示或已设置的宽度，并非上限。手动调过的列保留宽度，空间不足时可横向滚动。' }}</div>
      <div v-if="indexColumn && (!compact || advanced)" class="column-setting">
        <span>{{ indexColumn.title }}列</span>
        <StandardColumnWidthControl :label="indexColumn.title" :width="indexColumn.width" @adjust="delta=>emit('adjustIndex',delta)" />
      </div>
      <StandardColumnVisibilityList v-if="compact && !advanced" :items="items" @change="(key,visible)=>emit('visible',key,visible)" />
      <template v-else><div v-for="(item,index) in items" :key="item.key" class="column-setting">
        <a-checkbox :checked="item.visible" @change="emit('visible',item.key,$event.target.checked)">{{ item.title }}</a-checkbox>
        <span class="column-controls"><StandardColumnWidthControl :label="item.title" :width="item.width" :disabled="!item.visible" @adjust="delta=>emit('adjust',item.key,delta)" /><span>
          <a-button type="text" size="small" :aria-label="`将${item.title}上移`" :disabled="!canMove(index,-1)" @click="emit('move',index,index-1)">↑</a-button>
          <a-button type="text" size="small" :aria-label="`将${item.title}下移`" :disabled="!canMove(index,1)" @click="emit('move',index,index+1)">↓</a-button>
        </span></span>
      </div></template>
      <div v-if="actionWidth!=null && (!compact || advanced)" class="column-setting"><span>操作列</span><StandardColumnWidthControl label="操作" :width="actionWidth" @adjust="delta=>emit('adjustAction',delta)" /></div>
      <a-button v-if="compact" type="link" size="small" @click="advanced=!advanced">{{ advanced ? '收起更多设置' : '更多设置（列宽和顺序）' }}</a-button>
      <a-divider style="margin:8px 0" /><a-space wrap><a-button size="small" @click="emit('auto')">自动列宽</a-button><a-button size="small" @click="emit('reset')">恢复默认</a-button><a-button type="primary" size="small" @click="open=false">完成</a-button></a-space>
    </a-card></template>
  </a-dropdown>
</template>
<style scoped>
.standard-column-settings{width:min(360px,90vw)}.column-setting{display:flex;justify-content:space-between;align-items:center;gap:8px;padding:2px 0}.column-controls{display:inline-flex;align-items:center;gap:4px;flex:none}.column-hint{max-width:340px;margin-bottom:8px;color:#728196;font-size:12px;line-height:1.5}
</style>
