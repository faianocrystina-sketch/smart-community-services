<script setup lang="ts">
import { reactive, ref, computed } from "vue";
import { useRoute } from "vue-router";
import { useAuth } from "../stores/auth";
import { emptyPage, type Page } from "../types-v2";
import { Plus } from "@element-plus/icons-vue";
import { get, post, put } from "../api";
import { useLoad } from "../composables/useLoad";
import { useAction } from "../composables/useAction";
import { today } from "../types-v2";
import { dateTime } from "../domain";
import PageHeading from "../components/PageHeading.vue";
import LoadState from "../components/LoadState.vue";
import ActionDialog from "../components/ActionDialog.vue";
interface Report {
  id: number;
  title: string;
  periodStart: string;
  periodEnd: string;
  status: string;
  content: string;
  metrics: Record<string, number | string>;
  mode: string;
  createdAt: string;
  sourceLinks?: Record<string, string>;
}
const auth = useAuth(),
  route = useRoute(),
  sourcePage = ref(1),
  sourceMetric = ref(""),
  sourceData = ref(emptyPage<Record<string, any>>()),
  sourceOpen = ref(false);
const items = ref<Report[]>([]),
  selected = ref<Report | null>(null),
  dialog = ref(""),
  form = reactive({
    title: "",
    content: "",
    periodStart: today(),
    periodEnd: today(),
  });
const { busy, actionError, execute } = useAction(),
  { loading, error, reload } = useLoad(async () => {
    if (route.params.id) {
      const report = await get<Report>(
        `/operations/reports/${route.params.id}`,
      );
      items.value = [report];
      selected.value = report;
    } else items.value = await get<Report[]>("/operations/reports");
  });
function create() {
  dialog.value = "create";
  actionError.value = "";
  form.periodEnd = today();
  form.periodStart = new Date(Date.now() - 6 * 86400000 + 8 * 3600000)
    .toISOString()
    .slice(0, 10);
}
async function inspect(id: number) {
  await execute(async () => {
    selected.value = await get<Report>(`/operations/reports/${id}`);
    form.title = selected.value.title;
    form.content = selected.value.content;
  }, "");
}
async function save() {
  if (
    dialog.value === "create" &&
    (!form.periodStart || !form.periodEnd || form.periodEnd < form.periodStart)
  ) {
    actionError.value = "请选择有效的报告起止日期。";
    return;
  }
  if (dialog.value === "edit" && (!form.title.trim() || !form.content.trim())) {
    actionError.value = "请填写标题和报告正文。";
    return;
  }
  await execute(async () => {
    if (dialog.value === "create")
      selected.value = await post<Report>("/operations/reports", {
        periodStart: form.periodStart,
        periodEnd: form.periodEnd,
      });
    if (dialog.value === "edit")
      selected.value = await put<Report>(
        `/operations/reports/${selected.value?.id}`,
        { title: form.title, content: form.content },
      );
    if (dialog.value === "publish")
      selected.value = await post<Report>(
        `/operations/reports/${selected.value?.id}/publish`,
      );
    dialog.value = "";
    await reload();
  });
}
const metricLabels: Record<string, string> = {
  totalRepairs: "报修总量",
  newRepairs: "新增报修",
  repairsCreated: "新增报修",
  completedRepairs: "完成报修",
  repairsCompleted: "完成报修",
  overdueRepairs: "超时工单",
  inspections: "巡检任务",
  inspectionTasks: "巡检任务",
  completedInspections: "已完成巡检",
  reservations: "资源预约",
  bills: "发布账单",
  openAlerts: "待处理预警",
  complaints: "投诉建议",
  totalRegistrations: "活动报名",
  newBills: "新增账单",
  newReservations: "新增预约",
  inspectionsCompleted: "完成巡检",
  reservationsCreated: "新增预约",
  billsPublished: "发布账单",
  openAlertsAtGeneration: "生成时未关闭预警",
};
async function showSources(metric: string, reset = true) {
  if (!selected.value) return;
  if (reset) sourcePage.value = 1;
  sourceMetric.value = metric;
  await execute(async () => {
    sourceData.value = await get<Page<Record<string, any>>>(
      `/operations/reports/${selected.value!.id}/sources`,
      { metric, page: sourcePage.value, size: 20 },
    );
    sourceOpen.value = true;
  }, "");
}
const sourceColumns = computed(() =>
  Object.keys(sourceData.value.items[0] || {}),
);
const columnLabels: Record<string, string> = {
  id: "记录编号",
  title: "事项名称",
  status: "当时状态",
  createdAt: "创建时间",
  completedAt: "完成时间",
  assetId: "设施编号",
  resourceId: "资源编号",
  period: "账期",
  totalAmount: "总额（元）",
  type: "记录类型",
};
</script>
<template>
  <PageHeading
    title="运营周报"
    description="系统汇总业务指标，管理员核对正文与依据后再发布。"
    ><el-button
      v-if="auth.user?.role === 'ADMIN'"
      type="primary"
      :icon="Plus"
      @click="create"
      >生成报告草稿</el-button
    ></PageHeading
  ><el-alert
    v-if="actionError && !dialog"
    :title="actionError"
    type="error"
    :closable="false"
  /><LoadState :loading="loading" :error="error" @retry="reload"
    ><section class="panel list-panel">
      <el-empty
        v-if="!items.length"
        description="选择统计周期，即可生成第一份运营报告草稿。"
      /><button
        v-for="item in items"
        :key="item.id"
        class="content-row"
        @click="inspect(item.id)"
      >
        <div class="row-title">
          <h3>{{ item.title }}</h3>
          <span
            class="status-badge"
            :class="item.status === 'PUBLISHED' ? 'approved' : 'pending'"
            >{{ item.status === "PUBLISHED" ? "已发布" : "待核对草稿" }}</span
          >
        </div>
        <p class="muted">
          {{ item.periodStart }} 至 {{ item.periodEnd }} ·
          {{ item.mode === "MODEL" ? "模型辅助总结" : "规则汇总" }} ·
          {{ dateTime(item.createdAt) }}
        </p>
      </button>
    </section></LoadState
  ><el-dialog
    :model-value="!!selected"
    title="报告核对"
    width="900px"
    @close="selected = null"
    ><template v-if="selected"
      ><h2>{{ selected.title }}</h2>
      <p class="muted">
        统计范围 {{ selected.periodStart }} 至 {{ selected.periodEnd }}
      </p>
      <div class="report-metrics">
        <div v-for="(value, key) in selected.metrics" :key="key">
          <span>{{ metricLabels[key] || key }}</span
          ><strong>{{ value }}</strong>
        </div>
      </div>
      <p class="prose-text">{{ selected.content }}</p>
      <div
        v-if="selected.sourceLinks && auth.user?.role === 'ADMIN'"
        class="report-sources"
      >
        <h3>查看生成时的数据快照</h3>
        <button
          v-for="(_, metric) in selected.sourceLinks"
          :key="metric"
          class="text-button linked-record full-width"
          :disabled="busy"
          @click="showSources(String(metric))"
        >
          {{ metricLabels[metric] || metric }} · 查看原始记录 →
        </button>
      </div></template
    ><template #footer
      ><el-button @click="selected = null">关闭</el-button
      ><template v-if="selected?.status === 'DRAFT'"
        ><el-button
          @click="
            form.title = selected!.title;
            form.content = selected!.content;
            dialog = 'edit';
            actionError = '';
          "
          >修改正文</el-button
        ><el-button
          type="primary"
          @click="
            dialog = 'publish';
            actionError = '';
          "
          >核对后发布</el-button
        ></template
      ></template
    ></el-dialog
  ><ActionDialog
    :model-value="!!dialog"
    :title="
      dialog === 'create'
        ? '生成运营报告'
        : dialog === 'edit'
          ? '修改报告正文'
          : '确认发布报告'
    "
    :busy="busy"
    :error="actionError"
    @update:model-value="!$event && (dialog = '')"
    @submit="save"
    ><el-form label-position="top"
      ><div v-if="dialog === 'create'" class="form-columns">
        <el-form-item label="统计开始日"
          ><el-date-picker
            v-model="form.periodStart"
            value-format="YYYY-MM-DD" /></el-form-item
        ><el-form-item label="统计结束日"
          ><el-date-picker v-model="form.periodEnd" value-format="YYYY-MM-DD"
        /></el-form-item>
      </div>
      <template v-if="dialog === 'edit'"
        ><el-form-item label="标题" required
          ><el-input v-model="form.title" maxlength="120" /></el-form-item
        ><el-form-item label="正文" required
          ><el-input
            v-model="form.content"
            type="textarea"
            :rows="12"
            maxlength="20000" /></el-form-item
      ></template>
      <p v-if="dialog === 'publish'">
        确认已核对统计范围、指标和处理建议后发布。发布后工作人员可查看报告。
      </p>
      <p v-if="dialog === 'create'" class="field-description">
        数据库计算指标后生成草稿；没有可用模型时仍可获得规则汇总。
      </p></el-form
    ></ActionDialog
  ><el-dialog
    v-model="sourceOpen"
    :title="metricLabels[sourceMetric] + ' · 生成时的数据快照'"
    width="850px"
    ><el-table :data="sourceData.items" empty-text="该指标没有对应记录。"
      ><el-table-column
        v-for="column in sourceColumns"
        :key="column"
        :label="columnLabels[column] || column"
        :prop="column"
        min-width="140"
        ><template #default="{ row }">{{
          column.endsWith("At") ? dateTime(row[column]) : row[column]
        }}</template></el-table-column
      ></el-table
    ><el-pagination
      v-model:current-page="sourcePage"
      :total="sourceData.total"
      :page-size="20"
      layout="total,prev,pager,next"
      @current-change="showSources(sourceMetric, false)"
  /></el-dialog>
</template>
