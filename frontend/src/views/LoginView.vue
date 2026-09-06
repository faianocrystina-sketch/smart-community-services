<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { House, Tools, ChatLineRound, ArrowRight, Connection } from '@element-plus/icons-vue'
import { useAuth } from '../stores/auth'
import { post, errorMessage } from '../api'
const auth=useAuth(),route=useRoute(),router=useRouter(),register=ref(false),busy=ref(false),error=ref(''),success=ref('')
const form=reactive({username:'',password:'',displayName:'',phone:''})
async function submit(){
 error.value='';success.value=''
 if(!form.username.trim()||!form.password){error.value='请填写账号和密码。';return}
 if(register.value && (!form.displayName.trim() || !form.phone.trim())){error.value='请填写姓名和联系电话。';return}
 if(register.value && (form.password.length<8||!/[A-Za-z]/.test(form.password)||!/[0-9]/.test(form.password))){error.value='密码至少 8 位，须包含字母和数字。';return}
 busy.value=true
 try{
   if(register.value){await post('/auth/register',form);register.value=false;success.value='注册成功，请登录后申请居民认证。'}
   else{await auth.login(form.username,form.password);const redirect=String(route.query.redirect||'/');await router.replace(redirect.startsWith('/')&&!redirect.startsWith('//')?redirect:'/')}
 }catch(e){error.value=errorMessage(e)}finally{busy.value=false}
}
function switchMode(){register.value=!register.value;error.value='';success.value=''}
</script>
<template><div class="login-page">
  <section class="login-story"><div class="brand"><span class="brand-mark"><el-icon><House /></el-icon></span><span>邻里<small>智能社区服务平台</small></span></div><div class="story-content"><span class="story-kicker">让生活的小事，更好办。</span><h1>美好社区，<br>从彼此相邻开始。</h1><p>报修有人跟进，办事有据可查。<br>把更多时间，留给生活本身。</p><div class="story-features"><div><el-icon><Tools /></el-icon><span>服务进度，清楚可见</span></div><div><el-icon><ChatLineRound /></el-icon><span>社区大小事，随时了解</span></div><div><el-icon><Connection /></el-icon><span>让居民与物业，更近一步</span></div></div></div><div class="story-footer">居民 · 物业 · 社区，在这里连接</div></section>
  <section class="login-form-area"><div class="login-form-box"><span class="eyebrow">欢迎来到邻里</span><h2>{{register?'开启你的社区生活':'欢迎回家'}}</h2><p class="muted">{{register?'创建居民账号，认证后即可办理社区服务。':'登录账号，发现身边的服务与新鲜事。'}}</p><el-alert v-if="route.query.expired" title="登录已过期，请重新登录。" type="warning" :closable="false" /><el-alert v-if="success" :title="success" type="success" :closable="false" /><el-alert v-if="error" :title="error" type="error" :closable="false" role="alert" />
  <el-form label-position="top" @submit.prevent="submit"><el-form-item label="账号"><el-input v-model="form.username" name="username" autocomplete="username" placeholder="请输入账号" size="large" maxlength="40" /></el-form-item><el-form-item v-if="register" label="姓名"><el-input v-model="form.displayName" placeholder="如何称呼你" autocomplete="name" size="large" maxlength="40" /></el-form-item><el-form-item v-if="register" label="联系电话"><el-input v-model="form.phone" placeholder="请输入联系电话" autocomplete="tel" size="large" maxlength="20" /></el-form-item><el-form-item label="密码"><el-input v-model="form.password" name="password" type="password" show-password :autocomplete="register?'new-password':'current-password'" :placeholder="register?'至少 8 位，包含字母和数字':'请输入密码'" size="large" maxlength="72" /></el-form-item><el-button type="primary" native-type="submit" size="large" class="full-width" :loading="busy">{{register?'创建居民账号':'登录社区'}}<el-icon class="button-icon"><ArrowRight /></el-icon></el-button></el-form>
  <div class="login-switch">{{register?'已经有账号？':'第一次来到这里？'}}<el-button link type="primary" :disabled="busy" @click="switchMode">{{register?'返回登录':'注册居民账号'}}</el-button></div><div class="login-note">物业工作人员账号由管理员创建。<br>个人信息仅用于社区服务及事项联系。</div></div><p class="login-copyright">邻里 · 智能社区服务平台</p></section>
</div></template>


