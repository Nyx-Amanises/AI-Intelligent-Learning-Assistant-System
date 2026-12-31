<template>
  <el-dialog
    :model-value="modelValue"
    width="100vw"
    :fullscreen="true"
    align-center
    append-to-body
    modal-class="material-detail-overlay"
    class="material-library-modal material-detail-dialog"
    :class="{ 'material-library-modal--book': true, 'material-library-modal--pdf': Boolean(documentUrl) }"
    title="资料详情"
    header-class="material-library-detail__header"
    :show-close="false"
    :before-close="closeDetail"
    @update:model-value="emit('update:modelValue', $event)"
    @focusout.capture="allowNoteFocus"
    @keydown.tab.capture="allowNoteFocus"
    @closed="emit('closed')"
  >
    <template v-if="!documentUrl" #header="{ titleId }">
      <div class="material-library-detail__navigation">
        <button
          type="button"
          class="material-library-detail__back"
          :aria-label="backLabel"
          :title="backLabel"
          @click="closeDetail()"
        >
          <MobileIcon name="back" :size="22" />
        </button>
        <h2 :id="titleId" class="material-library-detail__title">{{ detail?.title || '资料阅读' }}</h2>
        <div class="material-library-detail__nav-end">
          <span class="resource-reader-assistant-slot" />
        </div>
      </div>
    </template>
    <div
      ref="materialReader"
      class="material-library-detail"
      :class="{ 'material-library-detail--book': documentUrl, 'material-library-detail--text-full': !documentUrl }"
    >
      <div v-if="loading" class="material-library-detail__loading" role="status">
        <span class="material-detail-spinner"></span>
        <p>正在打开资料…</p>
      </div>
      <EmptyState v-else-if="error" variant="error" icon="refresh" title="这份资料打不开" :description="error">
        <el-button @click="emit('retry', detailId)">重试</el-button>
      </EmptyState>
      <template v-else-if="detail">
        <PdfBookReader
          v-if="documentUrl && modelValue"
          :key="detail.id"
          class="material-library-detail__book"
          :url="documentUrl"
          :title="detail.title"
          :resource-id="detail.resourceId || undefined"
          :initial-page="readerStartPage"
          :back-label="backLabel"
          prefer-original
          show-back
          @close="closeDetail()"
          @progress="readingProgress = $event"
          @total-pages="readerTotalPages = $event"
          @page-change="emit('page-change', $event)"
        >
          <template #toolbar-end>
            <button
              v-if="detail.parseStatus !== 'SUCCESS'"
              type="button"
              class="material-reader-action"
              :disabled="actionLoadingId === detail.id || detail.parseStatus === 'PROCESSING'"
              @click="emit('parse', detail.id)"
            >
              {{ detail.parseStatus === 'PROCESSING' ? '解析中' : '解析' }}
            </button>
            <button
              v-else
              type="button"
              class="material-reader-icon-btn"
              aria-label="查看总结"
              title="查看总结"
              @click="emit('summary', detail.id)"
            >
              <AppIcon name="summary" :size="18" />
            </button>
            <button
              type="button"
              class="material-reader-icon-btn"
              :disabled="detail.parseStatus !== 'SUCCESS'"
              aria-label="出题"
              title="出题"
              @click="emit('quiz', detail.id)"
            >
              <AppIcon name="quiz" :size="18" />
            </button>
            <span class="resource-reader-assistant-slot" />
          </template>
        </PdfBookReader>
        <template v-else>
          <div class="material-library-detail__intro">
            <div class="material-library-detail__heading">
              <button
                type="button"
                class="material-detail-cover"
                aria-label="更换封面"
                @click="emit('open-cover', detail)"
              >
                <MaterialCover :material-id="detail.id" :title="detail.title" :cover-url="detail.coverUrl" />
                <span class="material-detail-cover__edit"><AppIcon name="camera" :size="14" /></span>
              </button>
              <div>
                <h2 :title="detail.title">{{ detail.title }}</h2>
                <p class="material-library-detail__brief">
                  <MaterialTypeBadge :type="detail.materialType" :filename="detail.title" :size="18" />
                  <span>{{ formatMaterialType(detail.materialType) }}</span>
                </p>
              </div>
            </div>
            <el-alert
              v-if="detail.parseStatus === 'FAILED'"
              :title="detail.parseErrorMessage || '没有记录失败原因，重新解析一次可以看到详情。'"
              type="error"
              :closable="false"
              show-icon
            />
            <div
              v-else-if="
                detail.parseStatus === 'SUCCESS' &&
                (detail.embeddingStatus === 'FAILED' || detail.embeddingStatus === 'PARTIAL_FAILED')
              "
              class="material-detail-embedding-alert"
              role="alert"
            >
              <span>语义索引未能生成（AI 问答将暂用原文关键词检索），可以立即重试生成或查看任务详情。</span>
              <div class="material-detail-embedding-alert__actions">
                <el-button
                  size="small"
                  type="primary"
                  plain
                  :loading="actionLoadingId === detail.id"
                  @click="emit('embedding', detail)"
                  >重试生成向量</el-button
                >
                <RouterLink class="material-library-detail__task-link" to="/ai-tasks">查看任务详情</RouterLink>
              </div>
            </div>
            <div class="material-library-detail__actions material-library-detail__study-actions">
              <el-button
                aria-label="记笔记"
                title="记笔记（可先选中正文摘录）"
                @mousedown.prevent
                @click="recordMaterialNote()"
                ><MobileIcon name="pencil" :size="18" /><span class="material-library-detail__action-label"
                  >记笔记</span
                ></el-button
              >
              <el-button
                v-if="detail.parseStatus !== 'SUCCESS'"
                type="primary"
                :loading="actionLoadingId === detail.id || detail.parseStatus === 'PROCESSING'"
                :disabled="detail.parseStatus === 'PROCESSING'"
                @click="emit('parse', detail.id)"
                >{{ detail.parseStatus === 'PROCESSING' ? '解析中' : '解析资料' }}</el-button
              >
              <el-button
                v-else
                type="primary"
                aria-label="查看总结"
                title="查看总结"
                @click="emit('summary', detail.id)"
                ><AppIcon name="summary" :size="20" /><span class="material-library-detail__action-label"
                  >查看总结</span
                ></el-button
              >
              <el-button
                :disabled="detail.parseStatus !== 'SUCCESS'"
                aria-label="出题"
                title="出题"
                @click="emit('quiz', detail.id)"
                ><AppIcon name="quiz" :size="20" /><span class="material-library-detail__action-label"
                  >出题</span
                ></el-button
              >
            </div>
          </div>
          <article
            v-if="readableText"
            class="material-library-detail__body"
            aria-label="资料正文"
            :data-ai-source-title="detail.title"
            :data-ai-source-id="detail.id"
            data-ai-source-type="material"
          >
            <LearningNoteContent :text="readableText" />
          </article>
          <div v-else class="material-library-detail__empty">解析后可以在这里阅读原文。</div>
          <details v-if="!isMobileViewport" :key="detail.id" class="material-library-detail__tools">
            <summary>资料信息与工具<MobileIcon name="down" :size="18" /></summary>
            <dl class="material-library-detail__meta">
              <div>
                <dt>添加时间</dt>
                <dd>{{ formatDateTime(detail.createdAt) }}</dd>
              </div>
              <div>
                <dt>内容长度</dt>
                <dd>{{ formatCharacters(detail.totalCharacters) }}</dd>
              </div>
              <div>
                <dt>解析状态</dt>
                <dd>{{ formatParseStatus(detail.parseStatus) }}</dd>
              </div>
              <div>
                <dt>分块方式</dt>
                <dd>{{ formatChunking(detail) }}</dd>
              </div>
              <div>
                <dt>学习总结</dt>
                <dd>
                  {{ formatSummaryStatus(detail.summaryStatus) }}
                  <GenerationModeBadge v-if="detail.summaryStatus === 'SUCCESS'" :mode="detail.summaryGenerationMode" />
                </dd>
              </div>
              <div>
                <dt>向量索引</dt>
                <dd>{{ formatEmbeddingStatus(detail.embeddingStatus) }} · {{ formatEmbeddingProgress(detail) }}</dd>
              </div>
              <div>
                <dt>标签</dt>
                <dd>{{ getTags(detail.tags).join('、') || '没有标签' }}</dd>
              </div>
              <div>
                <dt>难度</dt>
                <dd>{{ formatDifficulty(detail.difficultyLevel) }}</dd>
              </div>
              <div class="material-library-detail__meta-wide">
                <dt>说明</dt>
                <dd :class="{ 'is-empty': !detail.description }">
                  {{ detail.description || '还没有说明，可以在“编辑信息”里补充来源或版本。' }}
                </dd>
              </div>
            </dl>
            <div class="material-library-detail__actions">
              <el-button @click="emit('edit', detail)">编辑信息</el-button>
            </div>
            <section class="material-library-detail__retrieval" aria-labelledby="material-detail-retrieval-title">
              <div class="material-library-detail__retrieval-heading">
                <h3 id="material-detail-retrieval-title">向量检索</h3>
                <RouterLink v-if="userStore.isAdmin" to="/ai-config#vector-model"
                  >配置向量模型<AppIcon name="arrow-up-right" :size="14"
                /></RouterLink>
              </div>
              <p>
                {{
                  detail.parseStatus === 'SUCCESS'
                    ? '生成向量后，可以按问题的意思找到资料里的相关片段。'
                    : '先解析资料，再生成向量。'
                }}
              </p>
              <div class="material-library-detail__actions">
                <el-button
                  :disabled="detail.parseStatus !== 'SUCCESS' || detail.embeddingStatus === 'RUNNING'"
                  :loading="actionLoadingId === detail.id"
                  @click="emit('embedding', detail)"
                  >{{ getEmbeddingActionLabel(detail) }}</el-button
                >
                <el-button :disabled="detail.parseStatus !== 'SUCCESS'" @click="emit('retrieval', detail)"
                  ><AppIcon name="search" :size="16" />检索预览</el-button
                >
                <RouterLink
                  v-if="detail.embeddingStatus === 'RUNNING'"
                  class="material-library-detail__task-link"
                  to="/ai-tasks"
                  >查看进度</RouterLink
                >
              </div>
            </section>
          </details>
        </template>
      </template>
    </div>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import MobileIcon from '@/components/MobileIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import GenerationModeBadge from '@/components/GenerationModeBadge.vue'
import LearningNoteContent from '@/components/LearningNoteContent.vue'
import MaterialTypeBadge from '@/components/MaterialTypeBadge.vue'
import MaterialCover from '@/components/resources/MaterialCover.vue'
import PdfBookReader from '@/components/resources/PdfBookReader.vue'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'
import { useReaderAssistantContext } from '@/composables/useReaderAssistantContext'
import { useUserStore } from '@/stores/user'
import { formatCharacters, formatDateTime } from '@/utils/format'
import { formatDifficulty, formatMaterialType, formatParseStatus } from '@/utils/labels'
import {
  formatChunking,
  formatEmbeddingProgress,
  formatEmbeddingStatus,
  formatSummaryStatus,
  getEmbeddingActionLabel,
  getTags,
  type MaterialDetail
} from './materialHelpers'

const props = defineProps<{
  modelValue: boolean
  detail: MaterialDetail | null
  detailId: number
  startPage?: number
  loading: boolean
  error: string
  isMobileViewport: boolean
  returnToHome: boolean
  returnToResources: boolean
  returnToAssistant?: boolean
  actionLoadingId: number | null
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  'close-request': []
  'page-change': [page: number]
  closed: []
  retry: [id: number]
  'open-cover': [material: MaterialDetail]
  parse: [id: number]
  summary: [id: number]
  quiz: [id: number]
  edit: [material: MaterialDetail]
  embedding: [material: MaterialDetail]
  retrieval: [material: MaterialDetail]
}>()

const { createNote, visible: noteVisible } = useNoteWorkspace()
const { setContext: setReaderContext, clearContext: clearReaderContext } = useReaderAssistantContext()
const userStore = useUserStore()
const materialReader = ref<HTMLElement>()
const readerStartPage = computed(() => props.startPage)
const readerTotalPages = ref(0)
const backLabel = computed(() => props.returnToAssistant ? '返回助手对话'
  : props.returnToHome || props.returnToResources ? '返回找资料' : '返回我的资料')
const readingProgress = ref(0)

watch([() => props.modelValue, () => props.detail?.id, () => props.detail?.documentUrl], () => {
  readerTotalPages.value = 0
})

watch(
  () => [props.modelValue, props.detail?.id, props.detail?.title, props.detail?.resourceId, props.detail?.description,
    readerStartPage.value, readerTotalPages.value] as const,
  ([open]) => {
    if (!open || !props.detail) {
      clearReaderContext()
      return
    }
    setReaderContext({
      source: 'material',
      materialId: props.detail.id,
      resourceId: props.detail.resourceId ?? undefined,
      title: props.detail.title,
      summary: props.detail.description || undefined,
      totalPages: readerTotalPages.value || undefined,
      jumpToPage: (page) => emit('page-change', page),
      currentPage: readerStartPage.value && readerStartPage.value > 0 ? readerStartPage.value : undefined
    })
  },
  { immediate: true }
)

onUnmounted(() => {
  clearReaderContext()
})

watch(
  () => props.detailId,
  () => {
    readingProgress.value = 0
  }
)

const documentUrl = computed(() => {
  const url = props.detail?.documentUrl
  return url && /^(?:\/open-books|\/api\/resources\/files)\/[a-z0-9-]+\/book\.pdf$/.test(url) ? url : undefined
})

const readableText = computed(() => {
  if (documentUrl.value) return ''
  const original = props.detail?.contentText
  if (original?.trim()) return original
  return (props.detail?.segments || [])
    .map((segment) => segment.contentText?.trim() || '')
    .filter(Boolean)
    .join('\n\n')
})

const allowNoteFocus = (event: Event) => {
  // ElDrawer keeps an internal focus trap even without trap-focus; allow both split panes to receive focus.
  if (noteVisible.value && window.matchMedia('(min-width: 1100px)').matches) event.stopImmediatePropagation()
}

const recordMaterialNote = () => {
  if (!props.detail) return
  const selection = window.getSelection()
  const selected =
    selection?.anchorNode &&
    selection.focusNode &&
    materialReader.value?.contains(selection.anchorNode) &&
    materialReader.value.contains(selection.focusNode)
      ? selection.toString().trim()
      : ''
  createNote({
    sourceType: 'MATERIAL',
    sourceId: props.detail.id,
    sourceTitle: props.detail.title,
    sourceExcerpt: selected.slice(0, 2000)
  })
}

const closeDetail = (done?: () => void) => {
  if (done) done()
  else emit('update:modelValue', false)
  emit('close-request')
}
</script>

<style scoped>
.material-note-button {
  display: grid;
  place-items: center;
  flex: 0 0 44px;
  width: 44px;
  height: 44px;
  padding: 0;
  border: 0;
  border-radius: 12px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
}
.material-note-button:hover {
  color: var(--brand);
  background: var(--brand-light);
}
.material-note-button:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 2px;
}
.material-reader-icon-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  flex: none;
  padding: 0;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
}
.material-reader-icon-btn:hover:not(:disabled) {
  background: rgb(0 0 0 / 6%);
  color: var(--text);
}
.material-reader-icon-btn:disabled {
  opacity: 0.4;
  cursor: default;
}
.material-reader-action {
  height: 30px;
  padding: 0 10px;
  border: 1px solid color-mix(in srgb, var(--brand) 42%, var(--line-strong));
  border-radius: 6px;
  background: var(--panel);
  color: var(--brand);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}
.material-reader-action:hover:not(:disabled) {
  border-color: var(--brand);
  background: var(--brand-light);
}
.material-reader-action:disabled {
  opacity: 0.5;
  cursor: default;
}
.material-detail-embedding-alert {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px 14px;
  padding: 10px 14px;
  border: 1px solid color-mix(in srgb, var(--red) 28%, var(--line));
  border-radius: 10px;
  background: color-mix(in srgb, var(--red) 6%, var(--panel));
  color: var(--text);
  font-size: 13px;
  line-height: 1.55;
}
.material-detail-embedding-alert__actions {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}
.resource-reader-assistant-slot {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
}
:global(:root .el-overlay.material-detail-overlay) {
  backdrop-filter: none;
  background-color: rgb(20 24 22 / 46%);
}
:global(:root .el-dialog.material-detail-dialog) {
  display: flex;
  flex-direction: column;
  height: min(88dvh, 880px);
  max-height: min(92dvh, 920px);
  padding: 0;
  border-radius: 18px;
  overflow: hidden;
  transition: none;
}
:global(body.note-split-open .el-dialog.material-detail-dialog) {
  transition:
    margin-right var(--duration) var(--ease-out),
    width var(--duration) var(--ease-out),
    max-width var(--duration) var(--ease-out);
}
:global(:root .el-dialog.material-detail-dialog.material-library-modal--book) {
  width: 100vw !important;
  max-width: 100vw;
  height: 100dvh;
  max-height: 100dvh;
  margin: 0 !important;
  border-radius: 0;
}
:global(:root .dialog-fade-enter-active .el-dialog.material-library-modal--book) {
  will-change: transform, opacity;
  animation: material-reader-in 0.24s cubic-bezier(0.22, 1, 0.36, 1) both;
}
:global(:root .dialog-fade-leave-active .el-dialog.material-library-modal--book) {
  will-change: transform, opacity;
  animation: material-reader-out 0.18s cubic-bezier(0.4, 0, 1, 1) both;
}
@keyframes material-reader-in {
  from {
    opacity: 0;
    transform: translate3d(0, 20px, 0);
  }
  to {
    opacity: 1;
    transform: translate3d(0, 0, 0);
  }
}
@keyframes material-reader-out {
  from {
    opacity: 1;
    transform: translate3d(0, 0, 0);
  }
  to {
    opacity: 0;
    transform: translate3d(0, -14px, 0);
  }
}
:global(:root .el-dialog__header.material-library-detail__header) {
  flex: none;
  margin: 0;
  padding: 8px 14px;
  border-bottom: 1px solid var(--line);
}
:global(:root .el-dialog.material-library-modal--pdf .el-dialog__header) {
  display: none;
}
:global(:root .el-dialog.material-detail-dialog .el-dialog__body) {
  flex: 1 1 auto;
  min-height: 0;
  padding: 0;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}
.material-library-detail--text-full {
  flex: 1 1 auto;
  min-height: 0;
  overflow-y: auto;
  padding: 24px clamp(20px, 5vw, 56px) 56px;
  background: var(--bg);
}
.material-library-detail--text-full > * {
  max-width: 960px;
  margin-inline: auto;
}
.material-library-detail__nav-end {
  display: inline-flex;
  align-items: center;
  justify-content: flex-end;
  gap: 4px;
}
@media (min-width: 1100px) {
  :global(body.note-split-open .el-dialog.material-detail-dialog) {
    margin-right: 460px !important;
    max-width: calc(100vw - 460px);
  }
  :global(body.note-split-open .el-dialog.material-detail-dialog.material-library-modal--book) {
    width: calc(100vw - 460px) !important;
    margin-left: 0 !important;
  }
}
@media (max-width: 760px) {
  :global(:root .el-dialog.material-detail-dialog) {
    width: 100vw !important;
    max-width: 100vw;
    height: 100dvh;
    max-height: 100dvh;
    margin: 0;
    border-radius: 0;
  }
  :global(:root .el-dialog.material-detail-dialog .el-dialog__body) {
    padding: 16px 16px 24px;
  }
}
.material-library-detail__navigation {
  display: grid;
  grid-template-columns: 44px minmax(0, 1fr) auto;
  align-items: center;
  width: 100%;
  gap: 8px;
}
.material-library-detail__title {
  margin: 0;
  overflow: hidden;
  color: var(--text);
  font-size: 16px;
  font-weight: 600;
  line-height: 1.45;
  text-align: center;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.material-library-detail__back {
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
  transition: background-color var(--duration-fast) ease, color var(--duration-fast) ease;
}
.material-library-detail__back:hover {
  background: var(--bg-secondary);
  color: var(--text);
}
.material-library-detail__back:active {
  background: var(--bg-secondary);
}
.material-library-detail__back:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 2px;
}
.material-detail-spinner {
  display: inline-block;
  flex: 0 0 auto;
  width: 18px;
  height: 18px;
  border: 2px solid var(--line);
  border-top-color: var(--brand);
  border-radius: 50%;
  animation: zx-spin 0.8s linear infinite;
}
.material-library-detail {
  min-width: 0;
}
.material-library-detail--book {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
}
.material-library-detail--book .material-library-detail__intro {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: center;
  gap: 8px 12px;
  flex: none;
  padding: 10px 12px;
  border-bottom: 1px solid var(--line);
}
.material-library-detail--book .material-library-detail__heading {
  grid-column: 1;
  grid-row: 1;
  gap: 10px;
  min-width: 0;
}
.material-library-detail--book .material-detail-cover {
  --resource-cover-width: 36px;
  padding: 4px;
}
.material-library-detail--book .material-library-detail__heading h2 {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  overflow: hidden;
  margin-top: 0;
  font-size: 16px;
  line-height: 1.5;
}
.material-library-detail--book .material-library-detail__study-actions {
  grid-column: 2;
  grid-row: 1;
  flex-wrap: nowrap;
  gap: 6px;
  margin: 0;
}
.material-library-detail--book .material-library-detail__action-label {
  display: none;
}
.material-library-detail--book .material-library-detail__study-actions .el-button[aria-label] {
  width: 44px;
  min-width: 44px;
  height: 44px;
  min-height: 44px;
  padding: 0;
}
.material-library-detail--book .material-library-detail__intro :deep(.el-alert) {
  grid-column: 1 / -1;
  margin: 0;
}
.material-library-detail__book {
  flex: 1;
  height: auto;
  min-height: 0;
}
.material-library-detail__progress {
  flex: none;
  margin: 0;
  padding: 3px 12px max(6px, env(safe-area-inset-bottom));
  color: var(--muted);
  font-size: 10px;
  line-height: 1.5;
  text-align: center;
}
.material-library-detail__loading {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 14px;
  min-height: 320px;
  color: var(--muted);
  font-size: 14px;
}
.material-library-detail__loading p {
  margin: 0;
}
.material-library-detail__heading {
  display: flex;
  align-items: center;
  gap: 14px;
}
.material-detail-cover {
  --resource-cover-width: 72px;
  position: relative;
  flex: 0 0 auto;
  display: block;
  padding: 0;
  border: 0;
  border-radius: 5px;
  background: none;
  cursor: pointer;
}
.material-detail-cover__edit {
  position: absolute;
  right: -5px;
  bottom: -5px;
  display: grid;
  place-items: center;
  width: 26px;
  height: 26px;
  border: 2px solid var(--panel);
  border-radius: 50%;
  background: var(--bg-secondary);
  color: var(--text-secondary);
}
.material-detail-cover:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 4px;
}
.material-library-detail__heading > div {
  min-width: 0;
}
.material-library-detail__brief {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin: 6px 0 0;
  color: var(--muted);
  font-size: 12px;
}
.material-library-detail__heading h2 {
  margin: 2px 0 0;
  color: var(--text);
  font-size: 20px;
  font-weight: 600;
  line-height: 1.45;
  overflow-wrap: anywhere;
}
.material-library-detail__meta {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px 20px;
  margin: 20px 0;
  padding: 16px 18px;
  border-radius: var(--radius);
  background: var(--bg);
}
.material-library-detail__meta div {
  min-width: 0;
}
.material-library-detail__meta dt {
  color: var(--muted);
  font-size: 12px;
}
.material-library-detail__meta dd {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin: 2px 0 0;
  color: var(--text);
  font-size: 14px;
  overflow-wrap: anywhere;
}
.material-library-detail__meta .material-library-detail__meta-wide {
  grid-column: 1 / -1;
}
.material-library-detail__meta dd.is-empty {
  color: var(--muted);
}
.material-library-detail__tools {
  margin-top: 24px;
  border-top: 1px solid var(--line);
}
.material-library-detail__tools > summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  min-height: 48px;
  color: var(--text-secondary);
  font-size: 14px;
  list-style: none;
  cursor: pointer;
}
.material-library-detail__tools > summary::-webkit-details-marker {
  display: none;
}
.material-library-detail__tools > summary:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 2px;
  border-radius: 4px;
}
.material-library-detail__tools[open] > summary > svg {
  transform: rotate(180deg);
}
.material-library-detail__study-actions {
  margin-top: 20px;
}
.material-library-detail :deep(.el-alert) {
  margin-block: 16px;
}
.material-library-detail__actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}
.material-library-detail__actions .el-button {
  margin: 0;
}
.material-library-detail__retrieval {
  margin-top: 20px;
  padding: 16px 18px;
  border: 1px solid var(--line);
  border-radius: var(--radius);
}
.material-library-detail__retrieval-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 4px 14px;
}
.material-library-detail__retrieval h3 {
  margin: 0;
  color: var(--text);
  font-size: 15px;
  font-weight: 600;
}
.material-library-detail__retrieval p {
  margin: 4px 0 14px;
  color: var(--muted);
  font-size: 13px;
}
.material-library-detail__retrieval a {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--brand);
  font-size: 13px;
  text-decoration: none;
}
.material-library-detail__retrieval a:hover {
  color: var(--brand-hover);
  text-decoration: underline;
  text-underline-offset: 3px;
}
.material-library-detail__body {
  margin-top: 24px;
}
.material-library-detail__body p {
  margin: 0;
  color: var(--text);
  font-size: 16px;
  line-height: 1.9;
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}
.material-library-detail__body p + p {
  margin-top: 1em;
}
.material-library-detail__empty {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 20px;
  padding: 20px;
  border: 1px dashed var(--line-strong);
  border-radius: var(--radius);
  color: var(--muted);
  font-size: 14px;
}
@media (max-width: 760px) {
  .material-library-detail__heading {
    align-items: flex-start;
  }
  .material-library-detail__heading h2 {
    margin-top: 0;
    font-size: 22px;
    line-height: 1.5;
  }
  .material-library-detail__study-actions {
    display: flex;
    gap: 10px;
    margin-top: 14px;
  }
  .material-library-detail .material-library-detail__study-actions .el-button[aria-label] {
    width: 44px;
    min-width: 44px;
    height: 44px;
    min-height: 44px;
    padding: 0;
    border: 1px solid var(--line);
    border-radius: 12px;
    background: color-mix(in srgb, var(--brand) 5%, var(--panel));
    color: var(--text-secondary);
  }
  .material-library-detail .material-library-detail__study-actions .el-button[aria-label]:hover:not(.is-disabled) {
    background: color-mix(in srgb, var(--brand) 10%, var(--panel));
  }
  .material-library-detail .material-library-detail__study-actions .el-button[aria-label].is-disabled {
    background: var(--bg-secondary);
    color: var(--muted);
    opacity: 0.45;
  }
  .material-library-detail__study-actions .material-library-detail__action-label {
    display: none;
  }
  .material-library-detail__meta {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    padding: 8px 0 16px;
    margin-block: 0 8px;
    gap: 14px;
    border: 0;
    border-radius: 0;
    background: transparent;
  }
  .material-library-detail__meta dd {
    margin-top: 4px;
    font-size: 13px;
    line-height: 1.7;
  }
  .material-library-detail__meta-wide dd {
    font-size: 13px;
    line-height: 1.7;
  }
  .material-library-detail__retrieval {
    margin-top: 20px;
    padding: 16px 0 0;
    border: 0;
    border-top: 1px solid var(--line);
    border-radius: 0;
  }
  .material-library-detail__retrieval h3 {
    font-size: 15px;
    line-height: 1.5;
  }
  .material-library-detail__retrieval p {
    margin-top: 8px;
    font-size: 14px;
    line-height: 1.85;
  }
}
@media (min-width: 761px) {
  .material-library-detail .material-library-detail__study-actions .el-button[aria-label] {
    width: 44px;
    min-width: 44px;
    height: 44px;
    padding: 0;
    border: 1px solid var(--line);
    border-radius: 12px;
    background: var(--bg-secondary);
    color: var(--text-secondary);
    box-shadow: none;
  }
  .material-library-detail .material-library-detail__study-actions .el-button[aria-label]:hover:not(.is-disabled) {
    background: var(--brand-light);
  }
  .material-library-detail__study-actions .material-library-detail__action-label {
    display: none;
  }
}
</style>
