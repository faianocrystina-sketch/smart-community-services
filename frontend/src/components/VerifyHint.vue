<script setup lang="ts">import { useAuth } from '../stores/auth';const auth = useAuth()</script>
<template><el-alert v-if="!auth.verified" type="warning" :closable="false" show-icon class="verify-hint"><template #title>先完成居民认证，即可办理社区服务。</template><router-link to="/profile">前往个人中心申请认证 →</router-link></el-alert></template>
