<!--
文件版本：1.0.0
文件用途：在功能模板中体验 hiprint 设计器、浏览器打印预览和条码标签模板。
功能目的：验证织云 ERP Vue 3 页面能够复用通用的单据、报表与标签打印能力。
设计思路：将打印类型、拖拽元件、页面设计、预览和模板导出放在一个隔离的示例工作区。
实现方法：按需初始化 hiprint provider，在当前组件内构建设计器；演示模板与数据均为虚构内存值。
关键约束：不得读取或修改真实业务记录；只支持用户主动打开浏览器打印对话框，不连接静默打印客户端。
依赖与引用：frontend/src/utils/hiprint.ts；frontend/src/types/vue-plugin-hiprint.d.ts；Docs/功能任务/ZY-ERP-20261216-打印模块接入.md
初始开发人员：待追溯
初始开发时间：待追溯
当前责任人：JY（项目维护责任）
最近修改人员：待确认
AI辅助工具：Codex
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-历史代码首轮审查，补齐文件头。ZY-ERP-20261216-打印模块接入
最近测试时间：2026-12-19
测试人员：待确认
测试状态：完成隔离工作树结构检查，回归和构建结果汇总见审查记录。
测试范围与记录位置：三类打印示例的生产构建；Docs/功能任务/ZY-ERP-20261216-打印模块接入.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
-->
<script setup lang="ts">
import { computed, getCurrentInstance, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import DOMPurify from 'dompurify'
import jquery from 'jquery'
import printLockCssUrl from 'vue-plugin-hiprint/dist/print-lock.css?url'
import message from 'ant-design-vue/es/message'
import { loadHiprint } from '../utils/hiprint'

const props = defineProps<{ open: boolean }>()
const emit = defineEmits<{ (event: 'update:open', value: boolean): void }>()

type PrintKind = 'order' | 'report' | 'label'

const printKinds: { value: PrintKind; label: string; description: string; size: string }[] = [
  { value: 'order', label: '业务单据', description: '订单抬头、基础信息、明细和签字区', size: 'A4 纵向' },
  { value: 'report', label: '统计报表', description: '多行明细表、汇总指标和制表信息', size: 'A4 横向' },
  { value: 'label', label: '条码标签', description: '短纸张、条码/二维码和物料标识', size: '80 × 50 mm' },
]

// 演示内容使用虚构字段；业务单据抬头显示为来源提示，不写入公司名称或真实订单数据。
const samplePrintData: Record<PrintKind, Record<string, unknown>> = {
  order: {
    documentTitle: '客户订单', companyName: '公司名称（由单据归属公司提供）',
    orderNo: 'ORD-DEMO-001', customer: '示例客户', orderDate: '2026-12-16', deliveryDate: '2027-01-15',
    contact: '示例联系人', currency: 'CNY', totalAmount: '¥ 1,260.00', maker: '演示制单人',
    items: [
      { style: 'DEMO-001', name: '针织上衣', color: '藏青 / M', quantity: 12, unitPrice: '68.00', amount: '816.00' },
      { style: 'DEMO-002', name: '休闲长裤', color: '灰色 / L', quantity: 6, unitPrice: '74.00', amount: '444.00' },
    ],
  },
  report: {
    reportTitle: '订单交付进度汇总', reportRange: '2026-12-01 至 2026-12-16',
    department: '全部组织', generatedAt: '2026-12-16 15:30', reportMaker: '演示制表人',
    totalOrders: '18', totalQuantity: '2,460 件', onTimeRate: '94.4%',
    rows: [
      { department: '生产一组', orderCount: 7, quantity: 980, onTime: '95.9%' },
      { department: '生产二组', orderCount: 6, quantity: 820, onTime: '92.7%' },
      { department: '生产三组', orderCount: 5, quantity: 660, onTime: '94.5%' },
    ],
  },
  label: {
    labelTitle: '物料标签', itemName: '示例面料 · 藏青', itemCode: 'MAT-DEMO-0026',
    batchNo: 'BATCH-DEMO-16', specification: '幅宽 150 cm', quantity: '12.5 米',
    barcodeValue: 'MAT-DEMO-0026', qrValue: 'MAT-DEMO-0026|BATCH-DEMO-16',
  },
}

const currentKind = ref<PrintKind>('order')
const viewMode = ref<'design' | 'preview'>('design')
const previewHtml = ref('')
const designerReady = ref(false)
const designerError = ref('')
const templateChanged = ref(false)
const instanceId = getCurrentInstance()?.uid ?? Math.floor(Math.random() * 100000)
const designerId = `zy-hiprint-canvas-${instanceId}`
const settingId = `zy-hiprint-settings-${instanceId}`
const cssLinkId = `zy-hiprint-print-css-${instanceId}`
let printTemplate: { design: (container: string, options?: Record<string, unknown>) => void; getJson: () => Record<string, unknown>; getHtml: (data: Record<string, unknown>) => JQuery; print: (data: Record<string, unknown>, options?: Record<string, unknown>) => void } | undefined
let initTimer: ReturnType<typeof setTimeout> | undefined

const activeKind = computed(() => printKinds.find((item) => item.value === currentKind.value)!)
const activeData = computed(() => samplePrintData[currentKind.value])

// 统一生成简单文字元件，字段和样例数据使用同名键，避免设计与预览内容分离。
function textElement(field: string, title: string, left: number, top: number, width: number, height = 18, extra: Record<string, unknown> = {}) {
  return {
    options: { left, top, width, height, field, title, fontSize: 9, ...extra },
    printElementType: { title: '文本', type: 'text' },
  }
}

// 三类打印示例共享同一套 hiprint 模板结构；纸张和字段布局按各自用途设定。
function createDemoTemplate(kind: PrintKind) {
  if (kind === 'label') {
    return {
      panels: [{ index: 0, width: 80, height: 50, printElements: [
        textElement('labelTitle', '标签标题', 12, 7, 195, 22, { fontSize: 14, fontWeight: '700', textAlign: 'center' }),
        textElement('itemName', '物料名称', 12, 34, 170, 16, { fontSize: 10, fontWeight: '700' }),
        textElement('itemCode', '物料编码', 12, 54, 145, 16),
        textElement('batchNo', '批次号', 12, 72, 145, 16),
        textElement('specification', '规格', 12, 90, 145, 16),
        textElement('quantity', '数量', 12, 108, 95, 16),
        { options: { left: 145, top: 51, width: 70, height: 55, field: 'barcodeValue', title: '条码', textType: 'barcode', fontSize: 7 }, printElementType: { title: '条码', type: 'text' } },
        { options: { left: 176, top: 9, width: 38, height: 38, field: 'qrValue', title: '二维码', textType: 'qrcode' }, printElementType: { title: '二维码', type: 'text' } },
      ] }],
    }
  }

  const landscape = kind === 'report'
  const pageWidth = landscape ? 297 : 210
  const pageHeight = landscape ? 210 : 297
  const left = 40
  const contentWidth = landscape ? 760 : 515
  const header = landscape
    ? [textElement('reportTitle', '报表名称', left, 36, contentWidth, 24, { fontSize: 17, fontWeight: '700', textAlign: 'center' }),
      textElement('reportRange', '统计期间', left, 68, 250, 18), textElement('department', '组织范围', 310, 68, 180, 18),
      textElement('totalOrders', '订单数', left, 98, 160, 22, { fontSize: 11, fontWeight: '700' }),
      textElement('totalQuantity', '汇总数量', 300, 98, 190, 22, { fontSize: 11, fontWeight: '700' }),
      textElement('onTimeRate', '准时率', 560, 98, 170, 22, { fontSize: 11, fontWeight: '700' })]
    : [textElement('documentTitle', '单据名称', left, 38, contentWidth, 26, { fontSize: 18, fontWeight: '700', textAlign: 'center' }),
      textElement('companyName', '单据归属公司', left, 72, contentWidth, 18, { textAlign: 'center' }),
      textElement('orderNo', '订单编号', left, 111, 250, 18), textElement('customer', '客户', 310, 111, 245, 18),
      textElement('orderDate', '订单日期', left, 139, 250, 18), textElement('deliveryDate', '交期', 310, 139, 245, 18),
      textElement('contact', '联系人', left, 167, 250, 18), textElement('currency', '币种', 310, 167, 245, 18)]

  const tableColumns = landscape
    ? [
      { title: '生产组', field: 'department', width: 170, align: 'left', checked: true },
      { title: '订单数', field: 'orderCount', width: 130, align: 'center', checked: true },
      { title: '数量（件）', field: 'quantity', width: 160, align: 'right', checked: true },
      { title: '准时交付率', field: 'onTime', width: 170, align: 'center', checked: true },
    ]
    : [
      { title: '款号', field: 'style', width: 65, align: 'left', checked: true },
      { title: '品名', field: 'name', width: 115, align: 'left', checked: true },
      { title: '颜色 / 尺码', field: 'color', width: 90, align: 'center', checked: true },
      { title: '数量', field: 'quantity', width: 60, align: 'right', checked: true },
      { title: '单价', field: 'unitPrice', width: 75, align: 'right', checked: true },
      { title: '金额', field: 'amount', width: 100, align: 'right', checked: true },
    ]
  const tableElement = {
    options: {
      left, top: landscape ? 145 : 205, width: contentWidth, height: 78,
      field: landscape ? 'rows' : 'items',
      fields: tableColumns.map((column) => ({ text: column.title, field: column.field })),
      columns: [tableColumns],
      tableHeaderRepeat: true,
    },
    printElementType: { title: '明细表格', type: 'table' },
  }
  const footer = landscape
    ? [textElement('generatedAt', '生成时间', left, 245, 280, 18), textElement('reportMaker', '制表人', 560, 245, 200, 18)]
    : [textElement('totalAmount', '合计金额', left, 294, 250, 20, { fontSize: 11, fontWeight: '700' }),
      textElement('maker', '制单人', 310, 294, 245, 20),
      { options: { left, top: 332, width: contentWidth, height: 1 }, printElementType: { title: '签字横线', type: 'hline' } }]

  return { panels: [{ index: 0, width: pageWidth, height: pageHeight, printElements: [...header, tableElement, ...footer] }] }
}

// 在模态框完成布局后初始化引擎、拖拽元件列表和设计画布。
async function buildDesigner() {
  designerReady.value = false
  designerError.value = ''
  try {
    await nextTick()
    const link = document.getElementById(cssLinkId) as HTMLLinkElement | null
    if (!link) {
      const printCss = document.createElement('link')
      printCss.id = cssLinkId
      printCss.rel = 'stylesheet'
      printCss.type = 'text/css'
      printCss.media = 'print'
      printCss.href = printLockCssUrl
      document.head.appendChild(printCss)
    }

    const library = await loadHiprint()
    jquery(`#${designerId}`).empty()
    jquery(`#${settingId}`).empty()
    library.hiprint.init({ providers: [library.defaultElementTypeProvider()] })
    library.hiprint.PrintElementTypeManager.buildByHtml(jquery(`#${instanceId}-palette .ep-draggable-item`))
    printTemplate = new library.hiprint.PrintTemplate({
      template: createDemoTemplate(currentKind.value),
      settingContainer: `#${settingId}`,
      history: true,
      onDataChanged: () => { templateChanged.value = true },
    })
    // hiprint 初始化表格列宽柄时会先读取页面上的纸张缩放值；首次创建表格模板时画布尚未插入纸张，临时提供基准纸张避免空引用。
    const needsMeasurePaper = !document.querySelector('.hiprint-printPaper')
    const measurePaper = needsMeasurePaper ? document.createElement('div') : undefined
    if (measurePaper) {
      measurePaper.className = 'hiprint-printPaper'
      measurePaper.style.transform = 'scale(1)'
      measurePaper.style.position = 'absolute'
      measurePaper.style.visibility = 'hidden'
      document.body.appendChild(measurePaper)
    }
    try {
      printTemplate.design(`#${designerId}`, { grid: true })
    } finally {
      measurePaper?.remove()
    }
    templateChanged.value = false
    designerReady.value = true
  } catch (error) {
    designerError.value = error instanceof Error ? error.message : '打印设计器初始化失败'
    message.error('打印设计器没有加载完成，请关闭后重试')
  }
}

// 改变示例类型时按新纸张重新构建设计器，确保前一类模板不会混入当前模板。
watch(currentKind, async () => {
  viewMode.value = 'design'
  previewHtml.value = ''
  await buildDesigner()
})

// 预览只显示 hiprint 已生成的 HTML，并经 DOMPurify 清理后再写入 DOM。
function openPreview() {
  if (!printTemplate) return
  try {
    const rendered = printTemplate.getHtml(activeData.value)
    // hiprint 返回 jQuery HTML 节点而非字符串；转成纯标记后再交给 DOMPurify 清理。
    const markup = rendered.toArray().map((node) => node.outerHTML ?? '').join('')
    previewHtml.value = DOMPurify.sanitize(markup, { ADD_ATTR: ['style'] })
    viewMode.value = 'preview'
  } catch {
    message.error('无法生成打印预览，请检查模板内容后重试')
  }
}

// 进入浏览器原生打印对话框；是否打印、选择纸张及打印机由当前操作者确认。
function openBrowserPrint() {
  if (!printTemplate) return
  if (viewMode.value !== 'preview') openPreview()
  if (!printTemplate) return
  try {
    printTemplate.print(activeData.value)
  } catch {
    message.error('浏览器打印窗口未能打开，请检查浏览器弹窗设置')
  }
}

// 导出当前画布 JSON，供开发人员保存模板草稿；本示例不写入业务数据库或本机存储。
function exportTemplate() {
  if (!printTemplate) return
  const payload = JSON.stringify(printTemplate.getJson(), null, 2)
  const file = new Blob([payload], { type: 'application/json;charset=utf-8' })
  const url = URL.createObjectURL(file)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = `织云-${activeKind.value.label}-打印模板-演示.json`
  anchor.style.display = 'none'
  document.body.appendChild(anchor)
  anchor.click()
  // 浏览器开始处理下载后再释放临时地址，避免快速撤销造成下载文件丢失。
  window.setTimeout(() => {
    anchor.remove()
    URL.revokeObjectURL(url)
  }, 1000)
  message.success('模板 JSON 已导出')
}

onMounted(() => {
  // Ant Design Vue 模态框使用过渡动画，稍作延迟保证画布已有可测量尺寸。
  initTimer = setTimeout(() => { void buildDesigner() }, 180)
})

onBeforeUnmount(() => {
  if (initTimer) clearTimeout(initTimer)
  document.getElementById(cssLinkId)?.remove()
  jquery(`#${designerId}`).empty()
  jquery(`#${settingId}`).empty()
  printTemplate = undefined
})

function close() {
  emit('update:open', false)
}
</script>

<template>
  <a-modal :open="props.open" :width="'min(1480px, calc(100vw - 24px))'" :body-style="{ padding: 0 }" :footer="null" :mask-closable="false" :keyboard="false" title="打印模板设计与预览" @cancel="close">
    <div class="print-demo-shell">
      <div class="print-demo-toolbar">
        <div class="print-demo-selector">
          <a-radio-group v-model:value="currentKind" option-type="button" button-style="solid" :options="printKinds.map(kind => ({ label: kind.label, value: kind.value }))" />
          <div class="print-demo-hint"><strong>{{ activeKind.size }}</strong><span>{{ activeKind.description }}</span></div>
        </div>
        <div class="print-demo-actions">
          <a-button :disabled="!designerReady" @click="viewMode = 'design'">设计模板</a-button>
          <a-button :disabled="!designerReady" @click="openPreview">预览效果</a-button>
          <a-button :disabled="!designerReady" @click="exportTemplate">导出模板 JSON</a-button>
          <a-button type="primary" :disabled="!designerReady" @click="openBrowserPrint">浏览器打印</a-button>
        </div>
      </div>

      <a-alert class="print-demo-notice" type="info" show-icon>
        <template #message>当前是虚构数据示例。设计器、条码和浏览器打印预览可操作；模板仅在本次打开期间保留，导出 JSON 后可交由开发人员集成。</template>
      </a-alert>

      <div v-if="designerError" class="print-demo-error">{{ designerError }}</div>
      <div v-else class="print-workspace">
        <div v-show="viewMode === 'preview'" class="print-preview-area">
          <div class="print-preview-paper" v-html="previewHtml"></div>
        </div>
        <div v-show="viewMode === 'design'" class="print-designer-stage">
          <div v-if="!designerReady" class="print-designer-loading">正在加载打印设计器…</div>
          <div class="print-designer-layout">
            <aside class="print-demo-palette" :id="`${instanceId}-palette`">
          <div class="print-side-title">可拖拽元件</div>
          <p>拖到纸张上添加，选中后可在右侧调整字段和样式。</p>
          <div class="print-palette-grid">
            <button class="ep-draggable-item" tid="defaultModule.text" type="button"><span>文</span><small>文本</small></button>
            <button class="ep-draggable-item" tid="defaultModule.longText" type="button"><span>段</span><small>长文本</small></button>
            <button class="ep-draggable-item" tid="defaultModule.table" type="button"><span>表</span><small>表格</small></button>
            <button class="ep-draggable-item" tid="defaultModule.image" type="button"><span>图</span><small>图片</small></button>
            <button class="ep-draggable-item" tid="defaultModule.hline" type="button"><span>─</span><small>横线</small></button>
            <button class="ep-draggable-item" tid="defaultModule.vline" type="button"><span>│</span><small>竖线</small></button>
            <button class="ep-draggable-item" tid="defaultModule.rect" type="button"><span>□</span><small>矩形</small></button>
            <button class="ep-draggable-item" tid="defaultModule.oval" type="button"><span>○</span><small>圆形</small></button>
          </div>
          <div class="print-side-title print-fields-title">示例字段</div>
          <div class="print-field-list">
            <span v-for="key in Object.keys(activeData)" :key="key">{{ key }}</span>
          </div>
            </aside>
            <section class="print-canvas-area">
              <div class="print-canvas-topline"><span>纸张画布</span><span>{{ activeKind.size }} · 拖拽调整元素</span></div>
              <div class="print-canvas-scroll"><div :id="designerId" class="print-canvas" /></div>
            </section>
            <aside class="print-demo-settings">
              <div class="print-side-title">元件属性</div>
              <p>选中纸张上的元件后，可调整坐标、尺寸、文字或绑定数据字段。</p>
              <div :id="settingId" class="print-setting-container" />
            </aside>
          </div>
        </div>
      </div>
      <div class="print-demo-footer"><span><i :class="templateChanged ? 'is-changed' : ''" />{{ templateChanged ? '模板有未导出的修改' : '模板就绪' }}</span><span>打印操作由浏览器确认；未启用静默打印服务</span></div>
    </div>
  </a-modal>
</template>

<style scoped>
.print-demo-shell { min-height: 72vh; background: #f4f7fb; color: #1d2a3b; display: flex; flex-direction: column; }
.print-demo-toolbar { min-height: 68px; padding: 12px 18px; background: #fff; border-bottom: 1px solid #e7edf5; display: flex; align-items: center; justify-content: space-between; gap: 16px; }
.print-demo-selector { display: flex; align-items: center; gap: 16px; min-width: 0; }
.print-demo-hint { display: flex; flex-direction: column; gap: 2px; color: #718096; font-size: 12px; }
.print-demo-hint strong { color: #2b66e8; font-size: 12px; }
.print-demo-actions { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 8px; }
.print-demo-notice { margin: 12px 16px 0; }
.print-demo-error { min-height: 56vh; display: grid; place-items: center; color: #63748a; white-space: pre-wrap; }
.print-demo-error { color: #c0392b; }
.print-workspace { flex: 1; min-height: 58vh; display: flex; flex-direction: column; }
.print-designer-stage { position: relative; flex: 1; min-height: 58vh; display: flex; flex-direction: column; }
.print-designer-loading { position: absolute; z-index: 2; inset: 12px; display: grid; place-items: center; border-radius: 8px; background: rgba(244, 247, 251, .76); color: #63748a; pointer-events: none; }
.print-designer-layout { flex: 1; min-height: 58vh; display: grid; grid-template-columns: 210px minmax(440px, 1fr) 290px; gap: 10px; padding: 12px 16px; overflow: hidden; }
.print-demo-palette, .print-canvas-area, .print-demo-settings { min-width: 0; background: #fff; border: 1px solid #e6ebf2; border-radius: 8px; }
.print-demo-palette, .print-demo-settings { padding: 14px; overflow: auto; }
.print-side-title { color: #23324a; font-size: 14px; font-weight: 650; }
.print-demo-palette p, .print-demo-settings p { margin: 6px 0 14px; color: #8491a3; font-size: 11px; line-height: 1.6; }
.print-palette-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; }
.ep-draggable-item { min-height: 62px; border: 1px solid #e7edf5; border-radius: 7px; background: #fbfcfe; color: #4f6076; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 2px; cursor: grab; }
.ep-draggable-item:hover { border-color: #8fb3ff; background: #f3f7ff; color: #2763e8; }
.ep-draggable-item span { font-size: 18px; font-weight: 600; }
.ep-draggable-item small { font-size: 11px; }
.print-fields-title { padding-top: 18px; }
.print-field-list { display: flex; flex-wrap: wrap; gap: 5px; margin-top: 10px; }
.print-field-list span { max-width: 100%; overflow: hidden; padding: 2px 6px; border-radius: 4px; background: #f1f5fa; color: #64748b; font-size: 10px; text-overflow: ellipsis; white-space: nowrap; }
.print-canvas-area { display: flex; min-height: 0; flex-direction: column; overflow: hidden; }
.print-canvas-topline { height: 36px; padding: 0 12px; border-bottom: 1px solid #edf1f6; color: #64748b; display: flex; align-items: center; justify-content: space-between; font-size: 11px; }
.print-canvas-scroll { flex: 1; overflow: auto; padding: 14px; background: #edf1f6; }
.print-canvas { min-height: 100%; display: flex; justify-content: center; }
.print-setting-container { min-height: 300px; }
.print-demo-footer { min-height: 36px; padding: 0 18px; border-top: 1px solid #e5ebf2; background: #fff; color: #7b899a; display: flex; align-items: center; justify-content: space-between; font-size: 11px; }
.print-demo-footer i { display: inline-block; width: 7px; height: 7px; margin-right: 6px; border-radius: 50%; background: #39b883; }
.print-demo-footer i.is-changed { background: #e9a23b; }
.print-preview-area { flex: 1; min-height: 58vh; margin: 12px 16px; padding: 22px; overflow: auto; background: #e7ebf0; }
.print-preview-paper { display: flex; justify-content: center; min-width: max-content; }
.print-preview-paper :deep(.hiprint-printTemplate) { margin: 0 auto; background: white; box-shadow: 0 5px 24px rgba(36, 52, 73, .13); }
.print-preview-paper :deep(.hiprint-printPaper) { background: white; }
@media (max-width: 1100px) {
  .print-demo-toolbar { align-items: flex-start; flex-direction: column; }
  .print-designer-layout { grid-template-columns: 170px minmax(340px, 1fr); }
  .print-demo-settings { grid-column: 1 / -1; min-height: 160px; }
}
@media (max-width: 700px) {
  .print-demo-actions { justify-content: flex-start; }
  .print-designer-layout { grid-template-columns: 1fr; }
  .print-demo-palette, .print-demo-settings { max-height: 220px; }
}
</style>
