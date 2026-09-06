<script setup lang="ts">
import { computed, reactive, ref, watch } from "vue";
import { useRoute } from "vue-router";
import { Plus } from "@element-plus/icons-vue";
import { get, post, put } from "../api";
import { useAuth } from "../stores/auth";
import { hasPermission } from "../permissions";
import { useLoad } from "../composables/useLoad";
import { useAction } from "../composables/useAction";
import { dateTime } from "../domain";
import {
  emptyPage,
  type Page,
  type Incident,
  type Alert,
  type Duty,
  type Asset,
} from "../types-v2";
import type { Repair } from "../types";
import PageHeading from "../components/PageHeading.vue";
import LoadState from "../components/LoadState.vue";
import ActionDialog from "../components/ActionDialog.vue";
import BackgroundJobsPanel from "../components/BackgroundJobsPanel.vue";
const auth = useAuth(),
  route = useRoute(),
  dispatch = computed(() => hasPermission(auth.user, "DISPATCH")),
  canAlerts = computed(
    () => dispatch.value || hasPermission(auth.user, "INSPECTION"),
  ),
  tab = ref("incidents"),
  page = ref(1),
  incidents = ref(emptyPage<Incident>()),
  alerts = ref(emptyPage<Alert>()),
  duty = ref<Duty[]>([]),
  assets = ref<Asset[]>([]),
  repairs = ref<Repair[]>([]),
  dialog = ref(""),
  selected = ref<Incident | Alert | null>(null),
  staffId = ref<number | null>(null);
function tabFromRoute(value: unknown) {
  const t = String(value);
  return t === "alerts" && canAlerts.value
    ? t
    : t === "duty" && dispatch.value
      ? t
      : t === "jobs" && auth.user?.role === "ADMIN"
        ? t
        : "incidents";
}
tab.value = tabFromRoute(route.query.tab);
const incident = reactive({
    title: "",
    summary: "",
    assetId: undefined as number | undefined,
    publicVisible: true,
    repairIds: [] as number[],
  }),
  result = ref(""),
  shift = reactive({
    serviceArea: "*",
    startsAt: "08:00",
    endsAt: "18:00",
    enabled: true,
  });
const { busy, actionError, execute } = useAction(),
  { loading, error, reload } = useLoad(async () => {
    if (tab.value === "incidents")
      incidents.value = await get<Page<Incident>>("/operations/incidents", {
        page: page.value,
        size: 12,
      });
    if (tab.value === "alerts" && canAlerts.value)
      alerts.value = await get<Page<Alert>>("/operations/alerts", {
        page: page.value,
        size: 12,
      });
    if (tab.value === "duty" && dispatch.value)
      duty.value = (
        await get<(Duty & { id: number })[]>("/operations/duty")
      ).map((i) => ({ ...i, staffId: i.staffId || i.id }));
  });
watch(
  () => route.query.tab,
  (value) => {
    tab.value = tabFromRoute(value);
    page.value = 1;
    reload();
  },
);
async function searchRepairs(q = "") {
  repairs.value = await get<Repair[]>("/repairs", { q });
}
async function open(kind: string, item: Incident | Alert | null = null) {
  dialog.value = kind;
  selected.value = item;
  result.value = "";
  actionError.value = "";
  Object.assign(incident, {
    title: "",
    summary: "",
    assetId: undefined,
    publicVisible: true,
    repairIds: [],
  });
  if (["incident", "link"].includes(kind))
    await execute(async () => {
      assets.value = (await get<Page<Asset>>("/assets", { size: 100 })).items;
      await searchRepairs();
    }, "");
}
function openDuty(item: Duty) {
  staffId.value = item.staffId;
  Object.assign(shift, {
    serviceArea: item.serviceArea || "*",
    startsAt: item.startsAt?.slice(0, 5) || "08:00",
    endsAt: item.endsAt?.slice(0, 5) || "18:00",
    enabled: item.enabled ?? true,
  });
  dialog.value = "duty";
  actionError.value = "";
}
async function save() {
  if (
    dialog.value === "incident" &&
    (!incident.title.trim() ||
      !incident.summary.trim() ||
      !incident.repairIds.length)
  ) {
    actionError.value = "请填写事件名称、公开摘要并选择至少一条工单。";
    return;
  }
  if (dialog.value === "link" && !incident.repairIds.length) {
    actionError.value = "请选择需要关联的工单。";
    return;
  }
  if (
    ["closeIncident", "closeAlert"].includes(dialog.value) &&
    !result.value.trim()
  ) {
    actionError.value = "请说明处理措施和关闭结果。";
    return;
  }
  if (
    dialog.value === "duty" &&
    (!shift.serviceArea.trim() || shift.endsAt <= shift.startsAt)
  ) {
    actionError.value = "请填写服务区域和当天有效值班时间。";
    return;
  }
  await execute(async () => {
    if (dialog.value === "incident")
      await post("/operations/incidents", incident);
    if (dialog.value === "link")
      await post(`/operations/incidents/${selected.value?.id}/link`, {
        repairIds: incident.repairIds,
      });
    if (dialog.value === "closeIncident")
      await post(`/operations/incidents/${selected.value?.id}/close`, {
        result: result.value,
      });
    if (dialog.value === "closeAlert")
      await post(`/operations/alerts/${selected.value?.id}/close`, {
        result: result.value,
      });
    if (dialog.value === "duty")
      await put(`/operations/duty/${staffId.value}`, shift);
    dialog.value = "";
    await reload();
  });
}
async function refreshAlerts() {
  await execute(async () => {
    await post("/operations/alerts/refresh");
    await reload();
  });
}
function alertTarget(item: Alert) {
  return item.type === "OVERDUE_REPAIR"
    ? `/repairs/${item.relatedId}`
    : item.type === "MISSED_INSPECTION"
      ? `/inspections?task=${item.relatedId}`
      : "/assets";
}
</script>
<template>
  <PageHeading
    :title="dispatch || canAlerts ? '事件与运维' : '社区公共事件'"
    description="重复问题先核对关联，预警记录落实到具体处理动作。"
    ><el-button
      v-if="dispatch && tab === 'incidents'"
      type="primary"
      :icon="Plus"
      @click="open('incident')"
      >建立公共事件</el-button
    ><el-button
      v-if="canAlerts && tab === 'alerts'"
      type="primary"
      :loading="busy"
      @click="refreshAlerts"
      >检查最新预警</el-button
    ></PageHeading
  ><el-radio-group
    v-if="canAlerts"
    v-model="tab"
    class="tabs-space"
    @change="
      page = 1;
      reload();
    "
    ><el-radio-button value="incidents">公共事件</el-radio-button
    ><el-radio-button value="alerts">规则预警</el-radio-button
    ><el-radio-button v-if="dispatch" value="duty">人员值班</el-radio-button
    ><el-radio-button v-if="auth.user?.role === 'ADMIN'" value="jobs"
      >后台任务</el-radio-button
    ></el-radio-group
  ><el-alert
    v-if="actionError && !dialog"
    :title="actionError"
    type="error"
    :closable="false"
  /><LoadState :loading="loading" :error="error" @retry="reload"
    ><section v-if="tab === 'incidents'" class="panel list-panel">
      <el-empty
        v-if="!incidents.items.length"
        description="暂无公开事件，新的公共事项进度将在这里更新。"
      />
      <article
        v-for="item in incidents.items"
        :key="item.id"
        class="booking-row"
      >
        <div class="row-title">
          <h3>{{ item.title }}</h3>
          <span
            class="status-badge"
            :class="item.status === 'OPEN' ? 'pending' : 'approved'"
            >{{ item.status === "OPEN" ? "持续跟进" : "已处理" }}</span
          >
        </div>
        <p class="prose-text">{{ item.summary }}</p>
        <p class="muted">
          {{ dateTime(item.createdAt) }}
          <template v-if="dispatch"
            >·
            {{
              item.publicVisible ? "摘要对居民公开" : "仅管理人员可见"
            }}</template
          >
        </p>
        <div v-if="item.result" class="soft-notice">
          <strong>处理结果</strong>
          <p>{{ item.result }}</p>
        </div>
        <div v-if="dispatch && item.repairs?.length" class="event-repairs">
          <router-link
            v-for="repair in item.repairs"
            :key="repair.id"
            :to="`/repairs/${repair.id}`"
            >#{{ repair.id }} {{ repair.title }} →</router-link
          >
        </div>
        <div v-if="dispatch && item.status === 'OPEN'" class="row-actions">
          <el-button @click="open('link', item)">关联更多工单</el-button
          ><el-button type="primary" @click="open('closeIncident', item)"
            >记录处理结果</el-button
          >
        </div>
      </article>
    </section>
    <section v-else-if="tab === 'alerts'" class="panel list-panel">
      <el-empty
        v-if="!alerts.items.length"
        description="暂无触发的规则预警。可以检查最新工单和巡检记录。"
      />
      <article v-for="item in alerts.items" :key="item.id" class="booking-row">
        <div class="row-title">
          <h3>{{ item.title }}</h3>
          <span
            class="status-badge"
            :class="item.status === 'OPEN' ? 'pending' : 'approved'"
            >{{ item.status === "OPEN" ? "待处理" : "已关闭" }}</span
          >
        </div>
        <p class="prose-text">
          {{ item.evidence || item.description || item.reason }}
        </p>
        <p class="muted">
          触发阈值：{{ item.thresholdValue || item.threshold || "按规则" }} ·
          {{ dateTime(item.createdAt) }}
        </p>
        <div v-if="item.result" class="soft-notice">{{ item.result }}</div>
        <div class="row-actions">
          <router-link :to="alertTarget(item)"
            ><el-button>查看触发记录</el-button></router-link
          ><el-button
            v-if="item.status === 'OPEN'"
            type="primary"
            @click="open('closeAlert', item)"
            >处理并关闭</el-button
          >
        </div>
      </article>
    </section>
    <section v-else-if="tab === 'duty'" class="panel table-panel">
      <p class="field-description">
        未单独设置的人员沿用全天服务；配置后自动派单会核对区域和值班时间。
      </p>
      <el-table :data="duty" empty-text="暂无工作人员。"
        ><el-table-column label="工作人员" min-width="120"
          ><template #default="{ row }">{{
            row.displayName || row.staffName
          }}</template></el-table-column
        ><el-table-column label="服务区域" min-width="180"
          ><template #default="{ row }">{{
            !row.serviceArea || row.serviceArea === "*"
              ? "全部社区"
              : row.serviceArea
          }}</template></el-table-column
        ><el-table-column label="值班时间" min-width="160"
          ><template #default="{ row }">{{
            row.startsAt
              ? `${row.startsAt.slice(0, 5)}–${row.endsAt.slice(0, 5)}`
              : "默认全天"
          }}</template></el-table-column
        ><el-table-column label="状态" width="100"
          ><template #default="{ row }">{{
            row.enabled === false ? "已停用" : "可参与分派"
          }}</template></el-table-column
        ><el-table-column label="操作" width="95"
          ><template #default="{ row }"
            ><el-button link type="primary" @click="openDuty(row)"
              >安排值班</el-button
            ></template
          ></el-table-column
        ></el-table
      >
    </section>
    <BackgroundJobsPanel
      v-if="tab === 'jobs' && auth.user?.role === 'ADMIN'" /><el-pagination
      v-if="!['duty', 'jobs'].includes(tab)"
      v-model:current-page="page"
      :total="tab === 'incidents' ? incidents.total : alerts.total"
      :page-size="12"
      layout="total,prev,pager,next"
      @current-change="reload"
  /></LoadState>
  <ActionDialog
    :model-value="!!dialog"
    :title="
      (
        {
          incident: '建立公共事件',
          link: '关联工单',
          closeIncident: '关闭公共事件',
          closeAlert: '关闭规则预警',
          duty: '安排人员值班',
        } as Record<string, string>
      )[dialog]
    "
    :busy="busy"
    :error="actionError"
    @update:model-value="!$event && (dialog = '')"
    @submit="save"
    ><el-form label-position="top"
      ><template v-if="dialog === 'incident'"
        ><el-form-item label="事件名称" required
          ><el-input v-model="incident.title" maxlength="120" /></el-form-item
        ><el-form-item label="公开摘要" required
          ><el-input
            v-model="incident.summary"
            type="textarea"
            :rows="4"
            maxlength="5000"
            placeholder="仅描述公共事项，避免包含其他居民私人信息" /></el-form-item
        ><el-form-item label="关联设施"
          ><el-select v-model="incident.assetId" clearable filterable
            ><el-option
              v-for="item in assets"
              :key="item.id"
              :value="item.id"
              :label="item.name" /></el-select></el-form-item
        ><el-switch
          v-model="incident.publicVisible"
          active-text="向居民公开事件摘要" /></template
      ><el-form-item
        v-if="['incident', 'link'].includes(dialog)"
        label="关联工单"
        required
        ><el-select
          v-model="incident.repairIds"
          multiple
          filterable
          remote
          :remote-method="searchRepairs"
          placeholder="搜索工单标题后选择"
          ><el-option
            v-for="item in repairs"
            :key="item.id"
            :label="`#${item.id} ${item.title}`"
            :value="item.id" /></el-select></el-form-item
      ><template v-if="['closeIncident', 'closeAlert'].includes(dialog)"
        ><p>{{ selected?.title }}</p>
        <el-form-item label="处理措施与结果" required
          ><el-input
            v-model="result"
            type="textarea"
            :rows="5"
            maxlength="5000" /></el-form-item></template
      ><template v-if="dialog === 'duty'"
        ><el-form-item label="服务区域" required
          ><el-input
            v-model="shift.serviceArea"
            placeholder="* 表示全部社区，或填写 1 号楼"
            maxlength="200"
        /></el-form-item>
        <div class="form-columns">
          <el-form-item label="开始时间"
            ><el-time-select
              v-model="shift.startsAt"
              start="00:00"
              step="00:30"
              end="23:30" /></el-form-item
          ><el-form-item label="结束时间"
            ><el-time-select
              v-model="shift.endsAt"
              start="00:30"
              step="00:30"
              end="23:30"
          /></el-form-item>
        </div>
        <el-switch
          v-model="shift.enabled"
          active-text="允许按此排班自动分派" /></template></el-form
  ></ActionDialog>
</template>
