/*
 * 修改标记：ZY-ERP-20261221-生产工作台标准列表，核对分页与重复提示
 * 修改标记：ZY-ERP-20261221-生产计划工作台，按订单和投产范围汇总
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 最近测试时间：2026-12-21
 * 测试人员：待确认（Codex 自动化验证）
 * 测试状态：本地隔离验证，未部署
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 文件版本：1.0.0
 * 文件用途：生产计划工作台组件测试
 * 功能目的：验证订单穿透、筛选和分项路由。
 * 设计思路：用合成响应隔离权限和来源切换。
 * 实现方法：挂载工作台，模拟查询与操作并断言路由。
 * 关键约束：不连接业务库或模拟真实签收。
 * 依赖与引用：frontend/src/views/ProductionWorkbench.vue
 * 初始开发人员：JY
 * 初始开发时间：2026-12-21
 * 当前责任人：JY
 */
import { describe, it, expect, vi } from "vitest";
import { mount, flushPromises } from "@vue/test-utils";
import { nextTick } from "vue";
const { get, push, state, permission } = await vi.hoisted(async () => {
  const { reactive } = await import("vue");
  return {
    get: vi.fn(),
    push: vi.fn(),
    state: reactive({ name: "ProductionPlanManage", query: {} }),
    permission: vi.fn(() => true),
  };
});
vi.mock("../src/api", () => ({ default: { get } }));
vi.mock("../src/utils/perms", () => ({ can: permission }));
vi.mock("vue-router", () => ({
  useRoute: () => state,
  useRouter: () => ({ push, resolve: (location) => { push(location); return { href: "" }; }, replace: vi.fn() }),
}));
import Workbench from "../src/views/ProductionWorkbench.vue";
describe("生产工作台", () => {
  it("按订单查看分项并穿透排期，实收未接入不显示为零", async () => {
    const order = {
      sourceType: "CUSTOMER_ORDER",
      orderId: "1",
      orderNo: "SO1",
      poNumbers: ["PO1"],
      risks: [{ message: "待复核" }, { message: "待复核" }, { message: "待排期" }],
    };
    get.mockImplementation((url) =>
      Promise.resolve({
        code: 200,
        data:
          url === "/production/workbench"
            ? { rows: [order], total: 1 }
            : {
                order,
                plans: [],
                demands: [],
                arrivals: [{ id: "a", workNo: "DL1" }],
                schedules: [{ id: "s", workNo: "PQ1", groups: [] }],
                outsourcing: [],
                risks: [{code:"MATERIAL_AFTER_STAGE", documentId:"s", message:"齐料晚于开工"}],
                arrivalBatches: [
                  {
                    workId: "a",
                    workNo: "DL1",
                    materialName: "布",
                    expectedQuantity: 10,
                    actualQuantity: null,
                  },
                ],
              },
      }),
    );
    const wrapper = mount(Workbench, { global: { stubs: { iframe: true } } });
    await flushPromises();
    expect(wrapper.text()).toContain("待复核 ×2");
    expect(wrapper.text()).toContain("待排期");
    const table = wrapper.findComponent({ name: "FoundationTable" });
    expect(table.props("serverTotal")).toBe(1);
    table.vm.$emit("pageChange", 2, 50);
    await flushPromises();
    expect(get).toHaveBeenLastCalledWith("/production/workbench", { params: expect.objectContaining({ page: 2, size: 50 }) });
    await wrapper.findAll("a").find((a) => a.text() === "SO1").trigger("click");
    await flushPromises();
    await nextTick();
    expect(get).toHaveBeenCalledWith(
      "/production/workbench/CUSTOMER_ORDER/1",
      expect.anything(),
    );
    await wrapper.find(".risk-box button").trigger("click");
    expect(push).toHaveBeenCalledWith({
      name: "ProductionSchedules",
      query: { workId: "s" },
    });
    push.mockClear();
    const tabs = wrapper.findAll(".section-tabs button");
    expect(tabs).toHaveLength(6);
    await tabs[2].trigger("click");
    expect(tabs[2].attributes("aria-pressed")).toBe("true");
    expect(wrapper.text()).toContain("实收 待回传");
    expect(wrapper.text()).toContain("PQ1");
    await tabs[3].trigger("click");
    const link = wrapper.findAll("a").find((a) => a.text() === "PQ1");
    await link.trigger("click");
    expect(push).toHaveBeenCalledWith({
      name: "ProductionSchedules",
      query: { workId: "s" },
    });
  });
  it("详情加载或失败时可返回并恢复表体滚动", async () => {
    state.query = {};
    const order = { sourceType: "CUSTOMER_ORDER", orderId: "fail", orderNo: "SO-FAIL" };
    let rejectDetail;
    get.mockImplementation((url) => url === "/production/workbench"
      ? Promise.resolve({ code: 200, data: { rows: [order], total: 1 } })
      : new Promise((_, reject) => { rejectDetail = reject; }));
    const scrollTo = vi.spyOn(window, "scrollTo").mockImplementation(() => {});
    const wrapper = mount(Workbench);
    await flushPromises();
    const body = wrapper.find(".ant-table-body").element;
    body.scrollTop = 130;
    body.scrollLeft = 45;
    await wrapper.findAll("a").find(a => a.text() === "SO-FAIL").trigger("click");
    expect(wrapper.findAll("button").some(button => button.text() === "返回订单总览")).toBe(true);
    rejectDetail(new Error("详情加载失败"));
    await flushPromises();
    expect(wrapper.text()).toContain("详情加载失败");
    await wrapper.findAll("button").find(button => button.text() === "返回订单总览").trigger("click");
    await flushPromises();
    expect(wrapper.find(".ant-table-body").element.scrollTop).toBe(130);
    expect(wrapper.find(".ant-table-body").element.scrollLeft).toBe(45);
    wrapper.unmount();
    scrollTo.mockRestore();
  });
  it("自主订单隐藏未接入分项的新增，路由切换不会显示上一单", async () => {
    const doc = (id, type) => ({
      order: {
        sourceType: type,
        orderId: id,
        orderNo: `单${id}`,
        canPlan: true,
        poNumbers: [],
      },
      plans: [],
      demands: [],
      arrivals: [],
      schedules: [],
      outsourcing: [],
      risks: [],
      arrivalBatches: [],
      arrivalUnplanned: [],
    });
    state.query = { sourceType: "SELF_ORDER", orderId: "1" };
    get.mockImplementation((url) =>
      Promise.resolve({
        code: 200,
        data: doc(url.endsWith("/2") ? "2" : "1", "SELF_ORDER"),
      }),
    );
    const wrapper = mount(Workbench, { global: { stubs: { iframe: true } } });
    await flushPromises();
    expect(wrapper.text()).toContain("单1");
    expect(wrapper.text()).toContain("新建投产计划");
    expect(wrapper.text()).not.toContain("新建到料计划");
    state.query = { sourceType: "SELF_ORDER", orderId: "2" };
    await nextTick();
    expect(wrapper.text()).not.toContain("单1");
    await flushPromises();
    expect(wrapper.text()).toContain("单2");
    wrapper.unmount();
  });
  it("按物料筛选预计批次和未排期", async () => {
    state.query = { sourceType: "CUSTOMER_ORDER", orderId: "3" };
    const order = {
      sourceType: "CUSTOMER_ORDER",
      orderId: "3",
      orderNo: "SO3",
      canPlan: true,
      poNumbers: [],
    };
    get.mockResolvedValue({
      code: 200,
      data: {
        order,
        plans: [],
        demands: [],
        arrivals: [{ id: "a", workNo: "DL" }],
        schedules: [],
        outsourcing: [],
        risks: [],
        arrivalBatches: [
          { workId: "a", workNo: "DL", materialName: "面料" },
          { workId: "a", workNo: "DL", materialName: "纽扣" },
        ],
        arrivalUnplanned: [
          { materialName: "面料", unplannedQuantity: 5 },
          { materialName: "纽扣", unplannedQuantity: 8 },
        ],
      },
    });
    const wrapper = mount(Workbench, { global: { stubs: { iframe: true } } });
    await flushPromises();
    await wrapper
      .find('input[placeholder="筛选物料、颜色或规格"]')
      .setValue("面料");
    expect(wrapper.text()).toContain("面料");
    expect(wrapper.text()).toContain("工段待核对");
    expect(wrapper.text()).not.toContain("纽扣");
    wrapper.unmount();
  });
  it("自主订单选择投产后按投产范围新建分项", async () => {
    state.query = { sourceType: "SELF_ORDER", orderId: "9", planId: "22" };
    const order = { sourceType: "SELF_ORDER", orderId: "9", orderNo: "自主9", canPlan: true, poNumbers: [] };
    get.mockResolvedValue({ code: 200, data: { order, plans: [{ id: "22", outputNo: "TC22" }], demands: [], arrivals: [], schedules: [], outsourcing: [], risks: [], arrivalBatches: [], arrivalUnplanned: [] } });
    const wrapper = mount(Workbench, { global: { stubs: { iframe: true } } });
    await flushPromises();
    const create = wrapper.findAll("button").find((button) => button.text().includes("新建到料计划"));
    expect(create).toBeTruthy();
    push.mockClear();
    await create.trigger("click");
    expect(push).toHaveBeenCalledWith({ name: "ProductionArrivalPlans", query: { create: "1", planId: "22" } });
    wrapper.unmount();
  });

  it("按批次展示投产、到料和排期，并保留未知实收", async () => {
    state.query = { sourceType: "CUSTOMER_ORDER", orderId: "42" };
    const order = { sourceType: "CUSTOMER_ORDER", orderId: "42", orderNo: "SO42", canPlan: true, poNumbers: ["PO42"] };
    get.mockResolvedValue({ code: 200, data: {
      order,
      plans: [{ id: "p", outputNo: "TC42", groups: [{ poNumber: "PO42", deliveryIndex: 2, dueDate: "2026-12-31", committedTotal: 10, extraTotal: 1, productionTotal: 11, lines: [{ lineKey: "l", productionMode: "single", children: [{styleName:"不重复展示单款"}], styleCode: "K42", styleName: "上衣", colorName: "蓝", sizeName: "M", committed: 10, extra: 1, production: 11 }] }] }],
      demands: [], arrivals: [{ id: "a", workNo: "DL42" }],
      arrivalCoverage: [{ materialKey: "fabric", materialName: "面料", poNumber: "PO42", deliveryIndex: 2, requiredQuantity: 10, scheduledQuantity: 6, unplannedQuantity: 4, customerQuantity: 10, purchaseQuantity: 0, mixedQuantity: 0 }],
      arrivalBatches: [{ materialKey: "fabric", materialName: "面料", workId: "a", workNo: "DL42", supply: "customer", stageName: "裁剪", expectedDate: "2026-12-25", expectedQuantity: 6, actualQuantity: null, allocations: [{ poNumber: "PO42", deliveryIndex: 2, quantity: 6 }] }],
      schedules: [{ id: "s", planId: "p", workNo: "PQ42", groups: [{ poNumber: "PO42", deliveryIndex: 2, dueDate: "2026-12-31", shippingDate: "2026-12-30", stages: [{ key: "sew", name: "缝制", start: "2026-12-26", end: "2026-12-29" }] }] }],
      outsourcing: [], risks: [{ code: "STAGE_LATE", documentId: "s", poNumber: "PO42", message: "工段风险" }],
    } });
    const wrapper = mount(Workbench, { global: { stubs: { iframe: true, ProductionTaskPanel: true, WorkbenchDemand: true } } });
    await flushPromises();
    expect(wrapper.text()).toContain("K42 / 上衣");
    expect(wrapper.text()).toContain("PO42 · 第3批");
    expect(wrapper.text()).not.toContain("不重复展示单款");
    const tabs = wrapper.findAll(".section-tabs button");
    await tabs[2].trigger("click");
    expect(wrapper.text()).toContain("未排 4");
    expect(wrapper.text()).toContain("实收 待回传");
    expect(wrapper.text()).toContain("裁剪");
    expect(wrapper.text()).toContain("生产任务");
    await tabs[3].trigger("click");
    expect(wrapper.text()).toContain("缝制：2026-12-26 ～ 2026-12-29");
    expect(wrapper.text()).toContain("工段风险");
    wrapper.unmount();
  });

  it("空排期可从投产单号选择范围并加载", async () => {
    state.query = { sourceType: "CUSTOMER_ORDER", orderId: "55" };
    const order = { sourceType: "CUSTOMER_ORDER", orderId: "55", orderNo: "SO55", canPlan: true, poNumbers: [] };
    get.mockResolvedValue({ code: 200, data: { order, plans: [{ id: "55", outputNo: "TC55", status: "confirmed" }], demands: [], arrivals: [], schedules: [], outsourcing: [], risks: [], arrivalBatches: [], arrivalUnplanned: [] } });
    const wrapper = mount(Workbench, { global: { stubs: { iframe: true, ProductionTaskPanel: true, WorkbenchDemand: true } } });
    await flushPromises();
    await wrapper.findAll(".section-tabs button")[3].trigger("click");
    const empty = wrapper.findAll(".empty-next").find(item => item.text().includes("暂无工段排期"));
    expect(empty.text()).toContain("TC55（已审核）");
    await empty.find("a").trigger("click");
    await flushPromises();
    expect(get).toHaveBeenLastCalledWith("/production/workbench/CUSTOMER_ORDER/55", { params: { planId: "55", poNumber: undefined } });
    expect(wrapper.text()).toContain("新建工段排期");
    wrapper.unmount();
  });

});
