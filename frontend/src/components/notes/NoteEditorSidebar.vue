<template>
  <aside class="note-yuque-sidebar" aria-label="笔记目录">
    <div class="note-yuque-sidebar__head">
      <label class="note-notebook-picker">
        <MobileIcon name="book" :size="15" />
        <select
          :value="notebookId ?? ''"
          aria-label="筛选目录笔记本"
          @change="handleNotebookChange"
        >
          <option value="">全部笔记</option>
          <option :value="0">随手记</option>
          <option v-for="book in notebooks" :key="book.id" :value="book.id">{{ book.name }}</option>
        </select>
      </label>
      <button
        type="button"
        class="note-yuque-add-btn"
        aria-label="新建一篇笔记"
        title="新建一篇笔记"
        @click="emit('create-note')"
      >
        <AppIcon name="plus" :size="15" />
      </button>
    </div>

    <div class="note-yuque-sidebar__search">
      <AppIcon name="search" :size="14" />
      <input
        :value="keyword"
        type="text"
        maxlength="200"
        placeholder="搜索标题或正文"
        aria-label="筛选左侧目录文档"
        @input="emit('update:keyword', ($event.target as HTMLInputElement).value)"
      />
    </div>

    <div class="note-yuque-sidebar__section-label">目录</div>
    <ul :key="page" class="note-yuque-sidebar__list" :aria-busy="loading">
      <li v-for="item in notes" :key="item.id">
        <button
          type="button"
          class="note-yuque-sidebar__item"
          :class="{ 'is-active': item.id === activeNoteId }"
          :title="noteDisplayTitle(item.title) || '无标题文档'"
          @click="emit('select-note', item.id)"
        >
          <span class="note-yuque-sidebar__title">{{ noteDisplayTitle(item.title) || '无标题文档' }}</span>
        </button>
      </li>
      <li v-if="loading" class="note-yuque-sidebar__empty" role="status">正在加载目录…</li>
      <li v-else-if="error" class="note-yuque-sidebar__empty" role="alert">
        {{ error }}
        <button type="button" class="note-soft-button" @click="emit('retry')">重试</button>
      </li>
      <li v-else-if="!notes.length" class="note-yuque-sidebar__empty">
        {{ keyword.trim() ? '无匹配文档' : '暂无其他笔记' }}
      </li>
    </ul>

    <nav v-if="pages > 1 && !error" class="note-catalog-pager" aria-label="笔记目录分页">
      <button type="button" :disabled="loading || page <= 1" @click="emit('update:page', page - 1)">上一页</button>
      <span aria-live="polite">{{ page }} / {{ pages }}</span>
      <button type="button" :disabled="loading || page >= pages" @click="emit('update:page', page + 1)">下一页</button>
    </nav>
    <div class="note-yuque-sidebar__footer">
      <span>{{ wordCount }} 字</span>
      <span v-if="!loading && !error">{{ total }} 篇文档</span>
    </div>
  </aside>
</template>

<script setup lang="ts">
import AppIcon from '@/components/AppIcon.vue'
import MobileIcon from '@/components/MobileIcon.vue'
import { noteDisplayTitle } from '@/utils/noteTitle'
import type { NoteNotebook, NoteCatalogItem } from '@/api/modules/note'

defineProps<{
  notebookId: number | null
  notebooks: NoteNotebook[]
  keyword: string
  notes: NoteCatalogItem[]
  page: number
  pages: number
  total: number
  loading: boolean
  error: string
  activeNoteId: number | null
  wordCount: number
}>()

const emit = defineEmits<{
  'update:notebookId': [value: number | null]
  'update:keyword': [value: string]
  'update:page': [value: number]
  retry: []
  'create-note': []
  'select-note': [id: number]
}>()

function handleNotebookChange(event: Event) {
  const raw = (event.target as HTMLSelectElement).value
  const parsed = raw === '' ? null : Number(raw)
  emit('update:notebookId', Number.isNaN(parsed) ? null : parsed)
}
</script>
