import { computed, nextTick, onBeforeUnmount, ref, watch, type Ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  type AssistantChatReply,
  type AssistantMessage,
  type AssistantMessageSendPayload,
  type AssistantRelevantMemory,
  type AssistantSessionDetail,
  type AssistantStreamEvent,
  type AssistantStreamTracePayload,
  type AssistantToolCall,
  type AssistantToolStep,
  streamAssistantMessageApi
} from '@/api/modules/assistant'
import { activeReaderContext, patchActiveReaderMaterialId } from '@/composables/useReaderAssistantContext'
import { useAssistantLauncherPrefs } from '@/composables/useAssistantLauncherPrefs'
import { useAssistantAttachments, type AssistantAttachment } from '@/composables/useAssistantAttachments'
import { getErrorMessage } from '@/utils/errorMessage'
import { buildLocalDateTime, isUserMessage, toTimeValue } from '@/utils/assistantFormat'
import { createTypewriterQueue, extractMessageTotalDurationMs, type TypewriterQueue } from '@/utils/assistantTypewriter'
import { mergeUniqueById } from '@/composables/useAssistantSessions'
import { ASSISTANT_NAME } from '@/config/brand'

export interface PendingTurnState {
  sessionId: number
  optimisticUserId: number
  actualUserId?: number
  assistantMessageId: number
}

export interface AssistantStreamOptions {
  sessionDetail: Ref<AssistantSessionDetail | null>
  activeSessionId: Ref<number | null>
  /** 尚未创建会话时，也要按当前书籍隔离输入和附件。 */
  homeDraftKey?: Readonly<Ref<string | null>>
  sessionSwitching?: Readonly<Ref<boolean>>
  loadSessionPage: (selectFallback: boolean) => Promise<void>
  loadSessionDetail: (sessionId: number, refreshLatest?: boolean) => Promise<void>
  createSession: (
    bindCurrentPage: boolean,
    silent?: boolean,
    allowWhileSending?: boolean
  ) => Promise<AssistantSessionDetail | null>
  /** 首条消息自动建会话时是否绑定当前页面。 */
  shouldBindCurrentPage: () => boolean
  /** 发送消息前按需补充阅读器/页面上下文（例如阅读器内发消息但会话尚未绑定本书）。 */
  resolveMessageContext?: () => Partial<AssistantMessageSendPayload> | null
  /** 请求消息列表滚动到底部；`force` 表示忽略"用户正在上翻"的判定。 */
  requestScroll: (force?: boolean) => void
}

const EMPTY_TOOL_CALLS: AssistantToolCall[] = []
const EMPTY_MEMORIES: AssistantRelevantMemory[] = []
const EMPTY_REPLY_NOTICE = '问题已发送，但未收到回复正文。请重新打开会话查看，或重新生成回复。'

// SSE 的 JSON 来自网络。只有确认完整的消息对属于本轮，才能释放发送前的草稿与附件。
function matchesPendingTurn(
  event: AssistantStreamEvent,
  sessionId: number,
  expectedQuestionId?: number,
  regenerating = false
) {
  if (event.type !== 'session' && event.type !== 'done') return true
  const payload = event.type === 'done' ? event.reply : event
  if (payload?.sessionId !== sessionId) return false
  const question = payload.userMessage
  if (!question) return event.type === 'session'
  if (!Number.isSafeInteger(question.id) || question.id <= 0 || !isUserMessage(question.role)) return false
  if (expectedQuestionId !== undefined && question.id !== expectedQuestionId) return false
  if (event.type === 'session') return true
  const answer = event.reply.assistantMessage
  if (!answer || !Number.isSafeInteger(answer.id) || answer.id <= 0 || answer.id === question.id) return false
  if (answer.role !== 'ASSISTANT') return false
  // 旧版普通回复可能没有父消息编号。重新生成时必须有明确关联。
  return (!regenerating && answer.replyToMessageId == null) || answer.replyToMessageId === question.id
}

/** 发送消息与流式回复：乐观消息、增量渲染、停止 / 超时收尾、工具调用与记忆轨迹。 */
export const useAssistantStream = (options: AssistantStreamOptions) => {
  const { sessionDetail, activeSessionId } = options

  const draftMessage = ref('')
  const draftCount = computed(() => draftMessage.value.length)
  const { deepThinkingEnabled: deepThinking, thinkingEffort } = useAssistantLauncherPrefs()
  const {
    attachments,
    hasPendingAttachments,
    readyAttachments,
    addFiles,
    releaseAttachments,
    removeAttachment,
    retryAttachment,
    clearAttachments
  } = useAssistantAttachments()
  // 联网搜索永久自动按需检测（后端 AssistantWebSearchService.planQuery 自动判断是否需要检索网页）
  const webSearch = ref(true)
  const sendingMessage = ref(false)
  const sendingHomeKey = ref<string | null>(null)
  const switching = () => Boolean(options.sessionSwitching?.value)
  const addAttachmentFiles = (files: FileList | File[]) => {
    if (!switching()) addFiles(files)
  }
  type Draft = { text: string; files: AssistantAttachment[] }
  const savedDrafts = ref<Draft[]>([])
  type DraftKey = number | string | null
  const parked = new Map<DraftKey, { current: Draft; saved: Draft[] }>()
  let inFlightDraft: Draft | undefined
  const releaseDraft = (draft: Draft) => releaseAttachments(draft.files)
  const takeDraft = (): Draft => {
    const snapshot = { text: draftMessage.value, files: attachments.value }
    draftMessage.value = ''
    // 预览 URL 仍归本轮所有，直到收到成功的 done 才释放。
    attachments.value = []
    return snapshot
  }
  const restoreDraft = (draft: Draft) => {
    if (draftMessage.value || attachments.value.length) {
      savedDrafts.value.push(draft)
      return
    }
    draftMessage.value = draft.text
    attachments.value = draft.files
  }
  const swapSavedDraft = () => {
    if (switching() || sendingMessage.value || hasPendingAttachments.value) return
    const saved = savedDrafts.value.shift()
    if (!saved) return
    if (draftMessage.value || attachments.value.length) savedDrafts.value.push(takeDraft())
    restoreDraft(saved)
  }
  const discardSavedDraft = () => {
    if (switching()) return
    const draft = savedDrafts.value.shift()
    if (draft) releaseDraft(draft)
  }
  const releaseSessionDrafts = (id: DraftKey) => {
    const group = parked.get(id)
    if (!group) return
    releaseDraft(group.current)
    group.saved.forEach(releaseDraft)
    parked.delete(id)
  }
  const settleDraft = (restore: boolean) => {
    if (!inFlightDraft) return
    if (restore) restoreDraft(inFlightDraft)
    else releaseDraft(inFlightDraft)
    inFlightDraft = undefined
  }
  const pendingTurn = ref<PendingTurnState | null>(null)
  const toolCallMap = ref<Record<number, AssistantToolCall[]>>({})
  const memoryMap = ref<Record<number, AssistantRelevantMemory[]>>({})
  /** 供读屏软件播报的整轮结果（避免逐字播报流式内容）。 */
  const liveAnnouncement = ref('')
  let streamAbortController: AbortController | null = null
  let streamRunSeq = 0
  let nextLocalId = -Date.now()
  let activeThinkingQueue: TypewriterQueue | null = null
  let activeContentQueue: TypewriterQueue | null = null
  let thinkingStartedAt = 0
  let thinkingElapsedTimer: number | undefined

  const stopTypewriterQueues = () => {
    window.clearInterval(thinkingElapsedTimer)
    thinkingElapsedTimer = undefined
    activeThinkingQueue?.cancel()
    activeContentQueue?.cancel()
    activeThinkingQueue = null
    activeContentQueue = null
    thinkingStartedAt = 0
  }

  /** 正在流式生成的助手消息 id；没有生成中的回复时为 null。 */
  const streamingMessageId = computed(() =>
    sendingMessage.value && pendingTurn.value ? pendingTurn.value.assistantMessageId : null
  )

  /**
   * 新工具轨迹按回复版本绑定。按用户消息保存的旧轨迹只归第一版，不能串到后来的重试。
   * 在消息列表或工具调用映射变化时只计算一次，模板里不再逐条回溯扫描。
   */
  const relatedToolCallMap = computed(() => {
    const map = new Map<number, AssistantToolCall[]>()
    const messages = sessionDetail.value?.messages || []
    const legacyParents = new Set<number>()
    let lastUserMessageId: number | undefined
    for (const message of messages) {
      if (isUserMessage(message.role)) {
        lastUserMessageId = message.id
        legacyParents.add(message.id)
        continue
      }
      if (message.role?.toUpperCase() !== 'ASSISTANT' || message.messageType === 'ACTION_RESULT') continue
      const parentId = message.replyToMessageId || lastUserMessageId
      const toolCalls = toolCallMap.value[message.id] ??
        (parentId && legacyParents.has(parentId) && message.id > 0 ? toolCallMap.value[parentId] : undefined)
      if (parentId) legacyParents.delete(parentId)
      if (toolCalls?.length) {
        map.set(message.id, toolCalls)
      }
    }
    return map
  })

  const getRelatedToolCalls = (messageId: number) => relatedToolCallMap.value.get(messageId) || EMPTY_TOOL_CALLS

  const getMemories = (messageId?: number) =>
    messageId ? memoryMap.value[messageId] || EMPTY_MEMORIES : EMPTY_MEMORIES

  const ingestToolCalls = (toolCalls: AssistantToolCall[]) => {
    if (!toolCalls.length) {
      return
    }
    const nextMap = { ...toolCallMap.value }
    toolCalls.forEach((toolCall) => {
      const messageId = Number(toolCall.messageId || 0)
      if (!messageId) {
        return
      }
      const currentCalls = nextMap[messageId] ? [...nextMap[messageId]] : []
      const existingIndex = currentCalls.findIndex((item) => item.id === toolCall.id)
      if (existingIndex >= 0) {
        currentCalls[existingIndex] = toolCall
      } else {
        currentCalls.push(toolCall)
      }
      nextMap[messageId] = currentCalls.sort((a, b) => toTimeValue(a.createdAt) - toTimeValue(b.createdAt))
    })
    toolCallMap.value = nextMap
  }

  const resetStreamState = () => {
    abortStreamingIfNeeded()
    for (const id of parked.keys()) releaseSessionDrafts(id)
    savedDrafts.value.splice(0).forEach(releaseDraft)
    draftMessage.value = ''
    clearAttachments()
    liveAnnouncement.value = ''
    pendingTurn.value = null
    toolCallMap.value = {}
    memoryMap.value = {}
  }

  const stopStreaming = () => {
    stopTypewriterQueues()
    streamAbortController?.abort()
  }

  /** 在切换会话、新建会话等操作前中止正在进行的回复，避免旧回复写入新界面。 */
  const abortStreamingIfNeeded = () => {
    if (sendingMessage.value) {
      streamRunSeq++
      stopStreaming()
      settleDraft(!pendingTurn.value?.actualUserId)
      if (pendingTurn.value && !pendingTurn.value.actualUserId) {
        clearPendingPreviewArtifacts(pendingTurn.value)
        removeMessagesById([pendingTurn.value.optimisticUserId])
      }
      finishInterruptedTurn('stopped')
      streamAbortController = null
      sendingMessage.value = false
    }
  }

  // 仅在详情真正切换后转移草稿。自动创建首个会话时，后续输入也属于该会话。
  const draftKey = computed(() => sessionDetail.value?.id ??
    (sendingMessage.value ? sendingHomeKey.value : options.homeDraftKey?.value ?? null))
  watch(draftKey, (id, previous) => {
    liveAnnouncement.value = ''
    if (typeof previous !== 'number' && typeof id === 'number' && sendingMessage.value) return
    if (draftMessage.value || attachments.value.length || savedDrafts.value.length) {
      parked.set(previous, { current: takeDraft(), saved: savedDrafts.value })
      savedDrafts.value = []
    }
    const group = parked.get(id)
    if (group) {
      parked.delete(id)
      savedDrafts.value = group.saved
      restoreDraft(group.current)
    }
  }, { flush: 'sync' })

  // 首页尚未关联会话的草稿，可在主动新建普通会话时取回。
  const recoverHomeDraft = () => {
    const group = parked.get(null)
    if (!group) return
    parked.delete(null)
    savedDrafts.value.push(...group.saved)
    if (group.current.text || group.current.files.length) restoreDraft(group.current)
  }

  // ---- 乐观消息辅助 ----

  const updateSessionMessages = (updater: (messages: AssistantMessage[]) => AssistantMessage[]) => {
    if (!sessionDetail.value) {
      return
    }
    sessionDetail.value = {
      ...sessionDetail.value,
      messages: updater(sessionDetail.value.messages)
    }
  }

  const replaceMessage = (fromId: number, nextMessage: AssistantMessage) => {
    let replaced = false
    updateSessionMessages((messages) => {
      const nextMessages = messages.map((message) => {
        if (message.id !== fromId) {
          return message
        }
        replaced = true
        return {
          ...message,
          ...nextMessage
        }
      })
      return replaced ? nextMessages : [...nextMessages, nextMessage]
    })
  }

  const updateMessage = (messageId: number, updater: (message: AssistantMessage) => AssistantMessage) => {
    // 正在流式更新的消息通常位于末尾，逐字输出时只更新其响应式对象。
    const messages = sessionDetail.value?.messages
    if (!messages) return
    for (let index = messages.length - 1; index >= 0; index--) {
      const message = messages[index]
      if (message.id !== messageId) continue
      Object.assign(message, updater(message))
      return
    }
  }

  const removeMessagesById = (messageIds: number[]) => {
    const removableIds = new Set(messageIds)
    updateSessionMessages((messages) => messages.filter((message) => !removableIds.has(message.id)))
  }

  const clearPendingPreviewArtifacts = (state: PendingTurnState | null) => {
    if (!state) {
      return
    }
    const nextToolCallMap = { ...toolCallMap.value }
    delete nextToolCallMap[state.assistantMessageId]
    toolCallMap.value = nextToolCallMap

    const nextMemoryMap = { ...memoryMap.value }
    delete nextMemoryMap[state.assistantMessageId]
    memoryMap.value = nextMemoryMap
  }

  const buildOptimisticMessage = (id: number, role: 'USER' | 'ASSISTANT', contentText: string): AssistantMessage => ({
    id,
    role,
    messageType: 'TEXT',
    contentText,
    createdAt: buildLocalDateTime()
  })

  const decoratePreviewToolCalls = (toolCalls: AssistantToolCall[], seed: number) =>
    toolCalls.map((toolCall, index) => {
      const rawId = Number((toolCall as Partial<AssistantToolCall>).id || 0)
      return {
        ...toolCall,
        id: rawId > 0 ? rawId : -(Math.abs(seed) * 1000 + index + 1)
      }
    })

  // ---- 流式事件 ----

  const applyStreamSessionEvent = (event: Extract<AssistantStreamEvent, { type: 'session' }>) => {
    const currentPendingTurn = pendingTurn.value
    if (!currentPendingTurn || !sessionDetail.value || sessionDetail.value.id !== event.sessionId) {
      return
    }

    sessionDetail.value = {
      ...sessionDetail.value,
      ...('currentContextType' in event
        ? {
            currentContextType: event.currentContextType,
            currentContextId: event.currentContextId,
            currentMaterialId: event.currentMaterialId,
            currentMaterialIds: event.currentMaterialIds
          }
        : {}),
      title: event.sessionTitle || sessionDetail.value.title
    }
    activeSessionId.value = event.sessionId

    if (event.userMessage) {
      // 首包和工具规划结束后都会携带本轮用户消息，第二次只更新已确认的记录。
      replaceMessage(currentPendingTurn.actualUserId ?? currentPendingTurn.optimisticUserId, event.userMessage)
      updateMessage(currentPendingTurn.assistantMessageId, message => ({
        ...message, replyToMessageId: event.userMessage!.id
      }))
      pendingTurn.value = {
        ...currentPendingTurn,
        actualUserId: event.userMessage.id
      }
    }
  }

  const applyStreamTraceEvent = (tracePayload: AssistantStreamTracePayload) => {
    const currentPendingTurn = pendingTurn.value
    if (!currentPendingTurn) {
      return
    }

    updateMessage(currentPendingTurn.assistantMessageId, (message) => ({
      ...message,
      modelName: tracePayload.modelName || message.modelName,
      reasoningJson: tracePayload.reasoningJson || message.reasoningJson,
      toolPlanJson: tracePayload.toolPlanJson || message.toolPlanJson
    }))

    if (tracePayload.usedMemories?.length) {
      memoryMap.value = {
        ...memoryMap.value,
        [currentPendingTurn.assistantMessageId]: tracePayload.usedMemories
      }
    }

    if (tracePayload.toolCalls?.length) {
      const messageId = currentPendingTurn.assistantMessageId
      toolCallMap.value = {
        ...toolCallMap.value,
        [messageId]: decoratePreviewToolCalls(tracePayload.toolCalls, currentPendingTurn.assistantMessageId)
      }
    }
  }

  const applyStreamToolStepEvent = (event: Extract<AssistantStreamEvent, { type: 'tool_step' }>) => {
    const currentPendingTurn = pendingTurn.value
    if (!currentPendingTurn || !event.stepId) {
      return
    }
    const nextStep: AssistantToolStep = {
      stepId: event.stepId,
      toolName: event.toolName,
      label: event.label,
      status: event.status,
      detail: event.detail,
      round: event.round
    }
    updateMessage(currentPendingTurn.assistantMessageId, (message) => {
      const currentSteps = message.toolSteps ? [...message.toolSteps] : []
      const existingIndex = currentSteps.findIndex((item) => item.stepId === nextStep.stepId)
      if (existingIndex >= 0) {
        currentSteps[existingIndex] = { ...currentSteps[existingIndex], ...nextStep }
      } else {
        currentSteps.push(nextStep)
      }
      return {
        ...message,
        toolSteps: currentSteps
      }
    })
    void nextTick(() => options.requestScroll())
  }

  const finalizeToolSteps = (steps: AssistantToolStep[] | undefined, fallbackStatus: 'SUCCESS' | 'SKIPPED') => {
    if (!steps?.length) return undefined
    return steps.map((step) =>
      step.status === 'RUNNING'
        ? {
            ...step,
            status: fallbackStatus,
            detail: fallbackStatus === 'SKIPPED' ? '已中断' : step.detail
          }
        : step
    )
  }

  const appendAssistantDelta = (delta: string) => {
    const currentPendingTurn = pendingTurn.value
    if (!currentPendingTurn || !delta) {
      return
    }
    updateMessage(currentPendingTurn.assistantMessageId, (message) => ({
      ...message,
      isThinking: false,
      contentText: `${message.contentText || ''}${delta}`
    }))
    void nextTick(() => options.requestScroll())
  }

  const appendThinkingDelta = (delta: string) => {
    const currentPendingTurn = pendingTurn.value
    if (!currentPendingTurn || !delta) {
      return
    }
    updateMessage(currentPendingTurn.assistantMessageId, (message) => ({
      ...message,
      isThinking: thinkingStartedAt > 0,
      thinkingText: `${message.thinkingText || ''}${delta}`
    }))
    void nextTick(() => options.requestScroll())
  }

  const startThinkingClockIfNeeded = () => {
    if (thinkingStartedAt > 0) return
    thinkingStartedAt = Date.now()
    window.clearInterval(thinkingElapsedTimer)
    thinkingElapsedTimer = window.setInterval(() => {
      const currentPendingTurn = pendingTurn.value
      if (!currentPendingTurn || !thinkingStartedAt) return
      const elapsed = Date.now() - thinkingStartedAt
      updateMessage(currentPendingTurn.assistantMessageId, (message) =>
        message.isThinking ? { ...message, thinkingDurationMs: elapsed } : message
      )
    }, 300)
  }

  const finishThinkingClock = () => {
    if (!thinkingStartedAt) return
    const elapsed = Math.max(0, Date.now() - thinkingStartedAt)
    window.clearInterval(thinkingElapsedTimer)
    thinkingElapsedTimer = undefined
    thinkingStartedAt = 0
    const currentPendingTurn = pendingTurn.value
    if (currentPendingTurn) {
      updateMessage(currentPendingTurn.assistantMessageId, (message) => ({
        ...message,
        isThinking: false,
        thinkingDurationMs: elapsed
      }))
    }
  }

  const renderAssistantError = (message: string) => {
    const currentPendingTurn = pendingTurn.value
    if (!currentPendingTurn) {
      return
    }
    const errorText = `这次调用失败了：${message || '助手流式生成失败'}`
    updateMessage(currentPendingTurn.assistantMessageId, (assistantMessage) => ({
      ...assistantMessage,
      messageType: 'ERROR',
      isThinking: false,
      toolSteps: finalizeToolSteps(assistantMessage.toolSteps, 'SKIPPED'),
      contentText: errorText
    }))
    void nextTick(() => options.requestScroll())
  }

  const applyReply = (
    reply: AssistantChatReply,
    collectedToolSteps?: AssistantToolStep[],
    fallbackDurationMs?: number
  ) => {
    const finalizedSteps = finalizeToolSteps(collectedToolSteps, 'SUCCESS')
    const assistantMessage: AssistantMessage = {
      ...reply.assistantMessage,
      ...(finalizedSteps?.length ? { toolSteps: finalizedSteps } : {}),
      ...(fallbackDurationMs !== undefined ? { totalDurationMs: fallbackDurationMs } : {})
    }
    if (sessionDetail.value?.id !== reply.sessionId) return
    sessionDetail.value = {
      ...sessionDetail.value,
      title: reply.sessionTitle || sessionDetail.value.title,
      messages: mergeUniqueById(sessionDetail.value.messages, [reply.userMessage, assistantMessage]),
      recentToolCalls: mergeUniqueById(sessionDetail.value.recentToolCalls, reply.toolCalls || []),
      lastMessageAt: assistantMessage.createdAt || sessionDetail.value.lastMessageAt
    }

    ingestToolCalls(reply.toolCalls || [])

    if (assistantMessage?.id && reply.usedMemories?.length) {
      memoryMap.value = {
        ...memoryMap.value,
        [assistantMessage.id]: reply.usedMemories
      }
    }
    void nextTick(() => options.requestScroll())
  }

  /**
   * 已确认的问题在首字前停止也需要重试入口。尚未确认时，恢复草稿并撤销整轮预览。
   */
  const finishInterruptedTurn = (status: 'stopped' | 'timeout') => {
    const currentPendingTurn = pendingTurn.value
    pendingTurn.value = null
    liveAnnouncement.value = status === 'timeout' ? '助手长时间没有响应，已停止等待' : '已停止生成'
    if (!currentPendingTurn) {
      return
    }
    if (!currentPendingTurn.actualUserId) {
      clearPendingPreviewArtifacts(currentPendingTurn)
      removeMessagesById([currentPendingTurn.assistantMessageId])
      return
    }
    updateMessage(currentPendingTurn.assistantMessageId, (message) => ({
      ...message,
      replyToMessageId: currentPendingTurn.actualUserId,
      isThinking: false,
      toolSteps: finalizeToolSteps(message.toolSteps, 'SKIPPED'),
      localStatus: status
    }))
  }

  const canSendAttachments = () => {
    if (hasPendingAttachments.value) {
      ElMessage.warning('附件正在上传解析中，请稍候片刻再发送')
      return false
    }
    if (readyAttachments.value.length !== attachments.value.length) {
      ElMessage.warning('请先重试或移除失败的附件，再发送消息')
      return false
    }
    return true
  }

  const sendTurn = async (explicit?: AssistantMessageSendPayload) => {
    if (sendingMessage.value || switching() || (!explicit && !canSendAttachments())) return
    if ((sessionDetail.value?.id ?? null) !== activeSessionId.value) return
    const readyList = explicit ? [] : readyAttachments.value
    const rawDraft = (explicit?.contentText ?? draftMessage.value).trim()
    if (!rawDraft && !readyList.length) {
      ElMessage.warning('先输入你的问题或上传附件再发送')
      return
    }
    const attachmentNames = readyList.map((item) => `《${item.name}》`).join('、')
    const contentText = rawDraft || '请帮我解读并梳理本次上传附件的核心内容。'
    const materialIds = [...new Set(readyList.map((file) => file.materialId as number))]
    if (!explicit) inFlightDraft = takeDraft()
    let shouldRestoreDraft = true
    sendingHomeKey.value = options.homeDraftKey?.value ?? null
    sendingMessage.value = true
    let detail = sessionDetail.value
    const controller = new AbortController()
    streamAbortController = controller
    const runId = ++streamRunSeq
    const turnStartedAt = Date.now()
    const isCurrentRun = () => runId === streamRunSeq &&
      (!detail || (sessionDetail.value?.id === detail.id && activeSessionId.value === detail.id))

    try {
      const creating = !detail?.id
      const readerResourceId = creating && !materialIds.length && options.shouldBindCurrentPage()
        ? options.resolveMessageContext?.()?.resourceId
        : undefined
      if (!detail?.id) {
        detail = await options.createSession(!materialIds.length && options.shouldBindCurrentPage(), true, true)
        if (runId !== streamRunSeq) return
        if (detail && !sessionDetail.value && activeSessionId.value === null) {
          activeSessionId.value = detail.id
          sessionDetail.value = detail
        }
      }
      if (!isCurrentRun()) return
      controller.signal.throwIfAborted()
      if (!detail?.id) {
        throw new Error('创建会话失败')
      }
      if (readerResourceId && detail.currentMaterialId && readerResourceId === activeReaderContext.value?.resourceId) {
        patchActiveReaderMaterialId(readerResourceId, detail.currentMaterialId)
      }
      const sourceId = explicit?.regenerateFromMessageId
      const optimisticUserId = --nextLocalId
      const sessionId = detail.id
      const assistantMessageId = --nextLocalId
      pendingTurn.value = {
        sessionId,
        optimisticUserId,
        actualUserId: sourceId,
        assistantMessageId
      }

      const optimisticDisplay = readyList.length ? `[附件：${attachmentNames}]\n${contentText}` : contentText
      sessionDetail.value = {
        ...detail,
        messages: [
          ...detail.messages,
          ...(sourceId ? [] : [buildOptimisticMessage(optimisticUserId, 'USER', optimisticDisplay)]),
          { ...buildOptimisticMessage(assistantMessageId, 'ASSISTANT', ''), replyToMessageId: sourceId ?? optimisticUserId }
        ],
        lastMessageAt: buildLocalDateTime()
      }

      liveAnnouncement.value = ''
      if (!sourceId) void nextTick(() => options.requestScroll(true))

      let streamErrorMessage = ''
      let finalReply: AssistantChatReply | null = null
      let missingReplyText = false
      let contentArrived = false

      stopTypewriterQueues()
      activeThinkingQueue = createTypewriterQueue({
        frameIntervalMs: 18,
        onEmit: (chunk) => {
          if (isCurrentRun()) appendThinkingDelta(chunk)
        }
      })
      activeContentQueue = createTypewriterQueue({
        frameIntervalMs: 20,
        onEmit: (chunk) => {
          if (isCurrentRun()) appendAssistantDelta(chunk)
        }
      })

      let context: Partial<AssistantMessageSendPayload> | null | undefined
      if (explicit) {
        context = explicit
      } else if (materialIds.length > 1) {
        context = { materialIds, contextType: 'MATERIALS' }
      } else if (materialIds.length === 1) {
        context = { materialIds, materialId: materialIds[0], contextType: 'MATERIAL', contextId: materialIds[0] }
      } else if (!creating && detail.currentContextType !== 'MATERIALS') {
        // 首次发送时已在创建请求中绑定教材，不能再用等待期间切到的另一本书覆盖它。
        context = options.resolveMessageContext?.()
      }

      await streamAssistantMessageApi({
        sessionId,
        data: {
          contentText,
          ...context,
          deepThinking: deepThinking.value,
          thinkingEffort: deepThinking.value ? thinkingEffort.value : undefined,
          webSearch: webSearch.value
        },
        signal: controller.signal,
        onEvent: (event) => {
          if (!isCurrentRun() || controller.signal.aborted || finalReply || streamErrorMessage) return
          if (!matchesPendingTurn(event, sessionId, pendingTurn.value?.actualUserId, Boolean(sourceId))) {
            streamErrorMessage = '回复与当前会话不匹配，请刷新后重试'
            return
          }
          switch (event.type) {
            case 'session':
              applyStreamSessionEvent(event)
              if (context?.resourceId && event.currentMaterialId && context.resourceId === activeReaderContext.value?.resourceId) {
                patchActiveReaderMaterialId(context.resourceId, event.currentMaterialId)
              }
              break
            case 'tool_step':
              applyStreamToolStepEvent(event)
              break
            case 'trace':
              applyStreamTraceEvent(event)
              break
            case 'reasoning_delta':
              if (!event.delta || event.source !== 'PROVIDER') break
              startThinkingClockIfNeeded()
              activeThinkingQueue?.push(event.delta)
              break
            case 'delta':
              if (!contentArrived) {
                contentArrived = true
                activeThinkingQueue?.flushImmediate()
                finishThinkingClock()
              }
              activeContentQueue?.push(event.delta)
              break
            case 'done': {
              activeThinkingQueue?.flushImmediate()
              finishThinkingClock()
              // 消息对已经确认落库。正文缺失时保留原问题，重试沿用原问题 ID，避免重复发送。
              const answer = event.reply.assistantMessage
              missingReplyText = typeof answer.contentText !== 'string' || !answer.contentText.trim()
              finalReply = missingReplyText
                ? { ...event.reply, assistantMessage: { ...answer, messageType: 'ERROR', contentText: EMPTY_REPLY_NOTICE } }
                : event.reply
              shouldRestoreDraft = !missingReplyText && answer.messageType === 'ERROR'
              settleDraft(shouldRestoreDraft)
              break
            }
            case 'error':
              stopTypewriterQueues()
              streamErrorMessage = event.message || '助手流式生成失败'
              break
          }
        }
      })

      if (!isCurrentRun()) {
        return
      }
      if (!finalReply) controller.signal.throwIfAborted()
      if (streamErrorMessage) throw new Error(streamErrorMessage)
      if (!finalReply) {
        throw new Error('助手没有返回完整结果')
      }

      // 等打字机队列把最后残余文字平滑输出完再落定正式消息，避免结尾突然跳出整段。
      if (activeThinkingQueue) {
        await activeThinkingQueue.drain()
      }
      if (!isCurrentRun()) {
        return
      }
      finishThinkingClock()
      if (activeContentQueue) {
        await activeContentQueue.drain()
      }
      if (!isCurrentRun()) {
        return
      }
      stopTypewriterQueues()

      const completedPendingTurn = pendingTurn.value
      const collectedToolSteps = completedPendingTurn
        ? sessionDetail.value?.messages.find((message) => message.id === completedPendingTurn.assistantMessageId)
            ?.toolSteps
        : undefined
      clearPendingPreviewArtifacts(completedPendingTurn)
      removeMessagesById(
        [completedPendingTurn?.optimisticUserId, completedPendingTurn?.assistantMessageId].filter(
          (value): value is number => Number.isFinite(value)
        )
      )
      pendingTurn.value = null
      const resolvedReply: AssistantChatReply = finalReply
      const fallbackDurationMs =
        extractMessageTotalDurationMs(resolvedReply.assistantMessage) === undefined
          ? Math.max(0, Date.now() - turnStartedAt)
          : undefined
      applyReply(resolvedReply, collectedToolSteps, fallbackDurationMs)
      liveAnnouncement.value = missingReplyText
        ? EMPTY_REPLY_NOTICE
        : shouldRestoreDraft ? '本次回复失败，已保留草稿' : `${ASSISTANT_NAME}已回复完成`
      await options.loadSessionPage(false)
      if (!isCurrentRun()) {
        return
      }
      if (sessionDetail.value?.messages.some((message) => message.id < 0)) {
        // 之前被停止的回复只存在于本地，这里用服务端记录把它们换成正式消息。
        await options.loadSessionDetail(sessionDetail.value.id, true)
      }
    } catch (error) {
      if (!isCurrentRun()) {
        return
      }
      stopTypewriterQueues()
      if (!shouldRestoreDraft) {
        ElMessage.warning('回复已收到，会话同步失败，请稍后刷新')
        return
      }
      const errorName = error instanceof Error ? error.name : ''
      if (controller.signal.aborted || errorName === 'AbortError' || errorName === 'TimeoutError') {
        if (!pendingTurn.value?.actualUserId && pendingTurn.value) {
          removeMessagesById([pendingTurn.value.optimisticUserId])
        }
        if (errorName !== 'TimeoutError' && pendingTurn.value?.actualUserId) shouldRestoreDraft = false
        finishInterruptedTurn(errorName === 'TimeoutError' ? 'timeout' : 'stopped')
        if (errorName === 'TimeoutError') {
          ElMessage.warning('助手长时间没有响应，已停止等待')
        }
        return
      }

      const message = getErrorMessage(error, '发送消息失败')
      const currentPendingTurn = pendingTurn.value
      if (currentPendingTurn) {
        clearPendingPreviewArtifacts(currentPendingTurn)
        if (currentPendingTurn.actualUserId) {
          renderAssistantError(message)
        } else {
          removeMessagesById([currentPendingTurn.optimisticUserId, currentPendingTurn.assistantMessageId])
        }
      }
      ElMessage.error(message)
    } finally {
      if (runId === streamRunSeq) {
        settleDraft(isCurrentRun() && shouldRestoreDraft)
        pendingTurn.value = null
        if (streamAbortController === controller) {
          streamAbortController = null
        }
        sendingMessage.value = false
      }
    }
  }

  const sendMessage = () => sendTurn()
  const sendClarification = (answer: string) => sendTurn({ contentText: answer.trim() })

  // 只使用原用户消息的快照。当前输入及其附件、阅读器上下文都不能参与重发。
  const regenerateMessage = async (parent: AssistantMessage) => {
    if (switching() || sendingMessage.value || !isUserMessage(parent.role)) return
    const detail = sessionDetail.value
    const original = detail?.messages.find(item => item.id === parent.id && isUserMessage(item.role))
    if (!detail || !original) return
    const replay = original.replay
    if (!replay) {
      ElMessage.warning('这条旧消息没有保存原始关联信息，请复制原问题并按需重新选择资料')
      return
    }
    if (['GENERAL', 'MATERIALS', 'MATERIAL', 'PRACTICE_SESSION', 'QUESTION_SET'].includes(replay.contextType)) {
      return sendTurn({ ...replay, regenerateFromMessageId: original.id })
    }
    ElMessage.warning('无法恢复原问题的关联信息，请重新提问')
  }

  /**
   * 流式生成中实时插话（Steer）：立即中止旧流、保留已输出内容，并用新要求发起新一轮回复。
   */
  const steerMessage = async (overrideText?: string) => {
    if (switching() || !canSendAttachments() || (sendingMessage.value && !pendingTurn.value)) return
    const nextText = (overrideText ?? draftMessage.value).trim()
    if (!nextText && !readyAttachments.value.length) {
      return
    }
    if (!sendingMessage.value) {
      if (overrideText !== undefined) {
        draftMessage.value = nextText
      }
      await sendMessage()
      return
    }

    draftMessage.value = nextText
    // 插话前尚未收到确认的旧问题归入可恢复草稿，不能占用本轮输入。
    abortStreamingIfNeeded()
    await sendMessage()
  }

  onBeforeUnmount(() => {
    resetStreamState()
  })

  return {
    draftMessage,
    savedDrafts,
    swapSavedDraft,
    discardSavedDraft,
    draftCount,
    deepThinking,
    thinkingEffort,
    webSearch,
    attachments,
    hasPendingAttachments,
    addAttachmentFiles,
    removeAttachment,
    retryAttachment,
    clearAttachments,
    sendingMessage,
    pendingTurn,
    liveAnnouncement,
    toolCallMap,
    memoryMap,
    streamingMessageId,
    relatedToolCallMap,
    getRelatedToolCalls,
    getMemories,
    ingestToolCalls,
    resetStreamState,
    releaseSessionDrafts,
    recoverHomeDraft,
    regenerateMessage,
    sendClarification,
    sendMessage,
    steerMessage,
    stopStreaming,
    abortStreamingIfNeeded
  }
}
