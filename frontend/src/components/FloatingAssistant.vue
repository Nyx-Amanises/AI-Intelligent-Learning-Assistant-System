<template>
  <Teleport :to="portalTarget">
    <button
      v-show="!launcherHidden"
      ref="buttonRef"
      type="button"
      class="floating-assistant"
      :class="{
        'floating-assistant--dragging': dragging,
        'floating-assistant--in-dialog': inDialog,
        'floating-assistant--docked': docked,
        'floating-assistant--tucked': !docked && tucked && !dragging,
        'floating-assistant--left': !docked && currentSide === 'left',
        'floating-assistant--right': !docked && currentSide === 'right'
      }"
      :style="{
        transform: docked ? 'none' : `translate3d(${renderX}px, ${position.y}px, 0)`,
        zIndex: docked ? undefined : floatingZIndex,
        '--assistant-width': `${docked ? 34 : WIDTH}px`,
        '--assistant-height': `${docked ? 34 : HEIGHT}px`
      }"
      :aria-label="docked ? '打开伴读问答' : `打开${ASSISTANT_NAME}伴读问答`"
      aria-haspopup="dialog"
      aria-controls="global-assistant-panel"
      :aria-expanded="open"
      :disabled="launcherHidden"
      :title="docked ? '伴读问答（结合当前内容快速提问）' : '伴读问答 · 拖到屏幕边缘可自动半隐藏'"
      @pointerdown="startDrag"
      @pointermove="moveDrag"
      @pointerup="endDrag"
      @pointercancel="cancelDrag"
      @lostpointercapture="cancelDrag"
      @pointerenter="hovering = true"
      @pointerleave="hovering = false"
      @click="handleClick"
      @keydown="handleKeydown"
    >
      <AppIcon name="assistant" :size="docked ? 20 : 25" />
    </button>
  </Teleport>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, shallowRef, watch } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import { ASSISTANT_NAME } from '@/config/brand'
import { useAssistantLauncherPrefs } from '@/composables/useAssistantLauncherPrefs'
import { isSurfaceVisible as isVisible, topVisibleDialog } from '@/utils/dialogSurface'

const props = withDefaults(defineProps<{ open: boolean; suppressed?: boolean; studyContext?: boolean }>(), {
  suppressed: false,
  studyContext: true
})
const emit = defineEmits<{ (event: 'open'): void }>()
const { floatingAssistantMode } = useAssistantLauncherPrefs()
const buttonRef = ref<HTMLButtonElement | null>(null)
const portalTarget = shallowRef<string | HTMLElement>('body')
const inDialog = computed(() => portalTarget.value !== 'body')
const docked = computed(
  () =>
    portalTarget.value instanceof HTMLElement && portalTarget.value.classList.contains('resource-reader-assistant-slot')
)
const confirmationOpen = ref(false)
const searchSurfaceOpen = ref(false)
const hasVisibleDialog = ref(false)
const floatingZIndex = ref(100)
const hiddenByMode = computed(() => {
  if (floatingAssistantMode.value === 'hidden') return true
  if (floatingAssistantMode.value === 'study') {
    return !props.studyContext && !docked.value && !inDialog.value && !hasVisibleDialog.value
  }
  return false
})
const launcherHidden = computed(
  () => props.open || props.suppressed || confirmationOpen.value || searchSurfaceOpen.value || hiddenByMode.value
)
const dragging = ref(false)
const hovering = ref(false)
const tucked = ref(false)
const currentSide = ref<'left' | 'right'>('right')
const position = reactive({ x: 0, y: 0 })
const WIDTH = 48
const HEIGHT = 48
const GAP = 14
const TUCK_OFFSET = 22
const STORAGE_KEY = 'learning-assistant-position'
let verticalRatio = 0.72
let pointer: { id: number; x: number; y: number; originX: number; originY: number } | null = null
let bodyObserver: MutationObserver | null = null
const overlayAttrObservers = new Map<HTMLElement, MutationObserver>()
let dialogContentObserver: MutationObserver | null = null
let observedDialogEl: HTMLElement | null = null
let resizeObserver: ResizeObserver | null = null
let frame = 0

const clamp = (value: number, min: number, max: number) => Math.min(Math.max(value, min), Math.max(min, max))

// 当处于自动贴边半隐藏且未悬停/拖动时，平滑半露在屏幕边缘；悬停或点击自动滑出。
const renderX = computed(() => {
  if (docked.value || dragging.value || !tucked.value || hovering.value) return position.x
  const box = bounds()
  return currentSide.value === 'right' ? box.maxX + GAP + TUCK_OFFSET : box.minX - GAP - TUCK_OFFSET
})

function persistPrefs() {
  try {
    localStorage.setItem(
      STORAGE_KEY,
      JSON.stringify({ side: currentSide.value, verticalRatio, tucked: tucked.value })
    )
  } catch {
    // 无存储权限时忽略
  }
}

function bounds() {
  const viewport = window.visualViewport
  const left = viewport?.offsetLeft || 0
  const top = viewport?.offsetTop || 0
  const width = viewport?.width || window.innerWidth
  const height = viewport?.height || window.innerHeight
  const host = portalTarget.value instanceof HTMLElement ? portalTarget.value : null
  const rect = host?.getBoundingClientRect()
  const safeStyle = buttonRef.value ? getComputedStyle(buttonRef.value) : null
  const safeTop = parseFloat(safeStyle?.getPropertyValue('--assistant-safe-top') || '0') || 0
  const safeBottom = parseFloat(safeStyle?.getPropertyValue('--assistant-safe-bottom') || '0') || 0
  const originX = rect ? rect.left + (host?.clientLeft || 0) : 0
  const originY = rect ? rect.top + (host?.clientTop || 0) - (host?.scrollTop || 0) : 0
  const sidebarWidth =
    !host && width > 760
      ? document.querySelector<HTMLElement>('.workspace-sidebar')?.getBoundingClientRect().width || 0
      : 0
  const minX = Math.max(left + sidebarWidth, originX) + GAP - originX
  const maxX = Math.min(left + width, rect?.right ?? width) - GAP - WIDTH - originX
  const minY = Math.max(top + safeTop + GAP, rect ? rect.top + 60 : top + 80) - originY
  let bottom = Math.min(top + height - safeBottom - GAP, rect ? rect.bottom - GAP : Infinity)
  if (!host) {
    bottom = Math.min(bottom, top + height - (width <= 760 ? 100 + safeBottom : 28))
    for (const bar of document.querySelectorAll<HTMLElement>('.bottom-nav, .practice-paper-submit__actions')) {
      if (!isVisible(bar)) continue
      const barRect = bar.getBoundingClientRect()
      if (barRect.top > top + height / 2 && barRect.top < top + height) bottom = Math.min(bottom, barRect.top - GAP)
    }
  }
  return { minX, maxX: Math.max(minX, maxX), minY, maxY: Math.max(minY, bottom - HEIGHT - originY) }
}

function snapToEdge() {
  if (docked.value) return
  const box = bounds()
  position.x = currentSide.value === 'left' ? box.minX : box.maxX
  position.y = box.minY + (box.maxY - box.minY) * verticalRatio
}

function savePosition(shouldTuck?: boolean) {
  if (docked.value) return
  const box = bounds()
  currentSide.value = position.x < (box.minX + box.maxX) / 2 ? 'left' : 'right'
  verticalRatio = box.maxY > box.minY ? clamp((position.y - box.minY) / (box.maxY - box.minY), 0, 1) : 0.72
  if (typeof shouldTuck === 'boolean') tucked.value = shouldTuck
  snapToEdge()
  persistPrefs()
}

function syncOverlayAttrObservers() {
  const activeOverlays = new Set<HTMLElement>()
  for (const child of Array.from(document.body.children)) {
    if (
      child instanceof HTMLElement &&
      (child.classList.contains('el-overlay') ||
        child.classList.contains('el-dialog') ||
        child.classList.contains('el-drawer') ||
        child.classList.contains('note-workspace-layer'))
    ) {
      activeOverlays.add(child)
      if (!overlayAttrObservers.has(child)) {
        const attrObs = new MutationObserver(() => scheduleSync())
        attrObs.observe(child, { attributes: true, attributeFilter: ['style', 'class'] })
        overlayAttrObservers.set(child, attrObs)
      }
    }
  }
  for (const [el, obs] of overlayAttrObservers.entries()) {
    if (!activeOverlays.has(el)) {
      obs.disconnect()
      overlayAttrObservers.delete(el)
    }
  }
}

async function syncSurface() {
  frame = 0
  syncOverlayAttrObservers()
  confirmationOpen.value = Array.from(document.querySelectorAll<HTMLElement>('.el-message-box')).some(isVisible)
  searchSurfaceOpen.value = Array.from(
    document.querySelectorAll<HTMLElement>('.workspace-search-overlay, .el-dialog.search-palette')
  ).some(isVisible)
  if (props.suppressed || searchSurfaceOpen.value) {
    cancelDrag()
    return
  }
  const { element: topDialog, zIndex: topZ } = topVisibleDialog()
  hasVisibleDialog.value = Boolean(topDialog)
  if (observedDialogEl !== topDialog) {
    dialogContentObserver?.disconnect()
    dialogContentObserver = null
    observedDialogEl = topDialog
    if (topDialog) {
      dialogContentObserver = new MutationObserver((records) => {
        if (
          records.some(
            (record) =>
              !(record.target instanceof Element) || !record.target.closest('.floating-assistant, .book-reader__stage')
          )
        ) {
          scheduleSync()
        }
      })
      dialogContentObserver.observe(topDialog, {
        attributes: true,
        attributeFilter: ['class'],
        childList: true,
        subtree: true
      })
    }
  }
  let maxLayer = topZ
  for (const el of document.querySelectorAll<HTMLElement>('.note-modal-overlay, .note-workspace-layer')) {
    if (!isVisible(el)) continue
    const layer = Number(getComputedStyle(el).zIndex) || 0
    if (layer > maxLayer) maxLayer = layer
  }
  floatingZIndex.value = maxLayer > 0 ? Math.max(100, maxLayer + 10) : 100
  const readingSlot =
    topDialog?.classList.contains('resource-source-dialog--reading') ||
    topDialog?.classList.contains('resource-source-drawer--reading') ||
    topDialog?.classList.contains('material-library-modal--book')
      ? topDialog.querySelector<HTMLElement>('.resource-reader-assistant-slot')
      : null
  const target = readingSlot && isVisible(readingSlot) ? readingSlot : 'body'
  if (portalTarget.value !== target) {
    cancelDrag()
    const wasFocused = document.activeElement === buttonRef.value
    portalTarget.value = target
    resizeObserver?.disconnect()
    if (target instanceof HTMLElement) resizeObserver?.observe(target)
    await nextTick()
    if (wasFocused) buttonRef.value?.focus({ preventScroll: true })
  }
  if (!pointer) snapToEdge()
}

function scheduleSync() {
  if (!frame) frame = window.requestAnimationFrame(() => void syncSurface())
}

function startDrag(event: PointerEvent) {
  if (launcherHidden.value) return
  if (docked.value) return
  if (!event.isPrimary || event.button !== 0) return
  pointer = { id: event.pointerId, x: event.clientX, y: event.clientY, originX: position.x, originY: position.y }
  buttonRef.value?.setPointerCapture(event.pointerId)
}

function moveDrag(event: PointerEvent) {
  if (launcherHidden.value) return
  if (!pointer || pointer.id !== event.pointerId) return
  const deltaX = event.clientX - pointer.x
  const deltaY = event.clientY - pointer.y
  if (!dragging.value && Math.hypot(deltaX, deltaY) < 8) return
  dragging.value = true
  const box = bounds()
  position.x = clamp(pointer.originX + deltaX, box.minX - GAP, box.maxX + GAP)
  position.y = clamp(pointer.originY + deltaY, box.minY, box.maxY)
}

function endDrag(event: PointerEvent) {
  if (launcherHidden.value) {
    cancelDrag()
    return
  }
  if (!pointer || pointer.id !== event.pointerId) return
  const moved = dragging.value || Math.hypot(event.clientX - pointer.x, event.clientY - pointer.y) >= 8
  const finalX = position.x
  pointer = null
  dragging.value = false
  if (buttonRef.value?.hasPointerCapture(event.pointerId)) buttonRef.value.releasePointerCapture(event.pointerId)
  if (moved) {
    const box = bounds()
    // 拖至紧贴屏幕边缘（超出正常留白线）松手时自动半隐藏收起；拖回屏幕内侧时自动恢复完全展开。
    const nearRightEdge = finalX >= box.maxX + 2
    const nearLeftEdge = finalX <= box.minX - 2
    savePosition(nearRightEdge || nearLeftEdge)
  } else {
    if (tucked.value) {
      tucked.value = false
      persistPrefs()
    }
    buttonRef.value?.focus({ preventScroll: true })
    emit('open')
  }
}

function cancelDrag() {
  if (!pointer) return
  const pointerId = pointer.id
  pointer = null
  dragging.value = false
  if (buttonRef.value?.hasPointerCapture(pointerId)) buttonRef.value.releasePointerCapture(pointerId)
  snapToEdge()
}

function handleClick(event: MouseEvent) {
  if (launcherHidden.value) return
  if (docked.value || event.detail === 0) emit('open')
}

function handleKeydown(event: KeyboardEvent) {
  if (launcherHidden.value) return
  if (docked.value) return
  if (!['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown'].includes(event.key)) return
  event.preventDefault()
  event.stopPropagation()
  const box = bounds()
  if (event.key === 'ArrowLeft') position.x = box.minX
  if (event.key === 'ArrowRight') position.x = box.maxX
  if (event.key === 'ArrowUp') position.y = clamp(position.y - 32, box.minY, box.maxY)
  if (event.key === 'ArrowDown') position.y = clamp(position.y + 32, box.minY, box.maxY)
  savePosition(false)
}

watch(
  () => props.suppressed,
  (suppressed) => {
    if (suppressed) cancelDrag()
    scheduleSync()
  },
  { flush: 'sync' }
)

onMounted(() => {
  try {
    const saved = JSON.parse(localStorage.getItem(STORAGE_KEY) || 'null')
    if (saved?.side === 'left' || saved?.side === 'right') currentSide.value = saved.side
    if (Number.isFinite(saved?.verticalRatio)) verticalRatio = clamp(saved.verticalRatio, 0, 1)
    if (typeof saved?.tucked === 'boolean') tucked.value = saved.tucked
  } catch {
    // 旧的偏好不可读时使用默认停靠位置。
  }
  resizeObserver = new ResizeObserver(scheduleSync)
  // 只监听 document.body 直接子节点的弹窗挂卸，不再全树 subtree 监听，彻底消除阅读器滚动时的上千次无效回调。
  bodyObserver = new MutationObserver((records) => {
    if (
      records.some(
        (record) =>
          !(record.target instanceof Element) ||
          !record.target.closest('.floating-assistant, .assistant-overlay, .book-reader')
      )
    ) {
      scheduleSync()
    }
  })
  bodyObserver.observe(document.body, {
    childList: true
  })
  window.addEventListener('resize', scheduleSync)
  document.addEventListener('transitionend', scheduleSync)
  window.visualViewport?.addEventListener('resize', scheduleSync)
  window.visualViewport?.addEventListener('scroll', scheduleSync)
  void syncSurface()
})

onBeforeUnmount(() => {
  bodyObserver?.disconnect()
  dialogContentObserver?.disconnect()
  dialogContentObserver = null
  observedDialogEl = null
  for (const obs of overlayAttrObservers.values()) obs.disconnect()
  overlayAttrObservers.clear()
  resizeObserver?.disconnect()
  window.cancelAnimationFrame(frame)
  window.removeEventListener('resize', scheduleSync)
  document.removeEventListener('transitionend', scheduleSync)
  window.visualViewport?.removeEventListener('resize', scheduleSync)
  window.visualViewport?.removeEventListener('scroll', scheduleSync)
})

defineExpose({ buttonRef })
</script>

<style scoped>
.floating-assistant {
  --assistant-safe-top: env(safe-area-inset-top, 0px);
  --assistant-safe-bottom: env(safe-area-inset-bottom, 0px);
  --assistant-ink: var(--nav-active, #1677ff);
  --assistant-surface: var(--panel);
  --assistant-tint: color-mix(in srgb, var(--nav-active, #1677ff) 8%, var(--panel));
  --assistant-border: color-mix(in srgb, var(--nav-active, #1677ff) 24%, var(--line));
  position: fixed;
  top: 0;
  left: 0;
  z-index: 100;
  box-sizing: border-box;
  display: flex;
  align-items: center;
  justify-content: center;
  width: var(--assistant-width);
  height: var(--assistant-height);
  padding: 0;
  border: 1px solid var(--assistant-border);
  border-radius: 50%;
  background: var(--assistant-surface);
  color: var(--assistant-ink);
  box-shadow: var(--shadow-md);
  font-family: var(--font-sans);
  cursor: pointer;
  touch-action: none;
  user-select: none;
  -webkit-tap-highlight-color: transparent;
  transition:
    transform 220ms var(--ease-out),
    box-shadow 180ms ease,
    opacity 180ms ease,
    background-color 160ms ease;
}

.floating-assistant--tucked {
  opacity: 0.62;
}

.floating-assistant--tucked:hover {
  opacity: 1;
}

.floating-assistant--in-dialog {
  position: absolute;
}

.floating-assistant--docked {
  position: static;
  z-index: auto;
  flex-shrink: 0;
  border: 1px solid var(--assistant-border);
  border-radius: 9px;
  background: var(--assistant-tint);
  color: var(--assistant-ink);
  box-shadow: none;
  touch-action: manipulation;
  transition:
    background-color 150ms ease,
    border-color 150ms ease,
    color 150ms ease;
}

.floating-assistant--docked:hover {
  border-color: var(--assistant-ink);
  background: color-mix(in srgb, var(--assistant-ink) 14%, var(--panel));
  color: var(--assistant-ink);
  box-shadow: none;
}

.floating-assistant--dragging {
  cursor: grabbing;
  transition: none;
}

.floating-assistant:hover:not(.floating-assistant--docked) {
  background: var(--assistant-tint);
  box-shadow: var(--shadow-lg);
}

.floating-assistant:focus-visible {
  outline: 2px solid var(--assistant-ink);
  outline-offset: 2px;
}

@media (prefers-reduced-motion: reduce) {
  .floating-assistant {
    transition: none;
  }
}
</style>
