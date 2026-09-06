<script setup lang="ts">
import { reactive, ref, onMounted } from "vue";
import { useRouter } from "vue-router";
import { Plus, Delete } from "@element-plus/icons-vue";
import { ElMessage } from "element-plus";
import { get, post, errorMessage } from "../api";
import type { Asset, Page } from "../types-v2";
import { useAuth } from "../stores/auth";
import type { Attachment, Repair } from "../types";
import PageHeading from "../components/PageHeading.vue";
import VerifyHint from "../components/VerifyHint.vue";
const auth = useAuth(),
  router = useRouter(),
  busy = ref(false),
  uploading = ref(false),
  error = ref(""),
  attachments = ref<Attachment[]>([]);
const assets = ref<Asset[]>([]);
const form = reactive({
  title: "",
  description: "",
  location: auth.user?.houseLabel || "",
  assetId: undefined as number | undefined,
});
onMounted(async () => {
  try {
    assets.value = (await get<Page<Asset>>("/assets", { size: 100 })).items;
  } catch (e) {
    error.value = errorMessage(e);
  }
});
async function upload(event: Event) {
  const input = event.target as HTMLInputElement;
  const files = Array.from(input.files || []);
  if (!files.length) return;
  if (files.length + attachments.value.length > 5) {
    error.value = "每个工单最多上传 5 张图片。";
    input.value = "";
    return;
  }
  uploading.value = true;
  error.value = "";
  try {
    for (const file of files) {
      if (
        !["image/jpeg", "image/png", "image/webp"].includes(file.type) ||
        file.size > 5 * 1024 * 1024
      )
        throw new Error("仅支持不超过 5 MB 的 JPG、PNG 或 WebP 图片。");
      const data = new FormData();
      data.append("file", file);
      attachments.value.push(await post<Attachment>("/attachments", data));
    }
  } catch (e) {
    error.value = errorMessage(e);
  } finally {
    uploading.value = false;
    input.value = "";
  }
}
async function submit() {
  error.value = "";
  if (!form.title.trim() || !form.description.trim() || !form.location.trim()) {
    error.value = "请填写报修标题、问题描述和具体位置。";
    return;
  }
  busy.value = true;
  try {
    const repair = await post<Repair>("/repairs", {
      ...form,
      attachmentIds: attachments.value.map((a) => a.id),
    });
    ElMessage.success("报修已提交，处理进度会及时通知你。");
    router.replace(`/repairs/${repair.id}`);
  } catch (e) {
    error.value = errorMessage(e);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <PageHeading
    title="发起报修"
    description="描述问题和位置，方便工作人员更快找到你。"
    ><el-button @click="router.push('/repairs')"
      >返回工单</el-button
    ></PageHeading
  ><VerifyHint />
  <div class="form-and-aside">
    <section class="panel form-panel">
      <el-alert
        v-if="error"
        :title="error"
        type="error"
        :closable="false"
        role="alert"
      /><el-form label-position="top" @submit.prevent="submit"
        ><el-form-item label="报修标题" required
          ><el-input
            v-model="form.title"
            placeholder="例如：厨房水龙头持续漏水"
            maxlength="120"
            show-word-limit
            :disabled="!auth.verified" /></el-form-item
        ><el-form-item label="具体位置" required
          ><el-input
            v-model="form.location"
            placeholder="楼栋、房号或公共区域位置"
            maxlength="200"
            :disabled="!auth.verified" /></el-form-item
        ><el-form-item label="关联社区设施（选填）"
          ><el-select
            v-model="form.assetId"
            filterable
            clearable
            placeholder="公共设施报修可关联设施台账"
            ><el-option
              v-for="asset in assets"
              :key="asset.id"
              :value="asset.id"
              :label="`${asset.name} · ${asset.location}`" /></el-select></el-form-item
        ><el-form-item label="问题描述" required
          ><el-input
            v-model="form.description"
            type="textarea"
            :rows="6"
            placeholder="请描述问题现象、出现时间，以及方便联系的时间。"
            maxlength="3000"
            show-word-limit
            :disabled="!auth.verified" /></el-form-item
        ><el-form-item label="现场图片（选填）"
          ><div class="upload-area">
            <div class="attachment-previews">
              <div
                v-for="(item, index) in attachments"
                :key="item.id"
                class="attachment-preview"
              >
                <img :src="item.url" :alt="item.name" /><button
                  class="icon-button"
                  :aria-label="`移除${item.name}`"
                  @click.prevent="attachments.splice(index, 1)"
                >
                  <el-icon><Delete /></el-icon>
                </button>
              </div>
              <label
                v-if="attachments.length < 5"
                class="upload-tile"
                :class="{ disabled: uploading || !auth.verified }"
                ><input
                  type="file"
                  accept="image/jpeg,image/png,image/webp"
                  multiple
                  :disabled="uploading || !auth.verified"
                  @change="upload"
                /><el-icon><Plus /></el-icon
                ><span>{{ uploading ? "上传中…" : "添加图片" }}</span></label
              >
            </div>
            <p class="muted">
              最多 5 张，每张不超过 5 MB，支持 JPG / PNG / WebP。
            </p>
          </div></el-form-item
        ><el-button
          type="primary"
          native-type="submit"
          :loading="busy"
          :disabled="!auth.verified || uploading"
          >提交报修</el-button
        ></el-form
      >
    </section>
    <aside class="form-aside">
      <h3>接下来会发生什么？</h3>
      <ol>
        <li>
          <strong>智能识别与分派</strong>
          <p>系统根据问题描述匹配类别与工作人员，无法匹配时由物业安排。</p>
        </li>
        <li>
          <strong>工作人员跟进</strong>
          <p>工单处理进度和结果会通过站内消息通知你。</p>
        </li>
        <li>
          <strong>确认与评价</strong>
          <p>解决后确认完成；问题仍在时，可退回继续处理。</p>
        </li>
      </ol>
    </aside>
  </div>
</template>
