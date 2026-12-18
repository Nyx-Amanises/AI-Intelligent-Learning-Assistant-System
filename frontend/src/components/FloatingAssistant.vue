<template>
  <Teleport :to="portalTarget">
    <button
      v-show="!launcherHidden && (docked || !collapsed)"
      ref="buttonRef"
      type="button"
      class="floating-assistant"
      :class="{
        'floating-assistant--dragging': dragging,
        'floating-assistant--in-dialog': inDialog,
        'floating-assistant--docked': docked
      }"
      :style="{
        transform: docked ? 'none' : `translate3d(${position.x}px, ${position.y}px, 0)`,
        zIndex: docked ? undefined : floatingZIndex,
        '--assistant-width': `${docked ? 34 : WIDTH}px`,
        '--assistant-height': `${docked ? 34 : HEIGHT}px`
      }"
      :aria-label="`打开${ASSISTANT_NAME}`"
      aria-haspopup="dialog"
      aria-controls="global-assistant-panel"
      :aria-expanded="open"
      :disabled="launcherHidden"
      :title="docked ? `打开${ASSISTANT_NAME}` : `打开${ASSISTANT_NAME} · 拖动可调整位置，方向键可移动`"
      @pointerdown="startDrag"
      @pointermove="moveDrag"
      @pointerup="endDrag"
      @pointercancel="cancelDrag"
      @lostpointercapture="cancelDrag"
      @click="handleClick"
      @keydown="handleKeydown"
    >
      <AppIcon name="assistant" :size="docked ? 20 : 25" />
    </button>

    <button
      v-if="!docked && !collapsed && !launcherHidden && !dragging"
      type="button"
      class="floating-assistant__collapse"
      :style="collapseBtnStyle"
      :aria-label="`收起${ASSISTANT_NAME}悬浮球`"
      title="收起到屏幕边缘"
      @click.stop="collapseBall"
    >
      <svg
        width="11"
        height="11"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        stroke-width="2.4"
        stroke-linecap="round"
        stroke-linejoin="round"
        aria-hidden="true"
      >
        <path v-if="currentSide === 'right'" d="m9 6 6 6-6 6" />
        <path v-else d="m15 6-6 6 6 6" />
      </svg>
    </button>

    <button
      v-if="!docked && collapsed && !launcherHidden"
      ref="collapsedRef"
      type="button"
      class="floating-assistant-edge"
      :class="`floating-assistant-edge--${currentSide}`"
      :style="edgeStyle"
      :aria-label="`展开${ASSISTANT_NAME}悬浮球`"
      :title="`展开${ASSISTANT_NAME}`"
      @click="expandBall"
    >
      <svg
        width="15"
        height="15"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        stroke-width="2.2"
        stroke-linecap="round"
        stroke-linejoin="round"
        aria-hidden="true"
      >
        <path v-if="currentSide === 'right'" d="m15 6-6 6 6 6" />
        <path v-else d="m9 6 6 6-6 6" />
      </svg>
    </button>
  </Teleport>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, shallowRef, watch } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import { ASSISTANT_NAME } from '@/config/brand'
import { isSurfaceVisible as isVisible, topVisibleDialog } from '@/utils/dialogSurface'

const props = defineProps<{ open: boolean; suppressed?: boolean }>()
const emit = defineEmits<{ (event: 'open'): void }>()
const buttonRef = ref<HTMLButtonElement | null>(null)
const collapsedRef = ref<HTMLButtonElement | null>(null)
const portalTarget = shallowRef<string | HTMLElement>('body')
const inDialog = computed(() => portalTarget.value !== 'body')
const docked = computed(
  () =>
    portalTarget.value instanceof HTMLElement && portalTarget.value.classList.contains('resource-reader-assistant-slot')
)
const confirmationOpen = ref(false)
const searchSurfaceOpen = ref(false)
const floatingZIndex = ref(100)
const launcherHidden = computed(
  () => props.open || props.suppressed || confirmationOpen.value || searchSurfaceOpen.value
)
const dragging = ref(false)
const collapsed = ref(false)
const currentSide = ref<'left' | 'right'>('right')
const position = reactive({ x: 0, y: 0 })
const WIDTH = 48
const HEIGHT = 48
const GAP = 14
const STORAGE_KEY = 'learning-assistant-position'
let verticalRatio = 0.72
let pointer: { id: number; x: number; y: number; originX: number; originY: number } | null = null
let observer: MutationObserver | null = null
let resizeObserver: ResizeObserver | null = null
let frame = 0

const clamp = (value: number, min: number, max: number) => Math.min(Math.max(value, min), Math.max(min, max))

const edgeStyle = computed(() => ({
  zIndex: floatingZIndex.value,
  top: `${Math.round(position.y + 4)}px`
}))

const collapseBtnStyle = computed(() => {
  const offsetX = currentSide.value === 'right' ? position.x + WIDTH - 14 : position.x - 6
  const offsetY = position.y - 6
  return {
    transform: `translate3d(${offsetX}px, ${offsetY}px, 0)`,
    zIndex: floatingZIndex.value + 1
  }
})

function persistPrefs() {
  try {
    localStorage.setItem(
      STORAGE_KEY,
      JSON.stringify({ side: currentSide.value, verticalRatio, collapsed: collapsed.value })
    )
  } catch {
    // 无存储权限时忽略
  }
}

function collapseBall() {
  collapsed.value = true
  persistPrefs()
}

function expandBall() {
  collapsed.value = false
  persistPrefs()
  snapToEdge()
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

function savePosition() {
  if (docked.value) return
  const box = bounds()
  currentSide.value = position.x < (box.minX + box.maxX) / 2 ? 'left' : 'right'
  verticalRatio = box.maxY > box.minY ? clamp((position.y - box.minY) / (box.maxY - box.minY), 0, 1) : 0.72
  snapToEdge()
  persistPrefs()
}

async function syncSurface() {
  frame = 0
  confirmationOpen.value = Array.from(document.querySelectorAll<HTMLElement>('.el-message-box')).some(isVisible)
  searchSurfaceOpen.value = Array.from(
    document.querySelectorAll<HTMLElement>('.workspace-search-overlay, .el-dialog.search-palette')
  ).some(isVisible)
  if (props.suppressed || searchSurfaceOpen.value) {
    cancelDrag()
    return
  }
  const { element: topDialog, zIndex: topZ } = topVisibleDialog()
  // 同时兼顾全屏笔记工作台层级，确保打开笔记时悬浮球始终可点击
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
  position.x = clamp(pointer.originX + deltaX, box.minX, box.maxX)
  position.y = clamp(pointer.originY + deltaY, box.minY, box.maxY)
}

function endDrag(event: PointerEvent) {
  if (launcherHidden.value) {
    cancelDrag()
    return
  }
  if (!pointer || pointer.id !== event.pointerId) return
  const moved = dragging.value || Math.hypot(event.clientX - pointer.x, event.clientY - pointer.y) >= 8
  pointer = null
  dragging.value = false
  if (buttonRef.value?.hasPointerCapture(event.pointerId)) buttonRef.value.releasePointerCapture(event.pointerId)
  if (moved) {
    savePosition()
  } else {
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
  savePosition()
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
    if (typeof saved?.collapsed === 'boolean') collapsed.value = saved.collapsed
  } catch {
    // 旧的偏好不可读时使用默认停靠位置。
  }
  resizeObserver = new ResizeObserver(scheduleSync)
  observer = new MutationObserver((records) => {
    if (
      records.some(
        (record) =>
          !(record.target instanceof Element) ||
          !record.target.closest('.floating-assistant, .floating-assistant__collapse, .floating-assistant-edge, .assistant-overlay')
      )
    )
      scheduleSync()
  })
  observer.observe(document.body, {
    subtree: true,
    childList: true,
    attributes: true,
    attributeFilter: ['style', 'class']
  })
  window.addEventListener('resize', scheduleSync)
  window.addEventListener('scroll', scheduleSync, { passive: true })
  document.addEventListener('transitionend', scheduleSync)
  window.visualViewport?.addEventListener('resize', scheduleSync)
  window.visualViewport?.addEventListener('scroll', scheduleSync)
  void syncSurface()
})

onBeforeUnmount(() => {
  observer?.disconnect()
  resizeObserver?.disconnect()
  window.cancelAnimationFrame(frame)
  window.removeEventListener('resize', scheduleSync)
  window.removeEventListener('scroll', scheduleSync)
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
    transform 180ms var(--ease-out),
    box-shadow 180ms ease,
    background-color 160ms ease;
}

.floating-assistant--in-dialog {
  position: absolute;
}

.floating-assistant--docked {
  position: static;
  z-index: auto;
  flex-shrink: 0;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--text-secondary);
  box-shadow: none;
  touch-action: manipulation;
  transition:
    background-color 150ms ease,
    color 150ms ease;
}

.floating-assistant--docked:hover {
  background: rgb(0 0 0 / 6%);
  color: var(--nav-active, #1677ff);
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

.floating-assistant:focus-visible,
.floating-assistant-edge:focus-visible,
.floating-assistant__collapse:focus-visible {
  outline: 2px solid var(--assistant-ink);
  outline-offset: 2px;
}

.floating-assistant__collapse {
  position: fixed;
  top: 0;
  left: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  padding: 0;
  border: 1px solid var(--line-strong);
  border-radius: 50%;
  background: var(--panel);
  color: var(--muted);
  box-shadow: var(--shadow-sm);
  cursor: pointer;
  opacity: 0.72;
  transition:
    opacity 160ms ease,
    color 150ms ease,
    background-color 150ms ease;
}

.floating-assistant:hover + .floating-assistant__collapse,
.floating-assistant__collapse:hover,
.floating-assistant__collapse:focus-visible {
  opacity: 1;
}

.floating-assistant__collapse:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.floating-assistant-edge {
  position: fixed;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 22px;
  height: 44px;
  padding: 0;
  border: 1px solid var(--line-strong);
  background: var(--panel);
  color: var(--nav-active, #1677ff);
  box-shadow: var(--shadow-md);
  cursor: pointer;
  transition:
    width 160ms var(--ease-out),
    background-color 150ms ease;
}

.floating-assistant-edge--right {
  right: 0;
  border-right: 0;
  border-radius: 12px 0 0 12px;
}

.floating-assistant-edge--left {
  left: var(--shell-sidebar-width, 82px);
  border-left: 0;
  border-radius: 0 12px 12px 0;
}

.floating-assistant-edge:hover {
  width: 28px;
  background: var(--nav-active-soft, #eef5ff);
}

@media (max-width: 760px) {
  .floating-assistant-edge--left {
    left: 0;
  }
}

@media (prefers-reduced-motion: reduce) {
  .floating-assistant,
  .floating-assistant-edge {
    transition: none;
  }
}
</style>
