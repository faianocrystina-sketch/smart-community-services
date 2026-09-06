import type { Category, Repair, Attachment, User } from "./types";
export interface Page<T> {
  items: T[];
  total: number;
  page: number;
  size: number;
}
export interface Asset {
  id: number;
  code: string;
  name: string;
  category: Category;
  location: string;
  status: "ACTIVE" | "MAINTENANCE" | "RETIRED";
  description: string;
  inspections?: InspectionTask[];
  repairs?: Repair[];
  incidents?: Incident[];
}
export interface InspectionTemplate {
  id: number;
  name: string;
  items: { label: string; requiredPhoto: boolean }[];
}
export interface InspectionPlan {
  id: number;
  name: string;
  assetId: number;
  assetName: string;
  templateId: number;
  assigneeId: number;
  assigneeName: string;
  startDate: string;
  intervalDays: number;
  enabled: boolean;
}
export interface InspectionTask {
  id: number;
  name?: string;
  planName?: string;
  assetName: string;
  assetId: number;
  assigneeName: string;
  dueDate: string;
  cycleDate?: string;
  status: "PENDING" | "COMPLETED" | "SKIPPED";
  kind: "ROUTINE" | "RECHECK";
  skipReason?: string;
  items?: { itemIndex: number; label: string; requiredPhoto: boolean }[];
  results?: {
    itemIndex: number;
    outcome: string;
    note: string;
    repairId: number | null;
    attachments: Attachment[];
  }[];
}
export interface Resource {
  id: number;
  name: string;
  location: string;
  description: string;
  peopleCapacity: number;
  slotMinutes: number;
  capacity: number;
  openTime: string;
  closeTime: string;
  enabled: boolean;
  slots?: Slot[];
}
export interface Slot {
  id: number;
  resourceId: number;
  startsAt: string;
  endsAt: string;
  capacity: number;
  occupied: number;
  available: number;
  status: "OPEN" | "CLOSED";
  closeReason: string;
}
export interface Reservation {
  id: number;
  resourceId: number;
  resourceName: string;
  residentName?: string;
  purpose: string;
  people: number;
  status: string;
  slots: Slot[];
  startsAt?: string;
  endsAt?: string;
  createdAt?: string;
  expiresAt?: string;
  reservationId?: number;
}
export interface Incident {
  id: number;
  title: string;
  summary: string;
  assetId: number | null;
  assetName?: string;
  publicVisible: boolean;
  status: string;
  result?: string;
  repairCount?: number;
  createdAt: string;
  repairs?: Repair[];
}
export interface Alert {
  id: number;
  type: string;
  title: string;
  description?: string;
  reason?: string;
  status: string;
  assetId?: number;
  repairId?: number;
  result?: string;
  createdAt: string;
  threshold?: number;
  thresholdValue?: number;
  relatedId?: number;
  evidence?: string;
  records?: unknown[];
}
export interface Todo {
  type: string;
  id: number;
  title: string;
  dueAt: string | null;
  status: string;
  url: string;
}
export interface Duty {
  staffId: number;
  displayName?: string;
  staffName?: string;
  serviceArea: string;
  startsAt: string;
  endsAt: string;
  enabled: boolean;
}
export interface HouseholdMember {
  id: number;
  userId: number;
  displayName: string;
  houseId: number;
  houseLabel: string;
  relationship: string;
  status: string;
  canManageBills: boolean;
  expiresAt: string | null;
  createdAt: string;
}
export interface HouseholdInvitation {
  id: number;
  houseId: number;
  houseLabel: string;
  username?: string;
  inviteeUsername?: string;
  relationship: string;
  status: string;
  expiresAt: string | null;
  createdAt: string;
}
export const operationStatus: Record<string, string> = {
  ACTIVE: "正常使用",
  MAINTENANCE: "维修中",
  RETIRED: "已停用",
  PENDING: "待处理",
  COMPLETED: "已完成",
  SKIPPED: "已跳过",
  ROUTINE: "例行巡检",
  RECHECK: "维修复检",
  NORMAL: "正常",
  ABNORMAL: "异常",
  OPEN: "开放",
  CLOSED: "已关闭",
  CONFIRMED: "已预约",
  CHECKED_IN: "已签到",
  CANCELLED: "已取消",
  WAITING: "候补排队中",
  OFFERED: "待确认名额",
  EXPIRED: "已过期",
  URGENT: "紧急",
  OWNER: "业主",
  TENANT: "租户",
  FAMILY: "家庭成员",
};
export const today = () =>
  new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Shanghai" }).format(
    new Date(),
  );
export const timeRange = (slot: Slot) =>
  `${slot.startsAt.slice(11, 16)}–${slot.endsAt.slice(11, 16)}`;
export const emptyPage = <T>(): Page<T> => ({
  items: [],
  total: 0,
  page: 1,
  size: 20,
});
export type StaffChoice = Pick<User, "id" | "displayName">;
