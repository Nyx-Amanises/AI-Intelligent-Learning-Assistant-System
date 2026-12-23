<template>
  <section
    class="book-reader"
    :class="{ 'book-reader--text': textMode }"
    :aria-label="`${title}，完整教材`"
    :aria-busy="loading || rendering"
    :data-mode="textMode ? 'text' : 'original'"
  >
    <header class="book-reader__toolbar">
      <div class="book-reader__toolbar-left">
        <button
          v-if="showBack"
          type="button"
          class="book-reader__icon-btn"
          aria-label="返回资源列表"
          title="返回"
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
            @click="tocOpen = !tocOpen"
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
                <button type="button" class="book-reader__toc-close" aria-label="关闭目录" @click="tocOpen = false">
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
                    @click="selectChapter(index)"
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
            :aria-label="`缩小书页，当前 ${zoomPercent}%`"
            title="缩小"
            :disabled="zoom <= MIN_ZOOM"
            @click="adjustZoom(-ZOOM_STEP)"
          >
            −
          </button>
          <button
            type="button"
            class="book-reader__readout"
            :aria-label="`当前缩放 ${zoomPercent}%，点击重置为 100%`"
            title="点击重置为默认大小"
            @click="resetZoom"
          >
            {{ zoomPercent }}%
          </button>
          <button
            type="button"
            class="book-reader__tool-btn"
            :aria-label="`放大书页，当前 ${zoomPercent}%`"
            title="放大"
            :disabled="zoom >= MAX_ZOOM"
            @click="adjustZoom(ZOOM_STEP)"
          >
            +
          </button>
          <button
            type="button"
            class="book-reader__pill-btn book-reader__desktop-only"
            :aria-pressed="fitMode === 'page'"
            :title="fitMode === 'page' ? '切换为适宽阅读' : '整页完整显示'"
            @click="toggleFitMode"
          >
            {{ fitMode === 'page' ? '整页' : '适宽' }}
          </button>
        </div>

        <div v-else class="book-reader__group" role="group" aria-label="字号调整">
          <button
            type="button"
            class="book-reader__tool-btn"
            :aria-label="`减小字号，当前 ${fontSize} 像素`"
            :disabled="fontSize <= MIN_FONT_SIZE"
            @click="adjustFontSize(-2)"
          >
            A−
          </button>
          <span class="book-reader__readout book-reader__readout--static">{{ fontSize }}px</span>
          <button
            type="button"
            class="book-reader__tool-btn"
            :aria-label="`增大字号，当前 ${fontSize} 像素`"
            :disabled="fontSize >= MAX_FONT_SIZE"
            @click="adjustFontSize(2)"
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
            @click="goToPage(pageNumber - 1)"
          >
            ‹
          </button>
          <label class="book-reader__page-box">
            <input
              v-model="pageInput"
              inputmode="numeric"
              aria-label="教材页码"
              :disabled="loading"
              @change="jumpToPage"
              @keydown.enter="jumpToPage"
            />
            <span>/ {{ totalPages || '—' }}</span>
          </label>
          <button
            type="button"
            class="book-reader__tool-btn"
            aria-label="下一页教材"
            title="下一页"
            :disabled="pageNumber >= totalPages || loading"
            @click="goToPage(pageNumber + 1)"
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
            @click="toggleScrollMode"
          >
            {{ scrollMode ? '连续滚动' : '单页翻页' }}
          </button>
        </div>
      </div>

      <div class="book-reader__toolbar-right">
        <div class="book-reader__modes" role="group" aria-label="阅读视图">
          <button type="button" :aria-pressed="!textMode" aria-label="原版 PDF 阅读" @click="setMode(false)">
            原版
          </button>
          <button type="button" :aria-pressed="textMode" aria-label="图文重排阅读" @click="setMode(true)">重排</button>
        </div>

        <button
          v-if="resourceId"
          type="button"
          class="book-reader__icon-btn"
          aria-label="记笔记"
          title="记笔记"
          :disabled="loading"
          @mousedown.prevent
          @click="recordNote"
        >
          <MobileIcon name="pencil" :size="18" />
        </button>

        <slot name="toolbar-end" />
      </div>
    </header>

    <div
      ref="viewport"
      class="book-reader__viewport"
      :data-ai-source-title="title"
      :data-ai-source-id="resourceId"
      :data-ai-source-type="resourceId ? 'resource' : undefined"
      :class="{ 'book-reader__viewport--continuous': scrollMode }"
      @scroll.passive="handleViewportScroll"
    >
      <div v-if="error" class="book-reader__state" role="alert">
        <p>书页加载失败</p>
        <p v-if="errorDetail" class="book-reader__error-detail">{{ errorDetail }}</p>
        <button type="button" class="book-reader__retry-btn" @click="loadBook()">重试</button>
      </div>

      <div v-else-if="loading" class="book-reader__state" role="status">
        <p>正在加载教材首页…</p>
      </div>

      <!-- 图文重排：连续上下滚动模式 -->
      <div
        v-else-if="textMode && scrollMode"
        class="book-reader__text-continuous"
        :style="{ fontSize: `${fontSize}px` }"
      >
        <div v-if="continuousTextRange.start > 1" class="book-reader__text-edge-action">
          <button type="button" class="book-reader__edge-btn" :disabled="loadingPrevText" @click="loadPreviousTextPage">
            {{ loadingPrevText ? '正在加载上一页…' : `加载上一页（第 ${continuousTextRange.start - 1} 页）` }}
          </button>
        </div>

        <article
          v-for="p in continuousTextPages"
          :key="p"
          :ref="(el) => setTextPageRef(p, el as HTMLElement | null)"
          :data-page="p"
          class="book-reader__text book-reader__text--section"
          :aria-label="`第 ${p} 页图文重排`"
        >
          <div class="book-reader__text-divider">第 {{ p }} 页</div>
          <p v-if="loadingTextPages.has(p)" class="book-reader__inline-loading" role="status">
            正在排版第 {{ p }} 页图文…
          </p>
          <template v-else-if="textPageBlocks[p]?.length">
            <template v-for="(block, index) in textPageBlocks[p]" :key="index">
              <ReflowFigure
                v-if="block.type === 'figure' && block.imageUrl"
                :block="block"
                :page-number="p"
                :get-page="getFigurePage"
                :default-zoom="reflowFigureDefaultZoom"
                @set-default-zoom="setReflowFigureDefaultZoom"
              />
              <h3 v-else-if="block.type === 'heading'"><BookTextRuns :runs="block.runs" /></h3>
              <pre v-else-if="block.type === 'code'"><code><BookTextRuns :runs="block.runs" /></code></pre>
              <p v-else :class="{ 'book-reader__caption': block.type === 'caption' }">
                <BookTextRuns :runs="block.runs" />
              </p>
            </template>
          </template>
          <p v-else class="book-reader__empty-tip">本页以整版图片为主，请切换「原版」查看。</p>
        </article>

        <div v-if="continuousTextRange.end < totalPages" class="book-reader__text-edge-action">
          <button type="button" class="book-reader__edge-btn" :disabled="loadingNextText" @click="appendNextTextPage">
            {{ loadingNextText ? '正在加载下一页…' : `继续加载第 ${continuousTextRange.end + 1} 页` }}
          </button>
        </div>
        <p v-else-if="totalPages > 0" class="book-reader__text-end-tip">已到全书末尾</p>
      </div>

      <!-- 图文重排：单页翻页模式 -->
      <article
        v-else-if="textMode"
        class="book-reader__text"
        :data-page="pageNumber"
        :aria-label="`第 ${pageNumber} 页图文重排`"
        :style="{ fontSize: `${fontSize}px` }"
      >
        <p v-if="rendering" class="book-reader__inline-loading" role="status">正在排版图文…</p>
        <template v-else>
          <template v-for="(block, index) in readingBlocks" :key="index">
            <ReflowFigure
              v-if="block.type === 'figure' && block.imageUrl"
              :block="block"
              :page-number="pageNumber"
              :get-page="getFigurePage"
              :default-zoom="reflowFigureDefaultZoom"
              @set-default-zoom="setReflowFigureDefaultZoom"
            />
            <h3 v-else-if="block.type === 'heading'"><BookTextRuns :runs="block.runs" /></h3>
            <pre v-else-if="block.type === 'code'"><code><BookTextRuns :runs="block.runs" /></code></pre>
            <p v-else :class="{ 'book-reader__caption': block.type === 'caption' }">
              <BookTextRuns :runs="block.runs" />
            </p>
          </template>
          <p v-if="!readingBlocks.length" class="book-reader__empty-tip">本页以整版图片为主，请切换「原版」查看。</p>
        </template>
      </article>

      <!-- 原版：连续上下滚动模式（虚拟按需渲染，接近浏览器原生 PDF 体验） -->
      <div
        v-else-if="scrollMode"
        class="book-reader__continuous-stack"
        :class="{ 'is-scrolling': isScrolling }"
        :style="continuousStackStyle"
      >
        <div
          v-for="p in totalPages"
          :key="p"
          :ref="(el) => setContinuousPageRef(p, el as HTMLElement | null)"
          v-memo="[Math.abs(p - pageNumber) <= 6, renderedContinuousPages.has(p), selectablePages.get(p)]"
          :data-page="p"
          class="book-reader__continuous-slot"
        >
          <canvas
            v-if="Math.abs(p - pageNumber) <= 6"
            :ref="(el) => setContinuousCanvasRef(p, el as HTMLCanvasElement | null)"
            class="book-reader__page"
            role="img"
            :aria-label="`${title}，第 ${p} 页`"
          />
          <PdfTextLayer
            v-if="selectablePages.get(p)"
            :page="selectablePages.get(p)!.page"
            :scale="selectablePages.get(p)!.scale"
          />
          <span v-if="!renderedContinuousPages.has(p)" class="book-reader__slot-placeholder">第 {{ p }} 页</span>
        </div>
      </div>

      <!-- 原版：单页翻页模式 -->
      <div v-else class="book-reader__single-wrap">
        <p v-if="rendering" class="book-reader__inline-loading" role="status">正在渲染第 {{ pageNumber }} 页…</p>
        <div v-show="!rendering" class="book-reader__single-page" :data-page="pageNumber">
          <canvas ref="canvas" class="book-reader__page" role="img" :aria-label="`${title}，第 ${pageNumber} 页`" />
          <PdfTextLayer
            v-if="singleSelectablePage"
            :page="singleSelectablePage.page"
            :scale="singleSelectablePage.scale"
          />
        </div>
      </div>
    </div>

    <footer class="book-reader__statusbar">
      <a
        v-if="sourceCredit"
        class="book-reader__source-credit"
        :href="sourceCredit.url"
        target="_blank"
        rel="noopener noreferrer"
        >{{ sourceCredit.label }}</a
      >
      <span class="book-reader__progress"
        >第 {{ pageNumber }} / {{ totalPages || '—' }} 页 · 已读 {{ readingPercent }}%</span
      >
    </footer>
  </section>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, shallowReactive, shallowRef, watch } from 'vue'
import type { PDFDocumentLoadingTask, PDFDocumentProxy, PDFPageProxy, RenderTask } from 'pdfjs-dist'
import pdfWorkerUrl from 'pdfjs-dist/build/pdf.worker.min.mjs?worker&url'
import {
  detectFigureRegions,
  mergeFiguresIntoReadingBlocks,
  reflowPdfText,
  type ReadingBlock
} from '@/utils/pdfReadingLayout'
import { createPdfReadingSource } from '@/utils/pdfReadingSource'
import { indexedPdfSource, PDF_RANGE_SIZE } from '@/utils/pdfPageIndex'
import BookTextRuns from './BookTextRuns.vue'
import ReflowFigure from './ReflowFigure.vue'
import PdfTextLayer from './PdfTextLayer.vue'
import MobileIcon from '@/components/MobileIcon.vue'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'
import { useLoginPrompt } from '@/composables/useLoginPrompt'
import { useReaderPrefs } from '@/composables/useReaderPrefs'
import { readStorage } from '@/utils/storage'

const props = defineProps<{
  url: string
  title: string
  preferOriginal?: boolean
  sourceCredit?: { label: string; url: string }
  resourceId?: number
  initialPage?: number
  showBack?: boolean
}>()

const emit = defineEmits<{
  progress: [percentage: number]
  pageChange: [page: number]
  totalPages: [count: number]
  close: []
}>()

const { createNote } = useNoteWorkspace()
const { openLoginPrompt } = useLoginPrompt()
const { reflowFigureDefaultZoom, setReflowFigureDefaultZoom, syncReflowFigureDefaultZoom } = useReaderPrefs()
const viewport = ref<HTMLElement>()
const tocWrapperRef = ref<HTMLElement>()
const canvas = ref<HTMLCanvasElement>()
const pageNumber = ref(1)
const pageInput = ref('1')
const totalPages = ref(0)
const loading = ref(true)
const rendering = ref(false)
const error = ref(false)
const errorDetail = ref('')
const tocOpen = ref(false)

const zoom = ref(1)
const MIN_ZOOM = 0.5
const MAX_ZOOM = 2.6
const ZOOM_STEP = 0.2
const DESKTOP_COMFORT_PAGE_WIDTH = 860
const fitMode = ref<'comfort' | 'page'>('comfort')
const scrollMode = ref(true)
const width = ref(860)
const height = ref(720)
const textMode = ref(false)
const fontSize = ref(18)
const MIN_FONT_SIZE = 14
const MAX_FONT_SIZE = 26

const basePageSize = reactive({ width: 612, height: 792 })
const readingBlocks = ref<ReadingBlock[]>([])
const chapters = ref<{ title: string; dest: string | unknown[] }[]>([])
const chapterIndex = ref(-1)

const renderedContinuousPages = reactive(new Set<number>())
const continuousSlotRefs = new Map<number, HTMLElement>()
const continuousCanvasRefs = new Map<number, HTMLCanvasElement>()
const activeContinuousTasks = new Map<number, RenderTask>()
const selectablePages = shallowReactive(new Map<number, { page: PDFPageProxy; scale: number }>())
const singleSelectablePage = shallowRef<{ page: PDFPageProxy; scale: number }>()
const pageTextCache = new Map<number, ReadingBlock[]>()

const continuousTextRange = reactive({ start: 1, end: 1 })
const textPageBlocks = reactive<Record<number, ReadingBlock[]>>({})
const loadingTextPages = reactive(new Set<number>())
const loadingPrevText = ref(false)
const loadingNextText = ref(false)
const textPageRefs = new Map<number, HTMLElement>()
const continuousTextPages = computed(() => {
  if (totalPages.value <= 0) return []
  const start = Math.max(1, Math.min(totalPages.value, continuousTextRange.start))
  const end = Math.max(start, Math.min(totalPages.value, continuousTextRange.end))
  const pages: number[] = []
  for (let p = start; p <= end; p++) pages.push(p)
  return pages
})
let textStreamVersion = 0

let explicitMode = false
let pdfDoc: PDFDocumentProxy | undefined
let readingSource: ReturnType<typeof createPdfReadingSource> | undefined
let loadingTask: PDFDocumentLoadingTask | undefined
let singleRenderTask: RenderTask | undefined
let bookRequest: AbortController | undefined
let observer: ResizeObserver | undefined
let resizeTimer: ReturnType<typeof setTimeout> | undefined
let scrollRenderTimer: ReturnType<typeof setTimeout> | undefined
let scrollIdleTimer: ReturnType<typeof setTimeout> | undefined
let pageSideEffectTimer: ReturnType<typeof setTimeout> | undefined
let idleTextTimers: ReturnType<typeof setTimeout>[] = []
let scrollSyncFrame = 0
let lastRenderedCenter = 0
let programmaticScrollUntil = 0
const isScrolling = ref(false)
let loadVersion = 0
let renderVersion = 0
let continuousVersion = 0
let chapterVersion = 0
let disposed = false

const zoomPercent = computed(() => Math.round(zoom.value * 100))
const smoothProgress = ref<number | null>(null)
const readingPercent = computed(() => {
  if (totalPages.value <= 0) return 0
  if (smoothProgress.value !== null) return smoothProgress.value
  return Math.min(100, Math.max(0, Math.round((pageNumber.value / totalPages.value) * 1000) / 10))
})
watch(readingPercent, (value) => emit('progress', value), { immediate: true })
watch(totalPages, (count) => {
  if (count > 0) emit('totalPages', count)
})
watch(scrollMode, (continuous) => {
  if (!continuous) smoothProgress.value = null
})

const computeScale = (pageWidth: number, pageHeight: number) => {
  const availableWidth = Math.max(240, width.value - (width.value >= 760 ? 48 : 16))
  const availableHeight = Math.max(260, height.value - 28)
  const baseScale =
    fitMode.value === 'page'
      ? Math.min(availableWidth / pageWidth, availableHeight / pageHeight)
      : Math.min(availableWidth, DESKTOP_COMFORT_PAGE_WIDTH) / pageWidth
  return baseScale * zoom.value
}

const continuousStackStyle = computed(() => {
  const scale = computeScale(basePageSize.width, basePageSize.height)
  return {
    '--slot-w': `${Math.round(basePageSize.width * scale)}px`,
    '--slot-h': `${Math.round(basePageSize.height * scale)}px`
  }
})

const adjustZoom = (delta: number) => {
  const next = Math.round((zoom.value + delta) * 100) / 100
  zoom.value = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, next))
}
const resetZoom = () => {
  zoom.value = 1
}
const toggleFitMode = () => {
  fitMode.value = fitMode.value === 'page' ? 'comfort' : 'page'
  zoom.value = 1
}
const toggleScrollMode = () => {
  scrollMode.value = !scrollMode.value
  try {
    localStorage.setItem('book-reader-scroll-mode', scrollMode.value ? 'continuous' : 'single')
  } catch {
    /* Optional preference. */
  }
}
const adjustFontSize = (amount: number) => {
  fontSize.value = Math.max(MIN_FONT_SIZE, Math.min(MAX_FONT_SIZE, fontSize.value + amount))
  try {
    localStorage.setItem('book-reader-font-size', String(fontSize.value))
  } catch {
    /* Optional preference. */
  }
}

const setMode = (text: boolean) => {
  explicitMode = true
  textMode.value = text
  tocOpen.value = false
  viewport.value?.scrollTo(0, 0)
  try {
    localStorage.setItem('book-reader-mode', text ? 'text' : 'original')
    localStorage.setItem(`book-reader-mode:${props.url}`, text ? 'text' : 'original')
  } catch {
    /* Optional preference. */
  }
}

const restoreReadingPreferences = () => {
  let modePref: string | null = null
  let scrollPref: string | null = null
  let fontPref: string | null = null
  try {
    modePref =
      localStorage.getItem(`book-reader-mode:${props.url}`) ??
      (props.preferOriginal ? null : localStorage.getItem('book-reader-mode'))
    scrollPref = localStorage.getItem('book-reader-scroll-mode')
    fontPref = localStorage.getItem('book-reader-font-size')
  } catch {
    /* Reading works without persistent preferences. */
  }
  explicitMode = modePref === 'text' || modePref === 'original'
  textMode.value = explicitMode ? modePref === 'text' : false
  scrollMode.value = scrollPref ? scrollPref === 'continuous' : true
  const parsedFont = Number(fontPref)
  if (Number.isFinite(parsedFont) && parsedFont >= MIN_FONT_SIZE && parsedFont <= MAX_FONT_SIZE) {
    fontSize.value = Math.round(parsedFont)
  }
  syncReflowFigureDefaultZoom()
}

const recordNote = () => {
  if (!props.resourceId) return
  if (!readStorage('token')) {
    openLoginPrompt({
      title: '登录后记录阅读笔记',
      description: '登录账号后可保存批注与划词摘录，自动关联到当前页码。'
    })
    return
  }
  const selection = window.getSelection()
  const selected =
    selection?.anchorNode &&
    selection.focusNode &&
    viewport.value?.contains(selection.anchorNode) &&
    viewport.value.contains(selection.focusNode)
      ? selection.toString().trim().slice(0, 2000)
      : ''
  createNote({
    sourceType: 'RESOURCE',
    sourceId: props.resourceId,
    pageNumber: pageNumber.value,
    sourceTitle: props.title,
    sourceExcerpt: selected
  })
}

const setContinuousPageRef = (pageNum: number, el: HTMLElement | null) => {
  if (el) continuousSlotRefs.set(pageNum, el)
  else continuousSlotRefs.delete(pageNum)
}

const setContinuousCanvasRef = (pageNum: number, el: HTMLCanvasElement | null) => {
  if (el) continuousCanvasRefs.set(pageNum, el)
  else continuousCanvasRefs.delete(pageNum)
}

const setTextPageRef = (pageNum: number, el: HTMLElement | null) => {
  if (el) textPageRefs.set(pageNum, el)
  else textPageRefs.delete(pageNum)
}

const loadReflowPage = async (pageIndex: number, isStale: () => boolean): Promise<ReadingBlock[] | null> => {
  const book = pdfDoc
  if (!book || pageIndex < 1 || pageIndex > book.numPages) return null
  const cached = pageTextCache.get(pageIndex)
  if (cached) return cached
  const page = await book.getPage(pageIndex)
  if (isStale() || disposed || book !== pdfDoc) return null
  const base = page.getViewport({ scale: 1 })
  const richText = await readingSource?.page(pageIndex, base.width, base.height)
  if (isStale() || disposed || book !== pdfDoc) return null
  const text = richText || (await page.getTextContent())
  if (isStale() || disposed || book !== pdfDoc) return null
  const reflowed = reflowPdfText(
    text.items.filter((item) => 'str' in item),
    text.styles,
    base.height
  )
  const merged = await extractReflowFigures(page, reflowed, isStale)
  if (isStale() || disposed || book !== pdfDoc) return null
  pageTextCache.set(pageIndex, merged)
  if (pageTextCache.size > 30) pageTextCache.delete(pageTextCache.keys().next().value!)
  return merged
}

const ensureTextPageLoaded = async (pageIndex: number, version: number) => {
  if (!pdfDoc || pageIndex < 1 || pageIndex > pdfDoc.numPages) return
  if (textPageBlocks[pageIndex]) return
  if (loadingTextPages.has(pageIndex)) return
  loadingTextPages.add(pageIndex)
  try {
    const blocks = await loadReflowPage(pageIndex, () => version !== textStreamVersion)
    if (blocks && version === textStreamVersion && !disposed) {
      textPageBlocks[pageIndex] = blocks
    }
  } catch {
    if (version === textStreamVersion && !disposed && !textPageBlocks[pageIndex]) {
      textPageBlocks[pageIndex] = []
    }
  } finally {
    loadingTextPages.delete(pageIndex)
  }
}

const resetContinuousTextAround = async (targetPage: number) => {
  if (!pdfDoc || loading.value || !textMode.value || !scrollMode.value || disposed) return
  const version = ++textStreamVersion
  const clamped = Math.max(1, Math.min(pdfDoc.numPages, targetPage))
  continuousTextRange.start = clamped
  continuousTextRange.end = Math.min(pdfDoc.numPages, clamped + 1)
  loadingTextPages.clear()
  programmaticScrollUntil = Date.now() + 450
  await nextTick()
  viewport.value?.scrollTo({ top: 0, behavior: 'auto' })
  await ensureTextPageLoaded(clamped, version)
  if (continuousTextRange.end > clamped && version === textStreamVersion && !disposed) {
    void ensureTextPageLoaded(clamped + 1, version)
  }
}

const appendNextTextPage = async () => {
  if (!pdfDoc || !textMode.value || !scrollMode.value || disposed || loadingNextText.value) return
  if (continuousTextRange.end >= pdfDoc.numPages) return
  const version = textStreamVersion
  const nextPage = continuousTextRange.end + 1
  loadingNextText.value = true
  continuousTextRange.end = nextPage
  try {
    await ensureTextPageLoaded(nextPage, version)
  } finally {
    loadingNextText.value = false
  }
}

const loadPreviousTextPage = async () => {
  if (!pdfDoc || !textMode.value || !scrollMode.value || disposed || loadingPrevText.value) return
  if (continuousTextRange.start <= 1) return
  const container = viewport.value
  const prevScrollHeight = container?.scrollHeight || 0
  const prevScrollTop = container?.scrollTop || 0
  const version = textStreamVersion
  const prevPage = continuousTextRange.start - 1
  loadingPrevText.value = true
  continuousTextRange.start = prevPage
  try {
    await ensureTextPageLoaded(prevPage, version)
    await nextTick()
    if (container && version === textStreamVersion && !disposed) {
      const delta = container.scrollHeight - prevScrollHeight
      programmaticScrollUntil = Date.now() + 300
      container.scrollTop = prevScrollTop + Math.max(0, delta)
    }
  } finally {
    loadingPrevText.value = false
  }
}

const scrollToTextPage = async (targetPage: number) => {
  if (!pdfDoc || !textMode.value || !scrollMode.value) return
  if (targetPage < continuousTextRange.start || targetPage > continuousTextRange.end) {
    await resetContinuousTextAround(targetPage)
    return
  }
  await nextTick()
  const container = viewport.value
  const section = textPageRefs.get(targetPage)
  if (container && section) {
    programmaticScrollUntil = Date.now() + 450
    container.scrollTo({ top: Math.max(0, section.offsetTop - 12), behavior: 'auto' })
  }
}

const clearIdleTextTimers = () => {
  if (!idleTextTimers.length) return
  for (const timer of idleTextTimers) clearTimeout(timer)
  idleTextTimers = []
}

const cancelContinuousRenders = () => {
  ++continuousVersion
  lastRenderedCenter = 0
  if (scrollRenderTimer) {
    clearTimeout(scrollRenderTimer)
    scrollRenderTimer = undefined
  }
  if (scrollIdleTimer) {
    clearTimeout(scrollIdleTimer)
    scrollIdleTimer = undefined
  }
  clearIdleTextTimers()
  isScrolling.value = false
  for (const task of activeContinuousTasks.values()) task.cancel()
  activeContinuousTasks.clear()
  renderedContinuousPages.clear()
  selectablePages.clear()
  for (const el of continuousCanvasRefs.values()) {
    el.width = 0
    el.height = 0
  }
  for (const slot of continuousSlotRefs.values()) {
    slot.style.width = ''
    slot.style.height = ''
  }
}

const mountIdleTextLayers = (centerPage: number) => {
  const book = pdfDoc
  if (!book || loading.value || textMode.value || !scrollMode.value || disposed || isScrolling.value) return
  clearIdleTextTimers()
  const version = continuousVersion
  for (const textPage of Array.from(selectablePages.keys())) {
    if (Math.abs(textPage - centerPage) > 1) {
      selectablePages.delete(textPage)
    }
  }
  const candidates = [centerPage, centerPage + 1, centerPage - 1].filter(
    (p) => p >= 1 && p <= book.numPages && renderedContinuousPages.has(p) && !selectablePages.has(p)
  )
  // 停稳后分批错峰挂载文本选区层，避免同时测宽上百个字块抢占帧时间。
  candidates.forEach((nearPage, index) => {
    const timer = setTimeout(() => {
      if (
        version !== continuousVersion ||
        disposed ||
        isScrolling.value ||
        book !== pdfDoc ||
        Math.abs(nearPage - pageNumber.value) > 1
      )
        return
      void book
        .getPage(nearPage)
        .then((page) => {
          if (
            version !== continuousVersion ||
            disposed ||
            isScrolling.value ||
            book !== pdfDoc ||
            Math.abs(nearPage - pageNumber.value) > 1
          )
            return
          const base = page.getViewport({ scale: 1 })
          selectablePages.set(nearPage, { page, scale: computeScale(base.width, base.height) })
        })
        .catch(() => {})
    }, index * 65)
    idleTextTimers.push(timer)
  })
}

const scrollToContinuousPage = (targetPage: number, smooth = false) => {
  const container = viewport.value
  const slot = continuousSlotRefs.get(targetPage)
  if (!container || !slot) return
  programmaticScrollUntil = Date.now() + 450
  const targetTop = Math.max(0, slot.offsetTop - 16)
  container.scrollTo({ top: targetTop, behavior: smooth ? 'smooth' : 'auto' })
}

const renderContinuousWindow = async (centerPage: number, centerOnly = false) => {
  const book = pdfDoc
  if (!book || loading.value || textMode.value || !scrollMode.value || disposed) return
  const version = continuousVersion
  await nextTick()
  if (version !== continuousVersion || book !== pdfDoc || centerPage !== pageNumber.value || disposed) return

  // 仅在停稳后清理 ±6 页之外的画布，避免滚动过程中频繁拆删画布引发白屏或回流。
  if (!centerOnly && !isScrolling.value) {
    const keepMin = Math.max(1, centerPage - 6)
    const keepMax = Math.min(book.numPages, centerPage + 6)
    for (const existingPage of Array.from(renderedContinuousPages)) {
      if (existingPage < keepMin || existingPage > keepMax) {
        activeContinuousTasks.get(existingPage)?.cancel()
        activeContinuousTasks.delete(existingPage)
        renderedContinuousPages.delete(existingPage)
        selectablePages.delete(existingPage)
        const staleCanvas = continuousCanvasRefs.get(existingPage)
        if (staleCanvas) {
          staleCanvas.width = 0
          staleCanvas.height = 0
        }
      }
    }
  }

  // 快速滚动中仅画当前页；停稳后预渲染前后邻页并让出帧控制权，用户重新滚动即刻让路。
  const renderOrder = (
    centerOnly
      ? [centerPage]
      : [centerPage, centerPage + 1, centerPage - 1, centerPage + 2, centerPage - 2, centerPage + 3, centerPage + 4]
  ).filter((p, idx, arr) => p >= 1 && p <= book.numPages && arr.indexOf(p) === idx)

  for (const p of renderOrder) {
    if (
      version !== continuousVersion ||
      disposed ||
      book !== pdfDoc ||
      (!centerOnly && (centerPage !== pageNumber.value || isScrolling.value))
    )
      return
    if (renderedContinuousPages.has(p) || activeContinuousTasks.has(p)) continue
    const targetCanvas = continuousCanvasRefs.get(p)
    if (!targetCanvas) continue
    try {
      const page = await book.getPage(p)
      if (
        version !== continuousVersion ||
        disposed ||
        book !== pdfDoc ||
        targetCanvas !== continuousCanvasRefs.get(p) ||
        (!centerOnly && isScrolling.value)
      )
        return
      if (renderedContinuousPages.has(p) || activeContinuousTasks.has(p)) continue
      const base = page.getViewport({ scale: 1 })
      const scale = computeScale(base.width, base.height)
      const view = page.getViewport({ scale })
      const ratio = Math.min(
        Math.max(window.devicePixelRatio || 1, 1.15),
        1.5,
        Math.sqrt(2200000 / Math.max(1, view.width * view.height))
      )
      targetCanvas.width = Math.ceil(view.width * ratio)
      targetCanvas.height = Math.ceil(view.height * ratio)
      targetCanvas.style.width = `${view.width}px`
      targetCanvas.style.height = `${view.height}px`
      const slot = continuousSlotRefs.get(p)
      if (slot) {
        const defaultW = Math.round(basePageSize.width * scale)
        const defaultH = Math.round(basePageSize.height * scale)
        const actualW = Math.round(view.width)
        const actualH = Math.round(view.height)
        if (Math.abs(actualW - defaultW) > 1 || Math.abs(actualH - defaultH) > 1) {
          slot.style.width = `${actualW}px`
          slot.style.height = `${actualH}px`
        }
      }
      const task = page.render({
        canvas: targetCanvas,
        viewport: view,
        transform: [ratio, 0, 0, ratio, 0, 0]
      })
      activeContinuousTasks.set(p, task)
      await task.promise
      if (activeContinuousTasks.get(p) === task) activeContinuousTasks.delete(p)
      if (version === continuousVersion && !disposed && targetCanvas === continuousCanvasRefs.get(p)) {
        renderedContinuousPages.add(p)
        // 让出一帧给主线程响应滚动与绘制，避免连续多页渲染把滚轮锁死。
        await new Promise<void>((resolve) => window.requestAnimationFrame(() => resolve()))
      }
    } catch (exception) {
      if (version === continuousVersion) activeContinuousTasks.delete(p)
      if (!(exception instanceof Error && exception.name === 'RenderingCancelledException')) {
        // 单页偶发失败不中断其他页面滚动阅读。
      }
    }
  }
  if (!isScrolling.value && !centerOnly) {
    mountIdleTextLayers(centerPage)
  }
}

const handleViewportScroll = () => {
  if (!scrollMode.value || !pdfDoc || loading.value) return
  if (scrollSyncFrame) return
  scrollSyncFrame = window.requestAnimationFrame(() => {
    scrollSyncFrame = 0
    const container = viewport.value
    if (!container || !pdfDoc || !scrollMode.value) return

    // 重排模式连续滚动：实时更新当前页码，滚到底部附近自动衔接下一页。
    if (textMode.value) {
      if (Date.now() >= programmaticScrollUntil) {
        const probeY = container.scrollTop + container.clientHeight * 0.28
        let bestPage = pageNumber.value
        let bestDist = Infinity
        for (const p of continuousTextPages.value) {
          const el = textPageRefs.get(p)
          if (!el) continue
          const top = el.offsetTop
          const bottom = top + el.offsetHeight
          if (probeY >= top && probeY <= bottom) {
            bestPage = p
            break
          }
          const dist = Math.min(Math.abs(probeY - top), Math.abs(probeY - bottom))
          if (dist < bestDist) {
            bestDist = dist
            bestPage = p
          }
        }
        if (bestPage !== pageNumber.value) {
          pageNumber.value = bestPage
          pageInput.value = String(bestPage)
          saveReadingPosition(bestPage)
        }
        const activeEl = textPageRefs.get(bestPage)
        if (activeEl && totalPages.value > 0) {
          const top = activeEl.offsetTop
          const h = Math.max(1, activeEl.offsetHeight)
          const inPage = Math.min(1, Math.max(0, (probeY - top) / h))
          const atBottom =
            container.scrollHeight - container.scrollTop - container.clientHeight <= 4 && bestPage >= totalPages.value
          const pct = atBottom ? 100 : ((bestPage - 1 + inPage) / totalPages.value) * 100
          smoothProgress.value = Math.min(100, Math.max(0, Math.round(pct * 10) / 10))
        }
      }
      const distanceToBottom = container.scrollHeight - container.scrollTop - container.clientHeight
      if (
        distanceToBottom < 480 &&
        continuousTextRange.end < pdfDoc.numPages &&
        !loadingTextPages.has(continuousTextRange.end)
      ) {
        void appendNextTextPage()
      }
      return
    }

    const maxScroll = Math.max(0, container.scrollHeight - container.clientHeight)
    if (maxScroll > 0) {
      smoothProgress.value = Math.min(100, Math.max(0, Math.round((container.scrollTop / maxScroll) * 1000) / 10))
    }

    if (Date.now() < programmaticScrollUntil) {
      if (lastRenderedCenter !== pageNumber.value) {
        lastRenderedCenter = pageNumber.value
        void renderContinuousWindow(pageNumber.value)
      }
      return
    }
    const probeY = container.scrollTop + container.clientHeight * 0.32
    // 先按估算页高 O(1) 定位附近页码，仅在小范围邻域内读取 offsetTop，避免每帧遍历上百页引发强制回流。
    const estScale = computeScale(basePageSize.width, basePageSize.height)
    const estStep = Math.max(120, Math.round(basePageSize.height * estScale) + 16)
    const guess = Math.max(1, Math.min(pdfDoc.numPages, Math.floor(probeY / estStep) + 1))
    let bestPage = pageNumber.value
    let bestDistance = Infinity
    const scanStart = Math.max(1, Math.min(guess, pageNumber.value) - 5)
    const scanEnd = Math.min(pdfDoc.numPages, Math.max(guess, pageNumber.value) + 5)
    for (let p = scanStart; p <= scanEnd; p++) {
      const el = continuousSlotRefs.get(p)
      if (!el) continue
      const top = el.offsetTop
      const bottom = top + el.offsetHeight
      if (probeY >= top && probeY <= bottom) {
        bestPage = p
        bestDistance = 0
        break
      }
      const dist = Math.min(Math.abs(probeY - top), Math.abs(probeY - bottom))
      if (dist < bestDistance) {
        bestDistance = dist
        bestPage = p
      }
    }
    if (bestDistance === Infinity) {
      bestPage = guess
    }
    if (bestPage !== pageNumber.value) {
      pageNumber.value = bestPage
      pageInput.value = String(bestPage)
    }

    // 滚动期间仅暂停命中与新建渲染，绝不销毁已建好的文本 DOM；停稳 220ms 后再懒加载邻页与选区层。
    if (!isScrolling.value) {
      isScrolling.value = true
      clearIdleTextTimers()
    }
    if (scrollIdleTimer) clearTimeout(scrollIdleTimer)
    const settledTarget = bestPage
    scrollIdleTimer = setTimeout(() => {
      scrollIdleTimer = undefined
      if (disposed) return
      isScrolling.value = false
      const finalPage = pageNumber.value
      lastRenderedCenter = finalPage
      void renderContinuousWindow(finalPage, false)
    }, 240)

    if (!renderedContinuousPages.has(settledTarget)) {
      if (scrollRenderTimer) clearTimeout(scrollRenderTimer)
      scrollRenderTimer = setTimeout(() => {
        scrollRenderTimer = undefined
        if (disposed) return
        lastRenderedCenter = settledTarget
        void renderContinuousWindow(settledTarget, true)
      }, 190)
    }
  })
}

const canonicalDocUrl = (url: string) => url.split('?')[0]

const saveReadingPosition = (pageIdx: number) => {
  try {
    localStorage.setItem(`book-page:${canonicalDocUrl(props.url)}`, String(pageIdx))
  } catch {
    /* Optional reading position. */
  }
}

const getFigurePage = (pageIndex: number) => pdfDoc?.getPage(pageIndex)

const extractReflowFigures = async (
  page: PDFPageProxy,
  blocks: ReadingBlock[],
  isStale: () => boolean
): Promise<ReadingBlock[]> => {
  const base = page.getViewport({ scale: 1 })
  let hasEmbeddedImage = false
  try {
    const ops = await page.getOperatorList()
    // PDF.js OPS image paint opcodes: 82 (paintImageMaskXObject), 85 (paintImageXObject), 88 (paintInlineImageXObject)
    hasEmbeddedImage = ops.fnArray.some((fn) => fn === 82 || fn === 85 || fn === 88)
  } catch {
    hasEmbeddedImage = false
  }
  const hasFigureCaption = blocks.some((b) => b.type === 'caption')
  const bodyChars = blocks.reduce((sum, b) => sum + b.text.replace(/\s+/g, '').length, 0)
  // 纯文字页且无内嵌图片、无图注时直接跳过像素检测，保证重排秒开。
  if (!hasEmbeddedImage && !hasFigureCaption && bodyChars >= 16) return blocks

  const renderScale = Math.min(1.6, 900 / Math.max(base.width, base.height))
  const view = page.getViewport({ scale: renderScale })
  const offscreen = window.document.createElement('canvas')
  offscreen.width = Math.ceil(view.width)
  offscreen.height = Math.ceil(view.height)
  const task = page.render({ canvas: offscreen, viewport: view })
  try {
    await task.promise
    if (isStale() || disposed) return blocks
    const ctx = offscreen.getContext('2d', { willReadFrequently: true })
    if (!ctx) return blocks
    const pixels = ctx.getImageData(0, 0, offscreen.width, offscreen.height)
    const regions = detectFigureRegions(pixels, blocks, hasEmbeddedImage)
    if (!regions.length) return blocks

    const extracted = []
    for (const region of regions.slice(0, 4)) {
      const sx = Math.max(0, Math.floor(region.leftRatio * offscreen.width))
      const sy = Math.max(0, Math.floor(region.topRatio * offscreen.height))
      const sw = Math.min(offscreen.width - sx, Math.ceil((region.rightRatio - region.leftRatio) * offscreen.width))
      const sh = Math.min(offscreen.height - sy, Math.ceil((region.bottomRatio - region.topRatio) * offscreen.height))
      if (sw < 40 || sh < 30) continue
      const crop = window.document.createElement('canvas')
      crop.width = sw
      crop.height = sh
      const cropCtx = crop.getContext('2d')
      if (!cropCtx) continue
      cropCtx.fillStyle = '#ffffff'
      cropCtx.fillRect(0, 0, sw, sh)
      cropCtx.drawImage(offscreen, sx, sy, sw, sh, 0, 0, sw, sh)
      extracted.push({
        region,
        topRatio: region.topRatio,
        bottomRatio: region.bottomRatio,
        imageUrl: crop.toDataURL('image/png'),
        width: sw,
        height: sh
      })
      crop.width = 0
      crop.height = 0
    }
    return mergeFiguresIntoReadingBlocks(blocks, extracted)
  } catch {
    return blocks
  } finally {
    offscreen.width = 0
    offscreen.height = 0
  }
}

const renderActiveView = async () => {
  const book = pdfDoc
  if (!book || loading.value || disposed) return

  if (textMode.value && scrollMode.value) {
    await resetContinuousTextAround(pageNumber.value)
    return
  }

  if (!textMode.value && scrollMode.value) {
    await nextTick()
    scrollToContinuousPage(pageNumber.value, false)
    await renderContinuousWindow(pageNumber.value)
    return
  }

  const version = ++renderVersion
  const previous = singleRenderTask
  previous?.cancel()
  singleSelectablePage.value = undefined
  rendering.value = true
  try {
    if (previous) await previous.promise.catch(() => undefined)
    if (version !== renderVersion || disposed) return
    const pageIndex = pageNumber.value

    if (textMode.value) {
      const blocks = await loadReflowPage(pageIndex, () => version !== renderVersion)
      if (!blocks || version !== renderVersion || disposed) return
      readingBlocks.value = blocks
      error.value = false
      errorDetail.value = ''
      saveReadingPosition(pageIndex)
      return
    }

    const page = await book.getPage(pageIndex)
    if (version !== renderVersion || disposed) return
    const base = page.getViewport({ scale: 1 })

    const target = canvas.value
    if (!target) return
    const scale = computeScale(base.width, base.height)
    const view = page.getViewport({ scale })
    const ratio = Math.min(
      Math.max(window.devicePixelRatio || 1, 1.5),
      2,
      Math.sqrt(5500000 / Math.max(1, view.width * view.height))
    )
    target.width = Math.ceil(view.width * ratio)
    target.height = Math.ceil(view.height * ratio)
    target.style.width = `${view.width}px`
    target.style.height = `${view.height}px`
    singleRenderTask = page.render({
      canvas: target,
      viewport: view,
      transform: [ratio, 0, 0, ratio, 0, 0]
    })
    await singleRenderTask.promise
    if (version !== renderVersion || disposed) return
    singleSelectablePage.value = { page, scale }
    error.value = false
    errorDetail.value = ''
    saveReadingPosition(pageIndex)
  } catch (exception) {
    if (
      version === renderVersion &&
      !disposed &&
      !(exception instanceof Error && exception.name === 'RenderingCancelledException')
    ) {
      error.value = true
      errorDetail.value = exception instanceof Error && exception.message ? exception.message : ''
    }
  } finally {
    if (version === renderVersion && !disposed) rendering.value = false
  }
}

const goToPage = (value: number) => {
  ++chapterVersion
  if (!Number.isInteger(value)) return
  const clamped = Math.max(1, Math.min(totalPages.value || 1, value))
  pageNumber.value = clamped
  pageInput.value = String(clamped)
  chapterIndex.value = -1
  if (scrollMode.value) {
    if (textMode.value) {
      void scrollToTextPage(clamped)
    } else {
      scrollToContinuousPage(clamped, false)
      void renderContinuousWindow(clamped)
    }
  }
}

const jumpToPage = () => {
  const value = Number(pageInput.value)
  goToPage(value)
  pageInput.value = String(pageNumber.value)
}

const selectChapter = async (index: number) => {
  chapterIndex.value = index
  tocOpen.value = false
  const version = ++chapterVersion
  const book = pdfDoc
  const chapter = chapters.value[index]
  if (!book || !chapter) return
  try {
    const destination = typeof chapter.dest === 'string' ? await book.getDestination(chapter.dest) : chapter.dest
    if (!destination || version !== chapterVersion || book !== pdfDoc || disposed) return
    const reference = destination[0]
    const pageIdx =
      typeof reference === 'number' ? reference : await book.getPageIndex(reference as { num: number; gen: number })
    if (version === chapterVersion && book === pdfDoc && !disposed) {
      const target = Math.max(1, Math.min(book.numPages, pageIdx + 1))
      pageNumber.value = target
      pageInput.value = String(target)
      saveReadingPosition(target)
      if (scrollMode.value) {
        if (textMode.value) {
          void scrollToTextPage(target)
        } else {
          await nextTick()
          scrollToContinuousPage(target, false)
          void renderContinuousWindow(target)
        }
      }
    }
  } catch {
    if (version === chapterVersion && !disposed) chapterIndex.value = -1
  }
}

const loadBook = async (usePageIndex = true) => {
  const version = ++loadVersion
  bookRequest?.abort()
  const controller = new AbortController()
  bookRequest = controller
  ++chapterVersion
  ++renderVersion
  singleRenderTask?.cancel()
  singleSelectablePage.value = undefined
  cancelContinuousRenders()
  ++textStreamVersion
  for (const key of Object.keys(textPageBlocks)) delete textPageBlocks[Number(key)]
  loadingTextPages.clear()
  readingSource?.dispose()
  readingSource = undefined
  pdfDoc = undefined
  pageTextCache.clear()
  totalPages.value = 0
  smoothProgress.value = null
  loading.value = true
  error.value = false
  errorDetail.value = ''
  chapters.value = []
  chapterIndex.value = -1
  tocOpen.value = false
  try {
    await loadingTask?.destroy()
    const pdf = await import('pdfjs-dist')
    if (version !== loadVersion || disposed) return
    if (!/^(?:\/open-books|\/api\/resources\/files)\/[a-z0-9-]+\/book\.pdf(?:\?v=[a-zA-Z0-9._-]+)?$/.test(props.url))
      throw new Error('Invalid document path')
    const cleanUrl = canonicalDocUrl(props.url)
    pdf.GlobalWorkerOptions.workerSrc = pdfWorkerUrl
    const fallback = () => {
      if (version === loadVersion && !disposed) void loadBook(false)
    }
    const source = usePageIndex
      ? await indexedPdfSource(props.url, pdf.PDFDataRangeTransport, controller.signal, fallback)
      : { url: props.url }
    if (version !== loadVersion || disposed) return
    // PDF.js requires streaming to be disabled as well, otherwise the full GET
    // keeps downloading alongside on-demand byte ranges.
    loadingTask = pdf.getDocument({
      ...source,
      rangeChunkSize: PDF_RANGE_SIZE,
      disableAutoFetch: true,
      disableStream: true,
      useSystemFonts: true,
      isEvalSupported: false
    })
    const book = await loadingTask.promise.catch((exception: unknown) => {
      if ('range' in source) fallback()
      throw exception
    })
    if (version !== loadVersion || disposed) return
    pdfDoc = book
    readingSource = createPdfReadingSource(cleanUrl, book.numPages)
    totalPages.value = book.numPages

    let remembered = 1
    try {
      remembered = Number(localStorage.getItem(`book-page:${cleanUrl}`)) || 1
    } catch {
      /* Optional reading position. */
    }
    const initialPage = props.initialPage
    const requestedPage = initialPage && Number.isSafeInteger(initialPage) && initialPage > 0 ? initialPage : remembered
    pageNumber.value = Math.max(1, Math.min(book.numPages, Math.floor(requestedPage)))
    pageInput.value = String(pageNumber.value)

    // 先取首页尺寸，立即结束 loading 并渲染首屏；目录在后台异步加载，不阻塞首屏显示。
    try {
      const firstPage = await book.getPage(pageNumber.value)
      if (version === loadVersion && !disposed) {
        const vp = firstPage.getViewport({ scale: 1 })
        basePageSize.width = vp.width
        basePageSize.height = vp.height
      }
    } catch {
      /* Fallback to standard letter ratio. */
    }
    if (version !== loadVersion || disposed) return
    loading.value = false
    await nextTick()
    await renderActiveView()

    // 异步拉取目录，不阻塞首屏渲染。
    void book
      .getOutline()
      .then((outline) => {
        if (version === loadVersion && !disposed) {
          chapters.value = (outline || []).flatMap((item) =>
            item.dest ? [{ title: item.title, dest: item.dest }] : []
          )
        }
      })
      .catch(() => undefined)
  } catch (exception) {
    if (version === loadVersion && !disposed) {
      loading.value = false
      error.value = true
      errorDetail.value = exception instanceof Error && exception.message ? exception.message : ''
    }
  }
}

const handleDocumentPointerDown = (event: PointerEvent) => {
  if (!tocOpen.value) return
  if (tocWrapperRef.value && !tocWrapperRef.value.contains(event.target as Node)) {
    tocOpen.value = false
  }
}

watch(pageNumber, (value) => {
  pageInput.value = String(value)
  if (!scrollMode.value) {
    emit('pageChange', value)
    if (pdfDoc && !loading.value) saveReadingPosition(value)
    readingBlocks.value = []
    viewport.value?.scrollTo(0, 0)
    void renderActiveView()
    return
  }
  // 连续滚动模式将 emit('pageChange') 与 localStorage 持久化合并到停稳后执行，避免每切一页触发父组件联动刷新。
  if (pageSideEffectTimer) clearTimeout(pageSideEffectTimer)
  pageSideEffectTimer = setTimeout(() => {
    pageSideEffectTimer = undefined
    if (disposed) return
    emit('pageChange', pageNumber.value)
    if (pdfDoc && !loading.value) saveReadingPosition(pageNumber.value)
  }, 260)
})

watch([textMode, scrollMode], () => {
  if (textMode.value && scrollMode.value) {
    cancelContinuousRenders()
    void resetContinuousTextAround(pageNumber.value)
  } else if (!textMode.value && scrollMode.value) {
    ++textStreamVersion
    cancelContinuousRenders()
    void nextTick(() => {
      scrollToContinuousPage(pageNumber.value, false)
      void renderContinuousWindow(pageNumber.value)
    })
  } else {
    ++textStreamVersion
    cancelContinuousRenders()
    void renderActiveView()
  }
})

// 缩放、适配模式与容器宽度变化只影响原版 PDF Canvas 渲染；重排文本通过 CSS 自适应，绝不能因此重置已加载页面。
watch([zoom, fitMode, width], () => {
  if (textMode.value || loading.value || !pdfDoc) return
  if (scrollMode.value) {
    cancelContinuousRenders()
    void nextTick(() => {
      scrollToContinuousPage(pageNumber.value, false)
      void renderContinuousWindow(pageNumber.value)
    })
  } else {
    void renderActiveView()
  }
})

watch(height, () => {
  if (textMode.value || fitMode.value !== 'page' || loading.value || !pdfDoc) return
  if (scrollMode.value) {
    cancelContinuousRenders()
    void nextTick(() => {
      scrollToContinuousPage(pageNumber.value, false)
      void renderContinuousWindow(pageNumber.value)
    })
  } else {
    void renderActiveView()
  }
})

watch(
  () => props.initialPage,
  (value) => {
    if (value && value !== pageNumber.value && Number.isSafeInteger(value) && value > 0 && pdfDoc && !loading.value) {
      goToPage(value)
    }
  }
)

watch(
  () => props.url,
  () => {
    restoreReadingPreferences()
    void loadBook()
  }
)

onMounted(() => {
  restoreReadingPreferences()
  window.document.addEventListener('pointerdown', handleDocumentPointerDown)
  observer = new ResizeObserver((entries) => {
    const rect = entries[0]?.contentRect
    const nextWidth = Math.round(rect?.width || 360)
    const nextHeight = Math.round(rect?.height || 640)
    if (Math.abs(nextWidth - width.value) < 2 && Math.abs(nextHeight - height.value) < 2) return
    if (resizeTimer) clearTimeout(resizeTimer)
    resizeTimer = setTimeout(() => {
      if (Math.abs(nextWidth - width.value) >= 2) width.value = nextWidth
      if (Math.abs(nextHeight - height.value) >= 2) height.value = nextHeight
    }, 120)
  })
  if (viewport.value) {
    const rect = viewport.value.getBoundingClientRect()
    if (rect.width > 0) width.value = Math.round(rect.width)
    if (rect.height > 0) height.value = Math.round(rect.height)
    observer.observe(viewport.value)
  }
  void loadBook()
})

onBeforeUnmount(() => {
  disposed = true
  ++chapterVersion
  ++loadVersion
  ++renderVersion
  if (resizeTimer) clearTimeout(resizeTimer)
  if (scrollIdleTimer) clearTimeout(scrollIdleTimer)
  if (pageSideEffectTimer) clearTimeout(pageSideEffectTimer)
  clearIdleTextTimers()
  if (scrollSyncFrame) window.cancelAnimationFrame(scrollSyncFrame)
  window.document.removeEventListener('pointerdown', handleDocumentPointerDown)
  observer?.disconnect()
  singleRenderTask?.cancel()
  cancelContinuousRenders()
  ++textStreamVersion
  for (const key of Object.keys(textPageBlocks)) delete textPageBlocks[Number(key)]
  loadingTextPages.clear()
  readingSource?.dispose()
  bookRequest?.abort()
  void loadingTask?.destroy()
})
</script>

<style scoped>
.book-reader {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  background: var(--bg);
  color: var(--text);
}
.book-reader--text {
  background: #ffffff;
}
.book-reader__toolbar {
  position: relative;
  z-index: 5;
  display: grid;
  grid-template-columns: minmax(140px, 1fr) auto minmax(max-content, 1fr);
  align-items: center;
  gap: 8px 12px;
  flex: none;
  min-height: 48px;
  padding: 4px 12px;
  border-bottom: 1px solid var(--line);
  background: var(--panel);
}
.book-reader__toolbar-left,
.book-reader__toolbar-center,
.book-reader__toolbar-right {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}
.book-reader__toolbar-center {
  justify-content: center;
  flex-wrap: nowrap;
}
.book-reader__toolbar-right {
  justify-content: flex-end;
  flex-shrink: 0;
}
.book-reader__title {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 13px;
  font-weight: 600;
  color: var(--text);
}
.book-reader__toc-wrap {
  position: relative;
  flex: none;
}
.book-reader__toc-trigger {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 34px;
  padding: 0 9px;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  color: var(--text);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
}
.book-reader__toc-trigger:hover,
.book-reader__toc-trigger[aria-expanded='true'] {
  background: var(--bg-secondary);
}
.book-reader__toc-chevron {
  transition: transform 0.16s ease;
}
.book-reader__toc-chevron.is-open {
  transform: rotate(180deg);
}
.book-reader__toc-popover {
  position: absolute;
  top: calc(100% + 6px);
  left: 0;
  z-index: 40;
  display: flex;
  flex-direction: column;
  width: min(320px, 84vw);
  max-height: min(68dvh, 520px);
  border: 1px solid var(--line-strong);
  border-radius: 12px;
  background: var(--panel);
  box-shadow: var(--shadow-lg);
  overflow: hidden;
}
.book-reader__toc-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 12px;
  border-bottom: 1px solid var(--line);
  font-size: 12px;
  font-weight: 600;
  color: var(--text-secondary);
}
.book-reader__toc-close {
  width: 28px;
  height: 28px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
}
.book-reader__toc-close:hover {
  background: var(--bg-secondary);
  color: var(--text);
}
.book-reader__toc-list {
  flex: 1;
  min-height: 0;
  margin: 0;
  padding: 6px;
  list-style: none;
  overflow-y: auto;
  overscroll-behavior: contain;
}
.book-reader__toc-list button {
  display: block;
  width: 100%;
  min-height: 36px;
  padding: 7px 10px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--text);
  font-size: 13px;
  line-height: 1.45;
  text-align: left;
  cursor: pointer;
}
.book-reader__toc-list button:hover {
  background: var(--bg-secondary);
}
.book-reader__toc-list button.is-active {
  background: var(--brand-light);
  color: var(--brand);
  font-weight: 600;
}
.book-reader__group,
.book-reader__pager,
.book-reader__modes {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 2px;
  border-radius: 8px;
  background: var(--bg-secondary);
}
.book-reader__tool-btn,
.book-reader__pill-btn,
.book-reader__readout,
.book-reader__icon-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  height: 30px;
  min-width: 30px;
  padding: 0 6px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-size: 13px;
  cursor: pointer;
}
.book-reader__icon-btn {
  width: 34px;
  height: 34px;
  min-width: 34px;
  border-radius: 8px;
  color: var(--text-secondary);
}
.book-reader__tool-btn:hover:not(:disabled),
.book-reader__pill-btn:hover:not(:disabled),
.book-reader__readout:hover:not(:disabled),
.book-reader__icon-btn:hover:not(:disabled) {
  background: var(--bg-secondary);
  color: var(--text);
}
.book-reader__tool-btn:disabled,
.book-reader__icon-btn:disabled {
  opacity: 0.35;
  cursor: default;
}
.book-reader__readout {
  min-width: 46px;
  font-size: 12px;
  font-variant-numeric: tabular-nums;
  color: var(--text-secondary);
}
.book-reader__readout--static {
  cursor: default;
}
.book-reader__pill-btn {
  padding: 0 9px;
  font-size: 12px;
  white-space: nowrap;
}
.book-reader__pill-btn[aria-pressed='true'],
.book-reader__modes button[aria-pressed='true'] {
  background: var(--panel);
  color: var(--brand);
  font-weight: 600;
  box-shadow: var(--shadow-sm);
}
.book-reader__modes button {
  height: 30px;
  padding: 0 10px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--text-secondary);
  font-size: 12px;
  cursor: pointer;
  white-space: nowrap;
}
.book-reader__page-box {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  padding: 0 4px;
  font-size: 12px;
  color: var(--muted);
  font-variant-numeric: tabular-nums;
}
.book-reader__page-box input {
  width: 44px;
  height: 26px;
  border: 1px solid var(--line-strong);
  border-radius: 6px;
  background: var(--bg);
  color: var(--text);
  text-align: center;
  font: inherit;
  font-size: 12px;
}
.book-reader__viewport {
  flex: 1;
  min-height: 0;
  overflow: auto;
  scrollbar-gutter: stable;
  padding: 18px 16px 32px;
  overscroll-behavior: contain;
  -webkit-overflow-scrolling: touch;
  contain: layout paint;
  will-change: scroll-position;
}
.book-reader--text .book-reader__viewport {
  background: #ffffff;
}
.book-reader__continuous-stack {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  min-width: 100%;
  width: max-content;
  gap: 16px;
}
.book-reader__continuous-stack.is-scrolling :deep(.pdf-selectable-text) {
  pointer-events: none;
}
.book-reader__continuous-slot {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
  margin-inline: auto;
  width: var(--slot-w);
  height: var(--slot-h);
  background: #ffffff;
  border: 1px solid color-mix(in srgb, var(--line-strong) 70%, transparent);
  border-radius: 2px;
  contain: layout paint style;
}
.book-reader__slot-placeholder {
  position: absolute;
  color: var(--muted);
  font-size: 13px;
  pointer-events: none;
}
.book-reader__single-wrap {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  min-width: 100%;
  width: max-content;
}
.book-reader__single-wrap > .book-reader__inline-loading {
  width: 100%;
}
.book-reader__single-page {
  position: relative;
  flex: none;
  margin-inline: auto;
}
.book-reader__page {
  display: block;
  margin: 0 auto;
  background: #ffffff;
  box-shadow: 0 2px 10px rgb(0 0 0 / 12%);
}
.book-reader__continuous-slot .book-reader__page {
  box-shadow: none;
}
.book-reader__text {
  max-width: 780px;
  margin: 0 auto;
  padding: 12px 16px 36px;
  line-height: 1.9;
  overflow-wrap: anywhere;
  color: #212629;
}
.book-reader__text-continuous {
  max-width: 780px;
  margin: 0 auto;
  padding-bottom: 40px;
}
.book-reader__text--section {
  padding: 4px 16px 24px;
  font-size: inherit;
}
.book-reader__text-divider {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 12px 0 18px;
  color: var(--muted);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}
.book-reader__text-divider::before,
.book-reader__text-divider::after {
  content: '';
  flex: 1;
  height: 1px;
  background: var(--line);
}
.book-reader__text-edge-action {
  display: flex;
  justify-content: center;
  padding: 12px 0;
}
.book-reader__edge-btn {
  min-height: 36px;
  padding: 0 16px;
  border: 1px solid var(--line-strong);
  border-radius: 999px;
  background: var(--panel);
  color: var(--text-secondary);
  font-size: 13px;
  cursor: pointer;
}
.book-reader__edge-btn:hover:not(:disabled) {
  border-color: var(--brand);
  color: var(--brand);
}
.book-reader__edge-btn:disabled {
  opacity: 0.55;
  cursor: default;
}
.book-reader__text-end-tip {
  text-align: center;
  color: var(--muted);
  font-size: 12px;
  padding: 16px 0;
}
.book-reader__text h3 {
  margin: 1.2em 0 0.6em;
  font-size: 1.15em;
  line-height: 1.5;
}
.book-reader__text p {
  margin: 0 0 0.85em;
}
.book-reader__text pre {
  margin: 16px 0;
  padding: 14px;
  overflow-x: auto;
  background: #f6f7f8;
  border-radius: 10px;
  line-height: 1.65;
  font-size: 0.84em;
  white-space: pre;
}
.book-reader__caption {
  color: #697078;
  font-size: 13px;
  text-align: center;
}
.book-reader__inline-loading,
.book-reader__empty-tip {
  text-align: center;
  padding: 40px 12px;
  color: var(--muted);
  font-size: 14px;
}
.book-reader__state {
  text-align: center;
  padding: 80px 16px;
  color: var(--text-secondary);
  font-size: 14px;
}
.book-reader__error-detail {
  max-width: 460px;
  margin: 6px auto 14px;
  font-size: 12px;
  color: var(--muted);
  word-break: break-word;
}
.book-reader__retry-btn {
  height: 36px;
  padding: 0 18px;
  border: 1px solid var(--line-strong);
  border-radius: 8px;
  background: var(--panel);
  color: var(--text);
  font-size: 13px;
  cursor: pointer;
}
.book-reader__statusbar {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 14px;
  flex: none;
  contain: layout style;
  min-height: 28px;
  padding: 3px 12px max(3px, env(safe-area-inset-bottom));
  border-top: 1px solid var(--line);
  background: var(--panel);
  color: var(--muted);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}
.book-reader__source-credit {
  color: var(--muted);
  text-decoration: underline;
  text-underline-offset: 2px;
}
.book-toc-fade-enter-active,
.book-toc-fade-leave-active {
  transition:
    opacity 0.14s ease,
    transform 0.14s ease;
}
.book-toc-fade-enter-from,
.book-toc-fade-leave-to {
  opacity: 0;
  transform: translateY(-4px);
}
@media (max-width: 1220px) {
  .book-reader__toolbar {
    display: flex;
    flex-wrap: wrap;
    justify-content: space-between;
    padding: 6px 10px;
    gap: 6px 10px;
  }
  .book-reader__toolbar-left {
    flex: 1 1 160px;
    min-width: 0;
  }
  .book-reader__toolbar-right {
    flex: 0 0 auto;
    margin-left: auto;
  }
  .book-reader__toolbar-center {
    order: 3;
    flex: 1 0 100%;
    width: 100%;
    flex-wrap: wrap;
    justify-content: center;
    padding-top: 6px;
    border-top: 1px solid color-mix(in srgb, var(--line) 65%, transparent);
  }
}
@media (max-width: 960px) {
  .book-reader__desktop-only {
    display: none !important;
  }
}
@media (max-width: 640px) {
  .book-reader__title {
    display: none;
  }
  .book-reader__viewport {
    padding: 10px 8px 20px;
  }
  .book-reader__readout {
    display: none;
  }
}
</style>
