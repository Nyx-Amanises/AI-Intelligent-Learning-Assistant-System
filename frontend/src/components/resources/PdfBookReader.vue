<template>
  <section
    class="book-reader"
    :class="{ 'book-reader--text': textMode }"
    :aria-label="`${title}，完整教材`"
    :aria-busy="loading || rendering"
    :data-mode="textMode ? 'text' : 'original'"
  >
    <PdfBookToolbar
      v-model:toc-open="tocOpen"
      v-model:page-input="pageInput"
      :title="title"
      :show-back="showBack"
      :back-label="backLabel"
      :resource-id="resourceId"
      :loading="loading"
      :chapters="chapters"
      :chapter-index="chapterIndex"
      :text-mode="textMode"
      :scroll-mode="scrollMode"
      :fit-mode="fitMode"
      :zoom="zoom"
      :zoom-percent="zoomPercent"
      :min-zoom="MIN_ZOOM"
      :max-zoom="MAX_ZOOM"
      :zoom-step="ZOOM_STEP"
      :font-size="fontSize"
      :min-font-size="MIN_FONT_SIZE"
      :max-font-size="MAX_FONT_SIZE"
      :page-number="pageNumber"
      :total-pages="totalPages"
      @close="emit('close')"
      @select-chapter="selectChapter"
      @adjust-zoom="adjustZoom"
      @reset-zoom="resetZoom"
      @toggle-fit-mode="toggleFitMode"
      @adjust-font-size="adjustFontSize"
      @go-to-page="goToPage"
      @jump-to-page="jumpToPage"
      @toggle-scroll-mode="toggleScrollMode"
      @set-mode="setMode"
      @record-note="recordNote"
    >
      <template #toolbar-end>
        <slot name="toolbar-end" />
      </template>
    </PdfBookToolbar>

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
          <PdfReflowBlocks
            v-else-if="textPageBlocks[p]?.length"
            :blocks="textPageBlocks[p]"
            :page-number="p"
            :get-page="getFigurePage"
            :default-zoom="reflowFigureDefaultZoom"
            @set-default-zoom="setReflowFigureDefaultZoom"
          />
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
          <PdfReflowBlocks
            :blocks="readingBlocks"
            :page-number="pageNumber"
            :get-page="getFigurePage"
            :default-zoom="reflowFigureDefaultZoom"
            @set-default-zoom="setReflowFigureDefaultZoom"
          />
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
import type { PDFDocumentLoadingTask, PDFDocumentProxy, PDFPageProxy, PDFWorker, RenderTask } from 'pdfjs-dist'
import pdfWorkerUrl from 'pdfjs-dist/build/pdf.worker.min.mjs?worker&url'
import { reflowPdfText, type ReadingBlock } from '@/utils/pdfReadingLayout'
import { extractReflowFigures } from '@/utils/pdfReflowFigures'
import { createPdfReadingSource } from '@/utils/pdfReadingSource'
import { indexedPdfSource, PDF_RANGE_SIZE } from '@/utils/pdfPageIndex'
import PdfBookToolbar, { type PdfChapterItem } from './PdfBookToolbar.vue'
import PdfReflowBlocks from './PdfReflowBlocks.vue'
import PdfTextLayer from './PdfTextLayer.vue'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'
import { useLoginPrompt } from '@/composables/useLoginPrompt'
import { useReaderPrefs } from '@/composables/useReaderPrefs'
import { useRecentReading } from '@/composables/useRecentReading'
import { readStorage } from '@/utils/storage'
import './pdf-book-reader.css'

const props = defineProps<{
  url: string
  title: string
  preferOriginal?: boolean
  sourceCredit?: { label: string; url: string }
  resourceId?: number
  initialPage?: number
  showBack?: boolean
  backLabel?: string
}>()

const emit = defineEmits<{
  progress: [percentage: number]
  pageChange: [page: number]
  totalPages: [count: number]
  close: []
}>()

const { createNote } = useNoteWorkspace()
const history = useRecentReading()
const readingOwner = history.owner
watch(() => history.owner, () => emit('close'), { flush: 'sync' })
const { openLoginPrompt } = useLoginPrompt()
const { reflowFigureDefaultZoom, setReflowFigureDefaultZoom, syncReflowFigureDefaultZoom } = useReaderPrefs()
const viewport = ref<HTMLElement>()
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
const chapters = ref<PdfChapterItem[]>([])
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
let pdfWorker: PDFWorker | undefined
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
  const merged = await extractReflowFigures(page, reflowed, () => isStale() || disposed)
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

const cancelSingleRender = () => {
  ++renderVersion
  singleRenderTask?.cancel()
  singleRenderTask = undefined
  singleSelectablePage.value = undefined
  rendering.value = false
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
        await new Promise<void>((resolve) => window.requestAnimationFrame(() => resolve()))
      }
    } catch (exception) {
      if (version === continuousVersion) activeContinuousTasks.delete(p)
      if (!(exception instanceof Error && exception.name === 'RenderingCancelledException')) {
        // 单页偶发失败不中断其他页面滚动阅读。
      }
    }
  }
  if (version === continuousVersion && centerPage === pageNumber.value && !isScrolling.value && !centerOnly) {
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
  if (!disposed && history.owner === readingOwner) history.savePosition(props.url, pageIdx)
}

const getFigurePage = (pageIndex: number) => pdfDoc?.getPage(pageIndex)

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
    if (version === renderVersion && !disposed) {
      singleRenderTask = undefined
      rendering.value = false
    }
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

// 分段读取失败后 PDF.js 可能一直等待旧 worker 的终止回执。
// 每次打开文档独占 worker，后台清理旧任务，超时只终止它自己的 worker。
const releaseDocument = async () => {
  const task = loadingTask
  const worker = pdfWorker
  loadingTask = undefined
  pdfWorker = undefined
  if (!task && !worker) return
  let timeout: ReturnType<typeof setTimeout> | undefined
  try {
    const deadline = new Promise<void>((resolve) => { timeout = setTimeout(resolve, 2000) })
    await Promise.race([task?.destroy(), deadline])
  } catch {
    // 已失效的文档无需重试销毁，直接释放 worker。
  } finally {
    clearTimeout(timeout)
    worker?.destroy()
  }
}

const loadBook = async (usePageIndex = true, resumePage?: number) => {
  const version = ++loadVersion
  bookRequest?.abort()
  const controller = new AbortController()
  bookRequest = controller
  ++chapterVersion
  cancelSingleRender()
  cancelContinuousRenders()
  void releaseDocument()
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
    const pdf = await import('pdfjs-dist')
    if (version !== loadVersion || disposed) return
    if (!/^(?:\/open-books|\/api\/resources\/files)\/[a-z0-9-]+\/book\.pdf(?:\?v=[a-zA-Z0-9._-]+)?$/.test(props.url))
      throw new Error('Invalid document path')
    const cleanUrl = canonicalDocUrl(props.url)
    pdf.GlobalWorkerOptions.workerSrc = pdfWorkerUrl
    const fallback = () => {
      if (version === loadVersion && !controller.signal.aborted && !disposed) {
        void loadBook(false, pdfDoc ? pageNumber.value : undefined)
      }
    }
    const source = usePageIndex
      ? await indexedPdfSource(props.url, pdf.PDFDataRangeTransport, controller.signal, fallback)
      : { url: props.url }
    if (version !== loadVersion || disposed) return
    pdfWorker = new pdf.PDFWorker()
    loadingTask = pdf.getDocument({
      ...source,
      worker: pdfWorker,
      rangeChunkSize: PDF_RANGE_SIZE,
      // 索引分段失败时直接读取原文件，避免再次按同一批失败的区间请求。
      disableRange: !usePageIndex,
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

    const remembered = history.readPosition(cleanUrl) ?? 1
    const initialPage = resumePage ?? props.initialPage
    const requestedPage = initialPage && Number.isSafeInteger(initialPage) && initialPage > 0 ? initialPage : remembered
    pageNumber.value = Math.max(1, Math.min(book.numPages, Math.floor(requestedPage)))
    pageInput.value = String(pageNumber.value)
    emit('pageChange', pageNumber.value)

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
    if (version !== loadVersion || disposed) return

    // 目录不依赖邻页预渲染，切换缩放也不必等待旧的渲染任务。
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
    await renderActiveView()
  } catch (exception) {
    if (version === loadVersion && !disposed) {
      controller.abort()
      void releaseDocument()
      loading.value = false
      error.value = true
      errorDetail.value = exception instanceof Error && exception.message ? exception.message : ''
    }
  }
}

watch(pageNumber, (value) => {
  pageInput.value = String(value)
  if (!loading.value) emit('pageChange', value)
  if (!scrollMode.value) {
    if (pdfDoc && !loading.value) saveReadingPosition(value)
    readingBlocks.value = []
    viewport.value?.scrollTo(0, 0)
    void renderActiveView()
    return
  }
  if (pageSideEffectTimer) clearTimeout(pageSideEffectTimer)
  pageSideEffectTimer = setTimeout(() => {
    pageSideEffectTimer = undefined
    if (disposed) return
    if (pdfDoc && !loading.value) saveReadingPosition(pageNumber.value)
  }, 260)
})

watch([textMode, scrollMode], () => {
  if (scrollMode.value) cancelSingleRender()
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

watch([zoom, fitMode, width, () => fitMode.value === 'page' ? height.value : 0], () => {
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
  if (pageSideEffectTimer && pdfDoc && !loading.value) saveReadingPosition(pageNumber.value)
  disposed = true
  ++chapterVersion
  ++loadVersion
  if (resizeTimer) clearTimeout(resizeTimer)
  if (scrollIdleTimer) clearTimeout(scrollIdleTimer)
  if (pageSideEffectTimer) clearTimeout(pageSideEffectTimer)
  clearIdleTextTimers()
  if (scrollSyncFrame) window.cancelAnimationFrame(scrollSyncFrame)
  observer?.disconnect()
  cancelSingleRender()
  cancelContinuousRenders()
  ++textStreamVersion
  for (const key of Object.keys(textPageBlocks)) delete textPageBlocks[Number(key)]
  loadingTextPages.clear()
  readingSource?.dispose()
  bookRequest?.abort()
  void releaseDocument()
})
</script>
