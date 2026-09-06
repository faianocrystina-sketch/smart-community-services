<script setup lang="ts">
import { statusLabels } from '../domain'
defineProps<{status:string}>()
</script>
<template><span class="status-badge" :class="status.toLowerCase()">{{statusLabels[status] || status}}</span></template>
