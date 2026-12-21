<!--
修改标记：ZY-ERP-20261221-生产工作台标准列表与详情布局
测试状态：定向测试及浏览器验收结果以本次交付为准
修改标记：ZY-ERP-20261221-生产计划工作台，按订单和投产范围汇总
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-21
最近测试时间：2026-12-21
测试人员：待确认（Codex 自动化验证）
测试状态：本地隔离验证，未部署
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
文件版本：1.0.0
文件用途：生产工作台，按来源订单汇总投产和各分项单据。
功能目的：在订单范围内查看投产、到料和排期，并穿透原单。
设计思路：服务端负责权限与业务聚合，页面筛选并提供原单入口。
实现方法：按来源及计划、PO 请求只读投影，使用请求序号隔离并发结果。
依赖与引用：Docs/功能任务/ZY-ERP-20261207-生产计划.md；ProductionWorkbenchController。
初始开发人员：JY；初始开发时间：2026-12-21
关键约束：汇总只读，维护与审核进入原业务单据；实际收货未接入时不推算。
当前责任人：JY；AI辅助工具：Codex；修改时间：2026-12-21
-->
<script setup lang="ts">
import { computed, onActivated, nextTick, ref, watch } from "vue";
import { can } from "../utils/perms";
import { useRoute, useRouter } from "vue-router";
import api from "../api";
import { Modal } from "ant-design-vue";
import { SearchOutlined } from "@ant-design/icons-vue";
import FoundationTable, { type FoundationColumn } from "../components/FoundationTable.vue";
import StandardListLayout from "../components/StandardListLayout.vue";
import ProductionTaskPanel from "../components/ProductionTaskPanel.vue";
import WorkbenchDemand from "../components/WorkbenchDemand.vue";

type Row = {
  sourceType: string;
  orderId: string;
  orderNo: string;
  customerName?: string;
  companyName?: string;
  poNumbers?: string[];
  dueDate?: string;
  orderedTotal?: number;
  committedTotal?: number;
  pendingTotal?: number;
  planCount?: number;
  canPlan?: boolean;
  demandCount?: number; arrivalCount?: number; scheduleCount?: number; outsourcingCount?: number;
  extraTotal?: number;
  productionTotal?: number;
  risks?: Risk[];
};
type Risk = {
  code: string;
  documentId?: string;
  expectedDate?: string;
  comparisonDate?: string;
  message: string;
  poNumber?: string;
  deliveryIndex?: number;
  planId?: string;
};
type Doc = {
  id: string;
  planNo?: string;
  outputNo?: string;
  workNo?: string;
  status?: string;
  planId?: string;
  poNumbers?: string[];
  calculationSource?: string;
  reversalPending?: boolean;
  budgetCoverage?: { poNumber:string; batch:number; covered:number; remaining:number }[];
  orderBased?: boolean;
  vendor?: string;
  committedTotal?: number;
  extraTotal?: number;
  productionTotal?: number;
  sourceChanged?: boolean;
  demandCount?: number; arrivalCount?: number; scheduleCount?: number; outsourcingCount?: number;
  materialReadyDate?: string;
  batches?: Batch[];
  unplanned?: Unplanned[];
  groups?: Group[];
};
type Unplanned = {
  orderBased?: boolean;
  materialName?: string;
  colorName?: string;
  specification?: string;
  stockUnit?: string;
  poNumber?: string;
  materialKey?: string;
  unplannedQuantity?: number;
  requiredQuantity?: number; scheduledQuantity?: number; customerQuantity?: number; purchaseQuantity?: number; mixedQuantity?: number; deliveryIndex?: number;
};
type Batch = {
  workId?: string;
  workNo?: string;
  materialName?: string;
  materialCode?: string;
  materialKey?: string;
  colorName?: string;
  specification?: string;
  stockUnit?: string;
  expectedDate?: string;
  expectedQuantity?: number;
  actualQuantity?: number | null;
  actualDate?: string | null;
  supply?: string; stageName?: string; unallocatedQuantity?: number | null;
  allocations?: { poNumber: string; deliveryIndex?: number; quantity?: number }[];
};
type Group = {
  dueDate?: string;
  committedTotal?: number;
  productionTotal?: number; extraTotal?: number;
  lines?: { productionMode?: string; lineKey?: string; styleCode?: string; styleName?: string; colorName?: string; sizeName?: string; setSpecName?: string; committed?: number; extra?: number; production?: number; setSpecColorName?: string; setSpecSizeName?: string; children?: { quantity?: number; styleCode?: string; styleName?: string; colorName?: string; sizeName?: string }[] }[];
  poNumber?: string;
  deliveryIndex?: number;
  shippingDate?: string;
  materialDate?: string; materialRisks?: string[];
  outsourcing?: { scope?: string; stageKey?: string; operation?: string; lineKey?: string; quantity?: number; dispatchDate?: string; returnDate?: string }[];
  stages?: { key: string; name: string; start?: string; end?: string }[];
};
type Detail = {
  order: Row;
  plans: Doc[];
  demands: Doc[];
  arrivals: Doc[];
  schedules: Doc[];
  outsourcing: Doc[];
  arrivalBatches: Batch[];
  arrivalUnplanned: Unplanned[];
  arrivalCoverage?: Unplanned[];
  risks: Risk[];
};
const route = useRoute(),
  router = useRouter();
const keyword = ref(""),
  sourceType = ref(""),
  poSearch = ref(""),
  page = ref(1),
  total = ref(0),
  size = ref(20),
  rows = ref<Row[]>([]);
const columns: FoundationColumn[] = [
  { key: "orderNo", title: "订单号", width: 160 }, { key: "sourceType", title: "来源", width: 110 },
  { key: "customer", title: "客户 / 公司", width: 150 }, { key: "poNumbers", title: "PO", width: 150 },
  { key: "orderedTotal", title: "订单量", width: 100, numeric: true }, { key: "committedTotal", title: "已承接", width: 100, numeric: true },
  { key: "pendingTotal", title: "待承接", width: 100, numeric: true }, { key: "planCount", title: "投产单", width: 100, numeric: true },
  { key: "dueDate", title: "交期", width: 120 }, { key: "documents", title: "关联单据", width: 250 }, { key: "risks", title: "提示", width: 220 },
];
const tableRows = computed(() => rows.value.map(row => ({ ...row, id: `${row.sourceType}:${row.orderId}` })));
// 列表按文案合并重复提示，详情保留原始风险以便分别定位。
function riskSummary(risks?: Risk[]) {
  const counts = new Map<string, number>();
  for (const risk of risks || []) counts.set(risk.message, (counts.get(risk.message) || 0) + 1);
  return [...counts].map(([message, count]) => count > 1 ? `${message} ×${count}` : message).join("；") || "—";
}
const activeSection = ref("plans");
const focus = ref("");
const materialSearch = ref("");
const selected = ref<Row>(),
  detail = ref<Detail>(),
  planId = ref<string>(),
  poNumber = ref<string>(),
  loading = ref(false),
  error = ref("");
let request = 0;
let listScroll = 0;
let tableScroll = { top: 0, left: 0 };
const listTable = ref<InstanceType<typeof FoundationTable>>();
function listBody(): HTMLElement | null {
  return listTable.value?.$el?.querySelector(".ant-table-body, .ant-table-content") ?? null;
}
let initialized = false;
let lastRouteKey: string | undefined;
const statusLabels: Record<string, string> = {
  draft: "草稿",
  confirmed: "已审核",
  cancelled: "已取消",
  saved: "已保存",
  approved: "已审核",
  pending: "待审核",
  reviewing: "审批中",
};
function statusLabel(status?: string) {
  return status ? statusLabels[status] || status : "—";
}
function mayOpen(key: string) {
  return can(
    key === "demands"
      ? "order:material-demand-plan:list"
      : "production:plan:list",
  );
}
function mayCreate(key: string) {
  return (
    mayOpen(key) &&
    detail.value?.order.canPlan &&
    (selected.value?.sourceType !== "SELF_ORDER" || !!planId.value) &&
    can(
      key === "demands"
        ? "order:material-demand-plan:add"
        : "production:plan:add",
    )
  );
}
function matchesMaterial(item: {
  materialName?: string;
  materialCode?: string;
  materialKey?: string;
  colorName?: string;
  specification?: string;
}) {
  const q = materialSearch.value.trim().toLowerCase();
  return (
    !q ||
    [
      item.materialName,
      item.materialCode,
      item.materialKey,
      item.colorName,
      item.specification,
    ].some((v) => v?.toLowerCase().includes(q))
  );
}
const batches = computed(
  () => detail.value?.arrivalBatches?.filter(matchesMaterial) || [],
);
// 覆盖和预计批次按物料身份合并，保留各 PO 批次自身的数量和来源。
const arrivalMaterials = computed(() => {
  const groups = new Map<string, { label: string; coverage: Unplanned[]; batches: Batch[] }>();
  const add = (item: Unplanned | Batch) => {
    const key = item.materialKey || JSON.stringify([item.materialName, item.colorName, item.specification, item.stockUnit]);
    if (!groups.has(key)) groups.set(key, { label: [item.materialName || ("materialCode" in item ? item.materialCode : "") || item.materialKey || "物料待核实", item.colorName, item.specification].filter(Boolean).join(" / "), coverage: [], batches: [] });
    return groups.get(key)!;
  };
  for (const item of (detail.value?.arrivalCoverage ?? detail.value?.arrivalUnplanned ?? []).filter(matchesMaterial)) add(item).coverage.push(item);
  for (const batch of batches.value) add(batch).batches.push(batch);
  return [...groups.values()];
});
function scopeLabel(group: { poNumber?: string; deliveryIndex?: number }) {
  return `${group.poNumber || "自主批次"}${group.deliveryIndex != null ? ` · 第${Number(group.deliveryIndex) + 1}批` : ""}`;
}
function supplyLabel(supply?: string) {
  return ({ customer: "客供", purchase: "自采", mixed: "混合" } as Record<string, string>)[supply || ""] || "供应方式待核实";
}
function groupRisks(doc: Doc, group: Group) {
  return (detail.value?.risks || []).filter(r => (r.documentId === doc.id || (!r.documentId && !!r.planId && r.planId === doc.planId)) && (!r.poNumber || r.poNumber === group.poNumber) && (r.deliveryIndex == null || r.deliveryIndex === group.deliveryIndex));
}
function unwrap<T>(response: unknown): T {
  const r = response as { code?: number; msg?: string; data: T };
  if (r.code && r.code !== 200) throw new Error(r.msg || "查询失败");
  return r.data;
}
async function list() {
  const seq = ++request;
  loading.value = true;
  error.value = "";
  try {
    const data = unwrap<{ rows: Row[]; total: number }>(
      await api.get("/production/workbench", {
        params: {
          keyword: keyword.value,
          sourceType: sourceType.value,
          poNumber: poSearch.value,
          focus: focus.value,
          page: page.value,
          size: size.value,
        },
      }),
    );
    if (seq === request) {
      rows.value = data.rows;
      total.value = data.total;
    }
  } catch (e) {
    if (seq === request) error.value = (e as Error).message || "查询失败";
  } finally {
    if (seq === request) loading.value = false;
  }
}
async function loadDetail() {
  if (!selected.value) return;
  const seq = ++request;
  loading.value = true;
  error.value = "";
  try {
    const data = unwrap<Detail>(
      await api.get(
        `/production/workbench/${encodeURIComponent(selected.value.sourceType)}/${encodeURIComponent(selected.value.orderId)}`,
        { params: { planId: planId.value, poNumber: poNumber.value } },
      ),
    );
    if (seq === request) detail.value = data;
  } catch (e) {
    if (seq === request) {
      detail.value = undefined;
      error.value = (e as Error).message || "查询失败";
    }
  } finally {
    if (seq === request) loading.value = false;
  }
}
function choose(row: Row) {
  activeSection.value = "plans";
  listScroll = window.scrollY;
  // 公共列表由表体滚动，离开前保留横纵位置。
  const body = listBody();
  tableScroll = { top: body?.scrollTop ?? 0, left: body?.scrollLeft ?? 0 };
  materialSearch.value = "";
  selected.value = row;
  planId.value = undefined;
  poNumber.value = undefined;
  detail.value = undefined;
  void loadDetail();
}
function back() {
  if (route.query.orderId) {
    void router.replace({ name: "ProductionPlanManage", query: {} });
    return;
  }
  ++request;
  selected.value = undefined;
  detail.value = undefined;
  error.value = "";
  void list().then(() => nextTick(() => {
    if (selected.value) return;
    const body = listBody();
    if (body) { body.scrollTop = tableScroll.top; body.scrollLeft = tableScroll.left; }
    window.scrollTo(0, listScroll);
  }));
}
function search() {
  page.value = 1;
  void list();
}
function changePage(p: number, nextSize: number) {
  page.value = p;
  size.value = nextSize;
  void list();
}
const documentUrl = ref("");
const documentFrame = ref<HTMLIFrameElement>();
function closeDocument() {
  // 原单可能有尚未保存的内容；关闭前统一询问，避免直接销毁编辑状态。
  Modal.confirm({ zIndex: 20011, title: "关闭单据？", content: "请确认已保存需要保留的修改，未保存内容将丢失。", okText: "关闭", cancelText: "继续办理", onOk: () => { documentUrl.value = ""; void loadDetail(); } });
}
function prepareDocumentFrame() {
  const doc = documentFrame.value?.contentDocument;
  if (!doc) return;
  const style = doc.createElement("style");
  style.textContent = ".layout > .sidebar, .layout > .main > :not(.content), .ai-floating-entry { display:none !important } .layout > .main > .content { padding: 12px !important }";
  doc.head.appendChild(style);
}
function open(name: string, query: Record<string, string | undefined>) {
  // 新建时沿用选中的 PO，查看已存原单则仅依照保存的编号定位。
  if (poNumber.value && (query.create || query.openOutput))
    query.poNumber = poNumber.value;
  documentUrl.value = router.resolve({ name, query }).href;
}
const sections = [
  { key: "demands", title: "物料需求", route: "MaterialDemandPlanManage" },
  { key: "arrivals", title: "到料进度", route: "ProductionArrivalPlans" },
  { key: "schedules", title: "工段排期", route: "ProductionSchedules" },
  { key: "outsourcing", title: "外协安排", route: "ProductionOutsourcing" },
] as const;
const tabs = [
  { key: "plans", title: "投产计划" },
  ...sections.slice(0, 3),
  { key: "tasks", title: "生产任务" },
  sections[3],
];
const visiblePlans = computed(
  () =>
    detail.value?.plans.filter((p) => !planId.value || p.id === planId.value) ??
    [],
);
function locateRisk(risk: Risk) {
  const code = risk.code;
  activeSection.value =
    code.includes("ARRIVAL")
      ? "arrivals"
      : code.includes("DEMAND")
        ? "demands"
        : code.includes("OUTSOURC")
          ? "outsourcing"
          : /SCHEDULE|SHIPPING|DELIVERY|STAGE|DUE/.test(code)
            ? "schedules"
            : "plans";
  const section = sections.find((s) => s.key === activeSection.value);
  if (section && risk.documentId && mayOpen(section.key)) {
    const doc = detail.value?.[section.key].find(
      (d) => d.id === risk.documentId,
    );
    if (doc) {
      openDoc(section.key, doc);
      return;
    }
  }
  if (risk.planId && detail.value?.plans.some((p) => p.id === risk.planId))
    planId.value = risk.planId;
}
function openDoc(key: string, doc: Doc) {
  if (key === "demands") open("MaterialDemandPlanManage", { planId: doc.id });
  else open(sections.find((s) => s.key === key)!.route, { workId: doc.id });
}
function create(key: string) {
  if (!selected.value) return;
  if (key === "demands")
    open(
      "MaterialDemandPlanManage",
      planId.value
        ? { openOutput: planId.value, sourceOrderId: selected.value.orderId }
        : { create: "1", orderId: selected.value.orderId },
    );
  else
    open(
      sections.find((s) => s.key === key)!.route,
      planId.value
        ? { create: "1", planId: planId.value }
        : { create: "1", orderId: selected.value.orderId },
    );
}
watch([planId, poNumber], () => {
  if (selected.value) void loadDetail();
});
// 路由定位变化时清空上一单，并丢弃旧请求的回包。
watch(
  () => [
    route.name,
    route.query.sourceType,
    route.query.orderId,
    route.query.planId,
    route.query.poNumber,
  ],
  ([name, source, id, plan, po]) => {
    if (name && name !== "ProductionPlanManage") return;
    const routeKey = JSON.stringify([source, id, plan, po]);
    if (routeKey === lastRouteKey) return;
    lastRouteKey = routeKey;
    activeSection.value = "plans";
    ++request;
    detail.value = undefined;
    error.value = "";
    materialSearch.value = "";
    if (typeof id === "string" && typeof source === "string") {
      selected.value = { orderId: id, sourceType: source, orderNo: "" };
      planId.value = typeof plan === "string" ? plan : undefined;
      poNumber.value = typeof po === "string" ? po : undefined;
      void loadDetail();
    } else {
      selected.value = undefined;
      planId.value = undefined;
      poNumber.value = undefined;
      void list();
    }
  },
  { immediate: true },
);
onActivated(() => {
  if (initialized) {
    if (selected.value) void loadDetail();
    else void list();
  }
  initialized = true;
});
</script>
<template>
  <div class="workbench">
    <a-modal :open="!!documentUrl" :z-index="20010" title="办理单据" :footer="null" :width="'96vw'" :style="{ top: '2vh', paddingBottom: '0' }" :mask-closable="false" :keyboard="false" @cancel="closeDocument">
      <iframe v-if="documentUrl" name="zy-production-document" ref="documentFrame" :src="documentUrl" title="办理生产单据" class="document-frame" @load="prepareDocumentFrame" />
    </a-modal>
    <a-button v-if="selected && !detail" class="detail-back" @click="back">返回订单总览</a-button>
    <a-alert v-if="error" type="error" show-icon :message="error"
      ><template #action
        ><a-button size="small" @click="selected ? loadDetail() : list()"
          >重试</a-button
        ><a-button
          v-if="selected && (planId || poNumber)"
          size="small"
          @click="
            planId = undefined;
            poNumber = undefined;
          "
          >清除范围</a-button
        ></template
      ></a-alert
    >
    <StandardListLayout v-if="!selected">
      <template #filters>
        <label class="zy-filter-field"><span>关键词</span><a-input v-model:value="keyword" placeholder="订单号、投产单号、客户" allow-clear @press-enter="search" /></label>
        <label class="zy-filter-field"><span>来源</span><a-select v-model:value="sourceType" style="width: 132px"><a-select-option value="">全部来源</a-select-option><a-select-option value="CUSTOMER_ORDER">客户订单</a-select-option><a-select-option value="SELF_ORDER">自主订单</a-select-option></a-select></label>
        <label class="zy-filter-field"><span>客户 PO</span><a-input v-model:value="poSearch" placeholder="客户 PO" allow-clear @press-enter="search" /></label>
        <label class="zy-filter-field"><span>进度</span><a-select v-model:value="focus" style="width: 150px" aria-label="进度与风险">
          <a-select-option value="">全部进度</a-select-option><a-select-option value="pending">待承接</a-select-option><a-select-option value="demand">待算料</a-select-option><a-select-option value="arrival">待安排到料</a-select-option><a-select-option value="schedule">待排期</a-select-option><a-select-option value="late">交期风险</a-select-option><a-select-option value="review">待复核</a-select-option><a-select-option value="risk">全部风险</a-select-option>
        </a-select></label>
      </template>
      <FoundationTable ref="listTable" page-toolbar storage-key="production_workbench" :columns="columns" :rows="tableRows" :loading="loading" :server-total="total" :server-page="page" :server-page-size="size" :action-width="80" :action-min-width="80" @page-change="changePage">
        <template #actions><a-button type="primary" :loading="loading" @click="search"><template #icon><SearchOutlined /></template>查询</a-button><a-button @click="keyword = ''; sourceType = ''; poSearch = ''; focus = ''; search()">重置</a-button></template>
        <template #cell="{ column, row }">
          <a v-if="column.key === 'orderNo'" @click="choose(row)">{{ row.orderNo }}</a>
          <span v-else-if="column.key === 'sourceType'">{{ row.sourceType === 'SELF_ORDER' ? '自主订单' : '客户订单' }}</span>
          <span v-else-if="column.key === 'customer'">{{ row.customerName || row.companyName || '—' }}</span>
          <span v-else-if="column.key === 'poNumbers'">{{ row.poNumbers?.join('、') || '—' }}</span>
          <span v-else-if="column.key === 'documents'">需求 {{ row.demandCount ?? 0 }} · 到料 {{ row.arrivalCount ?? 0 }} · 排期 {{ row.scheduleCount ?? 0 }} · 外协 {{ row.outsourcingCount ?? 0 }}</span>
          <span v-else-if="column.key === 'risks'" class="list-risk">{{ riskSummary(row.risks) }}</span>
          <span v-else>{{ row[column.key] ?? (column.key === 'planCount' ? 0 : '—') }}</span>
        </template>
        <template #action="{ row }"><a-button size="small" @click="choose(row)">进入</a-button></template>
      </FoundationTable>
    </StandardListLayout>
    <a-spin v-else class="detail-spin" :spinning="loading"
      ><template v-if="detail"
        ><div class="detail-shell"><div class="summary">
          <div class="summary-identity"><a-button @click="back">返回订单总览</a-button>
          <div>
            <span class="badge">{{
              selected.sourceType === "SELF_ORDER" ? "自主订单" : "客户订单"
            }}</span>
            <h3>{{ detail.order.orderNo }}</h3>
            <p>
              {{
                [detail.order.customerName, detail.order.companyName]
                  .filter(Boolean)
                  .join(" · ")
              }}　交期 {{ detail.order.dueDate || "—" }}
            </p>
          </div>
          </div>
          <div class="summary-numbers">
            <span
              >订单数量 <b>{{ detail.order.orderedTotal ?? "—" }}</b></span
            ><span
              >已承接 <b>{{ detail.order.committedTotal ?? "—" }}</b></span
            ><span
              >待承接 <b>{{ detail.order.pendingTotal ?? "—" }}</b></span
            >
          </div>
        </div>
        <div class="filters scope">
          <span>查看范围</span
          ><a-select
            v-model:value="planId"
            placeholder="全部投产计划"
            allow-clear
            style="min-width: 200px"
            ><a-select-option
              v-for="p in detail.plans"
              :key="p.id"
              :value="p.id"
              >{{ p.outputNo || p.planNo }}</a-select-option
            ></a-select
          ><a-select
            v-if="selected.sourceType !== 'SELF_ORDER'"
            v-model:value="poNumber"
            @change="planId = undefined"
            placeholder="全部 PO"
            allow-clear
            style="min-width: 180px"
            ><a-select-option
              v-for="po in detail.order.poNumbers"
              :key="po"
              :value="po"
              >{{ po }}</a-select-option
            ></a-select
          ><a-button
            @click="
              planId = undefined;
              poNumber = undefined;
            "
            >清除范围</a-button
          >
        </div>
        <div v-if="detail.risks?.length" class="risk risk-box">
          <strong>需要关注</strong
          ><button
            type="button"
            v-for="(risk, i) in detail.risks"
            :key="i"
            @click="locateRisk(risk)"
          >
            {{ risk.poNumber ? risk.poNumber + " · " : "" }}{{ risk.message
            }}{{
              risk.expectedDate && risk.comparisonDate
                ? "（" + risk.expectedDate + " / " + risk.comparisonDate + "）"
                : ""
            }}
          </button>
        </div>
        <nav class="section-tabs" aria-label="生产环节">
          <button
            type="button"
            v-for="tab in tabs"
            :key="tab.key"
            :aria-pressed="activeSection === tab.key"
            @click="activeSection = tab.key"
          >
            <span>{{ tab.title }}</span>
          </button>
        </nav>
        <div class="detail-content">
        <section v-show="activeSection === 'plans'" class="panel">
          <div class="panel-title"><div><span class="number">01</span><strong>投产计划</strong><small>承接范围与投产数量</small></div>
            <a-button v-if="detail.order.canPlan && can('production:plan:add')" type="primary" @click="open('OutputPlanManage', { create: '1', orderId: selected.orderId, sourceType: selected.sourceType })">新建投产计划</a-button>
          </div>
          <div v-for="p in visiblePlans" :key="p.id" class="work-card">
            <div class="card-heading"><strong><a @click="open('OutputPlanManage', { planId: p.id })">{{ p.outputNo || p.planNo }}</a></strong><span>{{ statusLabel(p.status) }}</span><span>承接 {{ p.committedTotal ?? '—' }} · 加裁 {{ p.extraTotal ?? '—' }} · 投产 {{ p.productionTotal ?? '—' }}</span><span>预计齐料 {{ p.materialReadyDate || '待核实' }}</span><a @click="planId = planId ? undefined : p.id">{{ planId ? '查看全部' : '只看本次' }}</a></div>
            <div v-for="(group, i) in p.groups" :key="i" class="group-block">
              <div class="group-heading"><strong>{{ scopeLabel(group) }}</strong><span>交期 {{ group.dueDate || '待核实' }} · 预计齐料 {{ group.materialDate || '待核实' }}</span><span>承接 {{ group.committedTotal ?? '—' }} · 加裁 {{ group.extraTotal ?? '—' }} · 投产 {{ group.productionTotal ?? '—' }}</span><span v-for="risk in group.materialRisks" :key="risk" class="risk">{{ risk }}</span></div>
              <div v-if="group.lines?.length" class="table-wrap"><table class="grid compact"><thead><tr><th>款号 / 款式</th><th>颜色</th><th>尺码</th><th>承接</th><th>加裁</th><th>投产</th></tr></thead><tbody><tr v-for="(line, j) in group.lines" :key="line.lineKey || j"><td>{{ [line.styleCode, line.styleName, line.setSpecName].filter(Boolean).join(' / ') || '待核实' }}<div v-for="(child, k) in (line.productionMode === 'single' ? [] : line.children)" :key="k" class="muted">子款 {{ [child.styleCode, child.styleName, child.colorName, child.sizeName].filter(Boolean).join(' / ') || '待核实' }}<span v-if="child.quantity"> · {{ child.quantity }} 件/套</span></div></td><td>{{ line.colorName || line.setSpecColorName || '—' }}</td><td>{{ line.sizeName || line.setSpecSizeName || '—' }}</td><td>{{ line.committed ?? '—' }}</td><td>{{ line.extra ?? '—' }}</td><td>{{ line.production ?? '—' }}</td></tr></tbody></table></div>
              <div v-else class="subrow">规格明细待核实，请打开投产单查看。</div>
            </div>
            <div v-if="!p.groups?.length" class="subrow">批次范围待核实，请打开投产单查看。</div>
            <div class="related-actions">关联：<a v-for="section in sections" :key="section.key" @click="planId = p.id; activeSection = section.key">{{ section.title }} {{ p[({ demands: 'demandCount', arrivals: 'arrivalCount', schedules: 'scheduleCount', outsourcing: 'outsourcingCount' } as const)[section.key]] ?? 0 }}</a></div>
          </div>
          <div v-if="!visiblePlans.length" class="empty-next">暂无投产计划。请核对订单后新建投产计划。</div>
        </section>
        <div v-if="activeSection === 'demands'">
          <WorkbenchDemand :detail="detail" :plan-id="planId" :po-number="poNumber" :can-create="!!mayCreate('demands')" @open="openDoc('demands', $event)" @create="create('demands')" />
        </div>
        <section v-show="activeSection === 'arrivals'" class="panel">
          <div class="panel-title"><div><span class="number">03</span><strong>到料进度</strong><small>预计安排与分配</small></div><a-button v-if="mayCreate('arrivals')" type="primary" @click="create('arrivals')">新建到料计划</a-button></div>
          <div class="subrow">实际收货及分配请到 <a @click="activeSection = 'tasks'">生产任务</a> 办理，预计安排不代表实收。</div>
          <a-input v-model:value="materialSearch" class="material-filter" placeholder="筛选物料、颜色或规格" allow-clear />
          <div v-for="(material, i) in arrivalMaterials" :key="i" class="work-card">
            <div class="card-heading"><strong>{{ material.label }}</strong></div>
            <div v-if="material.coverage.length" class="table-wrap"><table class="grid compact"><thead><tr><th>范围 / 口径</th><th>客供</th><th>自采</th><th>混合</th><th>需求</th><th>已排</th><th>未排</th></tr></thead><tbody><tr v-for="(item, j) in material.coverage" :key="j"><td>{{ scopeLabel(item) }} / {{ item.orderBased ? '订单口径' : '投产口径' }}</td><td>{{ item.customerQuantity ?? '—' }}</td><td>{{ item.purchaseQuantity ?? '—' }}</td><td>{{ item.mixedQuantity ?? '—' }}</td><td>{{ item.requiredQuantity ?? '—' }} {{ item.stockUnit }}</td><td>{{ item.scheduledQuantity ?? '—' }}</td><td>未排 {{ item.unplannedQuantity ?? '—' }}</td></tr></tbody></table></div>
            <div v-if="material.batches.length" class="table-wrap"><table class="grid compact"><thead><tr><th>到料单</th><th>供应方式</th><th>工段</th><th>预计日期</th><th>预计数量</th><th>分配范围</th><th>实收</th></tr></thead><tbody><tr v-for="(batch, j) in material.batches" :key="j"><td><a v-if="mayOpen('arrivals')" @click="open('ProductionArrivalPlans', { workId: batch.workId })">{{ batch.workNo }}</a><span v-else>{{ batch.workNo }}</span></td><td>{{ supplyLabel(batch.supply) }}</td><td>{{ batch.stageName || '工段待核对' }}</td><td>{{ batch.expectedDate || '待排期' }}</td><td>{{ batch.expectedQuantity ?? '—' }} {{ batch.stockUnit }}</td><td>{{ batch.allocations?.map(a => `${scopeLabel(a)}: ${a.quantity ?? '待核实'}`).join('、') || '未分配' }}<template v-if="batch.unallocatedQuantity != null"> · 未分配 {{ batch.unallocatedQuantity }}</template></td><td>实收 {{ batch.actualQuantity == null ? '待回传' : batch.actualQuantity }} {{ batch.actualDate || '' }}</td></tr></tbody></table></div>
          </div>
          <div v-for="history in detail.arrivals.filter(d => d.sourceChanged)" :key="history.id" class="subrow"><a v-if="mayOpen('arrivals')" @click="openDoc('arrivals', history)">{{ history.workNo }}</a><span v-else>{{ history.workNo }}</span> · 来源已变，待复核，未计入当前安排</div>
          <div v-if="!arrivalMaterials.length" class="empty-next">{{ materialSearch ? '没有匹配的物料，请调整筛选。' : '暂无到料安排，请先核对需求并安排预计到料。' }}<div v-if="!materialSearch && !planId && detail.plans.length" class="plan-choices">选择投产：<span v-for="p in detail.plans" :key="p.id"><a @click="planId = p.id">{{ p.outputNo || p.planNo }}</a>（{{ statusLabel(p.status) }}）</span></div></div>
        </section>
        <section v-show="activeSection === 'schedules'" class="panel">
          <div class="panel-title"><div><span class="number">04</span><strong>工段排期</strong></div><a-button v-if="mayCreate('schedules') && planId" type="primary" @click="create('schedules')">新建工段排期</a-button></div>
          <div v-for="doc in detail.schedules" :key="doc.id" class="work-card"><div class="card-heading"><a v-if="mayOpen('schedules')" @click="openDoc('schedules', doc)">{{ doc.workNo || doc.planNo }}</a><span v-else>{{ doc.workNo || doc.planNo }}</span><span>{{ statusLabel(doc.status) }}</span></div>
            <div v-if="doc.groups?.length" class="table-wrap"><table class="grid compact"><thead><tr><th>PO / 批次</th><th>工段与起止</th><th>预计发货</th><th>交期</th><th>预计齐料</th><th>风险</th></tr></thead><tbody><tr v-for="(group, i) in doc.groups" :key="i"><td>{{ scopeLabel(group) }}</td><td><div v-for="stage in group.stages" :key="stage.key">{{ stage.name }}：{{ stage.start || '待排' }} ～ {{ stage.end || '待排' }}</div><span v-if="!group.stages?.length">尚未安排工段</span></td><td>{{ group.shippingDate || '待排' }}</td><td>{{ group.dueDate || '待核实' }}</td><td>{{ group.materialDate || '待核实' }}</td><td class="risk">{{ groupRisks(doc, group).map(r => r.message).join('；') || '—' }}</td></tr></tbody></table></div>
            <div v-else class="subrow">暂无批次排期，请打开原单核对。</div>
          </div><div v-if="!detail.schedules.length" class="empty-next">暂无工段排期。{{ planId ? '请新建排期并安排各工段。' : '请选择投产计划，再新建排期。' }}<div v-if="!planId && detail.plans.length" class="plan-choices">选择投产：<span v-for="p in detail.plans" :key="p.id"><a @click="planId = p.id">{{ p.outputNo || p.planNo }}</a>（{{ statusLabel(p.status) }}）</span></div></div>
        </section>
        <section v-if="activeSection === 'tasks'">
          <ProductionTaskPanel @select-plan="planId = $event" :order-id="selected.orderId" :source-type="selected.sourceType" :plan-id="planId" :po-number="poNumber" :schedules="detail.schedules" :plans="detail.plans" @refresh="loadDetail" @goto-schedule="activeSection = 'schedules'" />
        </section>
        <section v-show="activeSection === 'outsourcing'" class="panel"><div class="panel-title"><div><span class="number">06</span><strong>外协安排</strong></div><a-button v-if="mayCreate('outsourcing') && planId" type="primary" @click="create('outsourcing')">新建外协安排</a-button></div>
          <div v-for="doc in detail.outsourcing" :key="doc.id" class="work-card"><div class="card-heading"><a v-if="mayOpen('outsourcing')" @click="openDoc('outsourcing', doc)">{{ doc.workNo || doc.planNo }}</a><span v-else>{{ doc.workNo || doc.planNo }}</span><strong>{{ doc.vendor || '厂家待定' }}</strong><span>{{ statusLabel(doc.status) }}</span></div>
            <div v-if="doc.groups?.length" class="table-wrap"><table class="grid compact"><thead><tr><th>PO / 批次</th><th>范围</th><th>工段 / 工序</th><th>规格</th><th>数量</th><th>发出</th><th>回厂</th><th>交期</th><th>风险</th></tr></thead><tbody><template v-for="(group, i) in doc.groups" :key="i"><tr v-for="(item, j) in group.outsourcing" :key="j"><td>{{ scopeLabel(group) }}</td><td>{{ item.scope || '待核实' }}</td><td>{{ item.operation || item.stageKey || '待核实' }}</td><td>{{ item.lineKey || '全部 / 待核实' }}</td><td>{{ item.quantity ?? '待定' }}</td><td>{{ item.dispatchDate || '待定' }}</td><td>{{ item.returnDate || '待定' }}</td><td>{{ group.dueDate || '待核实' }}</td><td class="risk">{{ groupRisks(doc, group).map(r => r.message).join('；') || '—' }}</td></tr><tr v-if="!group.outsourcing?.length"><td>{{ scopeLabel(group) }}</td><td colspan="8">暂无外协明细，请打开原单核对。</td></tr></template></tbody></table></div><div v-else class="subrow">暂无批次范围，请打开原单核对。</div></div>
          <div v-if="!detail.outsourcing.length" class="empty-next">暂无外协安排。{{ planId ? '如需外协，请新建安排。' : '如需外协，请先选择投产计划。' }}<div v-if="!planId && detail.plans.length" class="plan-choices">选择投产：<span v-for="p in detail.plans" :key="p.id"><a @click="planId = p.id">{{ p.outputNo || p.planNo }}</a>（{{ statusLabel(p.status) }}）</span></div></div>
        </section>
        </div></div>
      </template></a-spin
    >
  </div>
</template>
<style scoped>
.work-card { border: 1px solid #e6ebf2; border-radius: 4px; margin: 10px 0; }
.card-heading, .group-heading, .stage-list, .related-actions { display:flex; align-items:center; gap:16px; flex-wrap:wrap; padding:8px 12px; }
.card-heading { background:#f7f9fc; }
.group-block { border-top:1px solid #edf0f5; }
.group-heading { color:#596a7e; }
.stage-list { padding-top:0; color:#596a7e; }
.related-actions { border-top:1px solid #edf0f5; }
.empty-next { padding:20px 12px; color:#66778a; }
.plan-choices { display:flex; flex-wrap:wrap; gap:12px; margin-top:10px; }
.compact th, .compact td { padding:6px 12px; }
.document-frame { width:100%; height:calc(96vh - 68px); border:0; display:block; }
.section-tabs {
  display: flex;
  background: white;
  gap: 20px;
  padding: 0 16px;
  overflow: auto;
  margin-top: 4px;
  border-bottom: 1px solid #e6ebf2;
}
.section-tabs button {
  background: transparent;
  color: #33415c;
  border: none;
  border-bottom: 3px solid transparent;
  padding: 12px 4px;
  cursor: pointer;
  white-space: nowrap;
}
.section-tabs button[aria-pressed="true"] {
  color: #1e5eff;
  border-color: currentColor;
  font-weight: 600;
}
.grid .risk {
  white-space: normal;
  min-width: 140px;
}

.table-wrap {
  overflow-x: auto;
  background: #fff;
}
.grid {
  border-collapse: collapse;
  width: 100%;
  white-space: nowrap;
}
.grid th,
.grid td {
  padding: 10px 12px;
  border-bottom: 1px solid #edf0f5;
  text-align: left;
}
.grid th {
  background: #f7f9fc;
  color: #738095;
  font-weight: 500;
}
.material-filter {
  max-width: 240px;
  margin: 12px 0;
}
.workbench {
  height: 100%;
  min-height: 0;
  display: flex;
  flex-direction: column;
  color: #263445;
}
.workbench > .std-page { flex: 1; min-height: 0; }
.detail-back { align-self: flex-start; margin: 12px 0; }
.detail-spin { flex: 1; min-height: 0; }
.detail-spin :deep(.ant-spin-container) { height: 100%; min-height: 0; }
.detail-shell { height: 100%; min-height: 0; display: flex; flex-direction: column; }
.detail-content { flex: 1; min-height: 0; overflow: auto; }
.list-risk { white-space: normal; color: #b76a00; }
.heading,
.card-top,
.panel-title,
.summary,
.doc,
.filters {
  display: flex;
  align-items: center;
  gap: 16px;
}
.heading {
  justify-content: space-between;
  margin-bottom: 22px;
}
.heading h2 {
  margin: 4px 0;
  font-size: 18px;
}
.heading p,
.muted,
.summary p {
  color: #8491a2;
  margin: 4px 0;
}
.filters {
  background: #fff;
  padding: 16px;
  margin-bottom: 16px;
  border: 1px solid #e8edf4;
  border-radius: 6px;
}
.filters .ant-input-affix-wrapper {
  max-width: 230px;
}
.badge {
  background: #edf3ff;
  color: #1e5eff;
  padding: 3px 8px;
  border-radius: 4px;
  font-size: 12px;
}
.arrow {
  margin-left: auto;
  color: #1e5eff;
}
.metrics,
.summary-numbers {
  display: flex;
  gap: 20px;
  margin-top: 8px;
  color: #8591a1;
}
.metrics span,
.summary-numbers span {
  display: flex;
  flex-direction: column;
  gap: 3px;
}
.metrics b,
.summary-numbers b {
  color: #263445;
  font-size: 18px;
}
.summary {
  justify-content: space-between;
  background: #fff;
  padding: 10px 12px;
  border: 1px solid #e8edf4;
  border-radius: 6px;
  margin-bottom: 6px;
}
.summary h3 {
  display: inline-block;
  margin: 0 0 0 10px;
}
.summary-identity { display: flex; align-items: center; gap: 12px; }
.summary-numbers {
  margin: 0;
}
.scope { padding: 8px 12px; margin-bottom: 4px; }
.scope span {
  font-weight: 600;
}
.panel {
  background: #fff;
  border: 1px solid #e6ebf2;
  border-radius: 6px;
  margin: 6px 0;
  padding: 0 12px 12px;
}
.panel-title {
  justify-content: space-between;
  border-bottom: 1px solid #edf0f5;
  padding: 14px 0;
}
.panel-title strong {
  font-size: 16px;
}
.panel-title small {
  color: #97a2b1;
  margin-left: 12px;
}
.number {
  color: #1e5eff;
  background: #edf3ff;
  padding: 5px 7px;
  border-radius: 4px;
  margin-right: 10px;
  font-weight: 700;
}
.doc {
  padding: 12px 4px;
  border-bottom: 1px solid #f1f3f6;
  flex-wrap: wrap;
}
.doc span,
.subrow {
  color: #788799;
}
.subrow {
  padding: 6px 16px;
  font-size: 13px;
}
.risk {
  color: #b76a00;
  font-size: 13px;
  margin-top: 10px;
}
.risk-box button {
  background: none;
  color: inherit;
  cursor: pointer;
  border: none;
  padding: 0;
  text-decoration: underline dotted;
  text-underline-offset: 3px;
}
.risk-box {
  background: #fff8e8;
  padding: 12px;
  display: flex;
  gap: 16px;
  flex-wrap: wrap;
}
.ant-pagination {
  margin-top: 16px;
  text-align: right;
}
@media (max-width: 800px) {
  .workbench {
    padding: 12px;
  }
  .filters,
  .summary,
  .metrics,
  .summary-numbers {
    flex-wrap: wrap;
    gap: 12px;
  }
  .heading p {
    display: none;
  }
}
</style>
