import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { get, post, refreshCsrf } from '../api'
import type { User } from '../types'
export const useAuth = defineStore('auth', () => {
  const user = ref<User|null>(null)
  const initialized = ref(false)
  const verified = computed(() => user.value?.role !== 'RESIDENT' || !!user.value?.houseId)
  async function load() {
    try { user.value = await get<User>('/auth/me') }
    catch(error:any) { if (error.response?.status !== 401) throw error; user.value = null }
    finally { initialized.value = true }
  }
  async function login(username:string,password:string) {
    await refreshCsrf()
    user.value = await post<User>('/auth/login', { username,password })
    await refreshCsrf()
    initialized.value = true
  }
  async function logout() {
    await post('/auth/logout')
    user.value = null
    await refreshCsrf()
  }
  return { user, initialized, verified, load, login, logout }
})
