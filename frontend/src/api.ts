import axios from 'axios'

export const api = axios.create({ baseURL: '/api/v1', withCredentials: true, timeout: 25000 })
let csrf: { token:string; headerName:string } | null = null
let csrfPromise: Promise<void> | null = null
export async function refreshCsrf() {
  csrf = (await api.get<{token:string;headerName:string}>('/auth/csrf')).data
}
api.interceptors.request.use(async config => {
  if (!['get', 'head', 'options'].includes(config.method || 'get')) {
    if (!csrf) {
      csrfPromise ||= refreshCsrf().finally(() => { csrfPromise = null })
      await csrfPromise
    }
    if (csrf) config.headers.set(csrf.headerName, csrf.token)
  }
  return config
})
api.interceptors.response.use(response => response, error => {
  if (error.response?.status === 401 && !['/auth/login', '/auth/me'].includes(error.config?.url)) {
    window.dispatchEvent(new Event('session-expired'))
  }
  return Promise.reject(error)
})
export const get = async <T>(path:string, params?:Record<string,unknown>):Promise<T> => (await api.get<T>(path, { params })).data
export const post = async <T>(path:string, body:unknown = {}):Promise<T> => (await api.post<T>(path, body)).data
export const put = async <T>(path:string, body:unknown):Promise<T> => (await api.put<T>(path, body)).data
export function errorMessage(error:unknown):string {
  if (axios.isAxiosError(error)) return error.response?.data?.message || (error.code === 'ECONNABORTED' ? '请求超时，请稍后重试。' : '暂时无法连接服务，请检查网络后重试。')
  return error instanceof Error ? error.message : '操作未完成，请重试。'
}
