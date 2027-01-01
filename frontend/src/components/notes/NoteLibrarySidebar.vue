<template>
  <aside class="yuque-sidebar" aria-label="笔记与知识库导航">
    <div class="yuque-sidebar__search-row">
      <PageBackButton />
      <div class="yuque-search-box">
        <AppIcon name="search" :size="15" />
        <input
          v-model="keywordInput"
          type="text"
          maxlength="100"
          placeholder="搜索文档"
          aria-label="搜索文档标题或正文"
          @input="emit('scheduleSearch')"
          @keydown.enter.prevent="emit('applySearch')"
        />
        <button
          v-if="keywordInput"
          type="button"
          class="yuque-search-box__clear"
          aria-label="清空搜索"
          @click="emit('clearSearch')"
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
        @click="emit('startNote')"
      >
        <AppIcon name="plus" :size="16" />
      </button>
    </div>

    <nav class="yuque-nav" aria-label="视图切换">
      <button
        type="button"
        class="yuque-nav__item"
        :class="{ 'is-active': isStartView }"
        @click="emit('selectNav', 'all')"
      >
        <AppIcon name="clock" :size="16" />
        <span>开始</span>
      </button>
      <button
        type="button"
        class="yuque-nav__item"
        :class="{ 'is-active': !selectedNotebook && sourceGroup === 'READING' && !favoriteOnly }"
        @click="emit('selectNav', 'reading')"
      >
        <AppIcon name="book-open" :size="16" />
        <span>阅读摘录</span>
      </button>
      <button
        type="button"
        class="yuque-nav__item"
        :class="{ 'is-active': !selectedNotebook && sourceGroup === 'QUESTION' && !favoriteOnly }"
        @click="emit('selectNav', 'question')"
      >
        <AppIcon name="edit" :size="16" />
        <span>做题小记</span>
      </button>
      <button
        type="button"
        class="yuque-nav__item"
        :class="{ 'is-active': !selectedNotebook && favoriteOnly }"
        @click="emit('selectNav', 'favorite')"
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
          @click="emit('createNotebook')"
        >
          <AppIcon name="plus" :size="14" />
        </button>
      </div>

      <div v-if="notebooksLoading && !notebooks.length" class="yuque-kb-empty">正在加载…</div>
      <div v-else-if="!notebooks.length" class="yuque-kb-empty">暂无知识库，点击右上角 <strong>+</strong> 创建</div>
      <ul v-else class="yuque-kb-list" aria-label="我的知识库">
        <li
          v-for="book in sortedNotebooks"
          :key="book.id"
          class="yuque-kb-item"
          :class="{ 'is-active': selectedNotebook?.id === book.id }"
        >
          <button type="button" class="yuque-kb-item__btn" @click="emit('enterNotebook', book)">
            <span class="yuque-kb-item__icon" :style="notebookColorStyle(book.color)" aria-hidden="true">
              <AppIcon name="book-open" :size="14" />
            </span>
            <span class="yuque-kb-item__name" :title="book.name">{{ book.name }}</span>
            <span class="yuque-kb-item__count">{{ book.noteCount }}</span>
          </button>
          <el-dropdown trigger="click" @command="emit('notebookCommand', $event, book)">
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
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { NoteNotebook } from '@/api/modules/note'
import AppIcon from '@/components/AppIcon.vue'
import PageBackButton from '@/components/layout/PageBackButton.vue'
import type { NoteLibraryNav, NoteSourceGroup } from '@/composables/useNoteLibrary'
import { notebookColorStyle } from './noteLibraryPresentation'

const props = defineProps<{
  notebooks: NoteNotebook[]
  notebooksLoading: boolean
  selectedNotebook: NoteNotebook | null
  sourceGroup: NoteSourceGroup
  favoriteOnly: boolean
  creatingNote: boolean
  notebookBusyIds: ReadonlySet<number>
}>()

const keywordInput = defineModel<string>('keywordInput', { required: true })
const emit = defineEmits<{
  scheduleSearch: []
  applySearch: []
  clearSearch: []
  startNote: []
  createNotebook: []
  enterNotebook: [book: NoteNotebook]
  notebookCommand: [command: string, book: NoteNotebook]
  selectNav: [kind: NoteLibraryNav]
}>()

const isStartView = computed(() => !props.selectedNotebook && !props.sourceGroup && !props.favoriteOnly)
const sortedNotebooks = computed(() =>
  props.notebooks.slice().sort((a, b) => b.updatedAt.localeCompare(a.updatedAt) || b.id - a.id)
)
</script>

<style scoped>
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

@media (max-width: 820px) {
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
  .yuque-kb-item__more {
    opacity: 1;
  }
}
</style>
