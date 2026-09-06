<script setup lang="ts">
import { computed, ref } from "vue";
import { ArrowRight, Finished } from "@element-plus/icons-vue";
import { get } from "../api";
import { useLoad } from "../composables/useLoad";
import { dateTime, shanghaiTime } from "../domain";
import type { Todo } from "../types-v2";
import PageHeading from "../components/PageHeading.vue";
import LoadState from "../components/LoadState.vue";
const items = ref<Todo[]>([]),
  filter = ref("all");
const { loading, error, reload } = useLoad(async () => {
  items.value = await get<Todo[]>("/operations/todos");
});
const types = computed(() => [...new Set(items.value.map((i) => i.type))]),
  visible = computed(() =>
    filter.value === "all"
      ? items.value
      : items.value.filter((i) => i.type === filter.value),
  );
const labels: Record<string, string> = {
  REPAIR: "报修工单",
  INSPECTION: "巡检任务",
  RESERVATION: "预约确认",
  WAITLIST: "候补名额",
  PAYMENT: "收款复核",
  BILL: "家庭账单",
  DISPUTE: "账单异议",
  BILL_DISPUTE: "账单异议",
  ALERT: "运维预警",
  BINDING: "居民认证",
};
const expired = (item: Todo) =>
  ["REPAIR", "WAITLIST"].includes(item.type) &&
  !!item.dueAt &&
  shanghaiTime(item.dueAt) < Date.now();
const timeLabel = (item: Todo) =>
  (
    ({
      REPAIR: "处理时限",
      WAITLIST: "确认时限",
      INSPECTION: "巡检日期",
      RESERVATION: "预约时间",
      ALERT: "触发时间",
      PAYMENT: "登记时间",
      BILL_DISPUTE: "提交时间",
    }) as Record<string, string>
  )[item.type] || "记录时间";
const target = (item: Todo) =>
  item.url?.startsWith("/") && !item.url.startsWith("//") ? item.url : "/";
</script>
<template>
  <PageHeading
    title="待办中心"
    description="把需要跟进的事情放在一起，按职责及时处理。"
    ><el-button :loading="loading" @click="reload"
      >刷新待办</el-button
    ></PageHeading
  ><LoadState :loading="loading" :error="error" @retry="reload"
    ><section class="task-summary panel">
      <span class="task-summary-icon"
        ><el-icon><Finished /></el-icon
      ></span>
      <div>
        <strong>{{ items.length }}</strong
        ><span>项已加载待办</span>
      </div>
      <p>先处理临近时限和等待确认的事项。</p>
    </section>
    <el-radio-group v-model="filter" class="tabs-space wrapping-tabs"
      ><el-radio-button value="all">全部</el-radio-button
      ><el-radio-button v-for="type in types" :key="type" :value="type">{{
        labels[type] || type
      }}</el-radio-button></el-radio-group
    >
    <section class="panel list-panel">
      <el-empty
        v-if="!visible.length"
        description="当前没有待办事项，新的进度会及时通知你。"
      /><router-link
        v-for="item in visible"
        :key="`${item.type}-${item.id}`"
        :to="target(item)"
        class="todo-row"
        ><span class="todo-type">{{ labels[item.type] || item.type }}</span>
        <div class="flex-grow">
          <h3>{{ item.title }}</h3>
          <p
            v-if="item.dueAt"
            :class="expired(item) ? 'deadline-overdue' : 'muted'"
          >
            {{ expired(item) ? "已超过" + timeLabel(item) : timeLabel(item) }} ·
            {{ dateTime(item.dueAt) }}
          </p>
          <p v-else class="muted">等待你跟进</p>
        </div>
        <el-icon><ArrowRight /></el-icon
      ></router-link></section
  ></LoadState>
</template>
