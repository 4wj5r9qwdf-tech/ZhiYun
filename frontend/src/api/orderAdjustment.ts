/*
修改标记：ZY-ERP-20261221-公共订单调整，接入任务交接和办结结果
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-21
最近测试时间：2026-12-21
测试人员：Codex
测试状态：隔离回归范围见公共订单调整任务记录
文件版本：1.0.0
文件用途：订单调整单接口。
功能目的：封装共用请求及输入输出。
设计思路：客户订单和自主订单使用统一的调整单契约。
实现方法：复用公共权限、请求和列表组件，按单展示处理结果。
关键约束：前端共用契约，服务端负责业务校验。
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
*/
import { foundationRequest } from "../utils/foundation";
export type SourceType = "CUSTOMER_ORDER" | "SELF_ORDER";
export type Change = {
  scopeKey: string;
  lineKey?: string;
  afterQuantity?: number;
  afterDate?: string;
};
export type DraftInput = {
  sourceType: SourceType;
  orderId: string;
  sourceRevision: number;
  reason: string;
  customerConfirmation: string;
  changes: Change[];
};
export type Source = {
  sourceType: SourceType;
  orderId: string;
  orderNo: string;
  sourceRevision: number;
  canCreate?: boolean;
  message?: string;
  scopes: {
    scopeKey: string;
    label: string;
    beforeDate?: string;
    lines: { lineKey: string; label: string; beforeQuantity: number }[];
  }[];
};
export type Impact = {
  targetType: string;
  targetId: string;
  targetNo: string;
  targetStatus: string;
  disposition: string;
  message: string;
  taskId?: string;
  currentTargetId?: string;
  replacementNo?: string;
  ownerId?: string | null;
  taskStatus?: string;
  targetChanges?: Preview["changes"];
  taskOutcome?: TaskOutcome;
  resolution?: string;
};
export type Preview = {
  sourceType: SourceType;
  orderId: string;
  orderNo: string;
  sourceRevision: number;
  changes: {
    scopeKey: string;
    lineKey?: string;
    scopeLabel: string;
    lineLabel?: string;
    beforeQuantity?: number;
    afterQuantity?: number;
    beforeDate?: string;
    afterDate?: string;
  }[];
  impacts: Impact[];
  canCreate: boolean;
  message?: string;
};
export type Detail = Preview & {
  id: string;
  adjustmentNo: string;
  batchNo: string;
  status: "DRAFT" | "PENDING" | "RETURNED" | "EFFECTIVE" | "VOIDED";
  revision: number;
  reason: string;
  customerConfirmation: string;
  createdBy?: string;
  canMaintain?: boolean;
  approvalInstanceId?: string;
  workflowManaged?: boolean;
  reviewedAt?: string;
  reviewReason?: string;
};
export type Resolution = { mode: "OFFLINE" | "NO_CHANGE"; reason: string };
export type MyTask = {
  targetChanges?: Pick<
    Preview["changes"][number],
    | "scopeLabel"
    | "lineLabel"
    | "beforeQuantity"
    | "afterQuantity"
    | "beforeDate"
    | "afterDate"
  >[];
  taskId: string;
  ownerId?: string | null;
  adjustmentNo: string;
  targetType: string;
  targetId: string;
  targetNo: string;
  taskOutcome?: TaskOutcome;
  taskStatus: "OPEN" | "DONE";
  message: string;
  resolution?: string;
  createdAt?: string;
  resolvedAt?: string;
};
export type SourceRow = Pick<
  Source,
  "sourceType" | "orderId" | "orderNo" | "sourceRevision"
>;
type TaskOutcome = "MERGED" | "AUTO_VERIFIED" | "MANUAL";
export type Handover = {
  canRegister: boolean;
  message?: string;
  id?: string;
  predecessorName?: string;
  successorName?: string;
  reason?: string;
};
const handoverUrl = (taskId: string) =>
  `${base}/tasks/${encodeURIComponent(taskId)}/handover`;
const base = "/order/order-adjustments";
export const adjustmentApi = {
  unassigned: (params: object) =>
    foundationRequest<{ rows: MyTask[]; total: number }>(
      "get",
      base + "/unassigned",
      params,
    ),
  candidates: (taskId: string, params: object) =>
    foundationRequest<{
      rows: { userId: string; name: string; jobNo: string }[];
      total: number;
    }>("get", `${base}/tasks/${encodeURIComponent(taskId)}/candidates`, params),
  handover: (taskId: string) =>
    foundationRequest<Handover>("get", handoverUrl(taskId)),
  registerHandover: (
    taskId: string,
    successorId: string,
    previousOwnerId: string | null,
    reason: string,
  ) =>
    foundationRequest<Handover>("post", handoverUrl(taskId), {
      successorId,
      previousOwnerId,
      reason,
    }),
  revokeHandover: (taskId: string, id: string) =>
    foundationRequest<void>(
      "delete",
      handoverUrl(taskId) + "?handoverId=" + encodeURIComponent(id),
    ),
  linkReplacement: (
    taskId: string,
    expectedCurrentTargetId: string,
    replacementNo: string,
  ) =>
    foundationRequest<{ taskStatus: string }>(
      "post",
      `${base}/tasks/${encodeURIComponent(taskId)}/replacement`,
      { replacementNo, expectedCurrentTargetId },
    ),
  assignTask: (
    taskId: string,
    ownerId: string,
    previousOwnerId: string | null,
  ) =>
    foundationRequest<MyTask>(
      "post",
      `${base}/tasks/${encodeURIComponent(taskId)}/assign`,
      { ownerId, previousOwnerId },
    ),
  myTasks: (params: object) =>
    foundationRequest<{ rows: MyTask[]; total: number }>(
      "get",
      base + "/my-tasks",
      params,
    ),
  resolveMyTask: (taskId: string, resolution: Resolution) =>
    foundationRequest<MyTask>(
      "post",
      `${base}/my-tasks/${encodeURIComponent(taskId)}/resolve`,
      resolution,
    ),
  list: (params: object) =>
    foundationRequest<{ rows: Detail[]; total: number }>(
      "get",
      base + "/list",
      params,
    ),
  sources: (params: object) =>
    foundationRequest<{ rows: SourceRow[]; total: number }>(
      "get",
      base + "/sources",
      params,
    ),
  source: (sourceType: SourceType, orderId: string) =>
    foundationRequest<Source>("get", base + "/source", { sourceType, orderId }),
  detail: (id: string) =>
    foundationRequest<Detail>("get", base + "/" + encodeURIComponent(id)),
  preview: (draft: DraftInput) =>
    foundationRequest<Preview>("post", base + "/preview", draft),
  batch: (requestId: string, orders: DraftInput[]) =>
    foundationRequest<{
      batchNo: string;
      results: {
        sourceType: SourceType;
        orderId: string;
        id?: string;
        error?: string;
      }[];
    }>("post", base + "/batch", { requestId, orders }),
  batchSubmit: (orders: { id: string; revision: number }[]) =>
    foundationRequest<{ results: { id: string; error?: string }[] }>(
      "post",
      base + "/batch/submit",
      { orders },
    ),
  batchDecision: (
    orders: { id: string; revision: number }[],
    action: "approve" | "return",
    reason?: string,
  ) =>
    foundationRequest<{ results: { id: string; error?: string }[] }>(
      "post",
      base + "/batch/decision",
      { orders, action, reason },
    ),
  update: (id: string, revision: number, draft: DraftInput) =>
    foundationRequest<Detail>("put", base + "/" + encodeURIComponent(id), {
      ...draft,
      revision,
    }),
  resolveTask: (id: string, taskId: string, resolution: Resolution) =>
    foundationRequest<Detail>(
      "post",
      `${base}/${encodeURIComponent(id)}/tasks/${encodeURIComponent(taskId)}/resolve`,
      resolution,
    ),
  voidDraft: (id: string, revision: number, reason: string) =>
    foundationRequest<Detail>(
      "post",
      base + "/" + encodeURIComponent(id) + "/void",
      { revision, reason },
    ),
  submit: (id: string, revision: number) =>
    foundationRequest<Detail>(
      "post",
      base + "/" + encodeURIComponent(id) + "/submit",
      { revision },
    ),
  decision: (
    id: string,
    revision: number,
    action: "approve" | "return",
    reason?: string,
  ) =>
    foundationRequest<Detail>(
      "post",
      base + "/" + encodeURIComponent(id) + "/decision",
      { revision, action, reason },
    ),
};
