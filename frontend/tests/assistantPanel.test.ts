import { enableAutoUnmount, mount } from '@vue/test-utils'
import { defineComponent, h, nextTick, ref } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import AssistantDropZone from '@/components/assistant/AssistantDropZone.vue'
import AssistantResizeHandles from '@/components/assistant/AssistantResizeHandles.vue'
import { useAssistantPanel } from '@/composables/useAssistantPanel'
import { appendAssistantPrompt, assistantQuickPrompts } from '@/utils/assistantPrompts'

vi.mock('element-plus', () => ({ useZIndex: () => ({ nextZIndex: () => 2027 }) }))

enableAutoUnmount(afterEach)

describe('助手快捷提问与引用', () => {
  it('空白会话使用当前页面的建议，有对话后保持原会话主题', () => {
    const currentContextType = 'MATERIALS'
    expect(assistantQuickPrompts({ currentContextType, messages: [] }, 'PRACTICE_SESSION')[0]).toContain('练习')
    const messages = [{ id: 1, role: 'USER' }]
    expect(assistantQuickPrompts({ currentContextType, messages }, 'PRACTICE_SESSION')[0]).toContain('附件')
  })

  it('相同提问不重复填入，保留草稿原有格式，超过输入框上限时放弃拼接', () => {
    expect(appendAssistantPrompt(' 解释 ', '解释')).toBe('解释')
    expect(appendAssistantPrompt(' 草稿', '解释')).toBe(' 草稿\n\n解释')
    expect(appendAssistantPrompt('字'.repeat(3996), '解释')).toHaveLength(4000)
    expect(appendAssistantPrompt('字'.repeat(3997), '解释')).toBeNull()
  })
})

function pointer(type: string, clientX = 0, clientY = 0, pointerId = 1) {
  return Object.assign(new Event(type), { pointerId, button: 0, isPrimary: true, clientX, clientY }) as PointerEvent
}

function mountPanel() {
  const visible = ref(false)
  const panelRef = ref<HTMLElement | null>(null)
  const onOpen = vi.fn()
  const onEscape = vi.fn()
  let panel!: ReturnType<typeof useAssistantPanel>
  const wrapper = mount(
    defineComponent({
      setup() {
        panel = useAssistantPanel({
          visible,
          panelRef,
          sidebarRef: ref(null),
          launcherRef: ref(null),
          mobileMenuRef: ref(null),
          onOpen,
          onEscape
        })
        return () => h('div', { ref: panelRef }, [h(AssistantResizeHandles, { onResize: panel.startPanelResize })])
      }
    })
  )
  Object.defineProperties(wrapper.element, {
    offsetWidth: { value: 800 },
    offsetHeight: { value: 500 }
  })
  return { panel, wrapper, visible, onOpen, onEscape }
}

describe('助手窗口布局与收起', () => {
  beforeEach(() => {
    vi.stubGlobal('visualViewport', undefined)
    vi.stubGlobal('innerWidth', 1200)
    vi.stubGlobal('innerHeight', 800)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    document.body.innerHTML = ''
  })

  it('仅响应发起拖动的指针，保留视口边距，收起后停止监听并在重开时重置位置', async () => {
    const { panel, onOpen } = mountPanel()
    panel.openFloatingPanel()
    await nextTick()
    expect(document.body.style.overflow).toBe('hidden')
    panel.startPanelDrag(pointer('pointerdown'))
    window.dispatchEvent(pointer('pointermove', 10, 20, 2))
    expect(panel.panelStyle.value).toBeUndefined()
    window.dispatchEvent(pointer('pointermove', 2000, 2000))
    expect(panel.panelStyle.value?.transform).toBe('translate3d(184px, 134px, 0)')
    panel.closePanel()
    await nextTick()
    expect(panel.panelDragging.value).toBe(false)
    expect(document.body.style.overflow).not.toBe('hidden')
    panel.openPanel()
    await nextTick()
    window.dispatchEvent(pointer('pointermove', 10, 20))
    expect(panel.panelStyle.value).toBeUndefined()
    expect(onOpen).toHaveBeenCalledTimes(2)
  })

  it('八个缩放手柄使用正确方向，取消后忽略移动，最大化期间禁止拖拽', async () => {
    const { panel, wrapper } = mountPanel()
    panel.openPanel()
    await nextTick()
    expect(wrapper.findAll('.assistant-resize-handle')).toHaveLength(8)
    wrapper.get('.assistant-resize-handle--nw').element.dispatchEvent(pointer('pointerdown'))
    window.dispatchEvent(pointer('pointermove', 40, 20))
    const resized = { width: '760px', height: '480px', transform: 'translate3d(20px, 10px, 0)' }
    expect(panel.panelStyle.value).toEqual(resized)
    window.dispatchEvent(pointer('pointercancel'))
    window.dispatchEvent(pointer('pointermove', 600, 500))
    expect(panel.panelStyle.value).toEqual(resized)
    await panel.togglePanelMaximize()
    panel.startPanelDrag(pointer('pointerdown'))
    expect(panel.panelDragging.value).toBe(false)
    expect(panel.panelStyle.value).toBeUndefined()
    await panel.togglePanelMaximize()
    expect(panel.panelStyle.value).toEqual(resized)
  })

  it('工作台保留导航，不锁页面滚动，在面板外响应 Escape', async () => {
    const { panel, onEscape } = mountPanel()
    panel.openWithMode(true)
    await nextTick()
    expect(panel.overlayStyle.value).toMatchObject({ left: '82px', width: '1118px' })
    expect(panel.trapPanelFocus.value).toBe(false)
    expect(document.body.style.overflow).not.toBe('hidden')
    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }))
    expect(onEscape).toHaveBeenCalledOnce()
    panel.closePanel()
    await nextTick()
    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }))
    expect(onEscape).toHaveBeenCalledOnce()
  })

  it('阅读窗口靠右定位，隐藏阅读器时同步收起助教', async () => {
    const reader = document.createElement('div')
    reader.className = 'el-dialog material-detail-dialog'
    reader.getClientRects = () => [reader.getBoundingClientRect()] as unknown as DOMRectList
    document.body.append(reader)
    const { panel, visible } = mountPanel()
    panel.openFloatingPanel()
    await nextTick()
    expect(panel.readerHost.value).toBe(reader)
    expect(panel.desktopSidebarCollapsed.value).toBe(true)
    panel.startPanelDrag(pointer('pointerdown'))
    window.dispatchEvent(pointer('pointermove', -1200, 0))
    expect(panel.panelStyle.value?.transform).toBe('translate3d(-368px, 0px, 0)')
    reader.style.display = 'none'
    await vi.waitFor(() => expect(visible.value).toBe(false))
    expect(panel.panelDragging.value).toBe(false)
  })

  it('嵌套拖入期间保留文件遮罩，释放时只向会话传一次附件', async () => {
    const wrapper = mount(AssistantDropZone, { slots: { default: '<button>发送</button>' } })
    const files = [new File(['a'], '笔记.txt')]
    const dataTransfer = { types: ['Files'], files }
    await wrapper.trigger('dragenter', { dataTransfer: { types: ['text'] } })
    expect(wrapper.find('.assistant-drop-mask').exists()).toBe(false)
    await wrapper.trigger('dragenter', { dataTransfer })
    await wrapper.get('button').trigger('dragenter', { dataTransfer })
    await wrapper.get('button').trigger('dragleave', { dataTransfer })
    expect(wrapper.find('.assistant-drop-mask').exists()).toBe(true)
    await wrapper.get('button').trigger('drop', { dataTransfer })
    expect(wrapper.emitted('addFiles')).toEqual([[files]])
    expect(wrapper.find('.assistant-drop-mask').exists()).toBe(false)
  })
})
