<script setup lang="ts">
import { ref, watch, onMounted } from "vue";
import { get, errorMessage } from "../api";
import { timeRange, type Resource, type Slot, type Page } from "../types-v2";
import { shanghaiTime } from "../domain";
const props = defineProps<{
    resourceId?: number;
    slotIds: number[];
    startsAt: string;
    endsAt: string;
  }>(),
  emit = defineEmits<{
    "update:resourceId": [number | undefined];
    "update:slotIds": [number[]];
  }>();
const resources = ref<Resource[]>([]),
  slots = ref<Slot[]>([]),
  loading = ref(false),
  error = ref("");
onMounted(async () => {
  try {
    resources.value = (
      await get<Page<Resource>>("/resources", { size: 100 })
    ).items;
  } catch (e) {
    error.value = errorMessage(e);
  }
});
watch(
  [() => props.resourceId, () => props.startsAt],
  async () => {
    slots.value = [];
    if (!props.resourceId || !props.startsAt) return;
    loading.value = true;
    error.value = "";
    try {
      slots.value = await get<Slot[]>(`/resources/${props.resourceId}/slots`, {
        date: props.startsAt.slice(0, 10),
      });
    } catch (e) {
      error.value = errorMessage(e);
    } finally {
      loading.value = false;
    }
  },
  { immediate: true },
);
function select(id: number) {
  emit(
    "update:slotIds",
    props.slotIds.includes(id)
      ? props.slotIds.filter((i) => i !== id)
      : [...props.slotIds, id],
  );
}
function chooseCovering() {
  emit(
    "update:slotIds",
    slots.value
      .filter(
        (s) =>
          shanghaiTime(s.startsAt) < shanghaiTime(props.endsAt) &&
          shanghaiTime(s.endsAt) > shanghaiTime(props.startsAt) &&
          s.status === "OPEN",
      )
      .map((s) => s.id),
  );
}
</script>
<template>
  <section class="record-action-panel">
    <el-form-item label="占用公共资源（选填）"
      ><el-select
        :model-value="resourceId"
        clearable
        filterable
        placeholder="使用共享场地时，请选择并预留同一日历"
        @update:model-value="
          emit('update:resourceId', $event || undefined);
          emit('update:slotIds', []);
        "
        ><el-option
          v-for="item in resources"
          :key="item.id"
          :label="item.name"
          :value="item.id"
          :disabled="!item.enabled" /></el-select></el-form-item
    ><template v-if="resourceId"
      ><p v-if="!startsAt" class="field-description">
        先选择活动开始和结束时间，再选择覆盖活动的时段。
      </p>
      <el-alert
        v-if="error"
        :title="error"
        type="error"
        :closable="false"
      /><el-skeleton v-if="loading" animated :rows="2" /><template
        v-else-if="slots.length"
        ><el-button size="small" :disabled="!endsAt" @click="chooseCovering"
          >选择覆盖活动的时段</el-button
        >
        <div class="slot-grid">
          <button
            v-for="slot in slots"
            :key="slot.id"
            type="button"
            class="slot-button"
            :class="{
              selected: slotIds.includes(slot.id),
              full: slot.available < slot.capacity,
            }"
            :disabled="slot.status === 'CLOSED'"
            @click="select(slot.id)"
          >
            <strong>{{ timeRange(slot) }}</strong
            ><small>{{
              slot.status === "CLOSED"
                ? "已关闭"
                : slot.available === slot.capacity
                  ? "空闲"
                  : slotIds.includes(slot.id)
                    ? "已选择，发布时核验"
                    : "已有占用"
            }}</small>
          </button>
        </div>
        <p class="field-description">
          发布活动将独占这些时段；若已有居民预约，发布会被拒绝。取消活动后释放日历占用。
        </p></template
      ></template
    >
  </section>
</template>
