<!--
文件版本：1.0.0
文件用途：在生产计划调度台查看和选择物料需求计划。
功能目的：从同订单和本次投产的现行需求中选用一张，供调度统一查看。
设计思路：查询和选择共用物料需求计划接口、权限范围及修订校验，不复制用料明细。
实现方法：查询和选择共用物料需求计划接口、权限范围及修订校验，不复制用料明细。
关键约束：仅处理组件收到的参数及事件，业务保存和权限校验由调用方与服务端共同负责。
依赖与引用：frontend/src/views/MaterialDemandPlanManage.vue；Docs/功能任务/ZY-ERP-20261207-生产计划.md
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
文件用途：在生产计划调度台查看和选择物料需求计划。
文件版本：1.0.0
功能目的：从同订单和本次投产的现行需求中选用一张，供调度统一查看。
设计与实现：查询和选择共用物料需求计划接口、权限范围及修订校验，不复制用料明细。
依赖：frontend/src/views/MaterialDemandPlanManage.vue；Docs/功能任务/ZY-ERP-20261207-生产计划.md
初始及最近修改：2026-12-09；人员待确认；Codex 辅助；验证见任务记录。
-->
<script setup lang="ts">
import { computed, onActivated, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { message } from 'ant-design-vue'
import api from '../api'
import { can } from '../utils/perms'

type Demand = {id:string;planNo:string;outputPlanId?:string;status:string;calculationStatus:string;reverseApprovalPending?:boolean}
type Choices = {revision:number;selected:Demand|null;choices:Demand[]}
type ChoicesResponse = {code:number;msg?:string;data:Choices}

const props=defineProps<{planId:string;orderId:string;cancelled:boolean}>()
const emit=defineEmits<{'revision-change':[number]}>()
const data=ref<Choices>()
const opened=ref(false), busy=ref(false), loading=ref(false), loadError=ref(false), selectedId=ref<string|undefined>()
const endpoint=computed(()=>`/order/material-demand-plans/for-production/${props.planId}`)
const editable=computed(()=>!props.cancelled && can('production:plan:edit'))
const statuses:Record<string,string>={draft:'草稿',submitted:'审批中',approved:'已审核',cancelled:'已取消'}
let requestId=0

async function load() {
  const request=++requestId
  loadError.value=false
  loading.value=true
  try {
    const result=await api.get<unknown,ChoicesResponse>(endpoint.value)
    if(result.code!==200) throw Error(result.msg)
    if(request===requestId) data.value=result.data
  } catch {
    if(request===requestId) loadError.value=true
  } finally {
    if(request===requestId) loading.value=false
  }
}

watch(()=>props.planId,()=>{
  data.value=undefined
  opened.value=false
  void load()
},{immediate:true})
// 回到调度标签时复核需求单状态。正在选择时保留用户的勾选。
onActivated(()=>{if(data.value && !opened.value) void load()})

async function choose() {
  opened.value=true
  await load()
  if(opened.value) selectedId.value=data.value?.selected?.id
}

async function save(demandId:string|null) {
  if(!data.value || busy.value) return
  const url=endpoint.value
  busy.value=true
  try {
    const result=await api.put<unknown,ChoicesResponse>(url+'/selection',{productionRevision:data.value.revision,demandId})
    if(result.code!==200) throw Error(result.msg)
    if(url!==endpoint.value) return
    data.value=result.data
    emit('revision-change',result.data.revision)
    opened.value=false
    message.success(demandId?'已选用物料需求计划':'已解除需求计划关联')
  } catch(error:any) {
    message.error(error?.response?.data?.msg || error.message || '保存需求计划关联失败')
  } finally {
    busy.value=false
  }
}
</script>

<template>
  <div class="work-link">
    <div class="work-link-heading">
      <strong>物料需求计划</strong>
      <a-button v-if="editable" size="small" :disabled="busy" @click="choose">{{ data?.selected ? '更换' : '选择' }}</a-button>
    </div>
    <div v-if="loading && !data">读取需求计划…</div>
    <div v-else-if="loadError"><a-button type="link" size="small" @click="load">读取失败，重试</a-button></div>
    <div v-else-if="data?.selected" class="work-link-row">
      <div>
        <RouterLink :to="{name:'MaterialDemandPlanManage',query:{planId:data.selected.id}}">{{ data.selected.planNo }}</RouterLink>
        <span>{{ data.selected.outputPlanId?'投产口径':'订单口径' }} · {{ statuses[data.selected.status] }}<template v-if="data.selected.reverseApprovalPending"> · 反审核审批中</template><template v-else-if="data.selected.status!=='approved' || data.selected.calculationStatus!=='ready'"> · 当前不可新选用，请核对状态</template></span>
      </div>
    </div>
    <span v-else>待选择</span>
    <a-modal v-model:open="opened" title="选择物料需求计划" :mask-closable="false" :confirm-loading="busy"
      ok-text="选用" cancel-text="取消"
      :ok-button-props="{disabled:loading || loadError || !selectedId || data?.selected?.id===selectedId}" @ok="selectedId && save(selectedId)">
      <a-spin :spinning="loading">
        <a-alert v-if="loadError" type="error" show-icon message="读取需求计划失败"><template #action><a-button size="small" @click="load">重试</a-button></template></a-alert>
        <a-radio-group v-else-if="data?.choices.length" v-model:value="selectedId" class="demand-choices">
          <a-radio v-for="row in data.choices" :key="row.id" :value="row.id" :disabled="row.status!=='approved' || row.calculationStatus!=='ready' || row.reverseApprovalPending">
            {{ row.planNo }} · {{ row.outputPlanId?'投产口径':'订单口径' }} · {{ statuses[row.status] }}
            <span v-if="row.reverseApprovalPending"> · 反审核审批中</span>
            <span v-if="row.calculationStatus!=='ready' && row.status!=='cancelled'"> · 待算料</span>
          </a-radio>
        </a-radio-group>
        <a-empty v-else description="暂无已审核且算料完成的物料需求计划" />
        <a-space class="demand-actions" wrap>
          <RouterLink v-if="can('order:material-demand-plan:add')"
            :to="{name:'MaterialDemandPlanManage',query:{openOutput:planId,sourceOrderId:orderId}}"
            @click="opened=false">到物料需求计划新增</RouterLink>
          <a-button v-if="data?.selected" size="small" :loading="busy" @click="save(null)">解除关联</a-button>
        </a-space>
      </a-spin>
    </a-modal>
  </div>
</template>

<style scoped>
.work-link{display:flex;flex-direction:column;gap:8px;padding:12px;border:1px solid #dbe5f1;border-radius:8px}
.work-link-heading{display:flex;justify-content:space-between;align-items:center;gap:10px}
.work-link-row span{display:block;color:#62748c;font-size:12px}
.demand-choices{display:grid;gap:12px}
.demand-actions{margin-top:14px}
</style>
