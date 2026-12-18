<template>
  <Teleport to="body">
    <button
      v-if="selected"
      ref="menu"
      class="selection-assistant"
      type="button"
      :style="{ left: `${position.left}px`, top: `${position.top}px` }"
      aria-label="引用选中文字向 AI 提问"
      title="把选文带入 AI 助手，可补充问题后发送"
      @mousedown.prevent
      @click="ask"
    >
      <AssistantMark :size="18" />
      <span>问 AI</span>
    </button>
  </Teleport>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import AssistantMark from '@/components/assistant/AssistantMark.vue'
import { selectionQuestionPrompt, type SelectedReadingText } from '@/utils/selectionAssistant'

const emit = defineEmits<{ ask: [request: { prompt: string }] }>()
const route = useRoute()
const menu = ref<HTMLElement>()
const selected = ref<SelectedReadingText>()
const position = reactive({ left: 0, top: 0 })
let dragging = false
let frame = 0
const ignored = 'input, textarea, select, button, .assistant-panel'
const isIgnoredTarget = (el: Element) => {
  if (el.closest(ignored)) return true
  // 允许在笔记富文本编辑区内划词唤起 AI 助手，其余 contenteditable 控件仍忽略
  if (el.closest('[contenteditable]') && !el.closest('.note-rich-editor')) return true
  return false
}
const elementOf = (node: Node | null) =>
  node?.nodeType === Node.ELEMENT_NODE ? (node as Element) : node?.parentElement
const hide = () => {
  if (frame) cancelAnimationFrame(frame)
  frame = 0
  selected.value = undefined
}

function updateSelection() {
  frame = 0
  if (dragging) return
  const selection = window.getSelection()
  const anchor = elementOf(selection?.anchorNode || null)
  const focus = elementOf(selection?.focusNode || null)
  const text = selection?.toString().trim()
  if (
    !selection?.rangeCount ||
    selection.isCollapsed ||
    !text ||
    !anchor ||
    !focus ||
    isIgnoredTarget(anchor) ||
    isIgnoredTarget(focus)
  ) {
    hide()
    return
  }
  const scope = anchor.closest('[data-ai-source-title], #workspace-content')
  if (!scope || !scope.contains(focus)) {
    hide()
    return
  }
  const range = selection.getRangeAt(0)
  const rects = Array.from(range.getClientRects()).filter((rect) => rect.width && rect.height)
  const rect = rects.find((rect) => rect.bottom > 0 && rect.top < window.innerHeight)
  if (!rect) {
    hide()
    return
  }
  const page = Number(anchor.closest('[data-page]')?.getAttribute('data-page')) || undefined
  selected.value = {
    text,
    title: scope.getAttribute('data-ai-source-title') || document.title,
    sourceId: scope.getAttribute('data-ai-source-id') || undefined,
    sourceType: scope.getAttribute('data-ai-source-type') || undefined,
    page
  }
  position.left = Math.max(8, Math.min(window.innerWidth - 104, rect.left))
  position.top = Math.max(8, Math.min(window.innerHeight - 48, rect.top > 48 ? rect.top - 42 : rect.bottom + 8))
}
function scheduleUpdate() {
  if (frame) cancelAnimationFrame(frame)
  frame = requestAnimationFrame(updateSelection)
}
function pointerDown(event: PointerEvent) {
  if (menu.value?.contains(event.target as Node)) return
  dragging = true
  hide()
}
function pointerUp() {
  dragging = false
  scheduleUpdate()
}
function keyUp(event: KeyboardEvent) {
  if (event.key === 'Escape') hide()
  else scheduleUpdate()
}
function ask() {
  if (!selected.value) return
  const prompt = selectionQuestionPrompt(selected.value)
  hide()
  window.getSelection()?.removeAllRanges()
  emit('ask', { prompt })
}
watch(() => route.fullPath, hide)
onMounted(() => {
  document.addEventListener('pointerdown', pointerDown)
  document.addEventListener('pointerup', pointerUp)
  document.addEventListener('pointercancel', pointerUp)
  document.addEventListener('selectionchange', scheduleUpdate)
  document.addEventListener('keyup', keyUp)
  window.addEventListener('scroll', hide, true)
  window.addEventListener('resize', hide)
})
onBeforeUnmount(() => {
  if (frame) cancelAnimationFrame(frame)
  document.removeEventListener('pointerdown', pointerDown)
  document.removeEventListener('pointerup', pointerUp)
  document.removeEventListener('pointercancel', pointerUp)
  document.removeEventListener('selectionchange', scheduleUpdate)
  document.removeEventListener('keyup', keyUp)
  window.removeEventListener('scroll', hide, true)
  window.removeEventListener('resize', hide)
})
</script>

<style scoped>
.selection-assistant {
  position: fixed;
  z-index: 6000;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 34px;
  padding: 0 13px 0 11px;
  border: 1px solid color-mix(in srgb, #2563eb 28%, var(--line-strong));
  border-radius: 10px;
  background: var(--panel);
  color: #2563eb;
  box-shadow: var(--shadow-md);
  font: inherit;
  font-size: 13px;
  font-weight: 550;
  cursor: pointer;
  user-select: none;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease;
}
.selection-assistant:hover {
  border-color: color-mix(in srgb, #2563eb 52%, var(--line));
  background: color-mix(in srgb, #2563eb 8%, var(--panel));
}
.selection-assistant:focus-visible {
  outline: 2px solid #2563eb;
  outline-offset: 2px;
}
:global(html[data-theme='dark'] .selection-assistant) {
  border-color: rgb(96 165 250 / 36%);
  color: #60a5fa;
}
:global(html[data-theme='dark'] .selection-assistant:hover) {
  border-color: rgb(96 165 250 / 60%);
  background: rgb(59 130 246 / 16%);
}
</style>
