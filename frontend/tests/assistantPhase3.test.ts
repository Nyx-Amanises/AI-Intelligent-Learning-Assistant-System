import { flushPromises, mount } from '@vue/test-utils'
import { defineComponent, ref } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { AssistantSessionDetail, AssistantStreamEvent } from '@/api/modules/assistant'
import AssistantComposer from '@/components/assistant/AssistantComposer.vue'
import AssistantMessageTurn from '@/components/assistant/AssistantMessageTurn.vue'
import { useAssistantStream } from '@/composables/useAssistantStream'

const mocks = vi.hoisted(() => ({
  streamApi: vi.fn(),
  msgSuccess: vi.fn(),
  msgWarning: vi.fn(),
  msgError: vi.fn()
}))

vi.mock('element-plus', () => ({
  ElMessage: {
    success: mocks.msgSuccess,
    warning: mocks.msgWarning,
    error: mocks.msgError,
    info: vi.fn()
  }
}))

vi.mock('@/api/modules/assistant', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/modules/assistant')>()
  return {
    ...actual,
    streamAssistantMessageApi: mocks.streamApi
  }
})

type SpeechCtorHolder = {
  SpeechRecognition?: new () => FakeRecognition
  webkitSpeechRecognition?: new () => FakeRecognition
}

class FakeRecognition {
  static instances: FakeRecognition[] = []
  lang = ''
  interimResults = false
  continuous = false
  onresult: ((event: { results: ArrayLike<{ 0?: { transcript: string }; length: number }> }) => void) | null = null
  onerror: ((event: { error?: string }) => void) | null = null
  onend: (() => void) | null = null
  start = vi.fn()
  stop = vi.fn(() => {
    this.onend?.()
  })

  constructor() {
    FakeRecognition.instances.push(this)
  }
}

beforeEach(() => {
  FakeRecognition.instances = []
  mocks.streamApi.mockReset()
  mocks.msgWarning.mockReset()
  mocks.msgError.mockReset()
})

afterEach(() => {
  const host = window as unknown as SpeechCtorHolder
  delete host.SpeechRecognition
  delete host.webkitSpeechRecognition
})

describe('AssistantMessageTurn 工具步骤实时轨迹与折叠', () => {
  it('流式阶段自动展开并展示 RUNNING 状态与补调标签，完成后自动收起且可手动展开', async () => {
    const wrapper = mount(AssistantMessageTurn, {
      global: {
        stubs: { RouterLink: { template: '<a><slot /></a>' } }
      },
      props: {
        message: {
          id: -101,
          role: 'ASSISTANT',
          contentText: '',
          toolSteps: [
            {
              stepId: 'r0-plan',
              toolName: 'plan',
              label: '分析问题与规划步骤',
              status: 'SUCCESS',
              detail: '已识别为：资料问答',
              round: 0
            },
            {
              stepId: 'r1-rag',
              toolName: 'rag.retrieve',
              label: '检索资料片段',
              status: 'EMPTY',
              detail: '未命中相关片段',
              round: 1
            },
            {
              stepId: 'r2-res',
              toolName: 'study_resource.recommend',
              label: '搜索公共资源库',
              status: 'RUNNING',
              detail: '正在执行…',
              round: 2
            }
          ]
        },
        streaming: true,
        toolCalls: [],
        memories: []
      }
    })

    // 对标 Gemini：默认收起，顶部单行摘要实时展示当前运行步骤
    expect(wrapper.get('.assistant-steps__toggle').attributes('aria-expanded')).toBe('false')
    expect(wrapper.find('.assistant-steps__summary').text()).toContain('搜索公共资源库')
    expect(wrapper.find('.assistant-steps__spinner').exists()).toBe(true)

    // 点击展开可查看完整步骤与补调标签
    await wrapper.get('.assistant-steps__toggle').trigger('click')
    expect(wrapper.get('.assistant-steps__toggle').attributes('aria-expanded')).toBe('true')
    expect(wrapper.find('.assistant-steps__list').attributes('style') || '').not.toContain('display: none')
    expect(wrapper.find('.assistant-steps__round').text()).toBe('补调')

    await wrapper.setProps({
      streaming: false,
      message: {
        id: 201,
        role: 'ASSISTANT',
        contentText: '已经帮你补充检索到 2 份教材。',
        toolSteps: [
          {
            stepId: 'r0-plan',
            toolName: 'plan',
            label: '分析问题与规划步骤',
            status: 'SUCCESS',
            detail: '已识别为：资料问答',
            round: 0
          },
          {
            stepId: 'r1-rag',
            toolName: 'rag.retrieve',
            label: '检索资料片段',
            status: 'EMPTY',
            detail: '未命中相关片段',
            round: 1
          },
          {
            stepId: 'r2-res',
            toolName: 'study_resource.recommend',
            label: '搜索公共资源库',
            status: 'SUCCESS',
            detail: '已找到 2 份教材',
            round: 2
          }
        ]
      }
    })

    expect(wrapper.find('.assistant-steps__summary').text()).toBe('已完成 3 个查询步骤')
    // 切换为持久化消息 ID 后自动恢复默认收起，再次点击可展开查看
    expect(wrapper.get('.assistant-steps__toggle').attributes('aria-expanded')).toBe('false')
    expect(wrapper.find('.assistant-steps__list').attributes('style')).toContain('display: none')

    await wrapper.get('.assistant-steps__toggle').trigger('click')
    expect(wrapper.get('.assistant-steps__toggle').attributes('aria-expanded')).toBe('true')
    expect(wrapper.find('.assistant-steps__list').attributes('style') || '').not.toContain('display: none')
    wrapper.unmount()
  })
})

describe('AssistantComposer 语音输入与流式插话 Steer', () => {
  it('不支持 SpeechRecognition 时隐藏麦克风按钮，支持时可切换识别并回填文本', async () => {
    const unsupported = mount(AssistantComposer, {
      props: { modelValue: '' }
    })
    expect(unsupported.find('.composer-mic-btn').exists()).toBe(false)
    unsupported.unmount()

    const host = window as unknown as SpeechCtorHolder
    host.SpeechRecognition = FakeRecognition

    const wrapper = mount(AssistantComposer, {
      props: { modelValue: '请解释' }
    })
    await flushPromises()
    const micBtn = wrapper.get('.composer-mic-btn')
    await micBtn.trigger('click')

    expect(FakeRecognition.instances).toHaveLength(1)
    const instance = FakeRecognition.instances[0]
    expect(instance.lang).toBe('zh-CN')
    expect(instance.start).toHaveBeenCalledTimes(1)
    expect(micBtn.classes()).toContain('is-listening')

    instance.onresult?.({
      results: [{ length: 1, 0: { transcript: '牛顿第二定律' } }]
    })
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual(['请解释 牛顿第二定律'])

    await micBtn.trigger('click')
    expect(instance.stop).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })

  it('生成中允许输入新要求并通过回车或引导按钮触发 steer 事件', async () => {
    const wrapper = mount(AssistantComposer, {
      props: {
        modelValue: '改成用 Python 举例子',
        variant: 'dock',
        sending: true
      }
    })

    const textarea = wrapper.get('textarea')
    expect(textarea.attributes('placeholder')).toBe('输入新要求以立即切换引导…')
    expect(wrapper.find('button[aria-label="停止生成"]').exists()).toBe(true)

    const steerBtn = wrapper.get('button[aria-label="发送新引导"]')
    await steerBtn.trigger('click')
    expect(wrapper.emitted('steer')).toHaveLength(1)
    expect(wrapper.emitted('send')).toBeUndefined()

    await textarea.trigger('keydown', { key: 'Enter', shiftKey: false })
    expect(wrapper.emitted('steer')).toHaveLength(2)
    wrapper.unmount()
  })
})

describe('useAssistantStream tool_step 归并与 steerMessage 竞态保护', () => {
  it('upsert tool_step 并保留到最终助手消息，且旧流 abort 不会覆盖新流状态', async () => {
    let firstReject: ((reason?: unknown) => void) | null = null
    let secondEmit: ((event: AssistantStreamEvent) => void) | null = null
    let secondResolve: (() => void) | null = null
    let callCount = 0

    mocks.streamApi.mockImplementation((opts: { onEvent: (e: AssistantStreamEvent) => void; signal?: AbortSignal }) => {
      callCount++
      if (callCount === 1) {
        opts.onEvent({ type: 'session', sessionId: 9, sessionTitle: '测试会话' })
        opts.onEvent({
          type: 'tool_step',
          stepId: 'r1-rag',
          toolName: 'rag.retrieve',
          label: '检索资料片段',
          status: 'RUNNING',
          detail: '正在执行…',
          round: 1
        })
        opts.onEvent({
          type: 'tool_step',
          stepId: 'r1-rag',
          toolName: 'rag.retrieve',
          label: '检索资料片段',
          status: 'SUCCESS',
          detail: '命中 3 条片段',
          round: 1
        })
        opts.onEvent({ type: 'delta', delta: '旧回复片段' })
        return new Promise<void>((_, reject) => {
          firstReject = reject
        })
      }
      secondEmit = opts.onEvent
      return new Promise<void>((resolve) => {
        secondResolve = resolve
      })
    })

    const sessionDetail = ref<AssistantSessionDetail | null>({
      id: 9,
      title: '测试会话',
      messages: [],
      recentToolCalls: []
    })
    const activeSessionId = ref<number | null>(9)
    let streamApi!: ReturnType<typeof useAssistantStream>

    const Host = defineComponent({
      setup() {
        streamApi = useAssistantStream({
          sessionDetail,
          activeSessionId,
          sessionPage: { current: 1 },
          loadSessionPage: vi.fn().mockResolvedValue(undefined),
          loadSessionDetail: vi.fn().mockResolvedValue(undefined),
          createSession: vi.fn().mockResolvedValue(sessionDetail.value),
          shouldBindCurrentPage: () => false,
          requestScroll: () => {}
        })
        return () => null
      }
    })
    const wrapper = mount(Host)

    streamApi.draftMessage.value = '先讲概念'
    const firstPromise = streamApi.sendMessage()
    await flushPromises()
    expect(streamApi.sendingMessage.value).toBe(true)

    const firstAssistant = sessionDetail.value?.messages.find((m) => m.role === 'ASSISTANT')
    expect(firstAssistant?.toolSteps).toHaveLength(1)
    expect(firstAssistant?.toolSteps?.[0].status).toBe('SUCCESS')
    expect(firstAssistant?.toolSteps?.[0].detail).toBe('命中 3 条片段')

    // 流式过程中发起 steer，随后让旧请求异步抛 AbortError
    const steerPromise = streamApi.steerMessage('直接给我 Python 代码')
    await flushPromises()
    const abortErr = Object.assign(new Error('Aborted'), { name: 'AbortError' })
    firstReject?.(abortErr)
    await firstPromise
    await flushPromises()

    // 新流状态不应被旧流 finally 清空
    expect(streamApi.sendingMessage.value).toBe(true)
    expect(streamApi.pendingTurn.value).not.toBeNull()

    secondEmit?.({ type: 'session', sessionId: 9, sessionTitle: '测试会话' })
    secondEmit?.({
      type: 'tool_step',
      stepId: 'r0-plan',
      toolName: 'plan',
      label: '分析问题与规划步骤',
      status: 'SUCCESS',
      detail: '已识别为：综合对话',
      round: 0
    })
    secondEmit?.({
      type: 'done',
      reply: {
        sessionId: 9,
        sessionTitle: '测试会话',
        userMessage: { id: 301, role: 'USER', contentText: '直接给我 Python 代码' },
        assistantMessage: { id: 302, role: 'ASSISTANT', contentText: 'print("hello")' },
        toolCalls: [],
        usedMemories: []
      }
    })
    secondResolve?.()
    await steerPromise
    await flushPromises()

    expect(streamApi.sendingMessage.value).toBe(false)
    const savedAssistant = sessionDetail.value?.messages.find((m) => m.id === 302)
    expect(savedAssistant?.toolSteps).toHaveLength(1)
    expect(savedAssistant?.toolSteps?.[0].stepId).toBe('r0-plan')
    wrapper.unmount()
  })
})
