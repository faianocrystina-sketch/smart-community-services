<script setup lang="ts">
import { money, type Comparison } from "../types-billing";
defineProps<{ comparison: Comparison }>();
</script>
<template>
  <section class="assistant-bill-comparison">
    <h3>账单逐项核对</h3>
    <p class="field-description">
      以下金额直接来自已授权的账单快照，由业务服务计算。
    </p>
    <div class="bill-totals">
      <span
        >本期 {{ comparison.currentPeriod }}
        <strong>{{ money(comparison.currentAmount) }}</strong></span
      ><span
        >对比 {{ comparison.previousPeriod || "无上期账单" }}
        <strong>{{
          comparison.previousBillId ? money(comparison.previousAmount) : "—"
        }}</strong></span
      ><span
        >两张账单差额
        <strong>{{
          comparison.previousBillId
            ? money(comparison.difference)
            : "暂无可比记录"
        }}</strong></span
      >
    </div>
    <el-table
      class="comparison-desktop"
      :data="comparison.items"
      empty-text="暂无可对比项目。"
      ><el-table-column
        prop="ruleName"
        label="收费项目"
        min-width="130"
      /><el-table-column label="上期金额" min-width="95"
        ><template #default="{ row }">{{
          comparison.previousBillId ? money(row.previousAmount) : "—"
        }}</template></el-table-column
      ><el-table-column label="本期金额" min-width="95"
        ><template #default="{ row }">{{
          money(row.currentAmount)
        }}</template></el-table-column
      ><el-table-column label="项目差额" min-width="95"
        ><template #default="{ row }">{{
          comparison.previousBillId ? money(row.difference) : "—"
        }}</template></el-table-column
      ></el-table
    >
    <div class="comparison-mobile">
      <article v-for="item in comparison.items" :key="item.ruleCode">
        <strong>{{ item.ruleName }}</strong>
        <dl>
          <div>
            <dt>上期</dt>
            <dd>
              {{ comparison.previousBillId ? money(item.previousAmount) : "—" }}
            </dd>
          </div>
          <div>
            <dt>本期</dt>
            <dd>{{ money(item.currentAmount) }}</dd>
          </div>
          <div>
            <dt>差额</dt>
            <dd>
              {{ comparison.previousBillId ? money(item.difference) : "—" }}
            </dd>
          </div>
        </dl>
      </article>
    </div>
    <div class="row-actions">
      <router-link :to="`/bills/${comparison.billId}`" class="inline-link"
        >查看本期账单及收费依据 →</router-link
      ><router-link
        v-if="comparison.previousBillId"
        :to="`/bills/${comparison.previousBillId}`"
        class="inline-link"
        >查看对比账单 →</router-link
      >
    </div>
  </section>
</template>
