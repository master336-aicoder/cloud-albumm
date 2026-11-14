import dayjs from 'dayjs'

export function formatBytes(bytes?: number | null): string {
  if (!bytes || bytes <= 0) return '0 B'
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  let value = bytes
  let index = 0
  while (value >= 1024 && index < units.length - 1) {
    value /= 1024
    index++
  }
  return `${value.toFixed(index === 0 ? 0 : 1)} ${units[index]}`
}

export function formatDate(value?: string | null, withTime = false): string {
  if (!value) return '未知时间'
  return dayjs(value).format(withTime ? 'YYYY-MM-DD HH:mm' : 'YYYY-MM-DD')
}

export function formatDateTime(value?: string | null): string {
  if (!value) return '—'
  return dayjs(value).format('YYYY-MM-DD HH:mm:ss')
}

export function monthLabel(value?: string | null): string {
  if (!value) return '未知时间'
  return dayjs(value).format('YYYY 年 M 月')
}

export function relativeTime(value?: string | null): string {
  if (!value) return '—'
  const diff = Date.now() - dayjs(value).valueOf()
  if (diff < 60_000) return '刚刚'
  if (diff < 3_600_000) return `${Math.floor(diff / 60_000)} 分钟前`
  if (diff < 86_400_000) return `${Math.floor(diff / 3_600_000)} 小时前`
  if (diff < 2_592_000_000) return `${Math.floor(diff / 86_400_000)} 天前`
  return formatDate(value)
}

export function formatDuration(ms?: number | null): string {
  if (!ms || ms <= 0) return ''
  const total = Math.round(ms / 1000)
  const minutes = Math.floor(total / 60)
  const seconds = total % 60
  return `${minutes}:${String(seconds).padStart(2, '0')}`
}

export interface MonthGroup<T> {
  key: string
  label: string
  items: T[]
}

export function groupByMonth<T extends { takenAt?: string }>(items: T[]): MonthGroup<T>[] {
  const groups = new Map<string, MonthGroup<T>>()
  for (const item of items) {
    const key = item.takenAt ? dayjs(item.takenAt).format('YYYY-MM') : 'unknown'
    if (!groups.has(key)) {
      groups.set(key, { key, label: item.takenAt ? monthLabel(item.takenAt) : '未知时间', items: [] })
    }
    groups.get(key)!.items.push(item)
  }
  return Array.from(groups.values()).sort((a, b) => b.key.localeCompare(a.key))
}

export function aspectRatio(width?: number, height?: number): number {
  if (!width || !height) return 4 / 3
  return width / height
}

export function firstColor(placeholder?: string): string {
  if (!placeholder) return '#e5e7eb'
  try {
    const binary = atob(placeholder)
    if (binary.length < 48) return '#e5e7eb'
    let r = 0
    let g = 0
    let b = 0
    for (let i = 0; i < 16; i++) {
      r += binary.charCodeAt(i * 3)
      g += binary.charCodeAt(i * 3 + 1)
      b += binary.charCodeAt(i * 3 + 2)
    }
    return `rgb(${Math.round(r / 16)}, ${Math.round(g / 16)}, ${Math.round(b / 16)})`
  } catch {
    return '#e5e7eb'
  }
}

export function clamp(value: number, min: number, max: number): number {
  return Math.min(max, Math.max(min, value))
}

export function shotSummary(camera?: { model?: string; lens?: string; apertureF?: number; exposureTime?: string; iso?: number }): string {
  if (!camera) return '—'
  const parts = [camera.model, camera.lens, camera.apertureF ? `f/${camera.apertureF}` : '', camera.exposureTime, camera.iso ? `ISO ${camera.iso}` : '']
  return parts.filter(Boolean).join(' · ') || '—'
}