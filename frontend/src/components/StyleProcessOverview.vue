<!--
文件版本：1.0.0
文件用途：款式工艺方案整款总览。
功能目的：同屏核对不同裁剪类型的部件、裁片和工序，可直接定位编排。
设计思路：横排只表达工序顺序，箭头仅代表已设置的直接前序，跨部件前序在展开明细中核对。
实现方法：共用方案节点和全款序号，展开状态仅保存在当前页面。
关键约束：仅处理组件收到的参数及事件，业务保存和权限校验由调用方与服务端共同负责。
依赖与引用：frontend/src/utils/styleProcessRoutes.ts、frontend/src/views/StyleProcessPlanManage.vue、Ant Design Vue。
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
文件用途：款式工艺方案整款总览。
功能目的：同屏核对不同裁剪类型的部件、裁片和工序，可直接定位编排。
设计思路：横排只表达工序顺序，箭头仅代表已设置的直接前序，跨部件前序在展开明细中核对。
实现方法：共用方案节点和全款序号，展开状态仅保存在当前页面。
依赖与引用：frontend/src/utils/styleProcessRoutes.ts、frontend/src/views/StyleProcessPlanManage.vue、Ant Design Vue。
最近修改：2026-12-15，Codex 辅助。测试见款式工艺方案任务记录。
-->
<script setup lang="ts">
import { ref } from 'vue'
import { ArrowRightOutlined, DownOutlined, RightOutlined } from '@ant-design/icons-vue'
import type { ProcessGroup } from '../utils/styleProcessRoutes'
import type { ProcessNode } from '../utils/styleProcessGraph'

const props = defineProps<{
  groups:ProcessGroup[]; order:Map<string,number>; editable:boolean; predecessorName:(key:string)=>string
}>()
defineEmits<{ locate:[key:string]; edit:[node:ProcessNode] }>()
// 所有类型初始展开。部件明细允许同时展开，方便对照面布与里布。
const openGroups = ref(props.groups.map(group=>group.key))
const expanded = ref(new Set<string>())
function toggle(key:string) {
  if (expanded.value.has(key)) expanded.value.delete(key)
  else expanded.value.add(key)
}
const columns = [
  {key:'order',title:'顺序',width:64},{key:'operationName',dataIndex:'operationName',title:'工序'},
  {key:'stageName',dataIndex:'stageName',title:'工段',width:90},{key:'predecessors',title:'前序工序'},
  {key:'minutes',title:'工时（分钟）',width:120},{key:'execution',title:'执行',width:84},
]
</script>
<template>
  <div class="overview">
    <a-collapse v-model:active-key="openGroups" :bordered="false">
      <a-collapse-panel v-for="group in groups" :key="group.key">
        <template #header><strong>{{ group.title }}</strong>
          <span class="count"><template v-if="group.routes.some(r=>r.area)">{{ group.routes.length-1 }} 个部件 · </template>{{ group.count }} 道工序</span>
        </template>
        <section v-for="route in group.routes" :key="route.key" class="route">
          <div class="summary">
            <a-button type="text" class="part" :aria-expanded="expanded.has(route.key)" @click="toggle(route.key)">
              <DownOutlined v-if="expanded.has(route.key)" /><RightOutlined v-else />
              <strong>{{ route.title }}</strong><span class="count"><template v-if="route.area?.pieces">{{ route.area.pieces.length }} 种裁片 · </template>{{ route.nodes.length }} 道</span>
            </a-button>
            <div class="operations">
              <span v-for="(node,i) in route.nodes" :key="node.key" class="step">
                <ArrowRightOutlined v-if="i && node.predecessors.includes(route.nodes[i-1]!.key)" aria-label="直接前序" />
                <a-button size="small" @click="$emit('edit',node)"><span class="number">{{ order.get(node.key) }}</span>{{ node.operationName }}</a-button>
              </span>
              <span v-if="!route.nodes.length" class="muted">暂无工序</span>
            </div>
            <a-space :size="6">
              <a-button size="small" type="link" @click="toggle(route.key)">{{ expanded.has(route.key) ? '收起' : '展开' }}</a-button>
              <a-button size="small" @click="$emit('locate',route.key)">{{ editable ? '去编排' : '查看路线' }}</a-button>
            </a-space>
          </div>
          <div v-if="expanded.has(route.key)" class="details">
            <div v-if="route.area" class="pieces">
              <span>单件裁片</span>
              <a-tag v-for="piece in route.area.pieces" :key="piece.id">{{ piece.name }} × {{ piece.quantity }}</a-tag>
              <span v-if="!route.area.pieces?.length">{{ route.area.pieces ? '暂无裁片' : '该版本未记录裁片明细' }}</span>
            </div>
            <a-table v-if="route.nodes.length" size="small" row-key="key" :columns="columns" :data-source="route.nodes" :pagination="false" :scroll="{x:680}">
              <template #bodyCell="{column,record}">
                <template v-if="column.key==='order'">{{ order.get(record.key) }}</template>
                <template v-else-if="column.key==='predecessors'">{{ record.predecessors.map(predecessorName).join('、') || '—' }}</template>
                <template v-else-if="column.key==='minutes'">{{ record.standardMinutes ?? '待填' }}</template>
                <template v-else-if="column.key==='execution'">{{ record.execution==='hanger'?'吊挂':'线下' }}</template>
              </template>
            </a-table>
            <span v-else class="muted">{{ route.area ? '该部件可不设工序' : '此范围未配置工序' }}</span>
          </div>
        </section>
      </a-collapse-panel>
    </a-collapse>
  </div>
</template>
<style scoped>
.overview{flex:1;min-height:0;overflow:auto;margin-block:10px;padding-inline:16px;font-size:13px}
.overview :deep(.ant-collapse-content-box){padding:0!important;background:#fff}
/* 组内滚动时保留裁剪类型，越过组尾由下一组标题接替。 */
.overview :deep(.ant-collapse-header){position:sticky!important;top:0;z-index:3;align-items:center;padding:9px 12px!important;background:#f1f5fc}
.overview :deep(.ant-collapse-item){overflow:visible;border-color:#dfe7f4}
.route+.route{border-top:1px solid #e8eef7}
.summary{display:grid;grid-template-columns:204px minmax(0,1fr) auto;align-items:center;gap:12px;padding:9px 12px}
.part{display:flex;align-items:center;gap:6px;text-align:left;white-space:normal;height:auto;padding:4px}
.part strong{overflow-wrap:anywhere}
.count,.muted{color:#60728a;font-size:12px}
.count{margin-left:8px;white-space:nowrap}
.operations,.pieces{display:flex;align-items:center;flex-wrap:wrap;gap:6px;color:#637998}
.step{display:inline-flex;align-items:center;gap:6px;max-width:100%;min-width:0}
.operations button{min-width:0;max-width:100%;height:auto;white-space:normal;overflow-wrap:anywhere}
.number{color:#426dc2;margin-right:6px}
.details{padding:0 18px 10px 42px}
.pieces{margin-bottom:8px}
@media(max-width:900px){.summary{grid-template-columns:minmax(0,1fr) auto;gap:6px}.operations{grid-row:2;grid-column:1/-1}.details{padding-inline:10px}}
</style>
