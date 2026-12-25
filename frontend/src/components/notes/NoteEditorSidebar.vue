<template>
  <aside class="note-yuque-sidebar" aria-label="笔记目录">
    <div class="note-yuque-sidebar__head">
      <label class="note-notebook-picker">
        <MobileIcon name="book" :size="15" />
        <select
          :value="notebookId"
          aria-label="归档到笔记本"
          @change="handleNotebookChange"
        >
          <option :value="null">全部笔记 · 随手记</option>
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
        placeholder="搜索目录文档"
        aria-label="筛选左侧目录文档"
        @input="emit('update:keyword', ($event.target as HTMLInputElement).value)"
      />
    </div>

    <div class="note-yuque-sidebar__section-label">目录</div>
    <ul class="note-yuque-sidebar__list">
      <li v-for="item in notes" :key="item.id">
        <button
          type="button"
          class="note-yuque-sidebar__item"
          :class="{ 'is-active': item.id === activeNoteId }"
          :title="item.title || '无标题文档'"
          @click="emit('select-note', item.id)"
        >
          <span class="note-yuque-sidebar__title">{{ item.title || '无标题文档' }}</span>
        </button>
      </li>
      <li v-if="!notes.length" class="note-yuque-sidebar__empty">
        {{ keyword.trim() ? '无匹配文档' : '暂无其他笔记' }}
      </li>
    </ul>

    <div class="note-yuque-sidebar__footer">
      <span>{{ wordCount }} 字</span>
      <span>{{ notes.length }} 篇文档</span>
    </div>
  </aside>
</template>

<script setup lang="ts">
import AppIcon from '@/components/AppIcon.vue'
import MobileIcon from '@/components/MobileIcon.vue'
import type { NoteNotebook, PersonalNote } from '@/api/modules/note'

defineProps<{
  notebookId: number | null
  notebooks: NoteNotebook[]
  keyword: string
  notes: PersonalNote[]
  activeNoteId: number | null
  wordCount: number
}>()

const emit = defineEmits<{
  'update:notebookId': [value: number | null]
  'update:keyword': [value: string]
  'notebook-changed': []
  'create-note': []
  'select-note': [id: number]
}>()

function handleNotebookChange(event: Event) {
  const raw = (event.target as HTMLSelectElement).value
  const parsed = raw === '' ? null : Number(raw)
  emit('update:notebookId', Number.isNaN(parsed) ? null : parsed)
  emit('notebook-changed')
}
</script>
