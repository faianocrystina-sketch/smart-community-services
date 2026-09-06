import { describe,it,expect } from 'vitest'
import { activityAction,dateTime,repairActions,shanghaiTime } from './domain'
import type { Activity,RepairDetail,User } from './types'
const resident:User={id:3,username:'resident',displayName:'居民',phone:'',role:'RESIDENT',enabled:true,houseId:1,houseLabel:'1 栋'}
const staff:User={...resident,id:2,role:'STAFF',houseId:null},admin:User={...resident,id:1,role:'ADMIN',houseId:null}
const repair:RepairDetail={id:1,title:'水管漏水',description:'漏水',location:'厨房',category:'PLUMBING',status:'PENDING',residentId:3,residentName:'居民',assigneeId:2,assigneeName:'师傅',assignmentReason:'按技能分派',createdAt:'2026-09-06T12:00:00',completedAt:null,history:[],attachments:[],rating:null}
const activity:Activity={id:1,title:'邻里活动',content:'一起参与',location:'社区',startsAt:'2026-09-07T12:00:00',endsAt:'2026-09-07T14:00:00',registrationDeadline:'2026-09-07T10:00:00',capacity:1,registeredCount:0,status:'PUBLISHED',registered:false,createdAt:'2026-09-01T10:00:00'}
describe('按归属和工单状态展示操作',()=>{
 it('其他居民和未分派工作人员不能看到办理操作',()=>{expect(repairActions({...resident,id:4},repair)).toEqual([]);expect(repairActions({...staff,id:5},{...repair,status:'ASSIGNED'})).toEqual([]);expect(repairActions(null,repair)).toEqual([])})
 it('居民仅能撤销未开始工单，待确认时支持确认或退回',()=>{expect(repairActions(resident,repair)).toEqual(['cancel']);expect(repairActions(resident,{...repair,status:'PROCESSING'})).toEqual([]);expect(repairActions(resident,{...repair,status:'CONFIRMING'})).toEqual(['confirm','return'])})
 it('完成后仅允许评价一次',()=>{expect(repairActions(resident,{...repair,status:'COMPLETED'})).toEqual(['rate']);expect(repairActions(resident,{...repair,status:'COMPLETED',rating:{score:5,comment:'满意',createdAt:'2026-09-06T13:00:00'}})).toEqual([])})
 it('工作人员按顺序处理，无法确认自己的工作结果',()=>{expect(repairActions(staff,{...repair,status:'ASSIGNED'})).toEqual(['start']);expect(repairActions(staff,{...repair,status:'PROCESSING'})).toEqual(['resolve']);expect(repairActions(staff,{...repair,status:'CONFIRMING'})).toEqual([])})
 it('管理员可以调度处理中工单但不能改派待确认或已完成工单',()=>{expect(repairActions(admin,{...repair,status:'PROCESSING'})).toEqual(['assign']);expect(repairActions(admin,{...repair,status:'CONFIRMING'})).toEqual([]);expect(repairActions(admin,{...repair,status:'COMPLETED'})).toEqual([])})
})
describe('活动报名按钮反映真实限制',()=>{
 const before=shanghaiTime('2026-09-06T10:00:00')
 it('已认证居民可报名，其他角色和未认证居民不可报名',()=>{expect(activityAction(activity,resident,before)).toMatchObject({action:'register',disabled:false});expect(activityAction(activity,staff,before).disabled).toBe(true);expect(activityAction(activity,{...resident,houseId:null},before).disabled).toBe(true)})
 it('满额时禁止新报名，但已报名者可以取消',()=>{expect(activityAction({...activity,registeredCount:1},resident,before)).toMatchObject({label:'名额已满',disabled:true});expect(activityAction({...activity,registeredCount:1,registered:true},resident,before)).toMatchObject({action:'unregister',disabled:false})})
 it('报名截止瞬间停止操作；取消活动不会重新开放',()=>{expect(activityAction(activity,resident,shanghaiTime(activity.registrationDeadline)).disabled).toBe(true);expect(activityAction({...activity,status:'CANCELLED',registered:true},resident,before)).toMatchObject({disabled:true,action:null})})
 it('以北京时间解释无时区的后端时间，不受浏览器所在时区影响',()=>{expect(shanghaiTime('2026-09-07T10:00:00')).toBe(Date.parse('2026-09-07T02:00:00Z'));expect(dateTime('2026-09-07T02:00:00Z')).toContain('10:00')})
})
