import { describe, expect, it } from 'vitest'
import { canCancelAiTask, canDeleteAiTask } from '@/utils/aiTask'

describe('任务中心操作权限', () => {
  it.each(['PENDING', 'RUNNING'])('独立 OCR 队列处于 %s 时不能取消或删除追踪记录', (status) => {
    const task = { taskType: 'PDF_OCR', status }
    expect(canCancelAiTask(task)).toBe(false)
    expect(canDeleteAiTask(task)).toBe(false)
  })

  it.each(['PRACTICE_REVIEW', 'EMBEDDING'])('%s 仅在排队时可以取消', (taskType) => {
    const pending = { taskType, status: 'PENDING' }
    const running = { taskType, status: 'RUNNING' }
    expect(canCancelAiTask(pending)).toBe(true)
    expect(canDeleteAiTask(pending)).toBe(true)
    expect(canCancelAiTask(running)).toBe(false)
    expect(canDeleteAiTask(running)).toBe(false)
  })

  it.each(['QUESTION_GENERATE', 'SUMMARY'])('%s 生成中可以取消或删除', (taskType) => {
    const task = { taskType, status: 'RUNNING' }
    expect(canCancelAiTask(task)).toBe(true)
    expect(canDeleteAiTask(task)).toBe(true)
  })

  it.each(['SUCCESS', 'FAILED', 'CANCELLED'])('任务结束后允许删除 %s 记录', (status) => {
    const task = { taskType: 'PDF_OCR', status }
    expect(canCancelAiTask(task)).toBe(false)
    expect(canDeleteAiTask(task)).toBe(true)
  })
})
