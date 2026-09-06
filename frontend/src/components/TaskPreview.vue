<script setup lang="ts">
import { ref } from "vue";
import { ArrowRight } from "@element-plus/icons-vue";
import { get } from "../api";
import { useLoad } from "../composables/useLoad";
import type { Todo } from "../types-v2";
import { dateTime } from "../domain";
const items = ref<Todo[]>([]),
  { loading, error, reload } = useLoad(async () => {
    items.value = await get<Todo[]>("/operations/todos");
  });
</script>
<template>
  <section class="panel task-preview">
    <div class="section-heading">
      <h2>
        需要你跟进
        <span v-if="!loading && !error" class="task-count">{{
          items.length
        }}</span>
      </h2>
      <router-link to="/tasks"
        >全部待办 <el-icon><ArrowRight /></el-icon
      ></router-link>
    </div>
    <el-skeleton v-if="loading" animated :rows="2" />
    <div v-else-if="error" class="inline-retry">
      <span>{{ error }}</span
      ><el-button link type="primary" @click="reload">重新加载待办</el-button>
    </div>
    <p v-else-if="!items.length" class="muted">
      当前没有待办事项，社区服务随时在这里。
    </p>
    <div v-else class="task-preview-list">
      <router-link
        v-for="item in items.slice(0, 3)"
        :key="`${item.type}-${item.id}`"
        :to="item.url"
        class="task-preview-item"
        ><strong>{{ item.title }}</strong
        ><span>{{ item.dueAt ? dateTime(item.dueAt) : "等待处理" }}</span
        ><el-icon><ArrowRight /></el-icon
      ></router-link>
    </div>
  </section>
</template>
