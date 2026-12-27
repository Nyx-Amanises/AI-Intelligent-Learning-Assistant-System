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

export const useQuizScopeMetadata = (getMaterialId: () => number | undefined) => {
  const scopeMetadata = ref<QuestionScopeMetadata | null>(null)
  const scopeMetaLoading = ref(false)
  const scopeMetaError = ref('')
  let scopeMetaRequestId = 0
  let disposed = false

  const hasPageNumbers = computed(() =>
    Boolean(scopeMetadata.value?.maxPageNo && scopeMetadata.value.maxPageNo > 0)
  )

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
    loadScopeMetadata,
    formatChapterOption
  }
}
