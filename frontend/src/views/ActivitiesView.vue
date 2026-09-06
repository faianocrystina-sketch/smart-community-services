<script setup lang="ts">
import { computed, reactive, ref } from "vue";
import { Plus, Calendar, Location } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { get, post, put, errorMessage } from "../api";
import { useAuth } from "../stores/auth";
import { useLoad } from "../composables/useLoad";
import type { Activity } from "../types";
import { activityAction, dateTime, dateOnly, shanghaiTime } from "../domain";
import PageHeading from "../components/PageHeading.vue";
import LoadState from "../components/LoadState.vue";
import StatusBadge from "../components/StatusBadge.vue";
import VerifyHint from "../components/VerifyHint.vue";
import ResourceOccupancyField from "../components/ResourceOccupancyField.vue";
const auth = useAuth(),
  admin = computed(() => auth.user?.role === "ADMIN"),
  items = ref<Activity[]>([]),
  selected = ref<Activity | null>(null),
  dialog = ref(false),
  editing = ref(false),
  busy = ref(false),
  formError = ref(""),
  actionBusy = ref<number | null>(null),
  actionError = ref(""),
  filter = ref("all");
const form = reactive({
  title: "",
  content: "",
  location: "",
  startsAt: "",
  endsAt: "",
  registrationDeadline: "",
  capacity: 30,
  status: "DRAFT",
  resourceId: undefined as number | undefined,
  slotIds: [] as number[],
});
const { loading, error, reload } = useLoad(async () => {
  items.value = await get<Activity[]>("/activities");
});
const visible = computed(() =>
  filter.value === "registered"
    ? items.value.filter((a) => a.registered)
    : items.value,
);
function open(item: Activity | null, edit: boolean) {
  selected.value = item;
  editing.value = edit;
  formError.value = "";
  Object.assign(form, {
    title: item?.title || "",
    content: item?.content || "",
    location: item?.location || "",
    startsAt: item?.startsAt || "",
    endsAt: item?.endsAt || "",
    registrationDeadline: item?.registrationDeadline || "",
    capacity: item?.capacity || 30,
    status: item?.status || "DRAFT",
    resourceId: item?.resourceId,
    slotIds: [
      ...(item?.slotIds || item?.resourceSlots?.map((s) => s.id) || []),
    ],
  });
  dialog.value = true;
}
async function save() {
  formError.value = "";
  if (
    !form.title.trim() ||
    !form.content.trim() ||
    !form.location.trim() ||
    !form.startsAt ||
    !form.endsAt ||
    !form.registrationDeadline
  ) {
    formError.value = "请填写活动信息和全部时间。";
    return;
  }
  if (
    shanghaiTime(form.endsAt) <= shanghaiTime(form.startsAt) ||
    shanghaiTime(form.registrationDeadline) > shanghaiTime(form.startsAt)
  ) {
    formError.value = "结束时间须晚于开始时间，报名截止时间不能晚于开始时间。";
    return;
  }
  busy.value = true;
  try {
    if (selected.value) await put(`/activities/${selected.value.id}`, form);
    else await post("/activities", form);
    dialog.value = false;
    ElMessage.success("活动已保存。");
    await reload();
  } catch (e) {
    formError.value = errorMessage(e);
  } finally {
    busy.value = false;
  }
}
async function act(item: Activity, action: string | null) {
  if (!action) return;
  if (action === "cancel" || action === "unregister") {
    try {
      await ElMessageBox.confirm(
        action === "cancel"
          ? "取消后不再开放报名，已报名居民将收到通知。"
          : "确定取消本次活动报名？",
        "确认操作",
        {
          confirmButtonText: "确认取消",
          cancelButtonText: "暂不取消",
          type: "warning",
        },
      );
    } catch {
      return;
    }
  }
  actionBusy.value = item.id;
  actionError.value = "";
  try {
    const updated = await post<Activity>(`/activities/${item.id}/${action}`);
    items.value = items.value.map((a) => (a.id === updated.id ? updated : a));
    if (selected.value?.id === updated.id) selected.value = updated;
    ElMessage.success(
      action === "register" ? "报名成功，期待与你相见。" : "操作已完成。",
    );
  } catch (e) {
    actionError.value = errorMessage(e);
    if (dialog.value) formError.value = actionError.value;
  } finally {
    actionBusy.value = null;
  }
}
</script>
<template>
  <PageHeading
    title="社区活动"
    description="走出家门，认识邻居，一起创造社区里的好时光。"
    ><el-button
      v-if="admin"
      type="primary"
      :icon="Plus"
      @click="open(null, true)"
      >新建活动</el-button
    ></PageHeading
  ><VerifyHint /><el-alert
    v-if="actionError"
    :title="actionError"
    type="error"
    :closable="true"
    @close="actionError = ''"
  /><el-radio-group v-if="!admin" v-model="filter" class="tabs-space"
    ><el-radio-button value="all">全部活动</el-radio-button
    ><el-radio-button value="registered"
      >我的报名</el-radio-button
    ></el-radio-group
  ><LoadState :loading="loading" :error="error" @retry="reload"
    ><el-empty
      v-if="!visible.length"
      :description="
        filter === 'registered'
          ? '你还没有报名活动，看看社区正在发生什么。'
          : '新的社区活动正在筹备中。'
      "
    />
    <div class="activity-grid">
      <article
        v-for="item in visible"
        :key="item.id"
        class="panel activity-card"
      >
        <div class="activity-card-header">
          <span class="activity-month">{{ dateOnly(item.startsAt) }}</span
          ><StatusBadge
            v-if="item.status !== 'PUBLISHED' || admin"
            :status="item.status"
          /><span v-else-if="item.registered" class="status-badge approved"
            >我已报名</span
          >
        </div>
        <button class="text-button activity-title" @click="open(item, false)">
          <h2>{{ item.title }}</h2>
        </button>
        <p class="activity-description">{{ item.content }}</p>
        <div class="activity-facts">
          <p>
            <el-icon><Calendar /></el-icon>{{ dateTime(item.startsAt) }}
          </p>
          <p>
            <el-icon><Location /></el-icon>{{ item.location }}
          </p>
        </div>
        <div class="capacity-line">
          <span
            >已报名 <strong>{{ item.registeredCount }}</strong> /
            {{ item.capacity }} 人</span
          ><small>截止 {{ dateTime(item.registrationDeadline) }}</small>
        </div>
        <div class="activity-card-actions">
          <el-button @click="open(item, false)">查看详情</el-button
          ><template v-if="admin"
            ><el-button
              type="primary"
              plain
              :disabled="item.status === 'CANCELLED'"
              @click="open(item, true)"
              >编辑</el-button
            ><el-button
              link
              type="danger"
              :disabled="item.status === 'CANCELLED'"
              :loading="actionBusy === item.id"
              @click="act(item, 'cancel')"
              >取消活动</el-button
            ></template
          ><el-button
            v-else
            :type="item.registered ? 'default' : 'primary'"
            :disabled="activityAction(item, auth.user).disabled"
            :loading="actionBusy === item.id"
            @click="act(item, activityAction(item, auth.user).action)"
            >{{ activityAction(item, auth.user).label }}</el-button
          >
        </div>
      </article>
    </div></LoadState
  >
  <el-dialog
    v-model="dialog"
    :title="editing ? (selected ? '编辑活动' : '新建活动') : '活动详情'"
    width="720px"
    :close-on-click-modal="!busy"
    :close-on-press-escape="!busy"
    :show-close="!busy"
    ><el-alert
      v-if="formError"
      :title="formError"
      type="error"
      :closable="false"
    /><el-form v-if="editing" label-position="top"
      ><el-form-item label="活动名称" required
        ><el-input v-model="form.title" maxlength="120" /></el-form-item
      ><el-form-item label="活动介绍" required
        ><el-input
          v-model="form.content"
          type="textarea"
          :rows="4"
          maxlength="5000" /></el-form-item
      ><el-form-item label="活动地点" required
        ><el-input v-model="form.location" maxlength="200"
      /></el-form-item>
      <div class="form-columns">
        <el-form-item label="开始时间（北京时间）" required
          ><el-date-picker
            v-model="form.startsAt"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ss"
            placeholder="选择开始时间" /></el-form-item
        ><el-form-item label="结束时间（北京时间）" required
          ><el-date-picker
            v-model="form.endsAt"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ss"
            placeholder="选择结束时间" /></el-form-item
        ><el-form-item label="报名截止时间（北京时间）" required
          ><el-date-picker
            v-model="form.registrationDeadline"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ss" /></el-form-item
        ><el-form-item label="人数上限" required
          ><el-input-number
            v-model="form.capacity"
            :min="Math.max(1, selected?.registeredCount || 0)"
            :max="10000"
        /></el-form-item>
      </div>
      <ResourceOccupancyField
        v-model:resource-id="form.resourceId"
        v-model:slot-ids="form.slotIds"
        :starts-at="form.startsAt"
        :ends-at="form.endsAt"
      /><el-form-item label="发布状态"
        ><el-radio-group v-model="form.status"
          ><el-radio value="DRAFT" :disabled="selected?.status === 'PUBLISHED'"
            >草稿</el-radio
          ><el-radio value="PUBLISHED">已发布</el-radio></el-radio-group
        ></el-form-item
      ></el-form
    >
    <article v-else-if="selected" class="reading-content">
      <h2>{{ selected.title }}</h2>
      <StatusBadge :status="selected.status" />
      <p class="prose-text">{{ selected.content }}</p>
      <div class="soft-notice">
        <p>地点：{{ selected.location }}</p>
        <p>
          时间：{{ dateTime(selected.startsAt) }} 至
          {{ dateTime(selected.endsAt) }}
        </p>
        <p>报名截止：{{ dateTime(selected.registrationDeadline) }}</p>
        <p>
          已报名 {{ selected.registeredCount }} 人，共
          {{ selected.capacity }} 个名额
        </p>
      </div>
    </article>
    <template #footer
      ><el-button :disabled="busy" @click="dialog = false">关闭</el-button
      ><el-button v-if="editing" type="primary" :loading="busy" @click="save"
        >保存活动</el-button
      ><el-button
        v-else-if="selected && !admin"
        type="primary"
        :disabled="activityAction(selected, auth.user).disabled"
        :loading="actionBusy === selected.id"
        @click="act(selected, activityAction(selected, auth.user).action)"
        >{{ activityAction(selected, auth.user).label }}</el-button
      ></template
    ></el-dialog
  >
</template>
