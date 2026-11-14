import { ApiError, isApiError, isContractPending } from '@/api/http'

export { isApiError, isContractPending }

export function errorMessage(error: unknown, fallback = '操作失败，请稍后重试'): string {
  if (error instanceof ApiError) {
    return `${error.message}（${error.code}）`
  }
  if (error instanceof Error) return error.message || fallback
  return fallback
}

/** 对「后端契约尚未实现」的场景给出统一提示；返回 null 表示普通错误 */
export function contractHint(error: unknown, section: string): string | null {
  if (!isContractPending(error)) return null
  return `该功能的后端接口尚未注册（契约见 doc/11 ${section}），前端页面与调用已按契约就绪。`
}