<template>
  <NotePanelShell :model-value="visible" :compact="compact" :fullscreen="true" :before-close="closeEditor">
    <template #header>
      <div class="note-editor-head">
        <div class="note-editor-head__left">
          <button
            class="note-icon note-icon--back"
            type="button"
            aria-label="关闭笔记"
            title="保存并返回"
            @click="closeEditor()"
          >
            <MobileIcon name="back" :size="22" />
          </button>
          <span class="note-head-title" :title="form.title || '无标题文档'">
            {{ form.title || '无标题文档' }}
          </span>
          <span class="note-save-state" :class="{ 'has-error': saveError }" role="status">{{ saveStatus }}</span>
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
                {{ selectedExcerpt ? '已自动捕获选中段落' : '基于当前笔记全文提供帮助' }}
              </p>
              <button type="button" role="menuitem" @click="askAiOnNote('explain')">
                <strong>解析核心概念</strong>
                <span>拆解难点并举例说明</span>
              </button>
              <button type="button" role="menuitem" @click="askAiOnNote('polish')">
                <strong>润色与结构整理</strong>
                <span>优化条理并生成提纲</span>
              </button>
              <button type="button" role="menuitem" @click="askAiOnNote('quiz')">
                <strong>根据笔记出 3 道自测题</strong>
                <span>即时检验掌握情况</span>
              </button>
              <button type="button" role="menuitem" @click="askAiOnNote('continue')">
                <strong>续写补充要点</strong>
                <span>补齐遗漏的知识细节</span>
              </button>
            </div>
          </Teleport>

          <button
            class="note-icon"
            type="button"
            :aria-label="form.favorite ? '取消置顶' : '置顶笔记'"
            :title="form.favorite ? '取消置顶' : '置顶笔记'"
            :aria-pressed="form.favorite"
            @click="toggleFavorite"
          >
            <AppIcon name="pin" :size="18" />
          </button>
          <button
            class="note-icon"
            type="button"
            aria-label="导出笔记"
            title="导出笔记"
            :disabled="exporting"
            @click="exportNote"
          >
            <AppIcon name="download" :size="18" />
          </button>
          <button
            class="note-icon"
            type="button"
            aria-label="撤销"
            title="撤销"
            :disabled="!editor?.can().undo()"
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
            :disabled="!editor?.can().redo()"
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
            @click="showOutline = !showOutline"
          >
            <AppIcon name="list" :size="18" />
          </button>
          <button
            class="note-manual-save"
            type="button"
            :disabled="loading || Boolean(loadError) || saving || imageUploading > 0"
            aria-label="保存笔记"
            @click="manualSave"
          >
            {{ saving ? '保存中' : '保存' }}
          </button>
        </div>
      </div>
    </template>

    <div v-if="loading" class="note-editor-message" role="status">正在打开笔记…</div>
    <div v-else-if="loadError" class="note-editor-message" role="alert">
      <p>{{ loadError }}</p>
      <button class="note-soft-button" type="button" @click="initialize">重新加载</button>
    </div>

    <div v-else class="note-yuque-layout">
      <!-- 左侧文档目录栏（桌面端展示，参照语雀知识库结构） -->
      <aside v-if="!compact" class="note-yuque-sidebar" aria-label="笔记目录">
        <div class="note-yuque-sidebar__head">
          <label class="note-notebook-picker">
            <MobileIcon name="book" :size="15" />
            <select v-model="form.notebookId" aria-label="归档到笔记本" @change="changed">
              <option :value="null">全部笔记 · 随手记</option>
              <option v-for="book in notebooks" :key="book.id" :value="book.id">{{ book.name }}</option>
            </select>
          </label>
          <button
            type="button"
            class="note-yuque-add-btn"
            aria-label="新建一篇笔记"
            title="新建一篇笔记"
            @click="createSiblingNote"
          >
            <AppIcon name="plus" :size="15" />
          </button>
        </div>

        <div class="note-yuque-sidebar__search">
          <AppIcon name="search" :size="14" />
          <input
            v-model="sidebarKeyword"
            type="text"
            placeholder="搜索目录文档"
            aria-label="筛选左侧目录文档"
          />
        </div>

        <div class="note-yuque-sidebar__section-label">目录</div>
        <ul class="note-yuque-sidebar__list">
          <li v-for="item in filteredCatalogNotes" :key="item.id">
            <button
              type="button"
              class="note-yuque-sidebar__item"
              :class="{ 'is-active': item.id === noteId }"
              :title="item.title || '无标题文档'"
              @click="switchToNote(item.id)"
            >
              <span class="note-yuque-sidebar__title">{{ item.title || '无标题文档' }}</span>
            </button>
          </li>
          <li v-if="!filteredCatalogNotes.length" class="note-yuque-sidebar__empty">
            {{ sidebarKeyword.trim() ? '无匹配文档' : '暂无其他笔记' }}
          </li>
        </ul>

        <div class="note-yuque-sidebar__footer">
          <span>{{ wordCount }} 字</span>
          <span>{{ filteredCatalogNotes.length }} 篇文档</span>
        </div>
      </aside>

      <!-- 中央专注编辑画布 -->
      <div class="note-yuque-canvas">
        <div
          class="note-editor-document"
          :data-ai-source-title="form.title || '学习笔记'"
          :data-ai-source-id="noteId ?? undefined"
          data-ai-source-type="note"
        >
          <div v-if="compact" class="note-editor-meta">
            <label class="note-notebook-picker">
              <MobileIcon name="book" :size="16" />
              <select v-model="form.notebookId" aria-label="归档到笔记本" @change="changed">
                <option :value="null">随手记</option>
                <option v-for="book in notebooks" :key="book.id" :value="book.id">{{ book.name }}</option>
              </select>
            </label>
          </div>

          <p v-if="notebookError" class="note-inline-error">
            {{ notebookError }}<button type="button" @click="loadNotebooks">重试</button>
          </p>

          <div v-if="source.sourceType !== 'GENERAL'" class="note-source">
            <button v-if="sourceRoute" type="button" class="note-source__link" @click="goToSource">
              <MobileIcon :name="source.sourceType === 'QUESTION' ? 'pencil' : 'book'" :size="16" />
              <span
                >{{ source.sourceTitle || '查看出处'
                }}<small v-if="source.pageNumber"> · 第 {{ source.pageNumber }} 页</small></span
              >
              <MobileIcon name="next" :size="14" />
            </button>
            <p v-else class="note-source__label">{{ source.sourceTitle || '学习记录' }}</p>
            <blockquote v-if="source.sourceExcerpt">{{ source.sourceExcerpt }}</blockquote>
          </div>

          <nav v-if="compact && showOutline" class="note-outline" aria-label="笔记大纲">
            <span v-if="!outline.length">添加标题后会显示大纲</span>
            <button
              v-for="heading in outline"
              :key="heading.pos"
              type="button"
              :style="{ paddingLeft: (heading.level - 1) * 12 + 'px' }"
              @click="jumpHeading(heading.pos)"
            >
              {{ heading.text || '未命名标题' }}
            </button>
          </nav>

          <input
            v-model="form.title"
            class="note-title-input"
            aria-label="笔记标题"
            placeholder="无标题文档"
            maxlength="200"
            @input="changed"
          />

          <EditorContent :editor="editor" class="note-rich-editor" />
        </div>
      </div>

      <!-- 右侧文档大纲栏（可收起/展开） -->
      <aside v-if="!compact && showOutline" class="note-yuque-outline" aria-label="文档大纲">
        <div class="note-yuque-outline__head">
          <span>大纲</span>
          <div class="note-yuque-outline__head-right">
            <span class="note-yuque-outline__count">{{ outline.length ? `${outline.length} 节` : '自动生成' }}</span>
            <button
              type="button"
              class="note-yuque-outline__collapse"
              aria-label="收起大纲"
              title="收起大纲"
              @click="showOutline = false"
            >
              <svg
                width="14"
                height="14"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
                stroke-linecap="round"
                stroke-linejoin="round"
                aria-hidden="true"
              >
                <path d="m9 6 6 6-6 6" />
              </svg>
            </button>
          </div>
        </div>
        <nav v-if="outline.length" class="note-yuque-outline__list">
          <button
            v-for="heading in outline"
            :key="heading.pos"
            type="button"
            class="note-yuque-outline__item"
            :class="`note-yuque-outline__item--h${heading.level}`"
            @click="jumpHeading(heading.pos)"
          >
            {{ heading.text || '未命名标题' }}
          </button>
        </nav>
        <p v-else class="note-yuque-outline__empty">
          在正文中使用标题（标题 1 / 2 / 3）后，这里会自动生成目录大纲，点击即可定位。
        </p>
      </aside>
      <button
        v-else-if="!compact"
        type="button"
        class="note-yuque-outline-expand"
        aria-label="展开大纲"
        title="展开大纲"
        @click="showOutline = true"
      >
        <svg
          width="14"
          height="14"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="2"
          stroke-linecap="round"
          stroke-linejoin="round"
          aria-hidden="true"
        >
          <path d="m15 6-6 6 6 6" />
        </svg>
        <span>大纲</span>
      </button>
    </div>

    <template #footer>
      <div v-if="imageError" class="note-save-error" role="alert">
        <span>{{ imageError }}</span>
        <button type="button" :disabled="imageUploading > 0" @click="retryImages">重试插入</button>
        <button type="button" @click="dismissImageError">关闭提示</button>
      </div>
      <div v-if="saveError" class="note-save-error" role="alert">
        <span>{{ saveError }}</span>
        <button type="button" @click="save">重试保存</button>
        <button v-if="conflict" type="button" @click="saveCopy">另存一份</button>
      </div>
      <div
        v-if="!loading && !loadError"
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
          :aria-pressed="editor?.isActive('bold')"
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
          :aria-pressed="editor?.isActive('italic')"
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
          :aria-pressed="editor?.isActive('bulletList')"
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
          :aria-pressed="editor?.isActive('taskList')"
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
          :aria-pressed="editor?.isActive('blockquote')"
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
          :aria-pressed="editor?.isActive('codeBlock')"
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
  </NotePanelShell>
  <Teleport to="body">
    <div v-if="collapsed && !visible" class="note-resume" role="group" aria-label="已收起的笔记">
      <button class="note-resume__open" type="button" aria-label="继续编辑笔记" @click="resumeEditor">
        <MobileIcon name="pencil" :size="18" />
        <span
          >{{ form.title || '未命名笔记' }}<small>{{ saveStatus }} · 继续编辑</small></span
        >
      </button>
      <button class="note-icon" type="button" aria-label="关闭已收起的笔记" @click="closeEditor()">
        <AppIcon name="close" :size="18" />
      </button>
    </div>
  </Teleport>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { EditorContent, useEditor } from '@tiptap/vue-3'
import { EditorState } from '@tiptap/pm/state'
import StarterKit from '@tiptap/starter-kit'
import TaskList from '@tiptap/extension-task-list'
import TaskItem from '@tiptap/extension-task-item'
import Placeholder from '@tiptap/extension-placeholder'
import { ElMessage } from 'element-plus'
import AppIcon from '@/components/AppIcon.vue'
import MobileIcon from '@/components/MobileIcon.vue'
import NotePanelShell from '@/components/notes/NotePanelShell.vue'
import {
  NoteImage,
  addImagePlaceholder,
  removeImagePlaceholder,
  imagePlaceholderPosition
} from '@/components/notes/noteImageExtension'
import { prepareNoteImage, downloadNoteDocument } from '@/utils/noteImageFiles'
import {
  createNoteApi,
  getNoteApi,
  getNotesApi,
  getNotebooksApi,
  updateNoteApi,
  uploadNoteImageApi,
  isNoteImageUrl,
  type NoteContext,
  type NoteNotebook,
  type PersonalNote
} from '@/api/modules/note'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'
import { notifyLocalNoteDraftsChanged } from '@/composables/usePwa'
import { useUserStore } from '@/stores/user'
import { emptyNoteDocument, noteSourceRoute, readNoteDocument } from '@/utils/noteDocument'
import { getErrorMessage } from '@/utils/errorMessage'
import { safeRandomUuid } from '@/utils/uuid'

const emit = defineEmits<{
  'ask-assistant': [payload: { prompt: string; fullscreen?: boolean }]
}>()

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const { visible, request, openNote, createNote, notifySaved } = useNoteWorkspace()
const collapsed = ref(false)
const compact = ref(window.innerWidth < 1100)
const loading = ref(false)
const loadError = ref('')
const saveError = ref('')
const notebookError = ref('')
const saving = ref(false)
const conflict = ref(false)
const restored = ref(false)
const notebooks = ref<NoteNotebook[]>([])
const catalogNotes = ref<PersonalNote[]>([])
const sidebarKeyword = ref('')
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
function handleDocPointerDownForAi(event: PointerEvent) {
  if (!aiMenuOpen.value) return
  const target = event.target as Node | null
  if (target && (aiMenuRef.value?.contains(target) || aiPopoverRef.value?.contains(target))) return
  aiMenuOpen.value = false
}
const noteId = ref<number | null>(null)
const source = ref<NoteContext>({ sourceType: 'GENERAL' })
const form = reactive({
  title: '',
  contentJson: JSON.stringify(emptyNoteDocument()),
  contentText: '',
  notebookId: null as number | null,
  favorite: false
})
const showOutline = ref(window.innerWidth >= 1100)
const editorRevision = ref(0)
const imageInput = ref<HTMLInputElement>()
const imageUploading = ref(0)
const imageError = ref('')
const exporting = ref(false)
let failedImages: File[] = []
let imageInsertionPosition: number | undefined
let imageUploadController: AbortController | null = null
let version = 0
let clientKey = ''
let activeKey = 0
let ownerToken = ''
let draftKey = ''
let savedFingerprint = ''
let localDraftStored = true
let timer: ReturnType<typeof setTimeout> | null = null
let saveTask: { key: number; promise: Promise<boolean> } | null = null
let media: MediaQueryList | null = null

const editor = useEditor({
  extensions: [
    StarterKit.configure({ heading: { levels: [1, 2, 3] }, link: false }),
    TaskList,
    TaskItem.configure({ nested: true }),
    NoteImage,
    Placeholder.configure({ placeholder: '记下此刻的理解，选中文本可随时召唤 AI 助教…' })
  ],
  content: emptyNoteDocument(),
  editorProps: {
    attributes: { 'aria-label': '笔记正文', role: 'textbox', 'aria-multiline': 'true', spellcheck: 'false' },
    handlePaste(view, event) {
      const files = Array.from(event.clipboardData?.files || [])
      if (!files.length) return false
      event.preventDefault()
      void insertImages(files, view.state.selection.from)
      return true
    },
    handleDrop(view, event, _slice, moved) {
      const files = Array.from(event.dataTransfer?.files || [])
      if (moved || !files.length) return false
      event.preventDefault()
      const position = view.posAtCoords({ left: event.clientX, top: event.clientY })?.pos
      void insertImages(files, position)
      return true
    }
  },
  onUpdate({ editor: current }) {
    form.contentJson = JSON.stringify(current.getJSON())
    form.contentText = current.getText()
    editorRevision.value++
    changed()
  },
  onSelectionUpdate() {
    editorRevision.value++
  }
})
const fieldsFingerprint = (value: typeof form) =>
  JSON.stringify({
    title: value.title.trim(),
    contentJson: value.contentJson,
    contentText: value.contentText,
    notebookId: value.notebookId ?? null,
    favorite: Boolean(value.favorite)
  })
const fingerprint = () => fieldsFingerprint(form)
const dirty = computed(() => {
  void editorRevision.value
  return fingerprint() !== savedFingerprint
})
const meaningful = () =>
  Boolean(form.title.trim() || form.contentText.trim() || form.contentJson.includes('"type":"image"'))
const saveable = () => noteId.value !== null || meaningful()
const sourceRoute = computed(() => noteSourceRoute(source.value))
const saveStatus = computed(() =>
  loading.value
    ? '打开中'
    : imageUploading.value > 0
      ? '正在插入图片…'
      : saving.value
        ? '保存中…'
        : saveError.value
          ? localDraftStored
            ? '已暂存本机'
            : '尚未保存'
          : restored.value && dirty.value
            ? '已恢复草稿'
            : dirty.value && saveable()
              ? '待保存'
              : noteId.value
                ? '已保存'
                : '随手记'
)
const headingLevel = computed(() => {
  void editorRevision.value
  return editor.value?.isActive('heading') ? String(editor.value.getAttributes('heading').level) : '0'
})
const outline = computed(() => {
  void editorRevision.value
  const headings: { pos: number; level: number; text: string }[] = []
  editor.value?.state.doc.descendants((node, pos) => {
    if (node.type.name === 'heading')
      headings.push({ pos: pos + 1, level: Number(node.attrs.level), text: node.textContent })
  })
  return headings
})

const wordCount = computed(() => {
  void editorRevision.value
  return (form.contentText || '').replace(/\s+/g, '').length
})

const selectedExcerpt = computed(() => {
  void editorRevision.value
  const ed = editor.value
  if (!ed) return ''
  const { from, to } = ed.state.selection
  if (from === to) return ''
  return ed.state.doc.textBetween(from, to, '\n').trim().slice(0, 1200)
})

const filteredCatalogNotes = computed(() => {
  const kw = sidebarKeyword.value.trim().toLowerCase()
  return catalogNotes.value.filter((item) => {
    if (form.notebookId !== null && item.notebookId !== form.notebookId) return false
    if (!kw) return true
    return (
      (item.title || '').toLowerCase().includes(kw) ||
      (item.contentText || '').toLowerCase().includes(kw)
    )
  })
})

function askAiOnNote(action: 'explain' | 'polish' | 'quiz' | 'continue') {
  aiMenuOpen.value = false
  const title = form.title.trim() || '当前笔记'
  const excerpt = selectedExcerpt.value || form.contentText.trim().slice(0, 1800)
  if (!excerpt) {
    ElMessage.info('请先在笔记中写下一些内容，或选中需要提问的段落')
    return
  }
  const instructions: Record<typeof action, string> = {
    explain: `请结合我的笔记《${title}》中的以下内容，用通俗易懂的方式解析核心概念并举例说明：\n\n「${excerpt}」`,
    polish: `请帮我润色并重新整理笔记《${title}》的结构，提炼清晰的小标题与要点：\n\n「${excerpt}」`,
    quiz: `请根据我的笔记《${title}》的以下内容，出 3 道检验理解程度的练习题（附答案与简析）：\n\n「${excerpt}」`,
    continue: `请基于我的笔记《${title}》已有内容，帮我补充容易遗漏的关键知识点或延伸结论：\n\n「${excerpt}」`
  }
  emit('ask-assistant', { prompt: instructions[action], fullscreen: false })
}

async function loadCatalogNotes() {
  if (!userStore.token) return
  try {
    const res = await getNotesApi({ pageNum: 1, pageSize: 50 })
    catalogNotes.value = res.data?.data?.records || []
  } catch {
    // 目录拉取失败不阻塞编辑
  }
}

async function switchToNote(id: number) {
  if (id === noteId.value) return
  if (dirty.value && saveable()) {
    await save()
  }
  openNote(id)
}

async function createSiblingNote() {
  if (dirty.value && saveable()) {
    await save()
  }
  createNote({ sourceType: 'GENERAL' }, form.notebookId ?? undefined)
}

function removeDraft() {
  try {
    if (draftKey) {
      localStorage.removeItem(draftKey)
      notifyLocalNoteDraftsChanged()
    }
  } catch {
    /* A saved server copy remains available. */
  }
}
function persistDraft() {
  if (!draftKey || loading.value || !saveable()) return
  if (fingerprint() === savedFingerprint) {
    removeDraft()
    return
  }
  try {
    localStorage.setItem(
      draftKey,
      JSON.stringify({ ...form, id: noteId.value, version, clientKey, source: source.value })
    )
    localDraftStored = true
    notifyLocalNoteDraftsChanged()
  } catch {
    localDraftStored = false
  }
}
function changed() {
  if (loading.value || !visible.value) return
  persistDraft()
  if (timer) clearTimeout(timer)
  if (conflict.value) return
  timer = setTimeout(() => void save(), 700)
}
function toggleFavorite() {
  form.favorite = !form.favorite
  changed()
}
async function loadNotebooks() {
  const token = userStore.token
  try {
    const result = await getNotebooksApi()
    if (token !== userStore.token) return
    notebooks.value = result.data.data
    notebookError.value = ''
  } catch (error) {
    if (token === userStore.token) notebookError.value = getErrorMessage(error, '笔记本暂未加载')
  }
}
function applyNote(note: PersonalNote) {
  noteId.value = note.id
  version = note.version
  clientKey = note.clientKey || clientKey
  source.value = {
    sourceType: note.sourceType,
    sourceId: note.sourceId,
    practiceSessionId: note.practiceSessionId,
    pageNumber: note.pageNumber,
    sourceTitle: note.sourceTitle,
    sourceExcerpt: note.sourceExcerpt
  }
  Object.assign(form, {
    title: note.title,
    contentJson: note.contentJson,
    contentText: note.contentText,
    notebookId: note.notebookId ?? null,
    favorite: note.favorite
  })
}
async function initialize() {
  const current = request.value
  if (!current) return
  collapsed.value = false
  aiMenuOpen.value = false
  imageUploadController?.abort()
  imageUploading.value = 0
  imageError.value = ''
  failedImages = []
  if (timer) clearTimeout(timer)
  const key = (activeKey = current.key)
  ownerToken = userStore.token
  loading.value = true
  saving.value = false
  loadError.value = saveError.value = ''
  conflict.value = restored.value = false
  showOutline.value = !compact.value
  noteId.value = null
  version = 0
  try {
    clientKey = safeRandomUuid()
    source.value = current.context || { sourceType: 'GENERAL' }
    Object.assign(form, {
      title: '',
      contentJson: JSON.stringify(emptyNoteDocument()),
      contentText: '',
      notebookId: current.notebookId ?? null,
      favorite: false
    })
    const owner = userStore.profile?.id || userStore.profile?.username
    const target = current.id
      ? `note-${current.id}`
      : `new-${source.value.sourceType}-${source.value.sourceId || 0}-${source.value.practiceSessionId || 0}-${source.value.pageNumber || 0}-${current.notebookId || 0}`
    draftKey = owner ? `personal-note-draft:${owner}:${target}` : ''
    void loadNotebooks()
    void loadCatalogNotes()
    let draft: (typeof form & { id: number | null; version: number; clientKey: string; source: NoteContext }) | null =
      null
    try {
      const stored = draftKey ? localStorage.getItem(draftKey) : null
      if (stored) {
        const parsed = JSON.parse(stored)
        readNoteDocument(parsed.contentJson)
        if (
          typeof parsed.title !== 'string' ||
          typeof parsed.contentText !== 'string' ||
          typeof parsed.clientKey !== 'string' ||
          !Number.isInteger(parsed.version)
        )
          throw new Error('Invalid draft')
        draft = parsed
      }
    } catch {
      ElMessage.warning('本机草稿无法读取，将尝试打开服务器版本')
    }
    let serverNote: PersonalNote | null = null
    const existingId = current.id || draft?.id
    if (existingId) {
      try {
        const result = await getNoteApi(existingId)
        if (key !== activeKey || ownerToken !== userStore.token) return
        serverNote = result.data.data
        applyNote(serverNote)
      } catch (error) {
        if (key !== activeKey || ownerToken !== userStore.token) return
        if (!draft) throw error
        saveError.value = '暂时无法同步，已打开本机草稿'
      }
    }
    savedFingerprint = saveError.value ? '' : fingerprint()
    if (draft) {
      if (serverNote && fieldsFingerprint(draft) === savedFingerprint) {
        removeDraft()
        if (!current.id) {
          noteId.value = null
          version = 0
          clientKey = safeRandomUuid()
          source.value = current.context || { sourceType: 'GENERAL' }
          Object.assign(form, {
            title: '',
            contentJson: JSON.stringify(emptyNoteDocument()),
            contentText: '',
            notebookId: current.notebookId ?? null,
            favorite: false
          })
          savedFingerprint = fingerprint()
        }
      } else {
        Object.assign(form, {
          title: draft.title,
          contentJson: draft.contentJson,
          contentText: draft.contentText,
          notebookId: draft.notebookId ?? null,
          favorite: Boolean(draft.favorite)
        })
        noteId.value = serverNote?.id || draft.id || null
        version = draft.version
        clientKey = draft.clientKey
        if (!serverNote && draft.source) source.value = draft.source
        restored.value = true
        if (serverNote && draft.version !== serverNote.version) {
          conflict.value = true
          saveError.value = '笔记已在其他窗口更新，本机草稿已保留，可另存一份'
        }
      }
    }
    await nextTick()
    if (key !== activeKey) return
    const currentEditor = editor.value
    if (currentEditor) {
      currentEditor.commands.setContent(readNoteDocument(form.contentJson), { emitUpdate: false })
      currentEditor.view.updateState(
        EditorState.create({
          doc: currentEditor.state.doc,
          schema: currentEditor.schema,
          plugins: currentEditor.state.plugins
        })
      )
    }
    editorRevision.value++
  } catch (error) {
    if (key === activeKey) loadError.value = getErrorMessage(error, '笔记无法打开')
  } finally {
    if (key === activeKey) {
      loading.value = false
      if (restored.value && !loadError.value && !saveError.value) changed()
    }
  }
}

async function performSave(): Promise<boolean> {
  const key = activeKey
  if (loading.value || loadError.value || !saveable() || !dirty.value) return true
  saving.value = true
  saveError.value = ''
  try {
    while (key === activeKey && ownerToken === userStore.token && saveable() && fingerprint() !== savedFingerprint) {
      const submitted = { ...form, title: form.title.trim() }
      const submittedFingerprint = fieldsFingerprint(submitted)
      if (submitted.contentJson.length > 200000 || submitted.contentText.length > 100000)
        throw new Error('这篇笔记较长，请导出后拆成两篇保存')
      const response = noteId.value
        ? await updateNoteApi(noteId.value, { ...submitted, version })
        : await createNoteApi({ ...submitted, ...source.value, clientKey })
      if (key !== activeKey || ownerToken !== userStore.token) return false
      const result = response.data.data
      noteId.value = result.id
      version = result.version
      const unchangedDuringRequest = fingerprint() === submittedFingerprint
      if (!submitted.title && !form.title.trim() && result.title) {
        form.title = result.title
      }
      // 以本次已提交快照作为基准（若期间未继续编辑且自动补全了默认标题，一并纳入已保存指纹），
      // 避免服务端对正文做轻微规范化后导致 while 循环立即重复发起第二次保存请求。
      savedFingerprint = unchangedDuringRequest ? fingerprint() : submittedFingerprint
      conflict.value = false
      restored.value = false
      editorRevision.value++
      if (fingerprint() === savedFingerprint) removeDraft()
      else persistDraft()
      notifySaved()
      void loadCatalogNotes()
    }
    return true
  } catch (error) {
    if (key === activeKey) {
      saveError.value = getErrorMessage(error, '暂时未能保存，请重试')
      conflict.value = /版本|冲突|其他|更新|删除/.test(saveError.value)
      persistDraft()
    }
    return false
  } finally {
    if (key === activeKey) saving.value = false
  }
}
function save(): Promise<boolean> {
  if (timer) {
    clearTimeout(timer)
    timer = null
  }
  if (saveTask?.key === activeKey) return saveTask.promise
  const key = activeKey
  const promise = performSave().finally(() => {
    if (saveTask?.key === key) saveTask = null
  })
  saveTask = { key, promise }
  return promise
}
async function manualSave() {
  if (!saveable()) {
    ElMessage.info('先写下标题或内容，再保存笔记')
    return
  }
  if (await save()) ElMessage.success('笔记已保存')
}
function collapseEditor() {
  if (imageUploading.value > 0) {
    ElMessage.info('图片正在上传，完成后即可收起')
    return
  }
  persistDraft()
  void save()
  collapsed.value = true
  visible.value = false
}
function resumeEditor() {
  collapsed.value = false
  visible.value = true
}
async function closeEditor(done?: () => void) {
  if (imageUploading.value > 0) {
    ElMessage.info('图片正在上传，完成后即可关闭')
    return
  }
  const closingKey = activeKey
  persistDraft()
  if (!(await save())) {
    if (closingKey === activeKey) resumeEditor()
    return
  }
  if (closingKey !== activeKey) return
  collapsed.value = false
  visible.value = false
  request.value = null
  done?.()
}
async function saveCopy() {
  if (saving.value) return
  noteId.value = null
  version = 0
  clientKey = safeRandomUuid()
  form.title = (form.title || '笔记') + '（副本）'
  savedFingerprint = ''
  persistDraft()
  await save()
}
async function goToSource() {
  const target = sourceRoute.value
  if (!target) return
  await closeEditor()
  if (visible.value) return
  await router.push(target)
}
function setHeading(event: Event) {
  const level = Number((event.target as HTMLSelectElement).value)
  if (!level) editor.value?.chain().focus().setParagraph().run()
  else
    editor.value
      ?.chain()
      .focus()
      .setHeading({ level: level as 1 | 2 | 3 })
      .run()
}
function preserveEditorSelection(event: MouseEvent) {
  if ((event.target as HTMLElement).closest('button')) event.preventDefault()
}
function jumpHeading(pos: number) {
  editor.value?.chain().focus().setTextSelection(pos).scrollIntoView().run()
  if (compact.value) showOutline.value = false
}
async function exportNote() {
  if (exporting.value || imageUploading.value) return
  exporting.value = true
  try {
    await downloadNoteDocument({
      title: form.title,
      document: readNoteDocument(form.contentJson),
      source: { ...source.value }
    })
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '导出失败，请稍后重试'))
  } finally {
    exporting.value = false
  }
}
function openImagePicker() {
  imageInsertionPosition = editor.value?.state.selection.from
  imageInput.value?.click()
}
function chooseImages(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files || [])
  input.value = ''
  void insertImages(files, imageInsertionPosition)
}
function retryImages() {
  void insertImages([...failedImages])
}
function dismissImageError() {
  imageError.value = ''
  failedImages = []
}
async function insertImages(files: File[], position?: number) {
  const currentEditor = editor.value
  if (!currentEditor || loading.value || !visible.value || !files.length) return
  if (imageUploading.value) {
    ElMessage.info('请等当前图片插入完成')
    return
  }
  if (files.length > 6) {
    ElMessage.warning('一次最多插入 6 张图片')
    return
  }
  const key = activeKey
  const token = userStore.token
  const controller = (imageUploadController = new AbortController())
  imageError.value = ''
  failedImages = []
  imageUploading.value = files.length
  const start = Math.max(
    0,
    Math.min(position ?? currentEditor.state.selection.from, currentEditor.state.doc.content.size)
  )
  const placeholders = files.map(() => safeRandomUuid())
  placeholders.forEach((id) => addImagePlaceholder(currentEditor, id, start))
  try {
    for (const [index, file] of files.entries()) {
      if (controller.signal.aborted || key !== activeKey || token !== userStore.token) return
      try {
        const imageFile = await prepareNoteImage(file)
        const response = await uploadNoteImageApi(imageFile, controller.signal)
        if (controller.signal.aborted || key !== activeKey || token !== userStore.token) return
        const data = response.data.data
        if (!isNoteImageUrl(data.url)) throw new Error('图片地址无效')
        const target = imagePlaceholderPosition(currentEditor, placeholders[index])
        if (target !== undefined)
          currentEditor.commands.insertContentAt(
            target,
            { type: 'image', attrs: { src: data.url, width: data.width, height: data.height, alt: '' } },
            { updateSelection: false }
          )
      } catch (error) {
        if (controller.signal.aborted || key !== activeKey || token !== userStore.token) return
        failedImages.push(file)
        imageError.value = getErrorMessage(error, '图片未能插入，请重试')
      } finally {
        if (key === activeKey && !currentEditor.isDestroyed) {
          removeImagePlaceholder(currentEditor, placeholders[index])
          imageUploading.value--
        }
      }
    }
  } finally {
    if (key === activeKey) imageUploading.value = 0
  }
}
function syncLayout() {
  compact.value = window.innerWidth < 1100
}
function beforeUnload(event: BeforeUnloadEvent) {
  if (imageUploading.value) {
    event.preventDefault()
    event.returnValue = ''
  }
  if ((visible.value || collapsed.value) && dirty.value) {
    persistDraft()
    if (!localDraftStored) {
      event.preventDefault()
      event.returnValue = ''
    }
  }
}
watch(
  request,
  () => {
    void initialize()
  },
  { immediate: true }
)
// 切换左侧导航去其他页面时自动把笔记收起至右下角续写条（并自动保存），不阻断其他操作。
watch(
  () => route?.path,
  (nextPath, prevPath) => {
    if (prevPath && nextPath !== prevPath && visible.value) {
      collapseEditor()
    }
  }
)
watch(
  () => userStore.token,
  (value) => {
    if (value !== ownerToken) {
      imageUploadController?.abort()
      activeKey++
      collapsed.value = false
      visible.value = false
      if (timer) clearTimeout(timer)
    }
  }
)
function handleOnlineReconnect() {
  if ((visible.value || collapsed.value) && !loading.value && !loadError.value && dirty.value && !conflict.value) {
    void save()
  }
}
onMounted(() => {
  media = window.matchMedia('(max-width: 1099px)')
  media.addEventListener('change', syncLayout)
  window.addEventListener('beforeunload', beforeUnload)
  window.addEventListener('online', handleOnlineReconnect)
  document.addEventListener('pointerdown', handleDocPointerDownForAi)
})
onBeforeUnmount(() => {
  imageUploadController?.abort()
  if (visible.value || collapsed.value) persistDraft()
  activeKey++
  if (timer) clearTimeout(timer)
  media?.removeEventListener('change', syncLayout)
  window.removeEventListener('beforeunload', beforeUnload)
  window.removeEventListener('online', handleOnlineReconnect)
  document.removeEventListener('pointerdown', handleDocPointerDownForAi)
})
</script>

<style>
.note-editor-drawer {
  --el-drawer-padding-primary: 0px;
  background: var(--panel);
}
.note-editor-drawer .el-drawer__header {
  margin: 0;
  padding: 8px 14px;
  border-bottom: 1px solid var(--line);
}
.note-editor-drawer .el-drawer__body {
  min-height: 0;
  padding: 0;
  overscroll-behavior: contain;
}
.note-editor-drawer .el-drawer__footer {
  padding: 0;
  border-top: 1px solid var(--line);
  text-align: left;
}
.note-editor-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  gap: 12px;
}
.note-editor-head__left {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  flex: 1;
}
.note-editor-head__right {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
}
.note-head-title {
  overflow: hidden;
  max-width: 320px;
  color: var(--text);
  font-size: 14px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.note-save-state {
  flex: none;
  font-size: 12px;
  color: var(--muted);
  white-space: nowrap;
}
.note-save-state.has-error {
  color: var(--accent);
}
.note-manual-save {
  flex: none;
  height: 32px;
  padding: 0 14px;
  border: 1px solid var(--line-strong);
  border-radius: 8px;
  background: var(--panel);
  color: var(--text);
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}
.note-manual-save:hover:not(:disabled) {
  border-color: var(--nav-active, #1677ff);
  background: var(--nav-active-soft, #eef5ff);
  color: var(--nav-active, #1677ff);
}
.note-manual-save:disabled {
  opacity: 0.45;
  cursor: default;
}

/* AI 实时协助菜单 */
.note-ai-menu {
  position: relative;
}
.note-ai-trigger {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 32px;
  padding: 0 11px;
  border: 1px solid color-mix(in srgb, var(--nav-active, #1677ff) 32%, var(--line));
  border-radius: 999px;
  background: var(--nav-active-soft, #eef5ff);
  color: var(--nav-active, #1677ff);
  font: inherit;
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.15s ease, transform 0.14s ease;
}
.note-ai-trigger:hover {
  background: color-mix(in srgb, var(--nav-active, #1677ff) 16%, var(--panel));
}
.note-ai-popover {
  position: fixed;
  z-index: 2600;
  width: 244px;
  padding: 8px;
  border: 1px solid var(--line);
  border-radius: 14px;
  background: var(--panel);
  box-shadow: var(--shadow-lg);
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.note-ai-popover__hint {
  margin: 0 0 4px;
  padding: 4px 8px;
  color: var(--muted);
  font-size: 11.5px;
}
.note-ai-popover button {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
  width: 100%;
  padding: 8px 10px;
  border: 0;
  border-radius: 10px;
  background: transparent;
  text-align: left;
  cursor: pointer;
  transition: background-color 0.14s ease;
}
.note-ai-popover button:hover {
  background: var(--bg-secondary);
}
.note-ai-popover button strong {
  color: var(--text);
  font-size: 13px;
  font-weight: 600;
}
.note-ai-popover button span {
  color: var(--muted);
  font-size: 11.5px;
}

.note-icon {
  display: inline-flex;
  flex: 0 0 auto;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}
.note-icon:hover:not(:disabled),
.note-icon[aria-pressed='true'] {
  background: var(--bg-secondary);
  color: var(--nav-active, #1677ff);
}
.note-icon:disabled {
  color: var(--line-strong);
  cursor: default;
}

/* 语雀三栏文档工作台布局 */
.note-yuque-layout {
  display: flex;
  flex: 1 1 auto;
  min-height: 0;
  width: 100%;
  overflow: hidden;
  background: var(--panel);
}
.note-yuque-sidebar {
  display: flex;
  flex-direction: column;
  flex: 0 0 248px;
  min-height: 0;
  border-right: 1px solid var(--line);
  background: var(--bg);
}
.note-yuque-sidebar__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  padding: 12px 12px 8px;
}
.note-yuque-add-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  flex-shrink: 0;
  padding: 0;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: var(--panel);
  color: var(--text-secondary);
  cursor: pointer;
}
.note-yuque-add-btn:hover {
  border-color: var(--nav-active, #1677ff);
  color: var(--nav-active, #1677ff);
}
.note-yuque-sidebar__search {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 0 12px 10px;
  padding: 0 10px;
  height: 32px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: var(--panel);
  color: var(--muted);
}
.note-yuque-sidebar__search input {
  flex: 1;
  min-width: 0;
  border: 0;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-size: 12.5px;
  outline: none;
}
.note-yuque-sidebar__section-label {
  padding: 4px 14px 6px;
  color: var(--muted);
  font-size: 11.5px;
  font-weight: 600;
  letter-spacing: 0.04em;
}
.note-yuque-sidebar__list {
  flex: 1 1 auto;
  min-height: 0;
  margin: 0;
  padding: 0 8px 12px;
  overflow-y: auto;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.note-yuque-sidebar__item {
  display: flex;
  align-items: center;
  width: 100%;
  padding: 8px 10px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 13px;
  text-align: left;
  cursor: pointer;
  transition: background-color 0.14s ease, color 0.14s ease;
}
.note-yuque-sidebar__item:hover {
  background: var(--bg-secondary);
  color: var(--text);
}
.note-yuque-sidebar__item.is-active {
  background: var(--panel);
  color: var(--nav-active, #1677ff);
  font-weight: 600;
  box-shadow: var(--shadow-sm);
}
.note-yuque-sidebar__title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.note-yuque-sidebar__empty {
  padding: 16px 10px;
  color: var(--muted);
  font-size: 12px;
  text-align: center;
}
.note-yuque-sidebar__footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 14px;
  border-top: 1px solid var(--line);
  color: var(--muted);
  font-size: 11.5px;
  font-variant-numeric: tabular-nums;
}

.note-yuque-canvas {
  flex: 1 1 auto;
  min-width: 0;
  min-height: 0;
  overflow-y: auto;
  padding: 28px clamp(24px, 5vw, 72px) 64px;
  background: var(--panel);
}
.note-editor-document {
  max-width: 820px;
  margin: 0 auto;
}

.note-yuque-outline {
  display: flex;
  flex-direction: column;
  flex: 0 0 240px;
  min-height: 0;
  padding: 18px 16px;
  border-left: 1px solid var(--line);
  background: var(--panel);
  overflow-y: auto;
  gap: 14px;
}
.note-yuque-outline__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  color: var(--text);
  font-size: 13px;
  font-weight: 600;
}
.note-yuque-outline__head-right {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.note-yuque-outline__collapse {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
  transition: background-color 0.14s ease, color 0.14s ease;
}
.note-yuque-outline__collapse:hover {
  background: var(--bg-secondary);
  color: var(--text);
}
.note-yuque-outline-expand {
  display: inline-flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  flex: 0 0 34px;
  align-self: flex-start;
  margin: 18px 8px 0 0;
  padding: 10px 4px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--panel);
  color: var(--muted);
  font: inherit;
  font-size: 11.5px;
  cursor: pointer;
  transition: border-color 0.14s ease, color 0.14s ease, background-color 0.14s ease;
}
.note-yuque-outline-expand span {
  writing-mode: vertical-rl;
  letter-spacing: 0.14em;
}
.note-yuque-outline-expand:hover {
  border-color: var(--nav-active, #1677ff);
  background: var(--nav-active-soft, #eef5ff);
  color: var(--nav-active, #1677ff);
}
.note-yuque-outline__count {
  color: var(--muted);
  font-size: 11.5px;
  font-weight: 400;
}
.note-yuque-outline__list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  border-left: 1.5px solid var(--line);
  padding-left: 10px;
}
.note-yuque-outline__item {
  width: 100%;
  padding: 5px 6px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 12.5px;
  line-height: 1.45;
  text-align: left;
  cursor: pointer;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.note-yuque-outline__item:hover {
  background: var(--bg-secondary);
  color: var(--nav-active, #1677ff);
}
.note-yuque-outline__item--h1 {
  font-weight: 600;
  color: var(--text);
}
.note-yuque-outline__item--h2 {
  padding-left: 14px;
}
.note-yuque-outline__item--h3 {
  padding-left: 24px;
  font-size: 12px;
}
.note-yuque-outline__empty {
  margin: 0;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.65;
}

.note-resume {
  position: fixed;
  right: 76px;
  bottom: calc(20px + env(safe-area-inset-bottom));
  z-index: 95;
  display: flex;
  align-items: center;
  max-width: min(300px, calc(100vw - 100px));
  padding: 6px;
  border: 1px solid var(--line-strong);
  border-radius: 14px;
  background: var(--panel);
  box-shadow: var(--shadow-lg);
}
.note-resume__open {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  padding: 6px 10px;
  border: 0;
  background: transparent;
  color: var(--text);
  text-align: left;
  cursor: pointer;
}
.note-resume__open > span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.note-resume__open small {
  display: block;
  margin-top: 3px;
  color: var(--muted);
}

.note-editor-meta {
  display: flex;
  align-items: center;
  gap: 2px;
  margin-bottom: 10px;
}
.note-notebook-picker {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: 1;
  min-width: 0;
  color: var(--muted);
}
.note-notebook-picker select {
  max-width: 180px;
  width: 100%;
  border: 0;
  outline-offset: 4px;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}
.note-title-input {
  display: block;
  width: 100%;
  margin: 4px 0 20px;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-size: 32px;
  font-weight: 700;
  line-height: 1.38;
  outline: none;
}
.note-title-input::placeholder {
  color: var(--muted);
  opacity: 0.45;
}
.note-source {
  margin-bottom: 18px;
  padding: 10px 14px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--bg);
}
.note-source__link {
  display: flex;
  align-items: center;
  gap: 7px;
  width: 100%;
  padding: 0;
  border: 0;
  background: none;
  color: var(--text-secondary);
  text-align: left;
  font: inherit;
  font-size: 12px;
  cursor: pointer;
}
.note-source__link span {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.note-source__link small {
  font-size: inherit;
}
.note-source__label {
  margin: 0;
  font-size: 12px;
}
.note-source blockquote {
  max-height: 110px;
  overflow: auto;
  margin: 8px 0 0;
  padding-left: 10px;
  border-left: 2px solid var(--line-strong);
  color: var(--muted);
  font-size: 12px;
  white-space: pre-wrap;
  line-height: 1.65;
}
.note-rich-editor .tiptap {
  min-height: 420px;
  outline: none;
  color: var(--text);
  font-size: 15.5px;
  line-height: 1.85;
  overflow-wrap: anywhere;
}
.note-rich-editor .tiptap > :first-child {
  margin-top: 0;
}
.note-rich-editor p {
  margin: 0 0 14px;
}
.note-rich-editor h1,
.note-rich-editor h2,
.note-rich-editor h3 {
  margin: 26px 0 12px;
  line-height: 1.45;
}
.note-rich-editor h1 {
  font-size: 25px;
}
.note-rich-editor h2 {
  font-size: 21px;
}
.note-rich-editor h3 {
  font-size: 18px;
}
.note-rich-editor ul,
.note-rich-editor ol {
  padding-left: 24px;
}
.note-rich-editor blockquote {
  margin: 16px 0;
  padding: 2px 14px;
  border-left: 3px solid var(--line-strong);
  color: var(--text-secondary);
}
.note-rich-editor pre {
  overflow: auto;
  padding: 16px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: var(--bg);
  font-size: 13px;
  line-height: 1.7;
  white-space: pre;
}
.note-rich-editor code {
  padding: 1px 5px;
  border-radius: 4px;
  background: var(--bg-secondary);
  font-family: var(--font-mono);
  font-size: 0.88em;
}
.note-rich-editor pre code {
  padding: 0;
  background: none;
  font-size: inherit;
}
.note-rich-editor ul[data-type='taskList'] {
  padding-left: 0;
  list-style: none;
}
.note-rich-editor ul[data-type='taskList'] li {
  display: flex;
  gap: 10px;
}
.note-rich-editor ul[data-type='taskList'] li > label {
  flex: 0 0 auto;
}
.note-rich-editor ul[data-type='taskList'] li > div {
  flex: 1;
  min-width: 0;
}
.note-rich-editor input[type='checkbox'] {
  accent-color: var(--nav-active, #1677ff);
  width: 17px;
  height: 17px;
}
.note-rich-editor .is-editor-empty:first-child::before {
  height: 0;
  float: left;
  color: var(--muted);
  opacity: 0.55;
  content: attr(data-placeholder);
  pointer-events: none;
}

/* 底部排版工具栏：严格等高对齐、视觉中心统一（修复图 12 图标不整齐问题） */
.note-format-bar {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  overflow-x: auto;
  scrollbar-width: none;
  padding: 8px 16px max(8px, env(safe-area-inset-bottom));
  background: var(--panel);
}
.note-format-bar::-webkit-scrollbar {
  display: none;
}
.note-format-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: 0 0 36px;
  width: 36px;
  height: 36px;
  padding: 0;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
  transition: background-color 0.14s ease, color 0.14s ease;
}
.note-format-btn:hover:not(:disabled) {
  background: var(--bg-secondary);
  color: var(--text);
}
.note-format-btn[aria-pressed='true'] {
  color: var(--nav-active, #1677ff);
  background: var(--nav-active-soft, #eef5ff);
}
.note-format-btn svg {
  display: block;
}
.note-format-divider {
  width: 1px;
  height: 18px;
  margin: 0 2px;
  background: var(--line);
  flex-shrink: 0;
}
.note-format-select {
  height: 36px;
  padding: 0 8px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
}
.note-format-select:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.note-outline {
  display: grid;
  gap: 8px;
  margin-bottom: 14px;
  padding: 12px 0;
  border-bottom: 1px solid var(--line);
  color: var(--muted);
  font-size: 13px;
}
.note-outline button {
  border: 0;
  background: none;
  text-align: left;
  color: var(--text-secondary);
  font: inherit;
  cursor: pointer;
}
.note-editor-message {
  padding: 48px 32px;
  color: var(--muted);
  text-align: center;
}
.note-soft-button {
  border: 1px solid var(--line-strong);
  padding: 9px 18px;
  border-radius: 10px;
  background: var(--panel);
  color: var(--text);
  cursor: pointer;
}
.note-save-error {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 12px;
  padding: 10px 18px;
  color: var(--red);
  background: var(--red-soft);
  font-size: 12px;
}
.note-save-error span {
  flex: 1 1 100%;
}
.note-save-error button,
.note-inline-error button {
  border: 0;
  background: none;
  color: inherit;
  font: inherit;
  text-decoration: underline;
  cursor: pointer;
}
.note-inline-error {
  margin: 0 0 12px;
  color: var(--muted);
  font-size: 12px;
}
.note-editor-drawer button:focus-visible,
.note-editor-drawer select:focus-visible {
  outline: 2px solid var(--nav-active, #1677ff);
  outline-offset: 2px;
}
@media (max-width: 1099px) {
  .note-editor-drawer .el-drawer__header {
    padding-top: max(8px, env(safe-area-inset-top));
  }
  .note-yuque-canvas {
    padding: 16px 20px 36px;
  }
  .note-format-bar {
    justify-content: flex-start;
  }
  .note-head-title {
    display: none;
  }
  .note-title-input {
    font-size: 26px;
  }
}
</style>
