import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import ResourceCard from '@/components/resources/ResourceCard.vue'
import ResourceSourceDrawer from '@/components/resources/ResourceSourceDrawer.vue'
import { formatResourceVolume, splitTextIntoChapters } from '@/components/resources/resourceHelpers'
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
        ElDropdown: { template: '<div class="el-dropdown-stub"><slot /><slot name="dropdown" /></div>' },
        ElDropdownMenu: { template: '<div class="el-dropdown-menu-stub"><slot /></div>' },
        ElDropdownItem: { template: '<div class="el-dropdown-item-stub"><slot /></div>' },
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

    // 点击信息按钮查看资料详情时，不渲染来源项与跳转 GitHub 的主按钮，右上角显示关闭按钮（×），不渲染返回阅读按钮
    await wrapper.get('button[aria-label="查看资料详情"]').trigger('click')
    expect(wrapper.find('.resource-detail').exists()).toBe(true)
    expect(wrapper.find('a[href*="github.com"]').exists()).toBe(false)
    expect(wrapper.findAll('.resource-attribution dt').map((el) => el.text())).not.toContain('来源')
    expect(wrapper.text()).not.toContain('返回阅读教材')
    expect(wrapper.find('button[aria-label="返回阅读"]').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('加入我的资料')
    expect(wrapper.text()).not.toContain('打开我的资料')

    // 点击右上角关闭按钮关闭资料详情弹窗
    await wrapper.get('button[aria-label="关闭资料详情"]').trigger('click')
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([false])
    wrapper.unmount()
  })

  it('找资料卡片包含详情(i)按钮并可触发查看资料详情', async () => {
    const card = mount(ResourceCard, {
      props: {
        item: d2lResource,
        isAdminTab: false,
        isAdmin: false,
        bookmarkLoading: false,
        statusLoading: false
      },
      global: { stubs: { ResourceCover: true, ElButton: true } }
    })
    await card.get('.resource-card__info').trigger('click')
    expect(card.emitted('info')?.[0]).toEqual([d2lResource])
    card.unmount()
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

  it('按页数与字数在卡片上准确展示 PDF、完整版全文与速查提纲体量标签', () => {
    expect(
      formatResourceVolume({
        documentUrl: '/open-books/hello-algo-zh-complete/book.pdf',
        pageCount: 348,
        contentLength: 180000,
        resourceKind: 'TEXTBOOK'
      })
    ).toEqual({ label: '348 页 PDF', tone: 'pdf' })

    expect(
      formatResourceVolume({
        documentUrl: '/open-books/classic-shiji/full.txt',
        pageCount: null,
        contentLength: 526000,
        resourceKind: 'TEXTBOOK'
      })
    ).toEqual({ label: '完整版 · 约 52.6 万字', tone: 'full' })

    expect(
      formatResourceVolume({
        documentUrl: null,
        pageCount: null,
        contentLength: 1039,
        resourceKind: 'COURSE_PACK'
      })
    ).toEqual({ label: '速查提纲 · 1 千字', tone: 'brief' })

    const card = mount(ResourceCard, {
      props: {
        item: {
          ...d2lResource,
          documentUrl: '/api/resources/files/book-abc12345/book.pdf',
          pageCount: 348,
          viewCount: 4870,
          bookmarkCount: 16,
          bookmarked: true
        },
        isAdminTab: false,
        isAdmin: false,
        bookmarkLoading: false,
        statusLoading: false
      },
      global: { stubs: { ResourceCover: true, ElButton: true } }
    })
    expect(card.get('.resource-card__media .resource-card__volume').text()).toBe('348 页 PDF')
    expect(card.get('.resource-card__stats').text()).toContain('4870')
    expect(card.get('.resource-card__stats').text()).toContain('16')
    expect(card.get('.resource-bookmark').classes()).toContain('is-active')
    card.unmount()
  })

  it('带 /full.txt 托管路径的百万字完整典籍支持流式加载与按章节翻页', async () => {
    const longChapter1 = `第一回 甄士隐梦幻识通灵\n\n${'满纸荒唐言，一把辛酸泪。'.repeat(700)}`
    const longChapter2 = `第二回 贾夫人仙逝扬州城\n\n${'都云作者痴，谁解其中味。'.repeat(700)}`
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockResolvedValue({
      ok: true,
      text: async () => `${longChapter1}\n\n${longChapter2}`
    } as Response)

    expect(splitTextIntoChapters(`${longChapter1}\n\n${longChapter2}`).length).toBe(2)

    const fullTextResource: ResourceVO = {
      ...d2lResource,
      id: 108,
      title: '《红楼梦》（小说典籍）',
      documentUrl: '/open-books/classic-hongloumeng/full.txt',
      contentText: undefined,
      contentLength: 730000
    }
    const wrapper = mountDrawer(fullTextResource)
    await flushPromises()

    expect(fetchSpy).toHaveBeenCalledWith('/open-books/classic-hongloumeng/full.txt', expect.any(Object))
    expect(wrapper.find('.resource-text-reader').exists()).toBe(true)
    expect(wrapper.get('.reader-toc-btn').text()).toContain('1/2')
    expect(wrapper.text()).toContain('甄士隐梦幻识通灵')

    await wrapper.get('.resource-text-reader__pager button:last-child').trigger('click')
    expect(wrapper.get('.reader-toc-btn').text()).toContain('2/2')
    expect(wrapper.text()).toContain('贾夫人仙逝扬州城')

    wrapper.unmount()
    fetchSpy.mockRestore()
  })
})

afterEach(() => {
  vi.restoreAllMocks()
})
