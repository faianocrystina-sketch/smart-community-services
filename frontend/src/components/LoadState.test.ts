import { mount } from '@vue/test-utils'
import { describe,it,expect } from 'vitest'
import ElementPlus from 'element-plus'
import LoadState from './LoadState.vue'
const options={global:{plugins:[ElementPlus]},slots:{default:'<div data-test="records">真实业务内容</div>'}}
describe('加载状态组件',()=>{
 it('等待接口时显示骨架并隐藏旧数据',()=>{const wrapper=mount(LoadState,{...options,props:{loading:true,error:''}});expect(wrapper.find('.el-skeleton').exists()).toBe(true);expect(wrapper.find('[data-test="records"]').exists()).toBe(false)})
 it('请求失败显示可读错误和重试操作，成功后恢复内容',async()=>{const wrapper=mount(LoadState,{...options,props:{loading:false,error:'服务暂时不可用'}});expect(wrapper.get('[role="alert"]').text()).toContain('服务暂时不可用');await wrapper.get('button').trigger('click');expect(wrapper.emitted('retry')).toHaveLength(1);await wrapper.setProps({error:''});expect(wrapper.find('[role="alert"]').exists()).toBe(false);expect(wrapper.get('[data-test="records"]').text()).toBe('真实业务内容')})
})
