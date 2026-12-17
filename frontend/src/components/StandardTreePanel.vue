<!--
文件版本：1.0.0
文件用途：提供组织、分类等层级数据的公共筛选面板。
功能目的：让用户快速查找节点、看清当前范围，并方便地展开、收起或返回全部范围。
设计思路：搜索仅定位树节点，选中节点才通知业务筛选；数据和权限由调用方提供。
实现方法：保留匹配节点及其祖先，搜索时临时展开结果；退出搜索后恢复原展开状态。
关键约束：不请求接口、不决定权限或节点数据含义；空节点说明由业务方提供。
依赖与引用：Docs/规范/前端规范.md；frontend/src/views/SystemTemplate.vue；frontend/src/components/StandardPicker.vue；frontend/src/utils/treePanel.ts
初始开发人员：JY
初始开发时间：2026-12-09
当前责任人：JY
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
文件用途：提供组织、分类等层级数据的公共筛选面板。
文件版本：1.0.0
功能目的：让用户快速查找节点、看清当前范围，并方便地展开、收起或返回全部范围。
设计思路：搜索仅定位树节点，选中节点才通知业务筛选；数据和权限由调用方提供。
实现方法：保留匹配节点及其祖先，搜索时临时展开结果；退出搜索后恢复原展开状态。
关键约束：不请求接口、不决定权限或节点数据含义；空节点说明由业务方提供。
依赖与引用：Docs/规范/前端规范.md；frontend/src/views/SystemTemplate.vue；frontend/src/components/StandardPicker.vue；frontend/src/utils/treePanel.ts
初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
修改标记：ZY-ERP-20261209-功能模板键盘交互；使树的方向键焦点与选中范围相互独立
最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建及组件检查通过，浏览器目视待验收
-->
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ApartmentOutlined, DownOutlined, SearchOutlined, UpOutlined } from '@ant-design/icons-vue'
import { filterTreeNodes, flattenTreeNodes, normalizeTreeNodes, type RawTreeNode } from '../utils/treePanel'

const props = withDefaults(defineProps<{
  title: string
  nodes: RawTreeNode[]
  selectedKey?: string | null
  keyField?: string
  titleField?: string
  childrenField?: string
  description?: string
  emptyDescription?: string
  allLabel?: string
  loading?: boolean
  error?: string
  resetKey?: string | number
}>(), { selectedKey: null, keyField: 'key', titleField: 'title', childrenField: 'children', description: '', emptyDescription: '暂无可显示的节点', allLabel: '全部', loading: false, error: '' })
const emit = defineEmits<{ select: [key: string | null]; retry: [] }>()
const keyword = ref('')
const expanded = ref<string[]>([])
const searchExpanded = ref<string[]>([])
// 当前键盘定位节点与业务选中节点独立；空字符串表示尚未定位。
const activeTreeKey = ref('')
let initialized = false

// 显示树保留原始节点供业务插槽使用；不修改调用方数据。
const fullTree = computed(() => normalizeTreeNodes(props.nodes,{key:props.keyField,title:props.titleField,children:props.childrenField}))
const query = computed(() => keyword.value.trim().toLocaleLowerCase())
// 匹配父节点时保留其下级；匹配下级时保留通往该节点的祖先路径。
const visibleTree = computed(() => filterTreeNodes(fullTree.value,query.value))
const allNodes = computed(() => flattenTreeNodes(fullTree.value))
const allBranches = computed(() => allNodes.value.filter(node=>node.children?.length).map(node=>node.key))
const visibleBranches = computed(() => flattenTreeNodes(visibleTree.value).filter(node=>node.children?.length).map(node=>node.key))
const currentExpanded = computed(() => query.value ? searchExpanded.value : expanded.value)
// 键盘导航只包含展开状态下实际可见的节点；折叠分支内的选择仍保留业务范围。
const navigableNodes = computed(() => {
  const open=new Set(currentExpanded.value)
  const walk=(nodes:typeof visibleTree.value):typeof visibleTree.value=>nodes.flatMap(node=>[node,...(open.has(node.key) ? walk(node.children || []) : [])])
  return walk(visibleTree.value)
})
const allVisibleExpanded = computed(() => visibleBranches.value.length>0 && visibleBranches.value.every(key=>currentExpanded.value.includes(key)))
const selectedNode = computed(() => allNodes.value.find(node=>node.key===props.selectedKey))
const selectedHidden = computed(() => Boolean(query.value && props.selectedKey && !flattenTreeNodes(visibleTree.value).some(node=>node.key===props.selectedKey)))

// 异步加载的首批节点默认展开；后续刷新保留仍有效的用户展开状态。
watch(allBranches, keys => {
  if (!initialized && keys.length) { expanded.value=[...keys]; initialized=true; return }
  const allowed=new Set(keys); expanded.value=expanded.value.filter(key=>allowed.has(key))
}, { immediate:true })
watch([query,visibleBranches], ([value,keys]) => { if(value) searchExpanded.value=[...keys] }, { immediate:true })
// 筛选或节点数据变化后，失效的键盘焦点不继续指向不可见节点。
watch(navigableNodes, nodes => { if(activeTreeKey.value && !nodes.some(node=>node.key===activeTreeKey.value)) activeTreeKey.value=nodes[0]?.key || '' })
// 页面整体重置时还原树搜索和展开状态；点击“全部”只改变选择，不触发此重置。
watch(() => props.resetKey, () => { keyword.value=''; expanded.value=[...allBranches.value]; searchExpanded.value=[] })
function onExpand(keys: (string | number)[]) { if(query.value) searchExpanded.value=keys.map(String); else expanded.value=keys.map(String) }
function toggleExpand() {
  const next=allVisibleExpanded.value ? [] : [...visibleBranches.value]
  if(query.value) searchExpanded.value=next; else expanded.value=next
}
function selectNode(keys: (string | number)[]) { emit('select',keys.length ? String(keys[0]) : null) }
// 聚焦树时从当前范围开始；库的活动键需显式受控，方向键才会更新定位。
function focusTree() {
  const nodes=navigableNodes.value
  activeTreeKey.value=nodes.find(node=>node.key===props.selectedKey)?.key || nodes[0]?.key || ''
}
function activateTreeKey(key:string | number | null) { activeTreeKey.value=key == null ? '' : String(key) }
// 空格由树组件处理选择，阻止浏览器同时把页面向下滚动。
function onTreeKeydown(event:KeyboardEvent) { if(event.key===' ' || event.keyCode===32) event.preventDefault() }
</script>

<template>
  <section class="standard-tree-panel" :aria-label="title" :aria-busy="loading">
    <div class="tree-panel-header">
      <div class="tree-heading"><span class="tree-heading-icon"><ApartmentOutlined /></span><div><strong>{{ title }}</strong><p v-if="description">{{ description }}</p></div></div>
      <a-input v-model:value="keyword" size="small" allow-clear :aria-label="`搜索${title}`" :placeholder="`搜索${title}`"><template #prefix><SearchOutlined /></template></a-input>
    </div>
    <div class="tree-panel-tools">
      <button type="button" class="tree-all" :class="{ active: !selectedKey }" :disabled="(loading || !nodes.length) && !selectedKey" :aria-pressed="!selectedKey" @click="emit('select',null)">{{ allLabel }}</button>
      <button v-if="visibleBranches.length" type="button" class="tree-expand" @click="toggleExpand"><UpOutlined v-if="allVisibleExpanded" /><DownOutlined v-else /> {{ allVisibleExpanded ? '收起' : '展开' }}</button>
    </div>
    <div v-if="error && !loading" class="tree-error" role="alert"><span>{{ error }}</span><button type="button" @click="emit('retry')">重试</button></div>
    <div v-if="selectedHidden" class="tree-selection-note">当前范围：{{ selectedNode?.title || '已选节点' }}，不在搜索结果中</div>
    <div class="tree-panel-content">
      <div v-if="loading && !nodes.length" class="tree-empty"><a-spin size="small" /><strong>正在加载</strong></div>
      <!-- 禁用节点过渡，避免快速使用左右键时受动画状态阻塞。 -->
      <a-tree v-else-if="visibleTree.length" :tree-data="visibleTree" :active-key="activeTreeKey" :expanded-keys="currentExpanded" :selected-keys="selectedKey ? [selectedKey] : []" :motion="null" block-node @focus="focusTree" @keydown="onTreeKeydown" @active-change="activateTreeKey" @expand="onExpand" @select="selectNode">
        <template #title="node"><span class="tree-node-label"><span class="tree-node-name" :title="node.title">{{ node.title }}</span><slot name="meta" :node="node.original" /></span></template>
      </a-tree>
      <div v-else-if="!error || nodes.length" class="tree-empty"><SearchOutlined v-if="query" /><ApartmentOutlined v-else /><strong>{{ query ? '没有找到匹配节点' : emptyDescription }}</strong><button v-if="query" type="button" @click="keyword = ''">清除搜索</button></div>
    </div>
  </section>
</template>

<style scoped>
.standard-tree-panel { display:flex; flex:1; flex-direction:column; min-height:0; min-width:0; height:100%; background:#fff; }
.tree-panel-header { padding:14px 14px 10px; border-bottom:1px solid #f0f3f8; }
.tree-heading { display:flex; align-items:flex-start; gap:9px; margin-bottom:12px; }.tree-heading-icon { display:grid; place-items:center; flex:none; width:30px; height:30px; border-radius:9px; background:#edf4ff; color:#4177d4; font-size:15px; }.tree-heading strong { display:block; color:#273b57; font-size:14px; line-height:20px; }.tree-heading p { margin:2px 0 0; color:#94a1b0; font-size:11px; line-height:1.4; }
.tree-panel-header :deep(.ant-input-affix-wrapper) { border-radius:7px; background:#f9fbfe; }.tree-panel-header :deep(.ant-input) { background:transparent; }.tree-panel-header :deep(.anticon-search) { color:#a2afbf; }
.tree-panel-tools { display:flex; align-items:center; justify-content:space-between; gap:8px; padding:10px 12px 4px; }.tree-panel-tools button,.tree-empty button { border:0; background:transparent; cursor:pointer; }.tree-all { padding:4px 10px; border-radius:6px; color:#687b92; font-size:12px; }.tree-all.active { color:#245ec1; background:#eaf2ff; font-weight:600; }.tree-all:disabled { color:#bdc6d1; cursor:not-allowed; }.tree-expand { color:#8493a5; font-size:12px; }.tree-expand:hover,.tree-empty button:hover { color:#1e5eff; }.tree-panel-tools button:focus-visible,.tree-empty button:focus-visible { outline:2px solid #80a4ff; outline-offset:2px; }
.tree-selection-note { margin:4px 12px; padding:7px 9px; border-radius:6px; color:#6d7f96; background:#f4f7fb; font-size:11px; line-height:1.5; overflow-wrap:anywhere; }
.tree-error { display:flex; justify-content:space-between; gap:8px; margin:6px 12px; padding:8px; border-radius:6px; color:#a35b1b; background:#fff6e9; font-size:12px; }.tree-error button { flex:none; padding:0; border:0; background:transparent; color:#a35b1b; cursor:pointer; }.tree-error button:focus-visible { outline:2px solid #80a4ff; outline-offset:2px; }
.tree-panel-content { flex:1; min-height:0; overflow:auto; padding:2px 8px 12px; }.tree-panel-content :deep(.ant-tree) { color:#465a72; font-size:13px; }.tree-panel-content :deep(.ant-tree-treenode) { padding:1px 0; }.tree-panel-content :deep(.ant-tree-node-content-wrapper) { min-height:30px; padding:2px 7px; border-radius:6px; line-height:26px; }.tree-panel-content :deep(.ant-tree-node-selected) { color:#245ec1; background:#edf4ff !important; }.tree-panel-content :deep(.ant-tree-switcher) { line-height:30px; color:#9aa9b9; }
.tree-panel-content :deep(.ant-tree-focused .ant-tree-treenode-active .ant-tree-node-content-wrapper) { outline:2px solid #80a4ff; outline-offset:-2px; }
.tree-node-label { display:inline-flex; align-items:center; gap:6px; max-width:100%; min-width:0; }.tree-node-name { overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
.tree-empty { display:flex; align-items:center; flex-direction:column; gap:8px; padding:28px 10px; color:#9aa8b8; text-align:center; font-size:12px; line-height:1.5; }.tree-empty > .anticon { color:#b8c8df; font-size:22px; }.tree-empty strong { font-weight:400; }.tree-empty button { padding:2px 6px; color:#4177d4; }
</style>
