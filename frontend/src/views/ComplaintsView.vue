<script setup lang="ts">
import { computed, reactive, ref } from "vue";
import { Plus, Search } from "@element-plus/icons-vue";
import { ElMessage } from "element-plus";
import { get, post, errorMessage } from "../api";
import { useAuth } from "../stores/auth";
import { useLoad } from "../composables/useLoad";
import type { Complaint } from "../types";
import { dateTime } from "../domain";
import PageHeading from "../components/PageHeading.vue";
import LoadState from "../components/LoadState.vue";
import StatusBadge from "../components/StatusBadge.vue";
import VerifyHint from "../components/VerifyHint.vue";
import ComplaintHistory from "../components/ComplaintHistory.vue";
const auth = useAuth(),
  items = ref<Complaint[]>([]),
  q = ref(""),
  status = ref(""),
  dialog = ref(false),
  selected = ref<Complaint | null>(null),
  busy = ref(false),
  formError = ref(""),
  page = ref(1);
const form = reactive({ title: "", content: "", reply: "" }),
  isAdmin = computed(() => auth.user?.role === "ADMIN");
const { loading, error, reload } = useLoad(async () => {
  items.value = await get<Complaint[]>("/complaints", {
    q: q.value,
    status: status.value,
  });
  page.value = 1;
});
function open(item: Complaint | null) {
  selected.value = item;
  formError.value = "";
  Object.assign(form, { title: "", content: "", reply: "" });
  dialog.value = true;
}
async function submit(action = "create") {
  formError.value = "";
  if (action === "create" && (!form.title.trim() || !form.content.trim())) {
    formError.value = "请填写标题和具体内容。";
    return;
  }
  if (action === "reply" && !form.reply.trim()) {
    formError.value = "请填写办结回复。";
    return;
  }
  busy.value = true;
  try {
    if (action === "create")
      await post("/complaints", { title: form.title, content: form.content });
    else
      selected.value = await post<Complaint>(
        `/complaints/${selected.value?.id}/${action}`,
        action === "reply" ? { reply: form.reply } : {},
      );
    ElMessage.success("操作已完成。");
    if (action === "create" || action === "reply") dialog.value = false;
    await reload();
  } catch (e) {
    formError.value = errorMessage(e);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <PageHeading
    title="投诉建议"
    :description="
      isAdmin
        ? '认真受理，及时回复，让沟通形成闭环。'
        : '社区的每一点改善，都可以从你的建议开始。'
    "
    ><el-button
      v-if="!isAdmin"
      type="primary"
      :icon="Plus"
      :disabled="!auth.verified"
      @click="open(null)"
      >提交投诉建议</el-button
    ></PageHeading
  ><VerifyHint />
  <form class="filter-bar" @submit.prevent="reload">
    <el-input
      v-model="q"
      :prefix-icon="Search"
      placeholder="搜索标题或内容"
      clearable
      aria-label="搜索投诉建议"
    /><el-select
      v-model="status"
      clearable
      placeholder="全部状态"
      aria-label="投诉状态"
      @change="reload"
      ><el-option label="待受理" value="PENDING" /><el-option
        label="处理中"
        value="PROCESSING" /><el-option
        label="已办结"
        value="CLOSED" /></el-select
    ><el-button native-type="submit" :loading="loading">查询</el-button>
  </form>
  <LoadState :loading="loading" :error="error" @retry="reload"
    ><section class="panel list-panel">
      <el-empty
        v-if="!items.length"
        description="暂无投诉建议。关于社区生活的想法，欢迎告诉我们。"
      /><button
        v-for="item in items.slice((page - 1) * 12, page * 12)"
        :key="item.id"
        class="content-row"
        @click="open(item)"
      >
        <div class="row-title">
          <h3>{{ item.title }}</h3>
          <span v-if="item.status === 'PENDING'" class="status-badge pending"
            >待受理</span
          ><StatusBadge v-else :status="item.status" />
        </div>
        <p class="list-description">{{ item.content }}</p>
        <div class="row-meta">
          <span>{{ dateTime(item.createdAt) }}</span
          ><span v-if="isAdmin">{{ item.residentName }}</span
          ><span v-if="item.reply">物业已回复</span>
        </div></button
      ><el-pagination
        v-if="items.length > 12"
        v-model:current-page="page"
        :total="items.length"
        :page-size="12"
        layout="prev,pager,next"
      /></section></LoadState
  ><el-dialog
    v-model="dialog"
    :title="selected ? '投诉建议详情' : '提交投诉建议'"
    width="600px"
    :close-on-click-modal="!busy"
    :close-on-press-escape="!busy"
    :show-close="!busy"
    ><el-alert
      v-if="formError"
      :title="formError"
      type="error"
      :closable="false"
    /><template v-if="selected"
      ><h3>{{ selected.title }}</h3>
      <p class="muted">
        {{ selected.residentName }} · {{ dateTime(selected.createdAt) }}
      </p>
      <p class="prose-text">{{ selected.content }}</p>
      <div v-if="selected.reply" class="soft-notice">
        <strong>物业回复</strong>
        <p class="prose-text">{{ selected.reply }}</p>
        <small>{{ dateTime(selected.closedAt) }}</small>
      </div>
      <el-form
        v-if="isAdmin && selected.status === 'PROCESSING'"
        label-position="top"
        ><el-form-item label="办结回复" required
          ><el-input
            v-model="form.reply"
            type="textarea"
            :rows="5"
            maxlength="3000"
            placeholder="请说明处理情况与结果" /></el-form-item></el-form
      ><ComplaintHistory
        :key="selected.id"
        :id="selected.id"
        :status="selected.status" /></template
    ><el-form v-else label-position="top"
      ><el-form-item label="标题" required
        ><el-input
          v-model="form.title"
          placeholder="用一句话概括你的诉求"
          maxlength="120" /></el-form-item
      ><el-form-item label="具体内容" required
        ><el-input
          v-model="form.content"
          type="textarea"
          :rows="6"
          maxlength="3000"
          show-word-limit
          placeholder="请描述具体情况，以及你期望的改进。"
      /></el-form-item>
      <p class="muted">内容仅本人和管理员可见。</p></el-form
    ><template #footer
      ><el-button :disabled="busy" @click="dialog = false">关闭</el-button
      ><el-button
        v-if="!selected"
        type="primary"
        :loading="busy"
        @click="submit()"
        >提交</el-button
      ><el-button
        v-else-if="isAdmin && selected.status === 'PENDING'"
        type="primary"
        :loading="busy"
        @click="submit('accept')"
        >受理诉求</el-button
      ><el-button
        v-else-if="isAdmin && selected.status === 'PROCESSING'"
        type="primary"
        :loading="busy"
        @click="submit('reply')"
        >回复并办结</el-button
      ></template
    ></el-dialog
  >
</template>
