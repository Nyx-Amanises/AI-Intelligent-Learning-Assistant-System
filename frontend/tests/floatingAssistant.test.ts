import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import FloatingAssistant from '@/components/FloatingAssistant.vue'

let frameId = 0
const frames = new Map<number, FrameRequestCallback>()
const rect = (left = 0, top = 0, width = 1200, height = 800) =>
  ({
    left,
    top,
    width,
    height,
    right: left + width,
    bottom: top + height,
    x: left,
    y: top,
    toJSON: () => ({})
  }) as DOMRect

async function settleSurface() {
  await flushPromises()
  // happy-dom batches MutationObserver callbacks on a timer; flush them before rAF.
  await new Promise((resolve) => window.setTimeout(resolve, 0))
  const pending = [...frames.values()]
  frames.clear()
  pending.forEach((callback) => callback(0))
  await flushPromises()
}

function pointerEvent(type: string, clientX: number, clientY: number) {
  const event = new Event(type, { bubbles: true })
  Object.defineProperties(event, {
    pointerId: { value: 9 },
    isPrimary: { value: true },
    button: { value: 0 },
    clientX: { value: clientX },
    clientY: { value: clientY }
  })
  return event
}

describe('搜索弹窗中的悬浮助手入口', () => {
  beforeEach(() => {
    frames.clear()
    vi.spyOn(window, 'requestAnimationFrame').mockImplementation((callback) => {
      frames.set(++frameId, callback)
      return frameId
    })
    vi.spyOn(window, 'cancelAnimationFrame').mockImplementation((id) => {
      frames.delete(id)
    })
    vi.stubGlobal(
      'ResizeObserver',
      class {
        observe() {}
        disconnect() {}
      }
    )
    vi.spyOn(HTMLElement.prototype, 'getClientRects').mockImplementation(function (this: HTMLElement) {
      if (this.style.display === 'none') return [] as unknown as DOMRectList
      for (let node = this.parentElement; node; node = node.parentElement) {
        if (node.style.display === 'none') return [] as unknown as DOMRectList
      }
      return [rect()] as unknown as DOMRectList
    })
    vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (this: HTMLElement) {
      return this.classList.contains('search-palette') ? rect(320, 80, 560, 300) : rect()
    })
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    document.body.innerHTML = ''
  })

  it('搜索打开及退出动画期间隐藏入口，关闭后恢复原位置且不污染保存坐标', async () => {
    const wrapper = mount(FloatingAssistant, { props: { open: false }, global: { stubs: { AssistantMark: true } } })
    await settleSurface()
    const button = document.querySelector<HTMLButtonElement>('.floating-assistant')!
    button.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }))
    button.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowUp', bubbles: true }))
    await settleSurface()
    const originalTransform = button.style.transform
    const originalPreference = localStorage.getItem('learning-assistant-position')

    await wrapper.setProps({ suppressed: true })
    const overlay = document.createElement('div')
    overlay.className = 'el-overlay workspace-search-overlay'
    overlay.innerHTML = '<div class="el-dialog search-palette">搜索结果</div>'
    document.body.append(overlay)
    await settleSurface()
    expect(button.style.display).toBe('none')
    expect(button.disabled).toBe(true)
    expect(button.parentElement).toBe(document.body)
    expect(overlay.contains(button)).toBe(false)
    button.dispatchEvent(new MouseEvent('click', { detail: 0, bubbles: true }))
    expect(wrapper.emitted('open')).toBeUndefined()

    await wrapper.setProps({ suppressed: false })
    await settleSurface()
    expect(button.style.display).toBe('none')
    overlay.style.display = 'none'
    await settleSurface()
    expect(button.style.display).not.toBe('none')
    expect(button.disabled).toBe(false)
    expect(button.style.transform).toBe(originalTransform)
    expect(localStorage.getItem('learning-assistant-position')).toBe(originalPreference)
    wrapper.unmount()
  })

  it('拖动中打开搜索会取消指针捕获，后续抬起不能打开助手或改写位置', async () => {
    const wrapper = mount(FloatingAssistant, { props: { open: false }, global: { stubs: { AssistantMark: true } } })
    await settleSurface()
    const button = document.querySelector<HTMLButtonElement>('.floating-assistant')!
    const originalTransform = button.style.transform
    let captured = false
    button.setPointerCapture = vi.fn(() => {
      captured = true
    })
    button.hasPointerCapture = vi.fn(() => captured)
    button.releasePointerCapture = vi.fn(() => {
      captured = false
    })
    button.dispatchEvent(pointerEvent('pointerdown', 900, 500))
    button.dispatchEvent(pointerEvent('pointermove', 800, 400))
    await flushPromises()
    expect(button.style.transform).not.toBe(originalTransform)
    await wrapper.setProps({ suppressed: true })
    expect(button.releasePointerCapture).toHaveBeenCalledWith(9)
    button.dispatchEvent(pointerEvent('pointerup', 800, 400))
    await wrapper.setProps({ suppressed: false })
    await settleSurface()
    expect(button.style.transform).toBe(originalTransform)
    expect(wrapper.emitted('open')).toBeUndefined()
    expect(localStorage.getItem('learning-assistant-position')).toBeNull()
    wrapper.unmount()
  })

  it('搜索结束后恢复到原阅读工具栏，搜索不会成为 Teleport 宿主', async () => {
    const reader = document.createElement('div')
    reader.className = 'el-dialog resource-source-dialog--reading'
    reader.innerHTML = '<span class="resource-reader-assistant-slot"></span>'
    document.body.append(reader)
    const wrapper = mount(FloatingAssistant, { props: { open: false }, global: { stubs: { AssistantMark: true } } })
    await settleSurface()
    const button = document.querySelector<HTMLButtonElement>('.floating-assistant')!
    const slot = reader.querySelector('.resource-reader-assistant-slot')!
    expect(button.parentElement).toBe(slot)
    const search = document.createElement('div')
    search.className = 'el-dialog search-palette'
    document.body.append(search)
    await wrapper.setProps({ suppressed: true })
    await settleSurface()
    expect(button.parentElement).toBe(slot)
    expect(button.style.display).toBe('none')
    search.remove()
    await wrapper.setProps({ suppressed: false })
    await settleSurface()
    expect(button.parentElement).toBe(slot)
    expect(button.style.display).not.toBe('none')
    expect(button.style.transform).toBe('none')
    wrapper.unmount()
  })

  it('打开阅读总结等普通弹窗时，悬浮助手不被限制在弹窗内，保持在 body 上并提升层级', async () => {
    const wrapper = mount(FloatingAssistant, { props: { open: false }, global: { stubs: { AssistantMark: true } } })
    await settleSurface()
    const overlay = document.createElement('div')
    overlay.className = 'el-overlay'
    overlay.style.zIndex = '2025'
    overlay.innerHTML = '<div class="el-dialog summary-dialog summary-reader">总结正文</div>'
    document.body.append(overlay)
    await settleSurface()

    const button = document.querySelector<HTMLButtonElement>('.floating-assistant')!
    expect(button.parentElement).toBe(document.body)
    expect(overlay.contains(button)).toBe(false)
    expect(Number(button.style.zIndex)).toBeGreaterThan(2025)
    wrapper.unmount()
  })
})
