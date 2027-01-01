import { mount } from '@vue/test-utils'
import { defineComponent, ref } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { AssistantChatReply, AssistantSessionDetail, AssistantStreamOptions } from '@/api/modules/assistant'
import { useAssistantStream } from '@/composables/useAssistantStream'

const stream = vi.hoisted(() => vi.fn<(options: AssistantStreamOptions) => Promise<void>>())
vi.mock('element-plus', () => ({ ElMessage: { warning: vi.fn(), error: vi.fn() } }))
vi.mock('@/api/modules/assistant', () => ({ streamAssistantMessageApi: stream }))

const file = (id: number) => ({
  id: String(id), name: `${id}.jpg`, isImage: true, previewUrl: `blob:${id}`, size: 512,
  status: 'ready' as const, materialId: id
})
const userMessage = { id: 31, role: 'USER', contentText: '对比' }
const done = (options: AssistantStreamOptions, messageType = 'TEXT') => {
  options.onEvent({
    type: 'done',
    reply: {
      sessionId: 9, sessionTitle: '测试', userMessage,
      assistantMessage: { id: 32, role: 'ASSISTANT', messageType, contentText: '结果' },
      toolCalls: [], usedMemories: []
    }
  })
}
const revoke = vi.fn()
let dispose: () => void
function setup(empty = false) {
  const detail: AssistantSessionDetail = { id: 9, title: '测试', messages: [], recentToolCalls: [] }
  const sessionDetail = ref<AssistantSessionDetail | null>(empty ? null : detail)
  const createSession = vi.fn().mockResolvedValue(detail)
  const loadSessionPage = vi.fn().mockResolvedValue(undefined)
  let api!: ReturnType<typeof useAssistantStream>
  const host = mount(defineComponent({
    setup() {
      api = useAssistantStream({
        sessionDetail, activeSessionId: ref(empty ? null : 9),
        createSession, loadSessionPage, loadSessionDetail: vi.fn(), shouldBindCurrentPage: () => true,
        resolveMessageContext: () => ({ resourceId: 77, contextType: 'RESOURCE' }), requestScroll: vi.fn()
      })
      return () => null
    }
  }))
  dispose = () => host.unmount()
  api.draftMessage.value = ' 对比 '
  api.attachments.value = [file(8), file(4)]
  return { api, sessionDetail, createSession, loadSessionPage }
}

beforeEach(() => {
  stream.mockReset()
  revoke.mockClear()
  vi.stubGlobal('URL', class extends URL { static revokeObjectURL = revoke })
})
afterEach(() => {
  dispose()
  vi.unstubAllGlobals()
})

describe('助手发送与附件恢复', () => {
  it('只发送附件范围，保留顺序，追问沿用已确认的多资料上下文', async () => {
    const { api, createSession, sessionDetail } = setup(true)
    stream.mockImplementation(async (options) => {
      options.onEvent({ type: 'session', sessionId: 9, currentContextType: 'MATERIALS', currentMaterialIds: [8, 4], userMessage })
      done(options)
    })
    await Promise.all([api.sendMessage(), api.sendMessage()])
    expect(createSession).toHaveBeenCalledTimes(1)
    expect(createSession).toHaveBeenCalledWith(false, true, true)
    expect(stream).toHaveBeenCalledTimes(1)
    const first = stream.mock.calls[0][0].data
    expect(first.materialIds).toEqual([8, 4])
    expect(first.resourceId).toBeUndefined()
    expect(first.materialId).toBeUndefined()
    expect(sessionDetail.value?.currentMaterialIds).toEqual([8, 4])
    expect(revoke).toHaveBeenCalledTimes(2)
    api.draftMessage.value = '继续'
    await api.sendMessage()
    expect(stream.mock.calls[1][0].data.resourceId).toBeUndefined()
    expect(api.draftMessage.value).toBe('')
  })

  it.each(['建会话', '断网', '超时', '没有 done', 'SSE error', 'done ERROR'])('%s 时完整恢复且不重传', async (mode) => {
    const { api, sessionDetail, createSession } = setup(mode === '建会话')
    createSession.mockRejectedValue(new Error('创建失败'))
    stream.mockImplementation(async (options) => {
      if (mode === '断网') throw new Error('断网')
      if (mode === '超时') throw Object.assign(new Error('超时'), { name: 'TimeoutError' })
      if (mode === 'SSE error') options.onEvent({ type: 'error', message: '稍后再试' })
      if (mode === 'done ERROR') done(options, 'ERROR')
    })
    await api.sendMessage()
    expect(api.draftMessage.value).toBe(' 对比 ')
    expect(api.attachments.value).toEqual([file(8), file(4)])
    expect(api.sendingMessage.value).toBe(false)
    expect(sessionDetail.value?.messages.some((m) => m.id < 0)).toBeFalsy()
    expect(revoke).not.toHaveBeenCalled()
  })

  it('服务端确认前断网，原样恢复 4000 字草稿和附件，手动重发沿用原资料编号', async () => {
    const { api, sessionDetail } = setup()
    const draft = '  ' + '原文\n'.repeat(1332) + '  '
    api.draftMessage.value = draft
    stream.mockRejectedValueOnce(new Error('网络断开')).mockImplementationOnce(async (options) => done(options))
    await api.sendMessage()
    expect(api.draftMessage.value).toBe(draft)
    expect(api.attachments.value).toEqual([file(8), file(4)])
    expect(sessionDetail.value?.messages).toHaveLength(0)
    expect(stream).toHaveBeenCalledTimes(1)
    expect(revoke).not.toHaveBeenCalled()
    await api.sendMessage()
    expect(stream.mock.calls[1][0].data).toMatchObject({ contentText: draft.trim(), materialIds: [8, 4] })
    expect(api.draftMessage.value).toBe('')
    expect(revoke).toHaveBeenCalledTimes(2)
  })

  it.each(['无用户消息', '无正式回复编号', '回复关联错误'])('不完整的 done（%s）不能释放草稿和附件', async mode => {
    const { api, sessionDetail } = setup()
    stream.mockImplementation(async options => {
      const reply = {
        sessionId: 9,
        userMessage: mode === '无用户消息' ? null : userMessage,
        assistantMessage: {
          role: 'ASSISTANT',
          id: mode === '无正式回复编号' ? 0 : 32,
          replyToMessageId: mode === '回复关联错误' ? 999 : userMessage.id
        }
      } as AssistantChatReply
      options.onEvent({ type: 'done', reply })
    })
    await api.sendMessage()
    expect(api.draftMessage.value).toBe(' 对比 ')
    expect(api.attachments.value).toEqual([file(8), file(4)])
    expect(sessionDetail.value?.messages).toEqual([])
    expect(revoke).not.toHaveBeenCalled()
  })

  it.each([
    { contentText: undefined, sessionFirst: false },
    { contentText: '', sessionFirst: true },
    { contentText: '  \n', sessionFirst: false }
  ])('已确认的问题收到空回复（%j），保留原问题和重试入口，不再填回发送框', async ({ contentText, sessionFirst }) => {
    const { api, sessionDetail } = setup()
    const question = {
      ...userMessage,
      replay: { contentText: '对比', contextType: 'MATERIALS', materialIds: [8, 4] }
    }
    stream.mockImplementationOnce(async options => {
      if (sessionFirst) options.onEvent({ type: 'session', sessionId: 9, userMessage: question })
      options.onEvent({ type: 'done', reply: {
        sessionId: 9, userMessage: question, toolCalls: [], usedMemories: [],
        assistantMessage: { id: 32, role: 'ASSISTANT', replyToMessageId: question.id, contentText }
      } })
    })
    await api.sendMessage()
    expect(stream).toHaveBeenCalledTimes(1)
    expect(api.draftMessage.value).toBe('')
    expect(api.attachments.value).toEqual([])
    expect(api.savedDrafts.value).toEqual([])
    expect(revoke).toHaveBeenCalledTimes(2)
    expect(sessionDetail.value?.messages).toHaveLength(2)
    expect(sessionDetail.value?.messages[0]).toMatchObject(question)
    expect(sessionDetail.value?.messages[1]).toMatchObject({
      messageType: 'ERROR', replyToMessageId: question.id, contentText: expect.stringContaining('回复正文')
    })
    expect(api.liveAnnouncement.value).toContain('回复正文')
    stream.mockImplementationOnce(async options => {
      options.onEvent({ type: 'done', reply: {
        sessionId: 9, userMessage: question, toolCalls: [], usedMemories: [],
        assistantMessage: { id: 33, role: 'ASSISTANT', replyToMessageId: question.id, contentText: '重试成功' }
      } })
    })
    await api.regenerateMessage(question)
    expect(stream.mock.calls[1][0].data).toMatchObject({ regenerateFromMessageId: question.id, materialIds: [8, 4] })
    expect(sessionDetail.value?.messages.filter(message => message.role === 'USER')).toHaveLength(1)
  })

  it('已确认用户消息后断开，保留已发记录与失败提示，不覆盖下一轮输入和附件', async () => {
    const { api, sessionDetail } = setup()
    stream.mockImplementation(async (options) => {
      options.onEvent({ type: 'session', sessionId: 9, userMessage })
      api.draftMessage.value = '下一轮'
      api.attachments.value = [file(11)]
      throw new Error('连接中断')
    })
    await api.sendMessage()
    expect(sessionDetail.value?.messages[0]).toMatchObject(userMessage)
    expect(sessionDetail.value?.messages[1].contentText).toContain('连接中断')
    expect(api.draftMessage.value).toBe('下一轮')
    expect(api.attachments.value).toEqual([file(11)])
    api.swapSavedDraft()
    expect(api.draftMessage.value).toBe(' 对比 ')
    expect(api.attachments.value).toEqual([file(8), file(4)])
    api.swapSavedDraft()
    expect(api.draftMessage.value).toBe('下一轮')
    api.discardSavedDraft()
    expect(revoke).toHaveBeenCalledTimes(2)
  })

  it('成功后会话列表刷新失败，不恢复已发内容', async () => {
    const { api, loadSessionPage } = setup()
    stream.mockImplementation(async (options) => done(options))
    loadSessionPage.mockRejectedValue(new Error('列表异常'))
    await api.sendMessage()
    expect(api.draftMessage.value).toBe('')
    expect(api.attachments.value).toHaveLength(0)
    expect(revoke).toHaveBeenCalledTimes(2)
  })

  it('阻止静默漏掉失败附件，移除后单附件沿用资料上下文', async () => {
    const { api } = setup()
    api.attachments.value[0].status = 'error'
    await api.sendMessage()
    expect(stream).not.toHaveBeenCalled()
    api.removeAttachment('8')
    await api.sendMessage()
    expect(stream.mock.calls[0][0].data).toMatchObject({ materialIds: [4], materialId: 4, contextType: 'MATERIAL' })
  })

  it('切换账号后迟到的旧流不能恢复草稿或改写新对话', async () => {
    const { api, sessionDetail } = setup()
    stream.mockImplementation(async (options) => {
      api.resetStreamState()
      sessionDetail.value = null
      api.draftMessage.value = '新用户'
      done(options)
    })
    await api.sendMessage()
    expect(api.draftMessage.value).toBe('新用户')
    expect(api.savedDrafts.value).toHaveLength(0)
    expect(api.attachments.value).toHaveLength(0)
    expect(sessionDetail.value).toBeNull()
    expect(revoke).toHaveBeenCalledTimes(2)
  })
})
