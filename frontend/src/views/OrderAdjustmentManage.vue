<!--
修改标记：ZY-ERP-20261221-公共订单调整，接入任务交接和办结结果
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-21
最近测试时间：2026-12-21
测试人员：Codex
测试状态：隔离回归范围见公共订单调整任务记录
文件版本：1.0.0
文件用途：订单调整管理。
功能目的：按原订单预览、保存和办理。
设计思路：客户订单和自主订单使用统一的调整单契约。
实现方法：复用公共权限、请求和列表组件，按单展示处理结果。
关键约束：每单独立处理，修改后重新预览。
依赖与引用：Docs/规范/前端规范.md；frontend/src/api/orderAdjustment.ts
初始开发人员：JY
初始开发时间：2026-12-19
当前责任人：JY
最近修改人员：JY
AI辅助工具：Codex
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-公共订单调整
最近测试时间：2026-12-19
测试人员：JY（Codex 辅助）
测试状态：本轮前端验证进行中，结果见交付记录。
测试范围与记录位置：Docs/项目记录/功能实现状态.md
-->
<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { message, Modal } from "ant-design-vue";
import DatePicker from "ant-design-vue/es/date-picker";
import StandardListLayout from "../components/StandardListLayout.vue";
import FoundationTable from "../components/FoundationTable.vue";
import StandardPicker from "../components/StandardPicker.vue";
import { can } from "../utils/perms";
import { foundationError } from "../utils/foundation";
import {
  adjustmentApi,
  type SourceType,
  type Source,
  type SourceRow,
  type DraftInput,
  type Preview,
  type Detail,
  type MyTask,
  type Resolution,
  type Handover,
} from "../api/orderAdjustment";
type Work = {
  source: Source;
  draft: DraftInput;
  preview?: Preview;
  previewKey?: string;
  sourceChanged?: boolean;
};
const route = useRoute(),
  router = useRouter(),
  busy = ref(false),
  rows = ref<Detail[]>([]),
  total = ref(0),
  page = ref(1),
  pageSize = ref(20);
const filter = ref({ batchNo: "", status: undefined as string | undefined });
const checked = ref<string[]>([]),
  batchMessages = ref<{ id: string; error?: string }[]>([]),
  batchReason = ref("");
const detail = ref<Detail>(),
  works = ref<Work[]>([]),
  candidates = ref<SourceRow[]>([]),
  selected = ref<string[]>([]),
  pickerOpen = ref(false);
const selectedRows = ref<Record<string, SourceRow>>({});
const taskMode = ref(false),
  taskRows = ref<(MyTask & { id: string })[]>([]),
  taskTotal = ref(0),
  taskPage = ref(1),
  taskPageSize = ref(20);
const unassignedMode = ref(false),
  assignmentTask = ref<{ taskId: string; ownerId?: string | null }>(),
  pickerPeopleOpen = ref(false),
  pickedPerson = ref<string[]>([]),
  people = ref<
    {
      id: string;
      name: string;
      orgId: string;
      searchText: string;
      disabled: boolean;
    }[]
  >([]),
  peoplePage = ref(1),
  peopleTotal = ref(0),
  peopleKeyword = ref(""),
  peopleError = ref("");
const taskStatus = ref<"OPEN" | "DONE">("OPEN"),
  taskToResolve = ref<{
    taskId: string;
    targetNo?: string;
    message?: string;
    detailId?: string;
    targetChanges?: MyTask["targetChanges"];
  }>(),
  resolutionMode = ref<Resolution["mode"]>(),
  taskResolution = ref("");
const taskColumns = [
  { key: "adjustmentNo", title: "来源调整单号", width: 170 },
  { key: "targetType", title: "下游类型", width: 130 },
  { key: "targetNo", title: "下游单号", width: 170 },
  { key: "taskStatus", title: "状态", width: 135 },
  { key: "message", title: "处理事项", width: 240 },
  { key: "resolution", title: "处理结果", width: 240 },
  { key: "createdAt", title: "创建时间", width: 170 },
];
const sourceType = ref<SourceType>(
    can("order:customer-order:list") ? "CUSTOMER_ORDER" : "SELF_ORDER",
  ),
  keyword = ref(""),
  sourcePage = ref(1),
  sourceTotal = ref(0);
const results = ref<
    { sourceType: SourceType; orderId: string; id?: string; error?: string }[]
  >([]),
  resultBatch = ref(""),
  reviewReason = ref(""),
  voidReason = ref("");
let pendingBatch: { payload: string; requestId: string } | undefined;
// 同一请求在网络失败后复用标识；局域网 HTTP 使用 getRandomValues。
function batchRequestId(orders: DraftInput[]) {
  const payload = JSON.stringify(orders);
  if (pendingBatch?.payload === payload) return pendingBatch.requestId;
  const bytes = new Uint8Array(16);
  crypto.getRandomValues(bytes);
  bytes[6] = (bytes[6]! & 0x0f) | 0x40;
  bytes[8] = (bytes[8]! & 0x3f) | 0x80;
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join(
    "",
  );
  const requestId = `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
  pendingBatch = { payload, requestId };
  return requestId;
}
const states: Record<string, string> = {
  DRAFT: "草稿",
  PENDING: "待审核",
  RETURNED: "已退回",
  EFFECTIVE: "已生效",
  VOIDED: "已作废",
};
const types: Record<SourceType, string> = {
  CUSTOMER_ORDER: "客户订单",
  SELF_ORDER: "自主订单",
};
const permission = (action: string) => can("order:order-adjustment:" + action);
const sourcePermission = (type: SourceType) =>
  can(
    type === "CUSTOMER_ORDER"
      ? "order:customer-order:list"
      : "order:self-order:list",
  );
const sourceOptions = computed(() =>
  (Object.entries(types) as [SourceType, string][])
    .filter(([type]) => sourcePermission(type))
    .map(([value, label]) => ({ value, label })),
);
const isOwner = computed(() => detail.value?.canMaintain === true);
const columns = [
  { key: "adjustmentNo", title: "调整单号", width: 170 },
  { key: "batchNo", title: "调整批次号", width: 170 },
  { key: "orderNo", title: "原订单号", width: 170 },
  { key: "sourceType", title: "来源", width: 110 },
  { key: "status", title: "状态", width: 100 },
  { key: "reason", title: "调整原因", width: 220 },
];
const sourceKey = (s: SourceRow) => `${s.sourceType}:${s.orderId}`;
const allPreviewed = computed(
  () =>
    works.value.length > 0 &&
    works.value.every(
      (w) => w.preview?.canCreate && w.previewKey === JSON.stringify(w.draft),
    ),
);
async function run(fn: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true;
  try {
    await fn();
  } catch (e) {
    message.error(foundationError(e));
  } finally {
    busy.value = false;
  }
}
async function load() {
  const r = await adjustmentApi.list({
    pageNum: page.value,
    pageSize: pageSize.value,
    ...filter.value,
  });
  rows.value = r.rows;
  total.value = r.total;
}
async function loadTasks() {
  const result = await (
    unassignedMode.value ? adjustmentApi.unassigned : adjustmentApi.myTasks
  )({
    ...(unassignedMode.value ? {} : { status: taskStatus.value }),
    pageNum: taskPage.value,
    pageSize: taskPageSize.value,
  });
  taskRows.value = result.rows.map((task) => ({
    ...task,
    id: String(task.taskId),
  }));
  taskTotal.value = result.total;
}
function changeTaskPage(pageNumber: number, size: number) {
  taskPage.value = pageNumber;
  taskPageSize.value = size;
  void run(loadTasks);
}
async function finishMyTask() {
  const task = taskToResolve.value;
  if (!task || !resolutionMode.value || !taskResolution.value.trim()) {
    message.warning("请选择办结方式并填写依据");
    return;
  }
  const proof = {
    mode: resolutionMode.value,
    reason: taskResolution.value.trim(),
  };
  if (task.detailId)
    detail.value = await adjustmentApi.resolveTask(
      task.detailId,
      task.taskId,
      proof,
    );
  else await adjustmentApi.resolveMyTask(task.taskId, proof);
  taskToResolve.value = undefined;
  message.success("处理结果已记录");
  if (!task.detailId) await loadTasks();
}
async function loadPeople() {
  if (!assignmentTask.value) return;
  peopleError.value = "";
  try {
    const result = await adjustmentApi.candidates(assignmentTask.value.taskId, {
      pageNum: peoplePage.value,
      pageSize: 20,
      keyword: peopleKeyword.value,
    });
    people.value = result.rows.map((row) => ({
      id: String(row.userId),
      name: row.name
        ? `${row.name}${row.jobNo ? ` · 工号 ${row.jobNo}` : ""}`
        : row.jobNo
          ? `工号 ${row.jobNo}`
          : `未命名 · ID ${row.userId}`,
      orgId: "",
      searchText: [row.name, row.jobNo].filter(Boolean).join(" "),
      disabled: false,
    }));
    peopleTotal.value = result.total;
  } catch (e) {
    peopleError.value = foundationError(e);
    people.value = [];
    peopleTotal.value = 0;
  }
}
const replacement = ref<{
  taskId: string;
  expectedId: string;
  oldNo: string;
  newNo: string;
}>();
async function bindReplacement() {
  const link = replacement.value;
  if (!link || !link.newNo.trim() || !detail.value) return;
  const result = await adjustmentApi.linkReplacement(
    link.taskId,
    link.expectedId,
    link.newNo.trim(),
  );
  replacement.value = undefined;
  message.success(
    result.taskStatus === "DONE" ? "已关联并核销" : "已关联，待审核并核对目标",
  );
  await open(detail.value.id);
}
type Assignment = Pick<MyTask, "taskId" | "ownerId">;
const handover = ref<{ task: Assignment; record: Handover }>(),
  reasonForTransfer = ref(""),
  registering = ref(false);
function taskLabel(status?: string, outcome?: MyTask["taskOutcome"]) {
  if (outcome)
    return {
      MERGED: "已并入后续调整",
      AUTO_VERIFIED: "已自动核销",
      MANUAL: "人工办结",
    }[outcome];
  return status === "OPEN" ? "待处理" : status === "DONE" ? "已完成" : "—";
}
async function showHandover(task: Assignment) {
  reasonForTransfer.value = "";
  handover.value = { task, record: await adjustmentApi.handover(task.taskId) };
}
async function revoke() {
  const current = handover.value;
  if (!current?.record.id) return;
  await adjustmentApi.revokeHandover(current.task.taskId, current.record.id);
  handover.value = undefined;
  message.success("已撤销交接，既有任务的办理人保持不变");
}
async function openAssignment(
  task: {
    taskId: string;
    ownerId?: string | null;
  },
  transfer = false,
) {
  registering.value = transfer;
  assignmentTask.value = task;
  pickedPerson.value = [];
  peopleKeyword.value = "";
  peoplePage.value = 1;
  pickerPeopleOpen.value = true;
  await loadPeople();
}
async function assignSelected(ids: string[]) {
  if (!assignmentTask.value || !ids.length || busy.value) return;
  busy.value = true;
  try {
    if (registering.value) {
      // 交接登记和当前任务改派在同一事务完成，普通分配只改变本次任务。
      await adjustmentApi.registerHandover(
        assignmentTask.value.taskId,
        ids[0]!,
        assignmentTask.value.ownerId || null,
        reasonForTransfer.value.trim(),
      );
      handover.value = undefined;
    } else
      await adjustmentApi.assignTask(
        assignmentTask.value.taskId,
        ids[0]!,
        assignmentTask.value.ownerId || null,
      );
    pickerPeopleOpen.value = false;
    assignmentTask.value = undefined;
    message.success("办理人已更新");
    if (taskMode.value) await loadTasks();
    else if (detail.value) await open(detail.value.id);
  } catch (e) {
    message.error(foundationError(e));
  } finally {
    busy.value = false;
  }
}
async function listSources() {
  if (!sourcePermission(sourceType.value)) {
    message.warning("没有可查询的订单来源权限");
    return;
  }
  const r = await adjustmentApi.sources({
    sourceType: sourceType.value,
    keyword: keyword.value,
    pageNum: sourcePage.value,
    pageSize: 20,
  });
  candidates.value = r.rows;
  sourceTotal.value = r.total;
  pickerOpen.value = true;
}
function setPage(p: number, s: number) {
  checked.value = [];
  page.value = p;
  pageSize.value = s;
  void run(load);
}
async function addSource(type: SourceType, id: string) {
  if (!sourcePermission(type)) {
    message.warning("没有该来源订单的查看权限");
    return;
  }
  if (
    works.value.some(
      (w) => w.source.sourceType === type && String(w.source.orderId) === id,
    )
  )
    return;
  const source = await adjustmentApi.source(type, id);
  works.value.push({
    source,
    draft: {
      sourceType: type,
      orderId: source.orderId,
      sourceRevision: source.sourceRevision,
      reason: "",
      customerConfirmation: "",
      changes: [],
    },
  });
}
// 每条勾选独立更新，切换来源或分页卸载复选框时不丢失其他页的选择。
function setSelected(row: SourceRow, checked: boolean) {
  const key = sourceKey(row);
  if (checked) {
    if (!selected.value.includes(key)) selected.value.push(key);
    selectedRows.value[key] = row;
  } else {
    selected.value = selected.value.filter((value) => value !== key);
    delete selectedRows.value[key];
  }
}
async function addSelected() {
  const failures: string[] = [];
  for (const key of selected.value) {
    const row = selectedRows.value[key];
    if (!row) continue;
    try {
      await addSource(row.sourceType, String(row.orderId));
    } catch (e) {
      failures.push(key);
      message.error(`${row.orderNo}：${foundationError(e)}`);
    }
  }
  selected.value = failures;
  selectedRows.value = Object.fromEntries(
    failures.map((key) => [key, selectedRows.value[key]!]),
  );
  pickerOpen.value = failures.length > 0;
}
// 范围键同时包含来源和原单，避免同号订单或不同订单的同序 PO 互相覆盖。
const commonFields = ref<{
  reason: string;
  date: string;
  selected: string[];
}>();
function scopeIdentity(w: Work, scopeKey: string) {
  return JSON.stringify([sourceKey(w.source), scopeKey]);
}
function applyCommon() {
  const fields = commonFields.value;
  if (
    !fields ||
    !fields.selected.length ||
    (!fields.reason.trim() && !fields.date)
  )
    return;
  for (const w of works.value) {
    for (const scope of w.source.scopes) {
      if (!fields.selected.includes(scopeIdentity(w, scope.scopeKey))) continue;
      if (fields.reason.trim()) w.draft.reason = fields.reason.trim();
      if (fields.date)
        changeDate(
          w,
          scope.scopeKey,
          fields.date === scope.beforeDate ? "" : fields.date,
        );
    }
  }
  commonFields.value = undefined;
}
function changeDate(w: Work, scopeKey: string, value: string) {
  w.draft.changes = w.draft.changes.filter(
    (c) => !(c.scopeKey === scopeKey && !c.lineKey),
  );
  if (value) w.draft.changes.push({ scopeKey, afterDate: value });
}
function changeQuantity(
  w: Work,
  scopeKey: string,
  lineKey: string,
  value: number | null,
) {
  w.draft.changes = w.draft.changes.filter(
    (c) => !(c.scopeKey === scopeKey && c.lineKey === lineKey),
  );
  if (value !== null && value !== undefined)
    w.draft.changes.push({ scopeKey, lineKey, afterQuantity: value });
}
function dateValue(w: Work, key: string) {
  return (
    w.draft.changes.find((c) => c.scopeKey === key && !c.lineKey)?.afterDate ||
    ""
  );
}
function quantityValue(w: Work, scopeKey: string, lineKey: string) {
  return w.draft.changes.find(
    (c) => c.scopeKey === scopeKey && c.lineKey === lineKey,
  )?.afterQuantity;
}
async function preview(w: Work) {
  w.preview = undefined;
  w.previewKey = undefined;
  const input = JSON.stringify(w.draft),
    result = await adjustmentApi.preview(JSON.parse(input));
  if (input === JSON.stringify(w.draft)) {
    w.preview = result;
    w.previewKey = input;
  }
}
async function save() {
  if (!allPreviewed.value) {
    message.warning("请先逐单预览当前变更");
    return;
  }
  if (detail.value) {
    const w = works.value[0]!;
    detail.value = await adjustmentApi.update(
      detail.value.id,
      detail.value.revision,
      w.draft,
    );
    works.value = [];
    message.success("调整单已保存");
    await load();
    return;
  }
  const orders = works.value.map((w) => w.draft);
  const r = await adjustmentApi.batch(batchRequestId(orders), orders);
  pendingBatch = undefined;
  results.value = r.results;
  resultBatch.value = r.batchNo;
  const done = new Set(
    r.results
      .filter((x) => x.id && !x.error)
      .map((x) => `${x.sourceType}:${x.orderId}`),
  );
  works.value = works.value.filter(
    (w) => !done.has(`${w.source.sourceType}:${w.source.orderId}`),
  );
  await load();
}
async function batchAction(action: "submit" | "approve" | "return") {
  const selectedRows = rows.value.filter((r) =>
    checked.value.includes(String(r.id)),
  );
  if (!selectedRows.length) return;
  if (action === "return" && !batchReason.value.trim()) {
    message.warning("请填写批量退回原因");
    return;
  }
  const orders = selectedRows.map((r) => ({ id: r.id, revision: r.revision }));
  const result =
    action === "submit"
      ? await adjustmentApi.batchSubmit(orders)
      : await adjustmentApi.batchDecision(orders, action, batchReason.value);
  batchMessages.value = result.results;
  // 成功项从勾选中移除，失败项保留以便修正后重试。
  checked.value = result.results
    .filter((item) => item.error)
    .map((item) => String(item.id));
  await load();
}
async function open(id: string) {
  detail.value = await adjustmentApi.detail(id);
  works.value = [];
  reviewReason.value = "";
}
async function edit() {
  if (!detail.value) return;
  const d = detail.value,
    source = await adjustmentApi.source(d.sourceType, String(d.orderId));
  const stale = source.sourceRevision !== d.sourceRevision;
  // 原单版本变化后，旧的数量、日期和客户确认均不能直接套到新版本。
  if (stale)
    message.warning(
      "原订单已更新，请重新选择调整项并重新预览；原调整原因已保留。",
    );
  works.value = [
    {
      source,
      sourceChanged: stale,
      draft: {
        sourceType: d.sourceType,
        orderId: d.orderId,
        sourceRevision: source.sourceRevision,
        reason: d.reason,
        customerConfirmation: stale ? "" : d.customerConfirmation,
        changes: stale
          ? []
          : d.changes.map((c) => ({
              scopeKey: c.scopeKey,
              ...(c.lineKey
                ? { lineKey: c.lineKey, afterQuantity: c.afterQuantity }
                : { afterDate: c.afterDate }),
            })),
      },
    },
  ];
}
async function voidDraft() {
  if (!detail.value || !voidReason.value.trim()) {
    message.warning("请填写作废原因");
    return;
  }
  detail.value = await adjustmentApi.voidDraft(
    detail.value.id,
    detail.value.revision,
    voidReason.value.trim(),
  );
  voidReason.value = "";
  message.success("调整单已作废");
  await load();
}
async function transition(action: "submit" | "approve" | "return") {
  if (!detail.value) return;
  const d = detail.value;
  if (action === "return" && !reviewReason.value.trim()) {
    message.warning("请填写退回原因");
    return;
  }
  detail.value =
    action === "submit"
      ? await adjustmentApi.submit(d.id, d.revision)
      : await adjustmentApi.decision(
          d.id,
          d.revision,
          action,
          reviewReason.value,
        );
  message.success("操作成功");
  await load();
}
function leaveEditor() {
  Modal.confirm({
    title: "放弃未保存的调整？",
    content: "本次输入尚未保存，返回后将丢失。",
    okText: "放弃并返回",
    cancelText: "继续编辑",
    onOk: () => {
      works.value = [];
    },
  });
}
async function followRoute() {
  if (
    route.query.tab === "unassigned" &&
    permission("handle") &&
    permission("approve")
  ) {
    taskMode.value = true;
    unassignedMode.value = true;
    taskPage.value = 1;
    await loadTasks();
    return;
  }
  if (route.query.tab === "my-tasks" && permission("handle")) {
    taskMode.value = true;
    unassignedMode.value = false;
    taskStatus.value = "OPEN";
    taskPage.value = 1;
    await loadTasks();
    return;
  }
  taskMode.value = false;
  const type = route.query.sourceType,
    id = route.query.sourceId,
    adjustmentId = route.query.adjustmentId;
  if (typeof adjustmentId === "string") {
    await open(adjustmentId);
    return;
  }
  if (
    permission("add") &&
    (type === "CUSTOMER_ORDER" || type === "SELF_ORDER") &&
    typeof id === "string"
  )
    await addSource(type, id);
}
onMounted(
  () =>
    void run(async () => {
      const taskLink =
        permission("handle") &&
        (route.query.tab === "my-tasks" ||
          (route.query.tab === "unassigned" && permission("approve")));
      if (!taskLink) await load();
      await followRoute();
    }),
);
watch(
  () => [
    route.query.sourceType,
    route.query.sourceId,
    route.query.adjustmentId,
    route.query.tab,
  ],
  () => {
    if (route.name === "OrderAdjustmentManage") void run(followRoute);
  },
);
</script>
<template>
  <StandardListLayout v-if="taskMode">
    <template #filters
      ><label v-if="!unassignedMode"
        >状态
        <a-select
          v-model:value="taskStatus"
          style="width: 130px"
          :options="[
            { value: 'OPEN', label: '待处理' },
            { value: 'DONE', label: '已完成' },
          ]"
          @change="
            taskPage = 1;
            run(loadTasks);
          " /></label
    ></template>
    <FoundationTable
      page-toolbar
      storage-key="order_adjustment_my_tasks"
      :columns="taskColumns"
      :rows="taskRows"
      :server-total="taskTotal"
      :server-page="taskPage"
      :server-page-size="taskPageSize"
      :loading="busy"
      @page-change="changeTaskPage"
    >
      <template #actions
        ><a-space
          ><a-button
            @click="
              taskMode = false;
              router.replace({ query: { ...route.query, tab: undefined } });
              run(load);
            "
            >返回调整单</a-button
          ><strong v-if="unassignedMode">待分配处理任务</strong
          ><a-button @click="run(loadTasks)">刷新</a-button></a-space
        ></template
      >
      <template #cell="{ column, row }"
        ><span v-if="column.key === 'taskStatus'">{{
          taskLabel(row.taskStatus, row.taskOutcome)
        }}</span>
        <div v-else-if="column.key === 'message' && row.targetChanges?.length">
          {{ row.message }}
          <details>
            <summary>处理目标（{{ row.targetChanges.length }}）</summary>
            <div v-for="(change, k) in row.targetChanges" :key="k">
              {{ change.scopeLabel }} {{ change.lineLabel }} ·
              {{ change.beforeQuantity ?? change.beforeDate ?? "—" }} →
              {{ change.afterQuantity ?? change.afterDate ?? "—" }}
            </div>
          </details>
        </div>
        <span v-else>{{ row[column.key] ?? "—" }}</span></template
      >
      <template #action="{ row }"
        ><a-button
          v-if="unassignedMode"
          size="small"
          @click="run(() => showHandover(row as MyTask))"
          >交接</a-button
        ><a-button
          v-if="unassignedMode"
          size="small"
          @click="run(() => openAssignment(row as MyTask))"
          >分配</a-button
        ><a-button
          v-else-if="row.taskStatus === 'OPEN'"
          size="small"
          @click="
            taskToResolve = row as MyTask;
            resolutionMode = undefined;
            taskResolution = '';
          "
          >处理</a-button
        ><span v-else>—</span></template
      >
    </FoundationTable>
  </StandardListLayout>
  <StandardListLayout v-else-if="!detail && !works.length"
    ><template #filters
      ><label
        >批次号 <a-input v-model:value="filter.batchNo" allow-clear /></label
      ><label
        >状态
        <a-select
          v-model:value="filter.status"
          allow-clear
          style="width: 130px"
          :options="
            Object.entries(states).map(([value, label]) => ({ value, label }))
          " /></label
    ></template>
    <FoundationTable
      page-toolbar
      storage-key="order_adjustment_list"
      :columns="columns"
      :rows="rows"
      v-model:selected-keys="checked"
      :server-total="total"
      :server-page="page"
      :server-page-size="pageSize"
      :loading="busy"
      @page-change="setPage"
      ><template #actions
        ><a-space
          ><a-button
            type="primary"
            @click="
              page = 1;
              run(load);
            "
            >查询</a-button
          ><a-button v-if="permission('add')" @click="run(listSources)"
            >选择订单创建</a-button
          ><a-button
            v-if="permission('handle')"
            @click="
              taskPage = 1;
              unassignedMode = false;
              taskMode = true;
              run(loadTasks);
            "
            >我的处理任务</a-button
          ><a-button
            v-if="permission('handle') && permission('approve')"
            @click="
              taskPage = 1;
              unassignedMode = true;
              taskMode = true;
              run(loadTasks);
            "
            >待分配任务</a-button
          ><a-button
            v-if="permission('submit')"
            :disabled="!checked.length"
            @click="run(() => batchAction('submit'))"
            >批量提交</a-button
          ><a-input
            v-if="permission('approve')"
            v-model:value="batchReason"
            placeholder="批量审核意见 / 退回原因"
          /><a-button
            v-if="permission('approve')"
            :disabled="!checked.length"
            @click="run(() => batchAction('approve'))"
            >批量审核</a-button
          ><a-button
            v-if="permission('approve')"
            :disabled="!checked.length"
            @click="run(() => batchAction('return'))"
            >批量退回</a-button
          ></a-space
        ></template
      ><template #cell="{ column, row }"
        ><span v-if="column.key === 'status'">{{
          states[row.status] || row.status
        }}</span
        ><span v-else-if="column.key === 'sourceType'">{{
          types[row.sourceType as SourceType]
        }}</span
        ><span v-else>{{ row[column.key] ?? "—" }}</span></template
      ><template #action="{ row }"
        ><a-button size="small" @click="run(() => open(String(row.id)))"
          >查看</a-button
        ></template
      ></FoundationTable
    >
  </StandardListLayout>
  <section v-else-if="detail && !works.length" class="panel">
    <a-space wrap
      ><a-button @click="detail = undefined">返回列表</a-button
      ><strong>{{ detail.adjustmentNo }}</strong
      ><a-tag>{{ states[detail.status] }}</a-tag
      ><span>批次：{{ detail.batchNo }}</span></a-space
    >
    <p>
      来源：{{ types[detail.sourceType] }} {{ detail.orderNo }}　原因：{{
        detail.reason
      }}
    </p>
    <p
      v-if="
        detail.sourceType === 'CUSTOMER_ORDER' &&
        detail.changes?.some((c) => c.afterDate)
      "
    >
      客户确认：{{ detail.customerConfirmation || "—" }}
    </p>
    <p>审核意见：{{ detail.reviewReason || "—" }}</p>
    <a-space wrap
      ><a-button
        v-if="
          ['DRAFT', 'RETURNED'].includes(detail.status) &&
          permission('edit') &&
          isOwner
        "
        @click="run(edit)"
        >编辑</a-button
      ><template
        v-if="
          ['DRAFT', 'RETURNED'].includes(detail.status) &&
          permission('edit') &&
          isOwner
        "
      >
        <a-input v-model:value="voidReason" placeholder="作废原因" />
        <a-button :loading="busy" @click="run(voidDraft)"
          >作废</a-button
        > </template
      ><a-button
        v-if="
          ['DRAFT', 'RETURNED'].includes(detail.status) &&
          permission('submit') &&
          isOwner
        "
        :loading="busy"
        @click="run(() => transition('submit'))"
        >提交审核</a-button
      ><template
        v-if="
          detail.status === 'PENDING' &&
          permission('approve') &&
          !detail.workflowManaged &&
          !detail.approvalInstanceId
        "
        ><a-input
          v-model:value="reviewReason"
          placeholder="审核意见 / 退回原因"
        /><a-button @click="run(() => transition('approve'))">审核通过</a-button
        ><a-button @click="run(() => transition('return'))"
          >退回</a-button
        ></template
      ><router-link
        v-if="detail.approvalInstanceId"
        :to="{
          name: 'ApprovalInitiated',
          query: { instanceId: detail.approvalInstanceId },
        }"
        >查看审批进度</router-link
      ></a-space
    >
    <h3>变更内容</h3>
    <div v-for="(c, i) in detail.changes" :key="i">
      {{ c.scopeLabel }} {{ c.lineLabel }}：{{
        c.beforeQuantity ?? c.beforeDate ?? "—"
      }}
      → {{ c.afterQuantity ?? c.afterDate ?? "—" }}
    </div>
    <h3>受影响单据及处理进度</h3>
    <a-empty v-if="!detail.impacts?.length" description="暂无影响记录" />
    <div v-for="(impact, i) in detail.impacts" :key="i">
      {{ impact.targetType }} {{ impact.targetNo }} ·
      {{ impact.targetStatus }} · {{ impact.disposition }} ·
      {{ impact.message }} ·
      {{ taskLabel(impact.taskStatus, impact.taskOutcome) }}
      <div v-for="(change, k) in impact.targetChanges" :key="k">
        处理目标 · {{ change.scopeLabel }} {{ change.lineLabel }}
        {{ change.afterQuantity ?? change.afterDate }}
      </div>
      <a-button
        v-if="impact.taskId && permission('approve') && permission('handle')"
        @click="
          run(() =>
            showHandover({ taskId: impact.taskId!, ownerId: impact.ownerId }),
          )
        "
        >交接</a-button
      >
      <span v-if="impact.replacementNo">现关联 {{ impact.replacementNo }}</span>
      <a-button
        v-if="
          impact.taskId &&
          impact.taskStatus === 'OPEN' &&
          ['PRODUCTION_PLAN', 'MATERIAL_DEMAND_PLAN'].includes(
            impact.targetType,
          ) &&
          permission('approve') &&
          permission('handle')
        "
        @click="
          replacement = {
            taskId: impact.taskId!,
            expectedId: impact.currentTargetId || impact.targetId,
            oldNo: impact.replacementNo || impact.targetNo,
            newNo: '',
          }
        "
        >关联重编单</a-button
      >
      {{ impact.resolution || ""
      }}<template
        v-if="
          impact.taskId && impact.taskStatus === 'OPEN' && permission('handle')
        "
        ><a-button
          @click="
            taskToResolve = {
              taskId: impact.taskId!,
              detailId: detail.id,
              targetNo: impact.targetNo,
              message: impact.message,
              targetChanges: impact.targetChanges,
            };
            resolutionMode = undefined;
            taskResolution = '';
          "
          >完成处理</a-button
        ></template
      ><a-button
        v-if="
          impact.taskId &&
          impact.taskStatus === 'OPEN' &&
          permission('handle') &&
          permission('approve')
        "
        @click="
          run(() =>
            openAssignment({ taskId: impact.taskId!, ownerId: impact.ownerId }),
          )
        "
        >{{ impact.ownerId ? "重新指派" : "分配办理人" }}</a-button
      >
    </div>
  </section>
  <section v-else class="panel adjustment-editor">
    <header class="editor-header">
      <div class="editor-heading">
        <a-button @click="leaveEditor">返回</a-button>
        <h2>{{ detail ? "编辑调整单" : "创建订单调整单" }}</h2>
      </div>
      <a-space
        ><a-button v-if="!detail" @click="run(listSources)"
          >继续选择订单</a-button
        >
        <a-button
          v-if="works.length > 1"
          :disabled="busy"
          @click="commonFields = { reason: '', date: '', selected: [] }"
          >统一填写</a-button
        ><a-button
          type="primary"
          :disabled="!allPreviewed"
          :loading="busy"
          @click="run(save)"
          >保存草稿</a-button
        ></a-space
      >
    </header>
    <a-alert
      message="每张原订单生成一张调整单。修改内容后请重新预览；客户承诺交期变更需记录客户确认。"
      type="info"
      show-icon
    />
    <a-modal
      v-if="commonFields"
      open
      title="统一填写调整条件"
      ok-text="填入选中范围"
      @cancel="commonFields = undefined"
      @ok="applyCommon"
      :ok-button-props="{
        disabled:
          !commonFields.selected.length ||
          (!commonFields.reason.trim() && !commonFields.date),
      }"
    >
      <p>
        只覆盖已填写的字段。原因按整张原单填写，日期仅应用到勾选范围。客户确认记录仍需逐单填写。
      </p>
      <a-space direction="vertical" style="width: 100%">
        <a-input
          v-model:value="commonFields.reason"
          placeholder="共同调整原因"
        />
        <DatePicker
          v-model:value="commonFields.date"
          value-format="YYYY-MM-DD"
          placeholder="统一调整日期"
        />
        <a-checkbox-group v-model:value="commonFields.selected">
          <div v-for="w in works" :key="sourceKey(w.source)">
            <strong
              >{{ types[w.source.sourceType] }} · {{ w.source.orderNo }}</strong
            >
            <div v-for="scope in w.source.scopes" :key="scope.scopeKey">
              <a-checkbox :value="scopeIdentity(w, scope.scopeKey)"
                >{{ scope.label }} ·
                {{
                  dateValue(w, scope.scopeKey) || scope.beforeDate || "未定"
                }}</a-checkbox
              >
            </div>
          </div>
        </a-checkbox-group>
      </a-space>
    </a-modal>
    <article
      v-for="(w, index) in works"
      :key="sourceKey(w.source)"
      class="work"
    >
      <a-alert
        v-if="w.sourceChanged"
        type="warning"
        show-icon
        message="原订单已更新，请重新选择调整项并预览；原调整原因已保留。"
      />
      <header class="work-header">
        <div>
          <span class="source-label">{{
            types[w.source.sourceType]
          }}</span><strong>{{ w.source.orderNo }}</strong>
        </div>
        <a-button v-if="!detail" size="small" @click="works.splice(index, 1)"
          >移除</a-button
        >
      </header>
      <div class="work-meta">
        <label class="reason-field"
          ><span><em>*</em> 调整原因</span
          ><a-input v-model:value="w.draft.reason" placeholder="填写调整原因"
        /></label>
        <div
          v-for="scope in w.source.scopes"
          :key="scope.scopeKey"
          class="date-field"
        >
          <span>{{ scope.label }} · 日期</span>
          <div class="date-controls">
            <span class="before-date">原 {{ scope.beforeDate || "—" }}</span
            ><DatePicker
              :value="dateValue(w, scope.scopeKey) || undefined"
              value-format="YYYY-MM-DD"
              format="YYYY-MM-DD"
              placeholder="选择调整日期"
              @change="
                (_value: unknown, dateString: string) =>
                  changeDate(w, scope.scopeKey, dateString || '')
              "
            />
          </div>
        </div>
      </div>
      <label
        v-if="
          w.source.sourceType === 'CUSTOMER_ORDER' &&
          w.draft.changes.some((c) => !c.lineKey && c.afterDate)
        "
        class="confirmation-field"
        ><span><em>*</em> 客户确认记录</span
        ><a-input
          v-model:value="w.draft.customerConfirmation"
          placeholder="确认人、渠道、时间及凭证说明"
      /></label>
      <div
        v-for="scope in w.source.scopes.filter((s) => s.lines?.length)"
        :key="scope.scopeKey"
        class="scope"
      >
        <div class="scope-heading">
          <strong>{{ scope.label }}</strong><span>订单规格与数量</span>
        </div>
        <div class="table-scroll">
          <table class="quantity-table">
            <thead>
              <tr>
                <th>款式规格</th>
                <th>原数量</th>
                <th>调整后数量</th>
                <th>变化量</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="line in scope.lines" :key="line.lineKey">
                <td>{{ line.label }}</td>
                <td>{{ line.beforeQuantity }}</td>
                <td>
                  <a-input-number
                    :min="0"
                    :value="quantityValue(w, scope.scopeKey, line.lineKey)"
                    placeholder="不调整"
                    @change="
                      (v: any) =>
                        changeQuantity(w, scope.scopeKey, line.lineKey, v)
                    "
                  />
                </td>
                <td>
                  {{
                    quantityValue(w, scope.scopeKey, line.lineKey) == null
                      ? "—"
                      : (quantityValue(w, scope.scopeKey, line.lineKey)! -
                          line.beforeQuantity >
                        0
                          ? "+"
                          : "") +
                        (quantityValue(w, scope.scopeKey, line.lineKey)! -
                          line.beforeQuantity)
                  }}
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
      <div class="preview-heading">
        <strong>影响预览</strong
        ><a-button :loading="busy" @click="run(() => preview(w))"
          >预览影响</a-button
        >
      </div>
      <template v-if="w.preview && w.previewKey === JSON.stringify(w.draft)">
        <a-alert
          :type="w.preview.canCreate ? 'success' : 'warning'"
          :message="
            w.preview.canCreate
              ? '预览完成，可以保存'
              : w.preview.message || '当前变更不能创建，请查看影响信息'
          "
        />
        <div class="preview-results">
          <p v-for="(c, i) in w.preview.changes" :key="i">
            {{ c.scopeLabel }} {{ c.lineLabel }}：{{
              c.beforeQuantity ?? c.beforeDate ?? "—"
            }}
            → {{ c.afterQuantity ?? c.afterDate ?? "—" }}
          </p>
          <p v-for="(impact, i) in w.preview.impacts" :key="i">
            {{ impact.targetType }} {{ impact.targetNo }} ·
            {{ impact.targetStatus }} · {{ impact.disposition }} ·
            {{ impact.message }}
          </p>
        </div>
      </template>
      <p v-else class="preview-hint">调整完成后预览变更内容和受影响单据。</p>
    </article>
  </section>
  <a-modal
    v-if="replacement"
    open
    title="关联重编单"
    ok-text="确认关联"
    :confirm-loading="busy"
    @cancel="replacement = undefined"
    @ok="run(bindReplacement)"
  >
    <p>
      原单据
      {{
        replacement.oldNo
      }}
      取消后，可关联同一订单、同一业务范围的重编单据。生效并核对一致后才能自动办结。
    </p>
    <a-input
      v-model:value="replacement.newNo"
      placeholder="填写重编后的单据编号"
    />
  </a-modal>
  <a-modal
    v-if="handover"
    :open="!pickerPeopleOpen"
    title="下游任务交接"
    :footer="null"
    @cancel="handover = undefined"
  >
    <p>{{ handover.record.message }}</p>
    <template v-if="handover.record.id">
      <p>
        {{ handover.record.predecessorName }} →
        {{ handover.record.successorName }}
      </p>
      <p>{{ handover.record.reason }}</p>
      <a-popconfirm
        title="仅撤销后续交接，已分配任务保持不变，确认撤销？"
        @confirm="run(revoke)"
      >
        <a-button danger :disabled="busy">撤销交接</a-button>
      </a-popconfirm>
    </template>
    <template v-else-if="handover.record.canRegister">
      <p>
        原制单人
        {{ handover.record.predecessorName }}
        无法办理时，本次及后续同一订单、同一下游单据的调整任务优先交给接手人。
      </p>
      <a-textarea
        v-model:value="reasonForTransfer"
        :maxlength="500"
        placeholder="填写交接原因"
      />
      <a-button
        type="primary"
        :disabled="busy || !reasonForTransfer.trim()"
        @click="run(() => openAssignment(handover!.task, true))"
        >选择接手人</a-button
      >
    </template>
  </a-modal>
  <StandardPicker
    v-model:open="pickerPeopleOpen"
    v-model="pickedPerson"
    :title="registering ? '确认接手人并登记交接' : '选择任务办理人'"
    :tree="[]"
    :items="people"
    hide-tree
    remote
    row-select
    :page-size="20"
    :remote-page="peoplePage"
    :remote-total="peopleTotal"
    :remote-keyword="peopleKeyword"
    :remote-error="peopleError"
    :items-loading="busy"
    :confirm-disabled="busy"
    :close-disabled="busy"
    keep-open-on-confirm
    search-placeholder="搜索人员姓名或工号"
    description="仅列出当前任务的有效办理人；提交时再次校验权限和原负责人。"
    @update:remote-keyword="(value) => (peopleKeyword = value)"
    @search="
      peoplePage = 1;
      run(loadPeople);
    "
    @reset="
      peopleKeyword = '';
      peoplePage = 1;
      run(loadPeople);
    "
    @retry="run(loadPeople)"
    @page-change="
      (page) => {
        peoplePage = page;
        run(loadPeople);
      }
    "
    @confirm="assignSelected"
  />
  <a-modal
    :open="!!taskToResolve"
    title="完成处理任务"
    :confirm-loading="busy"
    @cancel="taskToResolve = undefined"
    @ok="run(finishMyTask)"
  >
    <p>下游单号：{{ taskToResolve?.targetNo || "—" }}</p>
    <p>{{ taskToResolve?.message }}</p>
    <div v-for="(change, k) in taskToResolve?.targetChanges" :key="k">
      {{ change.scopeLabel }} {{ change.lineLabel }} ·
      {{ change.beforeQuantity ?? change.beforeDate ?? "—" }} →
      {{ change.afterQuantity ?? change.afterDate ?? "—" }}
    </div>
    <p>关联单据生效后系统自动核对。仅线下已处理或确认无需变更时手工办结。</p>
    <a-radio-group v-model:value="resolutionMode"
      ><a-radio value="OFFLINE">线下已处理</a-radio
      ><a-radio value="NO_CHANGE">无需变更</a-radio></a-radio-group
    >
    <a-textarea
      v-model:value="taskResolution"
      :maxlength="450"
      placeholder="填写处理结果及凭证编号，或无需变更的依据"
    />
  </a-modal>
  <a-modal
    :open="pickerOpen"
    title="选择已审核订单"
    width="720px"
    @cancel="pickerOpen = false"
    @ok="
      run(async () => {
        await addSelected();
      })
    "
    ><a-space
      ><a-select
        v-model:value="sourceType"
        style="width: 130px"
        :options="sourceOptions"
        @change="
          sourcePage = 1;
          run(listSources);
        "
      /><a-input
        v-model:value="keyword"
        placeholder="订单号"
        @press-enter="
          sourcePage = 1;
          run(listSources);
        "
      /><a-button
        @click="
          sourcePage = 1;
          run(listSources);
        "
        >查询</a-button
      ></a-space
    >
    <p>已选择 {{ selected.length }} 张，可跨页和来源继续选择。</p>
    <div class="candidate-list">
      <a-checkbox
        v-for="row in candidates"
        :key="sourceKey(row)"
        :checked="selected.includes(sourceKey(row))"
        @change="(event: any) => setSelected(row, event.target.checked)"
        >{{ row.orderNo }}</a-checkbox
      >
    </div>
    <a-pagination
      v-model:current="sourcePage"
      :total="sourceTotal"
      :page-size="20"
      @change="run(listSources)"
  /></a-modal>
  <a-modal
    :open="batchMessages.length > 0"
    title="批量办理结果"
    :footer="null"
    @cancel="batchMessages = []"
    ><p v-for="r in batchMessages" :key="r.id">
      {{ r.id }}：{{ r.error || "办理成功" }}
    </p></a-modal
  >
  <a-modal
    :open="results.length > 0"
    title="批量创建结果"
    :footer="null"
    @cancel="results = []"
    ><p>批次号：{{ resultBatch }}</p>
    <p v-for="r in results" :key="`${r.sourceType}:${r.orderId}`">
      {{ types[r.sourceType] }} {{ r.orderId }}：{{ r.error || "已创建草稿" }}
    </p></a-modal
  >
</template>
<style scoped>
.panel {
  height: 100%;
  overflow: auto;
  padding: 16px;
  background: #fff;
}
.panel > * {
  margin-bottom: 12px;
}
.adjustment-editor {
  color: #1d2129;
  font-size: 14px;
  background: #f5f7fa;
}
.editor-header,
.editor-heading,
.work-header,
.preview-heading,
.scope-heading,
.date-controls {
  display: flex;
  align-items: center;
}
.editor-header,
.work-header,
.preview-heading,
.scope-heading {
  justify-content: space-between;
  gap: 12px;
}
.editor-header {
  margin-bottom: 14px;
}
.editor-heading {
  gap: 12px;
}
.editor-heading h2 {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
}
.work {
  border: 1px solid #e5e6eb;
  border-radius: 6px;
  padding: 16px;
  margin: 16px 0;
  background: #fff;
}
.work-header {
  padding-bottom: 12px;
  border-bottom: 1px solid #edf0f4;
}
.work-header strong {
  font-size: 16px;
}
.source-label {
  color: #86909c;
  margin-right: 10px;
}
.work-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 12px 20px;
  align-items: end;
  margin: 14px 0;
}
.reason-field {
  flex: 1 1 300px;
  min-width: 240px;
}
.reason-field,
.date-field,
.confirmation-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 12px;
  color: #4e5969;
}
.reason-field em,
.confirmation-field em {
  color: #f53f3f;
  font-style: normal;
}
.date-field {
  flex: 0 1 auto;
}
.date-controls {
  gap: 10px;
}
.before-date {
  color: #86909c;
  white-space: nowrap;
}
.confirmation-field {
  max-width: 760px;
  margin-bottom: 14px;
}
.scope {
  border: 1px solid #e5e6eb;
  border-radius: 4px;
  margin: 12px 0;
  overflow: hidden;
}
.scope-heading {
  padding: 10px 12px;
  background: #f7f8fa;
}
.scope-heading span {
  color: #86909c;
  font-size: 12px;
}
.table-scroll {
  overflow-x: auto;
}
.quantity-table {
  width: 100%;
  border-collapse: collapse;
  table-layout: fixed;
  font-size: 14px;
}
.quantity-table th,
.quantity-table td {
  padding: 9px 12px;
  text-align: left;
  border-top: 1px solid #edf0f4;
}
.quantity-table th {
  color: #86909c;
  font-size: 12px;
  font-weight: 500;
  background: #fafbfc;
}
.quantity-table th:first-child {
  width: 55%;
}
.quantity-table th:not(:first-child) {
  width: 15%;
}
.quantity-table :deep(.ant-input-number) {
  width: 130px;
  max-width: 100%;
}
.preview-heading {
  margin: 16px 0 10px;
}
.preview-hint,
.preview-results {
  color: #86909c;
  font-size: 12px;
}
.preview-results {
  padding: 8px 12px;
  border-left: 2px solid #d6e4ff;
  color: #4e5969;
}
.preview-results p {
  margin: 4px 0;
}
@media (max-width: 720px) {
  .editor-header {
    align-items: flex-start;
    flex-direction: column;
  }
  .quantity-table {
    min-width: 620px;
  }
}
.candidate-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin: 16px 0;
}
</style>
