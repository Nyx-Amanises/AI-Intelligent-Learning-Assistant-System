import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, shallowRef, watch } from 'vue'
import { useZIndex } from 'element-plus'
import { useModalShell, type ModalShellOptions } from '@/composables/useModalShell'
import { isSurfaceVisible, topVisibleDialog } from '@/utils/dialogSurface'

export type ResizeDirection = 'n' | 's' | 'e' | 'w' | 'ne' | 'nw' | 'se' | 'sw'
type AssistantPanelOptions = Pick<
  ModalShellOptions,
  'visible' | 'panelRef' | 'sidebarRef' | 'launcherRef' | 'mobileMenuRef'
> & {
  onOpen: () => void
  onEscape: (event: KeyboardEvent) => void
}

const PANEL_MIN_WIDTH = 560
const PANEL_MIN_HEIGHT = 440
const PANEL_PAD = 16

/** 管理助手浮窗、阅读器内嵌窗口和工作台的布局、焦点与指针事件。 */
export function useAssistantPanel(options: AssistantPanelOptions) {
  const { visible, panelRef, sidebarRef, launcherRef, mobileMenuRef } = options
  const readerHost = shallowRef<HTMLElement | null>(null)
  const readerSidebarCollapsed = ref(true)
  const modalSidebarCollapsed = ref(false)
  const desktopSidebarCollapsed = computed({
    get: () => (readerHost.value ? readerSidebarCollapsed.value : modalSidebarCollapsed.value),
    set: (value) => {
      if (readerHost.value) readerSidebarCollapsed.value = value
      else modalSidebarCollapsed.value = value
    }
  })
  let readerObserver: MutationObserver | undefined
  const { nextZIndex } = useZIndex()
  const overlayZIndex = ref(0)
  const viewport = reactive({ height: 0, width: 0, top: 0, left: 0 })
  const panelOffset = reactive({ x: 0, y: 0 })
  const panelSize = reactive<{ width: number | null; height: number | null }>({ width: null, height: null })
  const panelDragging = ref(false)
  const panelResizing = ref(false)
  const panelMaximized = ref(false)
  /** 从左侧导航栏进入的全屏 AI 工作台模式：保留左侧 82px 导航栏且禁止缩小窗口。 */
  const workspaceDocked = ref(false)
  let panelDragOrigin: { pointerId: number; startX: number; startY: number; originX: number; originY: number } | null =
    null
  let panelResizeOrigin: {
    pointerId: number
    direction: ResizeDirection
    startX: number
    startY: number
    originWidth: number
    originHeight: number
    originX: number
    originY: number
  } | null = null
  const overlayStyle = computed(() => {
    if (workspaceDocked.value && !isCompactLayout.value) {
      const sidebarWidth =
        document.querySelector<HTMLElement>('.workspace-sidebar')?.getBoundingClientRect().width || 82
      return {
        zIndex: 42,
        top: `${viewport.top}px`,
        left: `${viewport.left + sidebarWidth}px`,
        width: `${Math.max(0, viewport.width - sidebarWidth)}px`,
        height: `${viewport.height}px`
      }
    }
    // 移动端通过底栏打开 AI 助教时，保留下方 4 格导航栏，不遮挡切换入口
    if (workspaceDocked.value && viewport.width <= 760 && !readerHost.value) {
      const bottomNavHeight = document.querySelector<HTMLElement>('.bottom-nav')?.getBoundingClientRect().height || 62
      return {
        zIndex: 35,
        top: `${viewport.top}px`,
        left: `${viewport.left}px`,
        width: `${viewport.width}px`,
        height: `${Math.max(0, viewport.height - bottomNavHeight)}px`
      }
    }
    return {
      zIndex: overlayZIndex.value,
      top: `${viewport.top}px`,
      left: `${viewport.left}px`,
      width: `${viewport.width}px`,
      height: `${viewport.height}px`
    }
  })
  const panelStyle = computed(() => {
    if (isCompactLayout.value || panelMaximized.value) return undefined
    const style: Record<string, string> = {}
    if (panelSize.width) style.width = `${panelSize.width}px`
    if (panelSize.height) style.height = `${panelSize.height}px`
    if (panelOffset.x !== 0 || panelOffset.y !== 0) {
      style.transform = `translate3d(${panelOffset.x}px, ${panelOffset.y}px, 0)`
    }
    return Object.keys(style).length ? style : undefined
  })

  const clampPanelOffset = (nextX: number, nextY: number, widthOverride?: number, heightOverride?: number) => {
    const panel = panelRef.value
    const pw = widthOverride ?? panel?.offsetWidth ?? 900
    const ph = heightOverride ?? panel?.offsetHeight ?? 760
    const vw = viewport.width || window.innerWidth
    const vh = viewport.height || window.innerHeight
    // 阅读浮窗以右侧为原点，普通弹窗以视口中心为原点。
    const maxShiftX = Math.max(0, (vw - pw) / 2 - PANEL_PAD)
    const maxShiftY = Math.max(0, (vh - ph) / 2 - PANEL_PAD)
    return {
      x: readerHost.value
        ? Math.min(0, Math.max(-2 * maxShiftX, nextX))
        : Math.min(maxShiftX, Math.max(-maxShiftX, nextX)),
      y: Math.min(maxShiftY, Math.max(-maxShiftY, nextY))
    }
  }

  const onPanelPointerMove = (event: PointerEvent) => {
    if (!panelDragOrigin || event.pointerId !== panelDragOrigin.pointerId) return
    const clamped = clampPanelOffset(
      panelDragOrigin.originX + (event.clientX - panelDragOrigin.startX),
      panelDragOrigin.originY + (event.clientY - panelDragOrigin.startY)
    )
    panelOffset.x = clamped.x
    panelOffset.y = clamped.y
  }

  const stopPanelDrag = () => {
    if (!panelDragOrigin) return
    panelDragOrigin = null
    panelDragging.value = false
    window.removeEventListener('pointermove', onPanelPointerMove)
    window.removeEventListener('pointerup', stopPanelDrag)
    window.removeEventListener('pointercancel', stopPanelDrag)
  }

  const startPanelDrag = (event: PointerEvent) => {
    if (isCompactLayout.value || panelMaximized.value || !event.isPrimary || event.button !== 0) return
    panelDragOrigin = {
      pointerId: event.pointerId,
      startX: event.clientX,
      startY: event.clientY,
      originX: panelOffset.x,
      originY: panelOffset.y
    }
    panelDragging.value = true
    window.addEventListener('pointermove', onPanelPointerMove)
    window.addEventListener('pointerup', stopPanelDrag)
    window.addEventListener('pointercancel', stopPanelDrag)
  }

  const onPanelResizeMove = (event: PointerEvent) => {
    if (!panelResizeOrigin || event.pointerId !== panelResizeOrigin.pointerId) return
    const vw = viewport.width || window.innerWidth
    const vh = viewport.height || window.innerHeight
    const maxW = Math.max(PANEL_MIN_WIDTH, vw - PANEL_PAD * 2)
    const maxH = Math.max(PANEL_MIN_HEIGHT, vh - PANEL_PAD * 2)
    const dx = event.clientX - panelResizeOrigin.startX
    const dy = event.clientY - panelResizeOrigin.startY
    const dir = panelResizeOrigin.direction

    let nextWidth = panelResizeOrigin.originWidth
    let nextHeight = panelResizeOrigin.originHeight
    let nextX = panelResizeOrigin.originX
    let nextY = panelResizeOrigin.originY

    if (dir.includes('e')) {
      const rawW = Math.min(maxW, Math.max(PANEL_MIN_WIDTH, panelResizeOrigin.originWidth + dx))
      nextX = panelResizeOrigin.originX + (rawW - panelResizeOrigin.originWidth) * (readerHost.value ? 1 : 0.5)
      nextWidth = rawW
    } else if (dir.includes('w')) {
      const rawW = Math.min(maxW, Math.max(PANEL_MIN_WIDTH, panelResizeOrigin.originWidth - dx))
      nextX = panelResizeOrigin.originX - (rawW - panelResizeOrigin.originWidth) * (readerHost.value ? 0 : 0.5)
      nextWidth = rawW
    }

    if (dir.includes('s')) {
      const rawH = Math.min(maxH, Math.max(PANEL_MIN_HEIGHT, panelResizeOrigin.originHeight + dy))
      nextY = panelResizeOrigin.originY + (rawH - panelResizeOrigin.originHeight) / 2
      nextHeight = rawH
    } else if (dir.includes('n')) {
      const rawH = Math.min(maxH, Math.max(PANEL_MIN_HEIGHT, panelResizeOrigin.originHeight - dy))
      nextY = panelResizeOrigin.originY - (rawH - panelResizeOrigin.originHeight) / 2
      nextHeight = rawH
    }

    panelSize.width = Math.round(nextWidth)
    panelSize.height = Math.round(nextHeight)
    const clamped = clampPanelOffset(nextX, nextY, panelSize.width, panelSize.height)
    panelOffset.x = clamped.x
    panelOffset.y = clamped.y
  }

  const stopPanelResize = () => {
    if (!panelResizeOrigin) return
    panelResizeOrigin = null
    panelResizing.value = false
    window.removeEventListener('pointermove', onPanelResizeMove)
    window.removeEventListener('pointerup', stopPanelResize)
    window.removeEventListener('pointercancel', stopPanelResize)
  }

  const startPanelResize = (direction: ResizeDirection, event: PointerEvent) => {
    if (isCompactLayout.value || panelMaximized.value || !event.isPrimary || event.button !== 0 || !panelRef.value)
      return
    event.preventDefault()
    event.stopPropagation()
    panelResizeOrigin = {
      pointerId: event.pointerId,
      direction,
      startX: event.clientX,
      startY: event.clientY,
      originWidth: panelRef.value.offsetWidth,
      originHeight: panelRef.value.offsetHeight,
      originX: panelOffset.x,
      originY: panelOffset.y
    }
    panelResizing.value = true
    window.addEventListener('pointermove', onPanelResizeMove)
    window.addEventListener('pointerup', stopPanelResize)
    window.addEventListener('pointercancel', stopPanelResize)
  }

  const togglePanelMaximize = async () => {
    stopPanelDrag()
    stopPanelResize()
    panelMaximized.value = !panelMaximized.value
    await nextTick()
    if (!panelMaximized.value) syncViewport()
  }

  const syncViewport = () => {
    const visual = window.visualViewport
    viewport.height = visual?.height || window.innerHeight
    viewport.width = visual?.width || window.innerWidth
    viewport.top = visual?.offsetTop || 0
    viewport.left = visual?.offsetLeft || 0
    if (panelSize.width) {
      panelSize.width = Math.min(panelSize.width, Math.max(PANEL_MIN_WIDTH, viewport.width - PANEL_PAD * 2))
    }
    if (panelSize.height) {
      panelSize.height = Math.min(panelSize.height, Math.max(PANEL_MIN_HEIGHT, viewport.height - PANEL_PAD * 2))
    }
    if (!panelMaximized.value && (panelOffset.x !== 0 || panelOffset.y !== 0)) {
      const clamped = clampPanelOffset(
        panelOffset.x,
        panelOffset.y,
        panelSize.width ?? undefined,
        panelSize.height ?? undefined
      )
      panelOffset.x = clamped.x
      panelOffset.y = clamped.y
    }
  }

  const handleWindowEscape = (event: KeyboardEvent) => {
    if (event.key !== 'Escape' || event.defaultPrevented || event.isComposing) return
    if (!visible.value || !workspaceDocked.value) return
    if (panelRef.value?.contains(document.activeElement)) return
    options.onEscape(event)
  }

  onMounted(() => {
    syncViewport()
    window.addEventListener('resize', syncViewport)
    window.addEventListener('keydown', handleWindowEscape)
    window.visualViewport?.addEventListener('resize', syncViewport)
    window.visualViewport?.addEventListener('scroll', syncViewport)
  })

  onBeforeUnmount(() => {
    readerObserver?.disconnect()
    stopPanelDrag()
    stopPanelResize()
    window.removeEventListener('resize', syncViewport)
    window.removeEventListener('keydown', handleWindowEscape)
    window.visualViewport?.removeEventListener('resize', syncViewport)
    window.visualViewport?.removeEventListener('scroll', syncViewport)
  })

  let pendingOpenMaximized: boolean | null = null
  const {
    isCompactLayout,
    mobileSidebarOpen,
    openPanel,
    closePanel,
    openMobileSidebar,
    closeMobileSidebar,
    handlePanelKeydown
  } = useModalShell({
    visible,
    panelRef,
    sidebarRef,
    launcherRef,
    mobileMenuRef,
    externalFocusTrap: true,
    isModal: () => !readerHost.value && !workspaceDocked.value,
    onOpen: () => {
      const requestedMax = pendingOpenMaximized
      pendingOpenMaximized = null
      const { element } = topVisibleDialog()
      const reader =
        !requestedMax && element?.matches('.resource-source-dialog, .material-detail-dialog') ? element : null
      if (reader || readerHost.value) {
        panelSize.width = null
        panelSize.height = null
        panelMaximized.value = false
      }
      readerHost.value = reader
      if (requestedMax === true && !reader) {
        workspaceDocked.value = true
        panelMaximized.value = true
      } else {
        workspaceDocked.value = false
        if (!reader && requestedMax !== null) {
          panelMaximized.value = requestedMax
        }
      }
      if (reader) {
        readerSidebarCollapsed.value = true
        // Element Plus hides dialogs after their leave transition and can keep their content mounted.
        readerObserver = new MutationObserver(() => {
          if (!reader.isConnected || !isSurfaceVisible(reader)) closePanel()
        })
        for (
          let ancestor: HTMLElement | null = reader;
          ancestor && ancestor !== document.documentElement;
          ancestor = ancestor.parentElement
        ) {
          readerObserver.observe(ancestor, {
            childList: true,
            attributes: true,
            attributeFilter: ['style', 'class', 'hidden']
          })
        }
      }
      overlayZIndex.value = nextZIndex()
      panelOffset.x = 0
      panelOffset.y = 0
      syncViewport()
      mobileSidebarOpen.value = false
      options.onOpen()
    }
  })

  const trapPanelFocus = computed(() => (!readerHost.value && !workspaceDocked.value) || mobileSidebarOpen.value)
  watch(visible, (open) => {
    if (open) return
    workspaceDocked.value = false
    readerObserver?.disconnect()
    readerObserver = undefined
    stopPanelDrag()
    stopPanelResize()
  })

  const openWithMode = (maximized: boolean) => {
    if (visible.value) {
      if (maximized && !readerHost.value) {
        workspaceDocked.value = true
        panelMaximized.value = true
      } else if (!maximized) {
        workspaceDocked.value = false
        panelMaximized.value = false
      }
      return
    }
    pendingOpenMaximized = maximized
    openPanel()
  }

  const openFloatingPanel = () => {
    pendingOpenMaximized = false
    openPanel()
  }

  return {
    readerHost,
    desktopSidebarCollapsed,
    panelMaximized,
    workspaceDocked,
    panelDragging,
    panelResizing,
    viewport,
    overlayStyle,
    overlayZIndex,
    panelStyle,
    isCompactLayout,
    mobileSidebarOpen,
    openPanel,
    closePanel,
    openMobileSidebar,
    closeMobileSidebar,
    handlePanelKeydown,
    trapPanelFocus,
    startPanelDrag,
    startPanelResize,
    togglePanelMaximize,
    openWithMode,
    openFloatingPanel
  }
}
