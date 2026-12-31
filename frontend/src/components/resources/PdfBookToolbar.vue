<template>
  <header class="book-reader__toolbar">
    <div class="book-reader__toolbar-left">
      <button
        v-if="showBack"
        type="button"
        class="book-reader__icon-btn"
        :aria-label="backLabel || '返回资源列表'"
        :title="backLabel || '返回资源列表'"
        @click="emit('close')"
      >
        <MobileIcon name="back" :size="20" />
      </button>

      <div v-if="chapters.length" ref="tocWrapperRef" class="book-reader__toc-wrap">
        <button
          type="button"
          class="book-reader__toc-trigger"
          :aria-expanded="tocOpen"
          aria-haspopup="listbox"
          aria-label="展开或收起目录"
          @click="emit('update:tocOpen', !tocOpen)"
        >
          <svg
            width="16"
            height="16"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="1.8"
            aria-hidden="true"
          >
            <path d="M4 6h16M4 12h16M4 18h10" stroke-linecap="round" />
          </svg>
          <span class="book-reader__toc-label">目录</span>
          <svg
            class="book-reader__toc-chevron"
            :class="{ 'is-open': tocOpen }"
            width="14"
            height="14"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="2"
            aria-hidden="true"
          >
            <path d="m6 9 6 6 6-6" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </button>

        <transition name="book-toc-fade">
          <div v-if="tocOpen" class="book-reader__toc-popover" role="listbox" aria-label="教材章节目录">
            <div class="book-reader__toc-head">
              <span>目录 · 共 {{ chapters.length }} 章</span>
              <button
                type="button"
                class="book-reader__toc-close"
                aria-label="关闭目录"
                @click="emit('update:tocOpen', false)"
              >
                ✕
              </button>
            </div>
            <ul class="book-reader__toc-list">
              <li v-for="(chapter, index) in chapters" :key="index">
                <button
                  type="button"
                  role="option"
                  :aria-selected="chapterIndex === index"
                  :class="{ 'is-active': chapterIndex === index }"
                  @click="emit('select-chapter', index)"
                >
                  {{ chapter.title }}
                </button>
              </li>
            </ul>
          </div>
        </transition>
      </div>

      <span class="book-reader__title" :title="title">{{ title }}</span>
    </div>

    <div class="book-reader__toolbar-center">
      <div v-if="!textMode" class="book-reader__group" role="group" aria-label="缩放调整">
        <button
          type="button"
          class="book-reader__tool-btn"
          :aria-label="`缩小书页，当前${zoomDescription}`"
          title="缩小"
          :disabled="zoom <= minZoom"
          @click="emit('adjust-zoom', -zoomStep)"
        >
          −
        </button>
        <button
          type="button"
          class="book-reader__readout"
          :aria-label="`当前${zoomDescription}，点击重置为${fitLabel}`"
          :title="`当前${zoomDescription}，点击重置为${fitLabel}`"
          @click="emit('reset-zoom')"
        >
          {{ zoom === 1 ? fitLabel : `${zoomPercent}%` }}
        </button>
        <button
          type="button"
          class="book-reader__tool-btn"
          :aria-label="`放大书页，当前${zoomDescription}`"
          title="放大"
          :disabled="zoom >= maxZoom"
          @click="emit('adjust-zoom', zoomStep)"
        >
          +
        </button>
        <button
          type="button"
          class="book-reader__pill-btn book-reader__desktop-only"
          :title="fitMode === 'page' ? '切换为适宽阅读' : '切换为整页阅读'"
          @click="emit('toggle-fit-mode')"
        >
          {{ fitMode === 'page' ? '适宽' : '整页' }}
        </button>
      </div>

      <div v-else class="book-reader__group" role="group" aria-label="字号调整">
        <button
          type="button"
          class="book-reader__tool-btn"
          :aria-label="`减小字号，当前 ${fontSize} 像素`"
          :disabled="fontSize <= minFontSize"
          @click="emit('adjust-font-size', -2)"
        >
          A−
        </button>
        <span class="book-reader__readout book-reader__readout--static">{{ fontSize }}px</span>
        <button
          type="button"
          class="book-reader__tool-btn"
          :aria-label="`增大字号，当前 ${fontSize} 像素`"
          :disabled="fontSize >= maxFontSize"
          @click="emit('adjust-font-size', 2)"
        >
          A+
        </button>
      </div>

      <div class="book-reader__pager" role="group" aria-label="教材翻页">
        <button
          type="button"
          class="book-reader__tool-btn"
          aria-label="上一页教材"
          title="上一页"
          :disabled="pageNumber <= 1 || loading"
          @click="emit('go-to-page', pageNumber - 1)"
        >
          ‹
        </button>
        <label class="book-reader__page-box">
          <input
            :value="pageInput"
            inputmode="numeric"
            aria-label="教材页码"
            :disabled="loading"
            @input="emit('update:pageInput', ($event.target as HTMLInputElement).value)"
            @change="emit('jump-to-page')"
            @keydown.enter="emit('jump-to-page')"
          />
          <span>/ {{ totalPages || '—' }}</span>
        </label>
        <button
          type="button"
          class="book-reader__tool-btn"
          aria-label="下一页教材"
          title="下一页"
          :disabled="pageNumber >= totalPages || loading"
          @click="emit('go-to-page', pageNumber + 1)"
        >
          ›
        </button>
      </div>

      <div class="book-reader__group" role="group" aria-label="翻页方式">
        <button
          type="button"
          class="book-reader__pill-btn"
          :aria-pressed="scrollMode"
          :title="scrollMode ? '切换为单页翻页' : '切换为上下连续滚动翻页'"
          @click="emit('toggle-scroll-mode')"
        >
          {{ scrollMode ? '连续滚动' : '单页翻页' }}
        </button>
      </div>
    </div>

    <div class="book-reader__toolbar-right">
      <div class="book-reader__modes" role="group" aria-label="阅读视图">
        <button type="button" :aria-pressed="!textMode" aria-label="原版 PDF 阅读" @click="emit('set-mode', false)">
          原版
        </button>
        <button type="button" :aria-pressed="textMode" aria-label="图文重排阅读" @click="emit('set-mode', true)">
          重排
        </button>
      </div>

      <button
        v-if="resourceId"
        type="button"
        class="book-reader__icon-btn"
        aria-label="记笔记"
        title="记笔记"
        :disabled="loading"
        @mousedown.prevent
        @click="emit('record-note')"
      >
        <MobileIcon name="pencil" :size="18" />
      </button>

      <slot name="toolbar-end" />
    </div>
  </header>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import MobileIcon from '@/components/MobileIcon.vue'

export interface PdfChapterItem {
  title: string
  dest: string | unknown[]
}

const props = defineProps<{
  title: string
  showBack?: boolean
  backLabel?: string
  resourceId?: number
  loading: boolean
  chapters: PdfChapterItem[]
  chapterIndex: number
  tocOpen: boolean
  textMode: boolean
  scrollMode: boolean
  fitMode: 'comfort' | 'page'
  zoom: number
  zoomPercent: number
  minZoom: number
  maxZoom: number
  zoomStep: number
  fontSize: number
  minFontSize: number
  maxFontSize: number
  pageNumber: number
  pageInput: string
  totalPages: number
}>()

const emit = defineEmits<{
  close: []
  'update:tocOpen': [value: boolean]
  'update:pageInput': [value: string]
  'select-chapter': [index: number]
  'adjust-zoom': [delta: number]
  'reset-zoom': []
  'toggle-fit-mode': []
  'adjust-font-size': [delta: number]
  'go-to-page': [page: number]
  'jump-to-page': []
  'toggle-scroll-mode': []
  'set-mode': [text: boolean]
  'record-note': []
}>()

const tocWrapperRef = ref<HTMLElement>()
const fitLabel = computed(() => props.fitMode === 'page' ? '整页' : '适宽')
const zoomDescription = computed(() =>
  props.zoom === 1 ? `${fitLabel.value}阅读` : `为${fitLabel.value}大小的 ${props.zoomPercent}%`
)

const handleDocumentPointerDown = (event: PointerEvent) => {
  if (!props.tocOpen) return
  if (tocWrapperRef.value && !tocWrapperRef.value.contains(event.target as Node)) {
    emit('update:tocOpen', false)
  }
}

onMounted(() => {
  window.document.addEventListener('pointerdown', handleDocumentPointerDown)
})

onBeforeUnmount(() => {
  window.document.removeEventListener('pointerdown', handleDocumentPointerDown)
})
</script>
