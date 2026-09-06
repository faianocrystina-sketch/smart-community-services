import type { User, RepairDetail, Role, Activity } from "./types";
import { hasPermission } from "./permissions";
export const categories = {
  PLUMBING: "水电维修",
  FACILITY: "公共设施",
  ENVIRONMENT: "环境卫生",
  OTHER: "其他事项",
};
export const repairStatuses = {
  PENDING: "待分派",
  ASSIGNED: "已分派",
  PROCESSING: "处理中",
  CONFIRMING: "待确认",
  COMPLETED: "已完成",
  CANCELLED: "已取消",
};
export const statusLabels: Record<string, string> = {
  ...repairStatuses,
  APPROVED: "已通过",
  REJECTED: "已驳回",
  CLOSED: "已办结",
  DRAFT: "草稿",
  PUBLISHED: "已发布",
  WITHDRAWN: "已撤下",
};
export const roleNames: Record<Role, string> = {
  RESIDENT: "居民中心",
  STAFF: "工作人员工作台",
  ADMIN: "物业管理后台",
};
export const dateTime = (value: string | null | undefined) =>
  value && Number.isFinite(shanghaiTime(value))
    ? new Intl.DateTimeFormat("zh-CN", {
        timeZone: "Asia/Shanghai",
        year: "numeric",
        month: "2-digit",
        day: "2-digit",
        hour: "2-digit",
        minute: "2-digit",
        hour12: false,
      }).format(new Date(shanghaiTime(value)))
    : "—";
export const dateOnly = (value: string) => dateTime(value).split(" ")[0];
export const shanghaiTime = (value: string) =>
  new Date(
    /[Zz]$|[+-]\d{2}:\d{2}$/.test(value)
      ? value
      : `${value.length === 10 ? value + "T00:00:00" : value}+08:00`,
  ).getTime();
export function repairActions(
  user: User | null,
  repair: RepairDetail,
): string[] {
  if (!user) return [];
  const dispatchActions =
    hasPermission(user, "DISPATCH") &&
    ["PENDING", "ASSIGNED", "PROCESSING"].includes(repair.status)
      ? ["assign"]
      : [];
  if (user.role === "STAFF" && user.id === repair.assigneeId)
    return [
      ...dispatchActions,
      ...(!repair.pausedAt
        ? repair.status === "ASSIGNED"
          ? ["start"]
          : repair.status === "PROCESSING"
            ? ["resolve"]
            : []
        : []),
    ];
  if (user.role !== "RESIDENT") return dispatchActions;
  if (repair.pausedAt) return [];
  if (user.role !== "RESIDENT" || user.id !== repair.residentId) return [];
  if (["PENDING", "ASSIGNED"].includes(repair.status)) return ["cancel"];
  if (repair.status === "CONFIRMING") return ["confirm", "return"];
  if (repair.status === "COMPLETED" && !repair.rating) return ["rate"];
  return [];
}
export function activityAction(
  activity: Activity,
  user: User | null,
  now = Date.now(),
): { label: string; action: string | null; disabled: boolean } {
  if (activity.status === "CANCELLED")
    return { label: "活动已取消", action: null, disabled: true };
  if (activity.status !== "PUBLISHED")
    return { label: "尚未开放", action: null, disabled: true };
  if (now >= shanghaiTime(activity.registrationDeadline))
    return {
      label: activity.registered ? "已报名 · 报名已截止" : "报名已截止",
      action: null,
      disabled: true,
    };
  if (activity.registered)
    return { label: "取消报名", action: "unregister", disabled: false };
  if (user?.role !== "RESIDENT")
    return { label: "仅居民可报名", action: null, disabled: true };
  if (!user.houseId)
    return { label: "认证后可报名", action: null, disabled: true };
  if (activity.registeredCount >= activity.capacity)
    return { label: "名额已满", action: null, disabled: true };
  return { label: "报名参加", action: "register", disabled: false };
}
