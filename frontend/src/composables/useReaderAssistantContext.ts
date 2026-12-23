import { readonly, ref } from 'vue'

/**
 * 当前打开的阅读器上下文（公共资源阅读器或「我的资料」阅读器）。
 * 伴读问答据此自动绑定当前正在阅读的书籍，避免丢失书籍上下文。
 */
export interface ActiveReaderContext {
  source: 'resource' | 'material'
  resourceId?: number
  materialId?: number
  title: string
  subject?: string
  author?: string
  summary?: string
  currentPage?: number
  totalPages?: number
  chapterTitle?: string
  importable?: boolean
}

const activeReaderContextState = ref<ActiveReaderContext | null>(null)
let activeOwnerToken = 0

export const activeReaderContext = readonly(activeReaderContextState)

export const useReaderAssistantContext = () => {
  const ownerToken = ++activeOwnerToken

  const setContext = (context: ActiveReaderContext | null) => {
    if (!context || !context.title?.trim()) {
      clearContext()
      return
    }
    activeOwnerToken = ownerToken
    activeReaderContextState.value = {
      ...context,
      title: context.title.trim()
    }
  }

  const clearContext = () => {
    if (activeOwnerToken === ownerToken) {
      activeReaderContextState.value = null
    }
  }

  return {
    activeReaderContext,
    setContext,
    clearContext
  }
}

/** 公共资源经后端自动导入绑定为个人资料后，回填 materialId，避免同书重复导入。 */
export const patchActiveReaderMaterialId = (resourceId: number | undefined, materialId: number | undefined) => {
  if (!materialId || !Number.isSafeInteger(materialId) || materialId <= 0) return
  const current = activeReaderContextState.value
  if (!current) return
  if (resourceId && current.resourceId && current.resourceId !== resourceId) return
  if (current.materialId === materialId) return
  activeReaderContextState.value = {
    ...current,
    materialId
  }
}
