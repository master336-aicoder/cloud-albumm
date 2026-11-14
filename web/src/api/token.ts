let accessToken: string | null = null

export const tokenStore = {
  get(): string | null {
    return accessToken
  },
  set(token: string | null): void {
    accessToken = token
  },
  clear(): void {
    accessToken = null
  }
}

export function withToken(url: string | undefined): string {
  if (!url) return ''
  const token = accessToken
  if (!token || !url.startsWith('/api/')) return url
  return url + (url.includes('?') ? '&' : '?') + 'access_token=' + encodeURIComponent(token)
}