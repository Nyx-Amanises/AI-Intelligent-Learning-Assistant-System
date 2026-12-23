import { computed } from 'vue'
import { useRoute } from 'vue-router'
import type { AssistantSessionCreatePayload } from '@/api/modules/assistant'
import { ASSISTANT_PRACTICE_QUERY_KEY } from '@/composables/useAssistantContext'
import { activeReaderContext } from '@/composables/useReaderAssistantContext'

/**
 * 当前页面可绑定到助手会话的上下文。
 * SummaryView / QuizView 会把正在查看的资料或题集写进路由 query，
 * 这里读出来生成"按当前页面创建会话"所需的载荷。
 */
export interface CurrentPageBinding {
  bindable: boolean
  label: string
  helperText: string
  payload: AssistantSessionCreatePayload
}

export const ASSISTANT_MATERIAL_QUERY_KEY = 'assistantMaterialId'
export const ASSISTANT_QUESTION_SET_QUERY_KEY = 'assistantQuestionSetId'

const GENERIC_BINDING: CurrentPageBinding = {
  bindable: false,
  label: '通用对话',
  helperText: '整理资料、解答问题，陪你把知识学扎实。',
  payload: {}
}

const resolveRouteLabel = (path: string) => {
  switch (path) {
    case '/resources':
    case '/dashboard':
      return '找资料'
    case '/materials':
      return '我的资料'
    case '/summary':
      return '学习总结'
    case '/quiz':
      return '题集'
    case '/practice':
      return '练习记录'
    case '/ai-tasks':
      return '任务中心'
    case '/ai-config':
      return 'AI 配置'
    default:
      return '当前页面'
  }
}

const toNumeric = (value: unknown): number | undefined => {
  if (Array.isArray(value)) {
    return toNumeric(value[0])
  }
  const parsed = Number(value)
  return Number.isSafeInteger(parsed) && parsed > 0 ? parsed : undefined
}

export const useAssistantPageBinding = () => {
  const route = useRoute()

  const resolveContextQueryId = (...keys: string[]) => {
    for (const key of keys) {
      const resolved = toNumeric(route.query[key])
      if (resolved) {
        return resolved
      }
    }
    return undefined
  }

  const currentBinding = computed<CurrentPageBinding>(() => {
    const reader = activeReaderContext.value
    if (reader) {
      const locationSuffix = reader.chapterTitle
        ? `（当前章节：${reader.chapterTitle}）`
        : reader.currentPage && reader.currentPage > 0
          ? reader.totalPages && reader.totalPages > 0
            ? `（第 ${reader.currentPage}/${reader.totalPages} 页）`
            : `（第 ${reader.currentPage} 页）`
          : ''
      if (reader.materialId && Number.isSafeInteger(reader.materialId) && reader.materialId > 0) {
        return {
          bindable: true,
          label: `《${reader.title}》`,
          helperText: `已自动关联当前正在阅读的《${reader.title}》${locationSuffix}，可以直接针对本书提问。`,
          payload: {
            contextType: 'MATERIAL',
            contextId: reader.materialId,
            materialId: reader.materialId
          }
        }
      }
      if (reader.importable && reader.resourceId && Number.isSafeInteger(reader.resourceId) && reader.resourceId > 0) {
        return {
          bindable: true,
          label: `《${reader.title}》`,
          helperText: `已自动关联当前正在阅读的《${reader.title}》${locationSuffix}，提问时将自动绑定本书上下文。`,
          payload: {
            contextType: 'RESOURCE',
            contextId: reader.resourceId,
            resourceId: reader.resourceId
          }
        }
      }
    }

    const questionSetId = resolveContextQueryId(ASSISTANT_QUESTION_SET_QUERY_KEY)
    const materialId = resolveContextQueryId(ASSISTANT_MATERIAL_QUERY_KEY)
    const pageLabel = resolveRouteLabel(route.path)
    const practiceSessionId =
      route.path === '/practice' ? resolveContextQueryId(ASSISTANT_PRACTICE_QUERY_KEY) : undefined

    if (practiceSessionId && practiceSessionId === toNumeric(route.query.sessionId)) {
      return {
        bindable: true,
        label: `练习 #${practiceSessionId}`,
        helperText: '已关联当前打开的练习记录，可分析作答、得分与复习重点。',
        payload: {
          contextType: 'PRACTICE_SESSION',
          contextId: practiceSessionId,
          practiceSessionId,
          ...(questionSetId ? { questionSetId } : {}),
          ...(materialId ? { materialId } : {})
        }
      }
    }

    // 练习页只使用已经加载成功的练习记录，不能退回到旧题集或资料上下文。
    if (route.path === '/practice') return GENERIC_BINDING

    if (questionSetId) {
      return {
        bindable: true,
        label: `题集 #${questionSetId}`,
        helperText: `已关联「${pageLabel}」页面正在查看的题集，从这里发起的对话会带上这套题的上下文。`,
        payload: {
          contextType: 'QUESTION_SET',
          questionSetId,
          ...(materialId ? { materialId } : {})
        }
      }
    }

    if (materialId) {
      return {
        bindable: true,
        label: `资料 #${materialId}`,
        helperText: `已关联「${pageLabel}」页面正在查看的资料，从这里发起的对话会带上这份资料的上下文。`,
        payload: {
          contextType: 'MATERIAL',
          materialId
        }
      }
    }

    return GENERIC_BINDING
  })

  return { currentBinding }
}
