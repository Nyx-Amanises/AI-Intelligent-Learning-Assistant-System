<template>
  <a
    v-if="fullTextUrl"
    class="reader-action-btn"
    aria-label="下载完整文本"
    title="下载完整文本"
    :href="fullTextUrl"
    :download="`${detail.title}.txt`"
  >
    <svg
      width="18"
      height="18"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      stroke-width="1.8"
      stroke-linecap="round"
      stroke-linejoin="round"
      aria-hidden="true"
    >
      <path d="M12 3v12m-4-4 4 4 4-4M5 15v5h14v-5" />
    </svg>
  </a>
  <button
    v-if="
      documentUrl &&
      !isAdminTab &&
      detail.resourceType === 'INTERNAL' &&
      detail.status === 'PUBLISHED' &&
      detail.resourceKind === 'EXERCISE_SET'
    "
    type="button"
    class="reader-quick-study-btn"
    :disabled="importingId !== null || !readerPage || !readerTotalPages"
    aria-label="将习题集转为可在线作答的题集"
    title="默认提取当前页，可在下一步调整页码或改选章节"
    @click="emit('quick-study', detail, 'extract', readerPage)"
  >
    <AppIcon name="quiz" :size="15" />
    <span>{{ importingId === detail.id ? '准备中…' : '转为在线题集' }}</span>
  </button>
  <el-dropdown
    v-if="!isAdminTab && detail.resourceType === 'INTERNAL' && detail.status === 'PUBLISHED'"
    trigger="click"
    placement="bottom-end"
    :disabled="importingId !== null"
    @command="handleQuickStudyCommand"
  >
    <button
      type="button"
      class="reader-quick-study-btn"
      :disabled="importingId !== null"
      aria-label="基于本书生成总结或出题"
      title="基于本书生成学习总结或练习题集"
    >
      <AppIcon name="spark" :size="15" />
      <span>{{ importingId === detail.id ? '准备中…' : 'AI 导学' }}</span>
    </button>
    <template #dropdown>
      <el-dropdown-menu>
        <el-dropdown-item
          v-if="documentUrl && detail.resourceKind === 'EXERCISE_SET'"
          command="extract"
          :disabled="!readerPage || !readerTotalPages"
        >
          <AppIcon name="quiz" :size="15" />
          <span style="margin-left: 6px">提取原题为在线题集</span>
        </el-dropdown-item>
        <el-dropdown-item command="summary">
          <AppIcon name="summary" :size="15" />
          <span style="margin-left: 6px">基于本书生成总结</span>
        </el-dropdown-item>
        <el-dropdown-item command="quiz">
          <AppIcon name="quiz" :size="15" />
          <span style="margin-left: 6px">基于本书生成练习题</span>
        </el-dropdown-item>
      </el-dropdown-menu>
    </template>
  </el-dropdown>
  <a
    v-if="documentUrl && !isAdminTab && detail.accessMode !== 'CATALOG_ONLY' && detail.status === 'PUBLISHED'"
    class="reader-action-btn"
    aria-label="下载完整 PDF"
    title="下载完整 PDF"
    :href="documentUrl"
    :download="`${detail.title}.pdf`"
    target="_blank"
    rel="noopener noreferrer"
  >
    <svg
      width="18"
      height="18"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      stroke-width="1.8"
      stroke-linecap="round"
      stroke-linejoin="round"
      aria-hidden="true"
    >
      <path d="M12 3v12m-4-4 4 4 4-4M5 15v5h14v-5" />
    </svg>
  </a>
  <template v-if="!documentUrl">
    <button
      v-if="!isAdminTab && detail.resourceType === 'INTERNAL' && detail.status === 'PUBLISHED'"
      type="button"
      class="reader-import-btn"
      :disabled="importingId !== null"
      @click="emit('start-learning', detail)"
    >
      {{ importingId === detail.id ? '导入中…' : detail.materialId ? '打开我的资料' : '加入我的资料' }}
    </button>

    <button
      type="button"
      class="reader-action-btn"
      aria-label="记笔记"
      title="记笔记（可先选中正文摘录）"
      @mousedown.prevent
      @click="emit('note')"
    >
      <MobileIcon name="pencil" :size="18" />
    </button>
  </template>
  <button
    v-if="!isAdminTab"
    type="button"
    class="reader-action-btn resource-bookmark"
    :class="{ 'is-active': detail.bookmarked }"
    :aria-label="detail.bookmarked ? '取消收藏' : '收藏'"
    :title="detail.bookmarked ? '取消收藏（保留已导入资料）' : '收藏'"
    :aria-pressed="detail.bookmarked"
    :aria-busy="bookmarkLoading"
    :disabled="bookmarkLoading"
    @click="emit('toggle-bookmark', detail)"
  >
    <svg
      width="18"
      height="18"
      viewBox="0 0 24 24"
      :fill="detail.bookmarked ? 'currentColor' : 'none'"
      stroke="currentColor"
      stroke-width="1.8"
      stroke-linecap="round"
      stroke-linejoin="round"
      aria-hidden="true"
    >
      <path
        v-if="documentUrl"
        d="M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78z"
      />
      <path v-else d="M6 3.5h12v17l-6-4-6 4v-17Z" />
    </svg>
  </button>

  <span class="resource-reader-assistant-slot" />

  <button type="button" class="reader-action-btn" aria-label="查看资料详情" title="查看资料详情" @click="emit('info')">
    <svg
      width="18"
      height="18"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      stroke-width="1.7"
      aria-hidden="true"
    >
      <circle cx="12" cy="12" r="9" />
      <path d="M12 10v7M12 6.5v1" />
    </svg>
  </button>
</template>

<script setup lang="ts">
import type { ResourceVO } from '@/api/modules/resource'
import AppIcon from '@/components/AppIcon.vue'
import MobileIcon from '@/components/MobileIcon.vue'
const props = defineProps<{
  detail: ResourceVO
  isAdminTab: boolean
  importingId: number | null
  bookmarkLoading: boolean
  documentUrl?: string
  fullTextUrl?: string
  readerPage?: number
  readerTotalPages?: number
}>()

const emit = defineEmits<{
  'start-learning': [item: ResourceVO]
  'quick-study': [item: ResourceVO, target: 'summary' | 'quiz' | 'extract', currentPage?: number]
  'toggle-bookmark': [item: ResourceVO]
  note: []
  info: []
}>()
const handleQuickStudyCommand = (command: string) => {
  if (command === 'summary' || command === 'quiz' || (command === 'extract' && props.documentUrl)) {
    emit('quick-study', props.detail, command, props.readerPage)
  }
}
</script>

<style scoped src="./resource-reader-controls.css"></style>
<style scoped>
.reader-quick-study-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 32px;
  padding: 0 11px;
  border: 1px solid color-mix(in srgb, var(--nav-active, var(--brand)) 36%, var(--line-strong));
  border-radius: 999px;
  background: var(--nav-active-soft, color-mix(in srgb, var(--brand) 10%, var(--panel)));
  color: var(--nav-active, var(--brand));
  font: inherit;
  font-size: 12.5px;
  font-weight: 600;
  white-space: nowrap;
  cursor: pointer;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease;
}

.reader-quick-study-btn:hover:not(:disabled) {
  border-color: var(--nav-active, var(--brand));
}

.reader-quick-study-btn:disabled {
  opacity: 0.6;
  cursor: default;
}

.reader-import-btn {
  height: 32px;
  padding: 0 12px;
  border: 1px solid color-mix(in srgb, var(--brand) 38%, var(--line-strong));
  border-radius: 8px;
  background: color-mix(in srgb, var(--brand) 9%, var(--panel));
  color: var(--brand);
  font: inherit;
  font-size: 12.5px;
  font-weight: 600;
  white-space: nowrap;
  cursor: pointer;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease;
}
.reader-import-btn:hover:not(:disabled) {
  border-color: var(--brand);
  background: color-mix(in srgb, var(--brand) 15%, var(--panel));
}
.reader-import-btn:disabled {
  opacity: 0.55;
  cursor: wait;
}
.resource-bookmark.is-active {
  color: #ef4444;
}
.resource-reader-assistant-slot {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
}
</style>
