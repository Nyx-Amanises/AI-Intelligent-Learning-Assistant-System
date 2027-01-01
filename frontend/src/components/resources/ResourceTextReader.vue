<template>
  <div ref="textReaderRef" class="resource-text-reader">
    <header class="resource-text-reader__bar">
      <div class="resource-text-reader__left">
        <button
          type="button"
          class="reader-action-btn"
          aria-label="返回资源列表"
          title="返回资源列表"
          @click="emit('close')"
        >
          <MobileIcon name="back" :size="22" />
        </button>
        <button
          v-if="chapters.length > 1"
          type="button"
          class="reader-toc-btn"
          :class="{ 'is-active': tocOpen }"
          aria-label="展开目录"
          @click="tocOpen = !tocOpen"
        >
          <span>目录</span>
          <small>{{ currentChapterIndex + 1 }}/{{ chapters.length }}</small>
        </button>
        <h2 class="resource-text-reader__title" :title="detail.title">{{ detail.title }}</h2>
        <span v-if="detail.subject" class="resource-text-reader__badge">{{ detail.subject }}</span>
      </div>

      <div class="resource-text-reader__actions">
        <slot :note="recordResourceNote" />
      </div>
    </header>

    <div class="resource-text-reader__workspace">
      <aside v-if="tocOpen && chapters.length > 1" class="resource-text-reader__toc" aria-label="章节目录">
        <div class="resource-text-reader__toc-head">
          <strong>目录（共 {{ chapters.length }} 节）</strong>
          <button type="button" class="reader-action-btn" aria-label="关闭目录" @click="tocOpen = false">
            <AppIcon name="close" :size="15" />
          </button>
        </div>
        <ol class="resource-text-reader__toc-list">
          <li v-for="(chapter, idx) in chapters" :key="`${idx}-${chapter.title}`">
            <button type="button" :class="{ 'is-active': idx === currentChapterIndex }" @click="selectChapter(idx)">
              <span>{{ idx + 1 }}.</span>
              <em>{{ chapter.title }}</em>
            </button>
          </li>
        </ol>
      </aside>

      <div ref="textScrollRef" class="resource-text-reader__scroll">
        <div v-if="fullTextLoading" class="resource-text-reader__loading" role="status">
          <span class="skeleton resource-skeleton-title" />
          <span class="skeleton resource-skeleton-line" />
          <span class="skeleton resource-skeleton-line" />
          <p>正在加载完整全文…</p>
        </div>

        <EmptyState v-else-if="fullTextError" class="resource-empty" variant="error" title="完整全文加载失败">
          <el-button class="resource-soft-button" @click="emit('reload')">重新加载</el-button>
        </EmptyState>

        <article
          v-else
          class="resource-text-reader__sheet"
          :data-ai-source-title="detail.title"
          :data-ai-source-id="detail.id"
          data-ai-source-type="resource"
        >
          <header v-if="currentChapterIndex === 0" class="resource-text-reader__hero">
            <ResourceCover
              class="resource-text-reader__cover"
              :subject="detail.subject"
              :title="detail.title"
              :resource-kind="detail.resourceKind"
              :cover-url="detail.coverUrl"
            />
            <div class="resource-text-reader__meta">
              <h1>{{ detail.title }}</h1>
              <p class="resource-text-reader__byline">
                <span v-if="detail.author">{{ detail.author }}</span>
                <span v-if="detail.publisher">{{ detail.publisher }}</span>
                <span v-if="volumeLabel">{{ volumeLabel }}</span>
              </p>
              <p v-if="detail.summary" class="resource-text-reader__summary">{{ detail.summary }}</p>
              <ul v-if="detail.knowledgePoints?.length" class="resource-text-reader__tags" aria-label="核心知识点">
                <li v-for="point in detail.knowledgePoints.slice(0, 8)" :key="point">{{ point }}</li>
              </ul>
            </div>
          </header>

          <div v-if="chapters.length > 1" class="resource-text-reader__chapter-bar">
            <span
              >当前：<strong>{{ activeChapter?.title }}</strong></span
            >
            <small>第 {{ currentChapterIndex + 1 }} / {{ chapters.length }} 节</small>
          </div>

          <div class="resource-text-reader__content">
            <LearningNoteContent :text="activeChapter?.content || ''" />
          </div>

          <nav v-if="chapters.length > 1" class="resource-text-reader__pager" aria-label="章节切换">
            <button
              type="button"
              class="reader-pager-btn"
              :disabled="currentChapterIndex <= 0"
              @click="selectChapter(currentChapterIndex - 1)"
            >
              ← 上一节
            </button>
            <span class="reader-pager-info">{{ currentChapterIndex + 1 }} / {{ chapters.length }}</span>
            <button
              type="button"
              class="reader-pager-btn"
              :disabled="currentChapterIndex >= chapters.length - 1"
              @click="selectChapter(currentChapterIndex + 1)"
            >
              下一节 →
            </button>
          </nav>
        </article>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import type { ResourceVO } from '@/api/modules/resource'
import AppIcon from '@/components/AppIcon.vue'
import MobileIcon from '@/components/MobileIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import LearningNoteContent from '@/components/LearningNoteContent.vue'
import ResourceCover from './ResourceCover.vue'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'
import { useLoginPrompt } from '@/composables/useLoginPrompt'
import { readStorage } from '@/utils/storage'
import { formatResourceVolume, type TextChapter } from './resourceHelpers'

const props = defineProps<{
  detail: ResourceVO
  chapters: TextChapter[]
  fullTextLoading: boolean
  fullTextError: boolean
}>()
const emit = defineEmits<{ close: []; reload: [] }>()
const currentChapterIndex = defineModel<number>('currentChapterIndex', { required: true })
const textReaderRef = ref<HTMLElement>()
const textScrollRef = ref<HTMLElement>()
const tocOpen = ref(false)
const { createNote } = useNoteWorkspace()
const { openLoginPrompt } = useLoginPrompt()
const volumeLabel = computed(() => formatResourceVolume(props.detail)?.label || '')
const activeChapter = computed(() => props.chapters[currentChapterIndex.value] ?? props.chapters[0])

const selectChapter = (index: number) => {
  if (index < 0 || index >= props.chapters.length) return
  currentChapterIndex.value = index
  if (window.innerWidth <= 960) tocOpen.value = false
  if (textScrollRef.value) textScrollRef.value.scrollTop = 0
}

const recordResourceNote = () => {
  if (!readStorage('token')) {
    openLoginPrompt({
      title: '登录后记录学习笔记',
      description: '登录账号后可在阅读时随时记笔记，并自动关联原书摘录。'
    })
    return
  }
  const selection = window.getSelection()
  const selected =
    selection?.anchorNode &&
    selection.focusNode &&
    textReaderRef.value?.contains(selection.anchorNode) &&
    textReaderRef.value.contains(selection.focusNode)
      ? selection.toString().trim()
      : ''
  createNote({
    sourceType: 'RESOURCE',
    sourceId: props.detail.id,
    sourceTitle: props.detail.title,
    sourceExcerpt: selected.slice(0, 2000)
  })
}
</script>
<style scoped src="./resource-reader-controls.css"></style>
<style scoped src="./resource-reader-states.css"></style>
<style scoped>
/* 站内全文/Markdown 沉浸式阅读器 */
.resource-text-reader {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  background: var(--bg);
}
.resource-text-reader__bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex: none;
  height: 52px;
  padding: 0 14px;
  border-bottom: 1px solid var(--line);
  background: var(--panel);
}
.resource-text-reader__left {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  flex: 1;
}
.resource-text-reader__title {
  margin: 0;
  overflow: hidden;
  color: var(--text);
  font-size: 15px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.resource-text-reader__badge {
  flex: none;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 11.5px;
  font-weight: 500;
}
.resource-text-reader__actions {
  display: flex;
  align-items: center;
  flex: none;
  gap: 4px;
}
.resource-text-reader__workspace {
  display: flex;
  flex: 1 1 auto;
  min-height: 0;
  overflow: hidden;
}
.resource-text-reader__toc {
  display: flex;
  flex: 0 0 264px;
  flex-direction: column;
  min-height: 0;
  border-right: 1px solid var(--line);
  background: var(--panel);
}
.resource-text-reader__toc-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 10px 10px 16px;
  border-bottom: 1px solid var(--line);
  color: var(--text);
  font-size: 13px;
}
.resource-text-reader__toc-list {
  flex: 1 1 auto;
  margin: 0;
  padding: 8px;
  overflow-y: auto;
  list-style: none;
}
.resource-text-reader__toc-list button {
  display: flex;
  align-items: baseline;
  gap: 6px;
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
}
.resource-text-reader__toc-list button:hover {
  background: var(--bg-secondary);
  color: var(--text);
}
.resource-text-reader__toc-list button.is-active {
  background: var(--brand-light);
  color: var(--brand);
  font-weight: 600;
}
.resource-text-reader__toc-list button span {
  flex: none;
  color: var(--muted);
  font-size: 11.5px;
  font-variant-numeric: tabular-nums;
}
.resource-text-reader__toc-list button em {
  overflow: hidden;
  font-style: normal;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.reader-toc-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 30px;
  padding: 0 10px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: var(--bg);
  color: var(--text-secondary);
  font: inherit;
  font-size: 12.5px;
  font-weight: 500;
  white-space: nowrap;
  cursor: pointer;
}
.reader-toc-btn:hover,
.reader-toc-btn.is-active {
  border-color: var(--brand);
  background: var(--brand-light);
  color: var(--brand);
}
.reader-toc-btn small {
  font-size: 11px;
  font-variant-numeric: tabular-nums;
  opacity: 0.85;
}
.resource-text-reader__scroll {
  flex: 1 1 auto;
  min-height: 0;
  overflow-y: auto;
  padding: 28px clamp(20px, 5vw, 56px) 64px;
  overscroll-behavior: contain;
  background: var(--panel);
}
.resource-text-reader__loading {
  display: grid;
  gap: 14px;
  max-width: 720px;
  margin: 40px auto;
  padding: 28px 32px;
  border: 1px solid var(--line);
  border-radius: 16px;
  background: var(--panel);
  color: var(--muted);
  font-size: 13.5px;
}
.resource-text-reader__loading p {
  margin: 4px 0 0;
}
.resource-text-reader__chapter-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 18px;
  padding: 9px 14px;
  border-radius: 10px;
  background: var(--bg);
  color: var(--text-secondary);
  font-size: 13px;
}
.resource-text-reader__chapter-bar strong {
  color: var(--text);
}
.resource-text-reader__chapter-bar small {
  flex: none;
  color: var(--muted);
  font-variant-numeric: tabular-nums;
}
.resource-text-reader__pager {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 32px;
  padding-top: 20px;
  border-top: 1px solid var(--line);
}
.reader-pager-btn {
  height: 38px;
  padding: 0 16px;
  border: 1px solid var(--line-strong);
  border-radius: 10px;
  background: var(--panel);
  color: var(--text);
  font: inherit;
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
}
.reader-pager-btn:hover:not(:disabled) {
  border-color: var(--brand);
  background: var(--brand-light);
  color: var(--brand);
}
.reader-pager-btn:disabled {
  opacity: 0.4;
  cursor: default;
}
.reader-pager-info {
  color: var(--muted);
  font-size: 13px;
  font-variant-numeric: tabular-nums;
}
.resource-text-reader__sheet {
  max-width: 960px;
  margin: 0 auto;
  padding: 12px 12px 44px;
  border: 0;
  border-radius: 0;
  background: transparent;
  box-shadow: none;
}
.resource-text-reader__hero {
  display: flex;
  align-items: flex-start;
  gap: 20px;
  padding-bottom: 24px;
  margin-bottom: 24px;
  border-bottom: 1px solid var(--line);
}
.resource-text-reader__cover {
  --resource-cover-width: 82px;
  border-radius: 6px;
  box-shadow: var(--shadow-sm);
}
.resource-text-reader__meta {
  flex: 1;
  min-width: 0;
}
.resource-text-reader__meta h1 {
  margin: 0;
  color: var(--text);
  font-size: 22px;
  font-weight: 650;
  line-height: 1.45;
  overflow-wrap: anywhere;
}
.resource-text-reader__byline {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 14px;
  margin: 8px 0 0;
  color: var(--muted);
  font-size: 13px;
}
.resource-text-reader__summary {
  margin: 10px 0 0;
  color: var(--text-secondary);
  font-size: 14px;
  line-height: 1.75;
}
.resource-text-reader__tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin: 12px 0 0;
  padding: 0;
  list-style: none;
}
.resource-text-reader__tags li {
  padding: 2px 9px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 12px;
}
.resource-text-reader__content {
  min-width: 0;
}
@media (max-width: 760px) {
  .resource-text-reader__badge {
    display: none;
  }
  .resource-text-reader__toc {
    position: fixed;
    top: 52px;
    bottom: 0;
    left: 0;
    z-index: 20;
    width: min(290px, 82vw);
    box-shadow: var(--shadow-lg, 0 12px 32px rgb(0 0 0 / 18%));
  }
  .resource-text-reader__scroll {
    padding: 12px 12px 48px;
  }
  .resource-text-reader__sheet {
    padding: 20px 16px 28px;
    border-radius: 12px;
  }
  .resource-text-reader__hero {
    gap: 14px;
  }
  .resource-text-reader__cover {
    --resource-cover-width: 60px;
  }
  .resource-text-reader__meta h1 {
    font-size: 18px;
  }
}
</style>
