import { flushPromises, shallowMount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { useUserStore } from '@/stores/user'
import type { ResourceVO } from '@/api/modules/resource'
import ResourceDiscoveryView from '@/views/ResourceDiscoveryView.vue'
import ResourceCard from '@/components/resources/ResourceCard.vue'
import ResourceSourceDrawer from '@/components/resources/ResourceSourceDrawer.vue'
import QuizView from '@/views/QuizView.vue'
import QuizExtractDialog from '@/components/quiz/QuizExtractDialog.vue'
import QuizGenerateDialog from '@/components/quiz/QuizGenerateDialog.vue'

const api = vi.hoisted(() => ({
  bookmark: vi.fn(),
  importResource: vi.fn(),
  resources: vi.fn(),
  metadata: vi.fn(),
  materials: vi.fn(),
  getScope: vi.fn(),
  submit: vi.fn(),
  push: vi.fn(),
  success: vi.fn(),
  error: vi.fn(),
  route: { path: '/resources', query: {} as Record<string, string> }
}))
vi.mock('vue-router', async () => {
  const { reactive } = await import('vue')
  const route = reactive(api.route)
  return {
    useRoute: () => route,
    useRouter: () => ({
      currentRoute: { value: route },
      push: (to: typeof route) => {
        if (to.path === '/resources') route.query = to.query
        else api.push(to)
      }
    }),
    RouterLink: { template: '<a />' }
  }
})
vi.mock('element-plus', () => ({ ElMessage: { success: api.success, error: api.error } }))
vi.mock('@/api/http', () => ({ default: {} }))
vi.mock('@/composables/useAssistantContext', () => ({ useAssistantContext: () => ({ sync: vi.fn() }) }))
vi.mock('@/api/modules/resource', () => ({
  getResourcePageApi: api.resources,
  getResourceMetadataApi: api.metadata,
  setResourceBookmarkApi: api.bookmark,
  importResourceApi: api.importResource
}))
vi.mock('@/api/modules/material', () => ({ getMaterialPageApi: api.materials }))
vi.mock('@/api/modules/question', () => ({ getQuestionSetPageApi: async () => response({ records: [] }) }))
vi.mock('@/api/modules/ai', () => ({
  getAiConfigApi: async () => response({ enabled: true }),
  getQuestionKnowledgePointsApi: async () => response([]),
  getQuestionScopeMetadataApi: api.getScope,
  submitQuestionGenerateTaskApi: api.submit
}))

const response = (data: unknown) => ({ data: { data } })
const resource = {
  id: 46, title: '习题', resourceType: 'INTERNAL', resourceKind: 'EXERCISE_SET',
  status: 'PUBLISHED', bookmarked: false, documentUrl: '/api/resources/files/math/book.pdf'
} as ResourceVO
const material = { id: 32, title: '习题', parseStatus: 'SUCCESS' }
const pages = { materialId: 32, minPageNo: 3, maxPageNo: 18, totalPages: 20, chapters: [] }
const slot = { template: '<div><slot /></div>' }
const stubs = {
  ElDialog: { template: '<div><slot /><slot name="footer" /></div>' },
  ElForm: slot, ElFormItem: slot, ElButton: { template: '<button><slot /></button>' },
  ElInput: true, ElSelect: true, ElOption: true, ElInputNumber: true, ElCheckbox: true,
  ElAlert: true, ElPagination: true, ElSlider: true, ElRadioButton: { template: '<button><slot /></button>' },
  ElRadioGroup: { name: 'ElRadioGroup', ...slot },
  ElDropdown: true, ElDropdownItem: true, ElDropdownMenu: true, QuizExtractDialog: false, QuizGenerateDialog: true
}

const openResources = async (item: ResourceVO) => {
  const pinia = createPinia()
  useUserStore(pinia).setLogin('login', { id: 7 })
  api.resources.mockResolvedValue(response({ records: [item], total: 1 }))
  const view = shallowMount(ResourceDiscoveryView, { global: { plugins: [pinia], stubs } })
  await flushPromises()
  return view
}
const openQuiz = async (query: Record<string, string>) => {
  api.route.query = { generate: '1', mode: 'extract', materialId: '32', ...query }
  const view = shallowMount(QuizView, { global: { plugins: [createPinia()], stubs } })
  await flushPromises()
  return view
}

beforeEach(() => {
  api.route.query = {}
  api.materials.mockResolvedValue(response({ records: [material] }))
  api.getScope.mockResolvedValue(response(pages))
  api.submit.mockReturnValue(new Promise(() => {}))
})

describe('收藏与按页提取习题', () => {
  it('手动刷新期间显示忙碌状态，失败时不误报刷新成功', async () => {
    const view = await openResources(resource)
    let done!: (data: unknown) => void
    api.resources.mockReturnValueOnce(new Promise(resolve => { done = resolve }))
    const refresh = view.get('button[aria-label="刷新资源"]')
    await refresh.trigger('click')
    expect(refresh.attributes('aria-busy')).toBe('true')
    expect(refresh.attributes('disabled')).toBeDefined()
    expect(api.success).not.toHaveBeenCalled()
    done(response({ records: [resource], total: 1 }))
    await flushPromises()
    expect(refresh.attributes('aria-busy')).toBe('false')
    expect(api.success).toHaveBeenCalledWith('资源已刷新')
    api.resources.mockRejectedValueOnce(new Error('断网'))
    await refresh.trigger('click')
    await flushPromises()
    expect(api.error).toHaveBeenCalledWith(expect.stringContaining('刷新失败'))
    expect(api.success).toHaveBeenCalledTimes(1)
    expect(refresh.attributes('disabled')).toBeUndefined()
    view.unmount()
  })

  it('收藏完成后才返回的详情保留当前收藏数和资料 ID，同时同步浏览量', async () => {
    let done!: (payload: unknown) => void
    const item = { ...resource, bookmarkCount: 5 }
    api.metadata.mockReturnValueOnce(new Promise(resolve => { done = resolve }))
    api.bookmark.mockResolvedValueOnce(response({ materialId: 32 }))
    const view = await openResources(item)
    const card = view.getComponent(ResourceCard)
    card.vm.$emit('open', item)
    await flushPromises()
    const drawer = view.getComponent(ResourceSourceDrawer)
    drawer.vm.$emit('toggle-bookmark', item)
    await flushPromises()
    done(response({ ...item, viewCount: 100 }))
    await flushPromises()
    const expected = { bookmarked: true, bookmarkCount: 6, materialId: 32, viewCount: 100 }
    expect(card.props('item')).toMatchObject(expected)
    expect(drawer.props('detail')).toMatchObject(expected)
    view.unmount()
  })

  it('用户切换教材后完成的导入不再跳转或修改新教材', async () => {
    let done!: (payload: unknown) => void
    const next = { ...resource, id: 88, title: '新教材' }
    api.metadata.mockResolvedValueOnce(response(resource)).mockResolvedValueOnce(response(next))
    api.importResource.mockReturnValueOnce(new Promise(resolve => { done = resolve }))
    const view = await openResources(resource)
    const card = view.getComponent(ResourceCard)
    card.vm.$emit('open', resource)
    await flushPromises()
    const drawer = view.getComponent(ResourceSourceDrawer)
    drawer.vm.$emit('start-learning', resource)
    card.vm.$emit('open', next)
    await flushPromises()
    done(response({ materialId: 32 }))
    await flushPromises()
    expect(api.push).not.toHaveBeenCalled()
    expect(drawer.props('detail')?.id).toBe(next.id)
    expect(drawer.props('detail')?.materialId).toBeUndefined()
    expect(card.props('item').materialId).toBe(32)
    view.unmount()
  })

  it('离开资源页后丢弃仍在途的 OCR 轮询响应', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    const item = { ...resource, ocrStatus: 'PROCESSING' as const }
    let done!: (payload: unknown) => void
    api.metadata.mockResolvedValueOnce(response(item)).mockReturnValueOnce(new Promise(resolve => { done = resolve }))
    const view = await openResources(item)
    view.getComponent(ResourceCard).vm.$emit('open', item)
    await flushPromises()
    await vi.advanceTimersByTimeAsync(5000)
    expect(api.metadata).toHaveBeenLastCalledWith(item.id, { recordView: false })
    view.unmount()
    done(response({ ...item, ocrStatus: 'COMPLETED' }))
    await vi.advanceTimersByTimeAsync(60000)
    expect(api.metadata).toHaveBeenCalledTimes(2)
    expect(api.success).not.toHaveBeenCalled()
  })

  it('文字识别进度在网络中断后退避重试并同步已导入资料', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    const item = { ...resource, ocrStatus: 'PROCESSING' as const }
    api.metadata.mockResolvedValueOnce(response(item)).mockRejectedValueOnce(new Error('暂时断网'))
      .mockResolvedValueOnce(response({ ...item, ocrStatus: 'COMPLETED', materialId: 32 }))
    const view = await openResources(item)
    try {
      const card = view.getComponent(ResourceCard)
      card.vm.$emit('open', item)
      await flushPromises()
      await vi.advanceTimersByTimeAsync(5000)
      expect(card.props('item').ocrStatus).toBe('PROCESSING')
      await vi.advanceTimersByTimeAsync(10000)
      expect(card.props('item')).toMatchObject({ ocrStatus: 'COMPLETED', materialId: 32 })
      await vi.advanceTimersByTimeAsync(60000)
      expect(api.metadata).toHaveBeenCalledTimes(3)
    } finally {
      view.unmount()
      vi.useRealTimers()
    }
  })

  it.each([true, false])('OCR 完成后只补查收藏副本，不重复导入或通知，副本写入 %s', async (synced) => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    const item = { ...resource, bookmarked: true, ocrStatus: 'PROCESSING' as const }
    const completed = { ...item, ocrStatus: 'COMPLETED' as const }
    api.metadata.mockResolvedValueOnce(response(item)).mockResolvedValueOnce(response(completed))
      .mockResolvedValue(response(synced ? { ...completed, materialId: 32 } : completed))
    const view = await openResources(item)
    const card = view.getComponent(ResourceCard)
    card.vm.$emit('open', item)
    await flushPromises()
    await vi.advanceTimersByTimeAsync(5000)
    expect(card.props('item').materialId).toBeUndefined()
    await vi.advanceTimersByTimeAsync(60000)
    expect(api.metadata).toHaveBeenCalledTimes(synced ? 3 : 5)
    expect(api.metadata).toHaveBeenLastCalledWith(item.id, { recordView: false })
    expect(card.props('item').materialId).toBe(synced ? 32 : undefined)
    expect(view.getComponent(ResourceSourceDrawer).props('detail')?.materialId).toBe(synced ? 32 : undefined)
    expect(api.importResource).not.toHaveBeenCalled()
    expect(api.success).toHaveBeenCalledTimes(1)
    view.unmount()
  })

  it.each(['PENDING', 'PROCESSING', 'FAILED'] as const)('OCR %s 且未返回资料 ID 时只确认收藏', async (ocrStatus) => {
    const item = { ...resource, ocrStatus }
    api.bookmark.mockResolvedValue(response({ materialId: null }))
    const view = await openResources(item)
    const card = view.getComponent(ResourceCard)
    card.vm.$emit('toggle-bookmark', card.props('item'))
    await flushPromises()
    expect(api.success).toHaveBeenCalledWith(expect.stringContaining('已收藏'))
    expect(api.success).not.toHaveBeenCalledWith(expect.stringContaining('加入「我的资料」'))
    expect(card.props('item').bookmarked).toBe(true)
    expect(card.props('item').materialId).toBeUndefined()
    view.unmount()
  })

  it('OCR 处理中但已有正文时按真实导入结果更新资料 ID', async () => {
    api.bookmark.mockResolvedValue(response({ materialId: 32 }))
    const view = await openResources({ ...resource, ocrStatus: 'PROCESSING' })
    const card = view.getComponent(ResourceCard)
    card.vm.$emit('toggle-bookmark', card.props('item'))
    await flushPromises()
    expect(card.props('item').materialId).toBe(32)
    expect(api.success).toHaveBeenCalledWith(expect.stringContaining('加入「我的资料」'))
    view.unmount()
  })

  it('已有资料的 PDF 仍须重新导入，按当前页预填并允许扩大范围', async () => {
    const item = { ...resource, materialId: 13 }
    api.importResource.mockResolvedValue(response({ materialId: 32 }))
    api.metadata.mockResolvedValue(response(item))
    const view = await openResources(item)
    view.getComponent(ResourceCard).vm.$emit('open', item)
    await flushPromises()
    view.getComponent(ResourceSourceDrawer).vm.$emit('quick-study', item, 'extract', 7)
    await flushPromises()
    expect(api.importResource).toHaveBeenCalledWith(item.id)
    const query = {
      generate: '1', mode: 'extract', materialId: '32', startPage: '7', endPage: '7',
      from: 'reader', readerId: String(item.id), readerPage: '7'
    }
    expect(api.push).toHaveBeenCalledWith({ path: '/quiz', query })
    view.unmount()

    api.materials.mockResolvedValueOnce(response({ records: [], total: 51 }))
    const quiz = await openQuiz(query)
    expect(api.materials).toHaveBeenNthCalledWith(1, { current: 1, size: 50, parseStatus: 'SUCCESS' })
    expect(api.materials).toHaveBeenNthCalledWith(2, { current: 2, size: 50, parseStatus: 'SUCCESS' })
    expect(quiz.getComponent(QuizGenerateDialog).props('modelValue')).toBe(false)
    const dialog = quiz.getComponent(QuizExtractDialog)
    expect(dialog.props('modelValue')).toBe(true)
    expect(dialog.props('form')).toMatchObject({ scope: 'PAGE_RANGE', startPage: 7, endPage: 7 })
    expect(dialog.findComponent({ name: 'ElSlider' }).exists()).toBe(false)
    expect(dialog.text()).not.toContain('改为 AI 出题')
    expect(dialog.text()).not.toContain('生成方式')
    expect(dialog.findComponent({ name: 'ElRadioGroup' }).attributes('aria-label')).toBe('提取范围')
    const endInput = dialog.findAllComponents({ name: 'ElInputNumber' })[1]
    endInput.vm.$emit('update:modelValue', 10)
    await flushPromises()
    await dialog.get('.quiz-generate-button').trigger('click')
    expect(api.submit).toHaveBeenCalledWith(32, expect.objectContaining({ startPage: 7, endPage: 10, extractMode: true }))
    quiz.unmount()
  })

  it.each(['summary', 'quiz'])('阅读器跳转 %s 后仍有书和页码来源，生成范围不会变成单页', async target => {
    const item = { ...resource, materialId: 13 }
    api.importResource.mockResolvedValue(response({ materialId: 32 }))
    api.metadata.mockResolvedValue(response(item))
    const view = await openResources(item)
    view.getComponent(ResourceCard).vm.$emit('open', item)
    await flushPromises()
    view.getComponent(ResourceSourceDrawer).vm.$emit('quick-study', item, target, 17)
    await flushPromises()
    expect(api.push).toHaveBeenCalledWith({
      path: '/' + target,
      query: { generate: '1', materialId: '32', from: 'reader', readerId: String(item.id), readerPage: '17' }
    })
    view.unmount()
  })

  it('OCR 未完成时保留业务提示，不进入出题页', async () => {
    const item = { ...resource, materialId: 13 }
    api.importResource.mockRejectedValue(new Error('文字识别未完成'))
    const view = await openResources(item)
    api.metadata.mockResolvedValue(response(item))
    view.getComponent(ResourceCard).vm.$emit('open', item)
    await flushPromises()
    api.push.mockClear()
    view.getComponent(ResourceSourceDrawer).vm.$emit('quick-study', item, 'extract', 7)
    await flushPromises()
    expect(api.error).toHaveBeenCalledWith('文字识别未完成')
    expect(api.push).not.toHaveBeenCalled()
    view.unmount()
  })

  it('旧链接只传起始页时仅提取该页，等待页码加载成功后才能提交', async () => {
    let finish!: (data: unknown) => void
    api.getScope.mockReturnValueOnce(new Promise((resolve) => { finish = resolve }))
    const quiz = await openQuiz({ startPage: '7' })
    expect(quiz.get('button[value="PAGE_RANGE"]').attributes('disabled')).toBeDefined()
    expect(quiz.get('.quiz-extract-dialog .quiz-generate-button').attributes('disabled')).toBeDefined()
    finish(response(pages))
    await flushPromises()
    expect(quiz.get('button[value="PAGE_RANGE"]').attributes('disabled')).toBeUndefined()
    await quiz.get('.quiz-extract-dialog .quiz-generate-button').trigger('click')
    expect(api.submit).toHaveBeenCalledWith(32, expect.objectContaining({
      startPage: 7, endPage: 7, title: '习题 - 第7页原题'
    }))
    quiz.unmount()
  })

  it('页码加载失败可重试，有总页数但无分段页码时不回退整本', async () => {
    api.getScope.mockRejectedValueOnce(new Error('读取失败'))
      .mockResolvedValueOnce(response({ ...pages, minPageNo: null, maxPageNo: null }))
    const quiz = await openQuiz({ startPage: '7' })
    expect(quiz.text()).toContain('读取失败')
    expect(quiz.get('.quiz-extract-dialog .quiz-generate-button').attributes('disabled')).toBeDefined()
    await quiz.get('.quiz-scope-help button').trigger('click')
    await flushPromises()
    expect(quiz.text()).toContain('没有可用的页码')
    expect(quiz.get('button[value="PAGE_RANGE"]').attributes('disabled')).toBeDefined()
    expect(quiz.getComponent(QuizExtractDialog).props('form').scope).toBe('PAGE_RANGE')
    expect(quiz.get('.quiz-extract-dialog .quiz-generate-button').attributes('disabled')).toBeDefined()
    quiz.unmount()
  })

  it('按页提取跳过页码区间内的空白页，允许选择第 200 页以后的可读正文', async () => {
    const metadata = { ...pages, maxPageNo: 308, totalPages: 320, availablePageNumbers: [3, 4, 305, 308] }
    api.getScope.mockResolvedValue(response(metadata))
    const empty = await openQuiz({ startPage: '7', endPage: '304' })
    expect(empty.text()).toContain('共 320 页，AI 可参考其中 4 页的正文')
    expect(empty.text()).toContain('第 3–4、305、308 页')
    expect(empty.text()).toContain('所选页码内没有可读正文')
    expect(empty.get('.quiz-extract-dialog .quiz-generate-button').attributes('disabled')).toBeDefined()
    empty.unmount()

    const valid = await openQuiz({ startPage: '305' })
    await valid.get('.quiz-extract-dialog .quiz-generate-button').trigger('click')
    expect(api.submit).toHaveBeenCalledWith(32, expect.objectContaining({ startPage: 305, endPage: 305 }))
    valid.unmount()
  })

  it('整份资料出题在只知道总页数时禁用按页码，仍允许使用已解析正文', async () => {
    api.route.query = { generate: '1', materialId: '32' }
    api.getScope.mockResolvedValue(response({ ...pages, availablePageNumbers: [] }))
    const quiz = shallowMount(QuizView, {
      global: {
        plugins: [createPinia()],
        stubs: { ...stubs, QuizGenerateDialog: false, QuizExtractDialog: true }
      }
    })
    await flushPromises()
    expect(quiz.text()).toContain('没有可用的页码')
    expect(quiz.get('button[value="PAGE_RANGE"]').attributes('disabled')).toBeDefined()
    expect(quiz.get('.quiz-generate-dialog .quiz-generate-button').attributes('disabled')).toBeUndefined()
    quiz.unmount()
  })

  it.each([
    { scope: 'PAGE_RANGE' }, { startPage: '3.5' }, { startPage: '2' },
    { startPage: '15', endPage: '14' }, { startPage: '3', endPage: '19' }, { startPage: '3', endPage: '0' }
  ])('不自动替换无效页码 %o', async (query) => {
    const quiz = await openQuiz(query)
    expect(quiz.getComponent(QuizExtractDialog).props('form').scope).toBe('PAGE_RANGE')
    expect(quiz.get('.quiz-extract-dialog .quiz-generate-button').attributes('disabled')).toBeDefined()
    quiz.unmount()
  })
})
