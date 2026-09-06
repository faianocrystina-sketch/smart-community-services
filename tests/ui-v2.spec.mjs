import {
  test,
  expect,
  request,
} from "../frontend/node_modules/@playwright/test/index.mjs";
import { mkdir } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import { join } from "node:path";
const artifactDir = fileURLToPath(
  new URL("../output/playwright/", import.meta.url),
);
const baseURL = process.env.UI_BASE_URL || "http://localhost:5173";
const password = process.env.DEMO_PASSWORD || "Community123!";
const unique = () => `${Date.now()}${Math.floor(Math.random() * 1000)}`;
const tomorrow = () =>
  new Date(Date.now() + 86400000 + 8 * 3600000).toISOString().slice(0, 10);
async function login(page, username) {
  await page.goto("/login");
  await page.locator('input[name="username"]').fill(username);
  await page.locator('input[name="password"]').fill(password);
  await page.getByRole("button", { name: "登录社区", exact: true }).click();
  await expect(page.locator("main")).toBeVisible();
}
async function apiUser(username) {
  const api = await request.newContext({ baseURL });
  let csrf = await (await api.get("/api/v1/auth/csrf")).json();
  const response = await api.post("/api/v1/auth/login", {
    data: { username, password },
    headers: { [csrf.headerName]: csrf.token },
  });
  expect(response.ok(), await response.text()).toBeTruthy();
  csrf = await (await api.get("/api/v1/auth/csrf")).json();
  return {
    api,
    post: async (path, data = {}) => {
      const r = await api.post(`/api/v1${path}`, {
        data,
        headers: { [csrf.headerName]: csrf.token },
      });
      expect(r.ok(), await r.text()).toBeTruthy();
      return r.json();
    },
  };
}
async function field(dialog, label, value) {
  await dialog
    .locator(".el-form-item")
    .filter({
      has: dialog.page().locator(".el-form-item__label", { hasText: label }),
    })
    .first()
    .locator("input,textarea")
    .first()
    .fill(value);
}
for (const [username, paths] of [
  [
    "resident",
    [
      "/tasks",
      "/household",
      "/bills",
      "/assets",
      "/resources",
      "/reservations",
      "/operations",
      "/assistant",
    ],
  ],
  [
    "admin",
    [
      "/tasks",
      "/household",
      "/finance",
      "/bills",
      "/assets",
      "/inspections",
      "/resources",
      "/reservations",
      "/operations",
      "/operations?tab=alerts",
      "/operations?tab=jobs",
      "/reports",
      "/admin/knowledge",
    ],
  ],
  ["finance", ["/finance", "/bills", "/tasks"]],
]) {
  test(`${username} 二期业务入口加载且无脚本错误`, async ({ page }) => {
    test.setTimeout(120000);
    const errors = [];
    page.on("pageerror", (e) => errors.push(e.message));
    page.on("response", (r) => {
      if (r.status() >= 500 && r.url().includes("/api/"))
        errors.push(`${r.status()} ${r.url()}`);
    });
    await login(page, username);
    for (const path of paths) {
      await page.goto(path);
      await expect(page.locator("main")).toBeVisible();
      await expect(page.locator(".el-skeleton")).toHaveCount(0);
      await expect(page.getByText("暂时未能加载", { exact: true })).toHaveCount(
        0,
      );
    }
    expect(errors).toEqual([]);
    await page.goto("/");
    await expect(page.locator(".el-skeleton")).toHaveCount(0);
    await mkdir(artifactDir, { recursive: true });
    await page.screenshot({
      path: join(artifactDir, `v2-${username}-desktop.png`),
      fullPage: true,
    });
  });
}
test("管理员可从界面录入设施并查看真实履历", async ({ page }) => {
  await login(page, "admin");
  await page.goto("/assets");
  await page.getByRole("button", { name: "新增设施", exact: true }).click();
  const dialog = page.getByRole("dialog", { name: "新增设施" }),
    name = `浏览器巡检设施 ${unique()}`;
  await dialog.getByPlaceholder("例如：LIGHT-001").fill(`BROWSER-${unique()}`);
  await dialog.getByPlaceholder("例如：1 号楼入口照明").fill(name);
  await field(dialog, "位置", "社区东侧花园");
  await dialog.getByRole("button", { name: "确认提交" }).click();
  await expect(dialog).toBeHidden();
  const card = page.locator(".asset-card").filter({ hasText: name });
  await expect(card).toBeVisible();
  await card.getByRole("button", { name: "设施履历" }).click();
  await expect(page.getByRole("dialog", { name: "设施履历" })).toContainText(
    name,
  );
});
test("居民从真实资源日历预约后可取消", async ({ page }) => {
  const admin = await apiUser("admin"),
    name = `浏览器预约空间 ${unique()}`;
  await admin.post("/resources", {
    name,
    location: "社区一楼",
    description: "浏览器验收资源",
    peopleCapacity: 20,
    slotMinutes: 60,
    capacity: 1,
    openTime: "08:00",
    closeTime: "20:00",
    enabled: true,
  });
  await admin.api.dispose();
  await login(page, "resident");
  await page.goto("/resources");
  await page.getByPlaceholder("搜索场地或资源").fill(name);
  await page.getByPlaceholder("使用日期").fill(tomorrow());
  await page.getByPlaceholder("使用日期").press("Enter");
  await page.getByRole("button", { name: "查询资源", exact: true }).click();
  await page
    .locator(".resource-card")
    .filter({ hasText: name })
    .getByRole("button", { name: "查看时段" })
    .click();
  const calendar = page.getByRole("dialog", { name: `${name} · 开放时段` });
  await calendar.locator(".slot-button:not([disabled])").first().click();
  await calendar.getByPlaceholder("例如：家庭阅读分享").fill("浏览器验收预约");
  await calendar.getByRole("button", { name: "确认预约", exact: true }).click();
  const confirm = page.getByRole("dialog", { name: "确认预约信息" });
  await expect(confirm).toContainText(tomorrow());
  await confirm.getByRole("button", { name: "确认提交" }).click();
  await expect(page).toHaveURL(/\/reservations$/);
  const row = page.locator(".booking-row").filter({ hasText: name });
  await expect(row).toContainText("已预约");
  await row.getByRole("button", { name: "取消预约" }).click();
  await page
    .getByRole("dialog", { name: "确认取消" })
    .getByRole("button", { name: "确认提交" })
    .click();
  await expect(row).toContainText("已取消");
});
test("助手草稿需要用户确认才生成报修，结果包含真实单号", async ({ page }) => {
  await login(page, "resident");
  await page.goto("/assistant");
  const text = `帮我报修：1 号楼 101 室厨房水龙头漏水，今天上午发现 ${unique()}`;
  await page.getByRole("textbox", { name: "向社区助手提问" }).fill(text);
  await page.getByRole("button", { name: "发送", exact: true }).click();
  await expect(
    page.getByRole("button", { name: "查看并确认草稿" }).last(),
  ).toBeVisible();
  await page.getByRole("button", { name: "查看并确认草稿" }).last().click();
  const dialog = page.getByRole("dialog", { name: "报修申请 · 确认信息" });
  await expect(dialog).toContainText("具体位置");
  await expect(dialog).not.toContainText("办理成功");
  await dialog.getByRole("button", { name: "确认并提交办理" }).click();
  await expect(dialog).toContainText("办理成功");
  await expect(dialog).toContainText(/真实业务编号 #\d+/);
  await dialog.getByRole("link", { name: "查看业务记录" }).click();
  await expect(page).toHaveURL(/\/repairs\/\d+$/);
});
test("手机端家庭、资源与助手界面没有横向溢出", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await login(page, "resident");
  for (const path of [
    "/household",
    "/resources",
    "/reservations",
    "/assistant",
  ]) {
    await page.goto(path);
    await expect(page.locator("main")).toBeVisible();
    await expect(page.locator(".el-skeleton")).toHaveCount(0);
    expect(
      await page.evaluate(
        () => document.documentElement.scrollWidth <= innerWidth + 1,
      ),
      path,
    ).toBe(true);
  }
  await mkdir(artifactDir, { recursive: true });
  await page.screenshot({
    path: join(artifactDir, "v2-assistant-mobile.png"),
    fullPage: true,
  });
});

test("线下收款经另一位财务人员复核后余额更新", async ({ page, browser }) => {
  test.setTimeout(120000);
  const admin = await apiUser("admin"),
    resident = await apiUser("resident"),
    user = await (await resident.api.get("/api/v1/auth/me")).json();
  const rule = await admin.post("/billing/rules", {
    code: `UI_FEE_${unique()}`,
    name: "浏览器演示费用",
    unit: "户",
    unitPrice: "19.85",
    quantity: "1",
    description: "虚构线下收款验收",
    status: "APPROVED",
  });
  const preview = await admin.post("/billing/batches/preview", {
    period: tomorrow().slice(0, 7),
    dueDate: tomorrow(),
    houseIds: [user.houseId],
    ruleIds: [rule.id],
  });
  const batch = await admin.post(`/billing/batches/${preview.id}/publish`),
    bill = batch.bills[0],
    reference = `UI-PAY-${unique()}`;
  await login(page, "admin");
  await page.goto(`/bills/${bill.id}`);
  const detail = page.getByRole("dialog", { name: "账单明细", exact: true });
  await expect(detail).toBeVisible();
  await detail.getByRole("button", { name: "登记线下收款" }).click();
  const dialog = page.getByRole("dialog", {
    name: "登记线下收款",
    exact: true,
  });
  await dialog.getByPlaceholder("例如：20.00").fill("19.85");
  await dialog.getByPlaceholder("请输入线下凭据或演示凭据编号").fill(reference);
  await dialog.getByRole("button", { name: "确认提交" }).click();
  await expect(dialog).toBeHidden();
  await page.goto("/finance");
  await page.getByText("收款复核", { exact: true }).click();
  const own = page.locator(".el-table__row").filter({ hasText: reference });
  await expect(
    own.getByRole("button", { name: "需其他财务复核" }),
  ).toBeDisabled();
  const financeContext = await browser.newContext({ baseURL }),
    financePage = await financeContext.newPage();
  await login(financePage, "finance");
  await financePage.goto("/finance");
  await financePage.getByText("收款复核", { exact: true }).click();
  const row = financePage
    .locator(".el-table__row")
    .filter({ hasText: reference });
  await row.getByRole("button", { name: "核对登记" }).click();
  await financePage
    .getByRole("dialog", { name: "复核线下收款" })
    .getByRole("button", { name: "确认提交" })
    .click();
  await expect(row).toContainText("已批准");
  const result = await (
    await resident.api.get(`/api/v1/bills/${bill.id}`)
  ).json();
  expect(result.paidAmount).toBe("19.85");
  expect(result.outstandingAmount).toBe("0.00");
  await financeContext.close();
  await admin.api.dispose();
  await resident.api.dispose();
});
test("巡检界面提交异常图片后保留关联报修", async ({ page }) => {
  test.setTimeout(120000);
  const admin = await apiUser("admin"),
    key = unique(),
    asset = await admin.post("/assets", {
      code: `UI-CHECK-${key}`,
      name: `浏览器现场设施 ${key}`,
      category: "FACILITY",
      location: "社区测试区域",
      status: "ACTIVE",
      description: "仅用于演示检查",
    }),
    template = await admin.post("/inspections/templates", {
      name: `浏览器模板 ${key}`,
      items: [{ label: "设施外观与运行", requiredPhoto: true }],
    });
  const assignees = await (
    await admin.api.get("/api/v1/inspections/assignees")
  ).json();
  const plan = await admin.post("/inspections/plans", {
    name: `浏览器巡检计划 ${key}`,
    assetId: asset.id,
    templateId: template.id,
    assigneeId: assignees[0].id,
    startDate: new Date(Date.now() + 8 * 3600000).toISOString().slice(0, 10),
    intervalDays: 7,
  });
  await admin.post("/inspections/generate");
  const tasks = await (
      await admin.api.get("/api/v1/inspections/tasks?status=PENDING&size=100")
    ).json(),
    task = tasks.items.find((x) => x.planId === plan.id);
  expect(task).toBeTruthy();
  await login(page, "admin");
  await page.goto(`/inspections?task=${task.id}`);
  const dialog = page.getByRole("dialog", { name: "填写巡检结果" });
  await dialog.getByText("发现异常", { exact: true }).click();
  await dialog
    .getByPlaceholder("请描述异常，提交后将生成关联报修")
    .fill("现场发现外壳损坏，需要维修");
  await dialog
    .locator("input[type=file]")
    .setInputFiles({
      name: "inspection-demo.png",
      mimeType: "image/png",
      buffer: Buffer.from(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a/1sAAAAASUVORK5CYII=",
        "base64",
      ),
    });
  await expect(dialog.locator(".inspection-images img")).toHaveCount(1);
  await dialog.getByRole("button", { name: "提交巡检结果" }).click();
  await expect(dialog).toBeHidden();
  await page.goto(`/inspections?task=${task.id}`);
  const saved = page.getByRole("dialog", { name: "巡检记录" });
  await expect(saved).toContainText("现场发现外壳损坏");
  await expect(
    saved.getByRole("link", { name: /查看关联维修 #/ }),
  ).toBeVisible();
  await admin.api.dispose();
});

test("账单助手展示真实逐项差额并经确认提交异议", async ({ page }) => {
  test.setTimeout(120000);
  const admin = await apiUser("admin"),
    key = unique(),
    username = `ui_bill_${key}`;
  await admin.post("/auth/register", {
    username,
    password,
    displayName: "浏览器账单体验居民",
    phone: "",
  });
  const resident = await apiUser(username),
    house = await admin.post("/houses", {
      building: `演示验收楼 ${key}`,
      unit: "1 单元",
      room: "101",
    }),
    member = await resident.post("/households/applications", {
      houseId: house.id,
      identity: "OWNER",
    });
  await admin.post(`/households/members/${member.id}/review`, {
    approved: true,
    reason: "虚构浏览器验收身份",
    canManageBills: true,
  });
  const fee = await admin.post("/billing/rules", {
      code: `BASIC_${key}`,
      name: "基础服务演示费",
      unit: "户",
      unitPrice: "27.50",
      quantity: "1",
      description: "虚构基础服务说明",
      status: "APPROVED",
    }),
    extra = await admin.post("/billing/rules", {
      code: `EXTRA_${key}`,
      name: "公共维护演示费",
      unit: "户",
      unitPrice: "6.75",
      quantity: "1",
      description: "虚构新增维护说明",
      status: "APPROVED",
    });
  const current = tomorrow().slice(0, 7),
    date = new Date(current + "-01T00:00:00Z");
  date.setUTCMonth(date.getUTCMonth() - 1);
  const previous = date.toISOString().slice(0, 7);
  for (const [period, ruleIds] of [
    [previous, [fee.id]],
    [current, [fee.id, extra.id]],
  ]) {
    const batch = await admin.post("/billing/batches/preview", {
      period,
      ruleIds,
      houseIds: [house.id],
      dueDate: tomorrow(),
    });
    await admin.post(`/billing/batches/${batch.id}/publish`);
  }
  await login(page, username);
  await page.goto("/assistant");
  await page
    .getByRole("textbox", { name: "向社区助手提问" })
    .fill("解释一下我的最新账单，为什么本期费用变多了");
  await page.getByRole("button", { name: "发送", exact: true }).click();
  const comparison = page.locator(".assistant-bill-comparison");
  await expect(comparison).toBeVisible();
  await expect(comparison).toContainText("¥ 34.25");
  await expect(comparison).toContainText("¥ 27.50");
  await expect(comparison).toContainText("¥ 6.75");
  await expect(comparison).toContainText("公共维护演示费");
  await expect(
    comparison.getByRole("link", { name: "查看本期账单及收费依据 →" }),
  ).toHaveAttribute("href", /\/bills\/\d+/);
  await page.setViewportSize({ width: 390, height: 844 });
  await expect
    .poll(() =>
      page.evaluate(
        () => document.documentElement.scrollWidth <= innerWidth + 1,
      ),
    )
    .toBe(true);
  await page.screenshot({
    path: join(artifactDir, "v2-assistant-bill-mobile.png"),
    fullPage: true,
  });
  await page
    .locator(".assistant-options button")
    .filter({ hasText: "提交账单异议" })
    .click();
  const draft = page.getByRole("dialog", { name: "账单异议 · 确认信息" });
  await expect(draft).toContainText("请核查本账期收费项目和金额差异");
  await draft.getByRole("button", { name: "确认并提交办理" }).click();
  await expect(draft).toContainText("办理成功");
  const bills = await (await resident.api.get("/api/v1/bills")).json(),
    detail = await (
      await resident.api.get(
        `/api/v1/bills/${bills.items.find((b) => b.period === current).id}`,
      )
    ).json();
  expect(detail.disputes).toHaveLength(1);
  expect(detail.disputes[0].status).toBe("PENDING");
  await resident.api.dispose();
  await admin.api.dispose();
});
