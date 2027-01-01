import { computed, onUnmounted, ref, watch } from 'vue'
import {
  getQuestionScopeMetadataApi,
  type QuestionChapterScope,
  type QuestionScopeMetadata
} from '@/api/modules/ai'
import { getErrorMessage } from '@/utils/errorMessage'

export const formatChapterOption = (chapter: QuestionChapterScope) => {
  if (chapter.startPage && chapter.endPage) {
    const pages =
      chapter.startPage === chapter.endPage
        ? `第 ${chapter.startPage} 页`
        : `第 ${chapter.startPage}-${chapter.endPage} 页`
    return `${chapter.title}（${pages}）`
  }
  return `${chapter.title}（${chapter.segmentCount} 段）`
}

const compactPageRanges = (pages: number[]) => {
  const ranges: string[] = []
  for (let i = 0; i < pages.length; i++) {
    if (ranges.length === 5) return ranges.join('、') + ' 等'
    const first = pages[i]
    while (i + 1 < pages.length && pages[i + 1] === pages[i] + 1) i++
    ranges.push(first === pages[i] ? String(first) : `${first}–${pages[i]}`)
  }
  return ranges.join('、')
}

export const useQuizScopeMetadata = (getMaterialId: () => number | undefined) => {
  const scopeMetadata = ref<QuestionScopeMetadata | null>(null)
  const scopeMetaLoading = ref(false)
  const scopeMetaError = ref('')
  let scopeMetaRequestId = 0
  let disposed = false

  // 旧接口仅提供首末页。总页数本身不能证明分段带有物理页码。
  const hasPageNumbers = computed(() => {
    const meta = scopeMetadata.value
    if (meta?.availablePageNumbers) return meta.availablePageNumbers.length > 0
    return Boolean(meta?.maxPageNo && meta.maxPageNo > 0)
  })

  const pageCoverage = computed(() => {
    const meta = scopeMetadata.value
    if (!meta) return ''
    if (!hasPageNumbers.value) return '当前资料没有可用的页码信息，仅可按已解析的正文选取内容。'
    const pages = meta.availablePageNumbers
    if (!pages) return `可用页码范围为第 ${meta.minPageNo ?? 1}–${meta.maxPageNo} 页，空白页会跳过。`
    const total = meta.totalPages ? `共 ${meta.totalPages} 页，` : ''
    return `${total}AI 可参考其中 ${pages.length} 页的正文（第 ${compactPageRanges(pages)} 页）。`
  })

  const loadScopeMetadata = async () => {
    const materialId = getMaterialId()
    const requestId = ++scopeMetaRequestId
    scopeMetadata.value = null
    scopeMetaError.value = ''
    scopeMetaLoading.value = Boolean(materialId)
    if (!materialId) return
    try {
      const response = await getQuestionScopeMetadataApi(materialId)
      if (disposed || requestId !== scopeMetaRequestId) return
      if (response.data.data?.materialId !== materialId) {
        throw new Error('章节目录和页码信息没有加载出来')
      }
      scopeMetadata.value = response.data.data
    } catch (error) {
      if (!disposed && requestId === scopeMetaRequestId) {
        scopeMetaError.value = getErrorMessage(error, '章节目录和页码信息没有加载出来')
      }
    } finally {
      if (!disposed && requestId === scopeMetaRequestId) scopeMetaLoading.value = false
    }
  }

  watch(getMaterialId, () => {
    void loadScopeMetadata()
  }, { immediate: true })

  onUnmounted(() => {
    disposed = true
    scopeMetaRequestId++
  })

  return {
    scopeMetadata,
    scopeMetaLoading,
    scopeMetaError,
    hasPageNumbers,
    pageCoverage,
    loadScopeMetadata,
    formatChapterOption
  }
}
