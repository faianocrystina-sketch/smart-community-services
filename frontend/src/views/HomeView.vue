<script setup lang="ts">
import { computed, ref } from "vue";
import {
  ArrowRight,
  Tools,
  ChatDotSquare,
  Calendar,
  Service,
  Checked,
  OfficeBuilding,
  Reading,
  Location,
} from "@element-plus/icons-vue";
import { useAuth } from "../stores/auth";
import { hasPermission } from "../permissions";
import { get } from "../api";
import { useLoad } from "../composables/useLoad";
import type {
  Repair,
  Announcement,
  Activity,
  Binding,
  Statistics,
} from "../types";
import { dateTime, dateOnly, categories } from "../domain";
import StatusBadge from "../components/StatusBadge.vue";
import LoadState from "../components/LoadState.vue";
import VerifyHint from "../components/VerifyHint.vue";
import TaskPreview from "../components/TaskPreview.vue";
const auth = useAuth(),
  repairs = ref<Repair[]>([]),
  announcements = ref<Announcement[]>([]),
  activities = ref<Activity[]>([]),
  bindings = ref<Binding[]>([]);
const isAdmin = computed(() => auth.user?.role === "ADMIN"),
  isStaff = computed(() => auth.user?.role === "STAFF");
const stats = ref<Statistics | null>(null);
const { loading, error, reload } = useLoad(async () => {
  const results = await Promise.all([
    get<Repair[]>("/repairs"),
    get<Announcement[]>("/announcements", { status: "PUBLISHED" }),
    isStaff.value ? Promise.resolve([]) : get<Activity[]>("/activities"),
    isAdmin.value
      ? get<Binding[]>("/bindings", { status: "PENDING" })
      : Promise.resolve([]),
  ]);
  [repairs.value, announcements.value, activities.value, bindings.value] =
    results;
  if (isAdmin.value) stats.value = await get<Statistics>("/statistics");
});
const pending = computed(() =>
  repairs.value.filter((r) => !["COMPLETED", "CANCELLED"].includes(r.status)),
);
const shortcuts = computed(() => {
  if (isAdmin.value)
    return [
      {
        path: "/finance",
        label: "财务复核",
        desc: "账单与线下收款",
        icon: Checked,
      },
      {
        path: "/inspections",
        label: "设施巡检",
        desc: "任务、计划与复检",
        icon: Tools,
      },
      {
        path: "/resources",
        label: "资源日历",
        desc: "场地预约与排期",
        icon: Calendar,
      },
      {
        path: "/reports",
        label: "运营周报",
        desc: "核对指标与改进事项",
        icon: Reading,
      },
    ];
  if (isStaff.value) {
    const work = [];
    if (hasPermission(auth.user, "FINANCE"))
      work.push({
        path: "/finance",
        label: "财务工作台",
        desc: "收款复核与异议核查",
        icon: Checked,
      });
    if (hasPermission(auth.user, "INSPECTION"))
      work.push({
        path: "/inspections",
        label: "今日巡检",
        desc: "检查设施与记录异常",
        icon: Tools,
      });
    if (hasPermission(auth.user, "RESOURCE"))
      work.push({
        path: "/reservations",
        label: "预约管理",
        desc: "核对安排与到场签到",
        icon: Calendar,
      });
    if (hasPermission(auth.user, "DISPATCH"))
      work.push({
        path: "/repairs",
        label: "工单调度",
        desc: "分派任务与跟进时限",
        icon: Tools,
      });
    return [
      ...work,
      {
        path: "/repairs",
        label: "我的工单",
        desc: "查看分派给我的任务",
        icon: Tools,
      },
      {
        path: "/assistant",
        label: "办事查询",
        desc: "查询社区服务知识",
        icon: Service,
      },
      {
        path: "/announcements",
        label: "社区公告",
        desc: "了解社区最新安排",
        icon: Reading,
      },
      {
        path: "/profile",
        label: "个人资料",
        desc: "更新联系信息",
        icon: OfficeBuilding,
      },
    ]
      .filter((v, i, a) => a.findIndex((x) => x.path === v.path) === i)
      .slice(0, 4);
  }
  return [
    {
      path: "/household",
      label: "我的家庭",
      desc: "成员关系与家庭权限",
      icon: OfficeBuilding,
    },
    {
      path: "/resources",
      label: "公共资源",
      desc: "寻找合适的共享空间",
      icon: Calendar,
    },
    auth.user?.canManageBills
      ? {
          path: "/bills",
          label: "家庭账单",
          desc: "查看明细与收费依据",
          icon: Reading,
        }
      : {
          path: "/activities",
          label: "社区活动",
          desc: "和邻居一起参与",
          icon: Calendar,
        },
    {
      path: "/assistant",
      label: "社区助手",
      desc: "从一句话开始办事",
      icon: Service,
    },
  ];
});
</script>
<template>
  <div>
    <section class="welcome-panel">
      <div class="welcome-copy">
        <div class="welcome-location">
          <el-icon><Location /></el-icon
          >{{
            auth.user?.houseLabel ||
            (isAdmin ? "物业服务中心" : isStaff ? "社区服务团队" : "邻里社区")
          }}
        </div>
        <h1>{{ auth.user?.displayName }}，你好。</h1>
        <p>
          {{
            isAdmin
              ? "把每一份居民诉求，变成有进展的社区服务。"
              : isStaff
                ? "今天的服务，从一份有回应的待办开始。"
                : "身边的事，在这里办。一起把日子过得更好。"
          }}
        </p>
        <router-link
          :to="isAdmin || isStaff ? '/tasks' : '/repairs/new'"
          class="welcome-link"
          >{{
            isAdmin
              ? "打开管理待办"
              : isStaff
                ? "查看我的待办"
                : "需要帮助？发起报修"
          }}<el-icon><ArrowRight /></el-icon
        ></router-link>
      </div>
      <div class="welcome-aside">
        <span>社区服务</span><strong>每一件小事<br />都值得认真对待</strong>
        <div class="welcome-line"></div>
        <small>在线申请 · 进度追踪 · 服务评价</small>
      </div>
    </section>
    <VerifyHint /><TaskPreview />
    <div class="shortcut-grid">
      <router-link
        v-for="item in shortcuts"
        :key="item.path"
        :to="item.path"
        class="shortcut"
        ><span class="shortcut-icon"
          ><el-icon><component :is="item.icon" /></el-icon></span
        ><span
          ><strong>{{ item.label }}</strong
          ><small>{{ item.desc }}</small></span
        ><el-icon class="shortcut-arrow"><ArrowRight /></el-icon
      ></router-link>
    </div>
    <LoadState :loading="loading" :error="error" @retry="reload"
      ><div class="home-grid">
        <section class="panel">
          <div class="section-heading">
            <h2>
              {{
                isAdmin
                  ? "需要跟进的工单"
                  : isStaff
                    ? "我的待办"
                    : "我的服务进度"
              }}
            </h2>
            <router-link to="/repairs"
              >全部工单 <el-icon><ArrowRight /></el-icon
            ></router-link>
          </div>
          <p v-if="!isAdmin" class="home-count-note">最近 200 条工单记录</p>
          <div class="service-metrics">
            <div>
              <strong>{{
                isAdmin ? stats?.unfinishedRepairs : pending.length
              }}</strong
              ><span>{{ isAdmin ? "未完成工单" : "进行中的报修" }}</span>
            </div>
            <div>
              <strong>{{
                isAdmin
                  ? stats?.statuses.find((s) => s.status === "CONFIRMING")
                      ?.count || 0
                  : repairs.filter((r) => r.status === "CONFIRMING").length
              }}</strong
              ><span>等待居民确认</span>
            </div>
            <div>
              <strong>{{
                isAdmin
                  ? stats?.statuses.find((s) => s.status === "COMPLETED")
                      ?.count || 0
                  : repairs.filter((r) => r.status === "COMPLETED").length
              }}</strong
              ><span>已完成服务</span>
            </div>
          </div>
          <el-empty
            v-if="!pending.length"
            description="最近记录暂无待办，可在全部工单中按状态查询。"
            :image-size="72"
          /><router-link
            v-for="repair in pending.slice(0, 4)"
            :key="repair.id"
            :to="`/repairs/${repair.id}`"
            class="repair-summary"
            ><span class="repair-summary-icon"
              ><el-icon><Tools /></el-icon
            ></span>
            <div class="flex-grow">
              <strong>{{ repair.title }}</strong>
              <p>
                {{ categories[repair.category] }} ·
                {{ dateTime(repair.createdAt) }}
              </p>
            </div>
            <StatusBadge :status="repair.status"
          /></router-link>
        </section>
        <section class="panel announcements-panel">
          <div class="section-heading">
            <h2>社区新消息</h2>
            <router-link to="/announcements"
              >全部公告 <el-icon><ArrowRight /></el-icon
            ></router-link>
          </div>
          <el-empty
            v-if="!announcements.filter((a) => a.status === 'PUBLISHED').length"
            description="有新的社区消息，会在这里告诉你。"
            :image-size="72"
          /><router-link
            v-for="item in announcements
              .filter((a) => a.status === 'PUBLISHED')
              .slice(0, 4)"
            :key="item.id"
            :to="{ path: '/announcements', query: { id: item.id } }"
            class="announcement-preview"
            ><div class="announcement-date">{{ dateOnly(item.createdAt) }}</div>
            <h3>
              <span v-if="item.pinned" class="pinned-label">置顶</span
              >{{ item.title }}
            </h3>
            <p>{{ item.content }}</p></router-link
          >
        </section>
      </div>
      <section v-if="!isStaff" class="panel home-activity">
        <div class="section-heading">
          <h2>{{ isAdmin ? "居民认证" : "一起参与社区生活" }}</h2>
          <router-link :to="isAdmin ? '/admin/bindings' : '/activities'"
            >{{ isAdmin ? "查看申请" : "发现活动" }}
            <el-icon><ArrowRight /></el-icon
          ></router-link>
        </div>
        <template v-if="isAdmin"
          ><p class="muted">
            当前有
            <strong class="accent"
              >{{ bindings.length
              }}{{ bindings.length === 200 ? " +" : "" }}</strong
            >
            份居民认证申请等待审核，核验通过后即可开放社区办事服务。
          </p></template
        ><template v-else
          ><el-empty
            v-if="!activities.filter((a) => a.status === 'PUBLISHED').length"
            description="新的社区活动正在筹备中。"
            :image-size="64" /><router-link
            v-for="activity in activities
              .filter((a) => a.status === 'PUBLISHED')
              .slice(0, 2)"
            :key="activity.id"
            to="/activities"
            class="activity-strip"
            ><span class="activity-date"
              ><strong>{{
                dateOnly(activity.startsAt).split("/").at(-1)
              }}</strong
              ><small
                >{{ dateOnly(activity.startsAt).split("/")[1] }} 月</small
              ></span
            >
            <div class="flex-grow">
              <h3>{{ activity.title }}</h3>
              <p>{{ activity.location }} · {{ dateTime(activity.startsAt) }}</p>
            </div>
            <span
              >{{ activity.registeredCount }} / {{ activity.capacity }} 人</span
            ><el-icon><ArrowRight /></el-icon></router-link
        ></template></section
    ></LoadState>
  </div>
</template>
