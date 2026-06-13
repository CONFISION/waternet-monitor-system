import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import type { UserInfoResponse } from '@/types/auth'
import { fetchCurrentUser, login as apiLogin, logout as apiLogout } from '@/api/auth'
import { clearAuthStorage, setTokens } from '@/utils/request'
import { LS_USER_INFO } from '@/constants/storage'
import { extractMenuRoutes } from '@/utils/permission'

/**
 * 认证状态仓库：管理令牌、用户信息、动态菜单。
 * 登录后用户信息持久化至 localStorage，刷新页面可快速恢复（仍会调用 /me 校验）。
 */
export const useAuthStore = defineStore('auth', () => {
  const user = ref<UserInfoResponse | null>(loadCachedUser())
  const initialized = ref(false)

  const permissions = computed(() => user.value?.permissions ?? [])
  const menus = computed(() => extractMenuRoutes(user.value?.menus ?? []))
  const isLoggedIn = computed(() => !!user.value)
  const username = computed(() => user.value?.username ?? '')
  const roleName = computed(() => user.value?.roleName ?? '')

  function loadCachedUser(): UserInfoResponse | null {
    const raw = localStorage.getItem(LS_USER_INFO)
    if (!raw) return null
    try {
      return JSON.parse(raw) as UserInfoResponse
    } catch {
      return null
    }
  }

  function persistUser(info: UserInfoResponse) {
    user.value = info
    localStorage.setItem(LS_USER_INFO, JSON.stringify(info))
  }

  async function login(username: string, password: string) {
    const res = await apiLogin({ username, password })
    setTokens(res.token.accessToken, res.token.refreshToken)
    persistUser(res.user)
    return res
  }

  async function fetchUser() {
    const info = await fetchCurrentUser()
    persistUser(info)
    return info
  }

  async function init() {
    if (initialized.value) return
    try {
      await fetchUser()
    } catch {
      clearAuthStorage()
      user.value = null
    } finally {
      initialized.value = true
    }
  }

  async function logout() {
    try {
      await apiLogout()
    } finally {
      clearAuthStorage()
      user.value = null
      initialized.value = false
    }
  }

  function hasPerm(code: string) {
    return permissions.value.includes(code)
  }

  return {
    user,
    initialized,
    permissions,
    menus,
    isLoggedIn,
    username,
    roleName,
    login,
    fetchUser,
    init,
    logout,
    hasPerm,
  }
})
