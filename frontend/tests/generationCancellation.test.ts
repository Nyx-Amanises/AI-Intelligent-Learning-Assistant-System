import { effectScope } from 'vue'
import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { useGenerationCancellation } from '@/composables/useGenerationCancellation'

const api = vi.hoisted(() => ({
  cancel: vi.fn(), wait: vi.fn(), confirm: vi.fn(), error: vi.fn(), success: vi.fn()
}))
vi.mock('element-plus', () => ({
  ElMessageBox: { confirm: api.confirm }, ElMessage: { error: api.error, success: api.success }
}))
vi.mock('@/api/modules/ai', () => ({ cancelAiTaskApi: api.cancel, waitAiTaskApi: api.wait }))

let scope = effectScope()
const task = { id: 48, taskType: 'SUMMARY', status: 'CANCELLED' }
const result = (data: unknown) => ({ data: { data } })
const setup = (onCancelled = vi.fn()) => scope.run(() => useGenerationCancellation(onCancelled))!

beforeEach(() => {
  scope = effectScope()
  vi.resetAllMocks()
  localStorage.clear()
  api.cancel.mockResolvedValue(result(task))
  api.confirm.mockResolvedValue('confirm')
})
afterEach(() => {
  scope.stop()
  localStorage.clear()
})

describe('总结和出题任务取消', () => {
  it('同一任务多处操作只提交一次，服务器确认后终止轮询并忽略旧响应', async () => {
    const update = vi.fn()
    const progress = vi.fn()
    const page = setup(update)
    const topbar = setup()
    let finish!: (value: unknown) => void
    api.wait.mockReturnValue(new Promise(resolve => { finish = resolve }))
    const waiting = page.waitForGeneration(48, progress)
    const pending = topbar.cancelGeneration(48, 'SUMMARY')
    await page.cancelGeneration(48, 'SUMMARY')
    await pending
    expect(api.confirm).toHaveBeenCalledOnce()
    expect(api.confirm.mock.calls[0][0]).toContain('计费')
    expect(api.cancel).toHaveBeenCalledOnce()
    expect(api.cancel).toHaveBeenCalledWith(48)
    expect(update).toHaveBeenCalledWith(task)
    expect(api.wait.mock.calls[0][2].aborted).toBe(true)
    finish(result({ ...task, status: 'RUNNING' }))
    expect(await waiting).toBeNull()
    expect(progress).not.toHaveBeenCalled()
  })

  it('同一资料的其他任务取消不影响当前轮询', async () => {
    const page = setup()
    api.wait.mockResolvedValue(result({ ...task, id: 49, status: 'SUCCESS' }))
    const current = page.waitForGeneration(49, vi.fn())
    await page.cancelGeneration(48, 'SUMMARY')
    expect((await current)?.status).toBe('SUCCESS')
    expect(api.wait.mock.calls[0][2].aborted).toBe(false)
  })

  it('撤销确认、非确认动作、换号或离开页面均不提交', async () => {
    const page = setup()
    api.confirm.mockRejectedValueOnce('cancel').mockResolvedValueOnce('close')
    await page.cancelGeneration(48, 'SUMMARY')
    await page.cancelGeneration(48, 'SUMMARY')
    const switched = page.cancelGeneration(48, 'SUMMARY')
    localStorage.setItem('token', 'another-account')
    await switched
    const leaving = page.cancelGeneration(48, 'SUMMARY')
    scope.stop()
    await leaving
    expect(api.cancel).not.toHaveBeenCalled()
  })

  it('失败或响应不属于该题集任务时允许重试，成功后解除等待', async () => {
    const change = vi.fn()
    const page = setup(change)
    api.cancel.mockRejectedValueOnce(new Error('服务暂不可用')).mockResolvedValueOnce(result(task))
    await page.cancelGeneration(48, 'QUESTION_GENERATE')
    await page.cancelGeneration(48, 'QUESTION_GENERATE')
    expect(change).not.toHaveBeenCalled()
    expect(api.error).toHaveBeenCalledTimes(2)
    api.cancel.mockResolvedValueOnce(result({ ...task, taskType: 'QUESTION_GENERATE' }))
    await page.cancelGeneration(48, 'QUESTION_GENERATE')
    await flushPromises()
    expect(change).toHaveBeenCalledOnce()
    expect(page.cancellingId.value).toBeNull()
  })
})
