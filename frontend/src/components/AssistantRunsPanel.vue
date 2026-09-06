<script setup lang="ts">
import { ref } from "vue";
import { get } from "../api";
import { dateTime } from "../domain";
import { useLoad } from "../composables/useLoad";
import { emptyPage, type Page } from "../types-v2";
import LoadState from "./LoadState.vue";
interface Run {
  id: number;
  purpose: string;
  model: string;
  mode: string;
  reason: string;
  latencyMs: number;
  inputTokens: number;
  outputTokens: number;
  createdAt: string;
}
const page = ref(1),
  data = ref(emptyPage<Run>()),
  { loading, error, reload } = useLoad(async () => {
    data.value = await get<Page<Run>>("/assistant/runs", {
      page: page.value,
      size: 20,
    });
  });
const names: Record<string, string> = {
  intent: "办理意图",
  knowledge: "知识问答",
  vision: "现场图片",
  billing: "账单解释",
  report: "运营周报",
  embedding: "语义检索",
  test: "能力测试",
};
</script>
<template>
  <p class="field-description">
    实际调用记录用于核对模型、耗时和失败原因。记录不包含密钥、提示词或个人业务原文。
  </p>
  <LoadState :loading="loading" :error="error" @retry="reload"
    ><el-table
      :data="data.items"
      empty-text="暂无模型调用记录，未配置模型时仍可使用规则与知识检索。"
      ><el-table-column label="时间" min-width="155"
        ><template #default="{ row }">{{
          dateTime(row.createdAt)
        }}</template></el-table-column
      ><el-table-column label="用途" min-width="110"
        ><template #default="{ row }">{{
          names[row.purpose] || row.purpose
        }}</template></el-table-column
      ><el-table-column
        prop="model"
        label="模型"
        min-width="135" /><el-table-column
        prop="mode"
        label="返回模式"
        min-width="100" /><el-table-column label="耗时" min-width="90"
        ><template #default="{ row }"
          >{{ row.latencyMs }} ms</template
        ></el-table-column
      ><el-table-column label="输入 / 输出量" min-width="120"
        ><template #default="{ row }"
          >{{ row.inputTokens }} / {{ row.outputTokens }}</template
        ></el-table-column
      ><el-table-column
        prop="reason"
        label="结果说明"
        min-width="190" /></el-table
    ><el-pagination
      v-model:current-page="page"
      :total="data.total"
      :page-size="20"
      layout="total,prev,pager,next"
      @current-change="reload"
  /></LoadState>
</template>
