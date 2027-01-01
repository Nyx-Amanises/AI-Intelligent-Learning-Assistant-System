<template>
  <main
    class="assistant-main"
    :class="{ 'assistant-main--file-drag': fileDragActive }"
    @dragenter.prevent="handlePanelDragEnter"
    @dragover.prevent
    @dragleave.prevent="handlePanelDragLeave"
    @drop.capture="resetPanelDrag"
    @drop.prevent="handlePanelDrop"
  >
    <Transition name="fade-drop">
      <div v-if="fileDragActive" class="assistant-drop-mask" aria-hidden="true">
        <div class="assistant-drop-mask__card">
          <svg
            width="28"
            height="28"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="1.8"
            stroke-linecap="round"
            stroke-linejoin="round"
          >
            <path d="M12 16V4m0 0-4 4m4-4 4 4" />
            <path d="M4 17v2a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-2" />
          </svg>
          <strong>松开即可上传文件或图片</strong>
          <span>支持 PDF、Word、PPT、TXT、Markdown 及常见图片</span>
        </div>
      </div>
    </Transition>
    <slot />
  </main>
</template>

<script setup lang="ts">
import { ref } from 'vue'

const emit = defineEmits<{ addFiles: [files: FileList] }>()
const fileDragActive = ref(false)
let fileDragDepth = 0

const handlePanelDragEnter = (event: DragEvent) => {
  if (!event.dataTransfer?.types?.includes('Files')) return
  fileDragDepth++
  fileDragActive.value = true
}

const handlePanelDragLeave = () => {
  fileDragDepth = Math.max(0, fileDragDepth - 1)
  if (fileDragDepth === 0) fileDragActive.value = false
}

const resetPanelDrag = () => {
  fileDragDepth = 0
  fileDragActive.value = false
}

const handlePanelDrop = (event: DragEvent) => {
  const files = event.dataTransfer?.files
  if (files && files.length > 0) {
    emit('addFiles', files)
  }
}
</script>

<style scoped>
.assistant-drop-mask {
  position: absolute;
  inset: 12px;
  z-index: 45;
  display: grid;
  place-items: center;
  border: 2px dashed color-mix(in srgb, #1a73e8 65%, var(--line));
  border-radius: 22px;
  background: color-mix(in srgb, #eef5ff 86%, transparent);
  backdrop-filter: blur(6px);
  pointer-events: none;
}

.assistant-drop-mask__card {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  padding: 20px 28px;
  border-radius: 18px;
  background: var(--panel);
  color: #1a73e8;
  box-shadow: 0 12px 32px -12px rgb(26 115 232 / 24%);
  text-align: center;
}

.assistant-drop-mask__card strong {
  color: var(--text);
  font-size: 15px;
  font-weight: 600;
}

.assistant-drop-mask__card span {
  color: var(--muted);
  font-size: 12.5px;
}

:global(html[data-theme='dark'] .assistant-drop-mask) {
  background: rgb(17 24 39 / 78%);
  border-color: rgb(138 180 248 / 65%);
}

:global(html[data-theme='dark'] .assistant-drop-mask__card) {
  color: #8ab4f8;
}

.fade-drop-enter-active,
.fade-drop-leave-active {
  transition: opacity 0.14s ease;
}

.fade-drop-enter-from,
.fade-drop-leave-to {
  opacity: 0;
}
</style>
