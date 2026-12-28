import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { nextTick } from 'vue'
import { describe, expect, it, vi } from 'vitest'
import { useRecentReading } from '@/composables/useRecentReading'
import { useUserStore } from '@/stores/user'
import RecentReadingStrip from '@/components/resources/RecentReadingStrip.vue'
import PdfBookReader from '@/components/resources/PdfBookReader.vue'
import PdfBookToolbar from '@/components/resources/PdfBookToolbar.vue'

vi.mock('@/utils/pdfPageIndex', () => ({ indexedPdfSource: async (url: string) => ({ url }), PDF_RANGE_SIZE: 1024 }))
vi.mock('@/utils/pdfReadingSource', () => ({ createPdfReadingSource: () => ({ dispose: vi.fn() }) }))
vi.mock('pdfjs-dist', () => ({
  GlobalWorkerOptions: {},
  PDFWorker: class { destroy = vi.fn() },
  PDFDataRangeTransport: class {},
  getDocument: () => ({
    destroy: vi.fn(),
    promise: Promise.resolve({
      numPages: 12,
      getOutline: async () => [],
      getPage: async () => ({
        getViewport: () => ({ width: 612, height: 792 }),
        render: () => ({ promise: Promise.resolve(), cancel: vi.fn() })
      })
    })
  })
}))

const url = '/open-books/example/book.pdf'
const record = { resourceId: 3, title: '教材 A', currentChapter: 3, totalChapters: 13, percent: 23 }

describe('最近阅读按账号保存和恢复', () => {
  it('访客与不同账号的书目、折叠状态、页码和章节彼此独立，刷新后仍能恢复', async () => {
    const pinia = createPinia()
    const history = useRecentReading(pinia)
    const user = useUserStore(pinia)
    const strip = mount(RecentReadingStrip, { global: { plugins: [pinia], stubs: { ResourceCover: true, AppIcon: true } } })
    history.recordRecentReading({ ...record, title: '访客教材', currentChapter: 1 })
    history.savePosition(url, 5)
    user.setLogin('session-7', { id: 7 })
    expect(history.recentReadings).toEqual([])
    expect(history.readPosition(url)).toBeUndefined()
    history.recordRecentReading(record)
    history.savePosition(url + '?v=ocr-1', 91)
    await nextTick()
    expect(strip.text()).toContain('第 3 / 13 节')
    expect(strip.text()).toContain('23%')
    await strip.get('.recent-strip__main').trigger('click')
    expect(strip.emitted('open')?.[0]?.[0]).toMatchObject(record)
    await strip.get('.recent-strip__toggle').trigger('click')
    user.logout()
    await nextTick()
    expect(strip.text()).toContain('访客教材')
    expect(history.readPosition(3)).toBe(1)
    expect(history.readPosition(url)).toBe(5)
    user.setLogin('session-8', { id: 8 })
    await nextTick()
    expect(strip.find('.recent-strip').exists()).toBe(false)
    expect(history.readPosition(url)).toBeUndefined()
    expect(history.readPosition(3)).toBeUndefined()
    history.recordRecentReading({ ...record, title: '教材 B', currentChapter: 10 })
    history.savePosition(url, 10)
    history.clearRecentReadings()
    user.setLogin('different-session-7', { id: 7 })
    expect(history.recentReadings[0]).toMatchObject(record)
    expect(history.collapsed).toBe(true)
    strip.unmount()
    const refreshed = useRecentReading(createPinia())
    expect(refreshed.recentReadings[0]).toMatchObject(record)
    expect(refreshed.readPosition(3)).toBe(3)
    expect(refreshed.readPosition(url + '?v=ocr-2')).toBe(91)
  })

  it('旧公共记录无法确认归属，游客与登录用户都不自动继承，等待个人资料期间暂停写入', () => {
    localStorage.setItem('xingyue-recent-reading', JSON.stringify([record]))
    localStorage.setItem('book-page:' + url, '123')
    const pinia = createPinia()
    const history = useRecentReading(pinia)
    const user = useUserStore(pinia)
    expect(history.recentReadings).toEqual([])
    expect(history.readPosition(url)).toBeUndefined()
    user.setLogin('account', null)
    history.recordRecentReading(record)
    history.savePosition(url, 40)
    user.setProfile({ id: 7 })
    expect(history.recentReadings).toEqual([])
    expect(history.readPosition(url)).toBeUndefined()
    user.logout()
    expect(history.recentReadings).toEqual([])
    expect(history.readPosition(url)).toBeUndefined()
    expect(localStorage.getItem('book-page:' + url)).toBe('123')
  })

  it('超出最近书目容量后，从书架再次打开仍能恢复原章节', () => {
    const history = useRecentReading(createPinia())
    history.recordRecentReading(record)
    for (let id = 10; id < 17; id++) history.recordRecentReading({ ...record, resourceId: id, currentChapter: 1 })
    expect(history.recentReadings).toHaveLength(6)
    expect(history.recentReadings.some(item => item.resourceId === 3)).toBe(false)
    expect(history.readPosition(3)).toBe(3)
  })

  it('PDF 分账号保存页码，切换账号不带入旧页码，显式跳转仍优先且不越界', async () => {
    const pinia = createPinia()
    const user = useUserStore(pinia)
    const history = useRecentReading(pinia)
    const mountPdf = (initialPage?: number) => mount(PdfBookReader, {
      props: { title: '教材', url: url + '?v=2', initialPage },
      global: { plugins: [pinia], stubs: { PdfBookToolbar: true, PdfTextLayer: true } }
    })
    user.setLogin('session-7', { id: 7 })
    history.savePosition(url, 9)
    const first = mountPdf()
    await vi.waitFor(() => expect(first.emitted('pageChange')?.[0]).toEqual([9]))
    first.getComponent(PdfBookToolbar).vm.$emit('go-to-page', 7)
    await vi.waitFor(() => expect(history.readPosition(url)).toBe(7))
    first.getComponent(PdfBookToolbar).vm.$emit('go-to-page', 6)
    user.setLogin('session-8', { id: 8 })
    expect(first.emitted('close')).toBeTruthy()
    await flushPromises()
    first.unmount()
    expect(history.readPosition(url)).toBeUndefined()
    const second = mountPdf()
    await vi.waitFor(() => expect(second.emitted('pageChange')?.[0]).toEqual([1]))
    second.unmount()
    user.setLogin('session-7', { id: 7 })
    expect(history.readPosition(url)).toBe(7)
    const linked = mountPdf(30)
    await vi.waitFor(() => expect(linked.emitted('pageChange')?.[0]).toEqual([12]))
    linked.unmount()
  })
})
