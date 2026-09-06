<script setup lang="ts">
import { ref,computed } from 'vue'
import { Bell,Check } from '@element-plus/icons-vue'
import { get,post,errorMessage } from '../api'
import { useLoad } from '../composables/useLoad'
import type { Notice } from '../types'
import { dateTime } from '../domain'
import PageHeading from '../components/PageHeading.vue'
import LoadState from '../components/LoadState.vue'
const items=ref<Notice[]>([]),unread=ref(false),busy=ref<number|null>(null),actionError=ref('')
const {loading,error,reload}=useLoad(async()=>{items.value=await get<Notice[]>('/notifications')})
const visible=computed(()=>unread.value?items.value.filter(n=>!n.read):items.value)
async function mark(item:Notice){busy.value=item.id;actionError.value='';try{await post(`/notifications/${item.id}/read`);item.read=true}catch(e){actionError.value=errorMessage(e)}finally{busy.value=null}}
</script>
<template><PageHeading title="消息中心" description="认证结果、事项进度与活动提醒，及时送达。"><el-button :loading="loading" @click="reload">刷新消息</el-button></PageHeading><el-switch v-model="unread" active-text="只看未读" class="tabs-space" /><el-alert v-if="actionError" :title="actionError" type="error" :closable="false" /><LoadState :loading="loading" :error="error" @retry="reload"><section class="panel list-panel"><el-empty v-if="!visible.length" :description="unread?'所有消息都已读完。':'暂时没有新消息，事项进度更新后会在这里提醒你。'" /><article v-for="item in visible" :key="item.id" class="notification-row" :class="{unread:!item.read}"><span class="notification-icon"><el-icon><Bell /></el-icon></span><div class="flex-grow"><div class="row-title"><h3>{{item.title}}</h3><span v-if="!item.read" class="status-badge assigned">未读</span></div><p class="prose-text">{{item.content}}</p><small class="muted">{{dateTime(item.createdAt)}}</small></div><el-button v-if="!item.read" link type="primary" :icon="Check" :loading="busy===item.id" @click="mark(item)">标为已读</el-button></article></section></LoadState></template>

