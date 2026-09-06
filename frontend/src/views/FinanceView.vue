<script setup lang="ts">
import { reactive, ref, watch } from "vue";
import { useRoute } from "vue-router";
import { Plus } from "@element-plus/icons-vue";
import { get, post, put } from "../api";
import { useAuth } from "../stores/auth";
import { useLoad } from "../composables/useLoad";
import { useAction } from "../composables/useAction";
import { dateTime } from "../domain";
import { emptyPage, today, type Page } from "../types-v2";
import {
  money,
  billStatus,
  type FeeRule,
  type Batch,
  type Payment,
  type Dispute,
} from "../types-billing";
import type { House } from "../types";
import PageHeading from "../components/PageHeading.vue";
import LoadState from "../components/LoadState.vue";
import ActionDialog from "../components/ActionDialog.vue";
const auth = useAuth(),
  route = useRoute(),
  tab = ref(
    ["rules", "batches", "payments", "disputes"].includes(
      String(route.query.tab),
    )
      ? String(route.query.tab)
      : "rules",
  ),
  page = ref(1),
  rules = ref(emptyPage<FeeRule>()),
  batches = ref(emptyPage<Batch>()),
  payments = ref(emptyPage<Payment>()),
  disputes = ref(emptyPage<Dispute>()),
  houses = ref<House[]>([]),
  approvedRules = ref<FeeRule[]>([]),
  dialog = ref(""),
  editId = ref<number | null>(null),
  batch = ref<Batch | null>(null),
  payment = ref<Payment | null>(null),
  dispute = ref<Dispute | null>(null);
const rule = reactive({
    code: "",
    name: "",
    unit: "户",
    unitPrice: "0.00",
    quantity: "1",
    description: "",
    status: "DRAFT",
  }),
  preview = reactive({
    period: today().slice(0, 7),
    houseIds: [] as number[],
    ruleIds: [] as number[],
    dueDate: today(),
  }),
  review = reactive({ approved: true, reason: "", reply: "" });
const { busy, actionError, execute } = useAction(),
  { loading, error, reload } = useLoad(async () => {
    const p = { page: page.value, size: 20 };
    if (tab.value === "rules")
      rules.value = await get<Page<FeeRule>>("/billing/rules", p);
    if (tab.value === "batches")
      batches.value = await get<Page<Batch>>("/billing/batches", p);
    if (tab.value === "payments")
      payments.value = await get<Page<Payment>>("/billing/payments", p);
    if (tab.value === "disputes")
      disputes.value = await get<Page<Dispute>>("/billing/disputes", p);
  });
watch(
  () => route.query.tab,
  (value) => {
    tab.value = ["rules", "batches", "payments", "disputes"].includes(
      String(value),
    )
      ? String(value)
      : "rules";
    page.value = 1;
    reload();
  },
);
function edit(item: FeeRule | null) {
  editId.value = item?.id || null;
  Object.assign(rule, {
    code: item?.code || "",
    name: item?.name || "",
    unit: item?.unit || "户",
    unitPrice: item?.unitPrice || "0.00",
    quantity: item?.quantity || "1",
    description: item?.description || "",
    status: item?.status || "DRAFT",
  });
  dialog.value = "rule";
  actionError.value = "";
}
async function startBatch() {
  await execute(async () => {
    houses.value = await get<House[]>("/houses");
    approvedRules.value = (
      await get<Page<FeeRule>>("/billing/rules", {
        status: "APPROVED",
        size: 100,
      })
    ).items;
    Object.assign(preview, {
      period: today().slice(0, 7),
      houseIds: [],
      ruleIds: [],
      dueDate: today(),
    });
    dialog.value = "preview";
  }, "");
}
async function showBatch(id: number) {
  await execute(async () => {
    batch.value = await get<Batch>(`/billing/batches/${id}`);
    dialog.value = "batch";
  }, "");
}
function openPayment(item: Payment) {
  payment.value = item;
  Object.assign(review, { approved: true, reason: "", reply: "" });
  dialog.value = "payment";
  actionError.value = "";
}
function openDispute(item: Dispute) {
  dispute.value = item;
  Object.assign(review, { approved: true, reason: "", reply: "" });
  dialog.value = "dispute";
  actionError.value = "";
}
async function save() {
  if (dialog.value === "rule" && !/^[A-Za-z0-9_]{2,40}$/.test(rule.code)) {
    actionError.value = "规则编号需为 2 至 40 位字母、数字或下划线。";
    return;
  }
  if (
    dialog.value === "rule" &&
    (!rule.code.trim() ||
      !rule.name.trim() ||
      !rule.unit.trim() ||
      !/^\d+(\.\d{1,4})?$/.test(rule.unitPrice) ||
      !/^\d+(\.\d{1,4})?$/.test(rule.quantity))
  ) {
    actionError.value = "请填写项目编号、名称、单位及有效的十进制单价和数量。";
    return;
  }
  if (
    dialog.value === "preview" &&
    (!preview.period ||
      !preview.dueDate ||
      !preview.houseIds.length ||
      !preview.ruleIds.length)
  ) {
    actionError.value = "请选择账期、到期日、房屋和已批准的收费规则。";
    return;
  }
  if (dialog.value === "payment" && !review.approved && !review.reason.trim()) {
    actionError.value = "驳回收款登记时须说明原因。";
    return;
  }
  if (dialog.value === "dispute" && !review.reply.trim()) {
    actionError.value = "请填写财务核查回复。";
    return;
  }
  await execute(async () => {
    if (dialog.value === "rule") {
      if (editId.value) await put(`/billing/rules/${editId.value}`, rule);
      else await post("/billing/rules", rule);
    }
    if (dialog.value === "preview") {
      batch.value = await post<Batch>("/billing/batches/preview", preview);
      dialog.value = "batch";
      return;
    }
    if (dialog.value === "batch" && batch.value?.status === "PREVIEW")
      batch.value = await post<Batch>(
        `/billing/batches/${batch.value.id}/publish`,
      );
    if (dialog.value === "payment")
      await post(`/billing/payments/${payment.value?.id}/review`, {
        approved: review.approved,
        reason: review.reason,
      });
    if (dialog.value === "dispute")
      await post(`/billing/disputes/${dispute.value?.id}/reply`, {
        reply: review.reply,
      });
    dialog.value = "";
    await reload();
  });
}
</script>
<template>
  <PageHeading
    title="财务工作台"
    description="先预览后发布，线下收款由另一位同事独立复核。"
    ><router-link to="/bills"><el-button>全部账单</el-button></router-link
    ><el-button
      v-if="tab === 'rules'"
      type="primary"
      :icon="Plus"
      @click="edit(null)"
      >新增收费规则</el-button
    ><el-button
      v-if="tab === 'batches'"
      type="primary"
      :icon="Plus"
      :loading="busy"
      @click="startBatch"
      >生成账单预览</el-button
    ></PageHeading
  ><el-alert
    title="本平台记录线下收款与复核过程，不发起在线支付。演示环境请使用虚构金额和凭据。"
    type="info"
    :closable="false"
  /><el-radio-group
    v-model="tab"
    class="tabs-space wrapping-tabs"
    @change="
      page = 1;
      reload();
    "
    ><el-radio-button value="rules">收费规则</el-radio-button
    ><el-radio-button value="batches">账单批次</el-radio-button
    ><el-radio-button value="payments">收款复核</el-radio-button
    ><el-radio-button value="disputes"
      >账单异议</el-radio-button
    ></el-radio-group
  ><el-alert
    v-if="actionError && !dialog"
    :title="actionError"
    type="error"
    :closable="false"
  /><LoadState :loading="loading" :error="error" @retry="reload"
    ><section class="panel table-panel">
      <el-table
        v-if="tab === 'rules'"
        :data="rules.items"
        empty-text="暂无收费规则，先创建并批准收费项目。"
        ><el-table-column
          prop="name"
          label="收费项目"
          min-width="150"
        /><el-table-column
          prop="code"
          label="编号"
          min-width="110"
        /><el-table-column label="单价" min-width="110"
          ><template #default="{ row }"
            >{{ money(row.unitPrice) }} / {{ row.unit }}</template
          ></el-table-column
        ><el-table-column
          prop="quantity"
          label="数量"
          width="85"
        /><el-table-column label="版本 / 状态" min-width="130"
          ><template #default="{ row }"
            >v{{ row.version }} · {{ billStatus[row.status] }}</template
          ></el-table-column
        ><el-table-column label="操作" width="90" fixed="right"
          ><template #default="{ row }"
            ><el-button link type="primary" @click="edit(row)"
              >编辑规则</el-button
            ></template
          ></el-table-column
        ></el-table
      ><el-table
        v-if="tab === 'batches'"
        :data="batches.items"
        empty-text="暂无账单批次。"
        ><el-table-column
          prop="period"
          label="账期"
          min-width="100"
        /><el-table-column
          prop="newItemCount"
          label="新增项目"
          width="100"
        /><el-table-column
          prop="duplicateItemCount"
          label="已存在项目"
          width="110"
        /><el-table-column label="新增合计" min-width="130"
          ><template #default="{ row }">{{
            money(row.totalAmount)
          }}</template></el-table-column
        ><el-table-column label="状态" min-width="110"
          ><template #default="{ row }">{{
            billStatus[row.status]
          }}</template></el-table-column
        ><el-table-column label="操作" width="110" fixed="right"
          ><template #default="{ row }"
            ><el-button
              link
              type="primary"
              :loading="busy"
              @click="showBatch(row.id)"
              >核对明细</el-button
            ></template
          ></el-table-column
        ></el-table
      ><el-table
        v-if="tab === 'payments'"
        :data="payments.items"
        empty-text="暂无线下收款登记。"
        ><el-table-column
          prop="reference"
          label="凭据编号"
          min-width="150"
        /><el-table-column label="账单" width="90"
          ><template #default="{ row }"
            ><router-link :to="`/bills/${row.billId}`" class="inline-link"
              >#{{ row.billId }}</router-link
            ></template
          ></el-table-column
        ><el-table-column label="登记金额" min-width="110"
          ><template #default="{ row }">{{
            money(row.amount)
          }}</template></el-table-column
        ><el-table-column
          prop="registeredByName"
          label="登记人"
          width="100"
        /><el-table-column label="状态" min-width="90"
          ><template #default="{ row }">{{
            billStatus[row.status]
          }}</template></el-table-column
        ><el-table-column label="操作" width="140" fixed="right"
          ><template #default="{ row }"
            ><el-button
              v-if="row.status === 'PENDING'"
              link
              type="primary"
              :disabled="row.registeredBy === auth.user?.id"
              @click="openPayment(row)"
              >{{
                row.registeredBy === auth.user?.id
                  ? "需其他财务复核"
                  : "核对登记"
              }}</el-button
            ><span v-else class="muted">{{
              row.reviewedByName || "已处理"
            }}</span></template
          ></el-table-column
        ></el-table
      ><el-table
        v-if="tab === 'disputes'"
        :data="disputes.items"
        empty-text="暂无账单异议。"
        ><el-table-column
          prop="residentName"
          label="居民"
          width="110"
        /><el-table-column label="账单" width="90"
          ><template #default="{ row }"
            ><router-link :to="`/bills/${row.billId}`" class="inline-link"
              >#{{ row.billId }}</router-link
            ></template
          ></el-table-column
        ><el-table-column
          prop="content"
          label="异议内容"
          min-width="240"
          show-overflow-tooltip
        /><el-table-column label="状态" width="95"
          ><template #default="{ row }">{{
            billStatus[row.status]
          }}</template></el-table-column
        ><el-table-column label="操作" width="90" fixed="right"
          ><template #default="{ row }"
            ><el-button link type="primary" @click="openDispute(row)">{{
              row.status === "PENDING" ? "核查回复" : "查看回复"
            }}</el-button></template
          ></el-table-column
        ></el-table
      >
    </section>
    <el-pagination
      v-model:current-page="page"
      :total="({ rules, batches, payments, disputes } as any)[tab].total"
      :page-size="20"
      layout="total,prev,pager,next"
      @current-change="reload"
  /></LoadState>
  <ActionDialog
    :model-value="!!dialog"
    :title="
      (
        {
          rule: '收费规则',
          preview: '生成账单预览',
          batch: '核对发布快照',
          payment: '复核线下收款',
          dispute: '账单异议核查',
        } as Record<string, string>
      )[dialog]
    "
    :busy="busy"
    :error="actionError"
    :width="dialog === 'batch' ? '900px' : '640px'"
    :confirm-text="
      dialog === 'preview'
        ? '计算并预览'
        : dialog === 'batch'
          ? '确认发布'
          : '确认提交'
    "
    :disabled="
      (dialog === 'batch' && batch?.status !== 'PREVIEW') ||
      (dialog === 'dispute' && dispute?.status !== 'PENDING')
    "
    @update:model-value="!$event && (dialog = '')"
    @submit="save"
    ><el-form label-position="top"
      ><template v-if="dialog === 'rule'"
        ><div class="form-columns">
          <el-form-item label="规则编号" required
            ><el-input
              v-model="rule.code"
              :disabled="!!editId"
              maxlength="40"
              placeholder="2 至 40 位字母、数字或下划线" /></el-form-item
          ><el-form-item label="收费名称" required
            ><el-input v-model="rule.name" maxlength="120" /></el-form-item
          ><el-form-item label="单价（元）" required
            ><el-input
              v-model="rule.unitPrice"
              inputmode="decimal" /></el-form-item
          ><el-form-item label="数量" required
            ><el-input
              v-model="rule.quantity"
              inputmode="decimal" /></el-form-item
          ><el-form-item label="计量单位" required
            ><el-input v-model="rule.unit" maxlength="20" /></el-form-item
          ><el-form-item label="状态"
            ><el-select v-model="rule.status"
              ><el-option
                v-for="s in ['DRAFT', 'APPROVED', 'DISABLED']"
                :key="s"
                :value="s"
                :label="billStatus[s]" /></el-select
          ></el-form-item>
        </div>
        <el-form-item label="收费依据与说明"
          ><el-input
            v-model="rule.description"
            type="textarea"
            :rows="4"
            maxlength="5000"
        /></el-form-item>
        <p class="field-description">
          保存产生新的规则版本，已发布账单的原始快照不会被覆盖。
        </p></template
      ><template v-if="dialog === 'preview'"
        ><div class="form-columns">
          <el-form-item label="账期" required
            ><el-date-picker
              v-model="preview.period"
              type="month"
              value-format="YYYY-MM" /></el-form-item
          ><el-form-item label="到期日" required
            ><el-date-picker
              v-model="preview.dueDate"
              value-format="YYYY-MM-DD"
          /></el-form-item>
        </div>
        <el-form-item label="收费房屋" required
          ><el-select
            v-model="preview.houseIds"
            multiple
            filterable
            collapse-tags
            collapse-tags-tooltip
            ><el-option
              v-for="house in houses"
              :key="house.id"
              :label="house.label"
              :value="house.id" /></el-select></el-form-item
        ><el-button
          link
          type="primary"
          @click="preview.houseIds = houses.map((h) => h.id)"
          >选择已加载的全部房屋（{{ houses.length }}）</el-button
        ><el-form-item label="已批准收费规则" required
          ><el-select v-model="preview.ruleIds" multiple
            ><el-option
              v-for="item in approvedRules"
              :key="item.id"
              :value="item.id"
              :label="`${item.name} · v${item.version} · ${money(item.unitPrice)}/${item.unit}`" /></el-select></el-form-item></template
      ><template v-if="dialog === 'batch' && batch"
        ><div class="bill-totals">
          <span>{{ batch.period }} 账期</span
          ><span>新增 {{ batch.newItemCount }} 项</span
          ><span>排除重复 {{ batch.duplicateItemCount }} 项</span
          ><strong>{{ money(batch.totalAmount) }}</strong>
        </div>
        <el-table :data="batch.lines"
          ><el-table-column
            prop="houseLabel"
            label="房屋"
            min-width="180"
          /><el-table-column
            prop="ruleName"
            label="项目"
            min-width="150"
          /><el-table-column label="版本" width="75"
            ><template #default="{ row }"
              >v{{ row.ruleVersion }}</template
            ></el-table-column
          ><el-table-column
            prop="quantity"
            label="数量"
            width="85"
          /><el-table-column label="金额" width="115"
            ><template #default="{ row }">{{
              money(row.amount)
            }}</template></el-table-column
          ><el-table-column label="差异" min-width="120"
            ><template #default="{ row }">{{
              row.duplicate ? "已收费，不再生成" : "新增收费项目"
            }}</template></el-table-column
          ></el-table
        >
        <p class="field-description">
          发布时会再次校验规则版本和重复项目。冲突时须重新生成预览。
        </p>
        <router-link
          v-for="bill in batch.bills"
          :key="bill.id"
          :to="`/bills/${bill.id}`"
          class="linked-record"
          ><span>{{ bill.houseLabel }}</span
          ><strong>{{ money(bill.totalAmount) }} →</strong></router-link
        ></template
      ><template v-if="dialog === 'payment' && payment"
        ><div class="soft-notice">
          <strong
            >{{ money(payment.amount) }} ·
            {{ billStatus[payment.method] }}</strong
          >
          <p>凭据：{{ payment.reference }}</p>
          <p>
            登记：{{ payment.registeredByName }} ·
            {{ dateTime(payment.receivedAt) }}
          </p>
          <p>{{ payment.note }}</p>
        </div>
        <el-form-item label="复核结果"
          ><el-radio-group v-model="review.approved"
            ><el-radio :value="true">通过，计入收款</el-radio
            ><el-radio :value="false">驳回登记</el-radio></el-radio-group
          ></el-form-item
        ><el-form-item label="复核说明"
          ><el-input
            v-model="review.reason"
            type="textarea"
            :rows="3"
            maxlength="1000" /></el-form-item></template
      ><template v-if="dialog === 'dispute' && dispute"
        ><div class="soft-notice">
          <strong
            >{{ dispute.residentName }} · 账单 #{{ dispute.billId }}</strong
          >
          <p>{{ dispute.content }}</p>
        </div>
        <el-form-item
          v-if="dispute.status === 'PENDING'"
          label="财务核查回复"
          required
          ><el-input
            v-model="review.reply"
            type="textarea"
            :rows="5"
            maxlength="3000"
        /></el-form-item>
        <p v-else class="prose-text">{{ dispute.reply }}</p>
        <p class="field-description">
          回复后如需更正金额，请进入账单新增调整记录。
        </p></template
      ></el-form
    ></ActionDialog
  >
</template>
