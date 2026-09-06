<script setup lang="ts">
import { computed, reactive, ref } from "vue";
import { useRouter } from "vue-router";
import { Plus, Calendar, Location } from "@element-plus/icons-vue";
import { get, post, put } from "../api";
import { useAuth } from "../stores/auth";
import { hasPermission } from "../permissions";
import { useLoad } from "../composables/useLoad";
import { useAction } from "../composables/useAction";
import {
  emptyPage,
  today,
  timeRange,
  type Page,
  type Resource,
  type Slot,
} from "../types-v2";
import { shanghaiTime } from "../domain";
import PageHeading from "../components/PageHeading.vue";
import LoadState from "../components/LoadState.vue";
import ActionDialog from "../components/ActionDialog.vue";
import VerifyHint from "../components/VerifyHint.vue";
const auth = useAuth(),
  router = useRouter(),
  manage = computed(() => hasPermission(auth.user, "RESOURCE")),
  data = ref(emptyPage<Resource>()),
  page = ref(1),
  q = ref(""),
  date = ref(today()),
  people = ref(1),
  selected = ref<Resource | null>(null),
  slots = ref<Slot[]>([]),
  slotIds = ref<number[]>([]),
  calendarOpen = ref(false),
  slotsLoading = ref(false),
  dialog = ref(""),
  editId = ref<number | null>(null),
  purpose = ref(""),
  reason = ref("");
const form = reactive({
  name: "",
  location: "",
  description: "",
  peopleCapacity: 12,
  slotMinutes: 60,
  capacity: 1,
  openTime: "08:00",
  closeTime: "20:00",
  enabled: true,
});
const { busy, actionError, execute } = useAction(),
  { loading, error, reload } = useLoad(async () => {
    data.value = await get<Page<Resource>>("/resources", {
      q: q.value,
      date: date.value,
      people: people.value,
      page: page.value,
      size: 12,
    });
  });
const chosen = computed(() =>
    slots.value
      .filter((s) => slotIds.value.includes(s.id))
      .sort((a, b) => a.startsAt.localeCompare(b.startsAt)),
  ),
  full = computed(() => chosen.value.some((s) => s.available <= 0)),
  resident = computed(() => auth.user?.role === "RESIDENT");
function edit(item: Resource | null) {
  editId.value = item?.id || null;
  Object.assign(form, {
    name: item?.name || "",
    location: item?.location || "",
    description: item?.description || "",
    peopleCapacity: item?.peopleCapacity || 12,
    slotMinutes: item?.slotMinutes || 60,
    capacity: item?.capacity || 1,
    openTime: item?.openTime?.slice(0, 5) || "08:00",
    closeTime: item?.closeTime?.slice(0, 5) || "20:00",
    enabled: item?.enabled ?? true,
  });
  dialog.value = "resource";
  actionError.value = "";
}
async function calendar(item: Resource) {
  selected.value = item;
  slotIds.value = [];
  purpose.value = "";
  calendarOpen.value = true;
  await loadSlots();
}
async function loadSlots() {
  if (!selected.value || !date.value) return;
  slotIds.value = [];
  slotsLoading.value = true;
  await execute(async () => {
    slots.value = await get<Slot[]>(`/resources/${selected.value!.id}/slots`, {
      date: date.value,
    });
  }, "");
  slotsLoading.value = false;
}
function prepareBooking() {
  if (!slotIds.value.length || !purpose.value.trim()) {
    actionError.value = "请选择时段并填写使用事由。";
    return;
  }
  if (slotIds.value.length > 8) {
    actionError.value = "每次最多选择 8 个连续时段。";
    return;
  }
  if (
    chosen.value.some(
      (s, i) => i > 0 && s.startsAt !== chosen.value[i - 1]?.endsAt,
    )
  ) {
    actionError.value = "请选择连续的时段。";
    return;
  }
  actionError.value = "";
  dialog.value = full.value ? "waitlist" : "reserve";
}
async function save() {
  if (
    dialog.value === "resource" &&
    (!form.name.trim() ||
      !form.location.trim() ||
      form.closeTime <= form.openTime)
  ) {
    actionError.value = "请填写资源名称、位置，并保证关闭时间晚于开放时间。";
    return;
  }
  if (dialog.value === "close" && !reason.value.trim()) {
    actionError.value = "请填写关闭原因，受影响的居民会收到通知。";
    return;
  }
  await execute(async () => {
    if (dialog.value === "resource") {
      if (editId.value) await put(`/resources/${editId.value}`, form);
      else await post("/resources", form);
      dialog.value = "";
      await reload();
      return;
    }
    if (dialog.value === "close") {
      await post(`/resources/${selected.value?.id}/close`, {
        ...(slotIds.value.length ? { slotIds: slotIds.value } : {}),
        reason: reason.value,
      });
      dialog.value = "";
      calendarOpen.value = false;
      await reload();
      return;
    }
    await post(
      dialog.value === "waitlist" ? "/reservations/waitlist" : "/reservations",
      {
        resourceId: selected.value?.id,
        slotIds: slotIds.value,
        people: people.value,
        purpose: purpose.value,
      },
    );
    dialog.value = "";
    calendarOpen.value = false;
    await router.push("/reservations");
  });
}
</script>
<template>
  <PageHeading
    title="公共资源"
    description="查看真实开放时段，预约邻里共享空间。"
    ><el-button v-if="manage" type="primary" :icon="Plus" @click="edit(null)"
      >新增资源</el-button
    ><router-link v-else to="/reservations"
      ><el-button>我的预约</el-button></router-link
    ></PageHeading
  ><VerifyHint />
  <form
    class="resource-filters"
    @submit.prevent="
      page = 1;
      reload();
    "
  >
    <el-input
      v-model="q"
      placeholder="搜索场地或资源"
      clearable
    /><el-date-picker
      v-model="date"
      value-format="YYYY-MM-DD"
      placeholder="使用日期"
      :clearable="false"
      aria-label="使用日期"
    /><el-input-number
      v-model="people"
      :min="1"
      :max="1000"
      aria-label="参加人数"
    /><el-button native-type="submit" :loading="loading">查询资源</el-button>
  </form>
  <el-alert
    v-if="actionError && !dialog && !calendarOpen"
    :title="actionError"
    type="error"
    :closable="false"
  /><LoadState :loading="loading" :error="error" @retry="reload"
    ><div v-if="data.items.length" class="activity-grid">
      <article
        v-for="item in data.items"
        :key="item.id"
        class="panel resource-card"
      >
        <div class="row-title">
          <span
            class="status-badge"
            :class="item.enabled ? 'approved' : 'cancelled'"
            >{{ item.enabled ? "开放预约" : "已停用" }}</span
          ><span class="muted">每段 {{ item.slotMinutes }} 分钟</span>
        </div>
        <h2>{{ item.name }}</h2>
        <p class="muted">
          {{ item.description || "共享空间，请遵守使用规则并保持整洁。" }}
        </p>
        <div class="activity-facts">
          <p>
            <el-icon><Location /></el-icon>{{ item.location }}
          </p>
          <p>
            <el-icon><Calendar /></el-icon>{{ item.openTime.slice(0, 5) }}–{{
              item.closeTime.slice(0, 5)
            }}
            · 可容纳 {{ item.peopleCapacity }} 人
          </p>
        </div>
        <div class="row-actions">
          <el-button
            type="primary"
            :disabled="!item.enabled && !manage"
            @click="calendar(item)"
            >查看时段</el-button
          ><el-button v-if="manage" link type="primary" @click="edit(item)"
            >编辑资源</el-button
          >
        </div>
      </article>
    </div>
    <el-empty
      v-else
      description="暂时没有符合人数条件的资源，请调整日期、人数或关键词。" /><el-pagination
      v-model:current-page="page"
      :total="data.total"
      :page-size="12"
      layout="total,prev,pager,next"
      @current-change="reload"
  /></LoadState>
  <el-dialog
    v-model="calendarOpen"
    :title="selected?.name + ' · 开放时段'"
    width="760px"
    :close-on-click-modal="!busy"
    :close-on-press-escape="!busy"
    :show-close="!busy"
    ><el-alert
      v-if="actionError && !dialog"
      :title="actionError"
      type="error"
      :closable="false"
    /><el-date-picker
      v-model="date"
      value-format="YYYY-MM-DD"
      :clearable="false"
      @change="loadSlots"
    />
    <p class="field-description">
      选择连续时段。满额时可申请候补，获得名额后须在 15 分钟内确认。
    </p>
    <el-skeleton v-if="slotsLoading" animated :rows="4" />
    <div v-else class="slot-grid">
      <button
        v-for="slot in slots"
        :key="slot.id"
        class="slot-button"
        :class="{
          selected: slotIds.includes(slot.id),
          full: slot.available <= 0,
        }"
        :disabled="
          slot.status === 'CLOSED' || shanghaiTime(slot.startsAt) <= Date.now()
        "
        @click="
          slotIds.includes(slot.id)
            ? slotIds.splice(slotIds.indexOf(slot.id), 1)
            : slotIds.push(slot.id)
        "
      >
        <strong>{{ timeRange(slot) }}</strong
        ><small>{{
          slot.status === "CLOSED"
            ? "已关闭"
            : shanghaiTime(slot.startsAt) <= Date.now()
              ? "已开始"
              : slot.available > 0
                ? `可约 ${slot.available} 组`
                : "已满 · 可候补"
        }}</small>
      </button>
    </div>
    <el-empty
      v-if="!slotsLoading && !slots.length"
      description="此日暂无开放时段。"
      :image-size="70"
    /><el-form v-if="resident" label-position="top" class="reservation-form"
      ><div class="form-columns">
        <el-form-item label="参加人数"
          ><el-input-number
            v-model="people"
            :min="1"
            :max="selected?.peopleCapacity || 1000" /></el-form-item
        ><el-form-item label="使用事由" required
          ><el-input
            v-model="purpose"
            placeholder="例如：家庭阅读分享"
            maxlength="300"
        /></el-form-item></div></el-form
    ><template #footer
      ><el-button :disabled="busy" @click="calendarOpen = false">关闭</el-button
      ><el-button
        v-if="manage"
        type="danger"
        plain
        :loading="busy"
        @click="
          dialog = 'close';
          reason = '';
          actionError = '';
        "
        >{{ slotIds.length ? "关闭所选时段" : "停用整个资源" }}</el-button
      ><el-button
        v-if="resident"
        type="primary"
        :disabled="!auth.verified || !slotIds.length"
        :loading="busy"
        @click="prepareBooking"
        >{{ full ? "申请候补" : "确认预约" }}</el-button
      ></template
    ></el-dialog
  >
  <ActionDialog
    :model-value="!!dialog"
    :title="
      dialog === 'resource'
        ? editId
          ? '编辑资源'
          : '新增资源'
        : dialog === 'close'
          ? '确认关闭范围'
          : dialog === 'waitlist'
            ? '确认候补申请'
            : '确认预约信息'
    "
    :busy="busy"
    :error="actionError"
    @update:model-value="!$event && (dialog = '')"
    @submit="save"
    ><el-form v-if="dialog === 'resource'" label-position="top"
      ><el-form-item label="资源名称" required
        ><el-input v-model="form.name" maxlength="120" /></el-form-item
      ><el-form-item label="位置" required
        ><el-input v-model="form.location" maxlength="200" /></el-form-item
      ><el-form-item label="使用说明"
        ><el-input
          v-model="form.description"
          type="textarea"
          :rows="3"
          maxlength="3000"
      /></el-form-item>
      <div class="form-columns">
        <el-form-item label="可容纳人数"
          ><el-input-number
            v-model="form.peopleCapacity"
            :min="1"
            :max="1000" /></el-form-item
        ><el-form-item label="每时段可预约组数"
          ><el-input-number
            v-model="form.capacity"
            :min="1"
            :max="100" /></el-form-item
        ><el-form-item label="时段长度"
          ><el-select v-model="form.slotMinutes"
            ><el-option :value="30" label="30 分钟" /><el-option
              :value="60"
              label="60 分钟" /></el-select></el-form-item
        ><el-form-item label="启用资源"
          ><el-switch v-model="form.enabled" /></el-form-item
        ><el-form-item label="开放时间"
          ><el-time-select
            v-model="form.openTime"
            start="00:00"
            step="00:30"
            end="23:30" /></el-form-item
        ><el-form-item label="关闭时间"
          ><el-time-select
            v-model="form.closeTime"
            start="00:30"
            step="00:30"
            end="23:30"
        /></el-form-item>
      </div>
      <p class="field-description">
        已有未来日历后，时段长度与组数不可直接变更。
      </p></el-form
    ><template v-else
      ><div class="soft-notice">
        <strong>{{ selected?.name }}</strong>
        <p>
          {{ date }} ·
          {{
            slotIds.length ? chosen.map(timeRange).join("，") : "全部未来时段"
          }}
        </p>
        <p v-if="dialog !== 'close'">{{ people }} 人 · {{ purpose }}</p>
      </div>
      <el-form v-if="dialog === 'close'" label-position="top"
        ><el-form-item label="关闭原因" required
          ><el-input
            v-model="reason"
            type="textarea"
            :rows="3"
            maxlength="1000"
        /></el-form-item>
        <p class="field-description">
          受影响的预约与候补会取消，相关居民将收到通知。
        </p></el-form
      >
      <p v-else class="field-description">
        {{
          dialog === "waitlist"
            ? "此操作加入候补队列，不代表预约成功。名额释放后会通知你确认。"
            : "提交时会再次核对名额，以返回的预约记录为准。"
        }}
      </p></template
    ></ActionDialog
  >
</template>
