import type { User, StaffPermission } from "./types";
export const permissionNames: Record<StaffPermission, string> = {
  FINANCE: "财务管理",
  INSPECTION: "设施巡检",
  RESOURCE: "资源管理",
  DISPATCH: "工单调度",
};
export function hasPermission(user: User | null, permission: StaffPermission) {
  return (
    user?.role === "ADMIN" ||
    (user?.role === "STAFF" && !!user.permissions?.includes(permission))
  );
}
export function canReadBills(user: User | null) {
  return (
    hasPermission(user, "FINANCE") ||
    (user?.role === "RESIDENT" && !!user.canManageBills)
  );
}
