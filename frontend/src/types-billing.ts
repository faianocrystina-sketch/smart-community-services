import type { Page } from "./types-v2";
export type Identity = "OWNER" | "TENANT" | "FAMILY";
export interface Member {
  id: number;
  userId: number;
  displayName: string;
  username: string;
  houseId: number;
  houseLabel: string;
  identity: Identity;
  status: string;
  canManageBills: boolean;
  expiresAt: string | null;
  reason: string;
  createdAt: string;
  reviewedAt: string | null;
}
export interface Invitation {
  id: number;
  houseId: number;
  houseLabel: string;
  inviterId: number;
  inviterName: string;
  inviteeId: number;
  inviteeName: string;
  identity: Identity;
  memberExpiresAt: string | null;
  expiresAt: string;
  status: string;
  memberId: number | null;
  createdAt: string;
}
export interface Household {
  membership: Member | null;
  members: Member[];
  invitations: Invitation[];
  applications: Member[];
}
export interface FeeRule {
  id: number;
  code: string;
  name: string;
  unit: string;
  unitPrice: string;
  quantity: string;
  description: string;
  status: string;
  version: number;
  createdAt: string;
}
export interface Batch {
  id: number;
  period: string;
  dueDate: string;
  status: string;
  newItemCount: number;
  duplicateItemCount: number;
  totalAmount: string;
  createdAt: string;
  publishedAt: string | null;
  lines?: BatchLine[];
  bills?: Bill[];
}
export interface BatchLine {
  id: number;
  houseId: number;
  houseLabel: string;
  ruleId: number;
  ruleCode: string;
  ruleName: string;
  ruleVersion: number;
  unit: string;
  unitPrice: string;
  quantity: string;
  amount: string;
  description: string;
  duplicate: boolean;
  existingBillId: number | null;
}
export interface Bill {
  id: number;
  batchId: number;
  houseId: number;
  houseLabel: string;
  period: string;
  dueDate: string;
  status: "PUBLISHED" | "SETTLED";
  originalAmount: string;
  totalAmount: string;
  paidAmount: string;
  outstandingAmount: string;
  createdAt: string;
}
export interface BillItem {
  id: number;
  ruleId: number;
  ruleCode: string;
  ruleName: string;
  ruleVersion: number;
  unit: string;
  unitPrice: string;
  quantity: string;
  amount: string;
  description: string;
}
export interface Dispute {
  id: number;
  billId: number;
  residentId: number;
  residentName: string;
  content: string;
  status: "PENDING" | "REPLIED";
  reply: string | null;
  createdAt: string;
  repliedAt: string | null;
}
export interface Payment {
  id: number;
  billId: number;
  reference: string;
  amount: string;
  method: string;
  receivedAt: string;
  note: string;
  status: string;
  registeredBy: number;
  registeredByName: string;
  reviewedBy: number | null;
  reviewedByName: string | null;
  reason: string;
  createdAt: string;
  reviewedAt: string | null;
}
export interface Adjustment {
  id: number;
  kind: string;
  amount: string;
  reason: string;
  actorName: string;
  paymentId: number | null;
  createdAt: string;
}
export interface BillDetail extends Bill {
  items: BillItem[];
  adjustments: Adjustment[];
  payments: Payment[];
  disputes: Dispute[];
}
export interface Comparison {
  billId: number;
  previousBillId: number | null;
  currentPeriod: string;
  previousPeriod: string | null;
  currentAmount: string;
  previousAmount: string;
  difference: string;
  items: {
    ruleCode: string;
    ruleName: string;
    currentAmount: string;
    previousAmount: string;
    difference: string;
  }[];
}
export const billStatus: Record<string, string> = {
  DRAFT: "草稿",
  APPROVED: "已批准",
  DISABLED: "已停用",
  PREVIEW: "待发布预览",
  PUBLISHED: "已发布",
  SETTLED: "已结清",
  PENDING: "待处理",
  REPLIED: "已回复",
  REJECTED: "已驳回",
  REVERSED: "已冲正",
  CASH: "现金",
  BANK_TRANSFER: "银行转账",
  OTHER: "其他",
  ACTIVE: "有效成员",
  LEFT: "已退出",
  EXPIRED: "已到期",
  ACCEPTED: "已接受",
  DECLINED: "已拒绝",
  OWNER: "业主",
  TENANT: "租户",
  FAMILY: "家庭成员",
};
export const money = (value: string | null | undefined) =>
  `¥ ${value || "0.00"}`;
export type { Page };
