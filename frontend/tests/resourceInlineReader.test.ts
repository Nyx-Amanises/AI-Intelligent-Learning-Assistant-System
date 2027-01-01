import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, describe, expect, it, vi } from 'vitest'
import ResourceCard from '@/components/resources/ResourceCard.vue'
import ResourceSourceDrawer from '@/components/resources/ResourceSourceDrawer.vue'
import { useRecentReading } from '@/composables/useRecentReading'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'
import { useUserStore } from '@/stores/user'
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

const mountDrawer = (detail: ResourceVO | null, pinia = createPinia()) =>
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
      plugins: [pinia],
      stubs: {
        ElDialog: {
          template: '<div class="el-dialog"><slot name="header" :title-id="\'t\'" /><slot /><slot name="footer" /></div>'
        },
        ElButton: { template: '<button type="button"><slot /></button>' },
        ElDropdown: { template: '<div class="el-dropdown-stub"><slot /><slot name="dropdown" /></div>' },
        ElDropdownMenu: { template: '<div class="el-dropdown-menu-stub"><slot /></div>' },
        ElDropdownItem: { template: '<div class="el-dropdown-item-stub"><slot /></div>' },
        PdfBookReader: {
          name: 'PdfBookReader',
          template: '<div class="pdf-book-reader-stub"><slot name="toolbar-end" /></div>'
        },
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
    expect(wrapper.get('.resource-detail-actions').text()).not.toContain('加入我的资料')
    expect(wrapper.get('.resource-detail-actions').text()).not.toContain('打开我的资料')

    // 详情独立关闭，原阅读器和当前章节不被卸载。
    const reader = wrapper.get('.resource-text-reader').element
    await wrapper.get('button[aria-label="关闭资料详情"]').trigger('click')
    expect(wrapper.find('.resource-detail').exists()).toBe(false)
    expect(wrapper.get('.resource-text-reader').element).toBe(reader)
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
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

  it('第 17 页打开资料详情后再关闭，不销毁 PDF、不关闭阅读器', async () => {
    const pdfResource: ResourceVO = {
      ...d2lResource,
      id: 99,
      documentUrl: '/open-books/hello-algo-zh-complete/book.pdf',
      contentText: undefined
    }
    const wrapper = mountDrawer(pdfResource)
    await wrapper.setProps({ startPage: 17 })
    expect(wrapper.find('.pdf-book-reader-stub').exists()).toBe(true)
    expect(wrapper.find('.resource-text-reader').exists()).toBe(false)
    const original = wrapper.get('.pdf-book-reader-stub').element
    await wrapper.get('[aria-label="查看资料详情"]').trigger('click')
    expect(wrapper.get('.pdf-book-reader-stub').element).toBe(original)
    await wrapper.get('[aria-label="关闭资料详情"]').trigger('click')
    expect(wrapper.get('.pdf-book-reader-stub').element).toBe(original)
    expect(wrapper.get('.pdf-book-reader-stub').attributes('initial-page')).toBe('17')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
    wrapper.unmount()
  })

  it('直接打开列表卡片详情时，关闭仅返回列表', async () => {
    const wrapper = mountDrawer(d2lResource)
    await wrapper.setProps({ initialInfo: true })
    expect(wrapper.find('.resource-text-reader').exists()).toBe(false)
    await wrapper.get('[aria-label="关闭资料详情"]').trigger('click')
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([false])
    wrapper.unmount()
  })

  it('习题 PDF 加载后，工具栏和资料详情都带上当前页提取', async () => {
    const pdf: ResourceVO = {
      ...d2lResource,
      resourceKind: 'EXERCISE_SET',
      documentUrl: '/api/resources/files/exercises/book.pdf'
    }
    const wrapper = mountDrawer(pdf)
    const action = wrapper.get('button[aria-label="将习题集转为可在线作答的题集"]')
    expect(action.attributes('disabled')).toBeDefined()
    wrapper.getComponent({ name: 'PdfBookReader' }).vm.$emit('totalPages', 27)
    await wrapper.setProps({ startPage: 13 })
    await action.trigger('click')
    expect(wrapper.emitted('quick-study')?.[0]).toEqual([pdf, 'extract', 13])
    await wrapper.get('button[aria-label="查看资料详情"]').trigger('click')
    const extract = wrapper.findAll('button').find((btn) => btn.text() === '转为在线题集')
    await extract?.trigger('click')
    expect(wrapper.emitted('quick-study')?.[1]).toEqual([pdf, 'extract', 13])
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

  it('从文本工具栏记录选中摘录，切书后不沿用上一册的选区', async () => {
    window.localStorage.setItem('token', 'test')
    const workspace = useNoteWorkspace()
    const wrapper = mountDrawer(d2lResource)
    try {
      const content = wrapper.get('.resource-text-reader__content').element
      vi.spyOn(window, 'getSelection').mockReturnValue({
        anchorNode: content, focusNode: content, toString: () => '  选中的正文  '
      } as Selection)
      await wrapper.get('button[aria-label="记笔记"]').trigger('click')
      expect(workspace.request.value?.context).toMatchObject({ sourceId: 88, sourceExcerpt: '选中的正文' })
      await wrapper.setProps({ detail: { ...d2lResource, id: 89 }, targetId: 89 })
      await wrapper.get('button[aria-label="记笔记"]').trigger('click')
      expect(workspace.request.value?.context).toMatchObject({ sourceId: 89, sourceExcerpt: '' })
    } finally {
      workspace.visible.value = false
      workspace.request.value = null
      wrapper.unmount()
    }
  })

  it('仅查看列表详情时不下载托管全文，真正翻开教材时再请求一次', async () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockResolvedValue({
      ok: true, text: async () => '阅读页正文'
    } as Response)
    const wrapper = mountDrawer(null)
    const detail = { ...d2lResource, documentUrl: '/open-books/example/full.txt' }
    await wrapper.setProps({ detail, targetId: detail.id, initialInfo: true })
    expect(wrapper.find('.resource-detail').exists()).toBe(true)
    expect(fetchSpy).not.toHaveBeenCalled()
    await wrapper.setProps({ initialInfo: false })
    await flushPromises()
    expect(wrapper.text()).toContain('阅读页正文')
    await wrapper.get('button[aria-label="查看资料详情"]').trigger('click')
    expect(fetchSpy).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })

  it('切书时取消旧请求，即使旧书随后返回也不会覆盖当前正文和进度', async () => {
    let done!: (response: Response) => void
    const fetchSpy = vi.spyOn(globalThis, 'fetch')
      .mockReturnValueOnce(new Promise(resolve => { done = resolve }))
      .mockResolvedValueOnce({ ok: true, text: async () => '后一本教材正文' } as Response)
    const pinia = createPinia()
    const history = useRecentReading(pinia)
    const wrapper = mountDrawer({ ...d2lResource, documentUrl: '/open-books/first/full.txt' }, pinia)
    const signal = fetchSpy.mock.calls[0][1]?.signal
    const detail = { ...d2lResource, id: 89, documentUrl: '/open-books/second/full.txt' }
    await wrapper.setProps({ detail, targetId: detail.id })
    await flushPromises()
    expect(signal?.aborted).toBe(true)
    done({ ok: true, text: async () => '迟到的旧教材正文' } as Response)
    await flushPromises()
    expect(wrapper.text()).toContain('后一本教材正文')
    expect(wrapper.text()).not.toContain('迟到的旧教材正文')
    expect(history.recentReadings.map(item => item.resourceId)).toEqual([89])
    wrapper.unmount()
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
    const pinia = createPinia()
    const history = useRecentReading(pinia)
    const wrapper = mountDrawer(fullTextResource, pinia)
    await flushPromises()

    expect(fetchSpy).toHaveBeenCalledWith('/open-books/classic-hongloumeng/full.txt', expect.any(Object))
    expect(wrapper.find('.resource-text-reader').exists()).toBe(true)
    expect(wrapper.get('.reader-toc-btn').text()).toContain('1/2')
    expect(wrapper.text()).toContain('甄士隐梦幻识通灵')

    await wrapper.get('.resource-text-reader__pager button:last-child').trigger('click')
    expect(wrapper.get('.reader-toc-btn').text()).toContain('2/2')
    expect(wrapper.text()).toContain('贾夫人仙逝扬州城')
    expect(history.recentReadings[0]).toMatchObject({ currentChapter: 2, totalChapters: 2, percent: 100 })

    await wrapper.setProps({ modelValue: false })
    fetchSpy.mockRejectedValueOnce(new Error('断网'))
    await wrapper.setProps({ modelValue: true })
    await flushPromises()
    expect(wrapper.find('.empty-stub').exists()).toBe(true)
    expect(history.recentReadings[0].currentChapter).toBe(2)
    await wrapper.setProps({ modelValue: false })
    await wrapper.setProps({ modelValue: true })
    expect(history.recentReadings[0].currentChapter).toBe(2)
    await flushPromises()
    expect(wrapper.get('.reader-toc-btn').text()).toContain('2/2')

    wrapper.unmount()
    fetchSpy.mockRestore()
  })

  it('本地全文按资源恢复章节，目录缩短后校正到最后一节，账号切换时关闭旧页面', async () => {
    const contentText = ['第一章 开始', '第二章 正文', '第三章 练习'].map(title => title + '\n' + '内容'.repeat(4001)).join('\n')
    const detail = { ...d2lResource, contentText }
    const pinia = createPinia()
    const user = useUserStore(pinia)
    const history = useRecentReading(pinia)
    user.setLogin('first', { id: 7 })
    const wrapper = mountDrawer(detail, pinia)
    await wrapper.get('.reader-toc-btn').trigger('click')
    await wrapper.findAll('.resource-text-reader__toc-list button')[2].trigger('click')
    expect(history.recentReadings[0].currentChapter).toBe(3)
    await wrapper.setProps({ detail: { ...detail, id: 89 }, targetId: 89 })
    expect(wrapper.get('.reader-toc-btn').text()).toContain('1/3')
    await wrapper.setProps({ detail, targetId: detail.id })
    expect(wrapper.get('.reader-toc-btn').text()).toContain('3/3')
    await wrapper.setProps({ detail: { ...detail, contentText: contentText.split('第三章')[0] } })
    expect(wrapper.get('.reader-toc-btn').text()).toContain('2/2')
    expect(history.readPosition(detail.id)).toBe(2)
    user.setLogin('second', { id: 8 })
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([false])
    await wrapper.setProps({ modelValue: false })
    await wrapper.setProps({ modelValue: true })
    expect(wrapper.get('.reader-toc-btn').text()).toContain('1/2')
    wrapper.unmount()
  })

  it('仅能加载节选或在请求期间切换账号时，保留原完整教材的进度', async () => {
    const pinia = createPinia()
    const user = useUserStore(pinia)
    const history = useRecentReading(pinia)
    user.setLogin('first', { id: 7 })
    history.recordRecentReading({ resourceId: 88, title: '教材', currentChapter: 3, totalChapters: 4, percent: 75 })
    let resolve!: (response: Response) => void
    const pending = new Promise<Response>(done => { resolve = done })
    vi.spyOn(globalThis, 'fetch').mockRejectedValueOnce(new Error('断网')).mockReturnValueOnce(pending)
    const detail = { ...d2lResource, documentUrl: '/open-books/example/full.txt', contentText: '节选' }
    const wrapper = mountDrawer(detail, pinia)
    await flushPromises()
    expect(wrapper.text()).toContain('节选')
    expect(history.readPosition(88)).toBe(3)
    await wrapper.setProps({ modelValue: false })
    await wrapper.setProps({ modelValue: true })
    user.setLogin('second', { id: 8 })
    resolve({ ok: true, text: async () => '迟到的全文' } as Response)
    await flushPromises()
    expect(history.recentReadings).toEqual([])
    expect(history.readPosition(88)).toBeUndefined()
    expect(wrapper.text()).not.toContain('迟到的全文')
    wrapper.unmount()
  })
})

afterEach(() => {
  vi.restoreAllMocks()
})
