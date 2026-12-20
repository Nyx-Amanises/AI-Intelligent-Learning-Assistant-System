import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { reactive } from 'vue'
import SelectionAssistant from '@/components/SelectionAssistant.vue'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'
import { selectionQuestionPrompt } from '@/utils/selectionAssistant'

vi.mock('vue-router', () => ({ useRoute: () => reactive({ fullPath: '/resources' }) }))

afterEach(() => {
  window.getSelection()?.removeAllRanges()
  localStorage.clear()
})

describe('划词问 AI 与摘录到笔记', () => {
  it('保留选文、标题和页码，超长选文仍低于消息长度限制', () => {
    const prompt = selectionQuestionPrompt({
      text: '选文'.repeat(5000),
      title: '标题'.repeat(1000),
      page: 12,
      sourceType: 'material',
      sourceId: '42'
    })
    expect(prompt).toContain('第 12 页（资料 ID：42）')
    expect(prompt).toContain('引用前 3000 字')
    expect(prompt.length).toBeLessThan(4000)
  })

  it('选择阅读正文显示入口，点击只带选文打开草稿，输入框选文不显示入口', async () => {
    const source = document.createElement('article')
    source.dataset.aiSourceTitle = '线性代数'
    source.dataset.aiSourceId = '88'
    source.dataset.aiSourceType = 'resource'
    source.innerHTML = '<p data-page="7">向量空间</p><textarea>用户草稿</textarea>'
    document.body.append(source)
    const textNode = source.querySelector('p')!.firstChild!
    const range = document.createRange()
    range.selectNodeContents(textNode)
    window.getSelection()!.removeAllRanges()
    window.getSelection()!.addRange(range)
    const rect = { width: 100, height: 20, top: 120, bottom: 140, left: 80 }
    vi.spyOn(Range.prototype, 'getClientRects').mockReturnValue([rect] as unknown as DOMRectList)
    const raf = vi.spyOn(window, 'requestAnimationFrame').mockImplementation((callback) => {
      callback(0)
      return 1
    })
    const wrapper = mount(SelectionAssistant, { global: { stubs: { AppIcon: true } } })
    document.dispatchEvent(new Event('selectionchange'))
    await flushPromises()
    const button = document.querySelector<HTMLButtonElement>('[aria-label="引用选中文字向 AI 提问"]')
    expect(button).not.toBeNull()
    button!.click()
    await flushPromises()
    expect(wrapper.emitted('ask')?.[0]).toEqual([{ prompt: expect.stringContaining('来源：《线性代数》，第 7 页') }])
    expect(wrapper.emitted('ask')?.[0]).toEqual([{ prompt: expect.stringContaining('向量空间') }])
    expect(document.querySelector('[aria-label="引用选中文字向 AI 提问"]')).toBeNull()

    // 重新选中后点击「摘录到笔记」，应自动填入书名、页码和选文
    localStorage.setItem('token', 'mock-token')
    const noteRange = document.createRange()
    noteRange.selectNodeContents(textNode)
    window.getSelection()!.removeAllRanges()
    window.getSelection()!.addRange(noteRange)
    document.dispatchEvent(new Event('selectionchange'))
    await flushPromises()
    const excerptButton = document.querySelector<HTMLButtonElement>('[aria-label="摘录选中文字到笔记"]')
    expect(excerptButton).not.toBeNull()
    excerptButton!.click()
    await flushPromises()
    const { request } = useNoteWorkspace()
    expect(request.value?.context).toEqual({
      sourceType: 'RESOURCE',
      sourceId: 88,
      pageNumber: 7,
      sourceTitle: '线性代数',
      sourceExcerpt: '向量空间'
    })

    const inputRange = document.createRange()
    inputRange.selectNodeContents(source.querySelector('textarea')!)
    window.getSelection()!.addRange(inputRange)
    document.dispatchEvent(new Event('selectionchange'))
    await flushPromises()
    expect(document.querySelector('[aria-label="引用选中文字向 AI 提问"]')).toBeNull()
    raf.mockRestore()
    wrapper.unmount()
    source.remove()
  })
})
