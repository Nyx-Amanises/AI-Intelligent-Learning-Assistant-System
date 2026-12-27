import axios from 'axios'
import router from '@/router'
import { useUserStore } from '@/stores/user'

export const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL || '/api').replace(/\/+$/, '')

export const resolveApiUrl = (path: string) => {
  const normalizedPath = path.startsWith('/') ? path : `/${path}`
  return `${API_BASE_URL}${normalizedPath}`
}

const http = axios.create({
  baseURL: API_BASE_URL,
  timeout: 160000
})

const AUTH_EXPIRED_MESSAGE = '\u767b\u5f55\u5df2\u5931\u6548\uff0c\u8bf7\u91cd\u65b0\u767b\u5f55'
const DEFAULT_REQUEST_ERROR = '\u8bf7\u6c42\u5931\u8d25'
const DEFAULT_NETWORK_ERROR = '\u7f51\u7edc\u5f02\u5e38\uff0c\u8bf7\u7a0d\u540e\u91cd\u8bd5'
let authRedirecting = false

const isAuthEndpoint = (url?: string) =>
  Boolean(url && ['/auth/login', '/auth/register', '/auth/password-reset/', '/auth/oauth/'].some((path) => url.includes(path)))

export const handleAuthExpired = (message = AUTH_EXPIRED_MESSAGE) => {
  const userStore = useUserStore()
  const currentRoute = router.currentRoute.value
  const redirect = currentRoute.fullPath
  const wasLoggedIn = Boolean(userStore.token)

  userStore.logout()

  // 公开浏览页面（如找资料首页）上的未登录请求不强制踢去登录页，由业务侧弹出登录确认弹窗。
  if (!wasLoggedIn && currentRoute.meta?.public) {
    return new Error(message)
  }

  if (currentRoute.path !== '/login' && !authRedirecting) {
    authRedirecting = true
    void router
      .replace({
        path: '/login',
        query: redirect && redirect !== '/login' ? { redirect } : undefined
      })
      .finally(() => {
        authRedirecting = false
      })
  }

  return new Error(message)
}

// 发起请求时立即绑定当前会话，避免异步拦截器在切换账号后给旧草稿附上新令牌。
http.interceptors.request.use(
  (config) => {
    const { token } = useUserStore()
    if (token) config.headers.Authorization = `Bearer ${token}`
    return config
  },
  undefined,
  { synchronous: true }
)

// 旧请求迟到的 401 只能结束它自己的会话。
const isCurrentSession = (authorization: unknown) => {
  const { token } = useUserStore()
  return token ? authorization === `Bearer ${token}` : !authorization
}

http.interceptors.response.use(
  (response) => {
    const result = response.data
    if (result && typeof result.code === 'number' && result.code !== 200) {
      if (result.code === 401 && !isAuthEndpoint(response.config.url) && isCurrentSession(response.config.headers.Authorization)) {
        return Promise.reject(handleAuthExpired(result.message || AUTH_EXPIRED_MESSAGE))
      }
      return Promise.reject(new Error(result.message || DEFAULT_REQUEST_ERROR))
    }
    return response
  },
  (error) => {
    const status = error?.response?.status
    const url = error?.config?.url
    const serverMessage = error?.response?.data?.message
    let message: string = serverMessage || DEFAULT_NETWORK_ERROR
    if (!serverMessage) {
      if (error?.code === 'ECONNABORTED' || /timeout/i.test(String(error?.message || ''))) {
        message = '请求超时，请稍后重试'
      } else if (status) {
        message = `服务暂时不可用（HTTP ${status}），请稍后重试`
      }
    }

    if (status === 401 && !isAuthEndpoint(url) && isCurrentSession(error?.config?.headers?.Authorization)) {
      return Promise.reject(handleAuthExpired(message || AUTH_EXPIRED_MESSAGE))
    }

    return Promise.reject(new Error(message))
  }
)

export default http
