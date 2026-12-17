<!--
文件版本：1.0.0
文件用途：款式工艺路线画布。
功能目的：查看整款工序在工段、裁剪类型和部件间的衔接，核对汇合前序。
设计思路：工段及适用对象组成泳道，明确连线表达前序，位置表达顺序。
实现方法：直接读路线节点，派发相同的选择、排序、编辑和连线操作。
关键约束：仅处理组件收到的参数及事件，业务保存和权限校验由调用方与服务端共同负责。
依赖与引用：frontend/src/views/StyleProcessPlanManage.vue；frontend/src/utils/styleProcessGraph.ts。
初始开发人员：待追溯
初始开发时间：待追溯
当前责任人：JY，AI 辅助：Codex；修改时间：2026-12-15。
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
文件用途：款式工艺路线画布。
功能目的：查看整款工序在工段、裁剪类型和部件间的衔接，核对汇合前序。
设计思路：工段及适用对象组成泳道，明确连线表达前序，位置表达顺序。
实现方法：直接读路线节点，派发相同的选择、排序、编辑和连线操作。
依赖与引用：frontend/src/views/StyleProcessPlanManage.vue；frontend/src/utils/styleProcessGraph.ts。
维护责任：JY，AI 辅助：Codex；修改时间：2026-12-15。
-->
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { areaLabel, processKey, type ProcessNode } from '../utils/styleProcessGraph'
const props = defineProps<{nodes:ProcessNode[]; order:Map<string,number>; selected:string[]; editable:boolean}>()
const emit = defineEmits<{ edit:[node:ProcessNode]; select:[key:string,checked:boolean]; move:[key:string,target:string]; link:[from:string,to:string] }>()
const linking = ref(false)
const linkStart = ref('')
const dragging = ref('')
const pointed = ref('')
// 鼠标或键盘定位工序时，突出它的直接前后序，便于辨认重叠的跨部件连线。
const neighbors = computed(()=>{
  const keys = new Set<string>()
  if (pointed.value) for (const node of props.nodes) {
    if (node.key===pointed.value) node.predecessors.forEach(key=>keys.add(key))
    if (node.predecessors.includes(pointed.value)) keys.add(node.key)
  }
  return keys
})
const markerId = `process-arrow-${processKey()}`
const labelWidth = 152
const cardWidth = 170
const gap = 30
const laneHeight = 110
const lanes = computed(() => {
  const grouped = new Map<string,{title:string; area:string; nodes:ProcessNode[]}>()
  for (const node of props.nodes) {
    const key = [node.stageId,node.scope,node.relationId ?? node.cutTypeId ?? ''].join('/')
    const lane = grouped.get(key)
    if (lane) lane.nodes.push(node)
    else grouped.set(key,{title:node.stageName,area:areaLabel(node),nodes:[node]})
  }
  return [...grouped.entries()].map(([key,lane],index) => ({...lane,key,y:index*laneHeight}))
})
const positions = computed(() => new Map(lanes.value.flatMap(lane => lane.nodes.map((node,index) => [
  node.key,{ x:labelWidth+16+index*(cardWidth+gap), y:lane.y+12 },
]))))
const width = computed(() => labelWidth+36+Math.max(1,...lanes.value.map(lane => lane.nodes.length))*(cardWidth+gap))
const height = computed(() => lanes.value.length*laneHeight)
// 筛选工段后只绘制可见端点，保留提示，避免将隐藏前序理解成没有前序。
const hiddenLinks = computed(()=>props.nodes.reduce((total,node)=>
  total+node.predecessors.filter(key=>!positions.value.has(key)).length,0))
const wires = computed(() => props.nodes.flatMap(node => node.predecessors.flatMap(predecessor => {
  const from = positions.value.get(predecessor)
  const to = positions.value.get(node.key)
  if (!from || !to) return []
  const x = from.x+cardWidth
  const y = from.y+34
  const dx = to.x-7
  const dy = to.y+34
  // 隔道或折返的连线走卡片外沿，直接标明数量依赖。
  const path = dx > x && dx-x < gap && dy === y
    ? `M ${x} ${y} H ${dx}`
    : `M ${x} ${y} H ${x+9} V ${from.y+84} H ${dx-4} V ${dy} H ${dx}`
  return [{key:`${predecessor}:${node.key}`,path,from:predecessor,to:node.key}]
})))
watch(() => props.editable, editable=>{
  if (!editable) { linking.value=false; linkStart.value=''; dragging.value='' }
})
watch(() => props.nodes, nodes => {
  if (pointed.value && !nodes.some(node=>node.key===pointed.value)) pointed.value=''
  if (linkStart.value && !nodes.some(node => node.key === linkStart.value)) linkStart.value = ''
})
function clickNode(node: ProcessNode) {
  if (!linking.value) { emit('edit',node); return }
  if (!linkStart.value || linkStart.value === node.key) { linkStart.value = node.key; return }
  emit('link',linkStart.value,node.key)
  linkStart.value = ''
}
function startDrag(event: DragEvent,key: string) {
  if (!props.editable || linking.value) { event.preventDefault(); return }
  dragging.value = key
  event.dataTransfer?.setData('text/plain',key)
  if (event.dataTransfer) event.dataTransfer.effectAllowed = 'move'
}
function drop(key: string) {
  if (dragging.value && props.editable) emit('move',dragging.value,key)
  dragging.value = ''
}
</script>

<template>
  <div class="canvas">
    <div v-if="editable" class="canvas-toolbar">
      <a-button size="small" :type="linking ? 'primary' : 'default'" @click="linking=!linking; linkStart=''">{{ linking ? '退出连线' : '连接前序' }}</a-button>
      <span>{{ linking ? (linkStart ? '选择后一道工序' : '选择前一道工序') : '拖动卡片调整同一路线内的顺序，点击卡片配置工序' }}</span>
    </div>
    <span v-if="hiddenLinks" class="hidden-links">有 {{ hiddenLinks }} 条前序连线跨工段，切换到全部工段可查看。</span>
    <a-empty v-if="!nodes.length" description="当前范围没有工序" />
    <div v-else class="canvas-scroll">
      <div class="diagram" :style="{minWidth:width+'px',height:height+'px'}">
        <div v-for="lane in lanes" :key="lane.key" class="lane" :style="{top:lane.y+'px',height:laneHeight+'px'}">
          <div class="lane-label"><strong>{{ lane.title }}</strong><span>{{ lane.area }}</span></div>
        </div>
        <svg class="wires" :width="width" :height="height" aria-hidden="true">
          <defs><marker :id="markerId" markerWidth="7" markerHeight="7" refX="6" refY="3.5" orient="auto"><path d="M 0 0 L 7 3.5 L 0 7 Z" fill="currentColor" /></marker></defs>
          <path v-for="wire in wires" :key="wire.key" :d="wire.path" :opacity="!pointed || pointed===wire.from || pointed===wire.to ? 1 : 0.15" fill="none" stroke="currentColor" stroke-width="1.6" :marker-end="`url(#${markerId})`" />
        </svg>
        <div v-for="node in nodes" :key="node.key" class="process-card" :class="{highlight:selected.includes(node.key)||linkStart===node.key,neighbor:neighbors.has(node.key)}" @mouseenter="pointed=node.key" @mouseleave="pointed=''" @focusin="pointed=node.key" @focusout="pointed=''" :style="{left:positions.get(node.key)?.x+'px',top:positions.get(node.key)?.y+'px',width:cardWidth+'px'}" :draggable="editable && !linking" @dragstart="startDrag($event,node.key)" @dragend="dragging=''" @dragover.prevent @drop.prevent="drop(node.key)">
          <a-checkbox v-if="editable && !linking" class="card-checkbox" :aria-label="`勾选${node.operationName}`" :checked="selected.includes(node.key)" @change="emit('select',node.key,$event.target.checked)" />
          <button type="button" class="card-main" @click="clickNode(node)">
            <strong :title="node.operationName">{{ order.get(node.key) }}. {{ node.operationName }}</strong>
            <span>{{ node.execution==='hanger' ? '吊挂' : '线下' }} · {{ node.standardMinutes!=null ? node.standardMinutes+' 分钟' : '待填工时' }}</span>
            <span v-if="node.quantityBasis">{{ node.quantityBasis==='received' ? '后道收货点数' : '检验合格数' }}</span>
          </button>
        </div>
      </div>
    </div>
  </div>
</template>
<style scoped>
.canvas{min-height:0;flex:1;display:flex;flex-direction:column}
.canvas-toolbar{flex:none;display:flex;gap:10px;align-items:center;padding:8px 0;font-size:13px;color:var(--ant-color-text-secondary,#53637a)}
.canvas-scroll{overflow:auto;flex:1;min-height:0;border:1px solid var(--ant-color-border-secondary,#e1e7ef);border-radius:6px}
.diagram{position:relative}
.lane{position:absolute;left:0;right:0;background:var(--ant-color-fill-quaternary,#f6f8fb);border-bottom:1px solid var(--ant-color-border-secondary,#e1e7ef)}
.lane:nth-child(even){background:var(--ant-color-bg-container,#fff)}
.hidden-links{font-size:12px;color:#865309;padding-bottom:6px}
.lane-label{position:sticky;left:0;z-index:2;background:inherit;width:152px;padding:17px 12px;display:grid;gap:4px;align-content:start;font-size:14px;box-sizing:border-box;height:100%;border-right:1px solid var(--ant-color-border-secondary,#e1e7ef);overflow-wrap:anywhere}
.lane-label span,.card-main span{font-size:12px;color:var(--ant-color-text-secondary,#53637a)}
.wires{position:absolute;inset:0;color:var(--ant-color-primary,#2462d9);pointer-events:none}
.process-card{position:absolute;display:flex;align-items:flex-start;min-height:66px;box-sizing:border-box;background:var(--ant-color-bg-container,#fff);border:1px solid var(--ant-color-border,#ced8e6);border-radius:7px;padding:8px;gap:5px}
.process-card.neighbor{background:var(--ant-color-primary-bg,#edf3ff)}
.process-card.highlight,.process-card:hover{border-color:var(--ant-color-primary,#2462d9)}
.card-main{flex:1;min-width:0;border:0;background:transparent;color:inherit;text-align:left;display:grid;gap:4px;cursor:pointer;padding:0}
.card-main strong{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
</style>
