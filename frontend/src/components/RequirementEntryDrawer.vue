<!--
文件版本：1.0.0
文件用途：逐条录入普通提示、松布控制及首件确认。
功能目的：维护同款面料松布条件和生产组试做要求，应用前隔离本次编辑。
设计思路：共用侧边表单和多选器，隔离编辑副本，按请求序号丢弃过期的面料查询，防止重复关联。
实现方法：共用侧边表单和多选器，隔离编辑副本，按请求序号丢弃过期的面料查询，防止重复关联。
关键约束：仅处理组件收到的参数及事件，业务保存和权限校验由调用方与服务端共同负责。
依赖与引用：StyleRequirementController、StandardFormDrawer、StandardPicker、styleRequirements。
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
文件用途：逐条录入普通提示、松布控制及首件确认。
功能目的：维护同款面料松布条件和生产组试做要求，应用前隔离本次编辑。
设计与实现：共用侧边表单和多选器，隔离编辑副本，按请求序号丢弃过期的面料查询，防止重复关联。
依赖：StyleRequirementController、StandardFormDrawer、StandardPicker、styleRequirements。
维护责任 JY，Codex 辅助，2026-12-15。测试见款式工艺要求功能任务。
-->
<script setup lang="ts">
import { computed,ref,watch } from 'vue'
import { message } from 'ant-design-vue'
import StandardFormDrawer from './StandardFormDrawer.vue'
import StandardPicker from './StandardPicker.vue'
import RequirementFiles from './RequirementFiles.vue'
import { foundationError,foundationRequest } from '../utils/foundation'
import { controlLabel,entryProblem,fabricLabel,fabricStates,materialOwners,promptOptions,sewingInspectionTargets,trialDimensionOptions,trialGroupModes,
  type EntryEdit,type Material,type RequirementEntry,type RequirementBom,type RequirementStage } from '../utils/styleRequirements'

const props=defineProps<{edit:EntryEdit;entries:RequirementEntry[];styleId:string;stages:RequirementStage[];bomId?:string}>()
const emit=defineEmits<{close:[];apply:[entry:RequirementEntry,bomId:string|undefined,again:boolean,materials:Material[]]}>()
const row=computed(()=>props.edit.row)
// 默认两类对象均可上报。把配置写在条目中，使侧栏的自动备份和连续录入也覆盖巡检。
watch(()=>row.value.type,type=>{
  if (type==='sewing_inspection') row.value.sewingInspection ??= {targets:['operation','garment']}
},{immediate:true})
function setInspectionTargets(values:(string|number|boolean)[]) {
  const inspection=row.value.sewingInspection
  if (inspection) inspection.targets=sewingInspectionTargets.filter(option=>values.includes(option.value)).map(option=>option.value)
}

const trialScopeOptions=[{value:'whole_order',label:'整单'},...trialDimensionOptions]
// 整单沿用已保存的空维度数组，旧数据和恢复中的草稿会自动显示为选中整单。
const trialScopeValues=computed(()=>row.value.trialDimensions?.length ? row.value.trialDimensions : ['whole_order'])
function setTrialScope(values:(string|number|boolean)[]) {
  if (row.value.trialDimensions?.length && values.includes('whole_order')) {
    row.value.trialDimensions=[]
    return
  }
  // 点击细分项时自动取消整单，取消最后一个细分项时回到整单。
  row.value.trialDimensions=trialDimensionOptions.filter(option=>values.includes(option.value)).map(option=>option.value)
}
const adding=computed(()=>!props.entries.some(item=>item.key===row.value.key))
const dirty=computed(()=>JSON.stringify(row.value)!==props.edit.original || !!props.edit.bomId && props.edit.bomId!==props.bomId)
const sources=ref<RequirementBom[]>([])
const materials=ref<Material[]>([])
const loading=ref(false)
const uploadBusy=ref(false)
const loadError=ref('')
const picker=ref(false)
const fileInput=ref<HTMLInputElement>()
const root=computed(()=>'/rd/style-requirements/styles/'+props.styleId)
const options=computed(()=>sources.value.map(item=>({value:item.id,label:item.code+' · V'+item.version+' · '+item.styleCode})))
const owners=computed(()=>materialOwners(props.entries,row.value.key))
const selectedKeys=computed(()=>row.value.materials.map(item=>item.key))
const items=computed(()=>materials.value.map(item=>({
  ...item,id:item.key,orgId:'',name:item.materialName,selectedLabel:fabricLabel(item),disabled:owners.value.has(item.key),
  owner:owners.value.get(item.key) || '—',searchText:[fabricLabel(item),item.usageType].join(' '),
})).sort((a,b)=>Number(b.fabricCandidate)-Number(a.fabricCandidate)))
const columns=[{key:'name',dataIndex:'name',title:'物料名称'},{key:'spec',dataIndex:'spec',title:'规格',width:120},
  {key:'color',dataIndex:'color',title:'颜色',width:95},{key:'usageType',dataIndex:'usageType',title:'用途',width:100},
  {key:'owner',dataIndex:'owner',title:'已关联要求',width:170}]
const remaining=computed(()=>materials.value.filter(item=>item.fabricCandidate && !owners.value.has(item.key) && !selectedKeys.value.includes(item.key)))
let request=0
// 仅进入松布控制时读取同款已发布 BOM，唯一可选版本直接带出，绝不自动建明细。
async function loadSource() {
  const token=++request
  if (row.value.type!=='fabric') { loading.value=false; return }
  loading.value=true
  loadError.value=''
  try {
    const data=await foundationRequest<RequirementBom[]>('get',root.value+'/boms')
    if (token!==request) return
    sources.value=data
    if (!props.edit.bomId && data.length===1) props.edit.bomId=data[0]?.id
    if (props.edit.bomId && !data.some(item=>item.id===props.edit.bomId)) {
      loadError.value='原 BOM 版本不可用，请核对并更换来源'
      return
    }
    if (props.edit.bomId) await chooseBom(props.edit.bomId)
  } catch (error) { if (token===request) loadError.value=foundationError(error) }
  finally { if (token===request) loading.value=false }
}
watch(()=>row.value.type,()=>{void loadSource()},{immediate:true})

async function chooseBom(id:string) {
  const token=++request
  loading.value=true
  loadError.value=''
  try {
    const data=await foundationRequest<Material[]>('get',root.value+'/boms/'+id+'/materials')
    if (token!==request) return
    // 切版本不能把其他要求已选的面料静默删掉。当前行仅保留相同物料、规格和颜色。
    const missing=[...owners.value].find(([key])=>!data.some(item=>item.key===key))
    if (missing) {
      message.warning('该版本缺少「'+missing[1]+'」使用的面料，请先调整这条要求')
      if (!materials.value.length) loadError.value='其他松布要求的面料不完整，请核对 BOM'
      return
    }
    const kept=data.filter(item=>selectedKeys.value.includes(item.key))
    if (kept.length!==selectedKeys.value.length) message.warning('已取消本条在新版本中不存在的面料，请重新选择后应用')
    materials.value=data
    props.edit.bomId=id
    // 只替换有实际变化的快照，避免打开后未编辑就生成一份异常备份。
    if (kept.length!==selectedKeys.value.length || props.edit.bomId!==props.bomId) row.value.materials=kept
  } catch (error) { if (token===request) loadError.value=foundationError(error) }
  finally { if (token===request) loading.value=false }
}
function selectMaterials(keys:string[]) {
  row.value.materials=materials.value.filter(item=>keys.includes(item.key) && !owners.value.has(item.key))
}

// 附件只保存私有引用，上传失败的小项可单独重试，未应用的修改由抽屉关闭保护处理。
async function upload(input:HTMLInputElement) {
  const files=Array.from(input.files || [])
  input.value=''
  if (files.length+row.value.attachments.length>10) {message.warning('每条要求最多 10 个附件');return}
  uploadBusy.value=true
  try {
    for (const file of files) {
      if (!/\.(png|jpe?g|pdf)$/i.test(file.name) || !file.size || file.size>10*1024*1024) {
        message.warning('请选择 10 MB 以内的 JPG、PNG 或 PDF 文件')
        continue
      }
      const form=new FormData()
      form.append('file',file)
      const uploaded=await foundationRequest<{ossId:string;fileName:string}>('post',root.value+'/attachments',form)
      row.value.attachments.push({ossId:uploaded.ossId,fileName:uploaded.fileName,styleId:props.styleId})
    }
  } catch (error) { message.error(foundationError(error)) }
  finally { uploadBusy.value=false }
}
function submit(again:boolean) {
  const current=row.value
  if (loading.value || uploadBusy.value) return
  const control=current.type==='fabric'
  if (control && (loadError.value || !props.edit.bomId)) { message.warning(loadError.value || '请选择面料来源 BOM');return }
  const problem=entryProblem(current,props.entries)
  if (problem) { message.warning(problem);return }
  if (control && selectedKeys.value.some(key=>!materials.value.some(item=>item.key===key))) {
    message.warning('面料来源已变化，请重新核对');return
  }
  const stage=props.stages.find(item=>item.id===current.stageId)
  if (current.stageId && !stage) { message.warning('原工段已不可用，请重新选择');return }
  // 切换到普通提示时不提交隐藏的松布参数。放弃抽屉则保留整张单原值。
  const firstPiece=current.type==='first_piece'
  const isInspection=current.type==='sewing_inspection'
  emit('apply',{...current,title:current.title.trim(),stageName:stage?.name || '',materials:control?materials.value.filter(item=>selectedKeys.value.includes(item.key)):[],
    trialQuantity:firstPiece?current.trialQuantity:undefined,
    trialDimensions:firstPiece?current.trialDimensions ?? []:undefined,
    trialGroupMode:firstPiece?current.trialGroupMode ?? 'per_group':undefined,
    sewingInspection:isInspection?current.sewingInspection:undefined,prompt:firstPiece || isInspection?'view':current.prompt,
    state:control?current.state || 'pending':undefined,hours:control && current.state==='required'?current.hours:undefined},
    props.edit.bomId,again,materials.value)
}
</script>
<template>
  <StandardFormDrawer open :title="adding?'添加要求':'编辑要求'" description="应用到明细后，请在单据底部保存草稿。"
    width="min(640px,100vw)" :loading="uploadBusy" :dirty="dirty" :show-continue="adding" keyboard-entry
    submit-text="应用到明细" continue-text="应用并新增" @update:open="emit('close')" @submit="submit">
    <a-form layout="vertical" class="entry-fields" :disabled="uploadBusy">
      <a-alert v-if="edit.continued" class="wide" type="info" message="已带入上一条内容，请修改后应用。松布控制需重新选择面料。" />
      <a-form-item class="wide" label="要求名称" required>
        <a-input v-model:value="row.title" :maxlength="120" placeholder="如领口缝制要求、面布松布要求" />
      </a-form-item>
      <a-form-item label="要求类型" required>
        <a-radio-group v-model:value="row.type" button-style="solid">
          <a-radio-button value="hint">普通提示</a-radio-button><a-radio-button value="fabric">松布控制</a-radio-button>
          <a-radio-button value="first_piece">首件确认</a-radio-button>
          <a-radio-button value="sewing_inspection">缝制巡检</a-radio-button>
        </a-radio-group>
      </a-form-item>
      <a-form-item label="所属工段">
        <a-select :value="row.stageId || undefined" allow-clear show-search option-filter-prop="label" placeholder="通用要求"
          :options="stages.map(item=>({value:item.id,label:item.name}))" @change="id=>row.stageId=String(id || '')" />
      </a-form-item>
      <template v-if="row.type==='fabric'">
        <a-form-item class="wide" label="面料来源 BOM" required>
          <a-select :value="edit.bomId" :options="options" :loading="loading" show-search option-filter-prop="label"
            placeholder="选择本款已发布的 BOM" @change="id=>chooseBom(String(id))" />
          <small v-if="!loading && loadError" class="warn">{{ loadError }} <a @click="loadSource">重新加载</a></small>
          <small v-else-if="!loading && !sources.length" class="warn">暂无可选的已发布 BOM，请先核对本款 BOM 及访问权限。</small>
          <small v-else>同一要求版本的松布控制共用一个 BOM，切换后将核对全部已选面料。</small>
        </a-form-item>
        <a-form-item class="wide" label="适用面料" required>
          <div class="target-list">
            <a-tag v-for="item in row.materials" :key="item.key" closable @close.prevent="selectMaterials(selectedKeys.filter(key=>key!==item.key))">{{ fabricLabel(item) }}</a-tag>
            <a-button size="small" :disabled="loading || !!loadError || !materials.length" @click="picker=true">选择面料</a-button>
            <a-button v-if="remaining.length" type="link" size="small" @click="row.materials.push(...remaining)">加入其余面料（{{ remaining.length }}）</a-button>
          </div>
          <small v-if="edit.bomId && !loading && !loadError && !materials.length" class="warn">所选 BOM 没有本款可用的物料，请核对用料。</small>
          <small v-else>静置要求相同的面料可以合并选择。系统按物料、规格和颜色分别核对。</small>
        </a-form-item>
        <a-form-item label="是否松布" required>
          <a-select :value="row.state || 'pending'" :options="fabricStates" @change="state=>{row.state=state as RequirementEntry['state'];if(state!=='required')row.hours=undefined}" />
        </a-form-item>
        <a-form-item v-if="row.state==='required'" label="静置时长" required>
          <a-input-number :value="row.hours ?? undefined" string-mode addon-after="小时" style="width:100%" placeholder="审核前必填"
            @update:value="value=>row.hours=value ?? undefined" />
        </a-form-item>
        <div v-if="row.state==='required'" class="wide duration">{{ controlLabel(row) }} · 从该卷松布作业完成确认时开始计算，不计入人员工时。</div>
      </template>
      <template v-if="row.type==='first_piece'">
        <a-form-item class="wide" label="生产组确认方式">
          <a-radio-group :value="row.trialGroupMode ?? 'per_group'" :options="trialGroupModes"
            @update:value="value=>row.trialGroupMode=value" />
          <small v-if="row.trialGroupMode==='shared'">下发任务时指定一个实际生产组试做，采用同一工艺方案版本的组可共用该范围的确认结果。</small>
        </a-form-item>
        <a-form-item class="wide" label="首件确认范围">
          <a-checkbox-group :value="trialScopeValues" :options="trialScopeOptions"
            @update:value="setTrialScope" />
          <small v-if="row.trialDimensions?.length">按任务实际承接的组合分别试做。选择整单可清除细分。</small>
          <small v-else-if="row.trialGroupMode==='shared'">同一订单的本款，由代表组对相同工艺版本试做确认一次。</small>
          <small v-else>同一订单的本款，每个生产组各试做确认一次。</small>
        </a-form-item>
        <a-form-item class="wide" :label="row.trialDimensions?.length?'每个组合试做件数':row.trialGroupMode==='shared'?'代表组试做件数':'每组试做件数'" required>
          <a-input-number v-model:value="row.trialQuantity" addon-after="件" placeholder="填写试做件数" />
          <small>试做件走完适用的缝制工序后确认。</small>
        </a-form-item>
      </template>
      <template v-if="row.type==='sewing_inspection' && row.sewingInspection">
        <a-form-item class="wide" label="每日最低巡检次数" required>
          <a-input-number v-model:value="row.sewingInspection.minDaily" addon-after="次" placeholder="填写最低次数" />
          <small>一次检查多件仍计一次。生产任务接入后，按生产日统计已提交的记录，未达次数时提醒。</small>
        </a-form-item>
        <a-form-item class="wide" label="可巡检对象" required>
          <a-checkbox-group :value="row.sewingInspection.targets" :options="sewingInspectionTargets" @update:value="setInspectionTargets" />
          <small>工序在制品包含线上和线下缝制。实际工序和操作人员由现场上报时确定。</small>
        </a-form-item>
      </template>
      <a-form-item class="wide" :label="row.type==='sewing_inspection'?'巡检要求':row.type==='first_piece'?'试做要求':'操作要点'"><a-textarea v-model:value="row.message" :maxlength="2000" :auto-size="{minRows:3,maxRows:7}" :placeholder="row.type==='sewing_inspection'?'填写需要重点检查的工序、部位或问题':row.type==='first_piece'?'填写试做时要验证的工艺和工序衔接':'说明员工做这道工序时应怎样操作'" /></a-form-item>
      <a-form-item class="wide" :label="row.type==='sewing_inspection'?'巡检判定标准':row.type==='first_piece'?'检验与放量要求':'质量标准'"><a-textarea v-model:value="row.quality" :maxlength="1000" :auto-size="{minRows:2,maxRows:5}" placeholder="怎样才算合格" /></a-form-item>
      <a-form-item class="wide" label="注意事项"><a-textarea v-model:value="row.attention" :maxlength="1000" :auto-size="{minRows:2,maxRows:5}" placeholder="容易出错的地方或禁止的做法" /></a-form-item>
      <a-form-item class="wide" label="图片及附件">
        <input ref="fileInput" type="file" style="display:none" multiple accept=".png,.jpg,.jpeg,.pdf" @change="upload($event.target as HTMLInputElement)" />
        <a-button size="small" :loading="uploadBusy" @click="fileInput?.click()">上传图片或 PDF</a-button>
        <small>每条最多 10 个，每个不超过 10 MB。</small>
        <RequirementFiles :files="row.attachments" editable @remove="id=>row.attachments=row.attachments.filter(file=>file.ossId!==id)" />
      </a-form-item>
      <a-form-item v-if="row.type!=='first_piece' && row.type!=='sewing_inspection'" class="wide" label="提示方式">
        <a-radio-group v-model:value="row.prompt" :options="promptOptions" />
        <small>随要求版本保存，供员工端接入任务时使用。</small>
      </a-form-item>
    </a-form>
  </StandardFormDrawer>
  <StandardPicker v-model:open="picker" :model-value="selectedKeys" title="选择适用面料" :items="items" :tree="[]" :columns="columns"
    hide-tree row-select multiple allow-empty show-selected-filter dim-disabled-rows :width="900" search-placeholder="搜索名称、规格、颜色或用途"
    description="优先显示面料。自定义分类也可在本款 BOM 用料中选择，已关联其他松布控制的行不可重复选择。" @confirm="selectMaterials" />
</template>
<style scoped>
.entry-fields{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px 16px;margin-top:12px}
.entry-fields :deep(.ant-form-item){margin-bottom:0;min-width:0}
.wide{grid-column:1/-1}.target-list{display:flex;flex-wrap:wrap;align-items:center;gap:6px}
.target-list :deep(.ant-tag){white-space:normal;overflow-wrap:anywhere;margin:0}
small{display:block;color:#64748b;line-height:1.6;margin-top:4px;font-size:12px}.warn{color:#a36100}
.duration{font-size:13px;padding:8px 10px;color:#31558d;background:#f1f6ff;border-radius:6px}
@media(max-width:540px){.entry-fields{grid-template-columns:minmax(0,1fr)}}
</style>
