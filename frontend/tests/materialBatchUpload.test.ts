import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'

const mocks = vi.hoisted(() => ({
  uploadMaterialApi: vi.fn(),
  msgSuccess: vi.fn(),
  msgError: vi.fn(),
  msgWarning: vi.fn(),
  msgInfo: vi.fn()
}))

vi.mock('element-plus', () => ({
  ElMessage: {
    success: mocks.msgSuccess,
    error: mocks.msgError,
    warning: mocks.msgWarning,
    info: mocks.msgInfo
  }
}))

vi.mock('@/api/modules/material', () => ({
  uploadMaterialApi: mocks.uploadMaterialApi
}))

import MaterialUploadDialog from '@/components/materials/MaterialUploadDialog.vue'

const stubs = {
  ElDialog: {
    props: ['modelValue', 'title'],
    template: '<div class="el-dialog-stub"><slot /><div class="el-dialog-footer"><slot name="footer" /></div></div>'
  },
  ElButton: {
    props: ['disabled', 'loading', 'type', 'plain'],
    emits: ['click'],
    template: '<button type="button" :disabled="disabled || loading" @click="$emit(\'click\', $event)"><slot /></button>'
  },
  ElProgress: {
    props: ['percentage', 'indeterminate'],
    template: '<div class="el-progress-stub">{{ percentage }}%</div>'
  },
  AppIcon: {
    props: ['name', 'size'],
    template: '<span class="icon-stub">{{ name }}</span>'
  },
  MaterialTypeBadge: {
    props: ['type', 'size', 'filename'],
    template: '<span class="badge-stub">{{ type }}</span>'
  }
}

beforeEach(() => {
  vi.clearAllMocks()
})

describe('MaterialUploadDialog 批量上传队列', () => {
  it('支持多选入队、过滤非法与重复文件、部分失败后重试完成', async () => {
    mocks.uploadMaterialApi
      .mockImplementationOnce(async (_file: File, opts?: { onUploadProgress?: (pct: number) => void }) => {
        opts?.onUploadProgress?.(60)
        return { data: { data: 101 } }
      })
      .mockRejectedValueOnce(new Error('解析超时'))
      .mockResolvedValueOnce({ data: { data: 102 } })

    const wrapper = mount(MaterialUploadDialog, {
      props: { modelValue: true, isMobileViewport: false, returnToHome: false },
      global: { stubs }
    })

    const fileInput = wrapper.find('input[type="file"]')
    const pdf1 = new File(['a'], '高数讲义.pdf', { type: 'application/pdf' })
    const dupPdf1 = new File(['a'], '高数讲义.pdf', { type: 'application/pdf' })
    Object.defineProperty(dupPdf1, 'lastModified', { value: pdf1.lastModified })
    const md2 = new File(['# note'], '线代笔记.md', { type: 'text/markdown' })
    const badExe = new File(['bad'], 'setup.exe', { type: 'application/octet-stream' })

    Object.defineProperty(fileInput.element, 'files', {
      value: [pdf1, dupPdf1, md2, badExe],
      configurable: true
    })
    await fileInput.trigger('change')

    expect(mocks.msgWarning).toHaveBeenCalledTimes(1)
    expect(wrapper.findAll('.material-queue__item')).toHaveLength(2)

    const startBtn = wrapper.findAll('.el-dialog-footer button').find((b) => b.text().includes('开始批量上传'))
    expect(startBtn).toBeDefined()
    await startBtn!.trigger('click')
    await flushPromises()

    expect(mocks.uploadMaterialApi).toHaveBeenCalledTimes(2)
    expect(wrapper.emitted('batch-uploaded')?.[0]?.[0]).toEqual([101])
    // 存在失败项时不自动关闭
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
    expect(wrapper.text()).toContain('解析超时')

    // 点击重试失败项
    const retryBtn = wrapper.findAll('.el-dialog-footer button').find((b) => b.text().includes('重试失败项'))
    expect(retryBtn).toBeDefined()
    await retryBtn!.trigger('click')
    await flushPromises()

    expect(mocks.uploadMaterialApi).toHaveBeenCalledTimes(3)
    expect(wrapper.emitted('batch-uploaded')?.[1]?.[0]).toEqual([102])
    expect(wrapper.emitted('update:modelValue')?.[0]?.[0]).toBe(false)
  })

  it('单文件上传成功后沿用 uploaded 事件并自动关闭', async () => {
    mocks.uploadMaterialApi.mockResolvedValueOnce({ data: { data: 205 } })

    const wrapper = mount(MaterialUploadDialog, {
      props: { modelValue: true, isMobileViewport: false, returnToHome: false },
      global: { stubs }
    })

    const fileInput = wrapper.find('input[type="file"]')
    const single = new File(['hello'], '单份笔记.txt', { type: 'text/plain' })
    Object.defineProperty(fileInput.element, 'files', { value: [single], configurable: true })
    await fileInput.trigger('change')

    const startBtn = wrapper.findAll('.el-dialog-footer button').find((b) => b.text().includes('开始上传'))
    await startBtn!.trigger('click')
    await flushPromises()

    expect(wrapper.emitted('uploaded')?.[0]?.[0]).toBe(205)
    expect(wrapper.emitted('update:modelValue')?.[0]?.[0]).toBe(false)
  })
})
