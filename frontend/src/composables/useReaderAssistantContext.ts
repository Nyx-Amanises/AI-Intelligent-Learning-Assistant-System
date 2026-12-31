import { readonly, ref } from 'vue'

/**
 * 当前打开的阅读器上下文（公共资源阅读器或「我的资料」阅读器）。
 * 伴读问答据此自动绑定当前正在阅读的书籍，避免丢失书籍上下文。
 */
export interface ActiveReaderContext {
  source: 'resource' | 'material'
  resourceId?: number
  materialId?: number
  /** 已有关联只用于续聊和引用定位。公共 PDF 提问前仍须通过幂等导入确认 OCR 和页码。 */
  linkedMaterialId?: number
  title: string
  subject?: string
  author?: string
  summary?: string
  currentPage?: number
  totalPages?: number
  jumpToPage?: (page: number) => void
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
    const previous = activeReaderContextState.value
    const sameResource = activeOwnerToken === ownerToken && previous?.source === 'resource' &&
      context.source === 'resource' && context.resourceId && context.resourceId === previous.resourceId
    activeOwnerToken = ownerToken
    activeReaderContextState.value = {
      ...context,
      // 自动导入后列表可能尚未刷新，翻页不能冲掉刚确认的关联。
      linkedMaterialId: context.linkedMaterialId ?? (sameResource ? previous.linkedMaterialId : undefined),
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
export const patchActiveReaderMaterialId = (resourceId: number | undefined, materialId: number | undefined, imported = true) => {
  if (!materialId || !Number.isSafeInteger(materialId) || materialId <= 0) return
  const current = activeReaderContextState.value
  if (!resourceId || current?.source !== 'resource' || current.resourceId !== resourceId) return
  activeReaderContextState.value = {
    ...current,
    linkedMaterialId: materialId,
    ...(imported ? { materialId } : {})
  }
}
