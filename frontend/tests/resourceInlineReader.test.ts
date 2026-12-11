import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import ResourceSourceDrawer from '@/components/resources/ResourceSourceDrawer.vue'
import type { ResourceVO } from '@/api/modules/resource'

const d2lResource: ResourceVO = {
  id: 88,
  title: '动手学深度学习（4）：深度学习计算与模型构建',
  summary: '《动手学深度学习》（中文版）精选完整分册：层与块、参数管理、自定义层与 GPU 计算。',
  subject: '人工智能',
  knowledgePoints: ['自定义神经网络层', '参数初始化', 'GPU加速计算'],
  difficultyLevel: 3,
  estimatedMinutes: 60,
  resourceType: 'INTERNAL',
  resourceKind: 'TEXTBOOK',
  accessMode: 'OPEN_RESOURCE',
  publisher: 'D2L.ai 开源教材',
  educationLevel: '大学学习',
  sourceName: 'GitHub · d2l-ai/d2l-zh',
  sourceUrl: 'https://github.com/d2l-ai/d2l-zh/tree/master/chapter_deep-learning-computation',
  author: '阿斯顿·张、李沐、扎卡里·C·立顿、亚历山大·J·斯莫拉',
  licenseCode: 'CC-BY-SA-4.0',
  licenseUrl: 'https://creativecommons.org/licenses/by-sa/4.0/',
  licenseNote: '来源 GitHub d2l-ai/d2l-zh（CC BY-SA 4.0），《动手学深度学习》中文版完整章节教程。',
  status: 'PUBLISHED',
  contentText: '# 层和块\n\n本节介绍神经网络中的层与块抽象，以及如何通过 `nn.Module` 组合自定义模块。',
  bookmarked: false
}

const mountDrawer = (detail: ResourceVO | null) =>
  mount(ResourceSourceDrawer, {
    props: {
      modelValue: true,
      detail,
      targetId: detail?.id ?? null,
      loading: false,
      error: false,
      isAdminTab: false,
      isAdmin: false,
      importingId: null,
      bookmarkLoading: false,
      statusLoading: false
    },
    global: {
      stubs: {
        ElDialog: {
          template: '<div class="el-dialog"><slot name="header" :title-id="\'t\'" /><slot /><slot name="footer" /></div>'
        },
        ElButton: { template: '<button type="button"><slot /></button>' },
        PdfBookReader: { template: '<div class="pdf-book-reader-stub" />' },
        ResourceCover: { template: '<span class="cover-stub" />' },
        EmptyState: { template: '<div class="empty-stub" />' }
      }
    }
  })

describe('站内教材直接阅读（禁止外跳 GitHub）', () => {
  it('打开带 GitHub sourceUrl 的站内文本教材时，直接进入沉浸式阅读器而非资料详情页', async () => {
    const wrapper = mountDrawer(d2lResource)

    expect(wrapper.find('.resource-text-reader').exists()).toBe(true)
    expect(wrapper.find('.resource-detail').exists()).toBe(false)
    expect(wrapper.text()).toContain('层和块')
    expect(wrapper.text()).toContain('nn.Module')
    expect(wrapper.find('a[href*="github.com"]').exists()).toBe(false)

    // 点击顶部「加入我的资料」直接触发站内导入
    await wrapper.get('.reader-import-btn').trigger('click')
    expect(wrapper.emitted('start-learning')?.[0]).toEqual([d2lResource])

    // 点击信息按钮查看作者与来源时，不渲染跳转 GitHub 的主按钮，保留返回阅读与加入我的资料
    await wrapper.get('button[aria-label="查看作者与来源"]').trigger('click')
    expect(wrapper.find('.resource-detail').exists()).toBe(true)
    expect(wrapper.find('a[href*="github.com"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('返回阅读教材')
    expect(wrapper.text()).toContain('加入我的资料')

    // 点击返回阅读回到正文视图
    await wrapper.get('button[aria-label="返回阅读"]').trigger('click')
    expect(wrapper.find('.resource-text-reader').exists()).toBe(true)
    wrapper.unmount()
  })

  it('带本地 PDF 路径的教材继续使用 PdfBookReader 打开', () => {
    const pdfResource: ResourceVO = {
      ...d2lResource,
      id: 99,
      documentUrl: '/open-books/hello-algo-zh-complete/book.pdf',
      contentText: undefined
    }
    const wrapper = mountDrawer(pdfResource)
    expect(wrapper.find('.pdf-book-reader-stub').exists()).toBe(true)
    expect(wrapper.find('.resource-text-reader').exists()).toBe(false)
    wrapper.unmount()
  })
})
