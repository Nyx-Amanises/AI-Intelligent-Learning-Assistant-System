<template>
  <section class="learning-page notes-workspace" aria-labelledby="notes-title">
    <h1 id="notes-title" class="visually-hidden">我的笔记</h1>

    <div class="yuque-shell">
      <!-- 左侧语雀风导航与知识库栏 -->
      <aside class="yuque-sidebar" aria-label="笔记与知识库导航">
        <div class="yuque-sidebar__search-row">
          <PageBackButton />
          <div class="yuque-search-box">
            <AppIcon name="search" :size="15" />
            <input
              ref="searchInput"
              v-model="keywordInput"
              type="text"
              maxlength="100"
              placeholder="搜索文档"
              aria-label="搜索文档标题或正文"
              @input="scheduleSearch"
              @keydown.enter.prevent="applySearch"
            />
            <button
              v-if="keywordInput"
              type="button"
              class="yuque-search-box__clear"
              aria-label="清空搜索"
              @click="clearSearch"
            >
              <AppIcon name="close" :size="13" />
            </button>
          </div>
          <button
            type="button"
            class="yuque-plus-btn"
            aria-label="新建文档"
            title="新建文档"
            :disabled="creatingNote"
            @click="startNote"
          >
            <AppIcon name="plus" :size="16" />
          </button>
        </div>

        <nav class="yuque-nav" aria-label="视图切换">
          <button
            type="button"
            class="yuque-nav__item"
            :class="{ 'is-active': isStartView }"
            @click="selectNav('all')"
          >
            <AppIcon name="clock" :size="16" />
            <span>开始</span>
          </button>
          <button
            type="button"
            class="yuque-nav__item"
            :class="{ 'is-active': !selectedNotebook && sourceGroup === 'READING' && !favoriteOnly }"
            @click="selectNav('reading')"
          >
            <AppIcon name="book-open" :size="16" />
            <span>阅读摘录</span>
          </button>
          <button
            type="button"
            class="yuque-nav__item"
            :class="{ 'is-active': !selectedNotebook && sourceGroup === 'QUESTION' && !favoriteOnly }"
            @click="selectNav('question')"
          >
            <AppIcon name="edit" :size="16" />
            <span>做题小记</span>
          </button>
          <button
            type="button"
            class="yuque-nav__item"
            :class="{ 'is-active': !selectedNotebook && favoriteOnly }"
            @click="selectNav('favorite')"
          >
            <AppIcon name="pin" :size="16" />
            <span>置顶收藏</span>
          </button>
        </nav>

        <div class="yuque-kb-section">
          <div class="yuque-kb-section__head">
            <span>知识库</span>
            <button
              type="button"
              class="yuque-kb-section__add"
              aria-label="新建知识库"
              title="新建知识库"
              @click="openNotebookDialog()"
            >
              <AppIcon name="plus" :size="14" />
            </button>
          </div>

          <div v-if="notebooksLoading && !notebooks.length" class="yuque-kb-empty">正在加载…</div>
          <div v-else-if="!notebooks.length" class="yuque-kb-empty">
            暂无知识库，点击右上角 <strong>+</strong> 创建
          </div>
          <ul v-else class="yuque-kb-list" aria-label="我的知识库">
            <li
              v-for="book in sortedNotebooks"
              :key="book.id"
              class="yuque-kb-item"
              :class="{ 'is-active': selectedNotebook?.id === book.id }"
            >
              <button type="button" class="yuque-kb-item__btn" @click="enterNotebook(book)">
                <span class="yuque-kb-item__icon" :style="notebookColorStyle(book.color)" aria-hidden="true">
                  <AppIcon name="book-open" :size="14" />
                </span>
                <span class="yuque-kb-item__name" :title="book.name">{{ book.name }}</span>
                <span class="yuque-kb-item__count">{{ book.noteCount }}</span>
              </button>
              <el-dropdown trigger="click" @command="handleNotebookCommand($event, book)">
                <button
                  type="button"
                  class="yuque-kb-item__more"
                  :aria-label="`${book.name}的操作`"
                  :disabled="notebookBusyIds.has(book.id)"
                  @click.stop
                >
                  <AppIcon name="more-horizontal" :size="14" />
                </button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item command="rename">重命名</el-dropdown-item>
                    <el-dropdown-item command="delete" divided class="menu-item--danger">删除知识库</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </li>
          </ul>
        </div>
      </aside>

      <!-- 右侧语雀风主内容区 -->
      <div class="yuque-main">
        <!-- 顶部：开始快捷入口卡片 OR 选中的知识库标题 -->
        <header v-if="selectedNotebook" class="yuque-kb-header">
          <div class="yuque-kb-header__left">
            <span class="yuque-kb-header__badge" :style="notebookColorStyle(selectedNotebook.color)" aria-hidden="true">
              <AppIcon name="book-open" :size="20" />
            </span>
            <div>
              <h2>{{ selectedNotebook.name }}</h2>
              <p>{{ selectedNotebook.noteCount }} 篇文档 · 最近更新 {{ formatRelativeDay(selectedNotebook.updatedAt) }}</p>
            </div>
          </div>
          <div class="yuque-kb-header__actions">
            <el-button type="primary" size="small" :loading="creatingNote" @click="startNote">
              <AppIcon name="plus" :size="15" />新建文档
            </el-button>
            <el-dropdown trigger="click" @command="handleNotebookCommand($event, selectedNotebook!)">
              <IconMenuButton :label="`${selectedNotebook.name}的操作`" :loading="notebookBusyIds.has(selectedNotebook.id)" />
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="rename">重命名</el-dropdown-item>
                  <el-dropdown-item command="delete" divided class="menu-item--danger">删除知识库</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>
        </header>

        <section v-else class="yuque-start-section" aria-label="快捷开始">
          <h2 class="yuque-section-title">开始</h2>
          <div class="yuque-action-cards">
            <button type="button" class="yuque-action-card" :disabled="creatingNote" @click="startNote">
              <span class="yuque-action-card__icon yuque-action-card__icon--blue">
                <AppIcon name="summary" :size="18" />
              </span>
              <span class="yuque-action-card__body">
                <strong>新建文档</strong>
                <small>记录课堂重点与思路</small>
              </span>
            </button>

            <button type="button" class="yuque-action-card" @click="openNotebookDialog()">
              <span class="yuque-action-card__icon yuque-action-card__icon--mint">
                <AppIcon name="folder" :size="18" />
              </span>
              <span class="yuque-action-card__body">
                <strong>新建知识库</strong>
                <small>按课程专题归档文档</small>
              </span>
            </button>

            <RouterLink :to="{ path: '/materials', query: { view: 'library' } }" class="yuque-action-card">
              <span class="yuque-action-card__icon yuque-action-card__icon--amber">
                <AppIcon name="book-open" :size="18" />
              </span>
              <span class="yuque-action-card__body">
                <strong>从阅读摘录</strong>
                <small>在我的资料边读边记</small>
              </span>
            </RouterLink>

            <RouterLink to="/summary" class="yuque-action-card">
              <span class="yuque-action-card__icon yuque-action-card__icon--teal">
                <AppIcon name="summary" :size="18" />
              </span>
              <span class="yuque-action-card__body">
                <strong>学习总结</strong>
                <small>查看 AI 提炼的提纲</small>
              </span>
            </RouterLink>
          </div>
        </section>

        <p v-if="actionError" class="notes-action-error" role="alert">
          <span>{{ actionError }}</span>
          <button type="button" class="notes-close-btn" aria-label="关闭提示" @click="actionError = ''">
            <AppIcon name="close" :size="15" />
          </button>
        </p>

        <!-- 文档列表区 -->
        <section class="yuque-docs-section" aria-label="文档列表" :aria-busy="notesLoading">
          <div class="yuque-docs-header">
            <h2 class="yuque-section-title">{{ selectedNotebook ? '库内文档' : '文档' }}</h2>
            <div class="yuque-docs-toolbar">
              <div class="yuque-filter-pills" role="group" aria-label="筛选文档">
                <button
                  type="button"
                  :class="{ 'is-active': !sourceGroup && !favoriteOnly }"
                  @click="resetSubFilters"
                >
                  全部
                </button>
                <button
                  type="button"
                  :class="{ 'is-active': sourceGroup === 'READING' }"
                  @click="changeSourceGroup('READING')"
                >
                  阅读摘录
                </button>
                <button
                  type="button"
                  :class="{ 'is-active': sourceGroup === 'QUESTION' }"
                  @click="changeSourceGroup('QUESTION')"
                >
                  做题小记
                </button>
                <button type="button" :class="{ 'is-active': favoriteOnly }" @click="toggleFavoriteFilter">
                  已置顶
                </button>
              </div>
              <button
                type="button"
                class="yuque-refresh-btn"
                aria-label="刷新文档列表"
                title="刷新"
                :disabled="notesLoading"
                @click="refreshAll"
              >
                <AppIcon name="refresh" :size="16" :class="{ 'is-loading': notesLoading }" />
              </button>
            </div>
          </div>

          <div v-if="notesLoading" class="yuque-doc-list" role="status" aria-label="正在加载文档">
            <div v-for="i in 6" :key="i" class="yuque-doc-row yuque-doc-row--skeleton" aria-hidden="true">
              <span class="skeleton yuque-doc-sk-title" />
              <span class="skeleton yuque-doc-sk-meta" />
              <span class="skeleton yuque-doc-sk-time" />
            </div>
          </div>

          <EmptyState
            v-else-if="notesError"
            class="notes-empty"
            variant="error"
            title="文档列表暂时无法加载"
            :description="notesError"
          >
            <el-button @click="loadNotes">重试</el-button>
          </EmptyState>

          <EmptyState
            v-else-if="!notes.length"
            class="notes-empty"
            icon="summary"
            :title="hasNoteFilters ? '没有找到匹配的文档' : selectedNotebook ? '这个知识库还没有文档' : '还没有学习文档'"
            :description="hasNoteFilters ? '换个关键词，或者清除筛选条件再试试。' : '点击上方「新建文档」，记下今天的重点与思考。'"
          >
            <el-button v-if="hasNoteFilters" @click="resetNoteFilters">清除筛选</el-button>
            <el-button v-else type="primary" @click="startNote">新建文档</el-button>
          </EmptyState>

          <ul v-else class="yuque-doc-list">
            <li v-for="note in orderedNotes" :key="note.id" class="yuque-doc-row">
              <button
                type="button"
                class="yuque-doc-row__main"
                :disabled="openingNoteId !== null"
                :aria-label="`打开文档：${noteTitle(note)}`"
                @click="openExistingNote(note.id)"
              >
                <span class="yuque-doc-row__icon" aria-hidden="true">
                  <AppIcon name="summary" :size="16" />
                </span>
                <span v-if="note.favorite" class="yuque-doc-row__pin" title="已置顶" aria-hidden="true">
                  <AppIcon name="pin" :size="13" />
                </span>
                <span class="yuque-doc-row__title" :title="noteTitle(note)">{{ noteTitle(note) }}</span>
              </button>

              <span class="yuque-doc-row__kb" :title="notebookDisplayName(note)">
                {{ notebookDisplayName(note) }}
              </span>

              <time
                class="yuque-doc-row__time"
                :datetime="note.updatedAt"
                :title="formatDateTime(note.updatedAt)"
              >
                {{ formatDocTime(note.updatedAt) }}
              </time>

              <el-dropdown trigger="click" @command="handleNoteCommand($event, note)">
                <button
                  type="button"
                  class="yuque-doc-row__more"
                  :aria-label="`${noteTitle(note)}的操作`"
                  :disabled="noteBusyIds.has(note.id)"
                  @click.stop
                >
                  <AppIcon name="more-horizontal" :size="16" />
                </button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item command="open">打开文档</el-dropdown-item>
                    <el-dropdown-item command="favorite">{{ note.favorite ? '取消置顶' : '置顶' }}</el-dropdown-item>
                    <el-dropdown-item command="delete" divided class="menu-item--danger">删除文档</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </li>
          </ul>

          <div v-if="!notesLoading && !notesError && total > PAGE_SIZE" class="notes-pagination">
            <el-pagination
              :current-page="currentPage"
              :page-size="PAGE_SIZE"
              :total="total"
              :pager-count="5"
              layout="prev, pager, next"
              @current-change="changePage"
            />
          </div>
        </section>
      </div>
    </div>

    <el-dialog
      v-model="notebookDialogVisible"
      :title="editingNotebook ? '重命名知识库' : '新建知识库'"
      width="min(440px, calc(100vw - 32px))"
      class="notebook-dialog"
      :close-on-click-modal="!savingNotebook"
      :close-on-press-escape="!savingNotebook"
      :show-close="!savingNotebook"
      destroy-on-close
      @closed="notebookFormError = ''"
    >
      <el-form label-position="top" @submit.prevent="saveNotebook">
        <el-form-item label="名称" required :error="notebookFormError">
          <el-input
            v-model="notebookForm.name"
            maxlength="60"
            show-word-limit
            placeholder="例如：高数复习"
            :disabled="savingNotebook"
            @keyup.enter="saveNotebook"
          />
        </el-form-item>
        <el-form-item label="主题色">
          <div class="notebook-colors" role="group" aria-label="知识库颜色">
            <button
              v-for="color in NOTEBOOK_COLORS"
              :key="color.value"
              type="button"
              :style="{ '--notebook-color': color.hex }"
              :aria-label="color.label"
              :aria-pressed="notebookForm.color === color.value"
              :disabled="savingNotebook"
              @click="notebookForm.color = color.value"
            >
              <span /><AppIcon v-if="notebookForm.color === color.value" name="check" :size="16" />
            </button>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="savingNotebook" @click="notebookDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingNotebook" @click="saveNotebook">保存</el-button>
      </template>
    </el-dialog>
  </section>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import PageBackButton from '@/components/layout/PageBackButton.vue'
import EmptyState from '@/components/EmptyState.vue'
import IconMenuButton from '@/components/IconMenuButton.vue'
import {
  createNotebookApi,
  deleteNotebookApi,
  deleteNoteApi,
  getNotebooksApi,
  getNoteCatalogApi,
  updateNotebookApi,
  updateNoteApi,
  type NoteNotebook,
  type NotePageQuery,
  type NoteCatalogItem
} from '@/api/modules/note'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'
import { noteDisplayTitle } from '@/utils/noteTitle'
import { confirmDanger } from '@/utils/confirm'
import { getErrorMessage } from '@/utils/errorMessage'
import { formatDateTime, formatRelativeDay } from '@/utils/format'

type SourceGroup = '' | 'READING' | 'QUESTION'
const PAGE_SIZE = 15
const NOTEBOOK_COLORS = [
  { value: 'blue', hex: '#4075D6', label: '雾蓝色' },
  { value: 'green', hex: '#228F7A', label: '松绿色' },
  { value: 'orange', hex: '#B96830', label: '暖橙色' },
  { value: 'purple', hex: '#7E65A3', label: '紫藤色' },
  { value: 'pink', hex: '#A5637A', label: '藕粉色' },
  { value: 'gray', hex: '#6B7280', label: '石灰色' }
]
const notebookColor = (value?: string | null) =>
  NOTEBOOK_COLORS.find((color) => color.value === value) || NOTEBOOK_COLORS[0]!

const route = useRoute()
const noteWorkspace = useNoteWorkspace()
const notes = ref<NoteCatalogItem[]>([])
const total = ref(0)
const currentPage = ref(1)
const notebooks = ref<NoteNotebook[]>([])
const selectedNotebook = ref<NoteNotebook | null>(null)
const notesLoading = ref(true)
const notebooksLoading = ref(true)
const notesError = ref('')
const actionError = ref('')
const keywordInput = ref('')
const searchKeyword = ref('')
const searchInput = ref<HTMLInputElement | null>(null)
const sourceGroup = ref<SourceGroup>('')
const favoriteOnly = ref(false)
const openingNoteId = ref<number | null>(null)
const creatingNote = ref(false)
const noteBusyIds = reactive(new Set<number>())
const notebookBusyIds = reactive(new Set<number>())
const notebookDialogVisible = ref(false)
const editingNotebook = ref<NoteNotebook | null>(null)
const savingNotebook = ref(false)
const notebookFormError = ref('')
const notebookForm = reactive({ name: '', color: NOTEBOOK_COLORS[0]!.value })
let notesRequest = 0
let notebooksRequest = 0
let active = true
let searchTimer: ReturnType<typeof setTimeout> | undefined

const isStartView = computed(() => !selectedNotebook.value && !sourceGroup.value && !favoriteOnly.value)
const hasNoteFilters = computed(() => Boolean(searchKeyword.value || sourceGroup.value || favoriteOnly.value))

const sortedNotebooks = computed(() =>
  notebooks.value.slice().sort((a, b) => b.updatedAt.localeCompare(a.updatedAt) || b.id - a.id)
)

const notebookNameMap = computed(() => new Map(notebooks.value.map((book) => [book.id, book.name])))

const orderedNotes = computed(() =>
  notes.value
    .slice()
    .sort((a, b) => Number(b.favorite) - Number(a.favorite) || b.updatedAt.localeCompare(a.updatedAt) || b.id - a.id)
)

const noteTitle = (note: NoteCatalogItem) => noteDisplayTitle(note.title) || '无标题文档'
const notebookColorStyle = (color?: string | null) => ({ '--notebook-color': notebookColor(color).hex })

const notebookDisplayName = (note: NoteCatalogItem) => {
  if (note.notebookId && notebookNameMap.value.has(note.notebookId)) {
    return notebookNameMap.value.get(note.notebookId)!
  }
  if (note.sourceTitle?.trim()) return note.sourceTitle.trim()
  return '随手记'
}

const formatDocTime = (value?: string) => {
  if (!value) return '—'
  const full = formatDateTime(value)
  // YYYY-MM-DD HH:mm -> MM-DD HH:mm 像语雀一样的简洁时间列
  return full.length >= 16 ? full.slice(5, 16) : full
}

async function loadNotes() {
  const request = ++notesRequest
  notesLoading.value = true
  notesError.value = ''
  const params: NotePageQuery = { pageNum: currentPage.value, pageSize: PAGE_SIZE }
  if (searchKeyword.value) params.keyword = searchKeyword.value
  if (selectedNotebook.value) params.notebookId = selectedNotebook.value.id
  if (sourceGroup.value) params.sourceGroup = sourceGroup.value
  if (favoriteOnly.value) params.favorite = true
  try {
    const response = await getNoteCatalogApi(params)
    if (!active || request !== notesRequest) return
    const result = response.data.data
    if (!result || !Array.isArray(result.records) || !Number.isFinite(result.total)) {
      throw new Error('未收到完整的文档列表，请重试')
    }
    total.value = result.total
    const lastPage = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
    if (currentPage.value > lastPage) {
      currentPage.value = lastPage
      await loadNotes()
      return
    }
    notes.value = result.records
  } catch (error) {
    if (active && request === notesRequest) notesError.value = getErrorMessage(error, '文档暂时无法加载')
  } finally {
    if (active && request === notesRequest) notesLoading.value = false
  }
}

async function loadNotebooks() {
  const request = ++notebooksRequest
  notebooksLoading.value = true
  try {
    const response = await getNotebooksApi()
    if (!active || request !== notebooksRequest) return
    if (!Array.isArray(response.data.data)) throw new Error('未收到完整的知识库列表')
    notebooks.value = response.data.data
    if (selectedNotebook.value) {
      const refreshed = notebooks.value.find((book) => book.id === selectedNotebook.value?.id)
      selectedNotebook.value = refreshed || null
    }
  } catch {
    // 知识库加载失败不阻断文档列表
  } finally {
    if (active && request === notebooksRequest) notebooksLoading.value = false
  }
}

async function refreshAll() {
  await Promise.allSettled([loadNotebooks(), loadNotes()])
}

function selectNav(kind: 'all' | 'reading' | 'question' | 'favorite') {
  selectedNotebook.value = null
  currentPage.value = 1
  if (kind === 'all') {
    sourceGroup.value = ''
    favoriteOnly.value = false
  } else if (kind === 'reading') {
    sourceGroup.value = 'READING'
    favoriteOnly.value = false
  } else if (kind === 'question') {
    sourceGroup.value = 'QUESTION'
    favoriteOnly.value = false
  } else {
    sourceGroup.value = ''
    favoriteOnly.value = true
  }
  void loadNotes()
}

function enterNotebook(book: NoteNotebook) {
  selectedNotebook.value = book
  sourceGroup.value = ''
  favoriteOnly.value = false
  currentPage.value = 1
  void loadNotes()
}

function resetSubFilters() {
  sourceGroup.value = ''
  favoriteOnly.value = false
  currentPage.value = 1
  void loadNotes()
}

function changeSourceGroup(group: SourceGroup) {
  sourceGroup.value = sourceGroup.value === group ? '' : group
  currentPage.value = 1
  void loadNotes()
}

function toggleFavoriteFilter() {
  favoriteOnly.value = !favoriteOnly.value
  currentPage.value = 1
  void loadNotes()
}

function resetNoteFilters() {
  clearTimeout(searchTimer)
  keywordInput.value = ''
  searchKeyword.value = ''
  sourceGroup.value = ''
  favoriteOnly.value = false
  currentPage.value = 1
  void loadNotes()
}

function scheduleSearch() {
  clearTimeout(searchTimer)
  searchTimer = setTimeout(applySearch, 280)
}

function applySearch() {
  clearTimeout(searchTimer)
  searchKeyword.value = keywordInput.value.trim()
  currentPage.value = 1
  void loadNotes()
}

function clearSearch() {
  clearTimeout(searchTimer)
  keywordInput.value = ''
  searchKeyword.value = ''
  currentPage.value = 1
  void loadNotes()
}

function changePage(page: number) {
  currentPage.value = page
  void loadNotes()
}

async function openExistingNote(id: number) {
  if (openingNoteId.value !== null) return
  openingNoteId.value = id
  actionError.value = ''
  try {
    await noteWorkspace.openNote(id)
  } catch (error) {
    actionError.value = getErrorMessage(error, '文档没有打开，请重试')
  } finally {
    openingNoteId.value = null
  }
}

async function startNote() {
  if (creatingNote.value) return
  creatingNote.value = true
  actionError.value = ''
  try {
    await noteWorkspace.createNote({ sourceType: 'GENERAL' }, selectedNotebook.value?.id)
  } catch (error) {
    actionError.value = getErrorMessage(error, '暂时无法新建文档')
  } finally {
    creatingNote.value = false
  }
}

async function handleNoteCommand(command: string, note: NoteCatalogItem) {
  if (command === 'open') return openExistingNote(note.id)
  if (noteBusyIds.has(note.id)) return
  // 已收起的编辑器仍持有自动保存任务和未提交内容，由编辑器统一确认并清理草稿。
  const editing = noteWorkspace.activeDraft.value
  if (command === 'delete' && editing?.noteId() === note.id) return editing.remove()
  if (command === 'delete' && !(await confirmDanger(`删除“${noteTitle(note)}”？`, { title: '删除文档' }))) return
  if (!['favorite', 'delete'].includes(command)) return
  noteBusyIds.add(note.id)
  actionError.value = ''
  try {
    if (command === 'favorite') await updateNoteApi(note.id, { favorite: !note.favorite, version: note.version })
    else await deleteNoteApi(note.id)
    await refreshAll()
  } catch (error) {
    actionError.value = getErrorMessage(
      error,
      command === 'favorite' ? '置顶状态没有保存，请重试' : '文档没有删除，请重试'
    )
    if (command === 'favorite') await loadNotes()
  } finally {
    noteBusyIds.delete(note.id)
  }
}

function openNotebookDialog(book?: NoteNotebook) {
  editingNotebook.value = book || null
  notebookForm.name = book?.name || ''
  notebookForm.color = notebookColor(book?.color).value
  notebookFormError.value = ''
  notebookDialogVisible.value = true
}

async function saveNotebook() {
  if (savingNotebook.value) return
  const name = notebookForm.name.trim()
  if (!name) {
    notebookFormError.value = '请输入知识库名称'
    return
  }
  if (name.length > 60) {
    notebookFormError.value = '知识库名称最多 60 个字符'
    return
  }
  savingNotebook.value = true
  notebookFormError.value = ''
  try {
    const payload = { name, color: notebookForm.color }
    if (editingNotebook.value) await updateNotebookApi(editingNotebook.value.id, payload)
    else await createNotebookApi(payload)
    notebookDialogVisible.value = false
    await refreshAll()
  } catch (error) {
    notebookFormError.value = getErrorMessage(error, '知识库没有保存，请重试')
  } finally {
    savingNotebook.value = false
  }
}

async function handleNotebookCommand(command: string, book: NoteNotebook) {
  if (notebookBusyIds.has(book.id)) return
  if (command === 'rename') {
    openNotebookDialog(book)
    return
  }
  if (
    command !== 'delete' ||
    !(await confirmDanger(`删除“${book.name}”后，其中的文档仍会保留在全部文档中。`, { title: '删除知识库' }))
  ) {
    return
  }
  notebookBusyIds.add(book.id)
  actionError.value = ''
  try {
    await deleteNotebookApi(book.id)
    if (selectedNotebook.value?.id === book.id) selectedNotebook.value = null
    await refreshAll()
  } catch (error) {
    actionError.value = getErrorMessage(error, '知识库没有删除，请重试')
  } finally {
    notebookBusyIds.delete(book.id)
  }
}

function openRouteNoteIfNeeded() {
  const raw = Array.isArray(route.query.noteId) ? route.query.noteId[0] : route.query.noteId
  const targetId = Number(raw)
  if (!Number.isSafeInteger(targetId) || targetId <= 0) return
  void openExistingNote(targetId)
}

// 全屏编辑期间合并保存通知，收起或关闭时再同步列表和各笔记本数量。
let listedVersion = noteWorkspace.refreshVersion.value
watch([noteWorkspace.visible, noteWorkspace.refreshVersion], ([editing, version]) => {
  if (editing || listedVersion === version) return
  listedVersion = version
  void refreshAll()
})
watch(() => route.query.noteId, openRouteNoteIfNeeded)
onMounted(() => {
  void refreshAll()
  openRouteNoteIfNeeded()
})
onBeforeUnmount(() => {
  active = false
  notesRequest++
  notebooksRequest++
  clearTimeout(searchTimer)
})
</script>

<style scoped>
.notes-workspace {
  max-width: none;
}

.yuque-shell {
  display: grid;
  grid-template-columns: 236px minmax(0, 1fr);
  min-height: calc(100dvh - 148px);
  border: 1px solid var(--line);
  border-radius: 16px;
  background: var(--panel);
  box-shadow: var(--shadow-sm);
  overflow: hidden;
}

/* 左侧栏（语雀极简浅灰底） */
.yuque-sidebar {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 16px 12px;
  border-right: 1px solid var(--line);
  background: var(--bg-secondary);
}

.yuque-sidebar__search-row {
  display: flex;
  align-items: center;
  gap: 6px;
}

.yuque-search-box {
  display: flex;
  flex: 1;
  align-items: center;
  gap: 6px;
  min-width: 0;
  height: 34px;
  padding: 0 9px;
  border: 1px solid var(--line);
  border-radius: 9px;
  background: var(--panel);
  color: var(--muted);
}

.yuque-search-box:focus-within {
  border-color: var(--line-strong);
}

.yuque-search-box input {
  flex: 1;
  min-width: 0;
  border: 0;
  outline: 0;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-size: 13px;
}

.yuque-search-box__clear {
  display: grid;
  place-items: center;
  width: 18px;
  height: 18px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
}

.yuque-plus-btn {
  display: grid;
  flex: none;
  place-items: center;
  width: 34px;
  height: 34px;
  padding: 0;
  border: 1px solid var(--line);
  border-radius: 9px;
  background: var(--panel);
  color: var(--text-secondary);
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.yuque-plus-btn:hover:not(:disabled) {
  background: var(--panel-hover);
  color: var(--text);
}

.yuque-nav {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.yuque-nav__item {
  display: flex;
  align-items: center;
  gap: 9px;
  width: 100%;
  height: 36px;
  padding: 0 10px;
  border: 0;
  border-radius: 9px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 13.5px;
  font-weight: 500;
  text-align: left;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.yuque-nav__item:hover {
  background: color-mix(in srgb, var(--text) 5%, transparent);
  color: var(--text);
}

.yuque-nav__item.is-active {
  background: var(--panel);
  color: var(--text);
  font-weight: 600;
  box-shadow: var(--shadow-sm);
}

.yuque-kb-section {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
  padding-top: 10px;
  border-top: 1px solid var(--line);
}

.yuque-kb-section__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 6px 6px 10px;
  color: var(--muted);
  font-size: 12px;
  font-weight: 500;
}

.yuque-kb-section__add {
  display: grid;
  place-items: center;
  width: 24px;
  height: 24px;
  padding: 0;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
}

.yuque-kb-section__add:hover {
  background: var(--panel);
  color: var(--text);
}

.yuque-kb-empty {
  padding: 12px 10px;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.6;
}

.yuque-kb-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  margin: 0;
  padding: 0;
  list-style: none;
  overflow-y: auto;
}

.yuque-kb-item {
  display: flex;
  align-items: center;
  gap: 2px;
  border-radius: 9px;
  transition: background-color var(--duration-fast) ease;
}

.yuque-kb-item:hover {
  background: color-mix(in srgb, var(--text) 5%, transparent);
}

.yuque-kb-item.is-active {
  background: var(--panel);
  box-shadow: var(--shadow-sm);
}

.yuque-kb-item__btn {
  display: flex;
  flex: 1;
  align-items: center;
  gap: 8px;
  min-width: 0;
  height: 36px;
  padding: 0 6px 0 8px;
  border: 0;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 13px;
  text-align: left;
  cursor: pointer;
}

.yuque-kb-item.is-active .yuque-kb-item__btn {
  color: var(--text);
  font-weight: 600;
}

.yuque-kb-item__icon {
  display: inline-grid;
  flex: none;
  place-items: center;
  width: 22px;
  height: 22px;
  border-radius: 6px;
  background: color-mix(in srgb, var(--notebook-color) 14%, var(--panel));
  color: var(--notebook-color);
}

.yuque-kb-item__name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.yuque-kb-item__count {
  flex: none;
  color: var(--muted);
  font-size: 11.5px;
  font-variant-numeric: tabular-nums;
}

.yuque-kb-item__more {
  display: grid;
  flex: none;
  place-items: center;
  width: 26px;
  height: 26px;
  margin-right: 4px;
  padding: 0;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--muted);
  opacity: 0;
  cursor: pointer;
}

.yuque-kb-item:hover .yuque-kb-item__more,
.yuque-kb-item.is-active .yuque-kb-item__more,
.yuque-kb-item__more:focus-visible {
  opacity: 1;
}

.yuque-kb-item__more:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

/* 右侧主区 */
.yuque-main {
  display: flex;
  flex-direction: column;
  gap: 24px;
  min-width: 0;
  padding: 24px 30px 32px;
  background: var(--panel);
}

.yuque-section-title {
  margin: 0 0 14px;
  color: var(--text);
  font-size: 16px;
  font-weight: 650;
}

.yuque-action-cards {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.yuque-action-card {
  display: flex;
  align-items: center;
  gap: 11px;
  min-width: 0;
  padding: 13px 14px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--panel);
  color: inherit;
  font: inherit;
  text-align: left;
  text-decoration: none;
  cursor: pointer;
  transition:
    border-color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease,
    transform var(--duration-fast) ease;
}

.yuque-action-card:hover:not(:disabled) {
  border-color: var(--line-strong);
  box-shadow: var(--shadow-sm);
  transform: translateY(-1px);
}

.yuque-action-card:disabled {
  opacity: 0.6;
  cursor: wait;
}

.yuque-action-card__icon {
  display: grid;
  flex: none;
  place-items: center;
  width: 36px;
  height: 36px;
  border-radius: 9px;
}

.yuque-action-card__icon--blue {
  background: color-mix(in srgb, #4075d6 12%, var(--panel));
  color: #4075d6;
}

.yuque-action-card__icon--mint {
  background: color-mix(in srgb, #228f7a 12%, var(--panel));
  color: #228f7a;
}

.yuque-action-card__icon--amber {
  background: color-mix(in srgb, #b88016 12%, var(--panel));
  color: #b88016;
}

.yuque-action-card__icon--teal {
  background: color-mix(in srgb, #238697 12%, var(--panel));
  color: #238697;
}

.yuque-action-card__body {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
  gap: 2px;
}

.yuque-action-card__body strong {
  color: var(--text);
  font-size: 13.5px;
  font-weight: 600;
  line-height: 1.35;
}

.yuque-action-card__body small {
  overflow: hidden;
  color: var(--muted);
  font-size: 11.5px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.yuque-kb-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding-bottom: 18px;
  border-bottom: 1px solid var(--line);
}

.yuque-kb-header__left {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}

.yuque-kb-header__badge {
  display: grid;
  flex: none;
  place-items: center;
  width: 42px;
  height: 42px;
  border-radius: 11px;
  background: color-mix(in srgb, var(--notebook-color) 14%, var(--panel));
  color: var(--notebook-color);
}

.yuque-kb-header h2 {
  margin: 0;
  color: var(--text);
  font-size: 19px;
  font-weight: 650;
}

.yuque-kb-header p {
  margin: 3px 0 0;
  color: var(--muted);
  font-size: 12.5px;
}

.yuque-kb-header__actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

/* 文档表格区 */
.yuque-docs-header {
  margin-bottom: 8px;
}

.yuque-docs-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.yuque-filter-pills {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  max-width: 100%;
  padding: 3px;
  overflow-x: auto;
  scrollbar-width: none;
  border-radius: 10px;
  background: var(--bg-secondary);
}

.yuque-filter-pills::-webkit-scrollbar {
  display: none;
}

.yuque-filter-pills button {
  flex-shrink: 0;
  height: 30px;
  padding: 0 12px;
  border: 0;
  border-radius: 7px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 13px;
  font-weight: 500;
  white-space: nowrap;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.yuque-filter-pills button.is-active {
  background: var(--panel);
  color: var(--text);
  font-weight: 600;
  box-shadow: var(--shadow-sm);
}

.yuque-refresh-btn {
  display: grid;
  place-items: center;
  width: 32px;
  height: 32px;
  padding: 0;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
}

.yuque-refresh-btn:hover:not(:disabled) {
  background: var(--bg-secondary);
  color: var(--text);
}

.yuque-refresh-btn .is-loading {
  animation: zx-spin 0.8s linear infinite;
}

.yuque-doc-list {
  margin: 10px 0 0;
  padding: 0;
  list-style: none;
}

.yuque-doc-row {
  display: grid;
  grid-template-columns: minmax(0, 1.8fr) minmax(90px, 0.7fr) 104px 34px;
  align-items: center;
  gap: 12px;
  min-height: 52px;
  padding: 0 8px 0 6px;
  border-bottom: 1px solid var(--line-subtle, var(--line));
  border-radius: 8px;
  transition: background-color var(--duration-fast) ease;
}

.yuque-doc-row:hover {
  background: var(--panel-hover);
}

.yuque-doc-row__main {
  display: flex;
  align-items: center;
  gap: 9px;
  min-width: 0;
  height: 50px;
  padding: 0 4px;
  border: 0;
  background: transparent;
  color: var(--text);
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.yuque-doc-row__icon {
  display: inline-grid;
  flex: none;
  place-items: center;
  color: #4075d6;
}

.yuque-doc-row__pin {
  display: inline-flex;
  flex: none;
  color: var(--brand);
}

.yuque-doc-row__title {
  overflow: hidden;
  font-size: 14px;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.yuque-doc-row__kb {
  overflow: hidden;
  color: var(--muted);
  font-size: 12.5px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.yuque-doc-row__time {
  color: var(--muted);
  font-size: 12.5px;
  font-variant-numeric: tabular-nums;
  text-align: right;
  white-space: nowrap;
}

.yuque-doc-row__more {
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  padding: 0;
  border: 0;
  border-radius: 7px;
  background: transparent;
  color: var(--muted);
  opacity: 0;
  cursor: pointer;
}

.yuque-doc-row:hover .yuque-doc-row__more,
.yuque-doc-row__more:focus-visible {
  opacity: 1;
}

.yuque-doc-row__more:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.yuque-doc-row--skeleton {
  grid-template-columns: 1fr 120px 80px;
}

.yuque-doc-sk-title {
  height: 15px;
  width: 68%;
  border-radius: 5px;
}

.yuque-doc-sk-meta,
.yuque-doc-sk-time {
  height: 13px;
  border-radius: 5px;
}

.notes-action-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin: 0;
  padding: 8px 12px;
  border-radius: 10px;
  background: var(--red-soft);
  color: var(--red);
  font-size: 13px;
}

.notes-close-btn {
  display: grid;
  place-items: center;
  width: 26px;
  height: 26px;
  padding: 0;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: inherit;
  cursor: pointer;
}

.notes-empty {
  min-height: 260px;
}

.notes-pagination {
  display: flex;
  justify-content: center;
  margin-top: 20px;
}

.notebook-colors {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.notebook-colors button {
  position: relative;
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  padding: 0;
  border: 1px solid transparent;
  border-radius: 50%;
  background: transparent;
  color: var(--text);
  cursor: pointer;
}

.notebook-colors button[aria-pressed='true'] {
  border-color: var(--notebook-color);
}

.notebook-colors button > span {
  position: absolute;
  inset: 5px;
  border-radius: 50%;
  background: color-mix(in srgb, var(--notebook-color) 24%, var(--panel));
}

.notebook-colors button :deep(.app-icon) {
  z-index: 1;
}

@media (max-width: 1080px) {
  .yuque-action-cards {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 820px) {
  .yuque-shell {
    grid-template-columns: minmax(0, 1fr);
    min-height: auto;
    border-radius: 14px;
  }
  .yuque-sidebar {
    gap: 10px;
    padding: 12px 14px;
    border-right: 0;
    border-bottom: 1px solid var(--line);
  }
  /* 移动端下方文档区已有完整筛选胶囊，隐藏侧栏重复视图导航，把首屏还给内容 */
  .yuque-nav {
    display: none;
  }
  .yuque-kb-section {
    gap: 6px;
    padding-top: 2px;
  }
  .yuque-kb-list {
    flex-direction: row;
    flex-wrap: nowrap;
    overflow-x: auto;
    scrollbar-width: none;
    gap: 6px;
  }
  .yuque-kb-list::-webkit-scrollbar {
    display: none;
  }
  .yuque-kb-item {
    flex-shrink: 0;
    width: auto;
  }
  .yuque-kb-item__more,
  .yuque-doc-row__more {
    opacity: 1;
  }
  .yuque-main {
    gap: 18px;
    padding: 16px 14px 24px;
  }
  .yuque-action-cards {
    gap: 10px;
  }
  .yuque-action-card {
    gap: 10px;
    padding: 11px 10px;
  }
  .yuque-action-card__icon {
    width: 32px;
    height: 32px;
    border-radius: 8px;
  }
  .yuque-action-card__body strong {
    font-size: 13px;
  }
  .yuque-action-card__body small {
    font-size: 11px;
  }
  .yuque-docs-toolbar {
    gap: 8px;
  }
  .yuque-filter-pills {
    flex: 1 1 auto;
    min-width: 0;
  }
  .yuque-filter-pills button {
    height: 32px;
    padding: 0 11px;
    font-size: 12.5px;
  }
  .yuque-refresh-btn {
    flex-shrink: 0;
  }
  .yuque-doc-row {
    grid-template-columns: minmax(0, 1fr) 84px 30px;
  }
  .yuque-doc-row__kb {
    display: none;
  }
}
</style>
