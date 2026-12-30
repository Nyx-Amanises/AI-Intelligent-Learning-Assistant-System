import { flushPromises, mount, shallowMount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import SummaryView from '@/views/SummaryView.vue'
import SummaryActions from '@/components/summary/SummaryActions.vue'
import SummaryPrint from '@/components/summary/SummaryPrint.vue'

const api = vi.hoisted(() => ({
  history: vi.fn(), save: vi.fn(), remove: vi.fn(), confirm: vi.fn(), error: vi.fn(),
  download: vi.fn(), leave: vi.fn(), warning: vi.fn()
}))
vi.mock('vue-router', () => ({
  useRoute: () => ({ query: {} }), useRouter: () => ({ push: vi.fn() }), onBeforeRouteLeave: api.leave,
  RouterLink: { template: '<a />' }
}))
vi.mock('element-plus', () => ({
  ElMessage: { success: vi.fn(), error: api.error, warning: api.warning }, ElMessageBox: { confirm: api.confirm }
}))
vi.mock('@/api/http', () => ({ default: { put: api.save, delete: api.remove } }))
vi.mock('@/api/modules/ai', () => ({ getAllSummaryHistoryApi: api.history }))
vi.mock('@/api/modules/material', () => ({ getMaterialPageApi: async () => ({ data: { data: { records: [] } } }) }))
vi.mock('@/composables/useAssistantContext', () => ({ useAssistantContext: () => ({ sync: vi.fn() }) }))
vi.mock('@/utils/exportMarkdown', () => ({ downloadMarkdownFile: api.download }))

const item = { recordId: 18, materialId: 2, materialTitle: '教材', summaryType: 'STANDARD', summaryText: '旧正文', status: 'SUCCESS' }
const response = (rows: unknown[]) => ({ data: { data: rows } })
const slot = { template: '<div><slot /></div>' }
const stubs = {
  ElSelect: true, ElOption: true, ElPagination: true, ElRadio: true, ElForm: true, ElFormItem: true, ElRadioGroup: true,
  ElButton: { template: '<button><slot /></button>' },
  ElInput: {
    props: ['modelValue'],
    template: '<textarea :value="modelValue" @input="$emit(\'update:modelValue\', $event.target.value)" />'
  },
  ElDialog: {
    props: ['modelValue'],
    template: '<div v-if="modelValue"><slot name="header" titleId="dialog" /><slot /><slot name="footer"/></div>'
  },
  SummaryActions: false, ElDropdownMenu: slot,
  ElDropdown: { template: '<div><slot/><slot name="dropdown"/></div>' },
  ElDropdownItem: { template: '<span><slot /></span>' }
}
const setup = async () => {
  const wrapper = shallowMount(SummaryView, { global: { stubs } })
  await flushPromises()
  const action = async (type: string, index = 0) => {
    wrapper.findAllComponents(SummaryActions)[index].vm.$emit('action', type)
    await flushPromises()
  }
  const click = async (label: string) => {
    await wrapper.findAll('button').find(button => button.text() === label)!.trigger('click')
    await flushPromises()
  }
  return { wrapper, action, click }
}

beforeEach(() => {
  vi.resetAllMocks()
  api.history.mockResolvedValue(response([{ ...item }]))
})
afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

describe('学习总结管理', () => {
  it('正文保存失败时保留草稿，确认重试后同步阅读弹窗和列表', async () => {
    const { wrapper, action, click } = await setup()
    await action('edit')
    const editor = wrapper.get('[aria-label="总结正文"]')
    await editor.setValue('## 新版正文')
    api.save.mockRejectedValueOnce(new Error('保存冲突'))
    await click('保存修改')
    expect(api.save).toHaveBeenCalledWith('/ai/summaries/18', { originalText: '旧正文', summaryText: '## 新版正文' })
    expect(api.error).toHaveBeenCalledWith('保存冲突')
    expect((editor.element as HTMLTextAreaElement).value).toBe('## 新版正文')
    api.confirm.mockRejectedValueOnce('cancel')
    await click('取消编辑')
    expect(wrapper.find('[aria-label="总结正文"]').exists()).toBe(true)
    await click('保存修改')
    expect(wrapper.find('[aria-label="总结正文"]').exists()).toBe(false)
    expect(wrapper.get('.summary-row__excerpt').text()).toContain('新版正文')
    await action('markdown', 1)
    expect(api.download).toHaveBeenCalledWith(expect.stringContaining('教材'), expect.stringContaining('## 新版正文'))
    wrapper.unmount()
  })

  it('未确认不会删除，确认后关闭当前阅读窗，迟到的列表响应不能恢复已删除记录', async () => {
    const { wrapper, action, click } = await setup()
    await click('阅读')
    api.confirm.mockRejectedValueOnce('cancel')
    await action('delete', 1)
    expect(api.remove).not.toHaveBeenCalled()
    let resolve!: (result: unknown) => void
    api.history.mockReturnValueOnce(new Promise(done => { resolve = done }))
    await wrapper.get('[aria-label="刷新总结列表"]').trigger('click')
    api.confirm.mockResolvedValueOnce('confirm')
    await action('delete')
    expect(api.remove).toHaveBeenCalledWith('/ai/summaries/18')
    expect(api.confirm.mock.calls[1][0]).toContain('笔记')
    resolve(response([{ ...item }]))
    await flushPromises()
    expect(wrapper.find('.summary-row').exists()).toBe(false)
    expect(wrapper.find('.summary-reader').exists()).toBe(false)
    wrapper.unmount()
  })

  it('生成中不展示删除菜单，失败记录只能选择删除', async () => {
    api.history.mockResolvedValueOnce(response([
      { ...item, status: 'GENERATING' }, { ...item, recordId: 19, status: 'FAILED' }
    ]))
    const { wrapper } = await setup()
    expect(wrapper.findAllComponents(SummaryActions)).toHaveLength(1)
    expect(wrapper.text()).toContain('删除总结')
    expect(wrapper.text()).not.toContain('编辑总结')
    wrapper.unmount()
  })

  it('打印只使用指定总结的完整正文，结束后移除打印区域', async () => {
    const wrapper = mount(SummaryPrint, {
      global: { stubs: { LearningNoteContent: { props: ['text'], template: '<div>{{ text }}</div>' } } }
    })
    const print = vi.fn()
    vi.stubGlobal('print', print)
    await wrapper.vm.print('教材', '总结正文', true)
    expect(document.querySelector('.summary-print')?.textContent).toContain('总结正文')
    expect(print).toHaveBeenCalledOnce()
    window.dispatchEvent(new Event('afterprint'))
    await flushPromises()
    expect(document.querySelector('.summary-print')).toBeNull()
    wrapper.unmount()
  })

  it.each(['loaded', 'broken', 'timeout'])('打印时主动加载屏幕外的图片，图片状态为 %s', async status => {
    vi.useFakeTimers()
    const print = vi.fn()
    vi.stubGlobal('print', print)
    let loaded = false
    vi.spyOn(HTMLImageElement.prototype, 'complete', 'get').mockImplementation(() => loaded)
    vi.spyOn(HTMLImageElement.prototype, 'naturalWidth', 'get').mockReturnValue(status === 'loaded' ? 120 : 0)
    const wrapper = mount(SummaryPrint, {
      global: { stubs: { LearningNoteContent: { template: '<img loading="lazy" alt="配图" />' } } }
    })
    const pending = wrapper.vm.print('教材', '图示', false)
    await vi.advanceTimersByTimeAsync(100)
    const image = document.querySelector<HTMLImageElement>('.summary-print img')
    expect(image?.loading).toBe('eager')
    expect(print).not.toHaveBeenCalled()
    loaded = status !== 'timeout'
    await vi.advanceTimersByTimeAsync(status === 'timeout' ? 10000 : 100)
    await pending
    if (status === 'loaded') {
      expect(print).toHaveBeenCalledOnce()
    } else {
      expect(print).not.toHaveBeenCalled()
      expect(api.warning).toHaveBeenCalledWith(expect.stringContaining('图片'))
      expect(document.querySelector('.summary-print')).toBeNull()
    }
    wrapper.unmount()
  })
})
