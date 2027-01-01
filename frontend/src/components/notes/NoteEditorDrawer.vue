<template>
  <NotePanelShell :model-value="visible" :compact="compact" :fullscreen="true" :before-close="closeEditor">
    <template #header>
      <NoteEditorHeader
        ref="headerRef"
        :visible="visible"
        :title="form.title"
        :save-status="saveStatus"
        :save-error="saveError"
        :has-selection="Boolean(selectedExcerpt)"
        :favorite="form.favorite"
        :exporting="exporting"
        :show-outline="showOutline"
        :loading="loading"
        :load-error="loadError"
        :saving="saving"
        :deleting="deleting"
        :can-delete="noteId !== null || meaningful()"
        :from-assistant="fromAssistant"
        :image-uploading="imageUploading"
        :can-undo="canUndo"
        :can-redo="canRedo"
        :editor="editor"
        @close="closeEditor()"
        @delete="deleteCurrentNote"
        @return-assistant="backToAssistant"
        @ask-ai="askAiOnNote"
        @toggle-favorite="toggleFavorite"
        @export="exportNote"
        @toggle-outline="showOutline = !showOutline"
        @manual-save="manualSave"
      />
    </template>

    <div v-if="loading" class="note-editor-message" role="status">正在打开笔记…</div>
    <div v-else-if="loadError" class="note-editor-message" role="alert">
      <p>{{ loadError }}</p>
      <button class="note-soft-button" type="button" @click="initialize">重新加载</button>
    </div>

    <div v-else class="note-yuque-layout" :inert="deleting">
      <!-- 左侧文档目录栏（桌面端展示，参照语雀知识库结构） -->
      <NoteEditorSidebar
        v-if="!compact"
        v-model:notebook-id="catalog.notebook"
        v-model:keyword="catalog.keyword"
        v-model:page="catalog.page"
        :notebooks="notebooks"
        :notes="catalog.notes"
        :total="catalog.total"
        :pages="catalog.pages"
        :loading="catalog.loading"
        :error="catalog.error"
        :active-note-id="noteId"
        :word-count="wordCount"
        @retry="catalog.reload"
        @create-note="createSiblingNote"
        @select-note="switchToNote"
      />

      <!-- 中央专注编辑画布 -->
      <div class="note-yuque-canvas">
        <div
          class="note-editor-document"
          :data-ai-source-title="form.title || '学习笔记'"
          :data-ai-source-id="noteId ?? undefined"
          data-ai-source-type="note"
        >
          <div class="note-editor-meta">
            <label class="note-notebook-picker">
              <MobileIcon name="book" :size="16" />
              <span class="note-archive-label">归档到</span>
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
      <NoteEditorOutline
        v-if="!compact"
        v-model:show-outline="showOutline"
        :outline="outline"
        @jump-heading="jumpHeading"
      />
    </div>

    <template #footer>
      <div v-if="imageError" class="note-save-error" role="alert">
        <span>{{ imageError }}</span>
        <button type="button" :disabled="imageUploading > 0" @click="retryImages">重试插入</button>
        <button type="button" :disabled="imageUploading > 0" @click="dismissImageError">放弃失败的图片</button>
      </div>
      <div v-if="saveError" class="note-save-error" role="alert" :inert="deleting">
        <span>{{ saveError }}</span>
        <button type="button" @click="save">重试保存</button>
        <button v-if="conflict" type="button" @click="saveCopy">另存一份</button>
      </div>
      <NoteEditorFormatBar
        v-if="!loading && !loadError && !deleting"
        :editor="editor"
        :editor-revision="editorRevision"
        :heading-level="headingLevel"
        :image-uploading="imageUploading"
        @pick-images="({ files, position }) => void insertImages(files, position)"
      />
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
import NoteEditorHeader, { type NoteAiAction } from '@/components/notes/NoteEditorHeader.vue'
import NoteEditorSidebar from '@/components/notes/NoteEditorSidebar.vue'
import NoteEditorOutline from '@/components/notes/NoteEditorOutline.vue'
import NoteEditorFormatBar from '@/components/notes/NoteEditorFormatBar.vue'
import { NoteDiagram, NoteFormula } from '@/components/notes/noteRichExtensions'
import {
  NoteImage,
  addImagePlaceholder,
  removeImagePlaceholder,
  imagePlaceholderPosition
} from '@/components/notes/noteImageExtension'
import { prepareNoteImage, downloadNoteDocument } from '@/utils/noteImageFiles'
import {
  deleteNoteApi,
  getNoteApi,
  getNotebooksApi,
  uploadNoteImageApi,
  isNoteImageUrl,
  type NoteContext,
  type NoteNotebook,
  type PersonalNote
} from '@/api/modules/note'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'
import { useSourceNavigation } from '@/composables/useSourceNavigation'
import { confirmDanger } from '@/utils/confirm'
import { legacyAssistantNote } from '@/utils/assistantNote'
import { readableFormula } from '@/utils/noteTitle'
import { useNoteCatalog } from '@/composables/useNoteCatalog'
import { notifyLocalNoteDraftsChanged } from '@/composables/usePwa'
import { useUserStore } from '@/stores/user'
import { emptyNoteDocument, noteSourceRoute, readNoteDocument } from '@/utils/noteDocument'
import {
  currentDraftPrefix,
  fieldsFingerprint,
  matchesSavedFields,
  parseNoteDraft,
  saveNoteDraft,
  type NoteDraft
} from '@/utils/notePersistence'
import { readStorage } from '@/utils/storage'
import { getErrorMessage } from '@/utils/errorMessage'
import { safeRandomUuid } from '@/utils/uuid'
import './note-editor.css'

const emit = defineEmits<{
  'ask-assistant': [payload: { prompt: string; fullscreen?: boolean }]
}>()

const router = useRouter()
const route = useRoute()
const { returnToAssistant } = useSourceNavigation()
const userStore = useUserStore()
const { visible, request, activeDraft, openNote, createNote, notifySaved } = useNoteWorkspace()
const headerRef = ref<InstanceType<typeof NoteEditorHeader> | null>(null)
const collapsed = ref(false)
const compact = ref(window.innerWidth < 1100)
const loading = ref(false)
const loadError = ref('')
const saveError = ref('')
const notebookError = ref('')
const saving = ref(false)
const deleting = ref(false)
const conflict = ref(false)
const restored = ref(false)
const notebooks = ref<NoteNotebook[]>([])
const catalogInitialized = ref(false)
const catalog = reactive(useNoteCatalog(computed(() =>
  catalogInitialized.value && visible.value && !compact.value && Boolean(request.value && userStore.token)
)))
const noteId = ref<number | null>(null)
const fromAssistant = computed(() =>
  route.path === '/notes' && route.query.from === 'assistant' && noteId.value !== null &&
  route.query.noteId === String(noteId.value)
)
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
const documentRevision = ref(0)
const imageUploading = ref(0)
const imageError = ref('')
const exporting = ref(false)
let failedImages: File[] = []
let imageUploadController: AbortController | null = null
let version = 0
// 记录服务端已确认的归档。保存期间用户可能继续修改表单，不能用实时选择推断旧归档。
let savedNotebookId: number | null | undefined
let clientKey = ''
let activeKey = 0
let draftKey = ''
let draftSnapshot: string | null = null
let draftCounted = false
const savedFingerprint = ref('')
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
    NoteFormula,
    NoteDiagram,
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
    documentRevision.value++
    editorRevision.value++
    changed()
  },
  onSelectionUpdate() {
    editorRevision.value++
  }
})
const fingerprint = computed(() => fieldsFingerprint(form))
const dirty = computed(() => fingerprint.value !== savedFingerprint.value)
const meaningful = () =>
  Boolean(form.title.trim() || form.contentText.trim() || form.contentJson.includes('"type":"image"'))
const saveable = () => noteId.value !== null || meaningful()
const sourceRoute = computed(() => noteSourceRoute(source.value))
const saveStatus = computed(() => {
  if (deleting.value) return '正在删除…'
  if (loading.value) return '打开中'
  if (imageUploading.value > 0) return '正在插入图片…'
  if (imageError.value) return '有图片未插入'
  if (saving.value) return '保存中…'
  if (saveError.value) return localDraftStored ? '已暂存本机' : '尚未保存'
  if (restored.value && dirty.value) return '已恢复草稿'
  if (dirty.value && saveable()) return '待保存'
  return noteId.value ? '已保存' : '随手记'
})
const headingLevel = computed(() => {
  void editorRevision.value
  return editor.value?.isActive('heading') ? String(editor.value.getAttributes('heading').level) : '0'
})
const canUndo = computed(() => {
  void editorRevision.value
  return Boolean(editor.value?.can().undo())
})
const canRedo = computed(() => {
  void editorRevision.value
  return Boolean(editor.value?.can().redo())
})
const outline = computed(() => {
  void documentRevision.value
  const headings: { pos: number; level: number; text: string }[] = []
  editor.value?.state.doc.descendants((node, pos) => {
    if (node.type.name === 'heading') {
      const text = node.textBetween(0, node.content.size, '', child =>
        child.type.name === 'formula' ? readableFormula(child.attrs.tex) : '')
      headings.push({ pos: pos + 1, level: Number(node.attrs.level), text })
    }
  })
  return headings
})

const wordCount = computed(() => form.contentText.replace(/\s+/g, '').length)

const selectedExcerpt = computed(() => {
  void editorRevision.value
  const ed = editor.value
  if (!ed) return ''
  const { from, to } = ed.state.selection
  if (from === to) return ''
  return ed.state.doc.textBetween(from, to, '\n').trim().slice(0, 1200)
})

function askAiOnNote(action: NoteAiAction) {
  const title = form.title.trim() || '当前笔记'
  const excerpt = selectedExcerpt.value || form.contentText.trim().slice(0, 1800)
  if (!excerpt) {
    ElMessage.info('请先在笔记中写下一些内容，或选中需要提问的段落')
    return
  }
  const instructions: Record<NoteAiAction, string> = {
    explain: `请结合我的笔记《${title}》中的以下内容，用通俗易懂的方式解析核心概念并举例说明：\n\n「${excerpt}」`,
    polish: `请帮我润色并重新整理笔记《${title}》的结构，提炼清晰的小标题与要点：\n\n「${excerpt}」`,
    quiz: `请根据我的笔记《${title}》的以下内容，出 3 道检验理解程度的练习题（附答案与简析）：\n\n「${excerpt}」`,
    continue: `请基于我的笔记《${title}》已有内容，帮我补充容易遗漏的关键知识点或延伸结论：\n\n「${excerpt}」`
  }
  emit('ask-assistant', { prompt: instructions[action], fullscreen: false })
}

// 占位符和待重试的文件只存在于当前编辑器，保存正文无法恢复它们。
function imagesReady() {
  if (deleting.value) return false
  if (imageUploading.value > 0) {
    ElMessage.info('图片正在上传，请稍候再试')
    return false
  }
  if (imageError.value) {
    ElMessage.warning('有图片未插入，请先重试或放弃失败的图片')
    return false
  }
  return true
}

async function switchToNote(id: number) {
  if (id === noteId.value || !imagesReady()) return
  if (!(await save())) return
  openNote(id)
}

async function createSiblingNote() {
  if (!imagesReady() || !(await save())) return
  const book = catalog.notebook ?? form.notebookId
  createNote({ sourceType: 'GENERAL' }, book || undefined)
}

function ownsDraftSnapshot() {
  return !draftKey || readStorage(draftKey) === draftSnapshot
}
function trackDraft(storageKey: string) {
  draftKey = storageKey
  draftSnapshot = draftKey ? readStorage(draftKey) : null
  draftCounted = false
  // 保存期间也可能开始上传，切换请求真正生效前需再次检查，包括阅读器等外部入口。
  activeDraft.value = { storageKey, save, canReplace: imagesReady, noteId: () => noteId.value, remove: deleteCurrentNote }
}
function removeDraft() {
  try {
    if (draftKey && draftSnapshot !== null && ownsDraftSnapshot()) {
      localStorage.removeItem(draftKey)
      draftSnapshot = null
      draftCounted = false
      notifyLocalNoteDraftsChanged()
    }
  } catch {
    /* A saved server copy remains available. */
  }
}
function persistDraft() {
  if (loading.value || loadError.value) return
  if (!saving.value && (!saveable() || !dirty.value)) {
    removeDraft()
    return
  }
  if (!draftKey || !ownsDraftSnapshot()) {
    localDraftStored = false
    return
  }
  try {
    const raw = JSON.stringify({ ...form, id: noteId.value, version, clientKey, source: source.value })
    if (raw !== draftSnapshot) localStorage.setItem(draftKey, raw)
    draftSnapshot = raw
    localDraftStored = true
    // PWA 状态栏只需知道草稿数量变化，不必每次输入都扫描、解析全部本机草稿。
    if (!draftCounted) {
      draftCounted = true
      notifyLocalNoteDraftsChanged()
    }
  } catch {
    localDraftStored = false
  }
}
function changed() {
  if (loading.value || deleting.value || !visible.value) return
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
  const key = activeKey
  try {
    const result = await getNotebooksApi()
    if (key !== activeKey) return
    notebooks.value = result.data.data
    notebookError.value = ''
  } catch (error) {
    if (key === activeKey) notebookError.value = getErrorMessage(error, '笔记本暂未加载')
  }
}
function applyNote(note: PersonalNote) {
  noteId.value = note.id
  savedNotebookId = note.notebookId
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
    favorite: note.favorite,
    ...legacyAssistantNote(note)
  })
}
async function initialize() {
  const current = request.value
  if (!current) return
  collapsed.value = false
  headerRef.value?.closeAiMenu()
  imageUploadController?.abort()
  imageUploading.value = 0
  imageError.value = ''
  failedImages = []
  if (timer) clearTimeout(timer)
  const key = ++activeKey
  localDraftStored = false
  loading.value = true
  saving.value = false
  loadError.value = saveError.value = ''
  conflict.value = restored.value = false
  showOutline.value = !compact.value
  noteId.value = null
  savedNotebookId = undefined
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
    const prefix = currentDraftPrefix()
    const target = current.id
      ? `note-${current.id}`
      : `new-${source.value.sourceType}-${source.value.sourceId || 0}-${source.value.practiceSessionId || 0}-${source.value.pageNumber || 0}-${current.notebookId || 0}`
    trackDraft(prefix ? prefix + target : '')
    void loadNotebooks()
    let draft: NoteDraft | null = null
    try {
      if (draftSnapshot) {
        const parsed = parseNoteDraft(draftSnapshot)
        readNoteDocument(parsed.contentJson)
        draft = parsed
        draftCounted = true
        localDraftStored = true
      }
    } catch {
      ElMessage.warning('本机草稿无法读取，将尝试打开服务器版本')
    }
    let serverNote: PersonalNote | null = null
    // 另存副本尚未成功时，草稿仍位于原笔记入口，不能把它按原笔记更新。
    const existingId = draft ? draft.id : current.id
    if (existingId) {
      try {
        const result = await getNoteApi(existingId)
        if (key !== activeKey) return
        serverNote = result.data.data
        applyNote(serverNote)
      } catch (error) {
        if (key !== activeKey) return
        if (!draft) throw error
        saveError.value = '暂时无法同步，已打开本机草稿'
      }
    }
    savedFingerprint.value = saveError.value ? '' : fingerprint.value
    if (draft) {
      const sameNote = serverNote && serverNote.id === draft.id && serverNote.clientKey === draft.clientKey
      if (serverNote && sameNote && matchesSavedFields(serverNote, draft)) {
        removeDraft()
        if (!current.id) {
          noteId.value = null
          savedNotebookId = undefined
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
          savedFingerprint.value = fingerprint.value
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
        if (serverNote && (!sameNote || draft.version !== serverNote.version)) {
          conflict.value = true
          saveError.value = '笔记已在其他窗口更新，本机草稿已保留，可另存一份'
        }
      }
    }
    if (!catalogInitialized.value) {
      catalog.notebook = form.notebookId
      catalogInitialized.value = true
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
    documentRevision.value++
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
    while (key === activeKey && saveable() && dirty.value) {
      const submitted = { ...form, title: form.title.trim() }
      if (submitted.contentJson.length > 200000 || submitted.contentText.length > 100000)
        throw new Error('这篇笔记较长，请导出后拆成两篇保存')
      const result = await saveNoteDraft(
        { ...submitted, id: noteId.value, version, clientKey, source: source.value },
        () => key === activeKey && ownsDraftSnapshot()
      )
      if (key !== activeKey) return false
      noteId.value = result.id
      version = result.version
      if (!submitted.title && !form.title.trim() && result.title) {
        form.title = result.title
      }
      savedFingerprint.value = fieldsFingerprint(result)
      conflict.value = false
      restored.value = false
      editorRevision.value++
      if (!dirty.value) {
        removeDraft()
        // 新笔记和副本确认成功后，后续编辑从新笔记本身恢复。
        const prefix = currentDraftPrefix()
        const savedKey = prefix && `${prefix}note-${result.id}`
        if (savedKey && draftKey !== savedKey && !readStorage(savedKey)) trackDraft(savedKey)
      } else persistDraft()
      notifySaved()
      catalog.saved(result, savedNotebookId)
      savedNotebookId = result.notebookId
    }
    return key === activeKey
  } catch (error) {
    if (key === activeKey) {
      // 请求超时后服务端可能已经写入，即使用户撤销到旧内容也必须再次确认。
      savedFingerprint.value = ''
      editorRevision.value++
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
  if (deleting.value) return Promise.resolve(false)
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
  if (await save() && imagesReady()) ElMessage.success('笔记已保存')
}
function collapseEditor() {
  if (!imagesReady()) return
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
  if (!imagesReady()) return
  const closingKey = activeKey
  persistDraft()
  if (!(await save())) {
    if (closingKey === activeKey) resumeEditor()
    return
  }
  if (closingKey !== activeKey || !imagesReady()) return
  collapsed.value = false
  visible.value = false
  request.value = null
  done?.()
}
async function backToAssistant() {
  if (!fromAssistant.value) return
  const token = userStore.token
  await closeEditor()
  if (!request.value && token === userStore.token) await returnToAssistant()
}

// 编辑器挂载在布局层，浏览器后退可能只改变 query，不能仅靠卸载或 path 变化处理。
const removeGuard = router.beforeEach?.(async (to, from) => {
  if (deleting.value && userStore.token) return false
  if (from.path !== '/notes' || from.query.from !== 'assistant' || to.query.assistant !== 'workspace' || !request.value) return
  await closeEditor()
  return !request.value
})

async function deleteCurrentNote() {
  if ((!visible.value && !collapsed.value) || loading.value || loadError.value || !saveable() || !imagesReady()) return
  if (saving.value) {
    ElMessage.info('笔记正在保存，请稍后再删除')
    return
  }
  const key = activeKey
  const id = noteId.value
  if (!id && saveError.value) {
    ElMessage.warning('上次创建结果尚未确认，请先重试保存，再删除笔记')
    return
  }
  const title = form.title.trim() || '未命名笔记'
  const message = id
    ? '确定删除“' + title + '”吗？笔记和当前编辑中的内容都将被删除，无法恢复。'
    : '确定丢弃“' + title + '”的本机草稿吗？此操作无法恢复。'
  deleting.value = true
  if (timer) clearTimeout(timer)
  try {
    const confirmed = await confirmDanger(message, id ? { title: '删除笔记' } : { title: '丢弃草稿', confirmText: '确认丢弃' })
    if (!confirmed || key !== activeKey) return
    if (!ownsDraftSnapshot() || conflict.value) {
      ElMessage.warning('笔记或草稿已在其他窗口更新，请先核对最新内容')
      return
    }
    if (id) await deleteNoteApi(id)
    if (key !== activeKey) return
    removeDraft()
    activeDraft.value = null
    activeKey++
    collapsed.value = visible.value = false
    request.value = null
    if (id) notifySaved()
    ElMessage.success(id ? '笔记已删除' : '草稿已丢弃')
    if (id && route.path === '/notes' && route.query.noteId === String(id)) {
      void router.replace({ path: route.path, query: { ...route.query, noteId: undefined }, hash: route.hash })
    }
  } catch (error) {
    if (key === activeKey) ElMessage.error(getErrorMessage(error, '删除笔记失败，请重试'))
  } finally {
    deleting.value = false
    if (key === activeKey && dirty.value && !saveError.value) {
      if (collapsed.value) void save()
      else changed()
    }
  }
}
async function saveCopy() {
  if (saving.value || deleting.value) return
  noteId.value = null
  savedNotebookId = undefined
  version = 0
  clientKey = safeRandomUuid()
  if (!ownsDraftSnapshot()) {
    const prefix = currentDraftPrefix()
    trackDraft(prefix ? `${prefix}copy-${clientKey}` : '')
  }
  form.title = (form.title || '笔记') + '（副本）'
  savedFingerprint.value = ''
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
function retryImages() {
  const files = failedImages
  dismissImageError()
  void insertImages(files)
}
function dismissImageError() {
  imageError.value = ''
  failedImages = []
}
async function insertImages(files: File[], position?: number) {
  const currentEditor = editor.value
  if (!currentEditor || loading.value || !visible.value || !files.length) return
  if (!imagesReady()) return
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
        if (controller.signal.aborted || key !== activeKey || token !== userStore.token) return
        const response = await uploadNoteImageApi(imageFile, controller.signal)
        if (controller.signal.aborted || key !== activeKey || token !== userStore.token) return
        const data = response.data.data
        if (!isNoteImageUrl(data.url)) throw new Error('图片地址无效')
        const target = imagePlaceholderPosition(currentEditor, placeholders[index])
        if (target === undefined) throw new Error('图片插入位置已改变，请重新选择位置后重试')
        const inserted = currentEditor.commands.insertContentAt(
          target,
          { type: 'image', attrs: { src: data.url, width: data.width, height: data.height, alt: '' } },
          { updateSelection: false }
        )
        if (!inserted) throw new Error('图片未能插入，请重试')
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
  if (imageUploading.value || imageError.value) {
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
  [() => userStore.token, () => userStore.profile?.id],
  () => {
    imageUploadController?.abort()
    activeKey++
    if (timer) clearTimeout(timer)
    collapsed.value = visible.value = false
    request.value = activeDraft.value = null
    catalogInitialized.value = false
    catalog.keyword = ''
    catalog.notebook = null
    notebooks.value = []
    draftKey = ''
    draftSnapshot = null
  },
  { flush: 'sync' }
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
})
onBeforeUnmount(() => {
  removeGuard?.()
  imageUploadController?.abort()
  if (visible.value || collapsed.value) persistDraft()
  if (activeDraft.value?.save === save) activeDraft.value = null
  activeKey++
  if (timer) clearTimeout(timer)
  media?.removeEventListener('change', syncLayout)
  window.removeEventListener('beforeunload', beforeUnload)
  window.removeEventListener('online', handleOnlineReconnect)
})
</script>
