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

const elementStubs = {
  ElDialog: {
    props: ['modelValue', 'title'],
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
    props: ['modelValue'],
    emits: ['update:modelValue', 'change'],
    template:
      '<select class="el-select-stub" :value="modelValue" @change="$emit(\'update:modelValue\', $event.target.value); $emit(\'change\', $event.target.value)"><slot /></select>'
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
    props: ['modelValue'],
    emits: ['update:modelValue'],
    template: '<input type="checkbox" class="el-switch-stub" :checked="modelValue" @change="$emit(\'update:modelValue\', $event.target.checked)" />'
  },
  ElProgress: {
    props: ['percentage', 'indeterminate'],
    template: '<div class="el-progress-stub">{{ percentage }}%</div>'
  }
}

beforeEach(() => {
  vi.clearAllMocks()
  mocks.extractSample.mockResolvedValue({
    fileName: 'csapp_notes.md',
    fileType: 'MD',
    sampleText: '# 深入理解计算机系统\n作者：Randal E. Bryant\n机械工业出版社 2016\nISBN 9787111544937'
  })
  mocks.autofillApi.mockResolvedValue({
    data: {
      data: {
        title: '深入理解计算机系统（原书第3版）',
        subject: '计算机组成原理',
        resourceKind: 'TEXTBOOK',
        author: 'Randal E. Bryant / David R. O\'Hallaron',
        publisher: '机械工业出版社',
        publicationYear: 2016,
        isbn: '9787111544937',
        knowledgePoints: '信息表示, 汇编语言, 存储器层次结构, 虚拟内存',
        summary: '从程序员视角系统阐述计算机系统底层原理，涵盖数据表示、机器级代码与虚拟内存。',
        difficultyLevel: 4,
        modelName: 'deepseek-chat',
        mockFallback: false,
        note: '已由 Chat AI（deepseek-chat）自动填写，请核对后确认上传'
      }
    }
  })
  mocks.uploadApi.mockResolvedValue({
    data: {
      data: { id: 101, title: '深入理解计算机系统（精选导读）' }
    }
  })
})

describe('AdminResourceUploadDialog AI 辅助填写与人工复核上传', () => {
  it('选择文件后可一键调用 Chat AI 自动填表，管理员修改任意字段后提交最终结果', async () => {
    const wrapper = mount(AdminResourceUploadDialog, {
      props: { modelValue: true },
      global: { stubs: elementStubs }
    })

    const fileInput = wrapper.find('input[type="file"]')
    const file = new File(['# 深入理解计算机系统'], 'csapp_notes.md', { type: 'text/markdown' })
    Object.defineProperty(fileInput.element, 'files', { value: [file], configurable: true })
    await fileInput.trigger('change')

    const aiBtn = wrapper.find('.upload-ai-bar__btn')
    expect(aiBtn.text()).toContain('AI 智能填写')
    await aiBtn.trigger('click')
    await flushPromises()

    expect(mocks.extractSample).toHaveBeenCalledWith(file)
    expect(mocks.autofillApi).toHaveBeenCalledTimes(1)
    expect(wrapper.find('.upload-ai-bar__model').text()).toBe('deepseek-chat')
    expect(wrapper.findAll('.upload-ai-pill').length).toBeGreaterThanOrEqual(8)
    expect(aiBtn.text()).toContain('重新识别')

    // 管理员手动修改 AI 填写的书名和出版社，对应字段的 AI 标记自动移除
    const inputs = wrapper.findAll('.el-input-stub')
    expect((inputs[0].element as HTMLInputElement).value).toBe('深入理解计算机系统（原书第3版）')
    await inputs[0].setValue('深入理解计算机系统（精选导读）')
    await inputs[2].setValue('机械工业出版社 · 修订版')

    // 点击确认上传，应提交管理员修改后的最终值 + AI 填充且未改动的其余字段
    const footerButtons = wrapper.findAll('.el-dialog-footer button')
    await footerButtons[1].trigger('click')
    await flushPromises()

    expect(mocks.uploadApi).toHaveBeenCalledTimes(1)
    const sentFormData = mocks.uploadApi.mock.calls[0][0] as FormData
    expect(sentFormData.get('title')).toBe('深入理解计算机系统（精选导读）')
    expect(sentFormData.get('subject')).toBe('计算机组成原理')
    expect(sentFormData.get('publisher')).toBe('机械工业出版社 · 修订版')
    expect(sentFormData.get('publicationYear')).toBe('2016')
    expect(sentFormData.get('isbn')).toBe('9787111544937')
    expect(sentFormData.get('difficultyLevel')).toBe('4')
    expect(wrapper.emitted('uploaded')?.[0]?.[0]).toEqual({ id: 101, title: '深入理解计算机系统（精选导读）' })
  })
})
