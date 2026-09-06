<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { useRoute } from "vue-router";
import { useAuth } from "../stores/auth";
import { hasPermission } from "../permissions";
import { get, post } from "../api";
import { useLoad } from "../composables/useLoad";
import { useAction } from "../composables/useAction";
import {
  emptyPage,
  operationStatus,
  timeRange,
  type Page,
  type Reservation,
} from "../types-v2";
import { dateTime, shanghaiTime } from "../domain";
import PageHeading from "../components/PageHeading.vue";
import LoadState from "../components/LoadState.vue";
import ActionDialog from "../components/ActionDialog.vue";
const auth = useAuth(),
  route = useRoute(),
  manage = computed(() => hasPermission(auth.user, "RESOURCE")),
  tab = ref(
    auth.user?.role === "RESIDENT" && route.query.tab === "waitlist"
      ? "waitlist"
      : "bookings",
  ),
  page = ref(1),
  status = ref(""),
  data = ref(emptyPage<Reservation>()),
  waitlist = ref<Reservation[]>([]),
  selected = ref<Reservation | null>(null),
  action = ref("");
const { busy, actionError, execute } = useAction(),
  { loading, error, reload } = useLoad(async () => {
    data.value = await get<Page<Reservation>>("/reservations", {
      page: page.value,
      size: 12,
      status: status.value,
    });
    if (auth.user?.role === "RESIDENT")
      waitlist.value = await get<Reservation[]>("/reservations/waitlist");
  });
watch(
  () => route.query.tab,
  (value) => {
    tab.value =
      auth.user?.role === "RESIDENT" && value === "waitlist"
        ? "waitlist"
        : "bookings";
  },
);
const start = (item: Reservation) =>
    item.startsAt || item.slots?.[0]?.startsAt || "",
  end = (item: Reservation) => item.endsAt || item.slots?.at(-1)?.endsAt || "";
const canCheckin = (item: Reservation) =>
  manage.value &&
  item.status === "CONFIRMED" &&
  Date.now() >= shanghaiTime(start(item)) - 30 * 60 * 1000 &&
  Date.now() < shanghaiTime(end(item));
function prepare(item: Reservation, operation: string) {
  selected.value = item;
  action.value = operation;
  actionError.value = "";
}
async function save() {
  if (!selected.value) return;
  await execute(async () => {
    const endpoint =
      tab.value === "waitlist"
        ? `/reservations/waitlist/${selected.value!.id}`
        : `/reservations/${selected.value!.id}`;
    await post(`${endpoint}/${action.value}`);
    selected.value = null;
    await reload();
  });
}
const actionTitle: Record<string, string> = {
  cancel: "确认取消",
  checkin: "签到核销",
  confirm: "确认候补名额",
};
</script>
<template>
  <PageHeading
    :title="manage ? '预约管理' : '我的预约'"
    description="查看预约安排、候补进度和到场记录。"
    ><router-link to="/resources"
      ><el-button type="primary">查看公共资源</el-button></router-link
    ></PageHeading
  ><el-radio-group
    v-if="auth.user?.role === 'RESIDENT'"
    v-model="tab"
    class="tabs-space"
    ><el-radio-button value="bookings">我的预约</el-radio-button
    ><el-radio-button value="waitlist"
      >候补队列</el-radio-button
    ></el-radio-group
  >
  <div class="filter-bar">
    <el-select
      v-if="tab === 'bookings'"
      v-model="status"
      clearable
      placeholder="全部状态"
      @change="
        page = 1;
        reload();
      "
      ><el-option
        v-for="state in ['CONFIRMED', 'CHECKED_IN', 'CANCELLED', 'CLOSED']"
        :key="state"
        :value="state"
        :label="operationStatus[state]" /></el-select
    ><el-button :loading="loading" @click="reload">刷新</el-button>
  </div>
  <LoadState :loading="loading" :error="error" @retry="reload"
    ><section class="panel list-panel">
      <el-empty
        v-if="!(tab === 'bookings' ? data.items : waitlist).length"
        :description="
          tab === 'bookings'
            ? '暂无预约记录，可以前往公共资源选择时段。'
            : '暂无候补申请。'
        "
      />
      <article
        v-for="item in tab === 'bookings' ? data.items : waitlist"
        :key="item.id"
        class="booking-row"
      >
        <div class="row-title">
          <h3>{{ item.resourceName }}</h3>
          <span
            class="status-badge"
            :class="
              ['OFFERED', 'WAITING'].includes(item.status)
                ? 'pending'
                : item.status === 'CANCELLED'
                  ? 'cancelled'
                  : 'approved'
            "
            >{{ operationStatus[item.status] || item.status }}</span
          >
        </div>
        <p class="muted">
          {{ dateTime(start(item))
          }}<template v-if="end(item)"> 至 {{ dateTime(end(item)) }}</template>
        </p>
        <p>{{ item.people }} 人 · {{ item.purpose }}</p>
        <p v-if="manage && item.residentName" class="muted">
          预约人：{{ item.residentName }}
        </p>
        <p v-if="item.status === 'OFFERED'" class="deadline-overdue">
          请在 {{ dateTime(item.expiresAt) }} 前确认，逾期名额将释放。
        </p>
        <div class="row-actions">
          <template v-if="tab === 'bookings'"
            ><el-button
              v-if="
                item.status === 'CONFIRMED' &&
                shanghaiTime(start(item)) > Date.now()
              "
              @click="prepare(item, 'cancel')"
              >取消预约</el-button
            ><el-button
              v-if="canCheckin(item)"
              type="primary"
              @click="prepare(item, 'checkin')"
              >签到核销</el-button
            ><span
              v-else-if="manage && item.status === 'CONFIRMED'"
              class="field-description"
              >开始前 30 分钟至结束前可签到</span
            ></template
          ><template v-else
            ><el-button
              v-if="item.status === 'OFFERED'"
              type="primary"
              @click="prepare(item, 'confirm')"
              >确认候补名额</el-button
            ><el-button
              v-if="['WAITING', 'OFFERED'].includes(item.status)"
              @click="prepare(item, 'cancel')"
              >退出候补</el-button
            ></template
          >
        </div>
      </article>
    </section>
    <el-pagination
      v-if="tab === 'bookings'"
      v-model:current-page="page"
      :total="data.total"
      :page-size="12"
      layout="total,prev,pager,next"
      @current-change="reload" /></LoadState
  ><ActionDialog
    :model-value="!!selected"
    :title="actionTitle[action]"
    :busy="busy"
    :error="actionError"
    @update:model-value="!$event && (selected = null)"
    @submit="save"
    ><template v-if="selected"
      ><h3>{{ selected.resourceName }}</h3>
      <p>{{ dateTime(start(selected)) }} · {{ selected.people }} 人</p>
      <p class="field-description">
        {{
          action === "cancel"
            ? "取消后会释放预约或候补名额。"
            : action === "checkin"
              ? "请核对居民已经到场，确认后记录签到。"
              : "提交后将重新检查临时名额和权限，以预约记录为准。"
        }}
      </p></template
    ></ActionDialog
  >
</template>
