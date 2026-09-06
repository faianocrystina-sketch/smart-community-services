<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import {
  House,
  Tools,
  ChatDotSquare,
  Calendar,
  Bell,
  User,
  Reading,
  DataAnalysis,
  OfficeBuilding,
  Checked,
  Service,
  ArrowRight,
  SwitchButton,
  Menu,
  Close,
} from "@element-plus/icons-vue";
import { ElMessage } from "element-plus";
import { useAuth } from "./stores/auth";
import { roleNames } from "./domain";
import { errorMessage } from "./api";
import { hasPermission, canReadBills } from "./permissions";
import {
  List,
  Wallet,
  UserFilled,
  Grid,
  Warning,
  DocumentChecked,
  Monitor,
} from "@element-plus/icons-vue";
const auth = useAuth(),
  route = useRoute(),
  router = useRouter(),
  mobileOpen = ref(false),
  leaving = ref(false);
const currentTitle = computed(() =>
  route.path === "/"
    ? auth.user?.role === "ADMIN"
      ? "管理概览"
      : auth.user?.role === "STAFF"
        ? "工作概览"
        : "社区首页"
    : route.meta.title,
);
watch(
  () => auth.user,
  (user, previous) => {
    if (previous && !user && !route.meta.public)
      router.replace({
        path: "/login",
        query: { expired: leaving.value ? undefined : "1" },
      });
  },
);
const navigation = computed(() => {
  const user = auth.user,
    role = user?.role;
  const daily = [
    {
      path: "/",
      label:
        role === "STAFF"
          ? "工作概览"
          : role === "ADMIN"
            ? "管理概览"
            : "社区首页",
      icon: House,
    },
    { path: "/tasks", label: "待办中心", icon: List },
  ];
  const services = [
    {
      path: "/repairs",
      label: hasPermission(user, "DISPATCH")
        ? "工单调度"
        : role === "STAFF"
          ? "我的工单"
          : "报事报修",
      icon: Tools,
    },
  ];
  if (role !== "STAFF")
    services.push({
      path: "/household",
      label: role === "ADMIN" ? "家庭成员管理" : "我的家庭",
      icon: UserFilled,
    });
  if (canReadBills(user))
    services.push({ path: "/bills", label: "家庭账单", icon: Wallet });
  services.push({ path: "/resources", label: "公共资源", icon: Grid });
  if (role === "RESIDENT" || hasPermission(user, "RESOURCE"))
    services.push({
      path: "/reservations",
      label: role === "RESIDENT" ? "我的预约" : "预约管理",
      icon: Calendar,
    });
  if (role !== "STAFF")
    services.push(
      { path: "/complaints", label: "投诉建议", icon: ChatDotSquare },
      { path: "/activities", label: "社区活动", icon: Calendar },
    );
  services.push(
    { path: "/announcements", label: "社区公告", icon: Reading },
    { path: "/assistant", label: "社区问答", icon: Service },
  );
  const operations = [
    { path: "/assets", label: "社区设施", icon: OfficeBuilding },
  ];
  if (hasPermission(user, "INSPECTION"))
    operations.push({
      path: "/inspections",
      label: "设施巡检",
      icon: DocumentChecked,
    });
  if (hasPermission(user, "FINANCE"))
    operations.push({ path: "/finance", label: "财务工作台", icon: Wallet });
  operations.push({
    path: "/operations",
    label: role === "RESIDENT" ? "公共事件" : "事件与运维",
    icon: Warning,
  });
  if (role === "ADMIN")
    operations.push(
      { path: "/reports", label: "运营周报", icon: Monitor },
      { path: "/admin/statistics", label: "业务统计", icon: DataAnalysis },
    );
  const system =
    role === "ADMIN"
      ? [
          { path: "/admin/bindings", label: "认证审核", icon: Checked },
          {
            path: "/admin/community",
            label: "基础资料与岗位",
            icon: OfficeBuilding,
          },
          { path: "/admin/knowledge", label: "知识库管理", icon: Reading },
        ]
      : [];
  return [
    { title: "日常", items: daily },
    { title: "社区服务", items: services },
    { title: "设施与运营", items: operations },
    { title: "管理设置", items: system },
  ].filter((g) => g.items.length);
});
async function logout() {
  leaving.value = true;
  try {
    await auth.logout();
    router.push("/login");
  } catch (e) {
    ElMessage.error(errorMessage(e));
  } finally {
    leaving.value = false;
  }
}
function expire() {
  auth.user = null;
  router.push({ path: "/login", query: { expired: "1" } });
}
onMounted(() => window.addEventListener("session-expired", expire));
onUnmounted(() => window.removeEventListener("session-expired", expire));
</script>
<template>
  <router-view v-if="route.meta.public" />
  <div v-else-if="auth.user" class="app-shell">
    <a class="skip-link" href="#main-content">跳转到主要内容</a>
    <div
      v-if="mobileOpen"
      class="sidebar-backdrop"
      @click="mobileOpen = false"
    />
    <aside class="sidebar" :class="{ 'is-open': mobileOpen }">
      <router-link to="/" class="brand" @click="mobileOpen = false"
        ><span class="brand-mark"
          ><el-icon><House /></el-icon></span
        ><span>邻里<small>智能社区服务平台</small></span></router-link
      >
      <button
        class="mobile-close icon-button"
        aria-label="关闭导航"
        @click="mobileOpen = false"
      >
        <el-icon><Close /></el-icon>
      </button>
      <div class="workspace-label">{{ roleNames[auth.user.role] }}</div>
      <nav aria-label="主导航">
        <template v-for="group in navigation" :key="group.title"
          ><div class="nav-section-label">{{ group.title }}</div>
          <router-link
            v-for="item in group.items"
            :key="item.path"
            :to="item.path"
            :class="{
              active:
                item.path === '/'
                  ? route.path === '/'
                  : route.path.startsWith(item.path),
            }"
            @click="mobileOpen = false"
            ><el-icon><component :is="item.icon" /></el-icon
            ><span>{{ item.label }}</span
            ><el-icon class="nav-arrow"><ArrowRight /></el-icon></router-link
        ></template>
      </nav>
      <div class="sidebar-bottom">
        <router-link to="/profile" @click="mobileOpen = false"
          ><span class="avatar">{{ auth.user.displayName.slice(0, 1) }}</span
          ><span class="user-caption"
            ><strong>{{ auth.user.displayName }}</strong
            ><small>{{
              auth.user.houseLabel ||
              (auth.user.role === "RESIDENT"
                ? "尚未认证"
                : roleNames[auth.user.role])
            }}</small></span
          ><el-icon><ArrowRight /></el-icon></router-link
        ><button class="logout-button" :disabled="leaving" @click="logout">
          <el-icon><SwitchButton /></el-icon>退出登录
        </button>
      </div>
    </aside>
    <div class="main-wrap">
      <header class="topbar">
        <div class="topbar-left">
          <button
            class="mobile-menu icon-button"
            aria-label="打开导航"
            @click="mobileOpen = true"
          >
            <el-icon><Menu /></el-icon></button
          ><span class="muted">邻里社区</span
          ><span class="breadcrumb-divider">/</span
          ><span>{{ currentTitle }}</span>
        </div>
        <div class="topbar-actions">
          <router-link
            to="/notifications"
            class="icon-button"
            aria-label="消息中心"
            ><el-icon><Bell /></el-icon></router-link
          ><router-link to="/profile" class="icon-button" aria-label="个人中心"
            ><el-icon><User /></el-icon
          ></router-link>
        </div>
      </header>
      <main id="main-content" class="main-content">
        <router-view :key="route.path" />
      </main>
      <footer class="app-footer">邻里，让社区里的每一件小事，都有回应。</footer>
    </div>
  </div>
</template>
