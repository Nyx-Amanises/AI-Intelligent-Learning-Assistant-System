<template>
  <div
    class="note-format-bar"
    role="toolbar"
    aria-label="笔记排版"
    @mousedown="preserveEditorSelection"
  >
    <input
      ref="imageInput"
      class="visually-hidden"
      type="file"
      accept="image/png,image/jpeg,image/webp"
      multiple
      tabindex="-1"
      aria-label="选择笔记图片"
      @change="chooseImages"
    />
    <button
      type="button"
      class="note-format-btn"
      aria-label="插入图片"
      title="插入图片，也可直接粘贴截图"
      :disabled="imageUploading > 0"
      @click="openImagePicker"
    >
      <svg
        viewBox="0 0 24 24"
        width="18"
        height="18"
        fill="none"
        stroke="currentColor"
        stroke-width="1.8"
        stroke-linecap="round"
        stroke-linejoin="round"
        aria-hidden="true"
      >
        <rect x="3" y="3" width="18" height="18" rx="3" />
        <circle cx="8.5" cy="8.5" r="1.5" />
        <path d="m4 18 5-5 3 3 3-6 6 8" />
      </svg>
    </button>
    <span class="note-format-divider" aria-hidden="true" />
    <select :value="headingLevel" class="note-format-select" aria-label="段落样式" @change="setHeading">
      <option value="0">正文</option>
      <option value="1">标题 1</option>
      <option value="2">标题 2</option>
      <option value="3">标题 3</option>
    </select>
    <span class="note-format-divider" aria-hidden="true" />
    <button
      type="button"
      class="note-format-btn"
      aria-label="加粗"
      title="加粗"
      :aria-pressed="activeMarks.bold"
      @click="editor?.chain().focus().toggleBold().run()"
    >
      <svg viewBox="0 0 24 24" width="17" height="17" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
        <path d="M7 5h6a3.5 3.5 0 0 1 0 7H7z" />
        <path d="M7 12h7a3.5 3.5 0 0 1 0 7H7z" />
      </svg>
    </button>
    <button
      type="button"
      class="note-format-btn"
      aria-label="斜体"
      title="斜体"
      :aria-pressed="activeMarks.italic"
      @click="editor?.chain().focus().toggleItalic().run()"
    >
      <svg viewBox="0 0 24 24" width="17" height="17" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
        <line x1="15" y1="5" x2="9" y2="19" />
        <line x1="10" y1="5" x2="18" y2="5" />
        <line x1="6" y1="19" x2="14" y2="19" />
      </svg>
    </button>
    <button
      type="button"
      class="note-format-btn"
      aria-label="项目列表"
      title="项目列表"
      :aria-pressed="activeMarks.bulletList"
      @click="editor?.chain().focus().toggleBulletList().run()"
    >
      <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
        <circle cx="5" cy="7" r="1.2" fill="currentColor" stroke="none" />
        <circle cx="5" cy="12" r="1.2" fill="currentColor" stroke="none" />
        <circle cx="5" cy="17" r="1.2" fill="currentColor" stroke="none" />
        <path d="M9.5 7H20M9.5 12H20M9.5 17H20" />
      </svg>
    </button>
    <button
      type="button"
      class="note-format-btn"
      aria-label="待办清单"
      title="待办清单"
      :aria-pressed="activeMarks.taskList"
      @click="editor?.chain().focus().toggleTaskList().run()"
    >
      <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
        <rect x="3.5" y="4.5" width="17" height="15" rx="3" />
        <path d="m8.5 12 2.4 2.4L16 9.3" />
      </svg>
    </button>
    <button
      type="button"
      class="note-format-btn"
      aria-label="引用"
      title="引用"
      :aria-pressed="activeMarks.blockquote"
      @click="editor?.chain().focus().toggleBlockquote().run()"
    >
      <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
        <path d="M5 11.5h4.5V17H5v-5.5Zm0 0c0-3 1.6-4.8 4-5.5" />
        <path d="M14.5 11.5H19V17h-4.5v-5.5Zm0 0c0-3 1.6-4.8 4-5.5" />
      </svg>
    </button>
    <button
      type="button"
      class="note-format-btn"
      aria-label="代码块"
      title="代码块"
      :aria-pressed="activeMarks.codeBlock"
      @click="editor?.chain().focus().toggleCodeBlock().run()"
    >
      <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
        <path d="m8 7-5 5 5 5" />
        <path d="m16 7 5 5-5 5" />
        <path d="m13.5 5-3 14" />
      </svg>
    </button>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import type { Editor } from '@tiptap/core'

const props = defineProps<{
  editor: Editor | undefined
  editorRevision: number
  headingLevel: string
  imageUploading: number
}>()

const activeMarks = computed(() => {
  void props.editorRevision
  const ed = props.editor
  return {
    bold: Boolean(ed?.isActive('bold')),
    italic: Boolean(ed?.isActive('italic')),
    bulletList: Boolean(ed?.isActive('bulletList')),
    taskList: Boolean(ed?.isActive('taskList')),
    blockquote: Boolean(ed?.isActive('blockquote')),
    codeBlock: Boolean(ed?.isActive('codeBlock'))
  }
})

const emit = defineEmits<{
  'pick-images': [payload: { files: File[]; position?: number }]
}>()

const imageInput = ref<HTMLInputElement>()
let imageInsertionPosition: number | undefined

function preserveEditorSelection(event: MouseEvent) {
  if ((event.target as HTMLElement).closest('button')) event.preventDefault()
}

function setHeading(event: Event) {
  const level = Number((event.target as HTMLSelectElement).value)
  if (!level) props.editor?.chain().focus().setParagraph().run()
  else
    props.editor
      ?.chain()
      .focus()
      .setHeading({ level: level as 1 | 2 | 3 })
      .run()
}

function openImagePicker() {
  imageInsertionPosition = props.editor?.state.selection.from
  imageInput.value?.click()
}

function chooseImages(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files || [])
  input.value = ''
  emit('pick-images', { files, position: imageInsertionPosition })
}
</script>
