<script setup lang="ts">
import { computed, reactive, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import { api, get, post, errorMessage } from "../api";
import { useAuth } from "../stores/auth";
import { hasPermission } from "../permissions";
import { useLoad } from "../composables/useLoad";
import { categories, dateTime, repairActions, repairStatuses } from "../domain";
import type { RepairDetail, Staff, Category } from "../types";
import PageHeading from "../components/PageHeading.vue";
import StatusBadge from "../components/StatusBadge.vue";
import LoadState from "../components/LoadState.vue";
import ActionDialog from "../components/ActionDialog.vue";
const route = useRoute(),
  router = useRouter(),
  auth = useAuth(),
  repair = ref<RepairDetail | null>(null),
  staff = ref<Staff[]>([]),
  dialog = ref(""),
  busy = ref(false),
  formError = ref("");
const form = reactive({
  reason: "",
  note: "",
  comment: "",
  score: 5,
  assigneeId: undefined as number | undefined,
  category: "OTHER" as Category,
  priority: "NORMAL",
});
const labels: Record<string, string> = {
  assign: "分派 / 改派",
  start: "开始处理",
  resolve: "提交处理结果",
  confirm: "确认完成",
  return: "退回继续处理",
  cancel: "撤销报修",
  rate: "评价服务",
  priority: "调整优先级",
  pause: "暂停计时",
  resume: "恢复计时",
};
const { loading, error, reload } = useLoad(async () => {
  repair.value = await get<RepairDetail>(`/repairs/${route.params.id}`);
  if (hasPermission(auth.user, "DISPATCH"))
    staff.value = await get<Staff[]>("/staff");
});
const similar = ref<
    {
      id: number;
      title: string;
      reason: string;
      mode?: string;
      similarity?: number;
    }[]
  >([]),
  semanticConsent = ref(false);
const dispatch = computed(() => hasPermission(auth.user, "DISPATCH"));
const actions = computed(() => {
  if (!repair.value) return [];
  const actions = repairActions(auth.user, repair.value);
  if (!["COMPLETED", "CANCELLED"].includes(repair.value.status)) {
    if (dispatch.value) actions.push("priority");
    if (dispatch.value || auth.user?.id === repair.value.assigneeId)
      actions.push(repair.value.pausedAt ? "resume" : "pause");
  }
  return actions;
});
async function findSimilar(semantic = false) {
  busy.value = true;
  formError.value = "";
  try {
    const path = `/repairs/${repair.value?.id}/similar`;
    similar.value = semantic
      ? (await api.post(path, { consent: true }, { timeout: 65000 })).data
      : await get(path);
    semanticConsent.value = false;
    if (!similar.value.length) ElMessage.info("暂无近 30 天的相关候选。");
  } catch (e) {
    formError.value = errorMessage(e);
  } finally {
    busy.value = false;
  }
}
const eligibleStaff = computed(() =>
  staff.value.filter((s) => s.enabled && s.skills.includes(form.category)),
);
function open(action: string) {
  dialog.value = action;
  formError.value = "";
  Object.assign(form, {
    reason: "",
    note: "",
    comment: "",
    score: 5,
    assigneeId: repair.value?.assigneeId || undefined,
    category: repair.value?.category || "OTHER",
    priority: repair.value?.priority || "NORMAL",
  });
}
async function submit() {
  if (!repair.value) return;
  formError.value = "";
  const action = dialog.value;
  if (action === "assign" && (!form.assigneeId || !form.reason.trim())) {
    formError.value = "请选择处理人员，并填写分派或改派原因。";
    return;
  }
  if (["priority", "pause", "resume"].includes(action) && !form.reason.trim()) {
    formError.value = "请填写本次调整或暂停/恢复的原因。";
    return;
  }
  if (action === "return" && !form.reason.trim()) {
    formError.value = "请说明问题仍未解决的情况。";
    return;
  }
  if (action === "resolve" && !form.note.trim()) {
    formError.value = "请填写处理结果。";
    return;
  }
  const payload = ["priority", "pause", "resume"].includes(action)
    ? { priority: form.priority, reason: form.reason }
    : action === "assign"
      ? {
          assigneeId: form.assigneeId,
          category: form.category,
          reason: form.reason,
        }
      : action === "resolve"
        ? { note: form.note }
        : action === "return"
          ? { reason: form.reason }
          : action === "rate"
            ? { score: form.score, comment: form.comment }
            : {};
  busy.value = true;
  try {
    await post(`/repairs/${repair.value.id}/${action}`, payload);
    repair.value = await get<RepairDetail>(`/repairs/${repair.value.id}`);
    dialog.value = "";
    ElMessage.success("操作已完成。");
  } catch (e) {
    formError.value = errorMessage(e);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <PageHeading title="工单详情" description="查看处理进度、沟通结果和服务记录。"
    ><el-button @click="router.push('/repairs')"
      >返回工单</el-button
    ></PageHeading
  ><LoadState :loading="loading" :error="error" @retry="reload"
    ><template v-if="repair"
      ><div class="detail-grid">
        <section class="panel detail-main">
          <div class="detail-title">
            <span class="muted"
              >工单 #{{ String(repair.id).padStart(4, "0") }}</span
            ><StatusBadge :status="repair.status" />
          </div>
          <h2>{{ repair.title }}</h2>
          <el-alert
            v-if="repair.pausedAt"
            title="工单已暂停计时，继续处理前请先恢复。"
            type="warning"
            :closable="false"
          /><el-alert
            v-if="formError && !dialog"
            :title="formError"
            type="error"
            :closable="false"
          />
          <div class="detail-meta">
            <div v-if="repair.dueAt">
              <span>处理时限</span
              ><strong
                >{{ dateTime(repair.dueAt) }} ·
                {{ repair.priority === "URGENT" ? "紧急" : "普通" }}</strong
              >
            </div>
            <div v-if="repair.elapsedSeconds !== undefined">
              <span>自然 / 工作时段耗时</span
              ><strong
                >{{ (repair.elapsedSeconds / 3600).toFixed(1) }} /
                {{
                  ((repair.workingSeconds || 0) / 3600).toFixed(1)
                }}
                小时</strong
              >
            </div>
            <div>
              <span>报修类别</span
              ><strong>{{ categories[repair.category] }}</strong>
            </div>
            <div>
              <span>具体位置</span><strong>{{ repair.location }}</strong>
            </div>
            <div>
              <span>申请居民</span><strong>{{ repair.residentName }}</strong>
            </div>
            <div>
              <span>处理人员</span
              ><strong>{{ repair.assigneeName || "等待物业安排" }}</strong>
            </div>
            <div>
              <span>提交时间</span
              ><strong>{{ dateTime(repair.createdAt) }}</strong>
            </div>
            <div>
              <span>完成时间</span
              ><strong>{{ dateTime(repair.completedAt) }}</strong>
            </div>
          </div>
          <h3>问题描述</h3>
          <p class="prose-text">{{ repair.description }}</p>
          <div v-if="repair.attachments?.length" class="detail-images">
            <el-image
              v-for="image in repair.attachments"
              :key="image.id"
              :src="image.url"
              :alt="image.name"
              fit="cover"
              :preview-src-list="repair.attachments.map((a) => a.url)"
              preview-teleported
            />
          </div>
          <div v-if="repair.assignmentReason" class="soft-notice">
            <strong>分派依据</strong>
            <p>{{ repair.assignmentReason }}</p>
          </div>
          <div v-if="dispatch" class="similar-records">
            <el-button :loading="busy" @click="findSimilar(false)"
              >检查相似报事</el-button
            ><el-button
              :disabled="busy"
              @click="
                semanticConsent = true;
                formError = '';
              "
              >语义辅助匹配</el-button
            ><router-link
              v-for="item in similar"
              :key="item.id"
              :to="`/repairs/${item.id}`"
              class="linked-record"
              ><span
                >#{{ item.id }} {{ item.title
                }}<small
                  >{{
                    item.mode === "EMBEDDING"
                      ? "语义辅助排序 · "
                      : "本地规则 · "
                  }}{{ item.reason }}</small
                ></span
              ></router-link
            ><router-link
              v-if="similar.length"
              to="/operations"
              class="inline-link"
              >由调度人员核对后关联公共事件 →</router-link
            >
          </div>
          <div v-if="actions.length" class="detail-actions">
            <el-button
              v-for="(action, index) in actions"
              :key="action"
              :type="index === 0 && action !== 'cancel' ? 'primary' : 'default'"
              @click="open(action)"
              >{{ labels[action] }}</el-button
            >
          </div>
          <div v-if="repair.rating" class="rating-result">
            <h3>本次服务评价</h3>
            <el-rate :model-value="repair.rating.score" disabled />
            <p class="prose-text">
              {{ repair.rating.comment || "居民未填写文字评价。" }}
            </p>
            <small class="muted">{{ dateTime(repair.rating.createdAt) }}</small>
          </div>
        </section>
        <aside class="panel timeline-panel">
          <h2>处理时间线</h2>
          <el-timeline
            ><el-timeline-item
              v-for="(item, index) in repair.history"
              :key="item.id"
              :timestamp="dateTime(item.createdAt)"
              :color="
                index === repair.history.length - 1 ? '#087f70' : '#cbd9d5'
              "
              ><strong>{{
                repairStatuses[item.toStatus as keyof typeof repairStatuses] ||
                item.toStatus
              }}</strong>
              <p class="timeline-note">{{ item.note }}</p>
              <small class="muted">{{
                item.actorName
              }}</small></el-timeline-item
            ></el-timeline
          >
        </aside>
      </div></template
    ></LoadState
  >
  <el-dialog
    :model-value="!!dialog"
    :title="labels[dialog]"
    width="520px"
    :close-on-click-modal="!busy"
    :close-on-press-escape="!busy"
    :show-close="!busy"
    @close="!busy && (dialog = '')"
    ><el-alert
      v-if="formError"
      :title="formError"
      type="error"
      :closable="false"
    /><el-form label-position="top" @submit.prevent="submit"
      ><template v-if="['priority', 'pause', 'resume'].includes(dialog)"
        ><el-form-item v-if="dialog === 'priority'" label="优先级"
          ><el-radio-group v-model="form.priority"
            ><el-radio value="NORMAL">普通</el-radio
            ><el-radio value="URGENT">紧急</el-radio></el-radio-group
          ></el-form-item
        ><el-form-item label="原因" required
          ><el-input
            v-model="form.reason"
            type="textarea"
            :rows="4"
            maxlength="1000"
            placeholder="记录调整依据，便于后续追溯" /></el-form-item></template
      ><template v-if="dialog === 'assign'"
        ><el-form-item label="报修类别" required
          ><el-select
            v-model="form.category"
            @change="form.assigneeId = undefined"
            ><el-option
              v-for="(label, value) in categories"
              :key="value"
              :label="label"
              :value="value" /></el-select></el-form-item
        ><el-form-item label="处理人员" required
          ><el-select
            v-model="form.assigneeId"
            placeholder="选择符合技能的工作人员"
            ><el-option
              v-for="person in eligibleStaff"
              :key="person.id"
              :label="person.displayName"
              :value="person.id" /></el-select
          ><small v-if="!eligibleStaff.length" class="muted"
            >该类别暂无启用的工作人员，请先维护人员技能。</small
          ></el-form-item
        ><el-form-item label="分派 / 改派原因" required
          ><el-input
            v-model="form.reason"
            type="textarea"
            :rows="3"
            maxlength="500"
            placeholder="请记录本次安排的原因" /></el-form-item></template
      ><el-form-item v-if="dialog === 'resolve'" label="处理结果" required
        ><el-input
          v-model="form.note"
          type="textarea"
          :rows="5"
          maxlength="2000"
          placeholder="请说明问题原因、处理方式及结果" /></el-form-item
      ><el-form-item v-if="dialog === 'return'" label="退回原因" required
        ><el-input
          v-model="form.reason"
          type="textarea"
          :rows="4"
          maxlength="1000"
          placeholder="请说明还有哪些问题未解决" /></el-form-item
      ><template v-if="dialog === 'rate'"
        ><el-form-item label="服务评分"
          ><el-rate
            v-model="form.score"
            :texts="['很不满意', '不满意', '一般', '满意', '非常满意']"
            show-text /></el-form-item
        ><el-form-item label="评价内容（选填）"
          ><el-input
            v-model="form.comment"
            type="textarea"
            :rows="4"
            maxlength="1000"
            placeholder="你的反馈会帮助我们改进社区服务"
        /></el-form-item>
        <p class="muted">评价提交后不可修改，请确认后提交。</p></template
      >
      <p v-if="dialog === 'start'">开始处理后，居民将收到进度通知。</p>
      <p v-if="dialog === 'confirm'">
        确认问题已经解决后，工单将完成，并可评价本次服务。
      </p>
      <p v-if="dialog === 'cancel'">
        撤销后本工单将停止处理，历史记录会保留。
      </p></el-form
    ><template #footer
      ><el-button :disabled="busy" @click="dialog = ''">暂不操作</el-button
      ><el-button
        type="primary"
        :loading="busy"
        :disabled="dialog === 'rate' && !form.score"
        @click="submit"
        >确认{{ labels[dialog] }}</el-button
      ></template
    ></el-dialog
  ><ActionDialog
    v-model="semanticConsent"
    title="语义辅助匹配 · 本次授权"
    :busy="busy"
    :error="formError"
    confirm-text="允许本次匹配"
    @submit="findSimilar(true)"
    ><p class="prose-text">
      本次将向管理员配置的语义模型发送当前工单及最多两条候选工单的标题和问题说明，用于比较描述是否相关。不附带账号资料、附件或整张工单数据。请先核对标题和问题说明中的文字适合用于本次辅助匹配。
    </p>
    <p class="field-description">
      匹配结果需要调度人员核对，不会自动关联事件或改派工单。未配置模型或调用失败时返回本地规则结果。
    </p></ActionDialog
  >
</template>
