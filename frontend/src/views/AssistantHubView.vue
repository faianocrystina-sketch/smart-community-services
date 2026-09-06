<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref, watch } from "vue";
import {
  Service,
  Promotion,
  Reading,
  ArrowRight,
  Plus,
  Picture,
  Delete,
  Refresh,
  Check,
} from "@element-plus/icons-vue";
import { api, get, post, errorMessage } from "../api";
import { useAuth } from "../stores/auth";
import { hasPermission } from "../permissions";
import { useLoad } from "../composables/useLoad";
import { useAction } from "../composables/useAction";
import { dateTime, shanghaiTime } from "../domain";
import type { Attachment, Knowledge } from "../types";
import type { Slot } from "../types-v2";
import type { Comparison } from "../types-billing";
import BillComparisonPanel from "../components/BillComparisonPanel.vue";
import PageHeading from "../components/PageHeading.vue";
import ActionDialog from "../components/ActionDialog.vue";
import AssistantRunsPanel from "../components/AssistantRunsPanel.vue";
interface Capability {
  configured: boolean;
  model?: string;
}
interface Draft {
  id: number;
  kind: "REPAIR" | "RESERVATION" | "BILL_DISPUTE";
  payload: Record<string, any>;
  version: number;
  status: string;
  expiresAt: string;
  result: Record<string, any> | null;
  display?: { resourceName: string; slots: Slot[] };
}
interface Option {
  label: string;
  description: string;
  kind: Draft["kind"];
  payload: Record<string, any>;
}
interface Reply {
  sessionId: number;
  reply: string;
  mode: string;
  intent: string;
  missingFields: string[];
  sources: Knowledge[];
  options: Option[];
  draft: Draft | null;
  context: Record<string, any>;
  imageNotice?: string;
  comparison?: Comparison;
  records?: { id: number; title: string; status: string; url: string }[];
}
interface Conversation {
  id: number;
  title: string;
  createdAt: string;
  updatedAt: string;
}
interface Message {
  id: number;
  role: string;
  content: string;
  result: Reply | null;
  createdAt: string;
}
const auth = useAuth(),
  question = ref(""),
  sending = ref(false),
  uploading = ref(false),
  messageError = ref(""),
  consent = ref(false),
  sessionId = ref<number | undefined>(),
  messages = ref<Message[]>([]),
  attachments = ref<Attachment[]>([]),
  conversations = ref<Conversation[]>([]),
  capabilities = ref<Record<string, Capability>>({}),
  selectedSource = ref<Knowledge | null>(null),
  selectedDraft = ref<Draft | null>(null),
  draftSummary = ref(""),
  draftSummaries = ref<Record<number, string>>({}),
  conversationElement = ref<HTMLElement | null>(null),
  providerResult = ref(""),
  testing = ref(""),
  showRuns = ref(false);
let controller: AbortController | null = null;
const storageKey = `linli.assistant.compose.${auth.user?.id}`;
try {
  const saved = JSON.parse(sessionStorage.getItem(storageKey) || "null");
  if (saved) {
    question.value = String(saved.question || "");
    attachments.value = saved.attachments || [];
  }
} catch {
  /* Invalid local drafts are ignored. */
}
watch(
  [question, attachments],
  () =>
    sessionStorage.setItem(
      storageKey,
      JSON.stringify({
        question: question.value,
        attachments: attachments.value,
      }),
    ),
  { deep: true },
);
const { busy, actionError, execute } = useAction(),
  { loading, error, reload } = useLoad(async () => {
    [capabilities.value, conversations.value] = await Promise.all([
      get<Record<string, Capability>>("/assistant/capabilities"),
      get<Conversation[]>("/assistant/conversations"),
    ]);
  });
const modeLabels: Record<string, string> = {
  MODEL: "模型建议",
  VISION_MODEL: "视觉模型建议",
  RULES: "规则处理 · 实时查询",
  RETRIEVAL: "知识库检索结果",
  NO_RESULT: "暂无相关资料",
};
const draftLabels = {
  REPAIR: "报修申请",
  RESERVATION: "资源预约",
  BILL_DISPUTE: "账单异议",
};
const latest = computed(
  () => [...messages.value].reverse().find((m) => m.result)?.result,
);
const canUploadImages = computed(
  () =>
    auth.user?.role === "RESIDENT" || hasPermission(auth.user, "INSPECTION"),
);
const suggestions = computed(() =>
  auth.user?.role === "RESIDENT"
    ? [
        "如何提交报修？",
        "帮我预约明天 14:00 的活动室，12 人",
        "查询我的报修进度",
        ...(auth.user.canManageBills ? ["解释一下我的最新账单"] : []),
      ]
    : [
        "如何提交报修？",
        "社区活动报名有什么要求？",
        "公共设施出现故障怎么办？",
      ],
);
async function loadConversation(id: number) {
  await execute(async () => {
    const data = await get<{ messages: Message[] }>(
      `/assistant/conversations/${id}`,
    );
    sessionId.value = id;
    messages.value = data.messages;
    messageError.value = "";
  }, "");
}
function newConversation() {
  if (sending.value) return;
  sessionId.value = undefined;
  messages.value = [];
  messageError.value = "";
  selectedDraft.value = null;
  consent.value = false;
}
async function ask(value = question.value) {
  if (!value.trim() || sending.value) return;
  sending.value = true;
  messageError.value = "";
  question.value = value;
  controller = new AbortController();
  try {
    const result = (
      await api.post<Reply>(
        "/assistant/messages",
        {
          sessionId: sessionId.value,
          message: value,
          attachmentIds: attachments.value.map((a) => a.id),
          consent: consent.value,
        },
        { signal: controller.signal, timeout: 65000 },
      )
    ).data;
    sessionId.value = result.sessionId;
    question.value = "";
    attachments.value = [];
    const saved = await get<{ messages: Message[] }>(
      `/assistant/conversations/${result.sessionId}`,
    );
    messages.value = saved.messages;
    conversations.value = await get<Conversation[]>("/assistant/conversations");
    await nextTick();
    const area = conversationElement.value,
      last = area?.lastElementChild;
    if (area && last) {
      if (matchMedia("(max-width: 767px)").matches)
        last.scrollIntoView({ behavior: "auto", block: "start" });
      else
        area.scrollTop +=
          last.getBoundingClientRect().top - area.getBoundingClientRect().top;
    }
  } catch (e: any) {
    messageError.value =
      e?.code === "ERR_CANCELED"
        ? "已停止等待，输入已保留。服务端可能仍在处理，可稍后刷新会话查看结果。"
        : errorMessage(e);
  } finally {
    sending.value = false;
    controller = null;
  }
}
async function upload(event: Event) {
  const input = event.target as HTMLInputElement;
  const files = Array.from(input.files || []);
  if (!files.length) return;
  uploading.value = true;
  await execute(async () => {
    if (attachments.value.length + files.length > 3)
      throw new Error("每次最多添加 3 张现场图片。");
    for (const file of files) {
      if (
        !["image/jpeg", "image/png", "image/webp"].includes(file.type) ||
        file.size > 5 * 1024 * 1024
      )
        throw new Error("请选择不超过 5 MB 的 JPG、PNG 或 WebP 图片。");
      const data = new FormData();
      data.append("file", file);
      attachments.value.push(await post<Attachment>("/attachments", data));
    }
  }, "");
  input.value = "";
  uploading.value = false;
}
async function choose(option: Option) {
  await execute(async () => {
    const draft = await post<Draft>("/assistant/drafts", {
      sessionId: sessionId.value,
      kind: option.kind,
      payload: option.payload,
    });
    draftSummaries.value[draft.id] = option.label + "；" + option.description;
    selectedDraft.value = draft;
    draftSummary.value = draftSummaries.value[draft.id]!;
  }, "");
}
async function showDraft(draft: Draft) {
  await execute(async () => {
    selectedDraft.value = await get<Draft>(`/assistant/drafts/${draft.id}`);
    draftSummary.value = draftSummaries.value[draft.id] || "";
  }, "");
}
async function confirmDraft() {
  if (!selectedDraft.value) return;
  await execute(async () => {
    const draft = await post<Draft>(
      `/assistant/drafts/${selectedDraft.value!.id}/confirm`,
      { version: selectedDraft.value!.version },
    );
    selectedDraft.value = draft;
    messages.value.forEach((m) => {
      if (m.result?.draft?.id === draft.id) m.result.draft = draft;
    });
  }, "办理成功，已生成真实业务记录。");
}
function sourceUrl(source: Knowledge) {
  return typeof source.url === "string" && /^\/bills\/\d+$/.test(source.url)
    ? source.url
    : null;
}
function resultUrl(draft: Draft) {
  const url = draft.result?.url;
  return typeof url === "string" && url.startsWith("/") && !url.startsWith("//")
    ? url
    : draft.kind === "RESERVATION"
      ? "/reservations"
      : draft.kind === "BILL_DISPUTE"
        ? "/bills"
        : "/repairs";
}
async function feedback(item: Message, helpful: boolean) {
  await execute(async () => {
    await post("/assistant/feedback", {
      sessionId: sessionId.value,
      messageId: item.id,
      helpful,
    });
  }, "已收到你的反馈。");
}
async function testProvider(kind: string) {
  testing.value = kind;
  providerResult.value = "";
  await execute(async () => {
    const result = await post<{
      success: boolean;
      reason: string;
      model: string;
      latencyMs: number;
    }>("/assistant/providers/test", { kind });
    providerResult.value = `${result.success ? "实际调用通过" : "实际调用未通过"} · ${result.model || "未配置模型"} · ${result.latencyMs} ms · ${result.reason || ""}`;
  }, "");
  testing.value = "";
}
function cancelWaiting() {
  controller?.abort();
}
onUnmounted(cancelWaiting);
</script>
<template>
  <PageHeading
    title="社区问答"
    description="查询真实记录、整理办理草稿；每一项提交，都由你确认。"
    ><el-button :icon="Plus" :disabled="sending" @click="newConversation"
      >新的咨询</el-button
    ></PageHeading
  >
  <div class="assistant-layout v2-assistant-layout">
    <section class="panel assistant-main">
      <el-alert v-if="error" :title="error" type="warning" :closable="false"
        ><el-button link @click="reload">重新加载助手状态</el-button></el-alert
      >
      <div v-if="!messages.length" class="assistant-welcome">
        <span class="assistant-icon"
          ><el-icon><Service /></el-icon
        ></span>
        <h2>今天想办理什么？</h2>
        <p>报修、预约和账单疑问，可以从一句话开始。</p>
        <div class="suggestions">
          <button
            v-for="suggestion in suggestions"
            :key="suggestion"
            :disabled="sending"
            @click="ask(suggestion)"
          >
            {{ suggestion }}<el-icon><ArrowRight /></el-icon>
          </button>
        </div>
      </div>
      <div ref="conversationElement" class="conversation" aria-live="polite">
        <article
          v-for="item in messages"
          :key="item.id"
          class="conversation-turn"
        >
          <div v-if="item.role === 'USER'" class="question-bubble">
            {{ item.content }}
          </div>
          <div v-else-if="item.result" class="answer-block">
            <div class="answer-label">
              <el-icon><Service /></el-icon>邻里助手<span>{{
                modeLabels[item.result.mode] || item.result.mode
              }}</span>
            </div>
            <p class="prose-text">{{ item.result.reply || item.content }}</p>
            <BillComparisonPanel
              v-if="item.result.comparison"
              :comparison="item.result.comparison"
            /><el-alert
              v-if="item.result.imageNotice"
              :title="item.result.imageNotice"
              type="info"
              :closable="false"
            />
            <div
              v-if="item.result.missingFields?.length"
              class="missing-fields"
            >
              <strong>还需要这些信息</strong
              ><span v-for="field in item.result.missingFields" :key="field">{{
                field
              }}</span>
              <p>在下方继续补充即可，也可以前往普通表单办理。</p>
            </div>
            <div v-if="item.result.options?.length" class="assistant-options">
              <button
                v-for="(option, index) in item.result.options"
                :key="index"
                :disabled="busy || sending"
                @click="choose(option)"
              >
                <strong>{{ option.label }}</strong
                ><span>{{ option.description }}</span
                ><small>选择并核对草稿 →</small>
              </button>
            </div>
            <div v-if="item.result.draft" class="draft-card">
              <strong>{{ draftLabels[item.result.draft.kind] }}草稿</strong>
              <p>
                {{
                  item.result.draft.status === "CONFIRMED"
                    ? "已确认提交，可查看真实业务记录。"
                    : "尚未提交，请先核对具体信息。"
                }}
              </p>
              <el-button
                type="primary"
                :loading="busy"
                @click="showDraft(item.result.draft)"
                >{{
                  item.result.draft.status === "CONFIRMED"
                    ? "查看办理结果"
                    : "查看并确认草稿"
                }}</el-button
              >
            </div>
            <router-link
              v-for="record in item.result.records || []"
              :key="record.id"
              :to="record.url"
              class="linked-record"
              ><span>#{{ record.id }} {{ record.title }}</span
              ><el-icon><ArrowRight /></el-icon
            ></router-link>
            <div v-if="item.result.sources?.length" class="answer-sources">
              <span>参考资料</span
              ><template v-for="source in item.result.sources" :key="source.id"
                ><router-link
                  v-if="sourceUrl(source)"
                  :to="sourceUrl(source)!"
                  class="inline-link"
                  ><el-icon><Reading /></el-icon>{{ source.title
                  }}<el-icon><ArrowRight /></el-icon></router-link
                ><button v-else @click="selectedSource = source">
                  <el-icon><Reading /></el-icon>{{ source.title
                  }}<el-icon><ArrowRight /></el-icon></button
              ></template>
            </div>
            <div class="answer-feedback">
              <span>这次回答有帮助吗？</span
              ><el-button link :disabled="busy" @click="feedback(item, true)"
                >有帮助</el-button
              ><el-button link :disabled="busy" @click="feedback(item, false)"
                >需要改进</el-button
              >
            </div>
          </div>
          <div v-else class="answer-block">
            <div class="answer-label">
              <el-icon><Service /></el-icon>邻里助手
            </div>
            <p class="prose-text">{{ item.content }}</p>
          </div>
        </article>
        <div v-if="sending" class="answer-loading">
          <el-skeleton animated :rows="3" /><span
            >正在查询资料和业务数据，已填内容会保留。</span
          ><el-button link type="primary" @click="cancelWaiting"
            >停止等待</el-button
          >
        </div>
      </div>
      <el-alert
        v-if="messageError"
        :title="messageError"
        type="error"
        :closable="false"
      /><el-alert
        v-if="actionError && !selectedDraft"
        :title="actionError"
        type="error"
        :closable="false"
      />
      <div
        v-if="attachments.length"
        class="attachment-previews assistant-attachments"
      >
        <div
          v-for="(item, index) in attachments"
          :key="item.id"
          class="attachment-preview"
        >
          <img :src="item.url" :alt="item.name" /><button
            class="icon-button"
            :disabled="sending"
            aria-label="移除图片"
            @click="attachments.splice(index, 1)"
          >
            <el-icon><Delete /></el-icon>
          </button>
        </div>
      </div>
      <form class="assistant-compose" @submit.prevent="ask()">
        <el-input
          v-model="question"
          type="textarea"
          :rows="3"
          maxlength="2000"
          placeholder="例如：帮我预约明天 14:00 到 15:00 的活动室，12 人"
          resize="none"
          aria-label="向社区助手提问"
          :disabled="sending"
          @keydown.ctrl.enter.prevent="ask()"
        />
        <div>
          <label v-if="canUploadImages" class="file-button compact"
            ><input
              type="file"
              accept="image/jpeg,image/png,image/webp"
              multiple
              :disabled="sending || uploading || attachments.length >= 3"
              @change="upload"
            /><el-icon><Picture /></el-icon
            >{{ uploading ? "上传中…" : "现场图片" }}</label
          ><el-button
            type="primary"
            :icon="Promotion"
            native-type="submit"
            :loading="sending"
            :disabled="!question.trim() || uploading"
            >发送</el-button
          >
        </div>
      </form>
      <el-checkbox
        v-model="consent"
        class="assistant-consent"
        :disabled="sending"
        >本次允许已配置的模型处理我选择的图片和必要账单差额</el-checkbox
      >
      <p class="field-description">
        未授权时使用本地查询和规则处理。普通咨询文字会按管理员配置用于模型问答；请只填写办事所需信息。
      </p>
    </section>
    <aside class="assistant-history">
      <div class="panel">
        <h3>最近咨询</h3>
        <el-skeleton v-if="loading" animated :rows="3" />
        <p v-else-if="!conversations.length" class="muted">
          开始咨询后，会在这里保留记录。
        </p>
        <button
          v-for="item in conversations.slice(0, 15)"
          :key="item.id"
          class="conversation-link"
          :class="{ active: item.id === sessionId }"
          :disabled="sending || busy"
          @click="loadConversation(item.id)"
        >
          {{ item.title }}<small>{{ dateTime(item.updatedAt) }}</small>
        </button>
      </div>
      <div class="panel section-space">
        <h3>当前能力配置</h3>
        <div
          v-for="(label, key) in {
            text: '文字模型',
            vision: '视觉模型',
            embedding: '语义检索',
          }"
          :key="key"
          class="capability-row"
        >
          <span>{{ label }}</span
          ><strong>{{
            capabilities[key]?.configured ? "已配置" : "未配置"
          }}</strong>
        </div>
        <p class="field-description">
          已配置不代表已通过实际调用验证。图片识别失败时仍可手动办理。
        </p>
        <div v-if="auth.user?.role === 'ADMIN'" class="provider-tests">
          <el-button
            v-for="(label, key) in {
              text: '测试文字',
              vision: '测试视觉',
              embedding: '测试检索',
            }"
            :key="key"
            size="small"
            :loading="testing === key"
            :disabled="busy"
            @click="testProvider(key)"
            >{{ label }}</el-button
          >
          <p v-if="providerResult">{{ providerResult }}</p>
          <el-button link type="primary" @click="showRuns = true"
            >查看实际调用记录</el-button
          >
        </div>
        <router-link
          to="/repairs/new"
          v-if="auth.user?.role === 'RESIDENT'"
          class="linked-record"
          >使用普通报修表单 <el-icon><ArrowRight /></el-icon></router-link
        ><router-link to="/resources" class="linked-record"
          >打开资源日历 <el-icon><ArrowRight /></el-icon
        ></router-link>
      </div>
    </aside>
  </div>
  <ActionDialog
    :model-value="!!selectedDraft"
    :title="
      selectedDraft
        ? draftLabels[selectedDraft.kind] + ' · 确认信息'
        : '办理草稿'
    "
    :busy="busy"
    :error="actionError"
    :disabled="
      selectedDraft?.status === 'CONFIRMED' ||
      (!!selectedDraft && shanghaiTime(selectedDraft.expiresAt) <= Date.now())
    "
    confirm-text="确认并提交办理"
    @update:model-value="!$event && (selectedDraft = null)"
    @submit="confirmDraft"
    ><template v-if="selectedDraft"
      ><div
        v-if="selectedDraft.status === 'CONFIRMED'"
        class="submission-success"
      >
        <el-icon><Check /></el-icon>
        <h3>办理成功</h3>
        <p>真实业务编号 #{{ selectedDraft.result?.id }}</p>
        <router-link :to="resultUrl(selectedDraft)"
          ><el-button type="primary">查看业务记录</el-button></router-link
        >
      </div>
      <template v-else
        ><p class="field-description">
          草稿有效期至
          {{
            dateTime(selectedDraft.expiresAt)
          }}。提交时会重新检查权限、状态与名额。
        </p>
        <dl class="draft-fields">
          <template v-if="selectedDraft.kind === 'REPAIR'"
            ><dt>报修标题</dt>
            <dd>{{ selectedDraft.payload.title }}</dd>
            <dt>具体位置</dt>
            <dd>{{ selectedDraft.payload.location }}</dd>
            <dt>问题描述</dt>
            <dd>{{ selectedDraft.payload.description }}</dd>
            <dt>现场图片</dt>
            <dd>
              {{
                selectedDraft.payload.attachmentIds?.length || 0
              }}
              张（未经有效视觉识别时只按文字办理）
            </dd></template
          ><template v-if="selectedDraft.kind === 'RESERVATION'"
            ><dt>资源与时间</dt>
            <dd v-if="selectedDraft.display">
              {{ selectedDraft.display.resourceName }}
              <p v-for="slot in selectedDraft.display.slots" :key="slot.id">
                {{ dateTime(slot.startsAt) }} 至 {{ dateTime(slot.endsAt) }}
              </p>
            </dd>
            <dd v-else>
              {{ draftSummary || "请对照上方所选资源与具体日期时间核对。" }}
              <p>
                资源 #{{ selectedDraft.payload.resourceId }} · 时段
                {{ selectedDraft.payload.slotIds?.join("、") }}
              </p>
            </dd>
            <dt>参加人数</dt>
            <dd>{{ selectedDraft.payload.people }} 人</dd>
            <dt>使用事由</dt>
            <dd>
              {{ selectedDraft.payload.purpose || "社区活动预约" }}
            </dd></template
          ><template v-if="selectedDraft.kind === 'BILL_DISPUTE'"
            ><dt>对应账单</dt>
            <dd>
              <router-link
                :to="`/bills/${selectedDraft.payload.billId}`"
                class="inline-link"
                >查看账单 #{{ selectedDraft.payload.billId }} →</router-link
              >
            </dd>
            <dt>异议内容</dt>
            <dd>{{ selectedDraft.payload.content }}</dd></template
          >
        </dl>
        <p
          v-if="shanghaiTime(selectedDraft.expiresAt) <= Date.now()"
          class="deadline-overdue"
        >
          草稿已经过期，请重新查询并生成。
        </p>
        <p class="field-description">
          需要修改时，关闭此窗口并在对话中补充，重新生成草稿。
        </p></template
      ></template
    ></ActionDialog
  ><el-dialog
    :model-value="!!selectedSource"
    title="参考资料原文"
    width="650px"
    @close="selectedSource = null"
    ><article v-if="selectedSource" class="reading-content">
      <h2>{{ selectedSource.title }}</h2>
      <p v-if="selectedSource.version" class="muted">
        知识版本 {{ selectedSource.version }}
      </p>
      <template v-if="selectedSource.excerpt"
        ><h3>与问题相关的原文片段</h3>
        <p class="prose-text source-excerpt">{{ selectedSource.excerpt }}</p>
        <el-collapse
          ><el-collapse-item title="展开完整原文" name="content"
            ><p class="prose-text">
              {{ selectedSource.content }}
            </p></el-collapse-item
          ></el-collapse
        ></template
      >
      <p v-else class="prose-text">{{ selectedSource.content }}</p>
    </article></el-dialog
  ><el-dialog
    v-model="showRuns"
    title="助手运行记录"
    width="1050px"
    destroy-on-close
    ><AssistantRunsPanel v-if="showRuns"
  /></el-dialog>
</template>
