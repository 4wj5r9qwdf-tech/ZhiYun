<!--
文件版本：1.0.0
文件用途：在单款档案内录入各尺码的尺寸规格。
功能目的：在单款档案内录入各尺码的尺寸规格
设计思路：部位、量法、示意图和默认公差紧凑排列，尺码按可用空间自动换行。
实现方法：复用系统表单与表格控件。保存由父级款式档案负责，附件走原私有附件流程。
关键约束：仅处理组件收到的参数及事件，业务保存和权限校验由调用方与服务端共同负责。
依赖与引用：frontend/src/views/StyleManage.vue、frontend/src/utils/styleMeasurements.ts。维护责任 JY，Codex 辅助，2026-12-16。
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
文件用途：在单款档案内录入各尺码的尺寸规格。
设计思路：部位、量法、示意图和默认公差紧凑排列，尺码按可用空间自动换行。
实现方法：复用系统表单与表格控件。保存由父级款式档案负责，附件走原私有附件流程。
依赖：frontend/src/views/StyleManage.vue、frontend/src/utils/styleMeasurements.ts。维护责任 JY，Codex 辅助，2026-12-16。
-->
<script setup lang="ts">
import { measurementKey, type MeasurementNumber, type MeasurementPoint, type MeasurementValue, type StyleMeasurements } from '../utils/styleMeasurements'

const props = defineProps<{
  document: StyleMeasurements
  sizes: { id: string; name: string }[]
  illustrations: { value: string; label: string; thumbnail?: string }[]
  readonly: boolean
}>()
const emit = defineEmits<{
  upload: [point: MeasurementPoint, file: File]
  preview: [key: string]
}>()

const units = [{ value: 'cm', label: '厘米 (cm)' }, { value: 'mm', label: '毫米 (mm)' }, { value: 'in', label: '英寸 (in)' }]
const unitScale = { cm: 10, mm: 1, in: 25.4 }

function addPoint() {
  props.document.points.push({ id: measurementKey(), name: '', method: '', values: [] })
}

function movePoint(index: number, offset: number) {
  const points = props.document.points
  const [point] = points.splice(index, 1)
  points.splice(index + offset, 0, point)
}

function changeUnit(unit: unknown) {
  if ((unit !== 'cm' && unit !== 'mm' && unit !== 'in') || unit === props.document.unit) return
  // 单位切换时同步换算标准值和公差，避免已有尺寸随单位切换改变实际长度。
  const ratio = unitScale[props.document.unit] / unitScale[unit]
  const convert = (value: MeasurementNumber | undefined) => value == null ? value : Number((value * ratio).toFixed(4))
  for (const point of props.document.points) {
    point.minusTolerance = convert(point.minusTolerance)
    point.plusTolerance = convert(point.plusTolerance)
    for (const value of point.values) {
      value.standard = convert(value.standard)
      value.minusTolerance = convert(value.minusTolerance)
      value.plusTolerance = convert(value.plusTolerance)
    }
  }
  props.document.unit = unit
}

function valueFor(point: MeasurementPoint, sizeId: string) {
  return point.values.find(value => value.sizeId === sizeId)
}

// 单码未单独填写的一侧实时继承默认公差，0 是有效的单码公差。
function toleranceFor(point: MeasurementPoint, sizeId: string) {
  const value = valueFor(point, sizeId)
  return {
    minus: value?.minusTolerance ?? point.minusTolerance,
    plus: value?.plusTolerance ?? point.plusTolerance,
    custom: value?.minusTolerance != null || value?.plusTolerance != null,
  }
}

function illustrationFor(key?: string) {
  return props.illustrations.find(item => item.value === key)
}

function updateValue(point: MeasurementPoint, sizeId: string, field: 'standard' | 'minusTolerance' | 'plusTolerance', input: string | number | null | undefined) {
  const number = input == null || input === '' ? null : Number(input)
  const value = valueFor(point, sizeId)
  if (value) {
    value[field] = number
  } else if (number != null) {
    point.values.push({ sizeId, [field]: number } satisfies MeasurementValue)
  }
}

function updateDefaultTolerance(point: MeasurementPoint, field: 'minusTolerance' | 'plusTolerance', input: string | number | null | undefined) {
  point[field] = input == null || input === '' ? null : Number(input)
}

function chooseIllustration(event: Event, point: MeasurementPoint) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (file) emit('upload', point, file)
}
</script>

<template>
  <div class="measurements">
    <div class="measurement-toolbar">
      <a-space>
        <label for="style-measurement-unit">尺寸单位</label>
        <a-select id="style-measurement-unit" :disabled="readonly"
          :value="document.unit" :options="units" @update:value="changeUnit" />
      </a-space>
      <a-button v-if="!readonly" type="primary" :disabled="document.points.length >= 100" @click="addPoint">添加测量部位</a-button>
    </div>
    <p v-if="!sizes.length" class="measurement-note">先在「可用规格」选择尺码，即可填写各尺码标准尺寸。</p>
    <a-empty v-if="!document.points.length" description="暂无测量部位" />
    <div v-for="(point, index) in document.points" :key="point.id" class="measurement-point">
      <div class="point-details">
      <div class="point-header">
        <div class="point-name">
          <label :for="'point-' + point.id">测量部位</label>
          <span v-if="readonly" class="readonly-name">{{ point.name }}</span>
          <a-input v-else :id="'point-' + point.id" v-model:value="point.name" size="small" placeholder="如衣长" :maxlength="80"
            :aria-label="'测量部位 ' + (index + 1)" />
        </div>
        <a-space v-if="!readonly" :size="3" class="point-actions">
          <a-button size="small" :disabled="index === 0" aria-label="上移测量部位" @click="movePoint(index, -1)">↑</a-button>
          <a-button size="small" :disabled="index === document.points.length - 1" aria-label="下移测量部位" @click="movePoint(index, 1)">↓</a-button>
          <a-button size="small" danger @click="document.points.splice(index, 1)">移除</a-button>
        </a-space>
      </div>
        <div class="method-field">
          <span class="field-label">测量方法</span>
          <div v-if="readonly" class="readonly-method">{{ point.method || '—' }}</div>
          <a-textarea v-else v-model:value="point.method" size="small" placeholder="如从肩高点量到下摆" :maxlength="500"
            :auto-size="{ minRows: 1, maxRows: 3 }" :aria-label="(point.name || '测量部位') + '的量法'" />
        </div>
        <div class="tolerance-field">
          <span class="field-label">默认公差</span>
          <div v-if="readonly" class="readonly-method">−{{ point.minusTolerance ?? '—' }} / +{{ point.plusTolerance ?? '—' }}</div>
          <div v-else class="tolerance-inputs">
            <label><span class="sr-only">允许偏小</span>
              <a-input-number :value="point.minusTolerance ?? undefined" size="small" :min="0" :max="99999" :controls="false" addon-before="−"
                @update:value="updateDefaultTolerance(point, 'minusTolerance', $event)"
                placeholder="下偏差" :aria-label="(point.name || '测量部位') + '默认下偏差'" />
            </label>
            <label><span class="sr-only">允许偏大</span>
              <a-input-number :value="point.plusTolerance ?? undefined" size="small" :min="0" :max="99999" :controls="false" addon-before="+"
                @update:value="updateDefaultTolerance(point, 'plusTolerance', $event)"
                placeholder="上偏差" :aria-label="(point.name || '测量部位') + '默认上偏差'" />
            </label>
          </div>
        </div>
        <div class="illustration-field">
          <span class="field-label">测量示意图</span>
          <div class="illustration-content">
            <button v-if="point.illustrationOssId && illustrationFor(point.illustrationOssId)?.thumbnail"
              type="button" class="measurement-image" aria-label="查看测量示意图" @click="emit('preview', point.illustrationOssId)">
              <img :src="illustrationFor(point.illustrationOssId)?.thumbnail" alt="测量示意图" />
            </button>
            <a-button v-else-if="point.illustrationOssId" size="small" @click="emit('preview', point.illustrationOssId)">查看示意图</a-button>
            <span v-else-if="readonly" class="readonly-method">未设置</span>
            <div v-if="!readonly" class="image-controls">
              <a-select v-if="illustrations.length || point.illustrationOssId" size="small" allow-clear
                v-model:value="point.illustrationOssId" :options="illustrations" placeholder="选择本款图片" aria-label="选择测量示意图" />
              <label class="measurement-upload">
                <span>{{ point.illustrationOssId ? '更换图片' : '上传示意图' }}</span>
                <input type="file" accept="image/png,image/jpeg" aria-label="上传测量示意图" @change="chooseIllustration($event, point)" />
              </label>
            </div>
          </div>
        </div>
      </div>
      <div v-if="sizes.length" class="size-section">
        <div class="size-grid">
          <div v-for="size in sizes" :key="size.id" class="size-cell">
            <span class="size-name">{{ size.name }}</span>
            <span v-if="readonly" class="readonly-value">{{ valueFor(point, size.id)?.standard ?? '待补齐' }}</span>
            <a-input-number v-else size="small" :min="0" :max="99999" :controls="false" placeholder="待补齐"
              :aria-label="`${point.name || '测量部位'} ${size.name} 标准尺寸`"
              :value="valueFor(point, size.id)?.standard ?? undefined"
              @update:value="updateValue(point, size.id, 'standard', $event)" />
            <a-popover v-if="!readonly" trigger="click" title="尺码公差">
              <template #content>
                <div class="measurement-overrides">
                  <small>留空沿用默认公差，填写后单独生效。</small>
                  <label>下偏差
                    <a-input-number size="small" :min="0" :max="99999" :controls="false"
                      :placeholder="point.minusTolerance != null ? '默认 ' + point.minusTolerance : '未设置'"
                      :value="valueFor(point, size.id)?.minusTolerance ?? undefined"
                      @update:value="updateValue(point, size.id, 'minusTolerance', $event)" />
                  </label>
                  <label>上偏差
                    <a-input-number size="small" :min="0" :max="99999" :controls="false"
                      :placeholder="point.plusTolerance != null ? '默认 ' + point.plusTolerance : '未设置'"
                      :value="valueFor(point, size.id)?.plusTolerance ?? undefined"
                      @update:value="updateValue(point, size.id, 'plusTolerance', $event)" />
                  </label>
                </div>
              </template>
              <button type="button" class="tolerance-trigger" :aria-label="`${point.name || '测量部位'} ${size.name} 尺码公差`">
                {{ toleranceFor(point, size.id).custom ? '单码' : '默认' }}
                −{{ toleranceFor(point, size.id).minus ?? '—' }} / +{{ toleranceFor(point, size.id).plus ?? '—' }}
              </button>
            </a-popover>
            <small v-else class="tolerance-text">
              {{ toleranceFor(point, size.id).custom ? '单码' : '默认' }}
              −{{ toleranceFor(point, size.id).minus ?? '—' }} / +{{ toleranceFor(point, size.id).plus ?? '—' }}
            </small>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.measurement-toolbar { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 8px; margin-bottom: 10px; }
.measurement-note { color: #667b95; margin: 0 0 8px; }
.measurement-point { border: 1px solid #dfe8f2; border-radius: 7px; background: #fff; margin-bottom: 10px; }
.point-details { display: grid; grid-template-columns: minmax(100px, .7fr) minmax(145px, 1.3fr) minmax(150px, 1fr) minmax(130px, 1fr) auto; grid-template-areas: "name method tolerance image actions"; gap: 10px; padding: 10px 12px; align-items: end; background: #f7f9fc; border-radius: 7px 7px 0 0; }
.point-header { display: contents; }
.point-name { grid-area: name; display: grid; gap: 5px; min-width: 0; }
.point-actions { grid-area: actions; }
.point-name label, .field-label { color: #405670; font-size: 12px; font-weight: 600; }
.readonly-name { font-weight: 600; color: #1d3048; }
.method-field { grid-area: method; }
.tolerance-field { grid-area: tolerance; }
.illustration-field { grid-area: image; }
.method-field, .tolerance-field, .illustration-field { display: grid; gap: 5px; min-width: 0; }
.tolerance-inputs { display: flex; gap: 5px; }
.tolerance-inputs label { min-width: 0; flex: 1; }
.tolerance-inputs :deep(.ant-input-number-group-wrapper) { width: 100%; }
.sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); white-space: nowrap; }
.illustration-content { display: flex; align-items: center; gap: 6px; min-width: 0; }
.image-controls { display: flex; align-items: center; gap: 5px; flex: 1; min-width: 0; }
.image-controls .ant-select { width: 100%; min-width: 60px; }
.measurement-image { width: 32px; height: 32px; flex: none; padding: 2px; border: 1px solid #dce6f2; border-radius: 5px; background: #fff; cursor: pointer; }
.measurement-image img { width: 100%; height: 100%; object-fit: contain; }
.measurement-upload { position: relative; display: inline-flex; align-items: center; justify-content: center; flex: none; padding: 0 7px; border: 1px solid #d9d9d9; border-radius: 5px; color: #30455f; font-size: 12px; line-height: 24px; background: #fff; white-space: nowrap; }
.measurement-upload:focus-within { outline: 2px solid #1e5eff; outline-offset: 1px; }
.measurement-upload input { position: absolute; inset: 0; width: 100%; opacity: 0; cursor: pointer; }
.size-section { padding: 8px 12px 10px; }
.size-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(96px, 1fr)); gap: 8px; }
.size-cell { display: grid; align-content: start; gap: 3px; min-width: 0; }
.size-name { font-size: 12px; font-weight: 600; color: #30455f; overflow-wrap: anywhere; }
.size-cell :deep(.ant-input-number) { width: 100%; }
.tolerance-trigger { padding: 0; border: 0; background: transparent; text-align: left; color: #356bb5; font-size: 12px; line-height: 1.4; cursor: pointer; white-space: nowrap; }
.tolerance-trigger:hover { color: #1e5eff; text-decoration: underline; }
.tolerance-trigger:focus-visible { outline: 2px solid #1e5eff; outline-offset: 2px; }
.tolerance-text, .readonly-method { color: #657991; font-size: 12px; }
.measurement-overrides { display: grid; gap: 8px; }
.measurement-overrides label { display: grid; grid-template-columns: 58px 90px; align-items: center; }
@media (max-width: 1100px) { .point-details { grid-template-columns: repeat(2, minmax(0, 1fr)); grid-template-areas: "name actions" "method tolerance" "image image"; } }
@media (max-width: 560px) { .point-details { grid-template-columns: 1fr; grid-template-areas: "name" "method" "tolerance" "image" "actions"; } }
</style>
