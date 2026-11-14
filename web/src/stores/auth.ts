import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import type { User } from '@/api/types'
import { authApi } from '@/api/modules/auth'
import { tokenStore } from '@/api/token'

let unauthorizedBound = false

export const useAuthStore = defineStore('auth', () => {
  const user = ref<User | null>(null)
  const ready = ref(false)
  const permissions = computed(() => new Set(user.value?.permissions ?? []))
  const role = computed(() => user.value?.role ?? '')
  const isOwner = computed(() => role.value === 'OWNER')
  const isAdmin = computed(() => role.value === 'OWNER' || role.value === 'ADMIN')
  const isEditor = computed(() => ['OWNER', 'ADMIN', 'EDITOR'].includes(role.value))

  function bindUnauthorized(): void {
    if (unauthorizedBound) return
    unauthorizedBound = true
    window.addEventListener('ca:unauthorized', () => {
      user.value = null
      ready.value = true
    })
  }

  async function login(username: string, password: string): Promise<User> {
    const data = await authApi.login({ username, password })
    tokenStore.set(data.accessToken)
    user.value = data.user
    ready.value = true
    return data.user
  }

  function applySession(data: { accessToken: string; user: User }): void {
    tokenStore.set(data.accessToken)
    user.value = data.user
    ready.value = true
  }

  async function bootstrap(): Promise<boolean> {
    bindUnauthorized()
    if (ready.value && user.value) return true
    try {
      const data = await authApi.refresh()
      tokenStore.set(data.accessToken)
      user.value = data.user
      return true
    } catch {
      tokenStore.clear()
      user.value = null
      return false
    } finally {
      ready.value = true
    }
  }

  async function reload(): Promise<User | null> {
    if (!tokenStore.get()) return null
    try {
      user.value = await authApi.me()
      return user.value
    } catch {
      return null
    }
  }

  async function logout(): Promise<void> {
    try {
      await authApi.logout()
    } finally {
      tokenStore.clear()
      user.value = null
      ready.value = true
    }
  }

  function can(permission: string): boolean {
    return permissions.value.has(permission)
  }

  function canAny(...items: string[]): boolean {
    return items.some((item) => permissions.value.has(item))
  }

  return {
    user,
    ready,
    permissions,
    role,
    isOwner,
    isAdmin,
    isEditor,
    login,
    applySession,
    bootstrap,
    reload,
    logout,
    can,
    canAny
  }
})