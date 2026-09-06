<script setup lang="ts">
import { computed, reactive, ref } from "vue";
import { Plus, House as HouseIcon } from "@element-plus/icons-vue";
import { get, post, put } from "../api";
import { useAuth } from "../stores/auth";
import { useLoad } from "../composables/useLoad";
import { useAction } from "../composables/useAction";
import { dateTime } from "../domain";
import {
  billStatus,
  type Member,
  type Household,
  type Identity,
  type Invitation,
} from "../types-billing";
import { emptyPage, type Page } from "../types-v2";
import type { House } from "../types";
import PageHeading from "../components/PageHeading.vue";
import LoadState from "../components/LoadState.vue";
import ActionDialog from "../components/ActionDialog.vue";
const auth = useAuth(),
  admin = computed(() => auth.user?.role === "ADMIN"),
  household = ref<Household>({
    membership: null,
    members: [],
    invitations: [],
    applications: [],
  }),
  data = ref(emptyPage<Member>()),
  houses = ref<House[]>([]),
  status = ref("PENDING"),
  page = ref(1),
  dialog = ref(""),
  selected = ref<Member | null>(null),
  history = ref<
    { actorName: string; action: string; note: string; createdAt: string }[]
  >([]),
  historyOpen = ref(false);
const form = reactive({
  houseId: undefined as number | undefined,
  username: "",
  identity: "FAMILY" as Identity,
  expiresAt: null as string | null,
  reason: "",
  approved: true,
  canManageBills: false,
});
const { busy, actionError, execute } = useAction(),
  { loading, error, reload } = useLoad(async () => {
    houses.value = await get<House[]>("/houses");
    if (admin.value)
      data.value = await get<Page<Member>>("/households/members", {
        page: page.value,
        size: 20,
        status: status.value,
      });
    else household.value = await get<Household>("/households/current");
    await auth.load();
  });
function open(kind: string, item: Member | null = null) {
  selected.value = item;
  dialog.value = kind;
  actionError.value = "";
  Object.assign(form, {
    houseId: item?.houseId,
    username: "",
    identity: item?.identity || "FAMILY",
    expiresAt: item?.expiresAt || null,
    reason: "",
    approved: true,
    canManageBills: item?.canManageBills || false,
  });
}
async function save() {
  if (dialog.value === "apply" && !form.houseId) {
    actionError.value = "请选择需要加入的房屋。";
    return;
  }
  if (dialog.value === "invite" && !form.username.trim()) {
    actionError.value = "请填写受邀居民账号。";
    return;
  }
  if (
    (dialog.value === "leave" ||
      dialog.value === "edit" ||
      (dialog.value === "review" && !form.approved)) &&
    !form.reason.trim()
  ) {
    actionError.value = "请填写原因，变更将保留记录。";
    return;
  }
  await execute(async () => {
    if (dialog.value === "apply")
      await post("/households/applications", {
        houseId: form.houseId,
        identity: form.identity,
        expiresAt: form.expiresAt,
      });
    if (dialog.value === "invite")
      await post("/households/invitations", {
        username: form.username,
        identity: form.identity,
        expiresAt: form.expiresAt,
      });
    if (dialog.value === "review")
      await post(`/households/members/${selected.value?.id}/review`, {
        approved: form.approved,
        reason: form.reason,
        canManageBills: form.canManageBills,
        expiresAt: form.expiresAt,
      });
    if (dialog.value === "edit")
      await put(`/households/members/${selected.value?.id}`, {
        identity: form.identity,
        canManageBills: form.canManageBills,
        expiresAt: form.expiresAt,
        reason: form.reason,
      });
    if (dialog.value === "leave")
      await post(`/households/members/${selected.value?.id}/leave`, {
        reason: form.reason,
      });
    dialog.value = "";
    await reload();
  });
}
async function respond(item: Invitation, accept: boolean) {
  await execute(async () => {
    await post(`/households/invitations/${item.id}/respond`, { accept });
    await reload();
  });
}
async function showHistory(item: Member) {
  await execute(async () => {
    history.value = await get(`/households/members/${item.id}/history`);
    historyOpen.value = true;
  }, "");
}
</script>
<template>
  <PageHeading
    :title="admin ? '家庭成员管理' : '我的家庭'"
    description="清晰管理居住关系，账单权限由物业审核指定。"
    ><el-button
      v-if="
        !admin &&
        !household.membership &&
        !household.applications.some((m) => m.status === 'PENDING')
      "
      type="primary"
      :icon="Plus"
      @click="open('apply')"
      >申请加入家庭</el-button
    ><el-button
      v-if="household.membership?.identity === 'OWNER'"
      type="primary"
      :icon="Plus"
      @click="open('invite')"
      >邀请家庭成员</el-button
    ></PageHeading
  ><el-alert
    v-if="actionError && !dialog"
    :title="actionError"
    type="error"
    :closable="false"
  /><LoadState :loading="loading" :error="error" @retry="reload"
    ><template v-if="admin"
      ><div class="filter-bar">
        <el-select
          v-model="status"
          clearable
          placeholder="全部状态"
          @change="
            page = 1;
            reload();
          "
          ><el-option
            v-for="s in ['PENDING', 'ACTIVE', 'REJECTED', 'LEFT', 'EXPIRED']"
            :key="s"
            :value="s"
            :label="billStatus[s]"
        /></el-select>
      </div>
      <section class="panel table-panel">
        <el-table :data="data.items" empty-text="暂无符合条件的家庭成员。"
          ><el-table-column
            prop="displayName"
            label="居民"
            min-width="100"
          /><el-table-column
            prop="houseLabel"
            label="房屋"
            min-width="190"
          /><el-table-column label="身份" min-width="85"
            ><template #default="{ row }">{{
              billStatus[row.identity]
            }}</template></el-table-column
          ><el-table-column label="状态" min-width="85"
            ><template #default="{ row }">{{
              billStatus[row.status]
            }}</template></el-table-column
          ><el-table-column label="账单权限" width="90"
            ><template #default="{ row }">{{
              row.canManageBills ? "可管理" : "未授权"
            }}</template></el-table-column
          ><el-table-column label="到期时间" min-width="165"
            ><template #default="{ row }">{{
              row.expiresAt ? dateTime(row.expiresAt) : "长期有效"
            }}</template></el-table-column
          ><el-table-column label="操作" width="180" fixed="right"
            ><template #default="{ row }"
              ><el-button
                v-if="row.status === 'PENDING'"
                link
                type="primary"
                @click="open('review', row)"
                >审核</el-button
              ><el-button
                v-if="row.status === 'ACTIVE'"
                link
                type="primary"
                @click="open('edit', row)"
                >变更</el-button
              ><el-button link @click="showHistory(row)">记录</el-button
              ><el-button
                v-if="row.status === 'ACTIVE'"
                link
                type="danger"
                @click="open('leave', row)"
                >退出</el-button
              ></template
            ></el-table-column
          ></el-table
        >
      </section>
      <el-pagination
        v-model:current-page="page"
        :total="data.total"
        :page-size="20"
        layout="total,prev,pager,next"
        @current-change="reload" /></template
    ><template v-else
      ><section class="panel household-header">
        <span class="household-icon"
          ><el-icon><HouseIcon /></el-icon
        ></span>
        <div>
          <h2>{{ household.membership?.houseLabel || "还没有加入家庭" }}</h2>
          <p>
            {{
              household.membership
                ? billStatus[household.membership.identity]
                : "提交居住信息后，由物业审核生效。"
            }}<template v-if="household.membership">
              ·
              {{
                household.membership.canManageBills
                  ? "具有家庭账单管理权限"
                  : "账单管理权限尚未开放"
              }}</template
            >
          </p>
        </div>
        <router-link v-if="auth.user?.canManageBills" to="/bills"
          ><el-button>查看家庭账单</el-button></router-link
        >
      </section>
      <section v-if="household.members.length" class="panel">
        <div class="section-heading">
          <h2>家庭成员</h2>
          <span class="muted">{{ household.members.length }} 人</span>
        </div>
        <div
          v-for="member in household.members"
          :key="member.id"
          class="member-row"
        >
          <span class="avatar">{{ member.displayName.slice(0, 1) }}</span>
          <div class="flex-grow">
            <strong
              >{{ member.displayName }}
              {{ member.userId === auth.user?.id ? "（我）" : "" }}</strong
            >
            <p>
              {{ billStatus[member.identity] }} ·
              {{
                member.expiresAt
                  ? `到期 ${dateTime(member.expiresAt)}`
                  : "长期有效"
              }}<span v-if="member.canManageBills"> · 管理账单</span>
            </p>
          </div>
          <el-button link @click="showHistory(member)">变更记录</el-button
          ><el-button
            v-if="member.userId === auth.user?.id"
            link
            type="danger"
            @click="open('leave', member)"
            >退出家庭</el-button
          >
        </div>
      </section>
      <section class="panel section-space">
        <h2>家庭邀请</h2>
        <el-empty
          v-if="!household.invitations.length"
          description="暂无家庭邀请。"
          :image-size="65"
        />
        <div
          v-for="item in household.invitations"
          :key="item.id"
          class="booking-row"
        >
          <div class="row-title">
            <h3>{{ item.houseLabel }}</h3>
            <span class="status-badge">{{
              billStatus[item.status] || item.status
            }}</span>
          </div>
          <p>
            {{ item.inviterName }} 邀请 {{ item.inviteeName }} 以{{
              billStatus[item.identity]
            }}身份加入
          </p>
          <p class="muted">邀请有效期至 {{ dateTime(item.expiresAt) }}</p>
          <div
            v-if="item.inviteeId === auth.user?.id && item.status === 'PENDING'"
            class="row-actions"
          >
            <el-button
              type="primary"
              :loading="busy"
              @click="respond(item, true)"
              >接受并申请审核</el-button
            ><el-button :disabled="busy" @click="respond(item, false)"
              >拒绝邀请</el-button
            >
          </div>
        </div>
      </section>
      <section v-if="household.applications.length" class="panel section-space">
        <h2>我的申请</h2>
        <div
          v-for="item in household.applications"
          :key="item.id"
          class="binding-record"
        >
          <div>
            <strong
              >{{ item.houseLabel }} · {{ billStatus[item.identity] }}</strong
            >
            <p>
              {{ dateTime(item.createdAt) }}
              {{ item.reason ? "· " + item.reason : "" }}
            </p>
          </div>
          <span class="status-badge">{{ billStatus[item.status] }}</span>
        </div>
      </section></template
    ></LoadState
  >
  <ActionDialog
    :model-value="!!dialog"
    :title="
      (
        {
          apply: '申请加入家庭',
          invite: '邀请家庭成员',
          review: '审核家庭申请',
          edit: '变更成员权限',
          leave: '退出家庭',
        } as Record<string, string>
      )[dialog]
    "
    :busy="busy"
    :error="actionError"
    @update:model-value="!$event && (dialog = '')"
    @submit="save"
    ><el-form label-position="top"
      ><p v-if="selected" class="soft-notice">
        {{ selected.displayName }} · {{ selected.houseLabel }}
      </p>
      <el-form-item v-if="dialog === 'apply'" label="居住房屋" required
        ><el-select v-model="form.houseId" filterable
          ><el-option
            v-for="house in houses"
            :key="house.id"
            :value="house.id"
            :label="house.label" /></el-select></el-form-item
      ><el-form-item v-if="dialog === 'invite'" label="受邀居民账号" required
        ><el-input
          v-model="form.username"
          maxlength="40"
          placeholder="对方需先注册居民账号" /></el-form-item
      ><el-form-item
        v-if="['apply', 'invite', 'edit'].includes(dialog)"
        label="家庭身份"
        ><el-radio-group v-model="form.identity"
          ><el-radio value="OWNER">业主</el-radio
          ><el-radio value="TENANT">租户</el-radio
          ><el-radio value="FAMILY">家庭成员</el-radio></el-radio-group
        ></el-form-item
      ><el-form-item v-if="dialog === 'review'" label="审核结果"
        ><el-radio-group v-model="form.approved"
          ><el-radio :value="true">通过</el-radio
          ><el-radio :value="false">驳回</el-radio></el-radio-group
        ></el-form-item
      ><el-form-item
        v-if="['review', 'edit'].includes(dialog)"
        label="账单管理权限"
        ><el-switch
          v-model="form.canManageBills"
          active-text="允许查询账单和提交异议" /></el-form-item
      ><el-form-item v-if="dialog !== 'leave'" label="成员有效期（留空为长期）"
        ><el-date-picker
          v-model="form.expiresAt"
          type="datetime"
          value-format="YYYY-MM-DDTHH:mm:ss"
          clearable /></el-form-item
      ><el-form-item
        v-if="['review', 'edit', 'leave'].includes(dialog)"
        label="原因或审核说明"
        ><el-input
          v-model="form.reason"
          type="textarea"
          :rows="3"
          maxlength="500"
      /></el-form-item>
      <p v-if="dialog === 'leave'" class="field-description">
        退出后立即失去本家庭的业务权限，历史记录仍会保留。
      </p>
      <p v-if="dialog === 'invite'" class="field-description">
        邀请不会直接授予账单权限；接受后仍须物业审核。
      </p></el-form
    ></ActionDialog
  ><el-dialog v-model="historyOpen" title="成员变更记录" width="620px"
    ><el-empty
      v-if="!history.length"
      description="暂无变更记录。"
    /><el-timeline v-else
      ><el-timeline-item
        v-for="(item, index) in history"
        :key="index"
        :timestamp="dateTime(item.createdAt)"
        ><strong>{{ item.actorName }}</strong>
        <p>{{ item.note || item.action }}</p></el-timeline-item
      ></el-timeline
    ></el-dialog
  >
</template>
