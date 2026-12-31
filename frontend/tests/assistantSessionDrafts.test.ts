import { flushPromises, mount } from '@vue/test-utils'
import { defineComponent, ref } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { AssistantMessage, AssistantStreamOptions } from '@/api/modules/assistant'
import { useAssistantSessions } from '@/composables/useAssistantSessions'
import { useAssistantStream } from '@/composables/useAssistantStream'

const api = vi.hoisted(() => ({
  stream: vi.fn<(options: AssistantStreamOptions) => Promise<void>>(),
  detail: vi.fn(),
  reader: vi.fn(),
  page: vi.fn(),
  create: vi.fn(),
  remove: vi.fn(),
  upload: vi.fn(),
  parse: vi.fn(),
  warning: vi.fn()
}))
vi.mock('element-plus', () => ({ ElMessage: { warning: api.warning, error: vi.fn(), success: vi.fn() } }))
vi.mock('@/api/modules/assistant', () => ({
  streamAssistantMessageApi: api.stream, getAssistantSessionDetailApi: api.detail,
  getLatestReaderSessionApi: api.reader,
  getAssistantSessionPageApi: api.page, createAssistantSessionApi: api.create,
  deleteAssistantSessionApi: api.remove
}))
vi.mock('@/api/modules/material', () => ({
  uploadMaterialApi: api.upload, getMaterialParseStatusApi: api.parse
}))

const detail = (id: number, messages: AssistantMessage[] = []) => ({
  id, title: String(id), messages, recentToolCalls: []
})
const attachment = { id: 'draft', name: '草稿.jpg', size: 25, isImage: true, previewUrl: 'blob:draft',
  status: 'ready' as const, materialId: 42 }
const oldQuestion: AssistantMessage = {
  id: 37, role: 'USER', contentText: '[附件：《A》、《B》]\n原问题',
  replay: { contentText: '原问题', contextType: 'MATERIALS', materialIds: [4, 8] }
}
const response = <T>(data: T) => ({ data: { data } })
function deferred<T>() {
  let resolve!: (result: T) => void
  const promise = new Promise<T>(done => { resolve = done })
  return { resolve, promise }
}
function done(options: AssistantStreamOptions, sessionId = options.sessionId) {
  const parent = options.data.regenerateFromMessageId ?? 70
  options.onEvent({ type: 'done', reply: {
    sessionId, sessionTitle: '会话', userMessage: { id: parent, role: 'USER', contentText: options.data.contentText },
    assistantMessage: { id: 71, role: 'ASSISTANT', replyToMessageId: parent, contentText: '回复' }, toolCalls: [], usedMemories: []
  } })
}
const revoke = vi.fn()
let dispose: () => void
function setup() {
  const homeDraftKey = ref<string | null>(null)
  let stream!: ReturnType<typeof useAssistantStream>
  const sessions = useAssistantSessions({
    resolveBoundPayload: () => null, beforeSwitch: () => stream.abortStreamingIfNeeded(),
    onDeleted: id => stream.releaseSessionDrafts(id),
    isStreamingSession: id => stream.pendingTurn.value?.sessionId === id,
    onDetailLoaded: loaded => stream.ingestToolCalls(loaded.recentToolCalls), afterSelect: vi.fn()
  })
  sessions.activeSessionId.value = 1
  sessions.sessionDetail.value = detail(1, [oldQuestion])
  const host = mount(defineComponent({
    setup() {
      stream = useAssistantStream({
        ...sessions, homeDraftKey, shouldBindCurrentPage: () => true,
        resolveMessageContext: () => ({ resourceId: 123 }), requestScroll: vi.fn()
      })
      return () => null
    }
  }))
  dispose = () => host.unmount()
  stream.draftMessage.value = '当前输入'
  stream.attachments.value = [{ ...attachment }]
  return { stream, sessions, homeDraftKey }
}
beforeEach(() => {
  vi.resetAllMocks()
  vi.stubGlobal('URL', class extends URL { static revokeObjectURL = revoke })
  api.page.mockResolvedValue(response({ records: [detail(1), detail(2)] }))
  api.detail.mockImplementation(async id => response(detail(id)))
  api.stream.mockImplementation(async options => done(options))
})
afterEach(() => {
  dispose()
  vi.unstubAllGlobals()
})

describe('会话切换和草稿归属', () => {
  it('只按当前书恢复单资料会话，不使用列表中的置顶或其他练习对话', async () => {
    const { sessions, stream } = setup()
    const book = { ...detail(77, [oldQuestion]), currentContextType: 'MATERIAL', currentMaterialId: 17 }
    api.reader.mockResolvedValueOnce(response(book))
    await sessions.resumeReaderSession({ materialId: 17 })
    expect(sessions.activeSessionId.value).toBe(77)
    expect(stream.draftMessage.value).toBe('')
    api.reader.mockResolvedValueOnce(response(book))
    await sessions.resumeReaderSession({ materialId: 18 })
    expect(sessions.sessionDetail.value).toBeNull()
    api.reader.mockResolvedValueOnce(response({ ...book, currentContextType: 'QUESTION_SET' }))
    await sessions.resumeReaderSession({ materialId: 17 })
    expect(sessions.sessionDetail.value).toBeNull()
    api.reader.mockResolvedValueOnce(response(null))
    await sessions.resumeReaderSession({ resourceId: 58 })
    expect(sessions.sessionDetail.value).toBeNull()
    expect(api.create).not.toHaveBeenCalled()
    await sessions.selectSession(1)
    expect(stream.draftMessage.value).toBe('当前输入')
  })

  it('手动新建、换书、关闭面板或换账号后，迟到的续聊请求失效', async () => {
    const { sessions } = setup()
    const book = { ...detail(77), currentContextType: 'MATERIAL', currentMaterialId: 17 }
    const slow = deferred<unknown>()
    api.reader.mockReturnValue(slow.promise)
    const first = sessions.resumeReaderSession({ materialId: 17 })
    const second = sessions.resumeReaderSession({ resourceId: 53 })
    expect(api.reader.mock.calls[0][1].aborted).toBe(true)
    sessions.cancelReaderSession()
    expect(api.reader.mock.calls[1][1].aborted).toBe(true)
    const third = sessions.resumeReaderSession({ materialId: 17 })
    sessions.resetAccountSessions()
    expect(api.reader.mock.calls[2][1].aborted).toBe(true)
    const last = sessions.resumeReaderSession({ materialId: 17 })
    api.create.mockResolvedValueOnce(response(detail(9)))
    await sessions.createSession(true)
    expect(api.reader.mock.calls[3][1].aborted).toBe(true)
    slow.resolve(response(book))
    await Promise.all([first, second, third, last])
    expect(sessions.sessionDetail.value?.id).toBe(9)
    expect(sessions.sessionSwitching.value).toBe(false)
  })

  it('尚未发送问题的两本教材和首页也分别保留草稿', () => {
    const { sessions, stream, homeDraftKey } = setup()
    sessions.resetSessionState()
    stream.draftMessage.value = '首页问题'
    homeDraftKey.value = 'resource:1'
    expect(stream.draftMessage.value).toBe('')
    stream.draftMessage.value = '第一本'
    homeDraftKey.value = 'material:1'
    expect(stream.draftMessage.value).toBe('')
    homeDraftKey.value = 'resource:1'
    expect(stream.draftMessage.value).toBe('第一本')
    homeDraftKey.value = null
    expect(stream.draftMessage.value).toBe('首页问题')
  })

  it('首条消息在创建会话期间换书，不用新书重绑原提问，建会话失败也只退还原书草稿', async () => {
    const { sessions, stream, homeDraftKey } = setup()
    sessions.resetSessionState()
    homeDraftKey.value = 'material:18'
    stream.draftMessage.value = '第二本未发'
    homeDraftKey.value = 'material:17'
    stream.draftMessage.value = '第一本问题'
    const failed = deferred<unknown>()
    api.create.mockReturnValueOnce(failed.promise)
    const first = stream.sendMessage()
    homeDraftKey.value = 'material:18'
    failed.resolve(response(null))
    await first
    expect(stream.draftMessage.value).toBe('第二本未发')
    homeDraftKey.value = 'material:17'
    expect(stream.draftMessage.value).toBe('第一本问题')
    const success = deferred<unknown>()
    api.create.mockReturnValueOnce(success.promise)
    const second = stream.sendMessage()
    homeDraftKey.value = 'material:18'
    success.resolve(response({ ...detail(24), currentContextType: 'MATERIAL', currentMaterialId: 17 }))
    await second
    expect(api.stream.mock.calls[0][0].data).toMatchObject({ contentText: '第一本问题' })
    expect(api.stream.mock.calls[0][0].data.resourceId).toBeUndefined()
    sessions.resetSessionState()
    expect(stream.draftMessage.value).toBe('第二本未发')
  })

  it('切换中禁止发送、插话和重发，重新点击当前会话撤销慢请求', async () => {
    const { stream, sessions } = setup()
    const request = deferred<unknown>()
    api.detail.mockReturnValueOnce(request.promise)
    const pending = sessions.selectSession(2)
    expect(sessions.sessionSwitching.value).toBe(true)
    await stream.sendMessage()
    await stream.steerMessage()
    await stream.regenerateMessage(oldQuestion)
    expect(api.stream).not.toHaveBeenCalled()
    await sessions.selectSession(1)
    expect(sessions.sessionSwitching.value).toBe(false)
    request.resolve(response(detail(2)))
    await pending
    expect(sessions.activeSessionId.value).toBe(1)
    expect(sessions.sessionDetail.value?.id).toBe(1)
    expect(stream.draftMessage.value).toBe('当前输入')
    expect(stream.attachments.value).toEqual([attachment])
  })

  it('切换失败保留输入，旧列表兜底不能抢走新选择', async () => {
    const { stream, sessions } = setup()
    api.detail.mockRejectedValueOnce(new Error('断网'))
    await sessions.selectSession(2)
    expect(stream.draftMessage.value).toBe('当前输入')
    const page = deferred<unknown>()
    api.page.mockReturnValueOnce(page.promise)
    const pending = sessions.loadSessionPage(true)
    await sessions.selectSession(3)
    page.resolve(response({ records: [detail(1)] }))
    await pending
    expect(sessions.sessionDetail.value?.id).toBe(3)
    expect(stream.draftMessage.value).toBe('')
    expect(stream.attachments.value).toEqual([])
    stream.draftMessage.value = '会话三'
    await sessions.selectSession(1)
    expect(stream.draftMessage.value).toBe('当前输入')
    expect(stream.attachments.value).toEqual([attachment])
    await sessions.selectSession(3)
    expect(stream.draftMessage.value).toBe('会话三')
  })

  it('未确认的在途消息只退回原会话，迟到 done 不能改写新会话', async () => {
    const { stream, sessions } = setup()
    const request = deferred<void>()
    api.stream.mockImplementationOnce(async options => { await request.promise; done(options) })
    const sending = stream.sendMessage()
    stream.draftMessage.value = '新草稿'
    await sessions.selectSession(2)
    request.resolve()
    await sending
    expect(sessions.sessionDetail.value?.id).toBe(2)
    expect(sessions.sessionDetail.value?.messages).toEqual([])
    expect(stream.savedDrafts.value).toHaveLength(0)
    expect(revoke).not.toHaveBeenCalled()
    await sessions.selectSession(1)
    expect(stream.draftMessage.value).toBe('新草稿')
    stream.swapSavedDraft()
    expect(stream.draftMessage.value).toBe('当前输入')
    expect(stream.attachments.value).toEqual([attachment])
  })

  it('首页首条消息正在建会话时改选已有会话，迟到创建不能发出或丢失原稿', async () => {
    const { stream, sessions } = setup()
    sessions.resetSessionState()
    stream.draftMessage.value = '首页输入'
    const request = deferred<unknown>()
    api.create.mockReturnValueOnce(request.promise)
    const sending = stream.sendMessage()
    await sessions.selectSession(2)
    request.resolve(response(detail(3)))
    await sending
    expect(api.stream).not.toHaveBeenCalled()
    expect(sessions.sessionDetail.value?.id).toBe(2)
    expect(stream.draftMessage.value).toBe('')
    api.create.mockResolvedValueOnce(response(detail(4)))
    await sessions.createSession(false)
    stream.recoverHomeDraft()
    expect(stream.draftMessage.value).toBe('首页输入')
    await sessions.selectSession(1)
    expect(stream.draftMessage.value).toBe('当前输入')
  })

  it('不接受其他会话的 done 事件', async () => {
    const { stream, sessions } = setup()
    api.stream.mockImplementationOnce(async options => done(options, 2))
    await stream.sendMessage()
    expect(sessions.sessionDetail.value?.id).toBe(1)
    expect(sessions.sessionDetail.value?.messages).toEqual([oldQuestion])
    expect(stream.draftMessage.value).toBe('当前输入')
    expect(stream.sendingMessage.value).toBe(false)
  })

  it('首包和工具规划后的两个 session 事件只保留一条用户消息', async () => {
    const { stream, sessions } = setup()
    api.stream.mockImplementationOnce(async options => {
      const userMessage = { id: 70, role: 'USER', contentText: options.data.contentText }
      options.onEvent({ type: 'session', sessionId: 1, userMessage })
      options.onEvent({ type: 'session', sessionId: 1, userMessage, currentContextType: 'MATERIAL', currentMaterialId: 42 })
      done(options)
    })
    await stream.sendMessage()
    expect(sessions.sessionDetail.value?.messages.map(item => item.id)).toEqual([37, 70, 71])
    expect(sessions.sessionDetail.value?.currentMaterialId).toBe(42)
  })

  it('后台解析只更新原会话，删除非活动会话释放其预览', async () => {
    const { stream, sessions } = setup()
    const upload = deferred<unknown>()
    api.upload.mockReturnValueOnce(upload.promise)
    api.parse.mockResolvedValue(response({ parseStatus: 'SUCCESS' }))
    stream.addAttachmentFiles([new File(['正文'], 'note.txt')])
    await sessions.selectSession(2)
    upload.resolve(response(92))
    await flushPromises()
    expect(stream.attachments.value).toEqual([])
    await sessions.selectSession(1)
    expect(stream.attachments.value[1]).toMatchObject({ materialId: 92, status: 'ready' })
    await sessions.selectSession(2)
    await sessions.loadSessionPage(false)
    sessions.requestDeletion([1])
    await sessions.confirmDeletion()
    expect(revoke).toHaveBeenCalledTimes(1)
    expect(revoke).toHaveBeenCalledWith('blob:draft')
  })

  it('换账号撤销未完成的批量删除并释放缓存草稿', async () => {
    const { stream, sessions } = setup()
    await sessions.selectSession(2)
    await sessions.loadSessionPage(false)
    sessions.requestDeletion([1, 2])
    const deleting = deferred<void>()
    api.remove.mockReturnValueOnce(deleting.promise)
    const pending = sessions.confirmDeletion()
    stream.resetStreamState()
    sessions.resetAccountSessions()
    deleting.resolve()
    await pending
    expect(api.remove).toHaveBeenCalledTimes(1)
    expect(revoke).toHaveBeenCalledTimes(1)
    await sessions.selectSession(1)
    expect(stream.draftMessage.value).toBe('')
    expect(stream.attachments.value).toEqual([])
  })
})

describe('助手历史消息分页', () => {
  const earlier = { id: 12, role: 'USER', contentText: '较早的问题' }

  it('多次触顶只加载一页，未完成的历史请求不会覆盖新回复、反馈和工具轨迹', async () => {
    const { sessions, stream } = setup()
    sessions.sessionDetail.value = {
      ...detail(1, [oldQuestion]), hasMoreMessages: true,
      recentToolCalls: [{ id: 5, messageId: 37, summaryText: '当前轨迹' }]
    }
    const request = deferred<unknown>()
    api.detail.mockReturnValueOnce(request.promise)
    const paging = sessions.loadEarlierMessages()
    await sessions.loadEarlierMessages()
    expect(api.detail).toHaveBeenCalledTimes(1)
    expect(api.detail).toHaveBeenCalledWith(1, 30, 37)
    await stream.sendMessage()
    const latest = sessions.sessionDetail.value!
    latest.title = '新标题'
    latest.currentMaterialId = 11
    latest.messages[2].feedback = 'UP'
    request.resolve(response({
      ...detail(1, [earlier, earlier, oldQuestion]), hasMoreMessages: false,
      recentToolCalls: [{ id: 3, messageId: 12 }, { id: 5, messageId: 37, summaryText: '过期轨迹' }]
    }))
    await paging
    const loaded = sessions.sessionDetail.value!
    expect(loaded.messages.map(row => row.id)).toEqual([12, 37, 70, 71])
    expect(loaded.messages[3].feedback).toBe('UP')
    expect(loaded.title).toBe('新标题')
    expect(loaded.currentMaterialId).toBe(11)
    expect(loaded.recentToolCalls.map(call => call.id)).toEqual([3, 5])
    expect(loaded.recentToolCalls[1].summaryText).toBe('当前轨迹')
    expect(stream.toolCallMap.value[12][0].id).toBe(3)
    await sessions.loadEarlierMessages()
    expect(api.detail).toHaveBeenCalledTimes(1)
  })

  it('换会话、换账号均丢弃迟到响应，不能解除后来请求的加载锁', async () => {
    const { sessions, stream } = setup()
    sessions.sessionDetail.value!.hasMoreMessages = true
    const old = deferred<unknown>()
    const newer = deferred<unknown>()
    api.detail.mockReturnValueOnce(old.promise)
    const first = sessions.loadEarlierMessages()
    api.detail.mockResolvedValueOnce(response({ ...detail(2, [oldQuestion]), hasMoreMessages: true }))
    await sessions.selectSession(2)
    api.detail.mockReturnValueOnce(newer.promise)
    const second = sessions.loadEarlierMessages()
    old.resolve(response({ ...detail(1, [earlier]), recentToolCalls: [{ id: 3, messageId: 12 }] }))
    await first
    expect(sessions.loadingHistory.value).toBe(true)
    expect(sessions.sessionDetail.value!.messages).toEqual([oldQuestion])
    expect(stream.toolCallMap.value[12]).toBeUndefined()
    stream.resetStreamState()
    sessions.resetAccountSessions()
    newer.resolve(response(detail(2, [earlier])))
    await second
    expect(sessions.sessionDetail.value).toBeNull()
    expect(sessions.loadingHistory.value).toBe(false)
  })

  it('失败、会话编号不一致或游标未前进时可重试，不清除当前消息', async () => {
    const { sessions } = setup()
    sessions.sessionDetail.value!.hasMoreMessages = true
    api.detail.mockRejectedValueOnce(new Error('断网'))
      .mockResolvedValueOnce(response(detail(2, [earlier])))
      .mockResolvedValueOnce(response({ ...detail(1, [oldQuestion]), hasMoreMessages: true }))
      .mockResolvedValueOnce(response({ ...detail(1, [earlier]), hasMoreMessages: true }))
      .mockResolvedValueOnce(response({ ...detail(1), hasMoreMessages: false }))
    for (let i = 0; i < 3; i++) {
      await sessions.loadEarlierMessages()
      expect(sessions.historyError.value).toBeTruthy()
      expect(sessions.loadingHistory.value).toBe(false)
      expect(sessions.sessionDetail.value!.messages).toEqual([oldQuestion])
    }
    await sessions.loadEarlierMessages()
    expect(sessions.historyError.value).toBe('')
    await sessions.loadEarlierMessages()
    expect(api.detail).toHaveBeenLastCalledWith(1, 30, 12)
    expect(sessions.sessionDetail.value!.hasMoreMessages).toBe(false)
  })

  it('最新页尚无中断记录时保留本地部分回复，正式记录到达后不重复展示', async () => {
    const { sessions } = setup()
    const local: AssistantMessage = {
      id: -1, role: 'ASSISTANT', replyToMessageId: 37, contentText: '生成了一半', localStatus: 'stopped'
    }
    sessions.sessionDetail.value = detail(1, [oldQuestion, local])
    api.detail.mockResolvedValueOnce(response(detail(1, [oldQuestion])))
    await sessions.loadSessionDetail(1, true)
    expect(sessions.sessionDetail.value!.messages).toEqual([oldQuestion, local])
    const saved = { id: 38, role: 'ASSISTANT', replyToMessageId: 37, messageType: 'INTERRUPTED' }
    api.detail.mockResolvedValueOnce(response(detail(1, [oldQuestion, saved])))
    await sessions.loadSessionDetail(1, true)
    expect(sessions.sessionDetail.value!.messages).toEqual([oldQuestion, saved])
  })

  it('只加载新版回复时不借用上一页原问题的工具记录', () => {
    const { sessions, stream } = setup()
    const latest = { id: 41, role: 'ASSISTANT', replyToMessageId: 37, contentText: '新版' }
    sessions.sessionDetail.value = detail(1, [latest])
    stream.ingestToolCalls([{ id: 101, messageId: 37, toolName: '首版工具' }])
    expect(stream.relatedToolCallMap.value.has(41)).toBe(false)
    sessions.sessionDetail.value = detail(1, [oldQuestion, { ...latest, id: 38 }, latest])
    expect(stream.relatedToolCallMap.value.get(38)?.[0].toolName).toBe('首版工具')
    expect(stream.relatedToolCallMap.value.has(41)).toBe(false)
  })

  it.each([true, false])('中断回复同步最新页与翻页并发，保留已加载的前缀和边界（先翻页=%s）', async firstPage => {
    const { sessions, stream } = setup()
    sessions.sessionDetail.value = {
      ...detail(1, [oldQuestion, { id: -1, role: 'ASSISTANT', localStatus: 'stopped' }]),
      hasMoreMessages: true
    }
    const past = deferred<unknown>()
    const recent = deferred<unknown>()
    api.detail.mockReturnValueOnce(past.promise).mockReturnValueOnce(recent.promise)
    const paging = sessions.loadEarlierMessages()
    const sending = stream.sendMessage()
    await flushPromises()
    expect(api.detail).toHaveBeenLastCalledWith(1, 30)
    const resolvePast = async () => {
      past.resolve(response({ ...detail(1, [earlier]), hasMoreMessages: false }))
      await paging
    }
    const resolveRecent = async () => {
      recent.resolve(response({
        ...detail(1, [{ id: 38, role: 'ASSISTANT', replyToMessageId: 37 },
          { id: 70, role: 'USER' }, { id: 71, role: 'ASSISTANT' }]),
        hasMoreMessages: true
      }))
      await sending
    }
    if (firstPage) {
      await resolvePast()
      await resolveRecent()
    } else {
      await resolveRecent()
      await resolvePast()
    }
    expect(sessions.sessionDetail.value!.messages.map(row => row.id)).toEqual([12, 37, 38, 70, 71])
    expect(sessions.sessionDetail.value!.hasMoreMessages).toBe(false)
    expect(sessions.loadingHistory.value).toBe(false)
  })
})

describe('助手重新生成', () => {
  it('问题已确认但首字前停止，保留与该轮绑定的可重试状态，迟到事件无效', async () => {
    const { stream, sessions } = setup()
    const question = { ...oldQuestion, id: 70 }
    const wait = deferred<void>()
    api.stream.mockImplementationOnce(async options => {
      options.onEvent({ type: 'session', sessionId: 1, userMessage: question })
      options.onEvent({ type: 'tool_step', stepId: 'plan', toolName: 'plan', label: '准备', status: 'RUNNING' })
      await wait.promise
      done(options)
      options.signal?.throwIfAborted()
    })
    const sending = stream.sendMessage()
    stream.stopStreaming()
    wait.resolve()
    await sending
    expect(sessions.sessionDetail.value?.messages).toHaveLength(3)
    expect(sessions.sessionDetail.value?.messages[2]).toMatchObject({
      role: 'ASSISTANT', replyToMessageId: 70, localStatus: 'stopped', contentText: '',
      toolSteps: [{ stepId: 'plan', status: 'SKIPPED' }]
    })
    expect(stream.sendingMessage.value).toBe(false)
    expect(stream.draftMessage.value).toBe('')
  })

  it('首包尚未确认时停止，退回输入和原附件，不留下孤立气泡', async () => {
    const { stream, sessions } = setup()
    api.stream.mockImplementationOnce(async options => {
      await Promise.resolve()
      options.signal?.throwIfAborted()
    })
    const sending = stream.sendMessage()
    stream.stopStreaming()
    await sending
    expect(sessions.sessionDetail.value?.messages).toEqual([oldQuestion])
    expect(stream.draftMessage.value).toBe('当前输入')
    expect(stream.attachments.value).toEqual([attachment])
  })

  it('重新生成只增加回复，不重复追加原问题，不复用之前版本的工具轨迹', async () => {
    const { stream, sessions } = setup()
    sessions.sessionDetail.value!.messages.push(
      { id: 38, role: 'ASSISTANT', replyToMessageId: 37, contentText: '初稿' },
      { id: 39, role: 'USER', contentText: '别的问题' }
    )
    stream.ingestToolCalls([{ id: 101, messageId: 37, toolName: '旧工具' }])
    const wait = deferred<void>()
    api.stream.mockImplementationOnce(async options => {
      options.onEvent({ type: 'session', sessionId: 1, userMessage: oldQuestion })
      options.onEvent({ type: 'session', sessionId: 1, userMessage: oldQuestion })
      options.onEvent({ type: 'trace', toolCalls: [{ id: 0, toolName: '新工具' }] })
      await wait.promise
      options.onEvent({ type: 'done', reply: {
        sessionId: 1, userMessage: oldQuestion, usedMemories: [],
        assistantMessage: { id: 42, role: 'ASSISTANT', replyToMessageId: 37, contentText: '新版' },
        toolCalls: [{ id: 102, messageId: 42, toolName: '新工具' }]
      } })
    })
    const sending = stream.regenerateMessage(oldQuestion)
    const preview = stream.streamingMessageId.value!
    const provisional = sessions.sessionDetail.value!.messages
    expect(provisional.map(row => row.id)).toEqual([37, 38, 39, preview])
    expect(provisional.at(-1)?.replyToMessageId).toBe(37)
    expect(stream.relatedToolCallMap.value.get(38)?.[0].toolName).toBe('旧工具')
    expect(stream.relatedToolCallMap.value.get(preview)?.[0].toolName).toBe('新工具')
    wait.resolve()
    await sending
    expect(sessions.sessionDetail.value!.messages.map(row => row.id)).toEqual([37, 38, 39, 42])
    expect(stream.relatedToolCallMap.value.get(38)?.[0].toolName).toBe('旧工具')
    expect(stream.relatedToolCallMap.value.get(42)?.[0].toolName).toBe('新工具')
    expect(stream.relatedToolCallMap.value.has(preview)).toBe(false)
    expect(stream.draftMessage.value).toBe('当前输入')
    expect(stream.attachments.value).toEqual([attachment])
  })

  it.each([true, false])('重发只取原文和原附件，成功与否都保留当前输入 (成功=%s)', async success => {
    const { stream } = setup()
    if (!success) api.stream.mockRejectedValueOnce(new Error('原资料已删除'))
    await stream.regenerateMessage(oldQuestion)
    const payload = api.stream.mock.calls[0][0].data
    expect(payload).toMatchObject({ regenerateFromMessageId: 37, contentText: '原问题', contextType: 'MATERIALS', materialIds: [4, 8] })
    expect(payload.resourceId).toBeUndefined()
    expect(stream.draftMessage.value).toBe('当前输入')
    expect(stream.attachments.value).toEqual([attachment])
    expect(stream.savedDrafts.value).toHaveLength(0)
    expect(revoke).not.toHaveBeenCalled()
  })
  it('通用、练习和澄清消息不会带入当前附件或阅读器', async () => {
    const { stream, sessions } = setup()
    const general = { id: 1, role: 'USER', replay: { contentText: '通用', contextType: 'GENERAL' } }
    const practice = { id: 2, role: 'USER', replay: { contentText: '题目', contextType: 'PRACTICE_SESSION', contextId: 55 } }
    sessions.sessionDetail.value = { ...detail(1, [general, practice]), currentContextType: 'MATERIALS' }
    stream.attachments.value[0].status = 'parsing'
    await stream.regenerateMessage(general)
    await stream.regenerateMessage(practice)
    await stream.sendClarification('澄清')
    const data = api.stream.mock.calls.map(([options]) => options.data)
    expect(data[0]).toMatchObject(general.replay)
    expect(data[1]).toMatchObject(practice.replay)
    expect(data[2].contentText).toBe('澄清')
    expect(data.every(item => !item.materialIds && !item.resourceId)).toBe(true)
    expect(stream.draftMessage.value).toBe('当前输入')
    expect(stream.attachments.value[0].status).toBe('parsing')
  })
  it('没有快照的旧附件提示重新选择，不猜测文件编号', async () => {
    const { stream, sessions } = setup()
    sessions.sessionDetail.value = detail(1, [{ ...oldQuestion, replay: null }])
    await stream.regenerateMessage(oldQuestion)
    expect(api.stream).not.toHaveBeenCalled()
    expect(api.warning).toHaveBeenCalled()
    expect(stream.draftMessage.value).toBe('当前输入')
  })
})
