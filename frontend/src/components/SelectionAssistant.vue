<template>
  <Teleport to="body">
    <div
      v-if="selected"
      ref="menu"
      class="selection-assistant"
      role="toolbar"
      aria-label="选中文本快捷操作"
      :style="{ left: `${position.left}px`, top: `${position.top}px` }"
    >
      <button
        class="selection-assistant__btn selection-assistant__btn--ai"
        type="button"
        aria-label="引用选中文字向 AI 提问"
        title="把选文带入 AI 助手，可补充问题后发送"
        @mousedown.prevent
        @click="ask"
      >
        <AssistantMark :size="17" />
        <span>问 AI</span>
      </button>
      <template v-if="selected.sourceType !== 'note'">
        <span class="selection-assistant__sep" aria-hidden="true" />
        <button
          class="selection-assistant__btn selection-assistant__btn--note"
          type="button"
          aria-label="摘录选中文字到笔记"
          title="将选文、来源与页码摘录到我的笔记"
          @mousedown.prevent
          @click="excerptToNote"
        >
          <AppIcon name="edit" :size="15" />
          <span>摘录到笔记</span>
        </button>
      </template>
    </div>
  </Teleport>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import AssistantMark from '@/components/assistant/AssistantMark.vue'
import { useLoginPrompt } from '@/composables/useLoginPrompt'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'
import type { NoteSourceType } from '@/api/modules/note'
import { selectionQuestionPrompt, type SelectedReadingText } from '@/utils/selectionAssistant'
import { readStorage } from '@/utils/storage'

const emit = defineEmits<{ ask: [request: { prompt: string }] }>()
const route = useRoute()
const { createNote } = useNoteWorkspace()
const { openLoginPrompt } = useLoginPrompt()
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
  const toolbarWidth = selected.value.sourceType === 'note' ? 104 : 214
  position.left = Math.max(8, Math.min(window.innerWidth - toolbarWidth, rect.left))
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
function excerptToNote() {
  if (!selected.value) return
  const current = selected.value
  hide()
  window.getSelection()?.removeAllRanges()
  if (!readStorage('token')) {
    openLoginPrompt({
      title: '登录后摘录到我的笔记',
      description: '登录账号后即可将选中原文、书名与页码一键摘录到个人笔记。',
      redirect: route.fullPath
    })
    return
  }
  const sourceType: NoteSourceType =
    current.sourceType === 'resource' ? 'RESOURCE' : current.sourceType === 'material' ? 'MATERIAL' : 'GENERAL'
  const parsedId = current.sourceId && /^\d+$/.test(current.sourceId) ? Number(current.sourceId) : null
  createNote({
    sourceType,
    sourceId: parsedId && Number.isSafeInteger(parsedId) && parsedId > 0 ? parsedId : null,
    pageNumber: current.page ?? null,
    sourceTitle: current.title.trim().slice(0, 200) || null,
    sourceExcerpt: current.text.trim().slice(0, 2000)
  })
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
  height: 36px;
  padding: 2px;
  border: 1px solid color-mix(in srgb, #2563eb 24%, var(--line-strong));
  border-radius: 11px;
  background: var(--panel);
  box-shadow: var(--shadow-md);
  user-select: none;
}
.selection-assistant__btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 30px;
  padding: 0 11px 0 9px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  font: inherit;
  font-size: 13px;
  font-weight: 550;
  white-space: nowrap;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}
.selection-assistant__btn--ai {
  color: #2563eb;
}
.selection-assistant__btn--ai:hover {
  background: color-mix(in srgb, #2563eb 10%, var(--panel));
}
.selection-assistant__btn--note {
  color: var(--text);
}
.selection-assistant__btn--note:hover {
  background: var(--bg-secondary);
  color: var(--nav-active, #2563eb);
}
.selection-assistant__btn:focus-visible {
  outline: 2px solid #2563eb;
  outline-offset: 1px;
}
.selection-assistant__sep {
  width: 1px;
  height: 16px;
  margin: 0 2px;
  background: var(--line);
}
:global(html[data-theme='dark'] .selection-assistant) {
  border-color: rgb(96 165 250 / 34%);
}
:global(html[data-theme='dark'] .selection-assistant__btn--ai) {
  color: #60a5fa;
}
:global(html[data-theme='dark'] .selection-assistant__btn--ai:hover) {
  background: rgb(59 130 246 / 18%);
}
</style>
