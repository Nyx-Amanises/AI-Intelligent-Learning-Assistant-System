import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import AssistantMessageTurn from '@/components/assistant/AssistantMessageTurn.vue'
import AssistantThread from '@/components/assistant/AssistantThread.vue'
import LearningNoteContent from '@/components/LearningNoteContent.vue'
import { buildUiStateKey, clearUiState, readUiState, writeUiState } from '@/utils/assistantUiState'

const mocks = vi.hoisted(() => ({
  submitCheckin: vi.fn(),
  msgSuccess: vi.fn(),
  msgError: vi.fn()
}))

vi.mock('element-plus', () => ({
  ElMessage: {
    success: mocks.msgSuccess,
    error: mocks.msgError,
    warning: vi.fn(),
    info: vi.fn()
  }
}))

vi.mock('@/api/modules/checkin', () => ({
  submitDailyCheckinApi: mocks.submitCheckin
}))

vi.mock('@/api/modules/resource', () => ({
  importResourceApi: vi.fn()
}))

vi.mock('mermaid', () => ({
  default: {
    initialize: vi.fn(),
    render: vi.fn().mockResolvedValue({ svg: '<svg class="mock-mermaid"></svg>' })
  }
}))

beforeEach(() => {
  window.localStorage.clear()
  mocks.submitCheckin.mockResolvedValue({
    data: { data: { checkedInToday: true, currentStreak: 6, longestStreak: 10, totalDays: 20 } }
  })
})

describe('助手回复的原始问题', () => {
  it('上翻时保持首条可见消息的位置，加载和出错时停止自动请求，重试后恢复父消息', async () => {
    const latest = { id: 31, role: 'ASSISTANT', replyToMessageId: 30, contentText: '回复' }
    const wrapper = mount(AssistantThread, {
      props: {
        sessionId: 1, streamingMessageId: null, relatedToolCalls: new Map(), memoryMap: {},
        quickPrompts: [], busy: false, action: null, actionLoading: false, actionError: '', actionBusy: null,
        messages: [latest], hasMoreMessages: true
      },
      global: { stubs: { AssistantMessageTurn: true } }
    })
    await flushPromises()
    const scroll = wrapper.get('.assistant-thread')
    const element = scroll.element as HTMLElement
    Object.defineProperties(element, { scrollHeight: { value: 1700 }, clientHeight: { value: 400 } })
    element.scrollTop = 30
    await scroll.trigger('scroll')
    expect(wrapper.emitted('loadEarlier')).toHaveLength(1)
    expect(wrapper.findComponent(AssistantMessageTurn).props('canRegenerate')).toBe(false)
    await wrapper.setProps({ loadingHistory: true })
    expect(wrapper.get('.assistant-thread__history button').attributes('disabled')).toBeDefined()
    await scroll.trigger('scroll')
    await wrapper.setProps({ loadingHistory: false, historyError: '加载失败' })
    await scroll.trigger('scroll')
    expect(wrapper.get('[role="alert"]').text()).toBe('加载失败')
    expect(wrapper.emitted('loadEarlier')).toHaveLength(1)
    await wrapper.get('.assistant-thread__history button').trigger('click')
    expect(wrapper.emitted('loadEarlier')).toHaveLength(2)
    const anchor = wrapper.get('[data-message-id="31"]').element
    vi.spyOn(anchor, 'getBoundingClientRect').mockImplementation(() =>
      ({ top: wrapper.find('[data-message-id="30"]').exists() ? 565 : 65 } as DOMRect))
    await wrapper.setProps({
      hasMoreMessages: false, historyError: '',
      messages: [{ id: 30, role: 'USER', contentText: '原问题' }, latest]
    })
    await flushPromises()
    expect(element.scrollTop).toBe(530)
    expect(wrapper.find('.assistant-thread__history').exists()).toBe(false)
    expect(wrapper.findAllComponents(AssistantMessageTurn)[1].props('canRegenerate')).toBe(true)
    wrapper.unmount()
  })

  it('回复交错时按父消息编号重发，加载范围外的问题不能借用临近消息', async () => {
    const parent = { id: 11, role: 'USER', contentText: '原问题' }
    const wrapper = mount(AssistantThread, {
      props: {
        sessionId: 1, streamingMessageId: null, relatedToolCalls: new Map(), memoryMap: {},
        quickPrompts: [], busy: false, action: null, actionLoading: false, actionError: '', actionBusy: null,
        messages: [
          parent, { id: 12, role: 'USER', contentText: '另一个问题' },
          { id: 13, role: 'ASSISTANT', replyToMessageId: 11, contentText: '回复' },
          { id: 14, role: 'ASSISTANT', replyToMessageId: 7, contentText: '早先的回复' }
        ]
      },
      global: { stubs: { AssistantMessageTurn: true } }
    })
    const turns = wrapper.findAllComponents(AssistantMessageTurn)
    expect(turns[2].props('canRegenerate')).toBe(true)
    expect(turns[3].props('canRegenerate')).toBe(false)
    turns[2].vm.$emit('regenerate')
    turns[3].vm.$emit('regenerate')
    await flushPromises()
    expect(wrapper.emitted('regenerate')).toEqual([[parent]])
    wrapper.unmount()
  })
})

describe('assistantUiState 持久化键与读写', () => {
  it('忽略临时负 ID 并支持稳定哈希读写与清理', () => {
    expect(buildUiStateKey(-1, 'quiz', 'abc')).toBeNull()
    expect(buildUiStateKey(null, 'quiz', 'abc')).toBeNull()
    const key1 = buildUiStateKey(42, 'quiz', 'abc')
    const key2 = buildUiStateKey(42, 'quiz', 'abc')
    expect(key1).toBeTruthy()
    expect(key1).toBe(key2)

    writeUiState(key1, { pickedQuizIndex: 1 })
    expect(readUiState<{ pickedQuizIndex: number }>(key1)).toEqual({ pickedQuizIndex: 1 })
    clearUiState(key1)
    expect(readUiState(key1)).toBeNull()
  })
})

describe('LearningNoteContent 持久化卡片状态、followUpPrompt、公式与 Mermaid', () => {
  it('跨重新挂载保留 ui:quiz、ui:steps 与 ui:action 状态，并在打卡完成后展示继续引导按钮', async () => {
    const markdown = [
      '```ui:quiz',
      '{"title":"小测","question":"1+1=?","options":["1","2"],"answerIndex":1}',
      '```',
      '```ui:steps',
      '{"title":"复习步骤","steps":[{"title":"读讲义"},{"title":"做习题"}]}',
      '```',
      '```ui:action',
      '{"title":"每日打卡","description":"记录学习","icon":"flame","buttonLabel":"打卡","actionType":"checkin","followUpPrompt":"已打卡，帮我安排今日复习","followUpLabel":"继续安排复习"}',
      '```'
    ].join('\n\n')

    const first = mount(LearningNoteContent, { props: { text: markdown, scopeId: 1001 } })
    await first.findAll('.gen-ui__quiz-opt')[1].trigger('click')
    await first.findAll('.gen-ui__step-check')[0].trigger('click')
    await first.find('.gen-ui__action-btn').trigger('click')
    await flushPromises()

    expect(first.text()).toContain('回答正确')
    expect(first.find('.gen-ui__meta').text()).toContain('1 / 2')
    expect(first.find('.gen-ui__followup-btn').text()).toContain('继续安排复习')
    first.unmount()

    const remounted = mount(LearningNoteContent, { props: { text: markdown, scopeId: 1001 } })
    expect(remounted.text()).toContain('回答正确')
    expect(remounted.find('.gen-ui__meta').text()).toContain('1 / 2')
    expect(remounted.find('.gen-ui__action-btn').text()).toContain('已打卡')

    await remounted.find('.gen-ui__followup-btn').trigger('click')
    expect(remounted.emitted('actionPrompt')?.[0]).toEqual(['已打卡，帮我安排今日复习'])
    expect(remounted.find('.gen-ui__followup-btn').exists()).toBe(false)
    remounted.unmount()
  })

  it('识别 LaTeX 数学公式并避开价格文本和行内代码', () => {
    const md = [
      '能量公式 $E=mc^2$ 和行内代码 `$a+b$`，价格是 $5 和 $10。',
      '',
      '$$',
      '\\int_0^1 x^2\\,dx = \\frac{1}{3}',
      '$$'
    ].join('\n')
    const wrapper = mount(LearningNoteContent, { props: { text: md } })
    const mathNodes = wrapper.findAll('.learning-note__math')
    expect(mathNodes).toHaveLength(2)
    expect(mathNodes[0].attributes('data-display')).toBe('0')
    expect(mathNodes[0].attributes('data-math')).toBe('E=mc^2')
    expect(mathNodes[1].attributes('data-display')).toBe('1')
    expect(wrapper.text()).toContain('$5 和 $10')
    expect(wrapper.find('code').text()).toBe('$a+b$')
    wrapper.unmount()
  })

  it('渲染 mermaid 流程图并在流式未闭合时展示骨架占位', async () => {
    const wrapper = mount(LearningNoteContent, {
      props: { text: '看下面流程：\n\n```mermaid\ngraph LR\n  A-->B', streaming: true }
    })
    expect(wrapper.find('.learning-note__card-skeleton').exists()).toBe(true)

    await wrapper.setProps({ text: '看下面流程：\n\n```mermaid\ngraph LR\n  A-->B\n```', streaming: false })
    await flushPromises()
    expect(wrapper.find('.mermaid-card__canvas svg.mock-mermaid').exists()).toBe(true)
    wrapper.unmount()
  })
})

describe('AssistantMessageTurn 点赞/点踩与重新生成按钮', () => {
  it('支持切换点赞、点踩及触发重新生成', async () => {
    const wrapper = mount(AssistantMessageTurn, {
      global: {
        stubs: {
          RouterLink: { template: '<a><slot /></a>' }
        }
      },
      props: {
        message: {
          id: 55,
          role: 'ASSISTANT',
          contentText: '这是一条完整的助手回复内容。',
          feedback: 'UP',
          createdAt: '2026-12-21T19:00:00Z'
        },
        streaming: false,
        toolCalls: [],
        memories: [],
        canRegenerate: true
      }
    })

    const likeBtn = wrapper.get('button[aria-label="取消点赞"]')
    const dislikeBtn = wrapper.get('button[aria-label="踩这条回复"]')
    const regenBtn = wrapper.get('button[aria-label="重新生成回复"]')

    await likeBtn.trigger('click')
    expect(wrapper.emitted('feedback')?.[0]).toEqual([null])

    await dislikeBtn.trigger('click')
    expect(wrapper.emitted('feedback')?.[1]).toEqual(['DOWN'])

    await regenBtn.trigger('click')
    expect(wrapper.emitted('regenerate')).toHaveLength(1)

    wrapper.unmount()
  })
})
