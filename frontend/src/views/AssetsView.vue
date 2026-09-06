<script setup lang="ts">
import { computed, reactive, ref } from "vue";
import { Plus, Search } from "@element-plus/icons-vue";
import { get, post, put } from "../api";
import { useAuth } from "../stores/auth";
import { hasPermission } from "../permissions";
import { useLoad } from "../composables/useLoad";
import { useAction } from "../composables/useAction";
import { categories, dateTime } from "../domain";
import { emptyPage, operationStatus, type Asset, type Page } from "../types-v2";
import PageHeading from "../components/PageHeading.vue";
import LoadState from "../components/LoadState.vue";
import ActionDialog from "../components/ActionDialog.vue";
const auth = useAuth(),
  manage = computed(() => hasPermission(auth.user, "INSPECTION")),
  data = ref(emptyPage<Asset>()),
  q = ref(""),
  page = ref(1),
  dialog = ref(false),
  detail = ref<Asset | null>(null),
  editId = ref<number | null>(null);
const form = reactive({
  code: "",
  name: "",
  category: "FACILITY",
  location: "",
  status: "ACTIVE",
  description: "",
});
const { busy, actionError, execute } = useAction(),
  { loading, error, reload } = useLoad(async () => {
    data.value = await get<Page<Asset>>("/assets", {
      q: q.value,
      page: page.value,
      size: 12,
    });
  });
function edit(item: Asset | null) {
  editId.value = item?.id || null;
  Object.assign(form, {
    code: item?.code || "",
    name: item?.name || "",
    category: item?.category || "FACILITY",
    location: item?.location || "",
    status: item?.status || "ACTIVE",
    description: item?.description || "",
  });
  actionError.value = "";
  dialog.value = true;
}
async function save() {
  if (!form.code.trim() || !form.name.trim() || !form.location.trim()) {
    actionError.value = "请填写设施编号、名称和具体位置。";
    return;
  }
  await execute(async () => {
    if (editId.value) await put(`/assets/${editId.value}`, form);
    else await post("/assets", form);
    dialog.value = false;
    await reload();
  });
}
async function inspect(item: Asset) {
  await execute(async () => {
    detail.value = await get<Asset>(`/assets/${item.id}`);
  }, "");
}
</script>
<template>
  <PageHeading
    title="社区设施"
    description="从日常巡检到维修复检，每一处设施都有履历。"
    ><el-button v-if="manage" type="primary" :icon="Plus" @click="edit(null)"
      >新增设施</el-button
    ></PageHeading
  >
  <form
    class="filter-bar"
    @submit.prevent="
      page = 1;
      reload();
    "
  >
    <el-input
      v-model="q"
      :prefix-icon="Search"
      placeholder="搜索设施名称、编号或位置"
      clearable
    /><el-button native-type="submit" :loading="loading">查询</el-button>
  </form>
  <el-alert
    v-if="actionError && !dialog"
    :title="actionError"
    type="error"
    :closable="false"
  /><LoadState :loading="loading" :error="error" @retry="reload"
    ><div v-if="data.items.length" class="asset-grid">
      <article
        v-for="item in data.items"
        :key="item.id"
        class="panel asset-card"
      >
        <div class="row-title">
          <span class="asset-code">{{ item.code }}</span
          ><span
            class="status-badge"
            :class="item.status === 'ACTIVE' ? 'approved' : 'pending'"
            >{{ operationStatus[item.status] }}</span
          >
        </div>
        <h2>{{ item.name }}</h2>
        <p>{{ categories[item.category] }} · {{ item.location }}</p>
        <p class="muted asset-description">
          {{ item.description || "暂无补充说明。" }}
        </p>
        <div class="row-actions">
          <el-button :loading="busy" @click="inspect(item)">设施履历</el-button
          ><el-button v-if="manage" link type="primary" @click="edit(item)"
            >编辑台账</el-button
          >
        </div>
      </article>
    </div>
    <el-empty
      v-else
      description="还没有相关设施，管理员录入台账后即可查看。" /><el-pagination
      v-model:current-page="page"
      :total="data.total"
      :page-size="12"
      layout="total,prev,pager,next"
      @current-change="reload" /></LoadState
  ><ActionDialog
    v-model="dialog"
    :title="editId ? '编辑设施' : '新增设施'"
    :busy="busy"
    :error="actionError"
    @submit="save"
    ><el-form label-position="top"
      ><div class="form-columns">
        <el-form-item label="设施编号" required
          ><el-input
            v-model="form.code"
            maxlength="40"
            placeholder="例如：LIGHT-001" /></el-form-item
        ><el-form-item label="设施名称" required
          ><el-input
            v-model="form.name"
            maxlength="120"
            placeholder="例如：1 号楼入口照明" /></el-form-item
        ><el-form-item label="设施类别"
          ><el-select v-model="form.category"
            ><el-option
              v-for="(label, key) in categories"
              :key="key"
              :label="label"
              :value="key" /></el-select></el-form-item
        ><el-form-item label="当前状态"
          ><el-select v-model="form.status"
            ><el-option
              v-for="status in ['ACTIVE', 'MAINTENANCE', 'RETIRED']"
              :key="status"
              :label="operationStatus[status]"
              :value="status" /></el-select
        ></el-form-item>
      </div>
      <el-form-item label="位置" required
        ><el-input v-model="form.location" maxlength="200" /></el-form-item
      ><el-form-item label="说明"
        ><el-input
          v-model="form.description"
          type="textarea"
          :rows="3"
          maxlength="3000" /></el-form-item></el-form></ActionDialog
  ><el-dialog
    :model-value="!!detail"
    title="设施履历"
    width="760px"
    @close="detail = null"
    ><template v-if="detail"
      ><h2>{{ detail.name }}</h2>
      <p class="muted">{{ detail.code }} · {{ detail.location }}</p>
      <el-tabs
        ><el-tab-pane label="巡检记录"
          ><el-empty
            v-if="!detail.inspections?.length"
            description="暂无巡检记录。"
            :image-size="70"
          /><component
            :is="manage ? 'router-link' : 'div'"
            v-for="item in detail.inspections"
            :key="item.id"
            :to="`/inspections?task=${item.id}`"
            class="linked-record"
            ><span
              >{{ item.planName || item.name || "巡检任务" }} ·
              {{ item.cycleDate || item.dueDate }}</span
            ><span>{{ operationStatus[item.status] }}</span></component
          ></el-tab-pane
        ><el-tab-pane label="维修记录"
          ><el-empty
            v-if="!detail.repairs?.length"
            description="暂无可查看的关联工单。"
            :image-size="70"
          /><router-link
            v-for="item in detail.repairs"
            :key="item.id"
            :to="`/repairs/${item.id}`"
            class="linked-record"
            ><span>{{ item.title }}</span
            ><small>{{ dateTime(item.createdAt) }}</small></router-link
          ></el-tab-pane
        ><el-tab-pane label="公共事件"
          ><el-empty
            v-if="!detail.incidents?.length"
            description="暂无公开事件。"
            :image-size="70"
          />
          <div
            v-for="item in detail.incidents"
            :key="item.id"
            class="soft-notice"
          >
            <strong>{{ item.title }}</strong>
            <p>{{ item.summary }}</p>
          </div></el-tab-pane
        ></el-tabs
      ></template
    ></el-dialog
  >
</template>
