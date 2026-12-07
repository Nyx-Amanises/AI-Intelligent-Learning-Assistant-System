import { describe, expect, it } from 'vitest'
import { createTypewriterQueue, extractMessageThinking } from '@/utils/assistantTypewriter'

describe('assistantTypewriter', () => {
  it('emits text smoothly preserving unicode codepoints and drains cleanly', async () => {
    const chunks: string[] = []
    const queue = createTypewriterQueue({
      frameIntervalMs: 0,
      onEmit: (chunk) => chunks.push(chunk)
    })

    queue.push('你好🚀世界')
    await queue.drain()

    expect(chunks.join('')).toBe('你好🚀世界')
    expect(chunks.length).toBeGreaterThanOrEqual(4)
    expect(queue.pendingLength).toBe(0)
  })

  it('never deadlocks when frameIntervalMs exceeds requestAnimationFrame cadence', async () => {
    const chunks: string[] = []
    const queue = createTypewriterQueue({
      frameIntervalMs: 25,
      onEmit: (chunk) => chunks.push(chunk)
    })

    queue.push('你好！我是你的智能学习助手，可以帮你解答课程问题。')
    await queue.drain()

    expect(chunks.join('')).toBe('你好！我是你的智能学习助手，可以帮你解答课程问题。')
    expect(queue.pendingLength).toBe(0)
  })

  it('stops emitting immediately when cancelled', () => {
    const chunks: string[] = []
    const queue = createTypewriterQueue({
      frameIntervalMs: 50,
      onEmit: (chunk) => chunks.push(chunk)
    })

    queue.push('这是一段很长的测试输出文本，取消后不应继续吐字。')
    queue.cancel()

    expect(queue.pendingLength).toBe(0)
    expect(chunks.join('').length).toBeLessThan(10)
  })

  it('extracts persisted thinking text and duration from reasoningJson', () => {
    const info = extractMessageThinking({
      id: 1,
      role: 'ASSISTANT',
      reasoningJson: JSON.stringify({
        interactionMode: 'STUDY_QA',
        thinkingText: '1. 分析问题\n2. 检索知识点',
        thinkingDurationMs: 2400
      })
    })

    expect(info).toEqual({
      text: '1. 分析问题\n2. 检索知识点',
      durationMs: 2400
    })
  })
})
