import { computed, onBeforeUnmount, ref } from 'vue'
import {
  getNotebooksApi,
  getNoteCatalogApi,
  type NoteNotebook,
  type NoteCatalogItem,
  type NotePageQuery
} from '@/api/modules/note'
import { useLatestRequest } from '@/composables/useLatestRequest'
import { getErrorMessage } from '@/utils/errorMessage'

export type NoteLibraryNav = 'all' | 'reading' | 'question' | 'favorite'
export type NoteSourceGroup = '' | NonNullable<NotePageQuery['sourceGroup']>
export const PAGE_SIZE = 15

/** 主列表和知识库并行刷新。每一列只接受最近一次请求，翻页越界后回到最后一页。 */
export function useNoteLibrary() {
  const notes = ref<NoteCatalogItem[]>([])
  const total = ref(0)
  const currentPage = ref(1)
  const notebooks = ref<NoteNotebook[]>([])
  const selectedNotebook = ref<NoteNotebook | null>(null)
  const notesLoading = ref(true)
  const notebooksLoading = ref(true)
  const notesError = ref('')
  const keywordInput = ref('')
  const searchKeyword = ref('')
  const sourceGroup = ref<NoteSourceGroup>('')
  const favoriteOnly = ref(false)
  const noteRequests = useLatestRequest()
  const notebookRequests = useLatestRequest()
  let active = true
  let searchTimer: ReturnType<typeof setTimeout> | undefined
  const hasNoteFilters = computed(() => Boolean(searchKeyword.value || sourceGroup.value || favoriteOnly.value))

  async function loadNotes() {
    const request = noteRequests.begin()
    notesLoading.value = true
    notesError.value = ''
    const params: NotePageQuery = { pageNum: currentPage.value, pageSize: PAGE_SIZE }
    if (searchKeyword.value) params.keyword = searchKeyword.value
    if (selectedNotebook.value) params.notebookId = selectedNotebook.value.id
    if (sourceGroup.value) params.sourceGroup = sourceGroup.value
    if (favoriteOnly.value) params.favorite = true
    try {
      const response = await getNoteCatalogApi(params)
      if (!active || !noteRequests.isLatest(request)) return
      const result = response.data.data
      if (!result || !Array.isArray(result.records) || !Number.isFinite(result.total)) {
        throw new Error('未收到完整的文档列表，请重试')
      }
      total.value = result.total
      const lastPage = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
      if (currentPage.value > lastPage) {
        currentPage.value = lastPage
        await loadNotes()
        return
      }
      notes.value = result.records
    } catch (error) {
      if (active && noteRequests.isLatest(request)) notesError.value = getErrorMessage(error, '文档暂时无法加载')
    } finally {
      if (active && noteRequests.isLatest(request)) notesLoading.value = false
    }
  }

  async function loadNotebooks() {
    const request = notebookRequests.begin()
    notebooksLoading.value = true
    try {
      const response = await getNotebooksApi()
      if (!active || !notebookRequests.isLatest(request)) return
      if (!Array.isArray(response.data.data)) throw new Error('未收到完整的知识库列表')
      notebooks.value = response.data.data
      if (selectedNotebook.value) {
        const refreshed = notebooks.value.find((book) => book.id === selectedNotebook.value?.id)
        selectedNotebook.value = refreshed || null
      }
    } catch {
      // 知识库加载失败不阻断文档列表
    } finally {
      if (active && notebookRequests.isLatest(request)) notebooksLoading.value = false
    }
  }

  async function refreshAll() {
    await Promise.allSettled([loadNotebooks(), loadNotes()])
  }

  function selectNav(kind: NoteLibraryNav) {
    selectedNotebook.value = null
    sourceGroup.value = kind === 'reading' ? 'READING' : kind === 'question' ? 'QUESTION' : ''
    favoriteOnly.value = kind === 'favorite'
    changePage(1)
  }

  function enterNotebook(book: NoteNotebook) {
    selectedNotebook.value = book
    resetSubFilters()
  }

  function resetSubFilters() {
    sourceGroup.value = ''
    favoriteOnly.value = false
    changePage(1)
  }

  function changeSourceGroup(group: NoteSourceGroup) {
    sourceGroup.value = sourceGroup.value === group ? '' : group
    changePage(1)
  }

  function toggleFavoriteFilter() {
    favoriteOnly.value = !favoriteOnly.value
    changePage(1)
  }

  function resetNoteFilters() {
    sourceGroup.value = ''
    favoriteOnly.value = false
    clearSearch()
  }

  function scheduleSearch() {
    clearTimeout(searchTimer)
    searchTimer = setTimeout(applySearch, 280)
  }

  function applySearch() {
    clearTimeout(searchTimer)
    searchKeyword.value = keywordInput.value.trim()
    changePage(1)
  }

  function clearSearch() {
    keywordInput.value = ''
    applySearch()
  }

  function changePage(page: number) {
    currentPage.value = page
    void loadNotes()
  }

  onBeforeUnmount(() => {
    active = false
    noteRequests.invalidate()
    notebookRequests.invalidate()
    clearTimeout(searchTimer)
  })

  return {
    notes,
    total,
    currentPage,
    notesLoading,
    notesError,
    notebooks,
    selectedNotebook,
    notebooksLoading,
    keywordInput,
    sourceGroup,
    favoriteOnly,
    hasNoteFilters,
    loadNotes,
    refreshAll,
    selectNav,
    enterNotebook,
    resetSubFilters,
    changeSourceGroup,
    toggleFavoriteFilter,
    resetNoteFilters,
    scheduleSearch,
    applySearch,
    clearSearch,
    changePage
  }
}
