import { createRouter, createWebHistory } from "vue-router";
import { useAuth } from "./stores/auth";
import type { Role } from "./types";
import { canReadBills, hasPermission } from "./permissions";
import type { StaffPermission } from "./types";
const router = createRouter({
  history: createWebHistory(),
  scrollBehavior: () => ({ top: 0 }),
  routes: [
    {
      path: "/login",
      component: () => import("./views/LoginView.vue"),
      meta: { public: true, title: "欢迎回来" },
    },
    {
      path: "/",
      component: () => import("./views/HomeView.vue"),
      meta: { title: "社区首页" },
    },
    {
      path: "/tasks",
      component: () => import("./views/TasksView.vue"),
      meta: { title: "待办中心" },
    },
    {
      path: "/household",
      component: () => import("./views/HouseholdView.vue"),
      meta: { roles: ["RESIDENT", "ADMIN"], title: "家庭中心" },
    },
    {
      path: "/bills",
      component: () => import("./views/BillsView.vue"),
      meta: { bills: true, title: "家庭账单" },
    },
    {
      path: "/bills/:id",
      component: () => import("./views/BillsView.vue"),
      meta: { bills: true, title: "账单明细" },
    },
    {
      path: "/finance",
      component: () => import("./views/FinanceView.vue"),
      meta: { permission: "FINANCE", title: "财务工作台" },
    },
    {
      path: "/assets",
      component: () => import("./views/AssetsView.vue"),
      meta: { title: "社区设施" },
    },
    {
      path: "/inspections",
      component: () => import("./views/InspectionsView.vue"),
      meta: { permission: "INSPECTION", title: "设施巡检" },
    },
    {
      path: "/resources",
      component: () => import("./views/ResourcesView.vue"),
      meta: { title: "公共资源" },
    },
    {
      path: "/reservations",
      component: () => import("./views/ReservationsView.vue"),
      meta: { reservationAccess: true, title: "资源预约" },
    },
    {
      path: "/operations",
      component: () => import("./views/OperationsView.vue"),
      meta: { title: "事件与运维" },
    },
    {
      path: "/reports/:id",
      component: () => import("./views/ReportsView.vue"),
      meta: { roles: ["ADMIN", "STAFF"], title: "运营周报" },
    },
    {
      path: "/reports",
      component: () => import("./views/ReportsView.vue"),
      meta: { roles: ["ADMIN"], title: "运营周报" },
    },
    {
      path: "/repairs",
      component: () => import("./views/RepairsView.vue"),
      meta: { title: "报事报修" },
    },
    {
      path: "/repairs/new",
      component: () => import("./views/RepairNewView.vue"),
      meta: { roles: ["RESIDENT"], title: "发起报修" },
    },
    {
      path: "/repairs/:id",
      component: () => import("./views/RepairDetailView.vue"),
      meta: { title: "工单详情" },
    },
    {
      path: "/complaints",
      component: () => import("./views/ComplaintsView.vue"),
      meta: { roles: ["RESIDENT", "ADMIN"], title: "投诉建议" },
    },
    {
      path: "/announcements",
      component: () => import("./views/ContentView.vue"),
      props: { kind: "announcements" },
      meta: { title: "社区公告" },
    },
    {
      path: "/activities",
      component: () => import("./views/ActivitiesView.vue"),
      meta: { roles: ["RESIDENT", "ADMIN"], title: "社区活动" },
    },
    {
      path: "/assistant",
      component: () => import("./views/AssistantHubView.vue"),
      meta: { title: "社区问答" },
    },
    {
      path: "/profile",
      component: () => import("./views/ProfileView.vue"),
      meta: { title: "个人中心" },
    },
    {
      path: "/notifications",
      component: () => import("./views/NotificationsView.vue"),
      meta: { title: "消息中心" },
    },
    {
      path: "/admin/bindings",
      component: () => import("./views/BindingsView.vue"),
      meta: { roles: ["ADMIN"], title: "认证审核" },
    },
    {
      path: "/admin/community",
      component: () => import("./views/CommunityView.vue"),
      meta: { roles: ["ADMIN"], title: "基础资料" },
    },
    {
      path: "/admin/knowledge",
      component: () => import("./views/ContentView.vue"),
      props: { kind: "knowledge" },
      meta: { roles: ["ADMIN"], title: "知识库管理" },
    },
    {
      path: "/admin/statistics",
      component: () => import("./views/StatisticsView.vue"),
      meta: { roles: ["ADMIN"], title: "业务统计" },
    },
    {
      path: "/:pathMatch(.*)*",
      component: () => import("./views/NotFoundView.vue"),
      meta: { title: "页面不存在" },
    },
  ],
});
router.beforeEach(async (to) => {
  const auth = useAuth();
  if (!auth.initialized) {
    try {
      await auth.load();
    } catch {
      /* Login offers a retryable service error. */
    }
  }
  if (!to.meta.public && !auth.user)
    return { path: "/login", query: { redirect: to.fullPath } };
  if (to.path === "/login" && auth.user) return "/";
  if (
    Array.isArray(to.meta.roles) &&
    !to.meta.roles.includes(auth.user?.role as Role)
  )
    return "/";
  if (
    to.meta.permission &&
    !hasPermission(auth.user, to.meta.permission as StaffPermission)
  )
    return "/";
  if (to.meta.bills && !canReadBills(auth.user))
    return auth.user?.role === "RESIDENT" ? "/household" : "/";
  if (
    to.meta.reservationAccess &&
    auth.user?.role !== "RESIDENT" &&
    !hasPermission(auth.user, "RESOURCE")
  )
    return "/resources";
  document.title = `${String(to.meta.title || "邻里")} · 邻里社区`;
});
export default router;
