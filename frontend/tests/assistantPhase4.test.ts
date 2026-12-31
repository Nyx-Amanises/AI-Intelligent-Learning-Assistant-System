import { mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ElMessage } from 'element-plus'
import AssistantMessageTurn from '@/components/assistant/AssistantMessageTurn.vue'
import { toSpeakableText } from '@/utils/assistantSpeech'
import { extractMessageToolSteps, extractMessageTotalDurationMs, formatDurationText } from '@/utils/assistantTypewriter'

vi.mock('element-plus', () => ({
  ElMessage: {
    success: vi.fn(),
    warning: vi.fn(),
    error: vi.fn(),
    info: vi.fn()
  }
}))

class FakeUtterance {
  text: string
  lang = ''
  rate = 1
  voice: SpeechSynthesisVoice | null = null
  onstart: (() => void) | null = null
  onend: (() => void) | null = null
  onerror: ((event: { error: string }) => void) | null = null

  constructor(text: string) {
    this.text = text
  }
}

let spokenUtterances: FakeUtterance[] = []
let cancelSpy: ReturnType<typeof vi.fn>
let speakSpy: ReturnType<typeof vi.fn>

beforeEach(() => {
  vi.clearAllMocks()
  spokenUtterances = []
  cancelSpy = vi.fn()
  speakSpy = vi.fn((u: FakeUtterance) => {
    spokenUtterances.push(u)
  })
})

afterEach(() => {
  vi.useRealTimers()
  vi.restoreAllMocks()
  delete (window as unknown as Record<string, unknown>).speechSynthesis
  delete (window as unknown as Record<string, unknown>).SpeechSynthesisUtterance
})

describe('toSpeakableText 与 reasoningJson 恢复工具', () => {
  it('清洗 Markdown、ui:* 交互卡片、mermaid 与代码块后再交给 TTS', () => {
    const raw = [
      '## 核心结论',
      '',
      '点击下方按钮：',
      '```ui:action',
      '{"title":"每日打卡","actionType":"checkin"}',
      '```',
      '```mermaid',
      'graph LR',
      '  A-->B',
      '```',
      '查看 [资料库](/materials) 并计算 $$E=mc^2$$ 与 `x+1`。'
    ].join('\n')

    const cleaned = toSpeakableText(raw)
    expect(cleaned).toContain('核心结论')
    expect(cleaned).toContain('点击下方按钮')
    expect(cleaned).toContain('查看 资料库')
    expect(cleaned).not.toContain('ui:action')
    expect(cleaned).not.toContain('graph LR')
    expect(cleaned).toContain('数学公式')
    expect(cleaned).toContain('x+1')
  })

  it('从 reasoningJson 恢复 toolSteps 和 totalDurationMs 并格式化耗时', () => {
    const msg = {
      id: 77,
      role: 'ASSISTANT',
      reasoningJson: JSON.stringify({
        totalDurationMs: 2450,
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
            stepId: 'r2-res',
            toolName: 'study_resource.recommend',
            label: '搜索公共资源库',
            status: 'SUCCESS',
            detail: '找到 2 份教材',
            round: 2
          }
        ]
      })
    }

    expect(extractMessageTotalDurationMs(msg)).toBe(2450)
    expect(formatDurationText(2450)).toBe('2.5 秒')
    expect(formatDurationText(600)).toBe('不足 1 秒')
    expect(formatDurationText(12400)).toBe('12 秒')
    expect(extractMessageToolSteps(msg)).toHaveLength(2)
    expect(extractMessageToolSteps(msg)[1].round).toBe(2)
  })
})

describe('AssistantMessageTurn 持久化步骤条、总耗时与 TTS 朗读', () => {
  const mountReply = () => mount(AssistantMessageTurn, {
    global: { stubs: { RouterLink: true, LearningNoteContent: true } },
    props: { message: { id: 90, role: 'ASSISTANT', contentText: '测试内容' }, streaming: false, toolCalls: [], memories: [] }
  })

  it('复制成功明确提示，连续复制时旧计时器不清空新状态，失败不显示成功', async () => {
    vi.useFakeTimers()
    const copy = vi.spyOn(navigator.clipboard, 'writeText').mockResolvedValue(undefined)
    const wrapper = mountReply()
    try {
      await wrapper.get('[aria-label="复制回复"]').trigger('click')
      expect(copy).toHaveBeenCalledWith('测试内容')
      expect(ElMessage.success).toHaveBeenCalledWith('回复已复制')
      await vi.advanceTimersByTimeAsync(1000)
      await wrapper.get('[aria-label="已复制"]').trigger('click')
      await vi.advanceTimersByTimeAsync(1000)
      expect(wrapper.find('[aria-label="已复制"]').exists()).toBe(true)
      copy.mockRejectedValueOnce(new Error('denied'))
      await wrapper.get('[aria-label="已复制"]').trigger('click')
      await wrapper.vm.$nextTick()
      expect(wrapper.find('[aria-label="复制回复"]').exists()).toBe(true)
      expect(ElMessage.warning).toHaveBeenCalledWith(expect.stringContaining('剪贴板权限'))
      expect(ElMessage.success).toHaveBeenCalledTimes(2)
    } finally {
      wrapper.unmount()
    }
  })

  it('朗读异步失败和无响应会提示，用户停止后忽略旧回调', async () => {
    vi.useFakeTimers()
    Object.defineProperty(window, 'SpeechSynthesisUtterance', { configurable: true, value: FakeUtterance })
    Object.defineProperty(window, 'speechSynthesis', { configurable: true, value: { speak: speakSpy, cancel: cancelSpy } })
    const wrapper = mountReply()
    try {
      await wrapper.vm.$nextTick()
      await wrapper.get('[aria-label="朗读回复"]').trigger('click')
      expect(wrapper.text()).toContain('准备朗读')
      spokenUtterances[0].onerror?.({ error: 'language-unavailable' })
      await wrapper.vm.$nextTick()
      expect(ElMessage.warning).toHaveBeenCalledWith(expect.stringContaining('中文语音'))
      await wrapper.get('[aria-label="朗读回复"]').trigger('click')
      await vi.advanceTimersByTimeAsync(8000)
      expect(ElMessage.warning).toHaveBeenCalledWith(expect.stringContaining('朗读未响应'))
      await wrapper.get('[aria-label="朗读回复"]').trigger('click')
      await wrapper.get('[aria-label="停止朗读"]').trigger('click')
      spokenUtterances[2].onerror?.({ error: 'audio-busy' })
      await vi.advanceTimersByTimeAsync(8000)
      expect(ElMessage.warning).toHaveBeenCalledTimes(2)
      expect(wrapper.find('[aria-label="朗读回复"]').exists()).toBe(true)
    } finally {
      wrapper.unmount()
    }
  })

  it('刷新后无内存 toolSteps 也能展示折叠步骤条和总耗时标签，并支持 TTS 朗读切换', async () => {
    Object.defineProperty(window, 'SpeechSynthesisUtterance', {
      configurable: true,
      writable: true,
      value: FakeUtterance
    })
    Object.defineProperty(window, 'speechSynthesis', {
      configurable: true,
      writable: true,
      value: {
        speak: speakSpy,
        cancel: cancelSpy,
        getVoices: () => [{ lang: 'zh-CN', localService: true } as SpeechSynthesisVoice]
      }
    })

    const wrapper = mount(AssistantMessageTurn, {
      global: {
        stubs: { RouterLink: { template: '<a><slot /></a>' } }
      },
      props: {
        message: {
          id: 88,
          role: 'ASSISTANT',
          contentText: '牛顿第二定律表明 **F=ma**。',
          reasoningJson: JSON.stringify({
            totalDurationMs: 3200,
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
                stepId: 'r2-res',
                toolName: 'study_resource.recommend',
                label: '搜索公共资源库',
                status: 'SUCCESS',
                detail: '找到 1 份讲义',
                round: 2
              }
            ]
          }),
          createdAt: '2026-12-22T04:40:00Z'
        },
        streaming: false,
        toolCalls: [],
        memories: []
      }
    })

    await wrapper.vm.$nextTick()
    // 对标 Gemini：已移除 AI 助教头像头栏与「已深度思考」胶囊，仅保留默认收起的极简步骤摘要
    expect(wrapper.find('.assistant-turn__meta').exists()).toBe(false)
    expect(wrapper.find('.assistant-reasoning').exists()).toBe(false)
    expect(wrapper.find('.assistant-steps__summary').text()).toBe('已完成分析问题与规划步骤与搜索公共资源库')
    expect(wrapper.get('.assistant-steps__toggle').attributes('aria-expanded')).toBe('false')

    const speakBtn = wrapper.get('button[aria-label="朗读回复"]')
    await speakBtn.trigger('click')
    expect(speakSpy).toHaveBeenCalledTimes(1)
    expect(spokenUtterances[0].text).toBe('牛顿第二定律表明 F=ma。')
    expect(spokenUtterances[0].lang).toBe('zh-CN')
    expect(wrapper.get('button[aria-label="停止朗读"]').classes()).toContain('is-speaking')
    spokenUtterances[0].onstart?.()
    await wrapper.vm.$nextTick()
    expect(wrapper.text()).toContain('正在朗读')

    // 模拟播放完毕恢复图标状态
    spokenUtterances[0].onend?.()
    await wrapper.vm.$nextTick()
    expect(wrapper.find('button[aria-label="朗读回复"]').exists()).toBe(true)

    wrapper.unmount()
  })
})
