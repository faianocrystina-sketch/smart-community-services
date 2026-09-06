<script setup lang="ts">
import { reactive, ref } from "vue";
import { Plus } from "@element-plus/icons-vue";
import { ElMessage } from "element-plus";
import { get, post, put, errorMessage } from "../api";
import { useLoad } from "../composables/useLoad";
import { categories } from "../domain";
import { permissionNames } from "../permissions";
import type { House, Staff, Category, StaffPermission } from "../types";
import PageHeading from "../components/PageHeading.vue";
import LoadState from "../components/LoadState.vue";
const houses = ref<House[]>([]),
  staff = ref<Staff[]>([]),
  tab = ref("houses"),
  dialog = ref(""),
  selected = ref<Staff | null>(null),
  busy = ref(false),
  formError = ref("");
const house = reactive({ building: "", unit: "", room: "" }),
  person = reactive({
    username: "",
    password: "",
    displayName: "",
    phone: "",
    skills: [] as Category[],
    permissions: [] as StaffPermission[],
    enabled: true,
  });
const { loading, error, reload } = useLoad(async () => {
  [houses.value, staff.value] = await Promise.all([
    get<House[]>("/houses"),
    get<Staff[]>("/staff"),
  ]);
});
function open(kind: string, item: Staff | null = null) {
  dialog.value = kind;
  selected.value = item;
  formError.value = "";
  Object.assign(house, { building: "", unit: "", room: "" });
  Object.assign(person, {
    username: item?.username || "",
    password: "",
    displayName: item?.displayName || "",
    phone: item?.phone || "",
    skills: [...(item?.skills || [])],
    permissions: [...(item?.permissions || [])],
    enabled: item?.enabled ?? true,
  });
}
async function save() {
  formError.value = "";
  if (
    dialog.value === "houses" &&
    (!house.building.trim() || !house.unit.trim() || !house.room.trim())
  ) {
    formError.value = "请填写楼栋、单元和房号。";
    return;
  }
  if (
    dialog.value === "staff" &&
    (!person.displayName.trim() ||
      (!person.skills.length && !person.permissions.length) ||
      (!selected.value &&
        (!person.username.trim() || person.password.length < 8)))
  ) {
    formError.value =
      "请填写姓名，选择维修技能或岗位权限；新建人员还需账号及至少 8 位的密码。";
    return;
  }
  busy.value = true;
  try {
    if (dialog.value === "houses") await post("/houses", house);
    else if (selected.value)
      await put(`/staff/${selected.value.id}`, {
        displayName: person.displayName,
        phone: person.phone,
        skills: person.skills,
        permissions: person.permissions,
        enabled: person.enabled,
      });
    else await post("/staff", person);
    dialog.value = "";
    ElMessage.success("资料已保存。");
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
    title="基础资料"
    description="维护社区房屋与服务人员，为认证和工单分派提供依据。"
    ><el-button type="primary" :icon="Plus" @click="open(tab)">{{
      tab === "houses" ? "新增房屋" : "新增工作人员"
    }}</el-button></PageHeading
  ><el-radio-group v-model="tab" class="tabs-space"
    ><el-radio-button value="houses">楼栋房屋</el-radio-button
    ><el-radio-button value="staff">工作人员</el-radio-button></el-radio-group
  ><LoadState :loading="loading" :error="error" @retry="reload"
    ><section class="panel table-panel">
      <el-table
        v-if="tab === 'houses'"
        :data="houses"
        empty-text="暂无房屋，请先新增楼栋、单元及房号。"
        ><el-table-column
          prop="building"
          label="楼栋"
          min-width="120" /><el-table-column
          prop="unit"
          label="单元"
          min-width="100" /><el-table-column
          prop="room"
          label="房号"
          min-width="100" /><el-table-column
          prop="label"
          label="房屋地址"
          min-width="240" /></el-table
      ><el-table
        v-else
        :data="staff"
        empty-text="暂无工作人员，新增并配置技能后可参与工单分派。"
        ><el-table-column
          prop="displayName"
          label="姓名"
          min-width="100"
        /><el-table-column
          prop="username"
          label="账号"
          min-width="120"
        /><el-table-column
          prop="phone"
          label="联系电话"
          min-width="140"
        /><el-table-column label="服务技能" min-width="230"
          ><template #default="{ row }"
            ><span v-for="skill in row.skills" :key="skill" class="skill-tag">{{
              categories[skill as Category]
            }}</span></template
          ></el-table-column
        ><el-table-column label="账号状态" width="110"
          ><template #default="{ row }"
            ><span
              class="status-badge"
              :class="row.enabled ? 'approved' : 'cancelled'"
              >{{ row.enabled ? "已启用" : "已停用" }}</span
            ></template
          ></el-table-column
        ><el-table-column label="操作" width="90" fixed="right"
          ><template #default="{ row }"
            ><el-button type="primary" link @click="open('staff', row)"
              >编辑</el-button
            ></template
          ></el-table-column
        ></el-table
      >
    </section></LoadState
  ><el-dialog
    :model-value="!!dialog"
    :title="
      dialog === 'houses'
        ? '新增房屋'
        : selected
          ? '编辑工作人员'
          : '新增工作人员'
    "
    width="580px"
    :close-on-click-modal="!busy"
    :close-on-press-escape="!busy"
    :show-close="!busy"
    @close="!busy && (dialog = '')"
    ><el-alert
      v-if="formError"
      :title="formError"
      type="error"
      :closable="false"
    /><el-form label-position="top"
      ><template v-if="dialog === 'houses'"
        ><el-form-item label="楼栋" required
          ><el-input
            v-model="house.building"
            placeholder="例如：1 栋"
            maxlength="40" /></el-form-item
        ><el-form-item label="单元" required
          ><el-input
            v-model="house.unit"
            placeholder="例如：1 单元"
            maxlength="40" /></el-form-item
        ><el-form-item label="房号" required
          ><el-input
            v-model="house.room"
            placeholder="例如：101"
            maxlength="40" /></el-form-item></template
      ><template v-else
        ><div class="form-columns">
          <el-form-item label="账号" required
            ><el-input
              v-model="person.username"
              :disabled="!!selected"
              maxlength="40"
              autocomplete="off" /></el-form-item
          ><el-form-item label="姓名" required
            ><el-input v-model="person.displayName" maxlength="40"
          /></el-form-item>
        </div>
        <el-form-item v-if="!selected" label="初始密码" required
          ><el-input
            v-model="person.password"
            type="password"
            show-password
            maxlength="72"
            autocomplete="new-password"
            placeholder="至少 8 位，包含字母和数字" /></el-form-item
        ><el-form-item label="联系电话"
          ><el-input v-model="person.phone" maxlength="20" /></el-form-item
        ><el-form-item label="服务技能" required
          ><el-checkbox-group v-model="person.skills"
            ><el-checkbox
              v-for="(label, value) in categories"
              :key="value"
              :value="value"
              >{{ label }}</el-checkbox
            ></el-checkbox-group
          ></el-form-item
        ><el-form-item label="岗位权限"
          ><el-checkbox-group v-model="person.permissions"
            ><el-checkbox
              v-for="(label, value) in permissionNames"
              :key="value"
              :value="value"
              >{{ label }}</el-checkbox
            ></el-checkbox-group
          >
          <p class="field-description">
            按实际职责配置；未分配岗位权限的工作人员仍可处理本人维修工单。
          </p></el-form-item
        ><el-form-item v-if="selected" label="启用账号"
          ><el-switch v-model="person.enabled" /><span class="field-hint"
            >停用后不参与新工单自动分派</span
          ></el-form-item
        ></template
      ></el-form
    ><template #footer
      ><el-button :disabled="busy" @click="dialog = ''">取消</el-button
      ><el-button type="primary" :loading="busy" @click="save"
        >保存</el-button
      ></template
    ></el-dialog
  >
</template>
