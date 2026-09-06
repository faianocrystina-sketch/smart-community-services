import { createPinia,setActivePinia } from 'pinia'
import { beforeEach,describe,expect,it,vi } from 'vitest'
import { useAuth } from './auth'
import { get,post,refreshCsrf } from '../api'
vi.mock('../api',()=>({get:vi.fn(),post:vi.fn(),refreshCsrf:vi.fn()}))
const user={id:3,username:'resident',displayName:'居民',role:'RESIDENT',enabled:true,houseId:1,phone:'',houseLabel:'1 栋'}
beforeEach(()=>{setActivePinia(createPinia());vi.clearAllMocks()})
describe('认证会话',()=>{
 it('登录前获取 CSRF，登录成功后轮换，用户只保存在内存',async()=>{vi.mocked(post).mockResolvedValue(user);const auth=useAuth();await auth.login('resident','Community123!');expect(refreshCsrf).toHaveBeenCalledTimes(2);expect(post).toHaveBeenCalledWith('/auth/login',{username:'resident',password:'Community123!'});expect(auth.user).toEqual(user);expect(auth.verified).toBe(true);expect(vi.mocked(refreshCsrf).mock.invocationCallOrder[0]).toBeLessThan(vi.mocked(post).mock.invocationCallOrder[0]!);expect(vi.mocked(refreshCsrf).mock.invocationCallOrder[1]).toBeGreaterThan(vi.mocked(post).mock.invocationCallOrder[0]!)})
 it('密码错误不创建本地已登录状态',async()=>{vi.mocked(post).mockRejectedValue(new Error('账号或密码错误'));const auth=useAuth();await expect(auth.login('resident','wrong')).rejects.toThrow();expect(auth.user).toBeNull();expect(refreshCsrf).toHaveBeenCalledTimes(1)})
 it('失效会话清除用户，网络故障保留已有用户并报告错误',async()=>{const auth=useAuth();auth.user=user as typeof auth.user;vi.mocked(get).mockRejectedValue({response:{status:401}});await auth.load();expect(auth.user).toBeNull();auth.user=user as typeof auth.user;vi.mocked(get).mockRejectedValue(new Error('网络故障'));await expect(auth.load()).rejects.toThrow('网络故障');expect(auth.user?.id).toBe(3)})
})
