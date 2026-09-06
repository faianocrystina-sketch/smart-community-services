<script setup lang="ts">
import { nextTick,onUnmounted,ref } from 'vue'
import { get,errorMessage } from '../api'
import { useLoad } from '../composables/useLoad'
import { categories,repairStatuses } from '../domain'
import type { Statistics } from '../types'
import PageHeading from '../components/PageHeading.vue'
import LoadState from '../components/LoadState.vue'
const chartsReady=ref(false),chartError=ref('');const data=ref<Statistics|null>(null),categoryElement=ref<HTMLElement|null>(null),statusElement=ref<HTMLElement|null>(null)
let dispose:()=>void=()=>{}
const {loading,error,reload}=useLoad(async()=>{chartsReady.value=false;chartError.value='';data.value=await get<Statistics>('/statistics');setTimeout(()=>renderCharts().catch(e=>{chartError.value=errorMessage(e)}),0)})
async function renderCharts(){await nextTick();if(!data.value||!categoryElement.value||!statusElement.value)return
 const echarts=await import('../charts');dispose()
 if(!categoryElement.value||!statusElement.value)return
 const category=echarts.init(categoryElement.value),status=echarts.init(statusElement.value)
 category.setOption({animation:false,tooltip:{trigger:'item'},color:['#087f70','#4f9f8d','#8bbeb0','#c7dcd4'],legend:{bottom:0,textStyle:{color:'#63766f'}},series:[{type:'pie',radius:['48%','70%'],center:['50%','44%'],label:{show:false},data:data.value.categories.map(item=>({name:categories[item.category],value:item.count}))}]})
 status.setOption({animation:false,tooltip:{trigger:'axis'},grid:{top:20,bottom:35,left:70,right:30},xAxis:{type:'value',minInterval:1,splitLine:{lineStyle:{color:'#ecf1ef'}}},yAxis:{type:'category',data:data.value.statuses.map(item=>repairStatuses[item.status]),axisLine:{show:false},axisTick:{show:false}},series:[{type:'bar',data:data.value.statuses.map(item=>item.count),barMaxWidth:24,itemStyle:{color:'#087f70',borderRadius:[0,4,4,0]}}]})
 chartsReady.value=true
 const observer=new ResizeObserver(()=>{category.resize();status.resize()});observer.observe(categoryElement.value);observer.observe(statusElement.value)
 dispose=()=>{observer.disconnect();category.dispose();status.dispose()}
}
onUnmounted(()=>dispose())
const number=(value:number|null|undefined,digits=0)=>Number(value||0).toLocaleString('zh-CN',{maximumFractionDigits:digits})
</script>
<template><PageHeading title="业务统计" description="从服务记录中，了解社区需求与处理情况。"><el-button :loading="loading" @click="reload">刷新统计</el-button></PageHeading><LoadState :loading="loading" :error="error" @retry="reload"><template v-if="data"><section class="statistics-overview panel"><div><span>报修总量</span><strong>{{number(data.totalRepairs)}}<small>单</small></strong></div><div><span>未完成工单</span><strong>{{number(data.unfinishedRepairs)}}<small>单</small></strong></div><div><span>平均处理时长</span><strong>{{number(data.averageHours,1)}}<small>小时</small></strong></div><div><span>服务评价均分</span><strong>{{number(data.averageRating,1)}}<small>/ 5</small></strong></div><div><span>活动报名人数</span><strong>{{number(data.totalRegistrations)}}<small>人次</small></strong></div></section><el-alert v-if="chartError" :title="chartError" type="error" :closable="false" /><p v-else-if="!chartsReady" class="muted" role="status">正在绘制图表…</p><div class="charts-grid" :aria-busy="!chartsReady"><section class="panel chart-panel"><h2>报修类别分布</h2><div ref="categoryElement" class="chart" role="img" aria-label="报修类别分布饼图" /><div class="chart-data"><span v-for="item in data.categories" :key="item.category">{{categories[item.category]}} <strong>{{item.count}}</strong></span></div></section><section class="panel chart-panel"><h2>工单状态分布</h2><div ref="statusElement" class="chart" role="img" aria-label="工单状态分布柱状图" /><div class="chart-data"><span v-for="item in data.statuses" :key="item.status">{{repairStatuses[item.status]}} <strong>{{item.count}}</strong></span></div></section></div><div class="statistics-note"><h3>统计口径</h3><p>平均处理时长从工单提交计算到居民确认完成，仅统计已完成工单。评价均分仅统计已提交的评价；没有相关记录时显示 0。活动报名人数按当前有效报名记录计算。</p></div></template></LoadState></template>

