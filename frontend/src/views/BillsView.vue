<script setup lang="ts">
import { computed, reactive, ref } from "vue";
import { useRoute } from "vue-router";
import { get, post } from "../api";
import { useAuth } from "../stores/auth";
import { hasPermission } from "../permissions";
import { useLoad } from "../composables/useLoad";
import { useAction } from "../composables/useAction";
import { dateTime } from "../domain";
import { emptyPage, type Page } from "../types-v2";
import {
  money,
  billStatus,
  type Bill,
  type BillDetail,
  type Comparison,
} from "../types-billing";
import PageHeading from "../components/PageHeading.vue";
import LoadState from "../components/LoadState.vue";
import ActionDialog from "../components/ActionDialog.vue";
const auth = useAuth(),
  route = useRoute(),
  finance = computed(() => hasPermission(auth.user, "FINANCE")),
  data = ref(emptyPage<Bill>()),
  page = ref(1),
  period = ref(""),
  status = ref(""),
  detail = ref<BillDetail | null>(null),
  comparison = ref<Comparison | null>(null),
  dialog = ref("");
const form = reactive({
  content: "",
  amount: "",
  reason: "",
  reference: "",
  method: "BANK_TRANSFER",
  receivedAt: "",
  note: "",
  paymentId: undefined as number | undefined,
});
const { busy, actionError, execute } = useAction(),
  { loading, error, reload } = useLoad(async () => {
    data.value = await get<Page<Bill>>("/bills", {
      page: page.value,
      size: 12,
      period: period.value,
      status: status.value,
    });
    const id = Number(route.params.id || route.query.id);
    if (id && !detail.value) await inspect(id);
  });
async function inspect(id: number) {
  await execute(async () => {
    detail.value = await get<BillDetail>(`/bills/${id}`);
    comparison.value = null;
  }, "");
}
function open(kind: string, paymentId?: number) {
  dialog.value = kind;
  actionError.value = "";
  Object.assign(form, {
    content: "",
    amount: "",
    reason: "",
    reference: "",
    method: "BANK_TRANSFER",
    receivedAt: new Date(Date.now() + 8 * 3600 * 1000)
      .toISOString()
      .slice(0, 19),
    note: "",
    paymentId,
  });
}
async function compare() {
  if (detail.value)
    await execute(async () => {
      comparison.value = await get<Comparison>(
        `/bills/${detail.value!.id}/compare`,
      );
    }, "");
}
async function save() {
  if (!detail.value) return;
  if (dialog.value === "dispute" && !form.content.trim()) {
    actionError.value = "请描述对账单的疑问。";
    return;
  }
  if (
    ["adjustment", "reversal"].includes(dialog.value) &&
    !form.reason.trim()
  ) {
    actionError.value = "请填写变更原因。";
    return;
  }
  if (
    ["adjustment", "payment"].includes(dialog.value) &&
    !/^[-+]?\d+(\.\d{1,2})?$/.test(form.amount)
  ) {
    actionError.value = "金额请填写十进制数，最多两位小数。";
    return;
  }
  if (
    dialog.value === "payment" &&
    (!form.reference.trim() || !form.receivedAt)
  ) {
    actionError.value = "请填写唯一的线下凭据编号和收款时间。";
    return;
  }
  await execute(async () => {
    const path = `/bills/${detail.value!.id}`;
    if (dialog.value === "dispute")
      await post(`${path}/disputes`, { content: form.content });
    if (dialog.value === "adjustment")
      await post(`${path}/adjustments`, {
        amount: form.amount,
        reason: form.reason,
      });
    if (dialog.value === "payment")
      await post(`${path}/payments`, {
        reference: form.reference,
        amount: form.amount,
        method: form.method,
        receivedAt: form.receivedAt,
        note: form.note,
      });
    if (dialog.value === "reversal")
      await post(`${path}/reversals`, {
        paymentId: form.paymentId,
        reason: form.reason,
      });
    detail.value = await get<BillDetail>(path);
    dialog.value = "";
    comparison.value = null;
    await reload();
  });
}
const pendingDispute = computed(() =>
  detail.value?.disputes.some((d) => d.status === "PENDING"),
);
</script>
<template>
  <PageHeading
    :title="finance ? '家庭账单查询' : '我的家庭账单'"
    description="金额和差额由系统计算，原始收费明细与调整记录分别保留。"
    ><router-link v-if="finance" to="/finance"
      ><el-button type="primary">财务工作台</el-button></router-link
    ><router-link v-else to="/household"
      ><el-button>家庭权限</el-button></router-link
    ></PageHeading
  >
  <div class="filter-bar">
    <el-date-picker
      v-model="period"
      type="month"
      value-format="YYYY-MM"
      placeholder="选择账期"
      clearable
      @change="
        page = 1;
        reload();
      "
    /><el-select
      v-model="status"
      placeholder="全部状态"
      clearable
      @change="
        page = 1;
        reload();
      "
      ><el-option value="PUBLISHED" label="已发布" /><el-option
        value="SETTLED"
        label="已结清" /></el-select
    ><el-button :loading="loading" @click="reload">查询</el-button>
  </div>
  <el-alert
    v-if="actionError && !dialog && !detail"
    :title="actionError"
    type="error"
    :closable="false"
  /><LoadState :loading="loading" :error="error" @retry="reload"
    ><section class="panel list-panel">
      <el-empty
        v-if="!data.items.length"
        description="本家庭暂时没有相关账单，物业发布后可在这里查看。"
      /><button
        v-for="bill in data.items"
        :key="bill.id"
        class="bill-row"
        @click="inspect(bill.id)"
      >
        <div>
          <h3>
            {{ bill.period }} 期账单
            <span
              class="status-badge"
              :class="bill.status === 'SETTLED' ? 'approved' : 'pending'"
              >{{ billStatus[bill.status] }}</span
            >
          </h3>
          <p>{{ bill.houseLabel }} · 到期 {{ bill.dueDate }}</p>
        </div>
        <div class="bill-amount">
          <strong>{{ money(bill.totalAmount) }}</strong
          ><small>待核对余额 {{ money(bill.outstandingAmount) }}</small>
        </div>
      </button>
    </section>
    <el-pagination
      v-model:current-page="page"
      :total="data.total"
      :page-size="12"
      layout="total,prev,pager,next"
      @current-change="reload"
  /></LoadState>
  <el-dialog
    :model-value="!!detail"
    title="账单明细"
    width="900px"
    @close="detail = null"
    ><template v-if="detail"
      ><el-alert
        v-if="actionError && !dialog"
        :title="actionError"
        type="error"
        :closable="false"
      />
      <div class="bill-detail-header">
        <div>
          <h2>{{ detail.period }} · {{ detail.houseLabel }}</h2>
          <p>账单 #{{ detail.id }} · 到期 {{ detail.dueDate }}</p>
        </div>
        <strong>{{ money(detail.totalAmount) }}</strong>
      </div>
      <div class="bill-totals">
        <span
          >原始金额 <strong>{{ money(detail.originalAmount) }}</strong></span
        ><span
          >已复核收款 <strong>{{ money(detail.paidAmount) }}</strong></span
        ><span
          >待核对余额
          <strong>{{ money(detail.outstandingAmount) }}</strong></span
        >
      </div>
      <el-alert
        title="收款方式为线下登记，复核通过后才计入已收款；此页面不提供在线支付。"
        type="info"
        :closable="false"
      /><el-tabs
        ><el-tab-pane label="收费明细"
          ><div class="table-scroll">
            <el-table :data="detail.items"
              ><el-table-column
                prop="ruleName"
                label="收费项目"
                min-width="120"
              /><el-table-column label="规则版本" width="95"
                ><template #default="{ row }"
                  >v{{ row.ruleVersion }}</template
                ></el-table-column
              ><el-table-column
                prop="unitPrice"
                label="单价（元）"
                min-width="95"
              /><el-table-column label="数量" min-width="95"
                ><template #default="{ row }"
                  >{{ row.quantity }} {{ row.unit }}</template
                ></el-table-column
              ><el-table-column label="金额" min-width="100"
                ><template #default="{ row }">{{
                  money(row.amount)
                }}</template></el-table-column
              ></el-table
            >
          </div>
          <div
            v-for="item in detail.items.filter((i) => i.description)"
            :key="item.id"
            class="soft-notice"
          >
            <strong>{{ item.ruleName }} · 收费依据</strong>
            <p>{{ item.description }}</p>
          </div>
          <el-button :loading="busy" @click="compare">与上一账期比较</el-button>
          <div v-if="comparison" class="section-space">
            <p v-if="!comparison.previousBillId" class="muted">
              暂无上一账期可比账单。
            </p>
            <template v-else
              ><p>
                {{ comparison.previousPeriod }} →
                {{ comparison.currentPeriod }} · 差额
                <strong>{{ money(comparison.difference) }}</strong>
              </p>
              <el-table :data="comparison.items"
                ><el-table-column
                  prop="ruleName"
                  label="项目" /><el-table-column
                  prop="previousAmount"
                  label="上期（元）" /><el-table-column
                  prop="currentAmount"
                  label="本期（元）" /><el-table-column
                  prop="difference"
                  label="差额（元）" /></el-table
            ></template></div></el-tab-pane
        ><el-tab-pane label="异议与回复"
          ><el-empty
            v-if="!detail.disputes.length"
            description="暂无账单异议。"
            :image-size="65"
          />
          <div
            v-for="item in detail.disputes"
            :key="item.id"
            class="booking-row"
          >
            <div class="row-title">
              <h3>{{ item.residentName }}</h3>
              <span>{{ billStatus[item.status] }}</span>
            </div>
            <p class="prose-text">{{ item.content }}</p>
            <div v-if="item.reply" class="soft-notice">
              <strong>财务回复</strong>
              <p>{{ item.reply }}</p>
            </div>
          </div></el-tab-pane
        ><el-tab-pane label="线下收款"
          ><el-empty
            v-if="!detail.payments.length"
            description="暂无线下收款记录。"
            :image-size="65"
          />
          <div
            v-for="item in detail.payments"
            :key="item.id"
            class="booking-row"
          >
            <div class="row-title">
              <h3>{{ money(item.amount) }} · {{ billStatus[item.method] }}</h3>
              <span>{{ billStatus[item.status] }}</span>
            </div>
            <p>凭据 {{ item.reference }} · {{ dateTime(item.receivedAt) }}</p>
            <p class="muted">
              登记：{{ item.registeredByName }} · 复核：{{
                item.reviewedByName || "待复核"
              }}
              {{ item.reason ? "· " + item.reason : "" }}
            </p>
            <el-button
              v-if="finance && item.status === 'APPROVED'"
              type="danger"
              link
              @click="open('reversal', item.id)"
              >冲正此笔登记</el-button
            >
          </div></el-tab-pane
        ><el-tab-pane label="调整记录"
          ><el-empty
            v-if="!detail.adjustments.length"
            description="暂无调整，原始明细保持完整。"
            :image-size="65"
          />
          <div
            v-for="item in detail.adjustments"
            :key="item.id"
            class="booking-row"
          >
            <h3>
              {{ item.kind === "PAYMENT_REVERSAL" ? "收款冲正" : "收费调整" }} ·
              {{ money(item.amount) }}
            </h3>
            <p>{{ item.reason }}</p>
            <small class="muted"
              >{{ item.actorName }} · {{ dateTime(item.createdAt) }}</small
            >
          </div></el-tab-pane
        ></el-tabs
      >
      <div class="detail-actions">
        <template v-if="finance"
          ><el-button
            type="primary"
            :disabled="detail.status === 'SETTLED' || pendingDispute"
            @click="open('payment')"
            >登记线下收款</el-button
          ><el-button
            :disabled="detail.status === 'SETTLED' || pendingDispute"
            @click="open('adjustment')"
            >新增费用调整</el-button
          ><span v-if="pendingDispute" class="field-description"
            >请先回复待处理异议。</span
          ></template
        ><el-button
          v-else
          type="primary"
          :disabled="pendingDispute"
          @click="open('dispute')"
          >{{ pendingDispute ? "已有异议待回复" : "对账单提出异议" }}</el-button
        >
      </div></template
    ></el-dialog
  >
  <ActionDialog
    :model-value="!!dialog"
    :title="
      (
        {
          dispute: '提出账单异议',
          adjustment: '记录费用调整',
          payment: '登记线下收款',
          reversal: '冲正收款登记',
        } as Record<string, string>
      )[dialog]
    "
    :busy="busy"
    :error="actionError"
    @update:model-value="!$event && (dialog = '')"
    @submit="save"
    ><el-form label-position="top"
      ><el-form-item v-if="dialog === 'dispute'" label="异议内容" required
        ><el-input
          v-model="form.content"
          type="textarea"
          :rows="5"
          maxlength="2000"
          placeholder="请说明对应收费项目及具体疑问" /></el-form-item
      ><el-form-item
        v-if="['payment', 'adjustment'].includes(dialog)"
        :label="
          dialog === 'payment'
            ? '实际线下收款金额（元）'
            : '调整差额（元，可为负数）'
        "
        required
        ><el-input
          v-model="form.amount"
          inputmode="decimal"
          placeholder="例如：20.00" /></el-form-item
      ><template v-if="dialog === 'payment'"
        ><el-form-item label="唯一凭据编号" required
          ><el-input
            v-model="form.reference"
            maxlength="120"
            placeholder="请输入线下凭据或演示凭据编号"
        /></el-form-item>
        <div class="form-columns">
          <el-form-item label="线下方式"
            ><el-select v-model="form.method"
              ><el-option
                v-for="m in ['CASH', 'BANK_TRANSFER', 'OTHER']"
                :key="m"
                :value="m"
                :label="billStatus[m]" /></el-select></el-form-item
          ><el-form-item label="收款时间"
            ><el-date-picker
              v-model="form.receivedAt"
              type="datetime"
              value-format="YYYY-MM-DDTHH:mm:ss"
          /></el-form-item>
        </div>
        <el-form-item label="登记说明"
          ><el-input
            v-model="form.note"
            type="textarea"
            :rows="3"
            maxlength="1000"
        /></el-form-item>
        <p class="field-description">
          登记后须另一位财务人员或管理员复核，不会发起真实线上支付。
        </p></template
      ><el-form-item
        v-if="['adjustment', 'reversal'].includes(dialog)"
        label="原因"
        required
        ><el-input
          v-model="form.reason"
          type="textarea"
          :rows="4"
          maxlength="1000"
      /></el-form-item>
      <p v-if="dialog === 'reversal'" class="field-description">
        冲正会撤销已复核收款对余额的影响，保留原始凭据和复核历史。
      </p></el-form
    ></ActionDialog
  >
</template>
