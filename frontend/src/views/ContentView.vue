<script setup lang="ts">
import { computed, reactive, ref } from "vue";
import { useRoute } from "vue-router";
import { Plus, Search } from "@element-plus/icons-vue";
import { ElMessage } from "element-plus";
import { get, post, put, errorMessage } from "../api";
import { useAuth } from "../stores/auth";
import { useLoad } from "../composables/useLoad";
import type { Announcement, Knowledge } from "../types";
import { dateTime } from "../domain";
import PageHeading from "../components/PageHeading.vue";
import LoadState from "../components/LoadState.vue";
import StatusBadge from "../components/StatusBadge.vue";
const props = defineProps<{ kind: "announcements" | "knowledge" }>(),
  auth = useAuth(),
  route = useRoute();
const knowledge = computed(() => props.kind === "knowledge"),
  admin = computed(() => auth.user?.role === "ADMIN"),
  title = computed(() => (knowledge.value ? "知识库管理" : "社区公告"));
const items = ref<(Announcement & Partial<Knowledge>)[]>([]),
  q = ref(""),
  selected = ref<(Announcement & Partial<Knowledge>) | null>(null),
  dialog = ref(false),
  editing = ref(false),
  busy = ref(false),
  formError = ref(""),
  page = ref(1);
const form = reactive({
  title: "",
  content: "",
  keywords: "",
  pinned: false,
  status: "DRAFT",
  scope: "全社区",
  validFrom: null as string | null,
  validUntil: null as string | null,
});
const revisionOpen = ref(false),
  revisions = ref<Knowledge[]>([]);
const { loading, error, reload } = useLoad(async () => {
  items.value = await get(`/${props.kind}`, { q: q.value });
  page.value = 1;
  if (route.query.id && !dialog.value) {
    const item = items.value.find((a) => a.id === Number(route.query.id));
    if (item) open(item, false);
  }
});
function open(item: typeof selected.value, edit: boolean) {
  selected.value = item;
  editing.value = edit;
  formError.value = "";
  Object.assign(form, {
    title: item?.title || "",
    content: item?.content || "",
    keywords: item?.keywords || "",
    pinned: item?.pinned || false,
    status: item?.status || "DRAFT",
    scope: item?.scope || "全社区",
    validFrom: item?.validFrom || null,
    validUntil: item?.validUntil || null,
  });
  dialog.value = true;
}
async function save() {
  formError.value = "";
  if (!form.title.trim() || !form.content.trim()) {
    formError.value = "请填写标题和正文。";
    return;
  }
  busy.value = true;
  const payload = knowledge.value
    ? {
        title: form.title,
        content: form.content,
        keywords: form.keywords,
        status: form.status,
        scope: form.scope,
        validFrom: form.validFrom,
        validUntil: form.validUntil,
      }
    : {
        title: form.title,
        content: form.content,
        pinned: form.pinned,
        status: form.status,
      };
  try {
    if (selected.value)
      await put(`/${props.kind}/${selected.value.id}`, payload);
    else await post(`/${props.kind}`, payload);
    dialog.value = false;
    ElMessage.success("内容已保存。");
    await reload();
  } catch (e) {
    formError.value = errorMessage(e);
  } finally {
    busy.value = false;
  }
}
async function showRevisions(item: Knowledge) {
  busy.value = true;
  formError.value = "";
  try {
    revisions.value = await get<Knowledge[]>(`/knowledge/${item.id}/revisions`);
    revisionOpen.value = true;
  } catch (e) {
    formError.value = errorMessage(e);
  } finally {
    busy.value = false;
  }
}
const rebuildKeys = new Map<number, string>();
async function indexKnowledge(item: Knowledge, rebuild = false) {
  busy.value = true;
  formError.value = "";
  try {
    if (rebuild && !rebuildKeys.has(item.id))
      rebuildKeys.set(item.id, crypto.randomUUID());
    const result = await post<{ message: string }>(
      `/knowledge/${item.id}/${rebuild ? "reindex" : "index"}`,
      rebuild ? { requestKey: rebuildKeys.get(item.id) } : {},
    );
    if (rebuild) rebuildKeys.delete(item.id);
    ElMessage.success(result.message);
  } catch (e) {
    formError.value = errorMessage(e);
  } finally {
    busy.value = false;
  }
}
async function importFile(event: Event) {
  const input = event.target as HTMLInputElement,
    file = input.files?.[0];
  if (!file) return;
  busy.value = true;
  formError.value = "";
  try {
    if (file.size > 1024 * 1024 || !/\.(txt|md)$/i.test(file.name))
      throw new Error("请选择不超过 1 MB 的 UTF-8 文本或 Markdown 文件。");
    const payload = new FormData();
    payload.append("file", file);
    await post("/knowledge/import", payload);
    await reload();
    ElMessage.success("文档已导入草稿，请核对内容并发布。");
  } catch (e) {
    formError.value = errorMessage(e);
  } finally {
    busy.value = false;
    input.value = "";
  }
}
</script>
<template>
  <PageHeading
    :title="title"
    :description="
      knowledge
        ? '维护可靠的办事资料，为社区问答提供依据。'
        : '重要安排与身边新消息，都在这里。'
    "
    ><label v-if="admin && knowledge" class="file-button"
      ><input
        type="file"
        accept=".txt,.md"
        :disabled="busy"
        @change="importFile"
      />导入文档</label
    ><el-button
      v-if="admin"
      type="primary"
      :icon="Plus"
      @click="open(null, true)"
      >{{ knowledge ? "新增知识条目" : "新建公告" }}</el-button
    ></PageHeading
  ><el-alert
    v-if="formError && !dialog"
    :title="formError"
    type="error"
    :closable="false"
  />
  <form class="filter-bar" @submit.prevent="reload">
    <el-input
      v-model="q"
      :prefix-icon="Search"
      :placeholder="knowledge ? '搜索办事资料' : '搜索公告'"
      clearable
      aria-label="搜索内容"
    /><el-button native-type="submit" :loading="loading">查询</el-button>
  </form>
  <LoadState :loading="loading" :error="error" @retry="reload"
    ><section class="panel list-panel">
      <el-empty
        v-if="!items.length"
        :description="
          knowledge
            ? '暂无知识条目，添加社区 FAQ 或办事指南后即可用于问答。'
            : '暂无公告，新的社区消息会在这里发布。'
        "
      />
      <article
        v-for="item in items.slice((page - 1) * 12, page * 12)"
        :key="item.id"
        class="content-article"
      >
        <button class="content-row" @click="open(item, false)">
          <div class="row-title">
            <h3>
              <span v-if="item.pinned" class="pinned-label">置顶</span
              >{{ item.title }}
            </h3>
            <StatusBadge v-if="admin" :status="item.status" />
          </div>
          <p class="list-description">{{ item.content }}</p>
          <div class="row-meta">
            <span>{{ dateTime(item.createdAt) }}</span
            ><span v-if="knowledge"
              >v{{ item.version || 1 }} · {{ item.scope || "全社区" }} ·
              {{ item.keywords }}</span
            >
          </div></button
        ><el-button
          v-if="admin"
          class="article-edit"
          link
          type="primary"
          @click="open(item, true)"
          >编辑{{ knowledge ? "条目" : "公告" }}</el-button
        ><template v-if="admin && knowledge"
          ><el-button
            link
            type="primary"
            :loading="busy"
            @click="showRevisions(item as Knowledge)"
            >版本记录</el-button
          ><el-button
            link
            type="primary"
            :loading="busy"
            @click="indexKnowledge(item as Knowledge)"
            >继续同步索引</el-button
          ><el-button
            link
            :loading="busy"
            @click="indexKnowledge(item as Knowledge, true)"
            >重新建立索引</el-button
          ></template
        >
      </article>
      <el-pagination
        v-if="items.length > 12"
        v-model:current-page="page"
        :total="items.length"
        :page-size="12"
        layout="prev,pager,next"
      /></section></LoadState
  ><el-dialog
    v-model="dialog"
    :title="
      editing
        ? (selected ? '编辑' : '新建') + (knowledge ? '知识条目' : '公告')
        : knowledge
          ? '知识条目'
          : '公告详情'
    "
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
      ><el-form-item label="标题" required
        ><el-input v-model="form.title" maxlength="120" /></el-form-item
      ><el-form-item v-if="knowledge" label="关键词"
        ><el-input
          v-model="form.keywords"
          maxlength="400"
          placeholder="例如：报修 水电 漏水；用空格分隔" /></el-form-item
      ><el-form-item label="正文" required
        ><el-input
          v-model="form.content"
          type="textarea"
          :rows="10"
          maxlength="10000"
          show-word-limit /></el-form-item
      ><template v-if="knowledge"
        ><el-form-item label="适用范围"
          ><el-input
            v-model="form.scope"
            maxlength="200"
            placeholder="例如：全社区 / 业主服务"
        /></el-form-item>
        <div class="form-columns">
          <el-form-item label="生效时间（留空立即）"
            ><el-date-picker
              v-model="form.validFrom"
              type="datetime"
              value-format="YYYY-MM-DDTHH:mm:ss" /></el-form-item
          ><el-form-item label="失效时间（留空长期）"
            ><el-date-picker
              v-model="form.validUntil"
              type="datetime"
              value-format="YYYY-MM-DDTHH:mm:ss"
          /></el-form-item>
        </div>
        <p class="field-description">
          过期或撤回为草稿的资料不会进入问答来源；每次编辑保留版本快照。
        </p></template
      >
      <div class="form-columns">
        <el-form-item label="发布状态"
          ><el-select v-model="form.status"
            ><el-option label="草稿" value="DRAFT" /><el-option
              label="已发布"
              value="PUBLISHED" /><el-option
              v-if="!knowledge"
              label="已撤下"
              value="WITHDRAWN" /></el-select></el-form-item
        ><el-form-item v-if="!knowledge" label="置顶公告"
          ><el-switch v-model="form.pinned"
        /></el-form-item></div
    ></el-form>
    <article v-else-if="selected" class="reading-content">
      <h2>{{ selected.title }}</h2>
      <p class="muted">{{ dateTime(selected.createdAt) }}</p>
      <p class="prose-text">{{ selected.content }}</p>
    </article>
    <template #footer
      ><el-button :disabled="busy" @click="dialog = false">关闭</el-button
      ><el-button v-if="editing" type="primary" :loading="busy" @click="save"
        >保存{{ form.status === "PUBLISHED" ? "并发布" : "" }}</el-button
      ><el-button v-else-if="admin" type="primary" @click="editing = true"
        >编辑内容</el-button
      ></template
    ></el-dialog
  ><el-dialog v-model="revisionOpen" title="知识版本记录" width="760px"
    ><el-empty
      v-if="!revisions.length"
      description="暂无历史版本。"
    /><el-collapse
      ><el-collapse-item
        v-for="(item, index) in revisions"
        :key="index"
        :title="`v${item.version || index + 1} · ${item.title} · ${dateTime(item.updatedAt || item.createdAt)}`"
        ><p>
          {{ item.scope || "全社区" }} ·
          {{ item.validFrom ? dateTime(item.validFrom) : "立即生效" }} 至
          {{ item.validUntil ? dateTime(item.validUntil) : "长期有效" }}
        </p>
        <p class="prose-text">{{ item.content }}</p></el-collapse-item
      ></el-collapse
    ></el-dialog
  >
</template>
