import { computed, onUnmounted, ref, watch, type Ref } from 'vue'
import type { ResourceVO } from '@/api/modules/resource'
import { useRecentReading } from '@/composables/useRecentReading'
import { useReaderAssistantContext } from '@/composables/useReaderAssistantContext'
import {
  isOpenStaxSourceUrl,
  resolveOpenBookPdfUrl,
  resolveOpenBookTextUrl,
  splitTextIntoChapters
} from './resourceHelpers'

interface ReaderProps {
  modelValue: boolean
  detail: ResourceVO | null
  targetId: number | null
  loading: boolean
  error: boolean
  initialInfo?: boolean
  isAdminTab: boolean
}

export function useResourceReader(props: ReaderProps, visible: Ref<boolean>, readerPage: Ref<number | undefined>) {
  const readingProgress = ref(0)
  const readerTotalPages = ref(0)
  const fullTextBody = ref('')
  const fullTextLoading = ref(false)
  const fullTextError = ref(false)
  const usingTextPreview = ref(false)
  const currentChapterIndex = ref(0)
  let fullTextAbort: AbortController | null = null
  const history = useRecentReading()
  let readingOwner = history.owner
  const { setContext: setReaderContext, clearContext: clearReaderContext } = useReaderAssistantContext()

  const documentUrl = computed(() => resolveOpenBookPdfUrl(props.detail?.documentUrl))
  const readerDocumentUrl = computed(() => {
    const url = documentUrl.value
    if (!url) return ''
    if (url.startsWith('/api/resources/files/')) {
      const version = `${props.detail?.ocrStatus || 'none'}-${props.detail?.contentLength || 0}`
      return `${url}?v=${encodeURIComponent(version)}`
    }
    return url
  })
  const fullTextUrl = computed(() => resolveOpenBookTextUrl(props.detail?.documentUrl))
  const hasInlineText = computed(() =>
    Boolean(
      !documentUrl.value &&
      props.detail?.resourceType === 'INTERNAL' &&
      (fullTextUrl.value || props.detail?.contentText?.trim())
    )
  )
  const canReadInline = computed(() => Boolean(documentUrl.value || hasInlineText.value))
  const isOpenStaxBook = computed(() => isOpenStaxSourceUrl(props.detail?.sourceUrl))
  const isReadingView = computed(() => {
    if (props.initialInfo) return false
    if (props.error) return false
    // 正在从列表点击直接打开阅读时，加载期间也保持全屏阅读态，不先闪出居中小弹窗。
    if (props.loading && !props.initialInfo) return true
    return Boolean(props.detail && canReadInline.value)
  })
  const activeTextSource = computed(() => {
    if (!isReadingView.value || !hasInlineText.value) return ''
    return fullTextUrl.value ? fullTextBody.value : props.detail?.contentText || ''
  })
  const chapters = computed(() => splitTextIntoChapters(activeTextSource.value))
  const activeChapter = computed(() => chapters.value[currentChapterIndex.value] ?? chapters.value[0])

  const loadFullText = async () => {
    fullTextAbort?.abort()
    fullTextAbort = null
    const url = fullTextUrl.value
    if (!url || !visible.value || !isReadingView.value || !hasInlineText.value) {
      fullTextBody.value = ''
      fullTextLoading.value = false
      fullTextError.value = false
      return
    }
    const controller = new AbortController()
    fullTextAbort = controller
    fullTextLoading.value = true
    fullTextError.value = false
    usingTextPreview.value = false
    fullTextBody.value = ''
    currentChapterIndex.value = 0
    try {
      const resp = await fetch(url, { signal: controller.signal })
      if (!resp.ok) throw new Error(`HTTP ${resp.status}`)
      const text = await resp.text()
      if (controller.signal.aborted) return
      if (!text.trim()) throw new Error('全文为空')
      fullTextBody.value = text
    } catch {
      if (!controller.signal.aborted) {
        if (props.detail?.contentText?.trim()) {
          usingTextPreview.value = true
          fullTextBody.value = props.detail.contentText
        } else {
          fullTextError.value = true
        }
      }
    } finally {
      if (!controller.signal.aborted) fullTextLoading.value = false
    }
  }

  // 详情预览无需下载整本书。切换资料或退出阅读时，立即取消上一本书的加载。
  watch(
    [visible, fullTextUrl, () => props.detail?.id, isReadingView, hasInlineText],
    () => {
      readingOwner = history.owner
      usingTextPreview.value = false
      currentChapterIndex.value = 0
      readerTotalPages.value = 0
      void loadFullText()
    },
    { immediate: true }
  )

  watch(
    () => history.owner,
    () => {
      if (!visible.value) return
      fullTextAbort?.abort()
      readerPage.value = undefined
      visible.value = false
    },
    { flush: 'sync' }
  )

  // 先等全文分章完成再恢复。取到的节选不代表原始全文，不能用它覆盖原进度。
  watch(
    [visible, () => props.detail?.id, chapters, fullTextLoading, () => props.loading],
    ([open, id, list, fetching, loading]) => {
      if (!open || !id || !hasInlineText.value || fetching || loading || !list.length || usingTextPreview.value) return
      const chapter = props.isAdminTab ? 1 : (history.readPosition(id) ?? 1)
      currentChapterIndex.value = Math.min(list.length, chapter) - 1
    },
    { immediate: true }
  )

  watch(
    [
      visible,
      () => props.detail?.id,
      isReadingView,
      readerPage,
      readerTotalPages,
      readingProgress,
      currentChapterIndex,
      () => chapters.value.length,
      fullTextLoading,
      () => props.loading
    ],
    ([open, id, reading, page, totalPages, progress, chapterIdx, chapterCount, fetching, loading]) => {
      const item = props.detail
      if (!open || !id || !reading || !item || props.isAdminTab || loading || readingOwner !== history.owner) return
      const info = {
        resourceId: id,
        title: item.title,
        subject: item.subject,
        coverUrl: item.coverUrl ?? undefined,
        resourceKind: item.resourceKind
      }
      if (documentUrl.value && totalPages > 0) {
        history.recordRecentReading({
          ...info,
          currentPage: Math.min(totalPages, page || history.readPosition(documentUrl.value) || 1),
          totalPages,
          percent: progress
        })
      } else if (hasInlineText.value && !fetching && chapterCount && !usingTextPreview.value) {
        history.recordRecentReading({
          ...info,
          currentChapter: chapterIdx + 1,
          totalChapters: chapterCount,
          percent: chapterCount > 1 ? ((chapterIdx + 1) / chapterCount) * 100 : 0
        })
      }
    },
    { immediate: true, flush: 'post' }
  )

  watch(
    [() => props.modelValue, () => props.targetId],
    () => {
      readingProgress.value = 0
    },
    { immediate: true }
  )

  watch(
    () =>
      [
        props.modelValue,
        isReadingView.value,
        props.isAdminTab,
        props.detail?.id,
        props.detail?.materialId,
        props.detail?.ocrStatus,
        props.detail?.documentUrl,
        props.detail?.title,
        props.detail?.subject,
        props.detail?.author,
        props.detail?.summary,
        props.detail?.resourceType,
        props.detail?.status,
        readerPage.value,
        readerTotalPages.value,
        activeChapter.value?.title
      ] as const,
    ([open, reading, adminTab]) => {
      if (!open || !reading || adminTab || !props.detail) {
        clearReaderContext()
        return
      }
      setReaderContext({
        source: 'resource',
        resourceId: props.detail.id,
        // 旧 PDF 即使已有资料 ID 也需要经幂等导入确认 OCR 与页码，避免向助手绑定占位副本。
        materialId: documentUrl.value ? undefined : (props.detail.materialId ?? undefined),
        linkedMaterialId: props.detail.materialId ?? undefined,
        title: props.detail.title,
        subject: props.detail.subject,
        author: props.detail.author,
        summary: props.detail.summary,
        currentPage: readerPage.value && readerPage.value > 0 ? readerPage.value : undefined,
        totalPages: readerTotalPages.value > 0 ? readerTotalPages.value : undefined,
        jumpToPage: (page) => {
          readerPage.value = page
        },
        chapterTitle: hasInlineText.value && chapters.value.length > 1 ? activeChapter.value?.title : undefined,
        importable: props.detail.resourceType === 'INTERNAL' && props.detail.status === 'PUBLISHED'
      })
    },
    { immediate: true }
  )

  onUnmounted(() => {
    clearReaderContext()
    fullTextAbort?.abort()
  })
  return {
    readingProgress,
    readerTotalPages,
    documentUrl,
    readerDocumentUrl,
    isOpenStaxBook,
    fullTextUrl,
    hasInlineText,
    isReadingView,
    chapters,
    currentChapterIndex,
    fullTextLoading,
    fullTextError,
    loadFullText
  }
}
