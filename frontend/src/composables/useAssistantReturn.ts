import { ref } from 'vue'

export interface AssistantReturnAnchor {
  sessionId: number
  scrollTop: number
  messageId?: number
  token?: number
}

export interface AssistantReturnState {
  sessionId: number | null
  fullscreen: boolean
  anchor: AssistantReturnAnchor | null
}

export interface AssistantRestoreRequest {
  seq: number
  sessionId: number | null
  fullscreen: boolean
  anchor: AssistantReturnAnchor | null
}

const STORAGE_KEY = 'xingyue:assistant-return-state'

const readStoredReturnState = (): AssistantReturnState => {
  try {
    const raw = window.sessionStorage.getItem(STORAGE_KEY)
    if (!raw) return { sessionId: null, fullscreen: true, anchor: null }
    const parsed = JSON.parse(raw) as Partial<AssistantReturnState>
    const sessionId =
      typeof parsed.sessionId === 'number' && Number.isSafeInteger(parsed.sessionId) && parsed.sessionId > 0
        ? parsed.sessionId
        : null
    const anchor =
      parsed.anchor &&
      typeof parsed.anchor.sessionId === 'number' &&
      Number.isFinite(parsed.anchor.scrollTop)
        ? {
            sessionId: parsed.anchor.sessionId,
            scrollTop: Math.max(0, parsed.anchor.scrollTop),
            messageId:
              typeof parsed.anchor.messageId === 'number' && Number.isSafeInteger(parsed.anchor.messageId)
                ? parsed.anchor.messageId
                : undefined
          }
        : null
    return {
      sessionId,
      fullscreen: parsed.fullscreen !== false,
      anchor
    }
  } catch {
    return { sessionId: null, fullscreen: true, anchor: null }
  }
}

const persistReturnState = (state: AssistantReturnState) => {
  try {
    window.sessionStorage.setItem(STORAGE_KEY, JSON.stringify(state))
  } catch {
    // 隐私模式等场景下静默降级为内存态
  }
}

const lastAssistantState = ref<AssistantReturnState>(readStoredReturnState())
const restoreRequest = ref<AssistantRestoreRequest | null>(null)
let restoreSeq = 0
let lastReturnTriggerAt = 0

/**
 * 协调「从 AI 助教卡片跳转目标页 → 点返回恢复原 AI 对话及对应滚动位置」的跨组件状态。
 */
export function useAssistantReturn() {
  const rememberAssistantReturn = (
    sessionId: number | null,
    fullscreen: boolean,
    anchor: Omit<AssistantReturnAnchor, 'token'> | null = null
  ) => {
    const next: AssistantReturnState = {
      sessionId,
      fullscreen,
      anchor: anchor
        ? {
            sessionId: anchor.sessionId,
            scrollTop: Math.max(0, Number.isFinite(anchor.scrollTop) ? anchor.scrollTop : 0),
            messageId: anchor.messageId
          }
        : null
    }
    lastAssistantState.value = next
    persistReturnState(next)
  }

  const requestReturnToAssistant = (fallbackFullscreen = true) => {
    const seq = ++restoreSeq
    lastReturnTriggerAt = Date.now()
    const storedAnchor = lastAssistantState.value.anchor
    restoreRequest.value = {
      seq,
      sessionId: lastAssistantState.value.sessionId,
      fullscreen: lastAssistantState.value.sessionId !== null ? lastAssistantState.value.fullscreen : fallbackFullscreen,
      anchor: storedAnchor ? { ...storedAnchor, token: seq } : null
    }
  }

  const wasReturnedRecently = (withinMs = 600) => Date.now() - lastReturnTriggerAt < withinMs

  const clearRestoreRequest = () => {
    restoreRequest.value = null
  }

  return {
    lastAssistantState,
    restoreRequest,
    rememberAssistantReturn,
    requestReturnToAssistant,
    wasReturnedRecently,
    clearRestoreRequest
  }
}
