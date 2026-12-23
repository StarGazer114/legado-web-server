import { defineStore } from 'pinia'
import { ref } from 'vue'
import { api, setUnauthorizedHandler } from '@/api/client'

export const useAuthStore = defineStore('auth', () => {
  const authEnabled = ref(true)
  const authenticated = ref(false)
  const username = ref('')
  const hasCustomPassword = ref(false)
  const showLoginModal = ref(false)
  const checked = ref(false)

  setUnauthorizedHandler(() => {
    authenticated.value = false
    showLoginModal.value = true
  })

  async function checkStatus() {
    try {
      const res = await api.getAuthStatus()
      if (res.isSuccess && res.data) {
        authEnabled.value = res.data.authEnabled
        authenticated.value = res.data.authenticated
        username.value = res.data.username
        hasCustomPassword.value = Boolean(res.data.hasCustomPassword)
        if (authEnabled.value && !authenticated.value) {
          showLoginModal.value = true
        }
      }
    } catch {
      // Offline / unreachable server: keep existing cached UI usable without blocking
    } finally {
      checked.value = true
    }
  }

  async function login(user: string, pass: string): Promise<string | null> {
    try {
      const res = await api.login(user, pass)
      if (res.isSuccess) {
        authenticated.value = true
        username.value = res.data.username
        showLoginModal.value = false
        return null
      }
      return res.errorMsg || '登录失败'
    } catch (e: any) {
      return e?.response?.data?.errorMsg || '用户名或密码错误'
    }
  }

  async function logout() {
    await api.logout().catch(() => {})
    authenticated.value = false
    username.value = ''
    if (authEnabled.value) showLoginModal.value = true
  }

  async function changePassword(
    currentPassword: string,
    newPassword: string,
    newUsername?: string,
  ): Promise<string | null> {
    try {
      const res = await api.changePassword(currentPassword, newPassword, newUsername)
      if (res.isSuccess && res.data) {
        username.value = res.data.username
        hasCustomPassword.value = true
        return null
      }
      return res.errorMsg || '修改密码失败'
    } catch (e: any) {
      return e?.response?.data?.errorMsg || '修改密码失败'
    }
  }

  return {
    authEnabled,
    authenticated,
    username,
    hasCustomPassword,
    showLoginModal,
    checked,
    checkStatus,
    login,
    logout,
    changePassword,
  }
})
