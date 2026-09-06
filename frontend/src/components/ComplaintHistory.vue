<script setup lang="ts">
import { computed, ref, watch } from "vue";
import { get, post } from "../api";
import { useAuth } from "../stores/auth";
import { useLoad } from "../composables/useLoad";
import { useAction } from "../composables/useAction";
import { dateTime } from "../domain";
import type { Attachment } from "../types";
import LoadState from "./LoadState.vue";
const props = defineProps<{ id: number; status: string }>(),
  auth = useAuth(),
  content = ref(""),
  satisfied = ref(true),
  attachments = ref<Attachment[]>([]),
  uploading = ref(false),
  kind = ref("supplement");
interface RecordEntry {
  id: number | string;
  actorName: string;
  kind: string;
  content: string;
  satisfied?: boolean;
  createdAt: string;
  attachments: Attachment[];
}
const records = ref<RecordEntry[]>([]),
  admin = computed(() => auth.user?.role === "ADMIN"),
  followedUp = computed(() => records.value.some((r) => r.kind === "FOLLOWUP"));
const { busy, actionError, execute } = useAction(),
  { loading, error, reload } = useLoad(async () => {
    records.value = await get<RecordEntry[]>(`/complaints/${props.id}/records`);
  });
watch(
  () => props.id,
  () => {
    content.value = "";
    attachments.value = [];
    reload();
  },
);
async function upload(event: Event) {
  const input = event.target as HTMLInputElement,
    files = Array.from(input.files || []);
  uploading.value = true;
  await execute(async () => {
    for (const file of files) {
      if (attachments.value.length >= 5)
        throw new Error("最多添加 5 张补充图片。");
      if (
        !["image/jpeg", "image/png", "image/webp"].includes(file.type) ||
        file.size > 5 * 1024 * 1024
      )
        throw new Error("请选择不超过 5 MB 的 JPG、PNG 或 WebP 图片。");
      const body = new FormData();
      body.append("file", file);
      attachments.value.push(await post<Attachment>("/attachments", body));
    }
  }, "");
  uploading.value = false;
  input.value = "";
}
async function submit() {
  if (!content.value.trim()) {
    actionError.value = "请填写补充、回复或回访内容。";
    return;
  }
  const action = admin.value ? "message" : kind.value;
  await execute(async () => {
    records.value = await post<RecordEntry[]>(
      `/complaints/${props.id}/${action}`,
      {
        content: content.value,
        attachmentIds: attachments.value.map((a) => a.id),
        satisfied: satisfied.value,
      },
    );
    content.value = "";
    attachments.value = [];
    kind.value = "supplement";
  });
}
const labels: Record<string, string> = {
  SUPPLEMENT: "居民补充",
  MESSAGE: "过程回复",
  FOLLOWUP: "居民回访",
  CLOSURE: "办结回复",
};
</script>
<template>
  <section class="record-action-panel">
    <h3>沟通与回访记录</h3>
    <LoadState :loading="loading" :error="error" @retry="reload"
      ><p v-if="!records.length" class="field-description">
        暂时没有补充记录。
      </p>
      <el-timeline v-else
        ><el-timeline-item
          v-for="record in records"
          :key="record.id"
          :timestamp="dateTime(record.createdAt)"
          ><strong
            >{{ record.actorName }} ·
            {{ labels[record.kind] || record.kind }}</strong
          >
          <p class="prose-text">{{ record.content }}</p>
          <p v-if="record.kind === 'FOLLOWUP'" class="muted">
            回访反馈：{{ record.satisfied ? "满意" : "仍需改进" }}
          </p>
          <div v-if="record.attachments?.length" class="inspection-images">
            <el-image
              v-for="image in record.attachments"
              :key="image.id"
              :src="image.url"
              :alt="image.name"
              :preview-src-list="record.attachments.map((a) => a.url)"
              preview-teleported
            /></div></el-timeline-item></el-timeline></LoadState
    ><el-alert
      v-if="actionError"
      :title="actionError"
      type="error"
      :closable="false"
    /><template v-if="(admin && status !== 'CLOSED') || !admin"
      ><el-radio-group
        v-if="!admin && status === 'CLOSED' && !followedUp"
        v-model="kind"
        class="tabs-space"
        ><el-radio-button value="supplement">补充材料</el-radio-button
        ><el-radio-button value="followup"
          >办结回访</el-radio-button
        ></el-radio-group
      >
      <p v-if="followedUp" class="field-description">
        已提交一次办结回访，可以继续补充材料。
      </p>
      <el-form label-position="top"
        ><el-form-item
          :label="
            admin ? '过程回复' : kind === 'followup' ? '回访内容' : '补充说明'
          "
          required
          ><el-input
            v-model="content"
            type="textarea"
            :rows="3"
            maxlength="3000"
            :placeholder="
              admin
                ? '说明目前进展，不会直接办结投诉'
                : '补充时间、情况或对处理结果的反馈'
            " /></el-form-item
        ><el-form-item
          v-if="!admin && kind === 'followup'"
          label="对处理结果是否满意"
          ><el-radio-group v-model="satisfied"
            ><el-radio :value="true">满意</el-radio
            ><el-radio :value="false">仍需改进</el-radio></el-radio-group
          ></el-form-item
        ><template v-if="!admin && kind !== 'followup'"
          ><div class="inspection-images">
            <img
              v-for="image in attachments"
              :key="image.id"
              :src="image.url"
              :alt="image.name"
            />
          </div>
          <label class="file-button"
            ><input
              type="file"
              accept="image/jpeg,image/png,image/webp"
              multiple
              :disabled="uploading || busy"
              @change="upload"
            />{{ uploading ? "上传中…" : "补充现场图片" }}</label
          ></template
        ><el-button
          type="primary"
          :loading="busy"
          :disabled="uploading || (kind === 'followup' && followedUp)"
          @click="submit"
          >{{
            admin
              ? "发送过程回复"
              : kind === "followup"
                ? "提交回访"
                : "提交补充材料"
          }}</el-button
        ></el-form
      ></template
    >
  </section>
</template>
