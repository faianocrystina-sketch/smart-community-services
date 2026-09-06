<script setup lang="ts">
withDefaults(
  defineProps<{
    modelValue: boolean;
    title: string;
    busy: boolean;
    error: string;
    confirmText?: string;
    width?: string;
    disabled?: boolean;
  }>(),
  { confirmText: "确认提交", width: "620px", disabled: false },
);
defineEmits<{ "update:modelValue": [boolean]; submit: [] }>();
</script>
<template>
  <el-dialog
    :model-value="modelValue"
    :title="title"
    :width="width"
    :close-on-click-modal="!busy"
    :close-on-press-escape="!busy"
    :show-close="!busy"
    @update:model-value="$emit('update:modelValue', $event)"
    ><el-alert
      v-if="error"
      :title="error"
      type="error"
      :closable="false"
      role="alert"
    /><slot /><template #footer
      ><el-button :disabled="busy" @click="$emit('update:modelValue', false)"
        >取消</el-button
      ><el-button
        type="primary"
        :loading="busy"
        :disabled="disabled"
        @click="$emit('submit')"
        >{{ confirmText }}</el-button
      ></template
    ></el-dialog
  >
</template>
