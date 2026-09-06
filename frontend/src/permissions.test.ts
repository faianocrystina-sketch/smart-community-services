import { describe, it, expect } from "vitest";
import { canReadBills, hasPermission } from "./permissions";
import { repairActions, dateTime } from "./domain";
import type { User, RepairDetail } from "./types";
const user: User = {
  id: 1,
  username: "staff",
  displayName: "工作人员",
  phone: "",
  role: "STAFF",
  enabled: true,
  houseId: null,
  houseLabel: null,
};
describe("岗位与家庭账单权限", () => {
  it("维修身份不隐含财务权限，岗位须明确授予", () => {
    expect(hasPermission(user, "FINANCE")).toBe(false);
    expect(canReadBills(user)).toBe(false);
    expect(canReadBills({ ...user, permissions: ["FINANCE"] })).toBe(true);
    expect(
      hasPermission({ ...user, permissions: ["INSPECTION"] }, "DISPATCH"),
    ).toBe(false);
  });
  it("管理员具有所有岗位权限", () => {
    for (const permission of [
      "FINANCE",
      "INSPECTION",
      "RESOURCE",
      "DISPATCH",
    ] as const)
      expect(hasPermission({ ...user, role: "ADMIN" }, permission)).toBe(true);
  });
  it("有效房屋不自动授予居民账单权限", () => {
    const resident = { ...user, role: "RESIDENT" as const, houseId: 2 };
    expect(canReadBills(resident)).toBe(false);
    expect(canReadBills({ ...resident, canManageBills: true })).toBe(true);
    expect(canReadBills(null)).toBe(false);
  });
  it("暂停工单不显示开始处理，调度仍可改派", () => {
    const repair = {
      id: 1,
      status: "ASSIGNED",
      assigneeId: 1,
      residentId: 2,
      pausedAt: "2026-09-06T10:00:00",
    } as RepairDetail;
    expect(repairActions(user, repair)).toEqual([]);
    expect(
      repairActions({ ...user, permissions: ["DISPATCH"] }, repair),
    ).toEqual(["assign"]);
  });
  it("日期型巡检待办也能格式化，不会让首页崩溃", () => {
    expect(dateTime("2026-09-06")).toContain("2026/09/06");
    expect(dateTime("invalid")).toBe("—");
  });
});
