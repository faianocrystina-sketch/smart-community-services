import { createRouter, createWebHistory } from 'vue-router'
import { useAuth } from './stores/auth'
import type { Role } from './types'
const router = createRouter({
  history:createWebHistory(), scrollBehavior:()=>({top:0}),
  routes:[
    {path:'/login',component:()=>import('./views/LoginView.vue'),meta:{public:true,title:'欢迎回来'}},
    {path:'/',component:()=>import('./views/HomeView.vue'),meta:{title:'社区首页'}},
    {path:'/repairs',component:()=>import('./views/RepairsView.vue'),meta:{title:'报事报修'}},
    {path:'/repairs/new',component:()=>import('./views/RepairNewView.vue'),meta:{roles:['RESIDENT'],title:'发起报修'}},
    {path:'/repairs/:id',component:()=>import('./views/RepairDetailView.vue'),meta:{title:'工单详情'}},
    {path:'/complaints',component:()=>import('./views/ComplaintsView.vue'),meta:{roles:['RESIDENT','ADMIN'],title:'投诉建议'}},
    {path:'/announcements',component:()=>import('./views/ContentView.vue'),props:{kind:'announcements'},meta:{title:'社区公告'}},
    {path:'/activities',component:()=>import('./views/ActivitiesView.vue'),meta:{roles:['RESIDENT','ADMIN'],title:'社区活动'}},
    {path:'/assistant',component:()=>import('./views/AssistantView.vue'),meta:{title:'社区问答'}},
    {path:'/profile',component:()=>import('./views/ProfileView.vue'),meta:{title:'个人中心'}},
    {path:'/notifications',component:()=>import('./views/NotificationsView.vue'),meta:{title:'消息中心'}},
    {path:'/admin/bindings',component:()=>import('./views/BindingsView.vue'),meta:{roles:['ADMIN'],title:'认证审核'}},
    {path:'/admin/community',component:()=>import('./views/CommunityView.vue'),meta:{roles:['ADMIN'],title:'基础资料'}},
    {path:'/admin/knowledge',component:()=>import('./views/ContentView.vue'),props:{kind:'knowledge'},meta:{roles:['ADMIN'],title:'知识库管理'}},
    {path:'/admin/statistics',component:()=>import('./views/StatisticsView.vue'),meta:{roles:['ADMIN'],title:'业务统计'}},
    {path:'/:pathMatch(.*)*',component:()=>import('./views/NotFoundView.vue'),meta:{title:'页面不存在'}}
  ]
})
router.beforeEach(async to=> {
  const auth=useAuth()
  if (!auth.initialized) { try {await auth.load()} catch { /* Login offers a retryable service error. */ } }
  if (!to.meta.public && !auth.user) return {path:'/login',query:{redirect:to.fullPath}}
  if (to.path === '/login' && auth.user) return '/'
  if (Array.isArray(to.meta.roles) && !to.meta.roles.includes(auth.user?.role as Role)) return '/'
  document.title=`${String(to.meta.title || '邻里')} · 邻里社区`
})
export default router
