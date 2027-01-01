import { ref, watch, type Ref } from 'vue'
import { getNoteCatalogApi, type NoteCatalogItem } from '@/api/modules/note'
import { getErrorMessage } from '@/utils/errorMessage'

/** 目录筛选独立于当前文档的归档设置，切换笔记时保留搜索词与页码。 */
export function useNoteCatalog(enabled: Readonly<Ref<boolean>>) {
  const size = 30
  const notebook = ref<number | null>(null)
  const keyword = ref('')
  const page = ref(1)
  const pages = ref(0)
  const total = ref(0)
  const notes = ref<NoteCatalogItem[]>([])
  const loading = ref(false)
  const error = ref('')
  const revision = ref(0)
  const reload = () => { revision.value++ }

  watch([keyword, notebook], () => { page.value = 1 }, { flush: 'sync' })
  watch([enabled, notebook, keyword, page, revision], ([show, book, text, current], previous, cleanup) => {
    notes.value = []
    error.value = ''
    loading.value = show
    if (!show) return
    const controller = new AbortController()
    const signal = controller.signal
    const fetchPage = async () => {
      try {
        const { data } = await getNoteCatalogApi({
          notebookId: book ?? undefined,
          keyword: text.trim() || undefined,
          pageNum: current,
          pageSize: size
        }, signal)
        if (signal.aborted) return
        const result = data?.data
        if (!Array.isArray(result?.records) || !Number.isSafeInteger(result.total) || result.total < 0) {
          throw new Error('未收到完整目录，请重试')
        }
        total.value = result.total
        pages.value = Math.ceil(result.total / size)
        if (current > Math.max(1, pages.value)) {
          page.value = Math.max(1, pages.value)
          return
        }
        notes.value = result.records
      } catch (cause) {
        if (!signal.aborted) error.value = getErrorMessage(cause, '目录加载失败')
      } finally {
        if (!signal.aborted) loading.value = false
      }
    }
    const delay = previous[0] && previous[2] !== text
    const timer = delay ? setTimeout(fetchPage, 280) : undefined
    if (!delay) void fetchPage()
    cleanup(() => {
      clearTimeout(timer)
      controller.abort()
    })
  }, { immediate: true })

  function saved(note: NoteCatalogItem, previousNotebookId?: number | null) {
    if (!enabled.value) return
    const item = notes.value.find(row => row.id === note.id)
    // null 筛选全部，0 筛选随手记。旧归档未知时仍核对目录，防止漏掉跨本移动。
    const filter = notebook.value
    if (!item && filter !== null && previousNotebookId !== undefined &&
      filter !== (previousNotebookId ?? 0) && filter !== (note.notebookId ?? 0)) return
    // 搜索会匹配正文，置顶/归档或跨页移动会影响边界，只在这些情况下重新核对目录。
    if (!item || loading.value || keyword.value.trim() || page.value !== 1 ||
      item.favorite !== note.favorite || item.notebookId !== note.notebookId) {
      reload()
      return
    }
    item.title = note.title
    item.updatedAt = note.updatedAt || item.updatedAt
    item.version = note.version
    notes.value.sort((a, b) => Number(b.favorite) - Number(a.favorite) ||
      (b.updatedAt || '').localeCompare(a.updatedAt || '') || b.id - a.id)
  }

  return { notebook, keyword, page, pages, total, notes, loading, error, reload, saved }
}
