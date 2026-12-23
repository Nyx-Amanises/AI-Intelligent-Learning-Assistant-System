import { computed, nextTick, onBeforeUnmount, ref, type Ref } from 'vue'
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
import { useAssistantAttachments } from '@/composables/useAssistantAttachments'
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
  sessionPage: { current: number }
  loadSessionPage: (selectFallback: boolean) => Promise<void>
  loadSessionDetail: (sessionId: number) => Promise<void>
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

/** 发送消息与流式回复：乐观消息、增量渲染、停止 / 超时收尾、工具调用与记忆轨迹。 */
export const useAssistantStream = (options: AssistantStreamOptions) => {
  const { sessionDetail, activeSessionId, sessionPage } = options

  const draftMessage = ref('')
  const draftCount = computed(() => draftMessage.value.length)
  const { deepThinkingEnabled: deepThinking, thinkingEffort } = useAssistantLauncherPrefs()
  const {
    attachments,
    hasPendingAttachments,
    readyAttachments,
    addFiles: addAttachmentFiles,
    removeAttachment,
    clearAttachments
  } = useAssistantAttachments()
  // 联网搜索永久自动按需检测（后端 AssistantWebSearchService.planQuery 自动判断是否需要检索网页）
  const webSearch = ref(true)
  const sendingMessage = ref(false)
  const pendingTurn = ref<PendingTurnState | null>(null)
  const toolCallMap = ref<Record<number, AssistantToolCall[]>>({})
  const memoryMap = ref<Record<number, AssistantRelevantMemory[]>>({})
  /** 供读屏软件播报的整轮结果（避免逐字播报流式内容）。 */
  const liveAnnouncement = ref('')
  let streamAbortController: AbortController | null = null
  let streamRunSeq = 0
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
   * 助手消息 id -> 该轮对应的工具调用，旧消息回退到前面最近一条用户消息。
   * 在消息列表或工具调用映射变化时只计算一次，模板里不再逐条回溯扫描。
   */
  const relatedToolCallMap = computed(() => {
    const map = new Map<number, AssistantToolCall[]>()
    const messages = sessionDetail.value?.messages || []
    let lastUserMessageId: number | undefined
    for (const message of messages) {
      if (isUserMessage(message.role)) {
        lastUserMessageId = message.id
        continue
      }
      if (message.messageType === 'ACTION_RESULT') continue
      const parentId = message.replyToMessageId || lastUserMessageId
      const toolCalls = parentId ? toolCallMap.value[parentId] : undefined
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
    draftMessage.value = ''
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
      stopStreaming()
    }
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
    updateSessionMessages((messages) =>
      messages.map((message) => (message.id === messageId ? updater(message) : message))
    )
  }

  const removeMessagesById = (messageIds: number[]) => {
    const removableIds = new Set(messageIds)
    updateSessionMessages((messages) => messages.filter((message) => !removableIds.has(message.id)))
  }

  const moveToolCallPreview = (fromMessageId: number, toMessageId: number) => {
    if (fromMessageId === toMessageId) {
      return
    }
    const previewToolCalls = toolCallMap.value[fromMessageId]
    if (!previewToolCalls?.length) {
      return
    }
    const nextMap = { ...toolCallMap.value }
    nextMap[toMessageId] = previewToolCalls
    delete nextMap[fromMessageId]
    toolCallMap.value = nextMap
  }

  const clearPendingPreviewArtifacts = (state: PendingTurnState | null) => {
    if (!state) {
      return
    }
    const nextToolCallMap = { ...toolCallMap.value }
    delete nextToolCallMap[state.optimisticUserId]
    if (state.actualUserId) {
      delete nextToolCallMap[state.actualUserId]
    }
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
      title: event.sessionTitle || sessionDetail.value.title
    }
    activeSessionId.value = event.sessionId

    if (event.userMessage) {
      replaceMessage(currentPendingTurn.optimisticUserId, event.userMessage)
      moveToolCallPreview(currentPendingTurn.optimisticUserId, event.userMessage.id)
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
      const messageId = currentPendingTurn.actualUserId || currentPendingTurn.optimisticUserId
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
    if (!sessionDetail.value || sessionDetail.value.id !== reply.sessionId) {
      sessionDetail.value = {
        id: reply.sessionId,
        title: reply.sessionTitle || '新对话',
        messages: [reply.userMessage, assistantMessage],
        recentToolCalls: reply.toolCalls || []
      } as AssistantSessionDetail
    } else {
      sessionDetail.value = {
        ...sessionDetail.value,
        title: reply.sessionTitle || sessionDetail.value.title,
        messages: mergeUniqueById(sessionDetail.value.messages, [reply.userMessage, assistantMessage]),
        recentToolCalls: mergeUniqueById(sessionDetail.value.recentToolCalls, reply.toolCalls || []),
        lastMessageAt: assistantMessage.createdAt || sessionDetail.value.lastMessageAt
      }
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
   * 停止或超时后收尾：保留已经生成的部分并标注状态；一个字都没生成时直接移除空气泡。
   */
  const finishInterruptedTurn = (status: 'stopped' | 'timeout') => {
    const currentPendingTurn = pendingTurn.value
    pendingTurn.value = null
    liveAnnouncement.value = status === 'timeout' ? '助手长时间没有响应，已停止等待' : '已停止生成'
    if (!currentPendingTurn) {
      return
    }
    const assistantMessage = sessionDetail.value?.messages.find(
      (message) => message.id === currentPendingTurn.assistantMessageId
    )
    if (!assistantMessage?.contentText) {
      removeMessagesById([currentPendingTurn.assistantMessageId])
      return
    }
    updateMessage(currentPendingTurn.assistantMessageId, (message) => ({
      ...message,
      toolSteps: finalizeToolSteps(message.toolSteps, 'SKIPPED'),
      localStatus: status
    }))
  }

  const sendMessage = async () => {
    if (hasPendingAttachments.value) {
      ElMessage.warning('附件正在上传解析中，请稍候片刻再发送')
      return
    }
    const readyList = readyAttachments.value
    const rawDraft = draftMessage.value.trim()
    if (!rawDraft && !readyList.length) {
      ElMessage.warning('先输入你的问题或上传附件再发送')
      return
    }
    if (sendingMessage.value) {
      return
    }
    const attachmentNames = readyList.map((item) => `《${item.name}》`).join('、')
    const contentText = rawDraft || `请帮我解读并梳理上传的附件 ${attachmentNames} 的核心内容。`
    const primaryMaterialId = readyList[0]?.materialId

    const previousDraft = draftMessage.value
    let shouldRestoreDraft = true
    let detail = sessionDetail.value
    let controller: AbortController | null = null
    const runId = ++streamRunSeq
    const turnStartedAt = Date.now()
    const isCurrentRun = () => runId === streamRunSeq

    try {
      if (!detail?.id) {
        detail = await options.createSession(options.shouldBindCurrentPage(), true, true)
      }

      if (!detail?.id) {
        throw new Error('创建会话失败')
      }
      if (detail.currentMaterialId && activeReaderContext.value?.resourceId) {
        patchActiveReaderMaterialId(activeReaderContext.value.resourceId, detail.currentMaterialId)
      }
      if (!isCurrentRun()) {
        return
      }

      sendingMessage.value = true
      const optimisticUserId = -Date.now()
      const assistantMessageId = optimisticUserId - 1
      pendingTurn.value = {
        sessionId: detail.id,
        optimisticUserId,
        assistantMessageId
      }
      shouldRestoreDraft = false

      const optimisticDisplay = readyList.length && rawDraft ? `[附件：${attachmentNames}]\n${rawDraft}` : contentText
      sessionDetail.value = {
        ...detail,
        messages: [
          ...detail.messages,
          buildOptimisticMessage(optimisticUserId, 'USER', optimisticDisplay),
          buildOptimisticMessage(assistantMessageId, 'ASSISTANT', '')
        ],
        lastMessageAt: buildLocalDateTime()
      }

      draftMessage.value = ''
      clearAttachments()
      liveAnnouncement.value = ''
      void nextTick(() => options.requestScroll(true))
      streamAbortController?.abort()
      controller = new AbortController()
      streamAbortController = controller

      let streamErrorMessage = ''
      let finalReply: AssistantChatReply | null = null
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

      const fallbackContext = primaryMaterialId ? null : options.resolveMessageContext?.() || null

      await streamAssistantMessageApi({
        sessionId: detail.id,
        data: {
          contentText,
          materialId: primaryMaterialId ?? fallbackContext?.materialId,
          resourceId: primaryMaterialId ? undefined : fallbackContext?.resourceId,
          contextType: primaryMaterialId ? 'MATERIAL' : fallbackContext?.contextType,
          contextId: primaryMaterialId ?? fallbackContext?.contextId,
          deepThinking: deepThinking.value,
          thinkingEffort: deepThinking.value ? thinkingEffort.value : undefined,
          webSearch: webSearch.value
        },
        signal: controller.signal,
        onEvent: (event) => {
          if (!isCurrentRun()) return
          switch (event.type) {
            case 'session':
              applyStreamSessionEvent(event)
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
            case 'done':
              activeThinkingQueue?.flushImmediate()
              finishThinkingClock()
              finalReply = event.reply
              break
            case 'error':
              stopTypewriterQueues()
              streamErrorMessage = event.message || '助手流式生成失败'
              renderAssistantError(streamErrorMessage)
              break
          }
        }
      })

      if (!isCurrentRun()) {
        return
      }
      if (streamErrorMessage) {
        pendingTurn.value = null
        await options.loadSessionPage(false)
        return
      }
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

      if (controller.signal.aborted) {
        return
      }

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
      liveAnnouncement.value = `${ASSISTANT_NAME}已回复完成`
      sessionPage.current = 1
      await options.loadSessionPage(false)
      if (!isCurrentRun()) {
        return
      }
      if (sessionDetail.value?.messages.some((message) => message.id < 0)) {
        // 之前被停止的回复只存在于本地，这里用服务端记录把它们换成正式消息。
        await options.loadSessionDetail(sessionDetail.value.id)
      }
    } catch (error) {
      if (!isCurrentRun()) {
        return
      }
      stopTypewriterQueues()
      const errorName = error instanceof Error ? error.name : ''
      if (errorName === 'AbortError' || errorName === 'TimeoutError') {
        finishInterruptedTurn(errorName === 'TimeoutError' ? 'timeout' : 'stopped')
        if (errorName === 'TimeoutError') {
          ElMessage.warning('助手长时间没有响应，已停止等待')
        }
        return
      }

      if (shouldRestoreDraft) {
        draftMessage.value = previousDraft
      }

      const currentPendingTurn = pendingTurn.value
      if (currentPendingTurn) {
        clearPendingPreviewArtifacts(currentPendingTurn)
        removeMessagesById([currentPendingTurn.assistantMessageId])
        if (!currentPendingTurn.actualUserId) {
          removeMessagesById([currentPendingTurn.optimisticUserId])
        }
      }

      if (detail?.id) {
        try {
          await options.loadSessionDetail(detail.id)
        } catch {
          // 忽略详情同步失败，保留当前界面并直接提示错误。
        }
      }

      ElMessage.error(getErrorMessage(error, '发送消息失败'))
    } finally {
      if (isCurrentRun()) {
        pendingTurn.value = null
        if (streamAbortController === controller) {
          streamAbortController = null
        }
        sendingMessage.value = false
      }
    }
  }

  /**
   * 流式生成中实时插话（Steer）：立即中止旧流、保留已输出内容，并用新要求发起新一轮回复。
   */
  const steerMessage = async (overrideText?: string) => {
    if (hasPendingAttachments.value) {
      ElMessage.warning('附件正在上传解析中，请稍候片刻再发送')
      return
    }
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

    // 递增 runSeq，确保旧流异步进入 catch/finally 时不会覆盖新流状态。
    streamRunSeq++
    stopTypewriterQueues()
    const prevController = streamAbortController
    streamAbortController = null
    finishInterruptedTurn('stopped')
    sendingMessage.value = false
    prevController?.abort()

    draftMessage.value = nextText
    await sendMessage()
  }

  onBeforeUnmount(() => {
    streamRunSeq++
    stopTypewriterQueues()
    streamAbortController?.abort()
    pendingTurn.value = null
  })

  return {
    draftMessage,
    draftCount,
    deepThinking,
    thinkingEffort,
    webSearch,
    attachments,
    hasPendingAttachments,
    addAttachmentFiles,
    removeAttachment,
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
    sendMessage,
    steerMessage,
    stopStreaming,
    abortStreamingIfNeeded
  }
}
