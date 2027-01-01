<template>
  <el-dialog
    v-if="isReadingView"
    :model-value="visible"
    fullscreen
    align-center
    append-to-body
    modal-class="resource-source-overlay"
    class="resource-source-dialog resource-source-dialog--reading"
    header-class="resource-source-dialog__header"
    :show-close="false"
    :before-close="closeReader"
    @focusout.capture="allowNoteFocus"
    @keydown.tab.capture="allowNoteFocus"
    @closed="emit('closed')"
  >
    <div v-if="loading" class="resource-detail-loading" role="status" aria-label="正在加载资料">
      <span class="skeleton resource-skeleton-title" /><span class="skeleton resource-skeleton-line" /><span
        class="skeleton resource-skeleton-line"
      />
    </div>

    <PdfBookReader
      v-else-if="detail && documentUrl"
      :key="`${detail.id}-${detail.ocrStatus || ''}-${detail.contentLength || 0}`"
      :url="readerDocumentUrl"
      :resource-id="detail.id"
      :initial-page="readerPage"
      :prefer-original="foundationBookReading[documentUrl]?.preferOriginal"
      :source-credit="
        isOpenStaxBook ? { label: 'Access for free at openstax.org.', url: 'https://openstax.org/' } : undefined
      "
      :title="detail.title || ''"
      show-back
      @close="visible = false"
      @progress="readingProgress = $event"
      @page-change="readerPage = $event"
      @total-pages="readerTotalPages = $event"
    >
      <template #toolbar-end>
        <ResourceReaderActions
          :detail="detail"
          :is-admin-tab="isAdminTab"
          :importing-id="importingId"
          :bookmark-loading="bookmarkLoading"
          :reader-page="readerPage"
          :document-url="documentUrl"
          :reader-total-pages="readerTotalPages"
          @quick-study="forwardQuickStudy"
          @toggle-bookmark="emit('toggle-bookmark', $event)"
          @info="readerInfo = true"
        />
      </template>
    </PdfBookReader>

    <ResourceTextReader
      v-else-if="detail && hasInlineText"
      :key="detail.id"
      v-model:current-chapter-index="currentChapterIndex"
      :detail="detail"
      :chapters="chapters"
      :full-text-loading="fullTextLoading"
      :full-text-error="fullTextError"
      @close="closeReader"
      @reload="loadFullText"
    >
      <template #default="{ note }">
        <ResourceReaderActions
          :detail="detail"
          :is-admin-tab="isAdminTab"
          :importing-id="importingId"
          :bookmark-loading="bookmarkLoading"
          :reader-page="readerPage"
          :full-text-url="fullTextUrl"
          @note="note"
          @start-learning="emit('start-learning', $event)"
          @quick-study="forwardQuickStudy"
          @toggle-bookmark="emit('toggle-bookmark', $event)"
          @info="readerInfo = true"
        />
      </template>
    </ResourceTextReader>
  </el-dialog>

  <!-- 书内详情使用独立弹窗，底层阅读器保留当前画布、缩放及滚动位置。 -->
  <el-dialog
    v-if="!isReadingView || readerInfo"
    :model-value="visible"
    width="min(620px, 92vw)"
    align-center
    append-to-body
    modal-class="resource-source-overlay"
    class="resource-source-dialog"
    header-class="resource-source-dialog__header"
    :show-close="false"
    :before-close="closeInfo"
    @closed="!visible && emit('closed')"
  >
    <template #header="{ titleId }">
      <div class="resource-source-navigation">
        <span aria-hidden="true" />
        <h2 :id="titleId">资料详情</h2>
        <button
          type="button"
          class="resource-icon-button"
          aria-label="关闭资料详情"
          title="关闭"
          @click="closeInfo"
        >
          <AppIcon name="close" :size="20" />
        </button>
      </div>
    </template>
    <div v-if="loading" class="resource-detail-loading" role="status" aria-label="正在加载资料">
      <span class="skeleton resource-skeleton-title" /><span class="skeleton resource-skeleton-line" />
    </div>
    <EmptyState v-else-if="error || !detail" class="resource-empty" variant="error" title="暂时无法加载资料">
      <el-button v-if="targetId" class="resource-soft-button" @click="emit('reload', targetId)">重新加载</el-button>
    </EmptyState>
    <div
      v-else-if="detail"
      class="resource-detail"
      :data-ai-source-title="detail.title"
      :data-ai-source-id="detail.id"
      data-ai-source-type="resource"
    >
      <h3>{{ detail.title }}</h3>
      <p v-if="detail.summary" class="resource-detail__summary">{{ detail.summary }}</p>
      <dl class="resource-attribution">
        <div v-if="detail.isbn">
          <dt>ISBN</dt>
          <dd>{{ detail.isbn }}</dd>
        </div>
        <div v-if="detail.publisher">
          <dt>出版</dt>
          <dd>
            {{ detail.publisher }}<template v-if="detail.publicationYear"> · {{ detail.publicationYear }}</template>
          </dd>
        </div>
        <div v-if="detail.educationLevel">
          <dt>层次</dt>
          <dd>{{ detail.educationLevel }}</dd>
        </div>
        <div v-if="detail.coverageNote">
          <dt>范围</dt>
          <dd>{{ detail.coverageNote }}</dd>
        </div>
        <div>
          <dt>作者</dt>
          <dd>{{ detail.author || '未注明' }}</dd>
        </div>
        <div v-if="typeof detail.viewCount === 'number' || typeof detail.bookmarkCount === 'number'">
          <dt>热度</dt>
          <dd>浏览 {{ detail.viewCount ?? 0 }} 次 · {{ detail.bookmarkCount ?? 0 }} 人收藏</dd>
        </div>
        <div>
          <dt>{{ detail.licenseCode === 'LINK_ONLY' ? '获取' : '许可' }}</dt>
          <dd>
            {{
              detail.accessMode === 'CATALOG_ONLY'
                ? '书目信息，全文获取以出版社说明为准'
                : formatLicenseLabel(detail.licenseCode)
            }}
          </dd>
        </div>
      </dl>
      <div
        v-if="showOcrBanner"
        class="resource-ocr-banner"
        :class="`resource-ocr-banner--${String(detail.ocrStatus || '').toLowerCase()}`"
        role="status"
      >
        <div class="resource-ocr-banner__head">
          <strong>{{ ocrStatusTitle }}</strong>
        </div>
        <p>{{ ocrStatusDetail }}</p>
      </div>
      <div class="resource-license-note">
        <p v-if="detail.licenseNote">{{ detail.licenseNote }}</p>
        <p v-else>{{ detail.resourceType === 'INTERNAL' ? '站内托管教材，支持直接在线阅读与知识库检索。' : '仅在原站阅读。' }}</p>
        <a
          v-if="allowHttpsUrl(detail.licenseUrl)"
          :href="allowHttpsUrl(detail.licenseUrl)"
          target="_blank"
          rel="noopener noreferrer"
          >查看许可 <AppIcon name="arrow-up-right" :size="14"
        /></a>
      </div>
      <details
        v-if="isAdminTab && isAdmin && detail.resourceType === 'INTERNAL' && detail.contentText"
        class="resource-admin-content"
      >
        <summary>查看内容 <AppIcon name="chevron-down" :size="16" /></summary>
        <p>{{ detail.contentText }}</p>
      </details>
    </div>

    <template v-if="detail && !loading" #footer>
      <div class="resource-detail-actions">
        <el-button
          v-if="isAdmin"
          class="resource-soft-button"
          :disabled="statusLoading || deleteLoading"
          @click="emit('edit', detail)"
          >编辑信息</el-button
        >
        <el-button
          v-if="isAdmin && canRunHostedPdfOcr"
          class="resource-soft-button"
          :loading="ocrLoading || isOcrInProgress"
          :disabled="ocrLoading || isOcrInProgress"
          @click="emit('trigger-ocr', detail)"
          >{{ isOcrInProgress ? '后台 OCR 识别中…' : detail.ocrStatus === 'COMPLETED' ? '重新执行 OCR' : '执行 OCR 识别' }}</el-button
        >
        <el-button
          v-if="isAdminTab && isAdmin"
          class="resource-soft-button"
          :loading="statusLoading"
          :disabled="statusLoading || deleteLoading"
          @click="emit('change-status', detail, detail.status === 'PUBLISHED' ? 'WITHDRAWN' : 'PUBLISHED')"
          >{{ detail.status === 'PUBLISHED' ? '下架' : '上架' }}</el-button
        >
        <el-button
          v-if="isAdmin && detail.resourceKind === 'EXERCISE_SET'"
          class="resource-soft-button"
          :disabled="statusLoading || deleteLoading || ocrLoading"
          @click="emit('clear-question-cache', detail)"
          >清除共享原题缓存</el-button
        >
        <el-button
          v-if="isAdmin"
          type="danger"
          plain
          :loading="deleteLoading"
          :disabled="statusLoading || deleteLoading || ocrLoading"
          @click="emit('delete', detail)"
          >删除资源</el-button
        >
        <el-button
          v-if="
            !isAdminTab &&
            detail.resourceType === 'INTERNAL' &&
            detail.status === 'PUBLISHED' &&
            detail.resourceKind === 'EXERCISE_SET'
          "
          type="primary"
          :loading="importingId === detail.id"
          :disabled="importingId !== null"
          @click="emit('quick-study', detail, 'extract', readerPage)"
          >转为在线题集</el-button
        >
        <template v-if="!isAdminTab && detail.resourceType !== 'INTERNAL'">
          <a
            v-if="allowHttpsUrl(detail.sourceUrl) && detail.status === 'PUBLISHED'"
            class="resource-link-button"
            :href="allowHttpsUrl(detail.sourceUrl)"
            target="_blank"
            rel="noopener noreferrer"
            >{{ formatReadingLabel(detail) }} <AppIcon name="arrow-up-right" :size="15"
          /></a>
          <el-button v-else class="resource-soft-button" disabled>暂不可用</el-button>
        </template>

        <a
          v-if="
            !isAdminTab &&
            detail.accessMode !== 'CATALOG_ONLY' &&
            detail.status === 'PUBLISHED' &&
            (documentUrl || allowHttpsUrl(detail.downloadUrl))
          "
          class="resource-download-link resource-icon-button"
          :aria-label="documentUrl ? '下载完整 PDF' : '获取完整文件'"
          :title="documentUrl ? '下载完整 PDF' : '获取完整文件'"
          :href="documentUrl || allowHttpsUrl(detail.downloadUrl)"
          :download="documentUrl ? `${detail.title}.pdf` : undefined"
          target="_blank"
          rel="noopener noreferrer"
        >
          <svg
            width="21"
            height="21"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="1.7"
            stroke-linecap="round"
            stroke-linejoin="round"
            aria-hidden="true"
          >
            <path d="M12 3v12m-4-4 4 4 4-4M5 15v5h14v-5" />
          </svg>
        </a>
        <button
          v-if="!isAdminTab"
          type="button"
          class="resource-icon-button resource-bookmark"
          :class="{ 'is-active': detail.bookmarked }"
          :aria-label="detail.bookmarked ? '取消收藏' : '收藏'"
          :title="detail.bookmarked ? '取消收藏（保留已导入资料）' : '收藏'"
          :aria-pressed="detail.bookmarked"
          :aria-busy="bookmarkLoading"
          :disabled="bookmarkLoading"
          @click="emit('toggle-bookmark', detail)"
        >
          <svg
            width="21"
            height="21"
            viewBox="0 0 24 24"
            :fill="detail.bookmarked ? 'currentColor' : 'none'"
            stroke="currentColor"
            stroke-width="1.8"
            stroke-linecap="round"
            stroke-linejoin="round"
            aria-hidden="true"
          >
            <path
              d="M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78z"
            />
          </svg>
        </button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, onUnmounted, watch } from 'vue'
import type { ResourceStatus, ResourceVO } from '@/api/modules/resource'
import AppIcon from '@/components/AppIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import PdfBookReader from './PdfBookReader.vue'
import ResourceTextReader from './ResourceTextReader.vue'
import ResourceReaderActions from './ResourceReaderActions.vue'
import { useResourceReader } from './useResourceReader'
import { foundationBookReading } from '@/config/foundationBookReading'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'
import { allowHttpsUrl, formatLicenseLabel, formatReadingLabel } from './resourceHelpers'

const ROOT_SCROLL_LOCK_CLASS = 'resource-reader-scroll-lock'

const props = defineProps<{
  modelValue: boolean
  detail: ResourceVO | null
  targetId: number | null
  loading: boolean
  error: boolean
  startPage?: number
  initialInfo?: boolean
  isAdminTab: boolean
  isAdmin: boolean
  importingId: number | null
  bookmarkLoading: boolean
  statusLoading: boolean
  ocrLoading?: boolean
  deleteLoading?: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  'update:startPage': [page: number | undefined]
  closed: []
  reload: [id: number]
  'start-learning': [item: ResourceVO]
  'quick-study': [item: ResourceVO, target: 'summary' | 'quiz' | 'extract', currentPage?: number]
  'toggle-bookmark': [item: ResourceVO]
  'change-status': [item: ResourceVO, status: ResourceStatus]
  'trigger-ocr': [item: ResourceVO]
  edit: [item: ResourceVO]
  delete: [item: ResourceVO]
  'clear-question-cache': [item: ResourceVO]
}>()

const canRunHostedPdfOcr = computed(() =>
  Boolean(props.detail?.documentUrl && /^\/api\/resources\/files\/[a-z0-9-]+\/book\.pdf$/i.test(props.detail.documentUrl))
)
const isOcrInProgress = computed(
  () => props.detail?.ocrStatus === 'PENDING' || props.detail?.ocrStatus === 'PROCESSING'
)
const showOcrBanner = computed(() => {
  const status = props.detail?.ocrStatus
  if (!status || status === 'NOT_NEEDED') return false
  return status !== 'COMPLETED' || props.isAdmin
})
const ocrStatusTitle = computed(() => {
  switch (props.detail?.ocrStatus) {
    case 'PENDING':
      return '扫描版 PDF · 已排入后台 OCR 队列'
    case 'PROCESSING':
      return '扫描版 PDF · 后台正在自动识别文字层'
    case 'COMPLETED':
      return '本地 OCR 已完成（双层可搜索 PDF）'
    case 'FAILED':
      return '本地 OCR 未完成'
    default:
      return ''
  }
})
const ocrStatusDetail = computed(() => {
  if (props.isAdmin && props.detail?.ocrMessage) return props.detail.ocrMessage
  if (props.detail?.ocrStatus === 'FAILED') return '仍可阅读和收藏，若无法导入，请待文字识别完成后重试。'
  if (isOcrInProgress.value) {
    return '后台正在将该扫描版 PDF 转为双层可搜索 PDF，完成后将自动解锁划词问 AI、全文搜索、总结与出题。'
  }
  return ''
})

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const readerPage = computed({
  get: () => props.startPage,
  set: (value: number | undefined) => emit('update:startPage', value)
})

const readerInfo = defineModel<boolean>('readerInfo', { default: false })
const { visible: noteVisible } = useNoteWorkspace()
const {
  readingProgress, readerTotalPages, documentUrl, readerDocumentUrl, isOpenStaxBook,
  fullTextUrl, hasInlineText, isReadingView, chapters, currentChapterIndex,
  fullTextLoading, fullTextError, loadFullText
} = useResourceReader(props, visible, readerPage)

const forwardQuickStudy = (item: ResourceVO, target: 'summary' | 'quiz' | 'extract', page?: number) => {
  emit('quick-study', item, target, page)
}

const closeReader = () => { visible.value = false }
const closeInfo = () => {
  if (isReadingView.value) readerInfo.value = false
  else closeReader()
}

const allowNoteFocus = (event: Event) => {
  if (noteVisible.value && window.matchMedia('(min-width: 1100px)').matches) event.stopImmediatePropagation()
}

watch([visible, isReadingView], ([isOpen, reading]) => {
  document.documentElement.classList.toggle(ROOT_SCROLL_LOCK_CLASS, Boolean(isOpen && reading))
}, { immediate: true })

onUnmounted(() => {
  document.documentElement.classList.remove(ROOT_SCROLL_LOCK_CLASS)
})
</script>

<style scoped src="./resource-reader-states.css"></style>
<style scoped>
.resource-download-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  min-height: 44px;
  padding: 0 6px;
  color: var(--blue);
  font-size: 13px;
  text-decoration: none;
}
.resource-ocr-banner {
  margin-top: 12px;
  padding: 10px 12px;
  border-radius: 10px;
  border: 1px solid var(--line);
  background: var(--bg);
  font-size: 12.5px;
  line-height: 1.5;
}
.resource-ocr-banner__head {
  margin-bottom: 2px;
  color: var(--text);
}
.resource-ocr-banner p {
  margin: 0;
  color: var(--text-secondary);
}
.resource-ocr-banner--pending,
.resource-ocr-banner--processing {
  border-color: color-mix(in srgb, var(--brand, #2563eb) 32%, var(--line));
  background: color-mix(in srgb, var(--brand, #2563eb) 7%, var(--bg));
}
.resource-ocr-banner--completed {
  border-color: color-mix(in srgb, #16a34a 30%, var(--line));
  background: color-mix(in srgb, #16a34a 7%, var(--bg));
}
.resource-ocr-banner--failed {
  border-color: color-mix(in srgb, #ef4444 35%, var(--line));
  background: color-mix(in srgb, #ef4444 7%, var(--bg));
}
.resource-icon-button {
  display: inline-flex;
  flex: 0 0 44px;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  padding: 0;
  border: 0;
  border-radius: 12px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
}
.resource-icon-button:hover:not(:disabled) {
  background: var(--bg-secondary);
}
.resource-icon-button:disabled {
  opacity: 0.45;
  cursor: default;
}
.resource-bookmark.is-active {
  color: #ef4444;
}
.resource-link-button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  min-height: 44px;
  padding: 0 16px;
  border-radius: 10px;
  background: var(--blue-soft);
  color: var(--blue);
  font-size: 13px;
  text-decoration: none;
  white-space: nowrap;
}
.resource-link-button:hover {
  background: color-mix(in srgb, var(--blue) 15%, var(--panel));
}
.resource-source-dialog button:focus-visible,
.resource-link-button:focus-visible,
.resource-attribution a:focus-visible,
.resource-license-note a:focus-visible {
  outline: 2px solid var(--blue);
  outline-offset: 2px;
}
:global(:root .el-overlay.resource-source-overlay) {
  backdrop-filter: none;
  background-color: rgb(15 23 42 / 48%);
}
:global(:root .el-dialog.resource-source-dialog) {
  display: flex;
  flex-direction: column;
  max-width: calc(100vw - 24px);
  max-height: min(94dvh, 960px);
  padding: 0;
  border-radius: 16px;
  overflow: hidden;
  transition: none;
}
:global(body.note-split-open .el-dialog.resource-source-dialog) {
  transition:
    margin-right var(--duration) var(--ease-out),
    width var(--duration) var(--ease-out),
    max-width var(--duration) var(--ease-out);
}
:global(:root .el-dialog.resource-source-dialog--reading) {
  width: 100vw !important;
  max-width: 100vw;
  height: 100dvh;
  max-height: 100dvh;
  margin: 0 !important;
  border-radius: 0;
}
:global(:root .dialog-fade-enter-active .el-dialog.resource-source-dialog--reading) {
  will-change: transform, opacity;
  animation: reader-stage-in 0.24s cubic-bezier(0.22, 1, 0.36, 1) both;
}
:global(:root .dialog-fade-leave-active .el-dialog.resource-source-dialog--reading) {
  will-change: transform, opacity;
  animation: reader-stage-out 0.18s cubic-bezier(0.4, 0, 1, 1) both;
}
@keyframes reader-stage-in {
  from {
    opacity: 0;
    transform: translate3d(0, 20px, 0);
  }
  to {
    opacity: 1;
    transform: translate3d(0, 0, 0);
  }
}
@keyframes reader-stage-out {
  from {
    opacity: 1;
    transform: translate3d(0, 0, 0);
  }
  to {
    opacity: 0;
    transform: translate3d(0, -14px, 0);
  }
}
:global(:root .el-dialog__header.resource-source-dialog__header) {
  flex: none;
  padding: 6px 12px;
  margin-right: 0;
  border-bottom: 1px solid var(--line);
}
:global(:root .el-dialog.resource-source-dialog--reading .el-dialog__header) {
  display: none;
}
:global(:root .el-dialog.resource-source-dialog .el-dialog__body) {
  flex: 1 1 auto;
  min-height: 0;
  padding: 20px 24px;
  overflow: auto;
}
:global(:root .el-dialog.resource-source-dialog--reading .el-dialog__body) {
  display: flex;
  flex-direction: column;
  padding: 0;
  overflow: hidden;
}
:global(:root .el-dialog.resource-source-dialog .el-dialog__footer) {
  flex: none;
  padding: 10px 18px max(10px, env(safe-area-inset-bottom));
  border-top: 1px solid var(--line);
}
:global(:root .el-dialog.resource-source-dialog--reading .el-dialog__footer) {
  display: none;
}
@media (min-width: 1100px) {
  :global(body.note-split-open .el-dialog.resource-source-dialog) {
    margin-right: 460px !important;
    max-width: calc(100vw - 460px);
  }
  :global(body.note-split-open .el-dialog.resource-source-dialog--reading) {
    width: calc(100vw - 460px) !important;
    margin-left: 0 !important;
  }
}
@media (max-width: 760px) {
  :global(:root .el-dialog.resource-source-dialog) {
    width: 100vw !important;
    max-width: 100vw;
    height: 100dvh;
    max-height: 100dvh;
    margin: 0;
    border-radius: 0;
  }
}
:global(html.resource-reader-scroll-lock) {
  overflow: hidden;
  scrollbar-gutter: auto;
}
.resource-source-navigation {
  display: grid;
  grid-template-columns: 44px minmax(0, 1fr) 44px;
  align-items: center;
  width: 100%;
}
.resource-source-navigation h2 {
  min-width: 0;
  margin: 0;
  color: var(--text);
  font-size: 18px;
  font-weight: 600;
  text-align: center;
}
.resource-source-navigation .resource-icon-button {
  color: var(--text);
}
.resource-detail-loading {
  display: grid;
  gap: 20px;
  padding-top: 10px;
}
.resource-detail h3 {
  margin: 0 0 12px;
  color: var(--text);
  font-size: 19px;
  line-height: 1.7;
  overflow-wrap: anywhere;
}
.resource-detail__summary {
  margin: 0 0 24px;
  color: var(--text-secondary);
  font-size: 14px;
  line-height: 1.85;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.resource-attribution {
  display: grid;
  gap: 18px;
  margin: 0;
}
.resource-attribution > div {
  display: grid;
  grid-template-columns: 42px minmax(0, 1fr);
  gap: 14px;
  font-size: 14px;
  line-height: 1.75;
}
.resource-attribution dt {
  color: var(--muted);
}
.resource-attribution dd {
  margin: 0;
  color: var(--text);
  overflow-wrap: anywhere;
}
.resource-attribution a,
.resource-license-note a {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  min-height: 44px;
  margin-block: -9px;
  color: var(--blue);
  text-decoration: none;
}
.resource-license-note {
  margin-top: 24px;
  padding: 16px;
  border-radius: 12px;
  background: var(--bg);
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.8;
  overflow-wrap: anywhere;
}
.resource-license-note p {
  margin: 0;
  white-space: pre-wrap;
}
.resource-license-note p + p {
  margin-top: 8px;
}
.resource-license-note a {
  margin-top: 4px;
}
.resource-detail-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  max-width: 640px;
  margin-inline: auto;
}
.resource-detail-actions > .resource-soft-button,
.resource-detail-actions > .resource-link-button {
  flex: 1;
}
.resource-admin-content {
  margin-top: 20px;
  border-top: 1px solid var(--line);
}
.resource-admin-content summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: 48px;
  color: var(--text-secondary);
  font-size: 14px;
  list-style: none;
  cursor: pointer;
}
.resource-admin-content summary::-webkit-details-marker {
  display: none;
}
.resource-admin-content summary:focus-visible {
  outline: 2px solid var(--blue);
  outline-offset: 2px;
}
.resource-admin-content[open] summary :deep(.app-icon) {
  transform: rotate(180deg);
}
.resource-admin-content p {
  margin: 0;
  color: var(--text-secondary);
  font-size: 14px;
  line-height: 1.85;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
@media (max-width: 760px) {
  .resource-detail h3 {
    font-size: 17px;
  }
}
</style>
