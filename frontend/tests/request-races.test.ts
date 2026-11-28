import { defineComponent, ref } from 'vue'
import { mount, flushPromises } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { useLatestRequest } from '@/composables/useLatestRequest'
import { usePolling } from '@/composables/usePolling'
import { useAutoListQuery } from '@/composables/useAutoListQuery'
import { useAssistantSessions } from '@/composables/useAssistantSessions'
import type { AssistantSessionDetail } from '@/api/modules/assistant'

const deferred = <T>() => {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

const mockGetAssistantSessionDetailApi = vi.fn()
const mockGetAssistantSessionPageApi = vi.fn()

vi.mock('@/api/modules/assistant', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/modules/assistant')>()
  return {
    ...actual,
    getAssistantSessionDetailApi: (...args: unknown[]) => mockGetAssistantSessionDetailApi(...args),
    getAssistantSessionPageApi: (...args: unknown[]) => mockGetAssistantSessionPageApi(...args)
  }
})

vi.mock('element-plus', () => ({
  ElMessage: {
    error: vi.fn(),
    success: vi.fn(),
    warning: vi.fn(),
    info: vi.fn()
  },
  ElMessageBox: {
    prompt: vi.fn(),
    confirm: vi.fn()
  }
}))

describe('请求竞态与异步控制', () => {
  it('useLatestRequest 应只接受最新请求并在 invalidate 后作废在途请求', () => {
    const tracker = useLatestRequest()
    const first = tracker.begin()
    expect(tracker.isLatest(first)).toBe(true)

    const second = tracker.begin()
    expect(tracker.isLatest(first)).toBe(false)
    expect(tracker.isLatest(second)).toBe(true)

    tracker.invalidate()
    expect(tracker.isLatest(second)).toBe(false)
  })

  it('useAssistantSessions 快速切换会话时应丢弃先发后至的旧会话响应', async () => {
    const firstResponse = deferred<{ data: { data: AssistantSessionDetail } }>()
    const secondResponse = deferred<{ data: { data: AssistantSessionDetail } }>()
    mockGetAssistantSessionDetailApi.mockImplementation((sessionId: number) =>
      sessionId === 101 ? firstResponse.promise : secondResponse.promise
    )

    const onDetailLoaded = vi.fn()
    const beforeSwitch = vi.fn()
    const afterSelect = vi.fn()
    const sessions = useAssistantSessions({
      resolveBoundPayload: () => null,
      beforeSwitch,
      isStreamingSession: () => false,
      onDetailLoaded,
      afterSelect
    })

    const selectFirst = sessions.selectSession(101)
    const selectSecond = sessions.selectSession(202)

    secondResponse.resolve({
      data: {
        data: {
          id: 202,
          title: '新会话 202',
          status: 'ACTIVE',
          messages: [],
          recentToolCalls: []
        } as AssistantSessionDetail
      }
    })
    await selectSecond

    firstResponse.resolve({
      data: {
        data: {
          id: 101,
          title: '旧会话 101',
          status: 'ACTIVE',
          messages: [],
          recentToolCalls: []
        } as AssistantSessionDetail
      }
    })
    await selectFirst

    expect(beforeSwitch).toHaveBeenCalledTimes(2)
    expect(sessions.activeSessionId.value).toBe(202)
    expect(sessions.sessionDetail.value?.title).toBe('新会话 202')
    expect(onDetailLoaded).toHaveBeenCalledTimes(1)
    expect(onDetailLoaded).toHaveBeenCalledWith(expect.objectContaining({ id: 202 }))
  })

  it('useAssistantSessions 应忽略已过期请求的异常而不弹出误导提示', async () => {
    const { ElMessage } = await import('element-plus')
    const staleFailure = deferred<never>()
    const latestSuccess = deferred<{ data: { data: AssistantSessionDetail } }>()

    mockGetAssistantSessionDetailApi.mockImplementation((sessionId: number) =>
      sessionId === 1 ? staleFailure.promise : latestSuccess.promise
    )

    const sessions = useAssistantSessions({
      resolveBoundPayload: () => null,
      beforeSwitch: vi.fn(),
      isStreamingSession: () => false,
      onDetailLoaded: vi.fn(),
      afterSelect: vi.fn()
    })

    const p1 = sessions.loadSessionDetail(1)
    const p2 = sessions.loadSessionDetail(2)

    latestSuccess.resolve({
      data: {
        data: {
          id: 2,
          title: '最新会话',
          status: 'ACTIVE',
          messages: [],
          recentToolCalls: []
        } as AssistantSessionDetail
      }
    })
    await p2

    staleFailure.reject(new Error('network timeout'))
    await p1

    expect(sessions.activeSessionId.value).toBe(2)
    expect(ElMessage.error).not.toHaveBeenCalled()
  })

  it('usePolling 在上一轮异步请求未返回前不堆积且在失活或卸载时停止', async () => {
    vi.useFakeTimers()
    const active = ref(true)
    const firstTick = deferred<void>()
    const task = vi
      .fn()
      .mockImplementationOnce(() => firstTick.promise)
      .mockResolvedValue(undefined)

    const Host = defineComponent({
      setup() {
        usePolling(active, task, 1000)
        return () => null
      }
    })

    const wrapper = mount(Host)
    await vi.advanceTimersByTimeAsync(1000)
    expect(task).toHaveBeenCalledTimes(1)

    // 第一轮仍挂起时继续推进时间，不应重复触发第二轮
    await vi.advanceTimersByTimeAsync(5000)
    expect(task).toHaveBeenCalledTimes(1)

    // 第一轮完成后才开启下一轮计时
    firstTick.resolve()
    await flushPromises()
    await vi.advanceTimersByTimeAsync(1000)
    expect(task).toHaveBeenCalledTimes(2)

    // 失活后不再轮询
    active.value = false
    await flushPromises()
    await vi.advanceTimersByTimeAsync(3000)
    expect(task).toHaveBeenCalledTimes(2)

    // 重新激活并卸载后彻底清理
    active.value = true
    await flushPromises()
    wrapper.unmount()
    await vi.advanceTimersByTimeAsync(3000)
    expect(task).toHaveBeenCalledTimes(2)
  })

  it('useAutoListQuery 防抖合并筛选变化，且 runAfterMutation 只触发一次立即查询', async () => {
    vi.useFakeTimers()
    const keyword = ref('')
    const page = ref(2)
    const query = vi.fn()

    let controller!: ReturnType<typeof useAutoListQuery>
    const Host = defineComponent({
      setup() {
        controller = useAutoListQuery([keyword, page], query, 300)
        return () => null
      }
    })
    const wrapper = mount(Host)

    keyword.value = '微'
    await flushPromises()
    await vi.advanceTimersByTimeAsync(150)
    keyword.value = '微积分'
    await flushPromises()
    await vi.advanceTimersByTimeAsync(299)
    expect(query).not.toHaveBeenCalled()

    await vi.advanceTimersByTimeAsync(1)
    expect(query).toHaveBeenCalledTimes(1)

    // 程序化重置条件时，不应触发防抖再额外查一次
    controller.runAfterMutation(() => {
      keyword.value = ''
      page.value = 1
    })
    await flushPromises()
    expect(query).toHaveBeenCalledTimes(2)

    await vi.advanceTimersByTimeAsync(1000)
    expect(query).toHaveBeenCalledTimes(2)
    wrapper.unmount()
  })
})
