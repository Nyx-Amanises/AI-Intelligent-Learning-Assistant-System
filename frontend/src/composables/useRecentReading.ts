import { computed, ref } from 'vue'
import type { ResourceKind } from '@/api/modules/resource'

export interface RecentReadingItem {
  resourceId: number
  title: string
  subject?: string
  coverUrl?: string
  resourceKind?: ResourceKind
  currentPage?: number
  totalPages?: number
  percent: number
  updatedAt: number
}

const STORAGE_KEY = 'xingyue-recent-reading'
const COLLAPSED_KEY = 'xingyue-recent-reading-collapsed'
const MAX_ITEMS = 6

const readRecentItems = (): RecentReadingItem[] => {
  if (typeof localStorage === 'undefined') return []
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return []
    const parsed = JSON.parse(raw)
    if (!Array.isArray(parsed)) return []
    return parsed
      .filter(
        (item): item is RecentReadingItem =>
          Boolean(item) &&
          typeof item.resourceId === 'number' &&
          Number.isSafeInteger(item.resourceId) &&
          item.resourceId > 0 &&
          typeof item.title === 'string' &&
          item.title.trim().length > 0
      )
      .map((item) => ({
        resourceId: item.resourceId,
        title: item.title.trim(),
        subject: typeof item.subject === 'string' ? item.subject : undefined,
        coverUrl: typeof item.coverUrl === 'string' ? item.coverUrl : undefined,
        resourceKind: item.resourceKind,
        currentPage:
          typeof item.currentPage === 'number' && Number.isFinite(item.currentPage) && item.currentPage > 0
            ? Math.floor(item.currentPage)
            : undefined,
        totalPages:
          typeof item.totalPages === 'number' && Number.isFinite(item.totalPages) && item.totalPages > 0
            ? Math.floor(item.totalPages)
            : undefined,
        percent:
          typeof item.percent === 'number' && Number.isFinite(item.percent)
            ? Math.min(100, Math.max(0, Math.round(item.percent)))
            : 0,
        updatedAt: typeof item.updatedAt === 'number' && Number.isFinite(item.updatedAt) ? item.updatedAt : Date.now()
      }))
      .sort((a, b) => b.updatedAt - a.updatedAt)
      .slice(0, MAX_ITEMS)
  } catch {
    return []
  }
}

const readCollapsed = (): boolean => {
  if (typeof localStorage === 'undefined') return false
  try {
    return localStorage.getItem(COLLAPSED_KEY) === '1'
  } catch {
    return false
  }
}

const items = ref<RecentReadingItem[]>(readRecentItems())
const collapsed = ref<boolean>(readCollapsed())

const persistItems = () => {
  if (typeof localStorage === 'undefined') return
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(items.value))
  } catch {
    // ignore quota errors
  }
}

export const recordRecentReading = (
  input: Omit<RecentReadingItem, 'updatedAt' | 'percent'> & { percent?: number }
) => {
  if (!Number.isSafeInteger(input.resourceId) || input.resourceId <= 0 || !input.title?.trim()) return
  const existing = items.value.find((entry) => entry.resourceId === input.resourceId)
  const currentPage =
    input.currentPage && input.currentPage > 0 ? Math.floor(input.currentPage) : existing?.currentPage
  const totalPages =
    input.totalPages && input.totalPages > 0 ? Math.floor(input.totalPages) : existing?.totalPages
  const computedPercent =
    typeof input.percent === 'number' && Number.isFinite(input.percent)
      ? Math.min(100, Math.max(0, Math.round(input.percent)))
      : currentPage && totalPages
        ? Math.min(100, Math.max(1, Math.round((currentPage / totalPages) * 100)))
        : existing?.percent ?? 0

  const next: RecentReadingItem = {
    resourceId: input.resourceId,
    title: input.title.trim(),
    subject: input.subject ?? existing?.subject,
    coverUrl: input.coverUrl ?? existing?.coverUrl,
    resourceKind: input.resourceKind ?? existing?.resourceKind,
    currentPage,
    totalPages,
    percent: computedPercent,
    updatedAt: Date.now()
  }

  items.value = [next, ...items.value.filter((entry) => entry.resourceId !== input.resourceId)].slice(0, MAX_ITEMS)
  persistItems()
}

export const removeRecentReading = (resourceId: number) => {
  items.value = items.value.filter((entry) => entry.resourceId !== resourceId)
  persistItems()
}

export const clearRecentReadings = () => {
  items.value = []
  persistItems()
}

export const toggleRecentCollapsed = () => {
  collapsed.value = !collapsed.value
  if (typeof localStorage !== 'undefined') {
    try {
      localStorage.setItem(COLLAPSED_KEY, collapsed.value ? '1' : '0')
    } catch {
      // ignore
    }
  }
}

export const useRecentReading = () => ({
  recentReadings: computed(() => items.value),
  visibleRecentReadings: computed(() => items.value.slice(0, 3)),
  collapsed,
  recordRecentReading,
  removeRecentReading,
  clearRecentReadings,
  toggleRecentCollapsed
})
