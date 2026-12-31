import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, describe, expect, it, vi } from 'vitest'
import PdfBookReader from '@/components/resources/PdfBookReader.vue'

const { getDocument, indexedPdfSource, workerDestroy } = vi.hoisted(() => ({
  getDocument: vi.fn(),
  indexedPdfSource: vi.fn(),
  workerDestroy: vi.fn()
}))
vi.mock('@/utils/pdfPageIndex', () => ({ indexedPdfSource, PDF_RANGE_SIZE: 1024 }))
vi.mock('pdfjs-dist', () => ({
  GlobalWorkerOptions: {},
  PDFDataRangeTransport: class {},
  PDFWorker: class {
    destroy = workerDestroy
  },
  getDocument
}))

const url = '/open-books/hello-algo-zh-complete/book.pdf'
const renderDone = () => ({ promise: Promise.resolve(), cancel: vi.fn() })
const documentTask = (render = vi.fn(renderDone)) => ({
  promise: Promise.resolve({
    numPages: 348,
    getOutline: async () => [{ title: '初识算法', dest: [16] }],
    getPage: async () => ({
      getViewport: ({ scale }: { scale: number }) => ({ width: 600 * scale, height: 800 * scale }),
      render
    })
  }),
  destroy: vi.fn(async () => {})
})

const mountReader = () =>
  mount(PdfBookReader, {
    props: { title: 'Hello 算法', url, resourceId: 1, initialPage: 17 },
    global: { plugins: [createPinia()], stubs: { PdfTextLayer: true } }
  })

afterEach(() => {
  getDocument.mockReset()
  indexedPdfSource.mockReset()
})

describe('PDF 阅读器缩放与文档恢复', () => {
  it('返回按钮的读屏名称和悬停提示都与打开来源一致', async () => {
    indexedPdfSource.mockResolvedValue({ url })
    getDocument.mockReturnValue(documentTask())
    const wrapper = mountReader()
    try {
      await wrapper.setProps({ showBack: true })
      expect(wrapper.get('[aria-label="返回资源列表"]').attributes('title')).toBe('返回资源列表')
      await wrapper.setProps({ backLabel: '返回我的资料' })
      const back = wrapper.get('[aria-label="返回我的资料"]')
      expect(back.attributes('title')).toBe('返回我的资料')
      await back.trigger('click')
      expect(wrapper.emitted('close')).toHaveLength(1)
    } finally {
      wrapper.unmount()
    }
  })

  it('切换整页、放大再重置时只重绘页面，过期渲染不影响新画布与翻页', async () => {
    const cancel = vi.fn()
    let rejectOld!: (err: Error) => void
    const render = vi.fn(renderDone).mockReturnValueOnce({
      promise: new Promise<void>((_, reject) => { rejectOld = reject }),
      cancel
    })
    const task = documentTask(render)
    indexedPdfSource.mockResolvedValue({ url })
    getDocument.mockReturnValue(task)
    const wrapper = mountReader()
    try {
      await vi.waitFor(() => expect(render).toHaveBeenCalled())
      const readout = wrapper.get('.book-reader__readout')
      const page = wrapper.get('[data-page="17"] canvas').element as HTMLCanvasElement
      const originalWidth = page.width
      expect(readout.text()).toBe('适宽')
      await wrapper.get('.book-reader__desktop-only').trigger('click')
      await flushPromises()
      expect(cancel).toHaveBeenCalledTimes(1)
      const fitWidth = page.width
      expect(fitWidth).toBeLessThan(originalWidth)
      expect(readout.text()).toBe('整页')
      await wrapper.get('button[title="放大"]').trigger('click')
      await flushPromises()
      expect(readout.text()).toBe('120%')
      expect(page.width).toBeGreaterThan(fitWidth)
      await readout.trigger('click')
      rejectOld(new Error('过期页面渲染失败'))
      await flushPromises()
      expect(readout.text()).toBe('整页')
      expect(page.width).toBe(fitWidth)
      expect(wrapper.find('[data-page="17"] .book-reader__slot-placeholder').exists()).toBe(false)
      expect(wrapper.get('.book-reader__progress').text()).toContain('第 17 / 348 页')
      expect(wrapper.find('[role="alert"]').exists()).toBe(false)
      expect(getDocument).toHaveBeenCalledTimes(1)
      expect(task.destroy).not.toHaveBeenCalled()
      await wrapper.get('button[aria-label="下一页教材"]').trigger('click')
      expect(wrapper.get('.book-reader__progress').text()).toContain('第 18 / 348 页')
    } finally {
      wrapper.unmount()
    }
  })

  it('分段读取失败且旧文档销毁不返回时仍立即恢复当前页，旧回调不重复加载', async () => {
    const old = documentTask()
    old.destroy.mockReturnValue(new Promise<void>(() => {}))
    const next = documentTask()
    indexedPdfSource.mockResolvedValue({ range: {} })
    getDocument.mockReturnValueOnce(old).mockReturnValueOnce(next)
    const wrapper = mountReader()
    try {
      await vi.waitFor(() => expect(wrapper.find('.book-reader__toc-trigger').exists()).toBe(true))
      const [, , signal, onRangeError] = indexedPdfSource.mock.calls[0]
      await wrapper.get('button[aria-label="下一页教材"]').trigger('click')
      vi.useFakeTimers()
      onRangeError()
      onRangeError()
      await flushPromises()
      expect(signal.aborted).toBe(true)
      expect(old.destroy).toHaveBeenCalledTimes(1)
      expect(getDocument).toHaveBeenCalledTimes(2)
      expect(getDocument.mock.calls[1][0]).toMatchObject({ url, disableRange: true })
      expect(wrapper.get('.book-reader__progress').text()).toContain('第 18 / 348 页')
      expect(wrapper.get('button[aria-label="下一页教材"]').attributes('disabled')).toBeUndefined()
      expect(wrapper.get('button[aria-label="记笔记"]').attributes('disabled')).toBeUndefined()
      await vi.advanceTimersByTimeAsync(5000)
      expect(workerDestroy).toHaveBeenCalledTimes(1)
      expect(wrapper.find('.book-reader__toc-trigger').exists()).toBe(true)
      expect(next.destroy).not.toHaveBeenCalled()
    } finally {
      wrapper.unmount()
    }
    expect(next.destroy).toHaveBeenCalledTimes(1)
  })

  it('原文件同样加载失败时显示重试，手动重试可以继续阅读', async () => {
    const failed = () => ({ destroy: vi.fn(async () => {}), promise: Promise.reject(new Error('服务不可用')) })
    indexedPdfSource.mockResolvedValue({ range: {} })
    getDocument.mockImplementationOnce(failed).mockImplementationOnce(failed).mockReturnValue(documentTask())
    const wrapper = mountReader()
    try {
      await vi.waitFor(() => expect(wrapper.get('[role="alert"]').text()).toContain('书页加载失败'))
      expect(getDocument).toHaveBeenCalledTimes(2)
      await wrapper.get('.book-reader__retry-btn').trigger('click')
      await vi.waitFor(() => expect(wrapper.get('.book-reader__progress').text()).toContain('第 17 / 348 页'))
      expect(wrapper.find('[role="alert"]').exists()).toBe(false)
      expect(getDocument).toHaveBeenCalledTimes(3)
    } finally {
      wrapper.unmount()
    }
  })
})
