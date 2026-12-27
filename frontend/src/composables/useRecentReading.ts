import { computed, ref, watch } from 'vue'
import { defineStore } from 'pinia'
import type { ResourceKind } from '@/api/modules/resource'
import { useUserStore } from '@/stores/user'
import { readStorage, writeStorage, writeStorageJson } from '@/utils/storage'

export interface RecentReadingItem {
  resourceId: number
  title: string
  subject?: string
  coverUrl?: string
  resourceKind?: ResourceKind
  currentPage?: number
  totalPages?: number
  currentChapter?: number
  totalChapters?: number
  percent: number
  updatedAt: number
}

const STORAGE_KEY = 'xingyue-recent-reading'
const COLLAPSED_KEY = 'xingyue-recent-reading-collapsed'
const MAX_ITEMS = 6

const positiveInteger = (value?: number) => value && Number.isSafeInteger(value) && value > 0 ? value : undefined

const readRecentItems = (owner: string): RecentReadingItem[] => {
  try {
    const raw = readStorage(`${STORAGE_KEY}:${owner}`)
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
        currentPage: positiveInteger(item.currentPage),
        totalPages: positiveInteger(item.totalPages),
        currentChapter: positiveInteger(item.currentChapter),
        totalChapters: positiveInteger(item.totalChapters),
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

export const useRecentReading = defineStore('recentReading', () => {
  const user = useUserStore()
  const owner = computed(() => {
    if (!user.token) return 'guest'
    const id = positiveInteger(user.profile?.id)
    return id ? `user:${id}` : ''
  })
  const items = ref<RecentReadingItem[]>([])
  const collapsed = ref(false)

  // 旧版共用的历史和 PDF 页码无法确定所属账号，不自动转给访客或下一位登录者。
  watch(owner, (scope) => {
    items.value = scope ? readRecentItems(scope) : []
    collapsed.value = Boolean(scope && readStorage(`${COLLAPSED_KEY}:${scope}`) === '1')
  }, { immediate: true, flush: 'sync' })

  const persistItems = (next: RecentReadingItem[]) => {
    if (!owner.value) return
    items.value = next
    writeStorageJson(`${STORAGE_KEY}:${owner.value}`, next)
  }

  // 进度独立于最近阅读列表，书籍被挤出列表后再次从书架打开也能续读。
  const positionKey = (book: number | string) => typeof book === 'number'
    ? `book-chapter:${owner.value}:${book}`
    : `book-page:${owner.value}:${book.split('?')[0]}`
  const readPosition = (book: number | string) =>
    owner.value ? positiveInteger(Number(readStorage(positionKey(book)))) : undefined
  const savePosition = (book: number | string, position: number) => {
    if (owner.value && positiveInteger(position)) writeStorage(positionKey(book), String(position))
  }

  const recordRecentReading = (input: Omit<RecentReadingItem, 'updatedAt'>) => {
    if (!positiveInteger(input.resourceId) || !input.title?.trim() || !owner.value) return
    const next: RecentReadingItem = {
      ...input,
      title: input.title.trim(),
      percent: Number.isFinite(input.percent) ? Math.min(100, Math.max(0, Math.round(input.percent))) : 0,
      updatedAt: Date.now()
    }
    if (next.currentChapter) savePosition(next.resourceId, next.currentChapter)
    persistItems([next, ...items.value.filter((entry) => entry.resourceId !== input.resourceId)].slice(0, MAX_ITEMS))
  }
  const toggleRecentCollapsed = () => {
    if (!owner.value) return
    collapsed.value = !collapsed.value
    writeStorage(`${COLLAPSED_KEY}:${owner.value}`, collapsed.value ? '1' : '0')
  }
  return {
    owner,
    recentReadings: items,
    visibleRecentReadings: computed(() => items.value.slice(0, 3)),
    collapsed,
    readPosition,
    savePosition,
    recordRecentReading,
    removeRecentReading: (resourceId: number) => persistItems(items.value.filter(item => item.resourceId !== resourceId)),
    clearRecentReadings: () => persistItems([]),
    toggleRecentCollapsed
  }
})
