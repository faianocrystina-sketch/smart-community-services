import { ref, onMounted } from 'vue'
import { errorMessage } from '../api'
export function useLoad(fn:()=>Promise<void>) {
  const loading = ref(true), error = ref('')
  async function reload() {
    loading.value = true; error.value = ''
    try { await fn() } catch(e) { error.value = errorMessage(e) } finally { loading.value = false }
  }
  onMounted(reload)
  return { loading,error,reload }
}
