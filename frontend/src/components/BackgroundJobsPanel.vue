<script setup lang="ts">
import { ref } from "vue";
import { get, post } from "../api";
import { useLoad } from "../composables/useLoad";
import { useAction } from "../composables/useAction";
import { dateTime } from "../domain";
import LoadState from "./LoadState.vue";
interface Job {
  jobKey: string;
  status: string;
  attempts: number;
  lastError: string;
  startedAt: string;
  completedAt: string;
  nextRunAt: string;
}
const items = ref<Job[]>([]),
  { busy, actionError, execute } = useAction(),
  { loading, error, reload } = useLoad(async () => {
    items.value = await get<Job[]>("/operations/jobs");
  });
const names: Record<string, string> = {
  "inspection-generation": "巡检任务生成",
  "inspection-tasks": "巡检任务生成",
  "waitlist-expiration": "候补到期检查",
  "reservation-waitlist": "候补到期检查",
  "reservation-waitlists": "候补到期检查",
  "operation-alerts": "规则预警检查",
  "knowledge-index": "知识检索索引同步",
  "household-expiration": "家庭成员到期检查",
};
const statuses: Record<string, string> = {
  PENDING: "等待运行",
  RUNNING: "执行中",
  SUCCESS: "上次执行成功",
  FAILED: "等待重试",
};
async function retry(item: Job) {
  await execute(async () => {
    await post(`/operations/jobs/${encodeURIComponent(item.jobKey)}/retry`);
    await reload();
  }, "已安排下一轮执行，正在运行的任务会先完成。");
}
</script>
<template>
  <div class="section-heading">
    <h2>后台任务</h2>
    <el-button :loading="loading" @click="reload">刷新运行状态</el-button>
  </div>
  <p class="field-description">
    查看巡检、候补和索引同步等任务的运行情况，失败后可安排重试。
  </p>
  <el-alert
    v-if="actionError"
    :title="actionError"
    type="error"
    :closable="false"
  /><LoadState :loading="loading" :error="error" @retry="reload"
    ><section class="panel table-panel">
      <el-table :data="items" empty-text="后台任务尚未执行，请稍后刷新。"
        ><el-table-column label="任务" min-width="180"
          ><template #default="{ row }">{{
            names[row.jobKey] || row.jobKey
          }}</template></el-table-column
        ><el-table-column label="状态" min-width="140"
          ><template #default="{ row }"
            ><span class="job-status">{{
              statuses[row.status] || row.status
            }}</span></template
          ></el-table-column
        ><el-table-column
          prop="attempts"
          label="尝试次数"
          width="90"
        /><el-table-column label="上次完成" min-width="160"
          ><template #default="{ row }">{{
            dateTime(row.completedAt)
          }}</template></el-table-column
        ><el-table-column label="下次执行" min-width="160"
          ><template #default="{ row }">{{
            dateTime(row.nextRunAt)
          }}</template></el-table-column
        ><el-table-column
          prop="lastError"
          label="异常说明"
          min-width="180"
        /><el-table-column label="操作" width="90" fixed="right"
          ><template #default="{ row }"
            ><el-button
              link
              type="primary"
              :loading="busy"
              :disabled="row.status === 'RUNNING'"
              @click="retry(row)"
              >安排重试</el-button
            ></template
          ></el-table-column
        ></el-table
      >
    </section></LoadState
  >
</template>
