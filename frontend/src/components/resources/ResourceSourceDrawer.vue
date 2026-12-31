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
        <button
          v-if="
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
          @command="(cmd: string) => handleQuickStudyCommand(cmd, detail!)"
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
                v-if="detail.resourceKind === 'EXERCISE_SET'"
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
          v-if="
            !isAdminTab &&
            detail.accessMode !== 'CATALOG_ONLY' &&
            detail.status === 'PUBLISHED' &&
            (documentUrl || allowHttpsUrl(detail.downloadUrl))
          "
          class="reader-action-btn"
          :aria-label="documentUrl ? '下载完整 PDF' : '获取完整文件'"
          :title="documentUrl ? '下载完整 PDF' : '获取完整文件'"
          :href="documentUrl || allowHttpsUrl(detail.downloadUrl)"
          :download="documentUrl ? `${detail.title}.pdf` : undefined"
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
              d="M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78z"
            />
          </svg>
        </button>

        <span class="resource-reader-assistant-slot" />

        <button
          type="button"
          class="reader-action-btn"
          aria-label="查看资料详情"
          title="查看资料详情"
          @click="readerInfo = true"
        >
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
    </PdfBookReader>

    <!-- 站内全文/Markdown 沉浸式阅读器（支持大体积完整典籍按章节流畅翻阅，不跳外链） -->
    <div v-else-if="detail && hasInlineText" ref="textReaderRef" class="resource-text-reader">
      <header class="resource-text-reader__bar">
        <div class="resource-text-reader__left">
          <button
            type="button"
            class="reader-action-btn"
            aria-label="返回资源列表"
            title="返回资源列表"
            @click="visible = false"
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

          <el-dropdown
            v-if="!isAdminTab && detail.resourceType === 'INTERNAL' && detail.status === 'PUBLISHED'"
            trigger="click"
            placement="bottom-end"
            :disabled="importingId !== null"
            @command="(cmd: string) => handleQuickStudyCommand(cmd, detail!)"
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
            @click="recordResourceNote"
          >
            <MobileIcon name="pencil" :size="18" />
          </button>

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
              stroke-linejoin="round"
              aria-hidden="true"
            >
              <path d="M6 3.5h12v17l-6-4-6 4v-17Z" />
            </svg>
          </button>

          <span class="resource-reader-assistant-slot" />

          <button
            type="button"
            class="reader-action-btn"
            aria-label="查看资料详情"
            title="查看资料详情"
            @click="readerInfo = true"
          >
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
              <button
                type="button"
                :class="{ 'is-active': idx === currentChapterIndex }"
                @click="selectChapter(idx)"
              >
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
            <el-button class="resource-soft-button" @click="loadFullText">重新加载</el-button>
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
              <span>当前：<strong>{{ activeChapter?.title }}</strong></span>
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
import { computed, onUnmounted, ref, watch } from 'vue'
import type { ResourceStatus, ResourceVO } from '@/api/modules/resource'
import AppIcon from '@/components/AppIcon.vue'
import MobileIcon from '@/components/MobileIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import LearningNoteContent from '@/components/LearningNoteContent.vue'
import PdfBookReader from './PdfBookReader.vue'
import ResourceCover from './ResourceCover.vue'
import { foundationBookReading } from '@/config/foundationBookReading'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'
import { useLoginPrompt } from '@/composables/useLoginPrompt'
import { useRecentReading } from '@/composables/useRecentReading'
import { useReaderAssistantContext } from '@/composables/useReaderAssistantContext'
import { readStorage } from '@/utils/storage'
import {
  allowHttpsUrl,
  formatLicenseLabel,
  formatReadingLabel,
  formatResourceVolume,
  isOpenStaxSourceUrl,
  resolveOpenBookPdfUrl,
  resolveOpenBookTextUrl,
  splitTextIntoChapters
} from './resourceHelpers'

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
const closeReader = () => { visible.value = false }
const closeInfo = () => {
  if (isReadingView.value) readerInfo.value = false
  else closeReader()
}
const readingProgress = ref(0)
const readerTotalPages = ref(0)
const textReaderRef = ref<HTMLElement>()
const textScrollRef = ref<HTMLElement>()
const fullTextBody = ref('')
const fullTextLoading = ref(false)
const fullTextError = ref(false)
const usingTextPreview = ref(false)
const currentChapterIndex = ref(0)
const tocOpen = ref(false)
let fullTextAbort: AbortController | null = null
const { createNote, visible: noteVisible } = useNoteWorkspace()
const history = useRecentReading()
let readingOwner = history.owner
const { setContext: setReaderContext, clearContext: clearReaderContext } = useReaderAssistantContext()

const allowNoteFocus = (event: Event) => {
  if (noteVisible.value && window.matchMedia('(min-width: 1100px)').matches) event.stopImmediatePropagation()
}

const documentUrl = computed(() => resolveOpenBookPdfUrl(props.detail?.documentUrl))
const readerDocumentUrl = computed(() => {
  const url = documentUrl.value
  if (!url) return ''
  if (url.startsWith('/api/resources/files/')) {
    const version = `${props.detail?.ocrStatus || 'none'}-${props.detail?.contentLength || 0}`
    return `${url}?v=${encodeURIComponent(version)}`
  }
  return url
})
const fullTextUrl = computed(() => resolveOpenBookTextUrl(props.detail?.documentUrl))
const hasInlineText = computed(() =>
  Boolean(
    !documentUrl.value &&
      props.detail?.resourceType === 'INTERNAL' &&
      (fullTextUrl.value || props.detail?.contentText?.trim())
  )
)
const canReadInline = computed(() => Boolean(documentUrl.value || hasInlineText.value))
const isOpenStaxBook = computed(() => isOpenStaxSourceUrl(props.detail?.sourceUrl))
const isReadingView = computed(() => {
  if (props.initialInfo) return false
  if (props.error) return false
  // 正在从列表点击直接打开阅读时，加载期间也保持全屏阅读态，不先闪出居中小弹窗。
  if (props.loading && !props.initialInfo) return true
  return Boolean(props.detail && canReadInline.value)
})
const volumeLabel = computed(() => (props.detail ? formatResourceVolume(props.detail)?.label || '' : ''))
const activeTextSource = computed(() => (fullTextUrl.value ? fullTextBody.value : props.detail?.contentText || ''))
const chapters = computed(() => splitTextIntoChapters(activeTextSource.value))
const activeChapter = computed(() => chapters.value[currentChapterIndex.value] ?? chapters.value[0])

const selectChapter = (index: number) => {
  if (index < 0 || index >= chapters.value.length) return
  currentChapterIndex.value = index
  if (window.innerWidth <= 960) tocOpen.value = false
  if (textScrollRef.value) textScrollRef.value.scrollTop = 0
}

const loadFullText = async () => {
  fullTextAbort?.abort()
  fullTextAbort = null
  const url = fullTextUrl.value
  if (!url || !props.modelValue) {
    fullTextBody.value = ''
    fullTextLoading.value = false
    fullTextError.value = false
    return
  }
  const controller = new AbortController()
  fullTextAbort = controller
  fullTextLoading.value = true
  fullTextError.value = false
  usingTextPreview.value = false
  fullTextBody.value = ''
  currentChapterIndex.value = 0
  try {
    const resp = await fetch(url, { signal: controller.signal })
    if (!resp.ok) throw new Error(`HTTP ${resp.status}`)
    const text = await resp.text()
    if (controller.signal.aborted) return
    if (!text.trim()) throw new Error('全文为空')
    fullTextBody.value = text
  } catch {
    if (!controller.signal.aborted) {
      if (props.detail?.contentText?.trim()) {
        usingTextPreview.value = true
        fullTextBody.value = props.detail.contentText
      } else {
        fullTextError.value = true
      }
    }
  } finally {
    if (!controller.signal.aborted) fullTextLoading.value = false
  }
}

watch(
  [() => props.modelValue, fullTextUrl, () => props.detail?.id],
  ([open, url]) => {
    readingOwner = history.owner
    usingTextPreview.value = false
    currentChapterIndex.value = 0
    readerTotalPages.value = 0
    tocOpen.value = false
    if (open && url) {
      void loadFullText()
    } else {
      fullTextAbort?.abort()
      fullTextBody.value = ''
      fullTextLoading.value = false
      fullTextError.value = false
    }
  },
  { immediate: true }
)

watch(() => history.owner, () => {
  if (!visible.value) return
  fullTextAbort?.abort()
  readerPage.value = undefined
  visible.value = false
}, { flush: 'sync' })

// 先等全文分章完成再恢复。取到的节选不代表原始全文，不能用它覆盖原进度。
watch(
  [visible, () => props.detail?.id, chapters, fullTextLoading, () => props.loading],
  ([open, id, list, fetching, loading]) => {
    if (!open || !id || !hasInlineText.value || fetching || loading || !list.length || usingTextPreview.value) return
    const chapter = props.isAdminTab ? 1 : history.readPosition(id) ?? 1
    selectChapter(Math.min(list.length, chapter) - 1)
  },
  { immediate: true }
)

watch(
  [visible, () => props.detail?.id, isReadingView, readerPage, readerTotalPages, readingProgress,
    currentChapterIndex, () => chapters.value.length, fullTextLoading, () => props.loading],
  ([open, id, reading, page, totalPages, progress, chapterIdx, chapterCount, fetching, loading]) => {
    const item = props.detail
    if (!open || !id || !reading || !item || props.isAdminTab || loading || readingOwner !== history.owner) return
    const info = {
      resourceId: id, title: item.title, subject: item.subject,
      coverUrl: item.coverUrl ?? undefined, resourceKind: item.resourceKind
    }
    if (documentUrl.value && totalPages > 0) {
      history.recordRecentReading({
        ...info,
        currentPage: Math.min(totalPages, page || history.readPosition(documentUrl.value) || 1),
        totalPages,
        percent: progress
      })
    } else if (hasInlineText.value && !fetching && chapterCount && !usingTextPreview.value) {
      history.recordRecentReading({
        ...info,
        currentChapter: chapterIdx + 1,
        totalChapters: chapterCount,
        percent: chapterCount > 1 ? ((chapterIdx + 1) / chapterCount) * 100 : 0
      })
    }
  },
  { immediate: true, flush: 'post' }
)

const { openLoginPrompt } = useLoginPrompt()

const handleQuickStudyCommand = (command: string, item: ResourceVO) => {
  if (command === 'summary' || command === 'quiz') {
    emit('quick-study', item, command, readerPage.value)
  } else if (command === 'extract') {
    emit('quick-study', item, 'extract', readerPage.value)
  }
}

const recordResourceNote = () => {
  if (!props.detail) return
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

watch(
  [() => props.modelValue, () => props.targetId],
  () => { readingProgress.value = 0 },
  { immediate: true }
)

watch(
  () =>
    [
      props.modelValue,
      isReadingView.value,
      props.isAdminTab,
      props.detail?.id,
      props.detail?.materialId,
      props.detail?.ocrStatus,
      props.detail?.documentUrl,
      props.detail?.title,
      props.detail?.subject,
      props.detail?.author,
      props.detail?.summary,
      props.detail?.resourceType,
      props.detail?.status,
      readerPage.value,
      readerTotalPages.value,
      activeChapter.value?.title
    ] as const,
  ([open, reading, adminTab]) => {
    if (!open || !reading || adminTab || !props.detail) {
      clearReaderContext()
      return
    }
    setReaderContext({
      source: 'resource',
      resourceId: props.detail.id,
      // 旧 PDF 即使已有资料 ID 也需要经幂等导入确认 OCR 与页码，避免向助手绑定占位副本。
      materialId: documentUrl.value ? undefined : props.detail.materialId ?? undefined,
      linkedMaterialId: props.detail.materialId ?? undefined,
      title: props.detail.title,
      subject: props.detail.subject,
      author: props.detail.author,
      summary: props.detail.summary,
      currentPage: readerPage.value && readerPage.value > 0 ? readerPage.value : undefined,
      totalPages: readerTotalPages.value > 0 ? readerTotalPages.value : undefined,
      jumpToPage: (page) => { readerPage.value = page },
      chapterTitle: hasInlineText.value && chapters.value.length > 1 ? activeChapter.value?.title : undefined,
      importable: props.detail.resourceType === 'INTERNAL' && props.detail.status === 'PUBLISHED'
    })
  },
  { immediate: true }
)

watch([visible, isReadingView], ([isOpen, reading]) => {
  document.documentElement.classList.toggle(ROOT_SCROLL_LOCK_CLASS, Boolean(isOpen && reading))
}, { immediate: true })

onUnmounted(() => {
  clearReaderContext()
  fullTextAbort?.abort()
  document.documentElement.classList.remove(ROOT_SCROLL_LOCK_CLASS)
})
</script>

<style scoped>
.reader-action-btn {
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
  text-decoration: none;
  cursor: pointer;
}
.reader-action-btn:hover:not(:disabled) {
  background: rgb(0 0 0 / 6%);
  color: var(--text);
}
.reader-action-btn:disabled {
  opacity: 0.45;
  cursor: default;
}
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
:root .el-button.resource-soft-button {
  --el-button-text-color: var(--blue);
  --el-button-bg-color: var(--blue-soft);
  --el-button-border-color: transparent;
  --el-button-hover-text-color: var(--blue);
  --el-button-hover-bg-color: color-mix(in srgb, var(--blue) 15%, var(--panel));
  --el-button-hover-border-color: transparent;
  --el-button-active-text-color: var(--blue);
  --el-button-active-bg-color: color-mix(in srgb, var(--blue) 20%, var(--panel));
  --el-button-active-border-color: transparent;
  height: 44px;
  min-height: 44px;
  margin: 0;
  padding-inline: 16px;
  border-radius: 10px;
  font-size: 13px;
  box-shadow: none;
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
.resource-skeleton-title {
  display: block;
  width: 70%;
  height: 20px;
}
.resource-skeleton-line {
  display: block;
  width: 94%;
  height: 13px;
}
.resource-empty :deep(.empty-state__icon) {
  background: var(--panel);
  color: var(--text-secondary);
  border: 1px solid var(--line);
  box-shadow: var(--shadow-sm);
}
.resource-empty :deep(.empty-state__title) {
  margin-bottom: 16px;
  color: var(--text-secondary);
  font-size: 15px;
  font-weight: 500;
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
.resource-reader-assistant-slot {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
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
