<script setup lang="ts">
import { reactive, ref } from "vue";
import { useRoute } from "vue-router";
import { Plus, Delete } from "@element-plus/icons-vue";
import { get, post } from "../api";
import { useLoad } from "../composables/useLoad";
import { useAction } from "../composables/useAction";
import {
  emptyPage,
  operationStatus,
  today,
  type Page,
  type Asset,
  type InspectionTask,
  type InspectionPlan,
  type InspectionTemplate,
  type StaffChoice,
} from "../types-v2";
import type { Attachment } from "../types";
import PageHeading from "../components/PageHeading.vue";
import LoadState from "../components/LoadState.vue";
import ActionDialog from "../components/ActionDialog.vue";
const route = useRoute(),
  tab = ref("tasks"),
  page = ref(1),
  status = ref("PENDING"),
  tasks = ref(emptyPage<InspectionTask>()),
  plans = ref<InspectionPlan[]>([]),
  templates = ref<InspectionTemplate[]>([]),
  assets = ref<Asset[]>([]),
  assignees = ref<StaffChoice[]>([]),
  selected = ref<InspectionTask | null>(null),
  dialog = ref(""),
  uploading = ref(false);
const plan = reactive({
    name: "",
    assetId: undefined as number | undefined,
    templateId: undefined as number | undefined,
    assigneeId: undefined as number | undefined,
    startDate: today(),
    intervalDays: 7,
  }),
  template = reactive({
    name: "",
    items: [{ label: "", requiredPhoto: false }],
  }),
  skipReason = ref("");
const results = ref<
  {
    itemIndex: number;
    label: string;
    requiredPhoto: boolean;
    outcome: string;
    note: string;
    attachments: Attachment[];
  }[]
>([]);
const { busy, actionError, execute } = useAction();
const { loading, error, reload } = useLoad(async () => {
  const [t, p, m, a, s] = await Promise.all([
    get<Page<InspectionTask>>("/inspections/tasks", {
      status: status.value,
      page: page.value,
      size: 12,
    }),
    get<InspectionPlan[]>("/inspections/plans"),
    get<InspectionTemplate[]>("/inspections/templates"),
    get<Page<Asset>>("/assets", { size: 100 }),
    get<StaffChoice[]>("/inspections/assignees"),
  ]);
  tasks.value = t;
  plans.value = p;
  templates.value = m;
  assets.value = a.items;
  assignees.value = s;
  if (route.query.task && !selected.value)
    await openTask(Number(route.query.task));
});
function open(kind: string) {
  dialog.value = kind;
  actionError.value = "";
  if (kind === "plan")
    Object.assign(plan, {
      name: "",
      assetId: undefined,
      templateId: undefined,
      assigneeId: undefined,
      startDate: today(),
      intervalDays: 7,
    });
  if (kind === "template")
    Object.assign(template, {
      name: "",
      items: [{ label: "", requiredPhoto: false }],
    });
}
async function openTask(id: number) {
  await execute(async () => {
    selected.value = await get<InspectionTask>(`/inspections/tasks/${id}`);
    results.value = (selected.value.items || []).map((item, index) => ({
      itemIndex: item.itemIndex ?? index,
      label: item.label,
      requiredPhoto: item.requiredPhoto,
      outcome: "NORMAL",
      note: "",
      attachments: [],
    }));
    dialog.value = "task";
  }, "");
}
async function upload(index: number, event: Event) {
  const input = event.target as HTMLInputElement;
  const files = Array.from(input.files || []);
  if (!files.length) return;
  uploading.value = true;
  await execute(async () => {
    for (const file of files) {
      if (
        !["image/jpeg", "image/png", "image/webp"].includes(file.type) ||
        file.size > 5 * 1024 * 1024
      )
        throw new Error("请选择不超过 5 MB 的 JPG、PNG 或 WebP 图片。");
      if (results.value[index]!.attachments.length >= 5)
        throw new Error("每个检查项最多 5 张图片。");
      const data = new FormData();
      data.append("file", file);
      results.value[index]!.attachments.push(
        await post<Attachment>("/attachments", data),
      );
    }
  }, "");
  uploading.value = false;
  input.value = "";
}
async function save() {
  if (
    dialog.value === "template" &&
    (!template.name.trim() ||
      !template.items.length ||
      template.items.some((i) => !i.label.trim()))
  ) {
    actionError.value = "请填写模板名称和每个检查项。";
    return;
  }
  if (
    dialog.value === "plan" &&
    (!plan.name.trim() || !plan.assetId || !plan.templateId || !plan.assigneeId)
  ) {
    actionError.value = "请填写计划名称并选择设施、模板和负责人。";
    return;
  }
  if (
    dialog.value === "task" &&
    results.value.some(
      (i) =>
        (i.outcome === "ABNORMAL" && !i.note.trim()) ||
        ((i.requiredPhoto || i.outcome === "ABNORMAL") &&
          !i.attachments.length),
    )
  ) {
    actionError.value = "异常项须填写说明；必拍项及异常项均须上传现场图片。";
    return;
  }
  if (dialog.value === "skip" && !skipReason.value.trim()) {
    actionError.value = "请填写跳过巡检的原因。";
    return;
  }
  await execute(async () => {
    if (dialog.value === "template")
      await post("/inspections/templates", template);
    if (dialog.value === "plan") await post("/inspections/plans", plan);
    if (dialog.value === "task")
      await post(`/inspections/tasks/${selected.value?.id}/submit`, {
        results: results.value.map((i) => ({
          itemIndex: i.itemIndex,
          outcome: i.outcome,
          note: i.note,
          attachmentIds: i.attachments.map((a) => a.id),
        })),
      });
    if (dialog.value === "skip")
      await post(`/inspections/tasks/${selected.value?.id}/skip`, {
        reason: skipReason.value,
      });
    dialog.value = "";
    await reload();
  });
}
async function generate() {
  await execute(async () => {
    const result = await post<{ generated: number }>("/inspections/generate", {
      throughDate: today(),
    });
    await reload();
    actionError.value = "";
    return void result;
  });
}
async function toggle(item: InspectionPlan) {
  await execute(async () => {
    await post(`/inspections/plans/${item.id}/toggle`, {
      enabled: !item.enabled,
    });
    await reload();
  });
}
</script>
<template>
  <PageHeading
    title="设施巡检"
    description="按计划巡查，发现异常后生成维修工单，并保留复检记录。"
    ><el-button :loading="busy" @click="generate"
      >生成今日任务</el-button
    ></PageHeading
  ><el-radio-group v-model="tab" class="tabs-space"
    ><el-radio-button value="tasks">巡检任务</el-radio-button
    ><el-radio-button value="plans">巡检计划</el-radio-button
    ><el-radio-button value="templates"
      >检查模板</el-radio-button
    ></el-radio-group
  ><el-alert
    v-if="actionError && !dialog"
    :title="actionError"
    type="error"
    :closable="false"
  /><LoadState :loading="loading" :error="error" @retry="reload"
    ><template v-if="tab === 'tasks'"
      ><div class="filter-bar">
        <el-select
          v-model="status"
          placeholder="全部状态"
          clearable
          @change="
            page = 1;
            reload();
          "
          ><el-option
            v-for="state in ['PENDING', 'COMPLETED', 'SKIPPED']"
            :key="state"
            :value="state"
            :label="operationStatus[state]"
        /></el-select>
      </div>
      <section class="panel list-panel">
        <el-empty
          v-if="!tasks.items.length"
          description="暂无巡检任务。建立计划后可生成截至今日的待检任务。"
        /><button
          v-for="item in tasks.items"
          :key="item.id"
          class="content-row"
          @click="openTask(item.id)"
        >
          <div class="row-title">
            <h3>
              {{ item.assetName }} · {{ item.planName || item.name || "巡检" }}
            </h3>
            <span
              class="status-badge"
              :class="item.status === 'PENDING' ? 'pending' : 'approved'"
              >{{ operationStatus[item.status] }}</span
            >
          </div>
          <div class="row-meta">
            <span>{{ operationStatus[item.kind] }}</span
            ><span>{{ item.cycleDate || item.dueDate }}</span
            ><span>{{ item.assigneeName }}</span>
          </div>
        </button>
      </section>
      <el-pagination
        v-model:current-page="page"
        :total="tasks.total"
        :page-size="12"
        layout="total,prev,pager,next"
        @current-change="reload" /></template
    ><template v-else-if="tab === 'plans'"
      ><div class="section-heading">
        <h2>周期安排</h2>
        <el-button type="primary" :icon="Plus" @click="open('plan')"
          >新增计划</el-button
        >
      </div>
      <section class="panel table-panel">
        <el-table :data="plans" empty-text="暂无巡检计划。"
          ><el-table-column
            prop="name"
            label="计划"
            min-width="150"
          /><el-table-column
            prop="assetName"
            label="设施"
            min-width="150"
          /><el-table-column
            prop="assigneeName"
            label="负责人"
            min-width="100"
          /><el-table-column label="周期" width="90"
            ><template #default="{ row }"
              >每 {{ row.intervalDays }} 天</template
            ></el-table-column
          ><el-table-column
            prop="startDate"
            label="起始日期"
            min-width="110"
          /><el-table-column label="状态" width="85"
            ><template #default="{ row }">{{
              row.enabled ? "执行中" : "已暂停"
            }}</template></el-table-column
          ><el-table-column label="操作" width="85" fixed="right"
            ><template #default="{ row }"
              ><el-button
                link
                type="primary"
                :loading="busy"
                @click="toggle(row)"
                >{{ row.enabled ? "暂停" : "启用" }}</el-button
              ></template
            ></el-table-column
          ></el-table
        >
      </section></template
    ><template v-else
      ><div class="section-heading">
        <h2>检查标准</h2>
        <el-button type="primary" :icon="Plus" @click="open('template')"
          >新增模板</el-button
        >
      </div>
      <p class="muted">模板发布后保留历史；调整检查内容时请新增模板。</p>
      <el-empty
        v-if="!templates.length"
        description="先建立检查模板，再安排巡检计划。"
      />
      <div class="asset-grid">
        <article v-for="item in templates" :key="item.id" class="panel">
          <h3>{{ item.name }}</h3>
          <div
            v-for="(entry, index) in item.items"
            :key="index"
            class="checklist-row"
          >
            <span>{{ index + 1 }}. {{ entry.label }}</span
            ><span v-if="entry.requiredPhoto" class="muted">需要照片</span>
          </div>
        </article>
      </div></template
    ></LoadState
  >
  <ActionDialog
    :model-value="
      dialog === 'template' || dialog === 'plan' || dialog === 'skip'
    "
    :title="
      dialog === 'template'
        ? '新增检查模板'
        : dialog === 'plan'
          ? '新增巡检计划'
          : '跳过巡检'
    "
    :busy="busy"
    :error="actionError"
    @update:model-value="!$event && (dialog = '')"
    @submit="save"
    ><el-form label-position="top"
      ><template v-if="dialog === 'template'"
        ><el-form-item label="模板名称" required
          ><el-input v-model="template.name" maxlength="120"
        /></el-form-item>
        <div
          v-for="(item, index) in template.items"
          :key="index"
          class="template-item"
        >
          <el-input
            v-model="item.label"
            :placeholder="`检查项 ${index + 1}`"
            maxlength="200"
          /><el-checkbox v-model="item.requiredPhoto">需要照片</el-checkbox
          ><el-button
            :icon="Delete"
            :disabled="template.items.length === 1"
            circle
            aria-label="删除检查项"
            @click="template.items.splice(index, 1)"
          />
        </div>
        <el-button
          :icon="Plus"
          @click="template.items.push({ label: '', requiredPhoto: false })"
          >添加检查项</el-button
        ></template
      ><template v-if="dialog === 'plan'"
        ><el-form-item label="计划名称" required
          ><el-input v-model="plan.name" maxlength="120" /></el-form-item
        ><el-form-item label="检查设施" required
          ><el-select v-model="plan.assetId" filterable
            ><el-option
              v-for="asset in assets"
              :key="asset.id"
              :value="asset.id"
              :label="`${asset.name} · ${asset.location}`" /></el-select
        ></el-form-item>
        <div class="form-columns">
          <el-form-item label="检查模板" required
            ><el-select v-model="plan.templateId"
              ><el-option
                v-for="item in templates"
                :key="item.id"
                :value="item.id"
                :label="item.name" /></el-select></el-form-item
          ><el-form-item label="负责人" required
            ><el-select v-model="plan.assigneeId"
              ><el-option
                v-for="item in assignees"
                :key="item.id"
                :value="item.id"
                :label="item.displayName" /></el-select></el-form-item
          ><el-form-item label="起始日期"
            ><el-date-picker
              v-model="plan.startDate"
              value-format="YYYY-MM-DD" /></el-form-item
          ><el-form-item label="间隔天数"
            ><el-input-number v-model="plan.intervalDays" :min="1" :max="365"
          /></el-form-item></div></template
      ><el-form-item v-if="dialog === 'skip'" label="跳过原因" required
        ><el-input
          v-model="skipReason"
          type="textarea"
          :rows="4"
          maxlength="1000" /></el-form-item></el-form
  ></ActionDialog>
  <el-dialog
    :model-value="dialog === 'task'"
    :title="selected?.status === 'PENDING' ? '填写巡检结果' : '巡检记录'"
    width="740px"
    :close-on-click-modal="!busy"
    :close-on-press-escape="!busy"
    :show-close="!busy"
    @close="!busy && (dialog = '')"
    ><template v-if="selected"
      ><p class="muted">
        {{ selected.assetName }} ·
        {{ selected.cycleDate || selected.dueDate }} ·
        {{ operationStatus[selected.kind] }}
      </p>
      <el-alert
        v-if="actionError"
        :title="actionError"
        type="error"
        :closable="false"
      /><template v-if="selected.status === 'PENDING'"
        ><div
          v-for="(item, index) in results"
          :key="item.itemIndex"
          class="inspection-result"
        >
          <h3>
            {{ index + 1 }}. {{ item.label }}
            <span v-if="item.requiredPhoto" class="muted">（必拍）</span>
          </h3>
          <el-radio-group v-model="item.outcome"
            ><el-radio value="NORMAL">正常</el-radio
            ><el-radio value="ABNORMAL">发现异常</el-radio></el-radio-group
          ><el-input
            v-model="item.note"
            type="textarea"
            :rows="2"
            :placeholder="
              item.outcome === 'ABNORMAL'
                ? '请描述异常，提交后将生成关联报修'
                : '检查说明（选填）'
            "
            maxlength="2000"
          />
          <div class="inspection-images">
            <img
              v-for="image in item.attachments"
              :key="image.id"
              :src="image.url"
              :alt="image.name"
            /><label class="file-button"
              ><input
                type="file"
                accept="image/jpeg,image/png,image/webp"
                multiple
                :disabled="busy || uploading"
                @change="upload(index, $event)"
              />{{ uploading ? "上传中…" : "添加现场图片" }}</label
            >
          </div>
        </div></template
      ><template v-else
        ><p v-if="selected.skipReason" class="soft-notice">
          跳过原因：{{ selected.skipReason }}
        </p>
        <div
          v-for="item in selected.results"
          :key="item.itemIndex"
          class="inspection-result"
        >
          <h3>
            {{
              selected.items?.find((i) => i.itemIndex === item.itemIndex)
                ?.label || `检查项 ${item.itemIndex + 1}`
            }}
            · {{ operationStatus[item.outcome] }}
          </h3>
          <p>{{ item.note || "无补充说明" }}</p>
          <div class="inspection-images">
            <el-image
              v-for="image in item.attachments"
              :key="image.id"
              :src="image.url"
              :alt="image.name"
              :preview-src-list="item.attachments.map((i) => i.url)"
              preview-teleported
            />
          </div>
          <router-link
            v-if="item.repairId"
            :to="`/repairs/${item.repairId}`"
            class="inline-link"
            >查看关联维修 #{{ item.repairId }} →</router-link
          >
        </div></template
      ></template
    ><template #footer
      ><el-button :disabled="busy" @click="dialog = ''">关闭</el-button
      ><template v-if="selected?.status === 'PENDING'"
        ><el-button
          :disabled="busy"
          @click="
            dialog = 'skip';
            skipReason = '';
          "
          >跳过本次</el-button
        ><el-button
          type="primary"
          :loading="busy"
          :disabled="uploading"
          @click="save"
          >提交巡检结果</el-button
        ></template
      ></template
    ></el-dialog
  >
</template>
