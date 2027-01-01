import { mount } from '@vue/test-utils'
import { defineComponent } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import AssistantComposer from '@/components/assistant/AssistantComposer.vue'
import { useAssistantAttachments, type AssistantAttachment } from '@/composables/useAssistantAttachments'

const api = vi.hoisted(() => ({
  uploadMaterialApi: vi.fn(),
  getMaterialParseStatusApi: vi.fn(),
  parseMaterialApi: vi.fn(),
  error: vi.fn(),
  warning: vi.fn()
}))

vi.mock('@/api/modules/material', () => api)
vi.mock('element-plus', () => ({ ElMessage: { error: api.error, warning: api.warning } }))

const file = (name = '讲义.pdf') => new File(['abc'], name)
const status = (parseStatus: string, parseErrorMessage?: string) => ({
  data: { data: { parseStatus, parseErrorMessage } }
})

const mountAttachments = () => {
  let state!: ReturnType<typeof useAssistantAttachments>
  const wrapper = mount(
    defineComponent({
      setup() {
        state = useAssistantAttachments()
        return () => null
      }
    })
  )
  return { ...state, wrapper }
}

beforeEach(() => {
  vi.useFakeTimers()
  api.uploadMaterialApi.mockReset().mockResolvedValue({ data: { data: 10 } })
  api.getMaterialParseStatusApi.mockReset()
  api.parseMaterialApi.mockReset().mockResolvedValue({ data: { code: 200 } })
})

afterEach(() => {
  vi.useRealTimers()
  vi.unstubAllGlobals()
})

describe('助手附件上传和解析', () => {
  it('每个文件只上传一次，按原顺序保留不同步完成的附件，仅解析成功后就绪', async () => {
    const state = mountAttachments()
    api.uploadMaterialApi.mockResolvedValueOnce({ data: { data: 11 } })
    api.getMaterialParseStatusApi
      .mockResolvedValueOnce(status('PENDING'))
      .mockResolvedValueOnce(status('SUCCESS'))
      .mockResolvedValueOnce(status('PROCESSING', '正在处理第 3 页'))
      .mockResolvedValueOnce(status('SUCCESS'))
    state.addFiles([file(), file('笔记.md')])
    expect(state.attachments.value.map((item) => item.status)).toEqual(['uploading', 'uploading'])
    await vi.advanceTimersByTimeAsync(0)
    expect(state.hasPendingAttachments.value).toBe(true)
    expect(state.readyAttachments.value.map((item) => item.materialId)).toEqual([10])
    expect(state.attachments.value[0].progress).toContain('等待解析')
    await vi.advanceTimersByTimeAsync(1999)
    expect(api.getMaterialParseStatusApi).toHaveBeenCalledTimes(2)
    await vi.advanceTimersByTimeAsync(1)
    expect(state.attachments.value[0].progress).toContain('第 3 页')
    await vi.advanceTimersByTimeAsync(3999)
    expect(state.hasPendingAttachments.value).toBe(true)
    await vi.advanceTimersByTimeAsync(1)
    expect(state.hasPendingAttachments.value).toBe(false)
    expect(state.readyAttachments.value.map((item) => item.materialId)).toEqual([11, 10])
    expect(api.uploadMaterialApi).toHaveBeenCalledTimes(2)
    expect(api.parseMaterialApi).not.toHaveBeenCalled()
    expect(vi.getTimerCount()).toBe(0)
    state.wrapper.unmount()
  })

  it('状态请求瞬时失败可恢复，轮询间隔最多 10 秒', async () => {
    const state = mountAttachments()
    api.getMaterialParseStatusApi
      .mockRejectedValueOnce(new Error('Network Error'))
      .mockResolvedValueOnce(status('PROCESSING'))
      .mockResolvedValueOnce(status('PROCESSING'))
      .mockResolvedValueOnce(status('PROCESSING'))
      .mockResolvedValueOnce(status('SUCCESS'))
    state.addFiles([file()])
    await vi.advanceTimersByTimeAsync(23999)
    expect(api.getMaterialParseStatusApi).toHaveBeenCalledTimes(4)
    expect(state.readyAttachments.value).toHaveLength(0)
    await vi.advanceTimersByTimeAsync(1)
    expect(state.readyAttachments.value).toHaveLength(1)
    expect(api.error).not.toHaveBeenCalled()
    state.wrapper.unmount()
  })

  it('连续网络失败后终止轮询并保留资料编号', async () => {
    const state = mountAttachments()
    api.getMaterialParseStatusApi.mockRejectedValue(new Error('Network Error'))
    state.addFiles([file()])
    await vi.advanceTimersByTimeAsync(6000)
    expect(api.getMaterialParseStatusApi).toHaveBeenCalledTimes(3)
    expect(state.attachments.value[0]).toMatchObject({ materialId: 10, status: 'error' })
    expect(vi.getTimerCount()).toBe(0)
    state.wrapper.unmount()
  })

  it('上传失败和无效编号不查询状态，其他附件仍可正常就绪', async () => {
    const state = mountAttachments()
    api.uploadMaterialApi.mockRejectedValueOnce(new Error('上传失败')).mockResolvedValueOnce({ data: { data: 0 } })
    api.getMaterialParseStatusApi.mockResolvedValue(status('SUCCESS'))
    state.addFiles([file(), file('资料.pdf'), file('习题.pdf')])
    await vi.advanceTimersByTimeAsync(0)
    expect(state.attachments.value.map((item) => item.status)).toEqual(['error', 'error', 'ready'])
    expect(api.getMaterialParseStatusApi).toHaveBeenCalledTimes(1)
    expect(state.readyAttachments.value[0].name).toBe('习题.pdf')
    expect(vi.getTimerCount()).toBe(0)
    state.wrapper.unmount()
  })

  it.each(['FAILED', 'UNKNOWN', ''])('解析结果为 %s 时禁止发送，不再触发解析', async (value) => {
    const state = mountAttachments()
    api.getMaterialParseStatusApi.mockResolvedValue(status(value, '文件损坏'))
    state.addFiles([file()])
    await vi.advanceTimersByTimeAsync(0)
    expect(state.attachments.value[0].status).toBe('error')
    if (value === 'FAILED') expect(state.attachments.value[0].error).toContain('文件损坏')
    expect(state.readyAttachments.value).toHaveLength(0)
    expect(state.hasPendingAttachments.value).toBe(false)
    expect(api.parseMaterialApi).not.toHaveBeenCalled()
    expect(vi.getTimerCount()).toBe(0)
    state.wrapper.unmount()
  })

  it('点击重试后复查原资料，仍失败时只重试一次，等待后台 OCR 完成才允许发送', async () => {
    const state = mountAttachments()
    api.getMaterialParseStatusApi
      .mockResolvedValueOnce(status('FAILED', '识别队列已满'))
      .mockResolvedValueOnce(status('FAILED', '识别队列已满'))
      .mockResolvedValueOnce(status('PROCESSING', '正在识别第 2 页'))
      .mockResolvedValueOnce(status('SUCCESS'))
    state.addFiles([file()])
    await vi.advanceTimersByTimeAsync(0)
    const item = state.attachments.value[0]
    const composer = mount(AssistantComposer, {
      props: { modelValue: '总结', attachments: state.attachments.value, onRetryAttachment: state.retryAttachment }
    })
    expect(composer.text()).toContain('识别队列已满')
    expect(api.parseMaterialApi).not.toHaveBeenCalled()
    const button = composer.get('button[aria-label="重试解析 讲义.pdf"]')
    await button.trigger('click')
    void state.retryAttachment(item.id)
    await vi.advanceTimersByTimeAsync(0)
    expect(api.parseMaterialApi).toHaveBeenCalledTimes(1)
    expect(api.parseMaterialApi).toHaveBeenCalledWith(10, undefined, expect.any(AbortSignal))
    expect(composer.text()).toContain('正在识别第 2 页')
    expect(composer.get('button[aria-label="发送消息"]').attributes('disabled')).toBeDefined()
    expect(state.readyAttachments.value).toHaveLength(0)
    await vi.advanceTimersByTimeAsync(2000)
    expect(state.readyAttachments.value).toEqual([item])
    expect(item.error).toBeUndefined()
    expect(api.uploadMaterialApi).toHaveBeenCalledTimes(1)
    expect(composer.get('button[aria-label="发送消息"]').attributes('disabled')).toBeUndefined()
    composer.unmount()
    state.wrapper.unmount()
  })

  it('网络异常后的重新查询只读状态，避免重传和重复解析已恢复的资料', async () => {
    const state = mountAttachments()
    api.getMaterialParseStatusApi.mockRejectedValue(new Error('网络异常'))
    state.addFiles([file()])
    await vi.advanceTimersByTimeAsync(6000)
    const item = state.attachments.value[0]
    const composer = mount(AssistantComposer, {
      props: { modelValue: '', attachments: state.attachments.value, onRetryAttachment: state.retryAttachment }
    })
    api.getMaterialParseStatusApi.mockResolvedValueOnce(status('FAILED', '原件解析失败'))
    await composer.get('button[aria-label="重新查询解析状态 讲义.pdf"]').trigger('click')
    await vi.advanceTimersByTimeAsync(0)
    expect(composer.text()).toContain('原件解析失败')
    api.getMaterialParseStatusApi.mockResolvedValueOnce(status('SUCCESS'))
    await state.retryAttachment(item.id)
    expect(state.readyAttachments.value).toEqual([item])
    expect(api.parseMaterialApi).not.toHaveBeenCalled()
    expect(api.uploadMaterialApi).toHaveBeenCalledTimes(1)
    composer.unmount()
    state.wrapper.unmount()
  })

  it('手动重试仍失败时展示新原因，不循环触发解析', async () => {
    const state = mountAttachments()
    api.getMaterialParseStatusApi.mockResolvedValue(status('FAILED', '解析失败'))
    api.parseMaterialApi.mockRejectedValueOnce(new Error('后台 OCR 队列已满'))
    state.addFiles([file()])
    await vi.advanceTimersByTimeAsync(0)
    const item = state.attachments.value[0]
    await state.retryAttachment(item.id)
    expect(item).toMatchObject({ status: 'error', error: '后台 OCR 队列已满' })
    await state.retryAttachment(item.id)
    expect(api.parseMaterialApi).toHaveBeenCalledTimes(2)
    expect(api.uploadMaterialApi).toHaveBeenCalledTimes(1)
    expect(state.readyAttachments.value).toHaveLength(0)
    expect(vi.getTimerCount()).toBe(0)
    state.wrapper.unmount()
  })

  it('重试中移除附件会撤销请求，已移除条目不再轮询或显示错误', async () => {
    const state = mountAttachments()
    api.getMaterialParseStatusApi.mockResolvedValue(status('FAILED', '识别失败'))
    let finish!: () => void
    api.parseMaterialApi.mockReturnValueOnce(new Promise<void>((resolve) => { finish = resolve }))
    state.addFiles([file()])
    await vi.advanceTimersByTimeAsync(0)
    const id = state.attachments.value[0].id
    const pending = state.retryAttachment(id)
    await vi.advanceTimersByTimeAsync(0)
    const signal = api.parseMaterialApi.mock.calls[0][2]
    state.removeAttachment(id)
    expect(signal.aborted).toBe(true)
    finish()
    await pending
    expect(api.error).toHaveBeenCalledTimes(1)
    expect(api.getMaterialParseStatusApi).toHaveBeenCalledTimes(2)
    expect(state.attachments.value).toHaveLength(0)
    expect(vi.getTimerCount()).toBe(0)
    state.wrapper.unmount()
  })

  it('后台处理超过 35 分钟停止查询，不把超时附件当作成功', async () => {
    const state = mountAttachments()
    api.getMaterialParseStatusApi.mockResolvedValue(status('PROCESSING'))
    state.addFiles([file()])
    await vi.advanceTimersByTimeAsync(35 * 60 * 1000)
    expect(state.attachments.value[0]).toMatchObject({ status: 'error', error: expect.stringContaining('超时') })
    expect(vi.getTimerCount()).toBe(0)
    expect(api.uploadMaterialApi).toHaveBeenCalledTimes(1)
    state.wrapper.unmount()
  })

  it('上传中移除会取消请求、释放图片，忽略迟到的响应', async () => {
    const state = mountAttachments()
    const revoke = vi.fn()
    vi.stubGlobal('URL', { createObjectURL: () => 'blob:preview', revokeObjectURL: revoke })
    state.addFiles([file('作业.png')])
    const signal = api.uploadMaterialApi.mock.calls[0][1].signal
    state.removeAttachment(state.attachments.value[0].id)
    expect(signal.aborted).toBe(true)
    await vi.advanceTimersByTimeAsync(0)
    expect(api.getMaterialParseStatusApi).not.toHaveBeenCalled()
    expect(state.attachments.value).toHaveLength(0)
    expect(api.error).not.toHaveBeenCalled()
    state.wrapper.unmount()
    expect(revoke).toHaveBeenCalledTimes(1)
    expect(revoke).toHaveBeenCalledWith('blob:preview')
  })

  it.each(['清空', '卸载'])('%s 时停止未完成的查询和等待中的轮询，释放所有预览', async (operation) => {
    const state = mountAttachments()
    const revoke = vi.fn()
    vi.stubGlobal('URL', { createObjectURL: (f: File) => 'blob:' + f.name, revokeObjectURL: revoke })
    let resolveStatus!: (result: ReturnType<typeof status>) => void
    api.getMaterialParseStatusApi
      .mockReturnValueOnce(new Promise((resolve) => {
        resolveStatus = resolve
      }))
      .mockResolvedValueOnce(status('PROCESSING'))
      .mockResolvedValueOnce(status('SUCCESS'))
    state.addFiles([file('a.png'), file('b.png'), file('c.png')])
    await vi.advanceTimersByTimeAsync(0)
    if (operation === '清空') state.clearAttachments()
    state.wrapper.unmount()
    for (const [, signal] of api.getMaterialParseStatusApi.mock.calls.slice(0, 2)) {
      expect(signal.aborted).toBe(true)
    }
    expect(vi.getTimerCount()).toBe(0)
    resolveStatus(status('FAILED', '迟到的错误'))
    await vi.advanceTimersByTimeAsync(10000)
    expect(api.getMaterialParseStatusApi).toHaveBeenCalledTimes(3)
    expect(state.attachments.value).toHaveLength(0)
    expect(revoke).toHaveBeenCalledTimes(3)
    expect(api.error).not.toHaveBeenCalled()
  })

  it('附件失败或解析中会阻止按钮和回车发送，移除后可继续发送', async () => {
    const ready: AssistantAttachment = {
      id: '1', name: 'A.pdf', size: 3, isImage: false, status: 'ready', materialId: 12
    }
    const other = { ...ready, id: '2', name: 'B.pdf', materialId: 34 }
    const wrapper = mount(AssistantComposer, {
      props: { modelValue: '总结', attachments: [ready, { ...other, status: 'error', error: '文件损坏' }] }
    })
    const send = wrapper.get('button[aria-label="发送消息"]')
    expect(wrapper.text()).toContain('文件损坏')
    expect(send.attributes('disabled')).toBeDefined()
    await wrapper.get('textarea').trigger('keydown', { key: 'Enter' })
    await wrapper.setProps({ attachments: [ready, { ...other, status: 'parsing', progress: '正在处理第 2 页' }] })
    expect(wrapper.text()).toContain('正在处理第 2 页')
    expect(send.attributes('disabled')).toBeDefined()
    await wrapper.get('textarea').trigger('keydown', { key: 'Enter' })
    expect(wrapper.emitted('send')).toBeUndefined()
    await wrapper.setProps({ attachments: [ready], modelValue: '' })
    await send.trigger('click')
    expect(wrapper.emitted('send')).toHaveLength(1)
    wrapper.unmount()
  })
})
