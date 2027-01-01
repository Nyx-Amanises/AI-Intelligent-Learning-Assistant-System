import { computed, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  type AssistantSessionCreatePayload,
  type AssistantSessionDetail,
  type AssistantSessionPageItem,
  type AssistantSessionPagePayload,
  type ReaderSessionQuery,
  createAssistantSessionApi,
  deleteAssistantSessionApi,
  getAssistantSessionDetailApi,
  getAssistantSessionPageApi,
  getLatestReaderSessionApi,
  renameAssistantSessionApi,
  updateAssistantSessionPinnedApi
} from '@/api/modules/assistant'
import { getErrorMessage } from '@/utils/errorMessage'
import { useLatestRequest } from '@/composables/useLatestRequest'

export type AssistantSessionCommand = 'rename' | 'pin' | 'unpin' | 'delete'

export interface AssistantSessionsOptions {
  /** 返回"按当前页面创建"时要使用的载荷；不可绑定时返回 null。 */
  resolveBoundPayload: () => AssistantSessionCreatePayload | null
  /** 切换 / 新建 / 删除会话前调用，用于中止正在进行的流式回复。 */
  beforeSwitch: () => void
  /** 判断某个会话是否正有回复在生成。 */
  isStreamingSession: (sessionId: number) => boolean
  /** 会话详情加载完成后的回调（用于把工具调用记录并入轨迹映射）。 */
  onDetailLoaded: (detail: AssistantSessionDetail) => void
  /** 选中 / 新建会话后的回调（移动端用于收起侧栏）。 */
  afterSelect: () => void
  /** 当前会话删除成功后清空其草稿与流式预览。 */
  onActiveDeleted?: () => void
  onDeleted?: (id: number) => void
}

export const normalizeSessionDetail = (detail: AssistantSessionDetail): AssistantSessionDetail => ({
  ...detail,
  messages: detail.messages || [],
  recentToolCalls: detail.recentToolCalls || []
})

export const mergeUniqueById = <T extends { id: number }>(current: T[], incoming: T[]) => {
  const merged = new Map<number, T>()
  for (const item of current) merged.set(item.id, item)
  for (const item of incoming) merged.set(item.id, item)
  return [...merged.values()]
}

/** 助手会话列表与当前会话详情的加载、创建、重命名、置顶、删除。 */
export const useAssistantSessions = (options: AssistantSessionsOptions) => {
  const sessionPage = reactive({
    current: 1,
    size: 30,
    total: 0,
    pages: 0,
    records: [] as AssistantSessionPageItem[]
  })
  const sessionPageLoading = ref(false)
  const hasMoreSessions = computed(() =>
    sessionPage.current < sessionPage.pages && sessionPage.records.length < sessionPage.total
  )
  const creatingBlank = ref(false)
  const deleting = ref(false)
  const selectionMode = ref(false)
  const selectedSessionIds = ref<number[]>([])
  const pendingDeleteIds = ref<number[]>([])
  const deleteError = ref('')
  const deleteConfirmationOpen = computed(() => pendingDeleteIds.value.length > 0)
  const deletedSessionIds = new Set<number>()
  const renamingSessionId = ref<number | null>(null)
  const pinningSessionId = ref<number | null>(null)
  const activeSessionId = ref<number | null>(null)
  const sessionDetail = ref<AssistantSessionDetail | null>(null)
  const sessionPageRequest = useLatestRequest()
  const refreshRequest = useLatestRequest()
  const sessionSwitching = ref(false)
  const loadingHistory = ref(false)
  const historyError = ref('')
  let navigationId = 0
  let accountVersion = 0
  // 列表前段来自已请求的页，尾部可能另有刷新时保留的当前会话和多选项。
  let fetchedCount = 0
  let readerRequest: AbortController | null = null

  const beginNavigation = (blank = false) => {
    readerRequest?.abort()
    readerRequest = null
    navigationId++
    loadingHistory.value = false
    historyError.value = ''
    sessionSwitching.value = true
    creatingBlank.value = blank
    return navigationId
  }
  const endNavigation = (id: number) => {
    if (id !== navigationId) return
    sessionSwitching.value = false
    creatingBlank.value = false
  }
  const cancelNavigation = () => {
    readerRequest?.abort()
    readerRequest = null
    loadingHistory.value = false
    historyError.value = ''
    endNavigation(++navigationId)
  }

  const sessionActionBusy = (sessionId: number) =>
    (deleting.value && pendingDeleteIds.value.includes(sessionId)) ||
    renamingSessionId.value === sessionId ||
    pinningSessionId.value === sessionId

  // 修改名称或置顶时返回的消息列表可能落后于正在生成的回复。
  const syncSessionDetail = (detail: AssistantSessionDetail, field: 'title' | 'pinned') => {
    const patch = { [field]: detail[field] }
    if (sessionDetail.value?.id === detail.id) Object.assign(sessionDetail.value, patch)
    const row = sessionPage.records.find(item => item.id === detail.id)
    if (row) Object.assign(row, patch)
  }

  const resetSessionState = () => {
    cancelNavigation()
    activeSessionId.value = null
    sessionDetail.value = null
  }

  const resetAccountSessions = () => {
    accountVersion++
    deleting.value = false
    deleteError.value = ''
    renamingSessionId.value = null
    pinningSessionId.value = null
    resetSessionState()
    sessionPageRequest.invalidate()
    sessionPageLoading.value = false
    fetchedCount = 0
    Object.assign(sessionPage, { current: 1, total: 0, pages: 0, records: [] })
    pendingDeleteIds.value = []
    selectedSessionIds.value = []
    deletedSessionIds.clear()
    selectionMode.value = false
  }

  const cancelReaderSession = () => {
    if (readerRequest) cancelNavigation()
  }

  /** 与手动切换和新建共用导航序号，晚到的续聊响应不能夺走用户的新选择。 */
  const resumeReaderSession = async (query: ReaderSessionQuery) => {
    if (deleting.value || (activeSessionId.value && options.isStreamingSession(activeSessionId.value))) return
    resetSessionState()
    const requestId = beginNavigation()
    readerRequest = new AbortController()
    try {
      const { data } = await getLatestReaderSessionApi(query, readerRequest.signal)
      const row = data.data
      if (requestId !== navigationId || !row || deleting.value || deletedSessionIds.has(row.id)) return
      if (row.currentContextType !== 'MATERIAL' || !row.currentMaterialId ||
        ('materialId' in query && row.currentMaterialId !== query.materialId)) return
      const detail = normalizeSessionDetail(row)
      activeSessionId.value = detail.id
      sessionDetail.value = detail
      options.onDetailLoaded(detail)
      return detail
    } catch (error) {
      if (requestId === navigationId) ElMessage.warning(getErrorMessage(error, '暂时无法恢复这本书的对话，请稍后重试'))
    } finally {
      if (requestId === navigationId) readerRequest = null
      endNavigation(requestId)
    }
  }

  const loadSessionDetail = async (sessionId: number, refreshLatest = false) => {
    if (deletedSessionIds.has(sessionId) || (deleting.value && pendingDeleteIds.value.includes(sessionId))) return
    if (refreshLatest && (sessionSwitching.value || sessionDetail.value?.id !== sessionId)) return
    // 停止生成后同步最后一页无需切换会话，也不应撤销用户正在进行的向前翻页。
    const requestId = refreshLatest ? navigationId : beginNavigation()
    const refreshId = refreshRequest.begin()
    const stale = () => requestId !== navigationId || !refreshRequest.isLatest(refreshId) || deletedSessionIds.has(sessionId)
    try {
      const res = await getAssistantSessionDetailApi(sessionId, 30)
      if (stale()) return
      const detail = normalizeSessionDetail(res.data.data as AssistantSessionDetail)
      if (detail.id !== sessionId) throw new Error('会话编号不匹配，请重新选择')
      if (refreshLatest) {
        const current = sessionDetail.value
        if (current?.id !== sessionId) return
        const first = detail.messages[0]?.id
        if (first && detail.hasMoreMessages) {
          const prefix = current.messages.filter(message => message.id > 0 && message.id < first)
          if (prefix.length) {
            detail.messages = [...prefix, ...detail.messages]
            detail.hasMoreMessages = current.hasMoreMessages
            detail.recentToolCalls = mergeUniqueById(current.recentToolCalls, detail.recentToolCalls)
          }
        }
        // 服务端在下一次写入流时才可能感知断连。同步期间保留尚无正式回复的问题及其部分内容。
        const unanswered = new Set<number>()
        for (const message of detail.messages) {
          if (message.role === 'USER') unanswered.add(message.id)
          else if (message.replyToMessageId) unanswered.delete(message.replyToMessageId)
        }
        for (const message of current.messages) {
          if (message.id < 0 && message.localStatus && message.replyToMessageId && unanswered.has(message.replyToMessageId)) {
            detail.messages.push(message)
          }
        }
      }
      activeSessionId.value = sessionId
      sessionDetail.value = detail
      options.onDetailLoaded(detail)
    } catch (error) {
      if (stale()) return
      ElMessage.error(getErrorMessage(error, '加载助手会话详情失败'))
    } finally {
      if (!refreshLatest) endNavigation(requestId)
    }
  }

  const loadEarlierMessages = async () => {
    const detail = sessionDetail.value
    if (!detail?.hasMoreMessages || loadingHistory.value || sessionSwitching.value || deleting.value) return
    const before = detail.messages.find(message => message.id > 0)?.id
    if (!before) return
    const navigation = navigationId
    loadingHistory.value = true
    historyError.value = ''
    try {
      const res = await getAssistantSessionDetailApi(detail.id, 30, before)
      const current = sessionDetail.value
      if (navigation !== navigationId || current?.id !== detail.id) return
      const earlier = normalizeSessionDetail(res.data.data as AssistantSessionDetail)
      if (earlier.id !== detail.id) throw new Error('会话编号不匹配，请重试')
      const messages = earlier.messages.filter(message => message.id > 0 && message.id < before)
      if (!messages.length && earlier.hasMoreMessages) throw new Error('历史消息未更新，请重试')
      const knownCalls = new Set(current.recentToolCalls.map(call => call.id))
      const olderCalls = earlier.recentToolCalls.filter(call => !knownCalls.has(call.id))
      // 翻页期间可能收到流式更新，保留当前标题、绑定、反馈及所有新消息。
      sessionDetail.value = {
        ...current,
        messages: mergeUniqueById(messages, current.messages),
        recentToolCalls: [...olderCalls, ...current.recentToolCalls],
        hasMoreMessages: messages.length > 0 && earlier.hasMoreMessages
      }
      options.onDetailLoaded({ ...earlier, recentToolCalls: olderCalls })
    } catch (error) {
      if (navigation === navigationId) historyError.value = getErrorMessage(error, '加载历史消息失败')
    } finally {
      if (navigation === navigationId) loadingHistory.value = false
    }
  }

  const selectSession = async (sessionId: number) => {
    if (deleting.value || deletedSessionIds.has(sessionId)) return
    if (sessionDetail.value?.id === sessionId) {
      cancelNavigation()
      activeSessionId.value = sessionId
      options.afterSelect()
      return
    }
    options.beforeSwitch()
    await loadSessionDetail(sessionId)
    if (!sessionSwitching.value && sessionDetail.value?.id === sessionId) options.afterSelect()
  }

  const applySessionPage = (page: AssistantSessionPagePayload, current: number) => {
    if (page.current != null && page.current !== current) throw new Error('对话列表已变化，请重新刷新')
    const incoming = (page.records || []).filter(item => !deletedSessionIds.has(item.id))
    const total = page.total ?? incoming.length
    const pages = page.pages ?? Math.ceil(total / sessionPage.size)
    const previous = current > 1 ? sessionPage.records.slice(0, fetchedCount) : []
    const records = mergeUniqueById(previous, incoming)
    const retained = current > 1 ? sessionPage.records.slice(fetchedCount) : sessionPage.records
    fetchedCount = records.length
    if (current < pages) {
      // 重新加载到保留的行时，以服务端返回的最新位置和内容为准。
      const retainedIds = new Set([
        activeSessionId.value, renamingSessionId.value, pinningSessionId.value,
        ...selectedSessionIds.value, ...pendingDeleteIds.value
      ])
      const fresh = new Set(records.map(item => item.id))
      for (const item of retained) {
        if ((current > 1 || retainedIds.has(item.id)) && !fresh.has(item.id)) records.push(item)
      }
    }
    Object.assign(sessionPage, { current, total, pages, records })
    if (selectionMode.value && !deleting.value) updateSelection(selectedSessionIds.value)
  }

  const requestSessionPage = async (current: number, selectFallback: boolean) => {
    const requestId = sessionPageRequest.begin()
    const navigation = navigationId
    sessionPageLoading.value = true
    try {
      const res = await getAssistantSessionPageApi({ current, size: sessionPage.size })
      if (!sessionPageRequest.isLatest(requestId)) return
      applySessionPage(res.data.data, current)
      if (current > 1 || navigation !== navigationId || sessionSwitching.value ||
        (activeSessionId.value && options.isStreamingSession(activeSessionId.value))) return

      if (!sessionPage.records.length) {
        if (selectFallback) {
          resetSessionState()
        }
        return
      }

      const existsInPage = activeSessionId.value
        ? sessionPage.records.some((item) => item.id === activeSessionId.value)
        : false

      if (existsInPage) {
        if (!sessionDetail.value || sessionDetail.value.id !== activeSessionId.value) {
          await loadSessionDetail(activeSessionId.value as number)
        }
        return
      }

      if (selectFallback && (!activeSessionId.value || sessionPage.pages <= 1)) {
        await selectSession(sessionPage.records[0].id)
      }
    } catch (error) {
      if (!sessionPageRequest.isLatest(requestId)) return
      ElMessage.error(getErrorMessage(error, '加载助手会话失败'))
    } finally {
      if (sessionPageRequest.isLatest(requestId)) sessionPageLoading.value = false
    }
  }

  const loadSessionPage = async (selectFallback: boolean, afterDeletion = false) => {
    if (deleting.value && !afterDeletion) return
    await requestSessionPage(1, selectFallback)
  }

  const loadMoreSessions = async () => {
    if (sessionPageLoading.value || deleting.value || !hasMoreSessions.value) return
    await requestSessionPage(sessionPage.current + 1, false)
  }

  /**
   * 创建会话。`bindCurrentPage` 为 true 且当前页面可绑定时带上页面上下文；
   * `allowWhileSending` 供发送流程使用：首条消息前新建会话时不中止自身。
   */
  const createSession = async (bindCurrentPage: boolean, silent = false, allowWhileSending = false) => {
    if (deleting.value) return null
    if (!allowWhileSending) {
      options.beforeSwitch()
    }
    const boundPayload = bindCurrentPage ? options.resolveBoundPayload() : null
    const requestId = beginNavigation(!bindCurrentPage)
    try {
      const res = await createAssistantSessionApi(boundPayload || {})
      if (requestId !== navigationId) return null
      const detail = normalizeSessionDetail(res.data.data as AssistantSessionDetail)
      activeSessionId.value = detail.id
      sessionDetail.value = detail
      await loadSessionPage(false)
      if (requestId !== navigationId) return null
      options.afterSelect()
      if (!silent) {
        ElMessage.success(boundPayload ? '已按当前页面创建会话' : '新会话已创建')
      }
      return detail
    } catch (error) {
      if (requestId !== navigationId) return null
      if (allowWhileSending) throw error
      ElMessage.error(getErrorMessage(error, '创建助手会话失败'))
      return null
    } finally {
      endNavigation(requestId)
    }
  }

  const renameSession = async (item: AssistantSessionPageItem) => {
    if (deleting.value || deletedSessionIds.has(item.id)) return
    const version = accountVersion
    let nextTitle = ''
    try {
      const result = await ElMessageBox.prompt('请输入新的对话名称', '重命名对话', {
        inputValue: item.title || '新对话',
        inputPlaceholder: '请输入新的对话名称',
        inputValidator: (value) => {
          const title = String(value || '').trim()
          if (!title) {
            return '会话名称不能为空'
          }
          if (title.length > 200) {
            return '会话名称不能超过 200 个字符'
          }
          return true
        },
        confirmButtonText: '保存',
        cancelButtonText: '取消'
      })
      nextTitle = String(result.value || '').trim()
    } catch (error) {
      if (version !== accountVersion || error === 'cancel' || error === 'close') {
        return
      }
      ElMessage.error('打开重命名窗口失败')
      return
    }

    if (version !== accountVersion || !nextTitle || nextTitle === (item.title || '').trim()) {
      return
    }

    renamingSessionId.value = item.id
    try {
      const res = await renameAssistantSessionApi(item.id, nextTitle)
      if (version !== accountVersion) return
      syncSessionDetail(res.data.data as AssistantSessionDetail, 'title')
      await loadSessionPage(false)
      if (version === accountVersion) ElMessage.success('会话名称已更新')
    } catch (error) {
      if (version === accountVersion) ElMessage.error(getErrorMessage(error, '修改会话名称失败'))
    } finally {
      if (version === accountVersion) renamingSessionId.value = null
    }
  }

  const updateSessionPinned = async (item: AssistantSessionPageItem, pinned: boolean) => {
    if (deleting.value || deletedSessionIds.has(item.id)) return
    pinningSessionId.value = item.id
    const version = accountVersion
    try {
      const res = await updateAssistantSessionPinnedApi(item.id, pinned)
      if (version !== accountVersion) return
      syncSessionDetail(res.data.data as AssistantSessionDetail, 'pinned')
      await loadSessionPage(false)
      if (version === accountVersion) ElMessage.success(pinned ? '已置顶聊天' : '已取消置顶')
    } catch (error) {
      if (version === accountVersion) ElMessage.error(getErrorMessage(error, '修改置顶状态失败'))
    } finally {
      if (version === accountVersion) pinningSessionId.value = null
    }
  }

  const updateSelection = (ids: number[]) => {
    if (deleting.value) return
    const available = new Set(sessionPage.records.map(item => item.id))
    selectedSessionIds.value = [...new Set(ids)].filter(id => available.has(id) && !deletedSessionIds.has(id))
  }
  const setSelectionMode = (enabled: boolean) => {
    if (deleting.value) return
    selectionMode.value = enabled
    if (!enabled) selectedSessionIds.value = []
  }
  const requestDeletion = (ids: number[]) => {
    if (deleting.value || deleteConfirmationOpen.value) return
    const available = new Set([...sessionPage.records.map(item => item.id), activeSessionId.value])
    pendingDeleteIds.value = [...new Set(ids)].filter(id =>
      Number.isSafeInteger(id) && id > 0 && available.has(id) && !deletedSessionIds.has(id) && !sessionActionBusy(id)
    )
    deleteError.value = ''
  }
  const removeSession = (sessionId: number) => requestDeletion([sessionId])
  const cancelDeletion = () => {
    if (deleting.value) return
    pendingDeleteIds.value = []
    deleteError.value = ''
  }
  const confirmDeletion = async () => {
    if (deleting.value || !pendingDeleteIds.value.length) return
    const version = accountVersion
    deleting.value = true
    deleteError.value = ''
    sessionPageRequest.invalidate()
    sessionPageLoading.value = false
    const requested = [...pendingDeleteIds.value]
    const failed: number[] = []
    let firstError = ''
    let removed = 0
    if (requested.some(options.isStreamingSession)) options.beforeSwitch()
    try {
      // One request at a time keeps retries scoped to the confirmed selection.
      for (const id of requested) {
        try {
          await deleteAssistantSessionApi(id)
          if (version !== accountVersion) return
          deletedSessionIds.add(id)
          removed++
          sessionPage.records = sessionPage.records.filter(item => item.id !== id)
          sessionPage.total = Math.max(0, sessionPage.total - 1)
          selectedSessionIds.value = selectedSessionIds.value.filter(selected => selected !== id)
          if (activeSessionId.value === id || sessionDetail.value?.id === id) {
            resetSessionState()
            options.onActiveDeleted?.()
          }
          options.onDeleted?.(id)
        } catch (error) {
          if (version !== accountVersion) return
          failed.push(id)
          firstError ||= getErrorMessage(error, '删除失败，请稍后重试')
        }
      }
      // 删除会使后续页提前。刷新失败时下次从头重试，避免跳过补到页尾的记录。
      if (removed) sessionPage.current = 0
      await loadSessionPage(false, true)
      if (version !== accountVersion) return
      pendingDeleteIds.value = failed
      if (failed.length) {
        deleteError.value = `${removed ? `已删除 ${removed} 条，` : ''}${failed.length} 条对话未删除：${firstError}`
      } else {
        if (!selectedSessionIds.value.length) selectionMode.value = false
        ElMessage.success(removed === 1 ? '对话已删除' : `已删除 ${removed} 条对话`)
      }
    } finally {
      if (version === accountVersion) deleting.value = false
    }
  }

  const handleSessionCommand = (item: AssistantSessionPageItem, command: AssistantSessionCommand) => {
    if (command === 'rename') {
      void renameSession(item)
      return
    }
    if (command === 'pin' || command === 'unpin') {
      void updateSessionPinned(item, command === 'pin')
      return
    }
    if (command === 'delete') {
      void removeSession(item.id)
    }
  }

  return {
    sessionPage,
    sessionPageLoading,
    hasMoreSessions,
    loadMoreSessions,
    sessionSwitching,
    loadingHistory,
    historyError,
    loadEarlierMessages,
    creatingBlank,
    deleting,
    selectionMode,
    selectedSessionIds,
    pendingDeleteIds,
    deleteError,
    deleteConfirmationOpen,
    updateSelection,
    setSelectionMode,
    requestDeletion,
    cancelDeletion,
    confirmDeletion,
    activeSessionId,
    sessionDetail,
    sessionActionBusy,
    syncSessionDetail,
    resetSessionState,
    resetAccountSessions,
    resumeReaderSession,
    cancelReaderSession,
    loadSessionPage,
    loadSessionDetail,
    selectSession,
    createSession,
    renameSession,
    updateSessionPinned,
    removeSession,
    handleSessionCommand
  }
}
