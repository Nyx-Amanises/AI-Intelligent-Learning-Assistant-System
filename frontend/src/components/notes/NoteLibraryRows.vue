<template>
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
    <el-button @click="emit('retry')">重试</el-button>
  </EmptyState>

  <EmptyState
    v-else-if="!notes.length"
    class="notes-empty"
    icon="summary"
    :title="hasNoteFilters ? '没有找到匹配的文档' : inNotebook ? '这个知识库还没有文档' : '还没有学习文档'"
    :description="
      hasNoteFilters ? '换个关键词，或者清除筛选条件再试试。' : '点击上方「新建文档」，记下今天的重点与思考。'
    "
  >
    <el-button v-if="hasNoteFilters" @click="emit('resetFilters')">清除筛选</el-button>
    <el-button v-else type="primary" @click="emit('startNote')">新建文档</el-button>
  </EmptyState>

  <ul v-else class="yuque-doc-list">
    <li v-for="note in orderedNotes" :key="note.id" class="yuque-doc-row">
      <button
        type="button"
        class="yuque-doc-row__main"
        :disabled="openingNoteId !== null"
        :aria-label="`打开文档：${noteTitle(note)}`"
        @click="emit('open', note.id)"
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

      <time class="yuque-doc-row__time" :datetime="note.updatedAt" :title="formatDateTime(note.updatedAt)">
        {{ formatDocTime(note.updatedAt) }}
      </time>

      <el-dropdown trigger="click" @command="emit('command', $event, note)">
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
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { NoteCatalogItem, NoteNotebook } from '@/api/modules/note'
import AppIcon from '@/components/AppIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import { formatDateTime } from '@/utils/format'
import { noteTitle } from './noteLibraryPresentation'

const props = defineProps<{
  notesLoading: boolean
  notesError: string
  hasNoteFilters: boolean
  inNotebook: boolean
  notes: NoteCatalogItem[]
  notebooks: NoteNotebook[]
  openingNoteId: number | null
  noteBusyIds: ReadonlySet<number>
}>()

const emit = defineEmits<{
  retry: []
  resetFilters: []
  startNote: []
  open: [id: number]
  command: [command: string, note: NoteCatalogItem]
}>()

const notebookNameMap = computed(() => new Map(props.notebooks.map((book) => [book.id, book.name])))

const orderedNotes = computed(() =>
  props.notes
    .slice()
    .sort((a, b) => Number(b.favorite) - Number(a.favorite) || b.updatedAt.localeCompare(a.updatedAt) || b.id - a.id)
)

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
</script>

<style scoped>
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

.notes-empty {
  min-height: 260px;
}

@media (max-width: 820px) {
  .yuque-doc-row__more {
    opacity: 1;
  }
  .yuque-doc-row {
    grid-template-columns: minmax(0, 1fr) 84px 30px;
  }
  .yuque-doc-row__kb {
    display: none;
  }
}
</style>
