import { computed } from 'vue'
import { useAuthStore } from '@/stores/auth'

export function usePermission() {
  const auth = useAuthStore()
  return {
    can: (permission: string) => auth.can(permission),
    canAny: (...items: string[]) => auth.canAny(...items),
    isOwner: computed(() => auth.isOwner),
    isAdmin: computed(() => auth.isAdmin),
    isEditor: computed(() => auth.isEditor)
  }
}