<script setup lang="ts">
import { ref,computed } from 'vue'
import { Search, Plus, ArrowRight } from '@element-plus/icons-vue'
import { get } from '../api'
import type { Repair } from '../types'
import { useAuth } from '../stores/auth'
import { useLoad } from '../composables/useLoad'
import { categories,repairStatuses,dateTime } from '../domain'
import PageHeading from '../components/PageHeading.vue'
import StatusBadge from '../components/StatusBadge.vue'
import LoadState from '../components/LoadState.vue'
import VerifyHint from '../components/VerifyHint.vue'
const auth=useAuth(),items=ref<Repair[]>([]),q=ref(''),status=ref(''),page=ref(1)
const {loading,error,reload}=useLoad(async()=>{items.value=await get<Repair[]>('/repairs',{q:q.value,status:status.value});page.value=1})
const visible=computed(()=>items.value.slice((page.value-1)*12,page.value*12))
</script>
<template><PageHeading :title="auth.user?.role==='ADMIN'?'工单调度':auth.user?.role==='STAFF'?'我的工单':'报事报修'" description="每一步处理都有记录，每一份诉求都有回应。"><router-link v-if="auth.user?.role==='RESIDENT'" to="/repairs/new"><el-button type="primary" :icon="Plus">发起报修</el-button></router-link></PageHeading><VerifyHint /><form class="filter-bar" @submit.prevent="reload"><el-input v-model="q" placeholder="搜索工单标题或内容" :prefix-icon="Search" clearable aria-label="搜索工单" /><el-select v-model="status" placeholder="全部状态" clearable aria-label="工单状态" @change="reload"><el-option v-for="(label,value) in repairStatuses" :key="value" :value="value" :label="label" /></el-select><el-button native-type="submit" :loading="loading">查询</el-button></form><LoadState :loading="loading" :error="error" @retry="reload"><section class="panel list-panel"><el-empty v-if="!items.length" description="暂无符合条件的工单。你可以发起报修或调整筛选条件。" /><router-link v-for="item in visible" :key="item.id" :to="`/repairs/${item.id}`" class="repair-list-row"><div class="work-order-number">#{{String(item.id).padStart(4,'0')}}</div><div class="flex-grow"><div class="row-title"><h3>{{item.title}}</h3><StatusBadge :status="item.status" /></div><p class="list-description">{{item.description}}</p><div class="row-meta"><span>{{categories[item.category]}}</span><span>{{item.location}}</span><span>{{item.assigneeName || '待安排工作人员'}}</span><span>{{dateTime(item.createdAt)}}</span></div></div><el-icon><ArrowRight /></el-icon></router-link><el-pagination v-if="items.length>12" v-model:current-page="page" :total="items.length" :page-size="12" layout="prev,pager,next" /></section><p class="list-footnote">展示最近最多 200 条记录，可使用关键词及状态筛选。</p></LoadState></template>

