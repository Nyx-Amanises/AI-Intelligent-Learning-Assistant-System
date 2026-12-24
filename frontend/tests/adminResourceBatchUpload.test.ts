import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'

const mocks = vi.hoisted(() => ({
  autofillApi: vi.fn(),
  uploadApi: vi.fn(),
  extractSample: vi.fn(),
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

vi.mock('@/api/modules/resource', () => ({
  autofillAdminResourceApi: mocks.autofillApi,
  uploadAdminResourceApi: mocks.uploadApi
}))

vi.mock('@/utils/resourceSampleExtractor', () => ({
  extractResourceSample: mocks.extractSample
}))

import AdminResourceUploadDialog from '@/components/resources/AdminResourceUploadDialog.vue'

const stubs = {
  ElDialog: {
    props: ['modelValue', 'title', 'width'],
    template: '<div class="el-dialog-stub"><slot /><div class="el-dialog-footer"><slot name="footer" /></div></div>'
  },
  ElButton: {
    props: ['disabled', 'loading', 'type', 'size', 'plain'],
    emits: ['click'],
    template: '<button type="button" :disabled="disabled || loading" @click="$emit(\'click\', $event)"><slot /></button>'
  },
  ElInput: {
    props: ['modelValue', 'placeholder', 'type'],
    emits: ['update:modelValue', 'input'],
    template:
      '<input class="el-input-stub" :value="modelValue" :placeholder="placeholder" @input="$emit(\'update:modelValue\', $event.target.value); $emit(\'input\', $event.target.value)" />'
  },
  ElSelect: {
    props: ['modelValue', 'disabled', 'size'],
    emits: ['update:modelValue', 'change'],
    template:
      '<select class="el-select-stub" :disabled="disabled" :value="modelValue" @change="$emit(\'update:modelValue\', $event.target.value); $emit(\'change\', $event.target.value)"><slot /></select>'
  },
  ElOption: {
    props: ['label', 'value'],
    template: '<option :value="value">{{ label }}</option>'
  },
  ElRate: {
    props: ['modelValue'],
    emits: ['update:modelValue', 'change'],
    template: '<div class="el-rate-stub">{{ modelValue }}</div>'
  },
  ElSwitch: {
    props: ['modelValue', 'disabled'],
    emits: ['update:modelValue', 'change'],
    template:
      '<input type="checkbox" class="el-switch-stub" :disabled="disabled" :checked="modelValue" @change="$emit(\'update:modelValue\', $event.target.checked); $emit(\'change\', $event.target.checked)" />'
  },
  ElCheckbox: {
    props: ['modelValue', 'disabled'],
    emits: ['update:modelValue', 'change'],
    template:
      '<label class="el-checkbox-stub"><input type="checkbox" :disabled="disabled" :checked="modelValue" @change="$emit(\'update:modelValue\', $event.target.checked); $emit(\'change\', $event.target.checked)" /><slot /></label>'
  },
  ElProgress: {
    props: ['percentage', 'indeterminate'],
    template: '<div class="el-progress-stub">{{ percentage }}%</div>'
  },
  AppIcon: {
    props: ['name', 'size'],
    template: '<span class="icon-stub">{{ name }}</span>'
  }
}

beforeEach(() => {
  vi.clearAllMocks()
  mocks.extractSample.mockImplementation(async (file: File) => ({
    fileName: file.name,
    fileType: file.name.endsWith('.md') ? 'MD' : 'PDF',
    sampleText: `sample for ${file.name}`
  }))
  mocks.autofillApi
    .mockResolvedValueOnce({
      data: {
        data: {
          title: '操作系统导论',
          subject: '操作系统',
          resourceKind: 'TEXTBOOK',
          author: 'Remzi',
          publisher: '人民邮电出版社',
          difficultyLevel: 4,
          modelName: 'deepseek-chat'
        }
      }
    })
    .mockResolvedValueOnce({
      data: {
        data: {
          title: '算法导论笔记',
          subject: '计算机',
          resourceKind: 'REVIEW_PACK',
          author: 'CLRS',
          difficultyLevel: 5,
          modelName: 'deepseek-chat'
        }
      }
    })
})

describe('AdminResourceUploadDialog 批量上传模式', () => {
  it('支持默认配置同步、逐本自动 AI 填写、单本预览编辑、顺序上传及失败重试', async () => {
    mocks.uploadApi
      .mockResolvedValueOnce({ data: { data: { id: 301, title: '操作系统导论（修订）', status: 'DRAFT' } } })
      .mockRejectedValueOnce({ response: { data: { message: '磁盘空间不足' } } })
      .mockResolvedValueOnce({ data: { data: { id: 302, title: '算法导论笔记', status: 'DRAFT' } } })

    const wrapper = mount(AdminResourceUploadDialog, {
      props: { modelValue: true },
      global: { stubs }
    })

    // 切换到批量上传模式
    const tabs = wrapper.findAll('.upload-mode-switch button')
    await tabs[1].trigger('click')
    await flushPromises()

    // 设置默认学科为「操作系统」，默认存为草稿
    const defaultSelects = wrapper.findAll('.batch-defaults .el-select-stub')
    await defaultSelects[0].setValue('操作系统')
    await wrapper.find('.batch-defaults .el-switch-stub').setValue(false)

    // 拖入/选择多本文件（含 1 个非法格式与 1 个重复文件）
    const fileInput = wrapper.find('.batch-dropzone input[type="file"]')
    const f1 = new File(['pdf1'], 'os_book.pdf', { type: 'application/pdf' })
    const dupF1 = new File(['pdf1'], 'os_book.pdf', { type: 'application/pdf' })
    Object.defineProperty(dupF1, 'lastModified', { value: f1.lastModified })
    const f2 = new File(['# algo'], 'algo_note.md', { type: 'text/markdown' })
    const bad = new File(['x'], 'bad.exe', { type: 'application/octet-stream' })

    Object.defineProperty(fileInput.element, 'files', { value: [f1, dupF1, f2, bad], configurable: true })
    await fileInput.trigger('change')
    await flushPromises()

    expect(mocks.msgWarning).toHaveBeenCalledTimes(1)
    expect(wrapper.findAll('.batch-item')).toHaveLength(2)
    expect(wrapper.findAll('.batch-item')[0].text()).toContain('操作系统')
    expect(wrapper.findAll('.batch-item')[0].text()).toContain('草稿')

    // 勾选「逐本自动调用 AI 填写信息」，应立即依次识别已入队的 2 本书
    await wrapper.find('.batch-defaults__ai-row input[type="checkbox"]').setValue(true)
    await flushPromises()

    expect(mocks.extractSample).toHaveBeenCalledTimes(2)
    expect(mocks.autofillApi).toHaveBeenCalledTimes(2)
    expect(wrapper.findAll('.batch-item')[0].text()).toContain('操作系统导论')
    expect(wrapper.findAll('.batch-item')[0].text()).toContain('Remzi')
    expect(wrapper.findAll('.batch-item')[0].text()).toContain('AI 已填')
    expect(wrapper.findAll('.batch-item')[1].text()).toContain('算法导论笔记')

    // 展开第 1 本书进行预览和微调书名
    const firstToggle = wrapper.findAll('.batch-item')[0].find('.batch-item__btn--toggle')
    await firstToggle.trigger('click')
    await flushPromises()
    const titleInput = wrapper.findAll('.batch-item')[0].find('.batch-item__editor .el-input-stub')
    await titleInput.setValue('操作系统导论（修订）')

    // 开始批量上传：第 1 本成功，第 2 本失败
    const startBtn = wrapper.findAll('.el-dialog-footer button').find((b) => b.text().includes('开始批量上传'))
    expect(startBtn).toBeDefined()
    await startBtn!.trigger('click')
    await flushPromises()

    expect(mocks.uploadApi).toHaveBeenCalledTimes(2)
    const fd1 = mocks.uploadApi.mock.calls[0][0] as FormData
    expect(fd1.get('title')).toBe('操作系统导论（修订）')
    expect(fd1.get('author')).toBe('Remzi')
    expect(fd1.get('publishNow')).toBe('false')
    expect(wrapper.emitted('batch-uploaded')?.[0]?.[0]).toEqual([
      { id: 301, title: '操作系统导论（修订）', status: 'DRAFT' }
    ])
    expect(wrapper.text()).toContain('磁盘空间不足')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()

    // 点击重试失败项
    const retryBtn = wrapper.findAll('.el-dialog-footer button').find((b) => b.text().includes('重试失败项'))
    expect(retryBtn).toBeDefined()
    await retryBtn!.trigger('click')
    await flushPromises()

    expect(mocks.uploadApi).toHaveBeenCalledTimes(3)
    expect(wrapper.emitted('batch-uploaded')?.[1]?.[0]).toEqual([
      { id: 302, title: '算法导论笔记', status: 'DRAFT' }
    ])
    expect(wrapper.emitted('update:modelValue')?.[0]?.[0]).toBe(false)
  })
})
