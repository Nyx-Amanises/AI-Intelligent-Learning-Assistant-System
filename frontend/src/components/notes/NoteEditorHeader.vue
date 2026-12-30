<template>
  <div class="note-editor-head" :inert="deleting">
    <div class="note-editor-head__left">
      <button
        class="note-icon note-icon--back"
        type="button"
        aria-label="关闭笔记"
        title="保存并返回"
        @click="emit('close')"
      >
        <MobileIcon name="back" :size="22" />
      </button>
      <button
        v-if="fromAssistant"
        type="button"
        class="note-back-assistant"
        :disabled="loading || saving || imageUploading > 0"
        @click="emit('return-assistant')"
      >
        返回 AI 助教
      </button>
      <span class="note-head-title" :title="title || '无标题文档'">
        {{ title || '无标题文档' }}
      </span>
      <span class="note-save-state" :class="{ 'has-error': Boolean(saveError) }" role="status">{{ saveStatus }}</span>
    </div>

    <div class="note-editor-head__right">
      <div ref="aiMenuRef" class="note-ai-menu">
        <button
          ref="aiTriggerRef"
          type="button"
          class="note-ai-trigger"
          aria-label="AI 实时协助当前笔记"
          title="AI 实时伴写助手：润色、总结、出题、解释"
          :aria-expanded="aiMenuOpen"
          @click.stop="toggleAiMenu"
        >
          <AppIcon name="assistant" :size="16" />
          <span>AI 帮写</span>
        </button>
      </div>

      <Teleport to="body">
        <div
          v-if="aiMenuOpen && visible"
          ref="aiPopoverRef"
          class="note-ai-popover"
          :style="aiPopoverStyle"
          role="menu"
        >
          <p class="note-ai-popover__hint">
            {{ hasSelection ? '已自动捕获选中段落' : '基于当前笔记全文提供帮助' }}
          </p>
          <button type="button" role="menuitem" @click="triggerAiAction('explain')">
            <strong>解析核心概念</strong>
            <span>拆解难点并举例说明</span>
          </button>
          <button type="button" role="menuitem" @click="triggerAiAction('polish')">
            <strong>润色与结构整理</strong>
            <span>优化条理并生成提纲</span>
          </button>
          <button type="button" role="menuitem" @click="triggerAiAction('quiz')">
            <strong>根据笔记出 3 道自测题</strong>
            <span>即时检验掌握情况</span>
          </button>
          <button type="button" role="menuitem" @click="triggerAiAction('continue')">
            <strong>续写补充要点</strong>
            <span>补齐遗漏的知识细节</span>
          </button>
        </div>
      </Teleport>

      <button
        class="note-icon"
        type="button"
        :aria-label="favorite ? '取消置顶' : '置顶笔记'"
        :title="favorite ? '取消置顶' : '置顶笔记'"
        :aria-pressed="favorite"
        @click="emit('toggle-favorite')"
      >
        <AppIcon name="pin" :size="18" />
      </button>
      <button
        class="note-icon"
        type="button"
        aria-label="导出笔记"
        title="导出笔记"
        :disabled="exporting"
        @click="emit('export')"
      >
        <AppIcon name="download" :size="18" />
      </button>
      <button
        class="note-icon"
        type="button"
        aria-label="撤销"
        title="撤销"
        :disabled="!canUndo"
        @click="editor?.chain().focus().undo().run()"
      >
        <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <path d="M9 14 4 9l5-5" />
          <path d="M4 9h10.5a5.5 5.5 0 0 1 0 11H11" />
        </svg>
      </button>
      <button
        class="note-icon"
        type="button"
        aria-label="重做"
        title="重做"
        :disabled="!canRedo"
        @click="editor?.chain().focus().redo().run()"
      >
        <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <path d="m15 14 5-5-5-5" />
          <path d="M20 9H9.5a5.5 5.5 0 0 0 0 11H13" />
        </svg>
      </button>
      <button
        class="note-icon"
        type="button"
        aria-label="笔记大纲"
        :title="showOutline ? '收起大纲' : '展开大纲'"
        :aria-expanded="showOutline"
        :aria-pressed="showOutline"
        @click="emit('toggle-outline')"
      >
        <AppIcon name="list" :size="18" />
      </button>
      <button
        type="button"
        class="note-icon note-icon--delete"
        aria-label="删除笔记"
        title="删除笔记"
        :disabled="!canDelete || deleting || loading || Boolean(loadError) || saving || imageUploading > 0"
        @click="emit('delete')"
      >
        <AppIcon name="trash" :size="17" />
      </button>
      <button
        class="note-manual-save"
        type="button"
        :disabled="loading || Boolean(loadError) || saving || imageUploading > 0"
        aria-label="保存笔记"
        @click="emit('manual-save')"
      >
        {{ saving ? '保存中' : '保存' }}
      </button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import type { Editor } from '@tiptap/core'
import AppIcon from '@/components/AppIcon.vue'
import MobileIcon from '@/components/MobileIcon.vue'

export type NoteAiAction = 'explain' | 'polish' | 'quiz' | 'continue'

const props = defineProps<{
  visible: boolean
  title: string
  saveStatus: string
  saveError: string
  hasSelection: boolean
  favorite: boolean
  exporting: boolean
  showOutline: boolean
  loading: boolean
  loadError: string
  saving: boolean
  deleting: boolean
  canDelete: boolean
  fromAssistant: boolean
  imageUploading: number
  canUndo: boolean
  canRedo: boolean
  editor: Editor | undefined
}>()

const emit = defineEmits<{
  close: []
  delete: []
  'return-assistant': []
  'ask-ai': [action: NoteAiAction]
  'toggle-favorite': []
  export: []
  'toggle-outline': []
  'manual-save': []
}>()

const aiMenuOpen = ref(false)
const aiMenuRef = ref<HTMLElement | null>(null)
const aiTriggerRef = ref<HTMLButtonElement | null>(null)
const aiPopoverRef = ref<HTMLElement | null>(null)
const aiPopoverPos = reactive({ top: 56, right: 20, zIndex: 4000 })

const aiPopoverStyle = computed(() => ({
  top: `${aiPopoverPos.top}px`,
  right: `${aiPopoverPos.right}px`,
  zIndex: aiPopoverPos.zIndex
}))

watch(
  () => props.visible,
  (isVisible) => {
    if (!isVisible) aiMenuOpen.value = false
  }
)

function resolveTopPopoverZIndex() {
  let maxZ = 3980
  if (typeof document !== 'undefined') {
    for (const el of document.querySelectorAll<HTMLElement>('.el-overlay, .note-workspace-layer, .el-dialog, .el-drawer')) {
      const z = Number(getComputedStyle(el).zIndex) || 0
      if (z > maxZ) maxZ = z
    }
  }
  return maxZ + 20
}

function toggleAiMenu() {
  if (aiMenuOpen.value) {
    aiMenuOpen.value = false
    return
  }
  const rect = aiTriggerRef.value?.getBoundingClientRect()
  if (rect) {
    const maxTop = Math.max(16, window.innerHeight - 310)
    aiPopoverPos.top = Math.min(maxTop, Math.round(rect.bottom + 8))
    aiPopoverPos.right = Math.max(12, Math.min(window.innerWidth - 256, Math.round(window.innerWidth - rect.right)))
  }
  aiPopoverPos.zIndex = resolveTopPopoverZIndex()
  aiMenuOpen.value = true
}

function triggerAiAction(action: NoteAiAction) {
  aiMenuOpen.value = false
  emit('ask-ai', action)
}

function handleDocPointerDownForAi(event: PointerEvent) {
  if (!aiMenuOpen.value) return
  const target = event.target as Node | null
  if (target && (aiMenuRef.value?.contains(target) || aiPopoverRef.value?.contains(target))) return
  aiMenuOpen.value = false
}

const closeAiMenu = () => {
  aiMenuOpen.value = false
}

onMounted(() => {
  document.addEventListener('pointerdown', handleDocPointerDownForAi)
})

onBeforeUnmount(() => {
  document.removeEventListener('pointerdown', handleDocPointerDownForAi)
})

defineExpose({
  closeAiMenu
})
</script>
