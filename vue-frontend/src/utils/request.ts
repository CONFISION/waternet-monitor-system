import axios, { type AxiosError, type InternalAxiosRequestConfig } from 'axios'
import { ElMessage } from 'element-plus'
import { API_SUCCESS_CODE, type ApiResponse } from '@/types/api'
import { LS_ACCESS_TOKEN, LS_REFRESH_TOKEN } from '@/constants/storage'

const BASE_URL = import.meta.env.VITE_API_BASE_URL ?? ''

/** 全局 Axios 实例，统一处理鉴权头与令牌刷新 */
export const http = axios.create({
  baseURL: BASE_URL,
  timeout: 30000,
})

/** 是否正在刷新令牌，避免并发刷新 */
let refreshing = false
/** 刷新期间挂起的请求队列 */
let pendingQueue: Array<(token: string) => void> = []

function getAccessToken(): string | null {
  return localStorage.getItem(LS_ACCESS_TOKEN)
}

function getRefreshToken(): string | null {
  return localStorage.getItem(LS_REFRESH_TOKEN)
}

function setTokens(access: string, refresh?: string) {
  localStorage.setItem(LS_ACCESS_TOKEN, access)
  if (refresh) {
    localStorage.setItem(LS_REFRESH_TOKEN, refresh)
  }
}

function clearTokens() {
  localStorage.removeItem(LS_ACCESS_TOKEN)
  localStorage.removeItem(LS_REFRESH_TOKEN)
}

/** 供登出时调用 */
export function clearAuthStorage() {
  clearTokens()
  localStorage.removeItem('waternet_user_info')
}

http.interceptors.request.use((config: InternalAxiosRequestConfig) => {
  const token = getAccessToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

http.interceptors.response.use(
  (response) => {
    // 后端可能在响应头中下发新 Access Token
    const newToken = response.headers['x-new-access-token'] as string | undefined
    if (newToken) {
      setTokens(newToken)
    }

    const body = response.data as ApiResponse
    if (body && typeof body.code === 'number' && body.code !== API_SUCCESS_CODE) {
      ElMessage.error(body.message || '请求失败')
      return Promise.reject(body)
    }
    return response
  },
  async (error: AxiosError<ApiResponse>) => {
    const status = error.response?.status
    const original = error.config

    // 401 时尝试用 Refresh Token 续期
    if (status === 401 && original && !original.headers['X-Retry']) {
      const refreshToken = getRefreshToken()
      if (!refreshToken) {
        redirectToLogin()
        return Promise.reject(error)
      }

      if (refreshing) {
        return new Promise((resolve) => {
          pendingQueue.push((token: string) => {
            original.headers.Authorization = `Bearer ${token}`
            original.headers['X-Retry'] = '1'
            resolve(http(original))
          })
        })
      }

      refreshing = true
      try {
        const { data } = await axios.post<ApiResponse<{ accessToken: string; refreshToken: string }>>(
          `${BASE_URL}/api/auth/refresh`,
          { refreshToken },
        )
        const tokens = data.data
        setTokens(tokens.accessToken, tokens.refreshToken)
        pendingQueue.forEach((cb) => cb(tokens.accessToken))
        pendingQueue = []
        original.headers.Authorization = `Bearer ${tokens.accessToken}`
        original.headers['X-Retry'] = '1'
        return http(original)
      } catch {
        clearAuthStorage()
        redirectToLogin()
        return Promise.reject(error)
      } finally {
        refreshing = false
      }
    }

    const msg = error.response?.data?.message ?? error.message ?? '网络异常'
    if (status !== 401) {
      ElMessage.error(msg)
    }
    return Promise.reject(error)
  },
)

function redirectToLogin() {
  if (!window.location.pathname.startsWith('/login')) {
    window.location.href = '/login'
  }
}

/** 解包统一响应体的 data 字段 */
export async function request<T>(promise: Promise<{ data: ApiResponse<T> }>): Promise<T> {
  const { data } = await promise
  return data.data as T
}

export { setTokens, getAccessToken, getRefreshToken }
