import http, { handleAuthExpired, resolveApiUrl } from '@/api/http'
import { useUserStore } from '@/stores/user'

export interface AssistantSessionCreatePayload {
  title?: string
  contextType?: string
  contextId?: number
  materialId?: number
  resourceId?: number
  questionSetId?: number
  practiceSessionId?: number
}

export interface AssistantMessageSendPayload {
  contentText: string
  regenerateFromMessageId?: number
  materialIds?: number[]
  modelName?: string
  contextType?: string
  contextId?: number
  materialId?: number
  resourceId?: number
  questionSetId?: number
  practiceSessionId?: number
  deepThinking?: boolean
  thinkingEffort?: 'low' | 'medium' | 'high'
  webSearch?: boolean
}

export type AssistantToolStepStatus = 'RUNNING' | 'SUCCESS' | 'EMPTY' | 'FAILED' | 'WAITING' | 'SKIPPED'

export interface AssistantToolStep {
  stepId: string
  toolName: string
  label: string
  status: AssistantToolStepStatus
  detail?: string
  round?: number
}

export interface AssistantMessage {
  id: number
  role: string
  replyToMessageId?: number
  replay?: {
    contentText: string
    contextType: string
    contextId?: number
    materialIds?: number[]
  } | null
  messageType?: string
  contentText?: string
  reasoningJson?: string
  toolPlanJson?: string
  modelName?: string
  tokenInput?: number
  tokenOutput?: number
  feedback?: 'UP' | 'DOWN' | null
  feedbackAt?: string | null
  createdAt?: string
  /** 仅前端流式阶段使用：实时思考过程文本、耗时与状态。 */
  thinkingText?: string
  thinkingDurationMs?: number
  isThinking?: boolean
  /** 仅前端使用：多步规划与工具执行轨迹。 */
  toolSteps?: AssistantToolStep[]
  /** 本轮回复总耗时（毫秒），流式完成时由前端或服务端写入。 */
  totalDurationMs?: number
  /** 仅前端使用：被用户停止或等待超时的本地回复状态。 */
  localStatus?: 'stopped' | 'timeout'
}

export interface AssistantToolCall {
  id: number
  messageId?: number
  toolName?: string
  toolArgsJson?: string
  toolResultJson?: string
  summaryText?: string
  status?: string
  errorMessage?: string
  startedAt?: string
  finishedAt?: string
  createdAt?: string
}

export interface AssistantRelevantMemory {
  id: number
  memoryScope?: string
  memoryType?: string
  topicName?: string
  summaryText?: string
}

/** rag.retrieve 工具返回的一条引用片段，index 与回答中的 [n] 对应。 */
export interface AssistantCitation {
  index: number
  materialId?: number
  materialTitle?: string
  segmentId?: number
  segmentNo?: number
  pageNo?: number
  sectionTitle?: string
  locationText: string
  contentText?: string
  score?: number
  semanticScore?: number | null
  lexicalScore?: number
}

/** SUFFICIENT：依据充分；WEAK：片段与问题相关度较低；NONE：没有检索到片段。 */
export type AssistantEvidenceLevel = 'SUFFICIENT' | 'WEAK' | 'NONE'

/** rag.retrieve 工具结果：资料问答的检索依据。 */
export interface AssistantRagEvidence {
  materialId?: number
  materialTitle?: string
  queryText?: string
  retrievalMode?: 'VECTOR' | 'TEXT'
  degraded?: boolean
  degradeReason?: string | null
  mockEmbedding?: boolean
  evidenceLevel?: AssistantEvidenceLevel
  citations: AssistantCitation[]
}

export interface AssistantSessionPageItem {
  id: number
  title: string
  status?: string
  pinned?: number
  currentContextType?: string
  currentContextId?: number
  lastMessagePreview?: string
  lastMessageAt?: string
  createdAt?: string
}

export interface AssistantSessionPagePayload {
  current: number
  size: number
  total: number
  pages: number
  records: AssistantSessionPageItem[]
}

export interface AssistantSessionDetail {
  id: number
  title: string
  status?: string
  pinned?: number
  currentContextType?: string
  currentContextId?: number
  currentMaterialId?: number
  currentMaterialIds?: number[]
  currentQuestionSetId?: number
  currentPracticeSessionId?: number
  lastMessageAt?: string
  createdAt?: string
  updatedAt?: string
  messages: AssistantMessage[]
  hasMoreMessages?: boolean
  recentToolCalls: AssistantToolCall[]
}

export interface AssistantChatReply {
  sessionId: number
  sessionTitle?: string
  userMessage: AssistantMessage
  assistantMessage: AssistantMessage
  toolCalls: AssistantToolCall[]
  usedMemories: AssistantRelevantMemory[]
}

export interface AssistantPlannedTask {
  taskType: string
  noteTitle?: string
  noteContent?: string
  moodTag?: string
  studyNote?: string
  resourceId?: number
  resourceTitle?: string
  modelName?: string
  summaryType?: string
  saveAsNote?: boolean
  temperature?: number
  questionCount?: number
  singleCount?: number
  multipleCount?: number
  judgeCount?: number
  shortAnswerCount?: number
  difficultyLevel?: number
  knowledgePoints?: string[]
  adjustmentNote?: string
  requiresQuestionTypeConfirmation?: boolean
}

export interface AssistantAction {
  actionId: string
  sessionId: number
  revision: number
  status: string
  expiresAt?: string
  materialId?: number
  materialTitle?: string
  tasks: AssistantPlannedTask[]
  taskIds: number[]
  message?: string
}

export type AssistantActionDecision = 'CONFIRM' | 'CANCEL'

export interface AssistantStreamTracePayload {
  modelName?: string
  reasoningJson?: string
  toolPlanJson?: string
  toolCalls?: AssistantToolCall[]
  usedMemories?: AssistantRelevantMemory[]
}

export type AssistantStreamEvent =
  | {
      type: 'session'
      sessionId: number
      currentContextType?: string
      currentContextId?: number
      currentMaterialId?: number
      currentMaterialIds?: number[]
      sessionTitle?: string
      userMessage?: AssistantMessage
    }
  | ({
      type: 'trace'
    } & AssistantStreamTracePayload)
  | ({
      type: 'tool_step'
    } & AssistantToolStep)
  | {
      type: 'reasoning_delta'
      delta: string
      source?: 'PROVIDER'
    }
  | {
      type: 'delta'
      delta: string
    }
  | {
      type: 'done'
      reply: AssistantChatReply
    }
  | {
      type: 'error'
      message: string
    }

export interface AssistantStreamOptions {
  sessionId: number
  data: AssistantMessageSendPayload
  signal?: AbortSignal
  /** 连续多久没有收到任何数据就判定为超时（毫秒），0 表示不限制。 */
  idleTimeoutMs?: number
  onEvent: (event: AssistantStreamEvent) => void
}

export const ASSISTANT_STREAM_IDLE_TIMEOUT_MS = 90000

export class AssistantStreamTimeoutError extends Error {
  constructor(message = '助手长时间没有响应，已停止等待') {
    super(message)
    this.name = 'TimeoutError'
  }
}

export const createAssistantSessionApi = (data: AssistantSessionCreatePayload) => http.post('/assistant/sessions', data)

export const getAssistantSessionPageApi = (params: Record<string, unknown>) =>
  http.get('/assistant/sessions/page', { params })

export type ReaderSessionQuery = { materialId: number } | { resourceId: number }

export const getLatestReaderSessionApi = (params: ReaderSessionQuery, signal: AbortSignal) =>
  http.get<{ data: AssistantSessionDetail | null }>('/assistant/sessions/reader-latest', { params, signal, timeout: 10000 })

export const getAssistantSessionDetailApi = (sessionId: number, messageLimit = 30, beforeMessageId?: number) =>
  http.get(`/assistant/sessions/${sessionId}`, {
    params: { messageLimit, beforeMessageId }
  })

export const renameAssistantSessionApi = (sessionId: number, title: string) =>
  http.put(`/assistant/sessions/${sessionId}/title`, { title })

export const updateAssistantSessionPinnedApi = (sessionId: number, pinned: boolean) =>
  http.put(`/assistant/sessions/${sessionId}/pinned`, { pinned })

export const updateAssistantMessageFeedbackApi = (
  sessionId: number,
  messageId: number,
  feedback: 'UP' | 'DOWN' | null
) => http.put(`/assistant/sessions/${sessionId}/messages/${messageId}/feedback`, { feedback })

export const sendAssistantMessageApi = (sessionId: number, data: AssistantMessageSendPayload) =>
  http.post(`/assistant/sessions/${sessionId}/messages`, data)

export const deleteAssistantSessionApi = (sessionId: number) => http.delete(`/assistant/sessions/${sessionId}`)

export const getAssistantPendingActionApi = (sessionId: number) =>
  http.get(`/assistant/sessions/${sessionId}/actions/pending`)

export const decideAssistantActionApi = (
  sessionId: number,
  actionId: string,
  revision: number,
  decision: AssistantActionDecision
) =>
  http.post(`/assistant/sessions/${sessionId}/actions/${encodeURIComponent(actionId)}/decision`, { revision, decision })

export const streamAssistantMessageApi = async (options: AssistantStreamOptions) => {
  const userStore = useUserStore()
  const token = userStore.token
  const idleTimeoutMs = options.idleTimeoutMs ?? ASSISTANT_STREAM_IDLE_TIMEOUT_MS
  const controller = new AbortController()
  let timedOut = false
  let idleTimer: number | undefined

  const armIdleTimer = () => {
    window.clearTimeout(idleTimer)
    if (idleTimeoutMs > 0) {
      idleTimer = window.setTimeout(() => {
        timedOut = true
        controller.abort()
      }, idleTimeoutMs)
    }
  }
  const forwardAbort = () => controller.abort()
  if (options.signal?.aborted) {
    forwardAbort()
  } else {
    options.signal?.addEventListener('abort', forwardAbort, { once: true })
  }

  try {
    armIdleTimer()
    const response = await fetch(resolveApiUrl(`/assistant/sessions/${options.sessionId}/messages/stream`), {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Accept: 'text/event-stream',
        ...(token ? { Authorization: `Bearer ${token}` } : {})
      },
      body: JSON.stringify(options.data),
      signal: controller.signal
    })

    if (!response.ok || response.headers.get('content-type')?.includes('application/json')) {
      const rawText = await response.text()
      let message = '流式请求失败'

      try {
        const parsed = JSON.parse(rawText)
        message = parsed.message || message
      } catch {
        message = rawText || message
      }

      if (response.status === 401 && userStore.token === token) throw handleAuthExpired(message)
      throw new Error(message)
    }

    if (!response.body) {
      throw new Error('浏览器未返回流式响应体')
    }

    const reader = response.body.getReader()
    const decoder = new TextDecoder('utf-8')
    let buffer = ''
    let terminal = false

    const processEventBlock = (block: string) => {
      if (terminal) return
      const dataLines = block
        .split('\n')
        .map((line) => line.trimEnd())
        .filter((line) => line.startsWith('data:'))
        .map((line) => line.slice(5).trim())

      if (!dataLines.length) {
        return
      }

      const payloadText = dataLines.join('\n')
      if (!payloadText) {
        return
      }

      let payload: AssistantStreamEvent
      try {
        payload = JSON.parse(payloadText) as AssistantStreamEvent
      } catch {
        // 跳过无法解析的事件块，避免一条坏数据中断整个回复。
        return
      }
      terminal = payload.type === 'done' || payload.type === 'error'
      options.onEvent(payload)
    }

    const flushBuffer = () => {
      buffer = buffer.replace(/\r\n/g, '\n')
      let separatorIndex = buffer.indexOf('\n\n')
      while (separatorIndex >= 0) {
        const block = buffer.slice(0, separatorIndex).trim()
        buffer = buffer.slice(separatorIndex + 2)
        if (block) {
          processEventBlock(block)
        }
        separatorIndex = buffer.indexOf('\n\n')
      }
    }

    try {
      while (!terminal) {
        armIdleTimer()
        const { value, done } = await reader.read()
        if (done) {
          break
        }
        buffer += decoder.decode(value, { stream: true })
        flushBuffer()
      }

      buffer += decoder.decode()
      if (buffer.trim()) {
        processEventBlock(buffer.trim())
      }
    } finally {
      window.clearTimeout(idleTimer)
      void reader.cancel().catch(() => undefined)
    }
  } catch (error) {
    if (timedOut) {
      throw new AssistantStreamTimeoutError()
    }
    throw error
  } finally {
    window.clearTimeout(idleTimer)
    options.signal?.removeEventListener('abort', forwardAbort)
  }
}
