import { ref } from 'vue'

export interface AssistantReturnState {
  sessionId: number | null
  fullscreen: boolean
}

export interface AssistantRestoreRequest {
  seq: number
  sessionId: number | null
  fullscreen: boolean
}

const lastAssistantState = ref<AssistantReturnState>({
  sessionId: null,
  fullscreen: true
})

const restoreRequest = ref<AssistantRestoreRequest | null>(null)
let restoreSeq = 0

/**
 * 协调「从 AI 助教卡片跳转目标页 → 点返回恢复原 AI 对话」的跨组件状态。
 */
export function useAssistantReturn() {
  const rememberAssistantReturn = (sessionId: number | null, fullscreen: boolean) => {
    lastAssistantState.value = { sessionId, fullscreen }
  }

  const requestReturnToAssistant = (fallbackFullscreen = true) => {
    restoreRequest.value = {
      seq: ++restoreSeq,
      sessionId: lastAssistantState.value.sessionId,
      fullscreen: lastAssistantState.value.sessionId !== null ? lastAssistantState.value.fullscreen : fallbackFullscreen
    }
  }

  const clearRestoreRequest = () => {
    restoreRequest.value = null
  }

  return {
    lastAssistantState,
    restoreRequest,
    rememberAssistantReturn,
    requestReturnToAssistant,
    clearRestoreRequest
  }
}
