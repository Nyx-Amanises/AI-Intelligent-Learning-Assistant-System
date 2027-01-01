<template>
  <section class="learning-page notes-workspace" aria-labelledby="notes-title">
    <h1 id="notes-title" class="visually-hidden">我的笔记</h1>

    <div class="yuque-shell">
      <NoteLibrarySidebar
        v-model:keyword-input="keywordInput"
        :notebooks="notebooks"
        :notebooks-loading="notebooksLoading"
        :selected-notebook="selectedNotebook"
        :source-group="sourceGroup"
        :favorite-only="favoriteOnly"
        :creating-note="creatingNote"
        :notebook-busy-ids="notebookBusyIds"
        @schedule-search="scheduleSearch"
        @apply-search="applySearch"
        @clear-search="clearSearch"
        @start-note="startNote"
        @create-notebook="openNotebookDialog()"
        @enter-notebook="enterNotebook"
        @notebook-command="handleNotebookCommand"
        @select-nav="selectNav"
      />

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
              <p>
                {{ selectedNotebook.noteCount }} 篇文档 · 最近更新 {{ formatRelativeDay(selectedNotebook.updatedAt) }}
              </p>
            </div>
          </div>
          <div class="yuque-kb-header__actions">
            <el-button type="primary" size="small" :loading="creatingNote" @click="startNote">
              <AppIcon name="plus" :size="15" />新建文档
            </el-button>
            <el-dropdown trigger="click" @command="handleNotebookCommand($event, selectedNotebook!)">
              <IconMenuButton
                :label="`${selectedNotebook.name}的操作`"
                :loading="notebookBusyIds.has(selectedNotebook.id)"
              />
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
                <button type="button" :class="{ 'is-active': !sourceGroup && !favoriteOnly }" @click="resetSubFilters">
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

          <NoteLibraryRows
            :notes-loading="notesLoading"
            :notes-error="notesError"
            :has-note-filters="hasNoteFilters"
            :in-notebook="Boolean(selectedNotebook)"
            :notes="notes"
            :notebooks="notebooks"
            :opening-note-id="openingNoteId"
            :note-busy-ids="noteBusyIds"
            @reset-filters="resetNoteFilters"
            @start-note="startNote"
            @retry="loadNotes"
            @open="openExistingNote"
            @command="handleNoteCommand"
          />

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

    <NotebookDialog ref="notebookDialog" :on-saved="refreshAll" />
  </section>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import IconMenuButton from '@/components/IconMenuButton.vue'
import NoteLibrarySidebar from '@/components/notes/NoteLibrarySidebar.vue'
import NoteLibraryRows from '@/components/notes/NoteLibraryRows.vue'
import NotebookDialog from '@/components/notes/NotebookDialog.vue'
import { notebookColorStyle, noteTitle } from '@/components/notes/noteLibraryPresentation'
import {
  deleteNotebookApi,
  deleteNoteApi,
  updateNoteApi,
  type NoteNotebook,
  type NoteCatalogItem
} from '@/api/modules/note'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'
import { PAGE_SIZE, useNoteLibrary } from '@/composables/useNoteLibrary'
import { confirmDanger } from '@/utils/confirm'
import { getErrorMessage } from '@/utils/errorMessage'
import { formatRelativeDay } from '@/utils/format'

const route = useRoute()
const noteWorkspace = useNoteWorkspace()
const {
  notes,
  total,
  currentPage,
  notesLoading,
  notesError,
  notebooks,
  selectedNotebook,
  notebooksLoading,
  keywordInput,
  sourceGroup,
  favoriteOnly,
  hasNoteFilters,
  loadNotes,
  refreshAll,
  selectNav,
  enterNotebook,
  resetSubFilters,
  changeSourceGroup,
  toggleFavoriteFilter,
  resetNoteFilters,
  scheduleSearch,
  applySearch,
  clearSearch,
  changePage
} = useNoteLibrary()
const notebookDialog = ref<InstanceType<typeof NotebookDialog> | null>(null)
const actionError = ref('')
const openingNoteId = ref<number | null>(null)
const creatingNote = ref(false)
const noteBusyIds = reactive(new Set<number>())
const notebookBusyIds = reactive(new Set<number>())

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
  notebookDialog.value?.open(book)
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

.notes-pagination {
  display: flex;
  justify-content: center;
  margin-top: 20px;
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
}
</style>
