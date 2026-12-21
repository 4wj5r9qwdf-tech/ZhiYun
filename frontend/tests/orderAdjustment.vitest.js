/*
修改标记：ZY-ERP-20261221-公共订单调整，接入任务交接和办结结果
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-21
最近测试时间：2026-12-21
测试人员：Codex
测试状态：隔离回归范围见公共订单调整任务记录
文件版本：1.0.0
文件用途：订单调整接口请求契约回归。
功能目的：验证批次标识、逐单修订及退回原因随请求提交。
设计思路：隔离网络，检查前端请求参数。
实现方法：模拟统一请求客户端并校验调用。
关键约束：模拟接口不代表服务端或真实业务验收。
依赖与引用：frontend/src/api/orderAdjustment.ts
初始开发人员：JY
初始开发时间：2026-12-19
当前责任人：JY
最近修改人员：JY
AI辅助工具：Codex
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-公共订单调整
最近测试时间：2026-12-19
测试人员：JY（Codex 辅助）
测试状态：待本轮验证。
测试范围与记录位置：Docs/项目记录/功能实现状态.md
*/
import { beforeEach, describe, expect, it, vi } from "vitest";
const request = vi.hoisted(() => vi.fn());
const formatError = vi.hoisted(() => vi.fn((e) => e.message || "失败"));
const permissionState = vi.hoisted(() => ({ allowed: null }));
import { adjustmentApi } from "../src/api/orderAdjustment";
describe("订单调整接口", () => {
  beforeEach(() => {
    request.mockReset();
    request.mockResolvedValue({});
  });
  it("批次保留请求标识并按原订单发送独立变更", async () => {
    const orders = [
      {
        sourceType: "CUSTOMER_ORDER",
        orderId: "1",
        sourceRevision: 2,
        reason: "延期",
        customerConfirmation: "电话确认",
        changes: [{ scopeKey: "po1", afterDate: "2027-01-01" }],
      },
      {
        sourceType: "SELF_ORDER",
        orderId: "2",
        sourceRevision: 3,
        reason: "减量",
        customerConfirmation: "",
        changes: [{ scopeKey: "all", lineKey: "x", afterQuantity: 12 }],
      },
    ];
    await adjustmentApi.batch("same-request", orders);
    await adjustmentApi.batch("same-request", orders);
    expect(request).toHaveBeenCalledTimes(2);
    expect(request).toHaveBeenNthCalledWith(
      1,
      "post",
      "/order/order-adjustments/batch",
      { requestId: "same-request", orders },
    );
    expect(request).toHaveBeenNthCalledWith(
      2,
      "post",
      "/order/order-adjustments/batch",
      { requestId: "same-request", orders },
    );
  });
  it("批量退回保留每单修订和原因", async () => {
    const orders = [
      { id: "1", revision: 4 },
      { id: "2", revision: 7 },
    ];
    await adjustmentApi.batchDecision(orders, "return", "需要核对");
    expect(request).toHaveBeenCalledWith(
      "post",
      "/order/order-adjustments/batch/decision",
      { orders, action: "return", reason: "需要核对" },
    );
  });
});

import { flushPromises, mount } from "@vue/test-utils";
import { createMemoryHistory, createRouter } from "vue-router";
import AdjustmentPage from "../src/views/OrderAdjustmentManage.vue";
import DatePicker from "ant-design-vue/es/date-picker";
vi.mock("../src/utils/perms", () => ({
  can: (value) =>
    !permissionState.allowed || permissionState.allowed.includes(value),
}));
vi.mock("../src/utils/foundation", () => ({
  foundationRequest: request,
  foundationError: formatError,
}));

describe("调整页面交互", () => {
  it("编辑数量后必须预览，再按来源保存", async () => {
    const source = {
      sourceType: "SELF_ORDER",
      orderId: "2",
      orderNo: "TEST-2",
      sourceRevision: 3,
      scopes: [
        {
          scopeKey: "all",
          label: "整单",
          beforeDate: "2026-12-31",
          lines: [{ lineKey: "x", label: "蓝色 M", beforeQuantity: 20 }],
        },
      ],
    };
    request.mockImplementation(async (method, url, data) => {
      if (url.endsWith("/list")) return { rows: [], total: 0 };
      if (url.endsWith("/source")) return source;
      if (url.endsWith("/preview"))
        return {
          sourceType: source.sourceType,
          orderId: "2",
          orderNo: "TEST-2",
          sourceRevision: 3,
          changes: [
            {
              scopeKey: "all",
              lineKey: "x",
              scopeLabel: "整单",
              lineLabel: "蓝色 M",
              beforeQuantity: 20,
              afterQuantity: 12,
            },
          ],
          impacts: [],
          canCreate: true,
        };
      if (url.endsWith("/batch"))
        return {
          batchNo: "B1",
          results: [{ sourceType: "SELF_ORDER", orderId: "2", id: "9" }],
        };
      throw Error(`${method} ${url} ${JSON.stringify(data)}`);
    });
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        {
          path: "/adjust",
          name: "OrderAdjustmentManage",
          component: AdjustmentPage,
        },
      ],
    });
    await router.push({
      name: "OrderAdjustmentManage",
      query: { sourceType: "SELF_ORDER", sourceId: "2" },
    });
    await router.isReady();
    const wrapper = mount(AdjustmentPage, {
      global: { plugins: [router] },
      attachTo: document.body,
    });
    await flushPromises();
    expect(wrapper.text()).toContain("TEST-2");
    const reason = wrapper.find(
      'input[placeholder="确认人、渠道、时间及凭证说明"]',
    );
    expect(reason.exists()).toBe(false);
    const quantity = wrapper.find("input.ant-input-number-input");
    await quantity.setValue("12");
    await quantity.trigger("blur");
    await flushPromises();
    const buttons = () => wrapper.findAll("button");
    const save = () => buttons().find((b) => b.text().includes("保存草稿"));
    expect(save().attributes("disabled")).toBeDefined();
    await buttons()
      .find((b) => b.text().includes("预览影响"))
      .trigger("click");
    await flushPromises();
    expect(wrapper.text()).toContain("预览完成，可以保存");
    expect(save().attributes("disabled")).toBeUndefined();
    await save().trigger("click");
    await flushPromises();
    expect(
      request.mock.calls.some(
        ([method, url, data]) =>
          method === "post" &&
          url.endsWith("/batch") &&
          data.orders[0].changes[0].afterQuantity === 12,
      ),
    ).toBe(true);
    const batchCall = request.mock.calls.find(([, url]) =>
      url.endsWith("/batch"),
    );
    expect(batchCall[2].requestId).toMatch(
      /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/,
    );
    wrapper.unmount();
  });
});

describe("过期草稿和作废", () => {
  it("原单版本改变时清空旧变更和客户确认，保留原因后用最新版本预览", async () => {
    const detail = {
      id: "9",
      adjustmentNo: "A9",
      batchNo: "B9",
      status: "DRAFT",
      revision: 4,
      sourceType: "SELF_ORDER",
      orderId: "2",
      orderNo: "TEST-2",
      sourceRevision: 2,
      reason: "保留原因",
      customerConfirmation: "旧确认",
      canMaintain: true,
      changes: [{ scopeKey: "all", lineKey: "x", afterQuantity: 12 }],
      impacts: [],
    };
    request.mockReset();
    request.mockImplementation(async (method, url, data) => {
      if (url.endsWith("/list")) return { rows: [], total: 0 };
      if (url.endsWith("/9")) return detail;
      if (url.endsWith("/source"))
        return {
          sourceType: "SELF_ORDER",
          orderId: "2",
          orderNo: "TEST-2",
          sourceRevision: 3,
          scopes: [
            {
              scopeKey: "all",
              label: "整单",
              lines: [{ lineKey: "x", label: "蓝色 M", beforeQuantity: 20 }],
            },
          ],
        };
      if (url.endsWith("/preview"))
        return { changes: [], impacts: [], canCreate: true };
      throw Error(`${method} ${url} ${JSON.stringify(data)}`);
    });
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        {
          path: "/adjust",
          name: "OrderAdjustmentManage",
          component: AdjustmentPage,
        },
      ],
    });
    await router.push({
      name: "OrderAdjustmentManage",
      query: { adjustmentId: "9" },
    });
    await router.isReady();
    const wrapper = mount(AdjustmentPage, {
      global: { plugins: [router] },
      attachTo: document.body,
    });
    await flushPromises();
    await wrapper
      .findAll("button")
      .find((b) => b.text().replace(/\s/g, "") === "编辑")
      .trigger("click");
    await flushPromises();
    expect(wrapper.text()).toContain("原订单已更新");
    expect(wrapper.find("input.ant-input-number-input").element.value).toBe("");
    expect(
      wrapper
        .find('input[placeholder="确认人、渠道、时间及凭证说明"]')
        .exists(),
    ).toBe(false);
    expect(
      wrapper.findAll("input").some((x) => x.element.value === "保留原因"),
    ).toBe(true);
    await wrapper.find("input.ant-input-number-input").setValue("15");
    await wrapper.find("input.ant-input-number-input").trigger("blur");
    await wrapper
      .findAll("button")
      .find((b) => b.text().includes("预览影响"))
      .trigger("click");
    await flushPromises();
    const call = request.mock.calls.find(([, url]) => url.endsWith("/preview"));
    expect(call[2]).toMatchObject({
      sourceRevision: 3,
      reason: "保留原因",
      customerConfirmation: "",
      changes: [{ scopeKey: "all", lineKey: "x", afterQuantity: 15 }],
    });
    wrapper.unmount();
  });
  it("调用作废接口时保留修订号和原因", async () => {
    request.mockReset();
    request.mockResolvedValue({ status: "VOIDED" });
    await adjustmentApi.voidDraft("9", 4, "重复建单");
    expect(request).toHaveBeenCalledWith(
      "post",
      "/order/order-adjustments/9/void",
      { revision: 4, reason: "重复建单" },
    );
  });
});

describe("来源权限", () => {
  it("仅有自主订单查看权限时默认查询自主来源", async () => {
    permissionState.allowed = [
      "order:order-adjustment:list",
      "order:order-adjustment:add",
      "order:self-order:list",
    ];
    request.mockReset();
    request.mockImplementation(async (method, url) => {
      if (url.endsWith("/list")) return { rows: [], total: 0 };
      if (url.endsWith("/sources")) return { rows: [], total: 0 };
      throw Error(`意外请求 ${method} ${url}`);
    });
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        {
          path: "/adjust",
          name: "OrderAdjustmentManage",
          component: AdjustmentPage,
        },
      ],
    });
    await router.push({ name: "OrderAdjustmentManage" });
    await router.isReady();
    const wrapper = mount(AdjustmentPage, {
      global: { plugins: [router] },
      attachTo: document.body,
    });
    await flushPromises();
    await wrapper
      .findAll("button")
      .find((b) => b.text().includes("选择订单创建"))
      .trigger("click");
    await flushPromises();
    expect(
      request.mock.calls.find(([, url]) => url.endsWith("/sources"))[2]
        .sourceType,
    ).toBe("SELF_ORDER");
    expect(document.body.textContent).not.toContain("客户订单");
    wrapper.unmount();
    permissionState.allowed = null;
  });
});

describe("作废交互", () => {
  it("仅维护人有作废入口，输入原因后发送当前修订并显示作废状态", async () => {
    const detail = {
      id: "19",
      adjustmentNo: "A19",
      batchNo: "B19",
      status: "DRAFT",
      revision: 5,
      sourceType: "SELF_ORDER",
      orderId: "2",
      orderNo: "TEST-2",
      sourceRevision: 3,
      reason: "原因",
      customerConfirmation: "",
      canMaintain: true,
      changes: [],
      impacts: [],
    };
    request.mockReset();
    request.mockImplementation(async (method, url, data) => {
      if (url.endsWith("/list")) return { rows: [], total: 0 };
      if (url.endsWith("/19/void"))
        return {
          ...detail,
          status: "VOIDED",
          revision: 6,
          reviewReason: data.reason,
        };
      if (url.endsWith("/19")) return detail;
      throw Error(`意外请求 ${method} ${url}`);
    });
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        {
          path: "/adjust",
          name: "OrderAdjustmentManage",
          component: AdjustmentPage,
        },
      ],
    });
    await router.push({
      name: "OrderAdjustmentManage",
      query: { adjustmentId: "19" },
    });
    await router.isReady();
    const wrapper = mount(AdjustmentPage, {
      global: { plugins: [router] },
      attachTo: document.body,
    });
    await flushPromises();
    await wrapper.find('input[placeholder="作废原因"]').setValue("重复建单");
    await wrapper
      .findAll("button")
      .find((b) => b.text().replace(/\s/g, "") === "作废")
      .trigger("click");
    await flushPromises();
    expect(request).toHaveBeenCalledWith(
      "post",
      "/order/order-adjustments/19/void",
      { revision: 5, reason: "重复建单" },
    );
    expect(wrapper.text()).toContain("已作废");
    expect(wrapper.text()).toContain("重复建单");
    wrapper.unmount();
  });
});

describe("跨来源和跨页选择", () => {
  it("真实复选框切换来源与分页后保留同 ID 的独立订单", async () => {
    permissionState.allowed = null;
    const sourceReads = [];
    request.mockReset();
    request.mockImplementation(async (method, url, data) => {
      if (url.endsWith("/list")) return { rows: [], total: 0 };
      if (url.endsWith("/sources")) {
        const type = data.sourceType,
          page = data.pageNum;
        const id = page === 1 ? "7" : "8";
        return {
          rows: [
            {
              sourceType: type,
              orderId: id,
              orderNo: `${type}-${id}`,
              sourceRevision: 1,
            },
          ],
          total: 21,
        };
      }
      if (url.endsWith("/source")) {
        sourceReads.push(`${data.sourceType}:${data.orderId}`);
        return {
          ...data,
          orderNo: `${data.sourceType}-${data.orderId}`,
          sourceRevision: 1,
          scopes: [{ scopeKey: "p0", label: "默认日期", lines: [] }],
        };
      }
      throw Error(`意外请求 ${method} ${url}`);
    });
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        {
          path: "/adjust",
          name: "OrderAdjustmentManage",
          component: AdjustmentPage,
        },
      ],
    });
    await router.push({ name: "OrderAdjustmentManage" });
    await router.isReady();
    const wrapper = mount(AdjustmentPage, {
      global: { plugins: [router] },
      attachTo: document.body,
    });
    await flushPromises();
    await wrapper
      .findAll("button")
      .find((b) => b.text().includes("选择订单创建"))
      .trigger("click");
    await flushPromises();
    const clickBox = async () => {
      const input = document.querySelector(
        ".ant-modal input.ant-checkbox-input",
      );
      input.click();
      await flushPromises();
    };
    await clickBox();
    const modal = () => document.querySelector(".ant-modal");
    expect(modal().textContent).toContain("已选择 1 张");
    // 通过真实分页组件的下一页按钮切换，先前勾选不随卸载消失。
    modal().querySelector(".ant-pagination-next button").click();
    await flushPromises();
    await clickBox();
    expect(modal().textContent).toContain("已选择 2 张");
    // 按真实 Select 的对外事件切换来源，复选框仍是 Ant 组件。
    const select = wrapper
      .findAllComponents({ name: "ASelect" })
      .find((c) => c.props("value") === "CUSTOMER_ORDER");
    select.vm.$emit("update:value", "SELF_ORDER");
    select.vm.$emit("change", "SELF_ORDER");
    await flushPromises();
    await clickBox();
    expect(modal().textContent).toContain("已选择 3 张");
    const ok = modal().querySelector(".ant-modal-footer .ant-btn-primary");
    ok.click();
    await flushPromises();
    expect(sourceReads).toEqual([
      "CUSTOMER_ORDER:7",
      "CUSTOMER_ORDER:8",
      "SELF_ORDER:7",
    ]);
    expect(wrapper.text()).toContain("CUSTOMER_ORDER-7");
    expect(wrapper.text()).toContain("CUSTOMER_ORDER-8");
    expect(wrapper.text()).toContain("SELF_ORDER-7");
    await wrapper
      .findAll("button")
      .find((b) => b.text() === "统一填写")
      .trigger("click");
    await flushPromises();
    const reason = document.querySelector('input[placeholder="共同调整原因"]');
    reason.value = "更换交货窗口";
    reason.dispatchEvent(new Event("input", { bubbles: true }));
    const common = reason.closest(".ant-modal");
    common.querySelector("input.ant-checkbox-input").click();
    await flushPromises();
    common.querySelector(".ant-modal-footer .ant-btn-primary").click();
    await flushPromises();
    expect(
      wrapper.findAll(".reason-field input").map((n) => n.element.value),
    ).toEqual(["更换交货窗口", "", ""]);
    expect(wrapper.findAll(".quantity-table")).toHaveLength(0);
    wrapper.unmount();
  });
});

describe("我的处理任务", () => {
  it("没有原单权限仍能查看获派任务并单独记录处理结果", async () => {
    permissionState.allowed = [
      "order:order-adjustment:list",
      "order:order-adjustment:handle",
    ];
    const task = {
      taskId: "101",
      adjustmentNo: "ADJ-1",
      targetType: "生产计划",
      targetId: "99",
      targetNo: "PLAN-99",
      taskStatus: "OPEN",
      message: "复核排期",
      targetChanges: [
        {
          scopeLabel: "PO 1",
          lineLabel: "黑色 M",
          beforeQuantity: 1000,
          afterQuantity: 900,
        },
      ],
    };
    request.mockReset();
    request.mockImplementation(async (method, url, data) => {
      if (url.endsWith("/list")) return { rows: [], total: 0 };
      if (url.endsWith("/my-tasks")) return { rows: [task], total: 1 };
      if (url.endsWith("/my-tasks/101/resolve"))
        return { ...task, taskStatus: "DONE", resolution: data.reason };
      throw Error(`未授权原单访问 ${method} ${url}`);
    });
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        {
          path: "/adjust",
          name: "OrderAdjustmentManage",
          component: AdjustmentPage,
        },
      ],
    });
    await router.push({ name: "OrderAdjustmentManage" });
    await router.isReady();
    const wrapper = mount(AdjustmentPage, {
      global: { plugins: [router] },
      attachTo: document.body,
    });
    await flushPromises();
    expect(wrapper.text()).not.toContain("待分配任务");
    await wrapper
      .findAll("button")
      .find((b) => b.text().includes("我的处理任务"))
      .trigger("click");
    await flushPromises();
    expect(wrapper.text()).toContain("PLAN-99");
    expect(wrapper.text()).toContain("复核排期");
    expect(wrapper.text()).toContain("1000 → 900");
    await wrapper
      .findAll("button")
      .find((b) => b.text().replace(/\s/g, "") === "处理")
      .trigger("click");
    await flushPromises();
    const input = document.querySelector(".ant-modal textarea");
    document.querySelector(".ant-modal input[value=NO_CHANGE]").click();
    input.value = "已复核计划";
    input.dispatchEvent(new Event("input", { bubbles: true }));
    await flushPromises();
    document.querySelector(".ant-modal-footer .ant-btn-primary").click();
    await flushPromises();
    expect(request).toHaveBeenCalledWith(
      "post",
      "/order/order-adjustments/my-tasks/101/resolve",
      { mode: "NO_CHANGE", reason: "已复核计划" },
    );
    expect(request.mock.calls.some(([, url]) => url.endsWith("/source"))).toBe(
      false,
    );
    wrapper.unmount();
    permissionState.allowed = null;
  });
});

describe("任务提醒入口", () => {
  it("直接打开待处理任务，不读取原单及调整单列表", async () => {
    permissionState.allowed = [
      "order:order-adjustment:list",
      "order:order-adjustment:handle",
    ];
    request.mockReset();
    request.mockImplementation(async (method, url) => {
      if (url.endsWith("/my-tasks"))
        return {
          rows: [
            {
              taskId: "88",
              adjustmentNo: "A-88",
              targetType: "采购",
              targetNo: "BUY-88",
              taskStatus: "OPEN",
              message: "核对物料",
            },
          ],
          total: 1,
        };
      throw Error(`不应读取 ${method} ${url}`);
    });
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        {
          path: "/adjust",
          name: "OrderAdjustmentManage",
          component: AdjustmentPage,
        },
      ],
    });
    await router.push({
      name: "OrderAdjustmentManage",
      query: { tab: "my-tasks" },
    });
    await router.isReady();
    const wrapper = mount(AdjustmentPage, {
      global: { plugins: [router] },
      attachTo: document.body,
    });
    await flushPromises();
    expect(wrapper.text()).toContain("BUY-88");
    expect(request).toHaveBeenCalledWith(
      "get",
      "/order/order-adjustments/my-tasks",
      { status: "OPEN", pageNum: 1, pageSize: 20 },
    );
    expect(request.mock.calls).toHaveLength(1);
    wrapper.unmount();
    permissionState.allowed = null;
  });
});

describe("订单调整录入布局", () => {
  it("客户交期变更后才显示客户确认，日期使用 YYYY-MM-DD", async () => {
    permissionState.allowed = null;
    request.mockReset();
    request.mockImplementation(async (method, url) => {
      if (url.endsWith("/list")) return { rows: [], total: 0 };
      if (url.endsWith("/source"))
        return {
          sourceType: "CUSTOMER_ORDER",
          orderId: "10",
          orderNo: "C10",
          sourceRevision: 1,
          scopes: [
            {
              scopeKey: "p",
              label: "PO P",
              beforeDate: "2027-01-01",
              lines: [{ lineKey: "l", label: "黑色 M", beforeQuantity: 10 }],
            },
          ],
        };
      throw Error(`意外请求 ${method} ${url}`);
    });
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        {
          path: "/adjust",
          name: "OrderAdjustmentManage",
          component: AdjustmentPage,
        },
      ],
    });
    await router.push({
      name: "OrderAdjustmentManage",
      query: { sourceType: "CUSTOMER_ORDER", sourceId: "10" },
    });
    await router.isReady();
    const wrapper = mount(AdjustmentPage, {
      global: { plugins: [router] },
      attachTo: document.body,
    });
    await flushPromises();
    expect(wrapper.text()).not.toContain("客户确认记录");
    const date = wrapper.find(".ant-picker input");
    expect(date.attributes("placeholder")).toBe("选择调整日期");
    wrapper
      .findComponent(DatePicker)
      .vm.$emit("change", "2027-01-15", "2027-01-15");
    await flushPromises();
    expect(wrapper.text()).toContain("客户确认记录");
    expect(wrapper.find("table").text()).toContain("变化量");
    wrapper.unmount();
  });
});

describe("待分配及重新指派", () => {
  it("无人员目录权限可选任务候选人，失败保留窗口并携带原负责人重试", async () => {
    permissionState.allowed = [
      "order:order-adjustment:list",
      "order:order-adjustment:handle",
      "order:order-adjustment:approve",
    ];
    let attempts = 0;
    request.mockReset();
    request.mockImplementation(async (method, url, data) => {
      if (url.endsWith("/list") && url.includes("order-adjustments"))
        return { rows: [], total: 0 };
      if (url.endsWith("/unassigned"))
        return {
          rows: [
            {
              taskId: "15",
              adjustmentNo: "A15",
              targetType: "生产",
              targetNo: "P1",
              taskStatus: "OPEN",
              ownerId: "9",
              message: "复核",
            },
          ],
          total: 1,
        };
      if (url === "/order/order-adjustments/tasks/15/candidates")
        return {
          rows: [
            { userId: "7", name: "测试人员", jobNo: "007" },
            { userId: "8", name: "测试人员", jobNo: "008" },
          ],
          total: 2,
        };
      if (url.endsWith("/tasks/15/handover"))
        return method === "get"
          ? { canRegister: true, predecessorName: "原制单人" }
          : { id: "21" };
      if (url.endsWith("/tasks/15/assign")) {
        attempts++;
        if (attempts === 1) throw Error("权限已变化");
        return { taskId: "15", ownerId: "7" };
      }
      throw Error(`意外请求 ${method} ${url}`);
    });
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        {
          path: "/adjust",
          name: "OrderAdjustmentManage",
          component: AdjustmentPage,
        },
      ],
    });
    await router.push({ name: "OrderAdjustmentManage" });
    await router.isReady();
    const wrapper = mount(AdjustmentPage, {
      global: { plugins: [router] },
      attachTo: document.body,
    });
    await flushPromises();
    await wrapper
      .findAll("button")
      .find((b) => b.text().includes("待分配任务"))
      .trigger("click");
    await flushPromises();
    await wrapper
      .findAll("button")
      .find((b) => b.text().replace(/\s/g, "") === "分配")
      .trigger("click");
    await flushPromises();
    expect(document.body.textContent).toContain("测试人员 · 工号 007");
    expect(document.body.textContent).toContain("测试人员 · 工号 008");
    expect(request).toHaveBeenCalledWith(
      "get",
      "/order/order-adjustments/tasks/15/candidates",
      { pageNum: 1, pageSize: 20, keyword: "" },
    );
    expect(
      request.mock.calls.some(([, url]) => url === "/system/person/list"),
    ).toBe(false);
    const dialog = () => document.querySelector(".ant-modal");
    dialog().querySelector("input.ant-radio-input").click();
    await flushPromises();
    dialog().querySelector(".ant-modal-footer .ant-btn-primary").click();
    await flushPromises();
    expect(request).toHaveBeenCalledWith(
      "post",
      "/order/order-adjustments/tasks/15/assign",
      { ownerId: "7", previousOwnerId: "9" },
    );
    expect(formatError).toHaveBeenCalledWith(expect.objectContaining({ message: "权限已变化" }));
    expect(document.body.textContent).toContain("选择任务办理人");
    dialog().querySelector(".ant-modal-footer .ant-btn-primary").click();
    await flushPromises();
    expect(attempts).toBe(2);
    await wrapper
      .findAll("button")
      .find((b) => b.text().replace(/\s/g, "") === "交接")
      .trigger("click");
    await flushPromises();
    const transfer = document.querySelector(".ant-modal textarea");
    expect(transfer).toBeTruthy();
    transfer.value = "原负责人离职";
    transfer.dispatchEvent(new Event("input", { bubbles: true }));
    await flushPromises();
    transfer.closest(".ant-modal").querySelector(".ant-btn-primary").click();
    await flushPromises();
    const picker = document
      .querySelector("input.ant-radio-input")
      .closest(".ant-modal");
    picker.querySelector("input.ant-radio-input").click();
    await flushPromises();
    picker.querySelector(".ant-modal-footer .ant-btn-primary").click();
    await flushPromises();
    expect(request).toHaveBeenCalledWith(
      "post",
      "/order/order-adjustments/tasks/15/handover",
      { successorId: "7", previousOwnerId: "9", reason: "原负责人离职" },
    );
    wrapper.unmount();
    permissionState.allowed = null;
  });
});

describe("待分配提醒入口", () => {
  it.each([true, false])("按审核权限控制入口（%s）", async (allowed) => {
    permissionState.allowed = [
      "order:order-adjustment:list",
      "order:order-adjustment:handle",
      ...(allowed ? ["order:order-adjustment:approve"] : []),
    ];
    request.mockReset();
    request.mockImplementation(async (method, url) => {
      if (url.endsWith("/list") || url.endsWith("/unassigned"))
        return { rows: [], total: 0 };
      throw Error(`意外请求 ${method} ${url}`);
    });
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        {
          path: "/adjust",
          name: "OrderAdjustmentManage",
          component: AdjustmentPage,
        },
      ],
    });
    await router.push({
      name: "OrderAdjustmentManage",
      query: { tab: "unassigned" },
    });
    await router.isReady();
    const wrapper = mount(AdjustmentPage, {
      global: { plugins: [router] },
      attachTo: document.body,
    });
    await flushPromises();
    expect(
      request.mock.calls.some(([, url]) => url.endsWith("/unassigned")),
    ).toBe(allowed);
    if (allowed) expect(wrapper.text()).toContain("待分配处理任务");
    wrapper.unmount();
    permissionState.allowed = null;
  });
});
