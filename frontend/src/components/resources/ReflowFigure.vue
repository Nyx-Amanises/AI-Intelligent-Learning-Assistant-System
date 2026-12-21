<template>
  <figure class="reader-figure" :aria-label="label">
    <div class="reader-figure__tools" role="group" :aria-label="`${label}缩放`">
      <button
        v-if="zoom !== defaultZoom"
        type="button"
        class="reader-figure__default-btn"
        :aria-label="`将 ${zoom}% 设为重排图片默认大小`"
        @click="emit('setDefaultZoom', zoom)"
      >
        设为默认
      </button>
      <button type="button" :disabled="zoom <= MIN_REFLOW_FIGURE_ZOOM" aria-label="缩小插图" @click="decreaseZoom">
        −
      </button>
      <button
        type="button"
        :aria-label="`恢复插图默认大小 ${defaultZoom}%`"
        :title="`恢复默认大小（${defaultZoom}%）`"
        @click="zoom = defaultZoom"
      >
        {{ zoom }}%
      </button>
      <button type="button" :disabled="zoom >= MAX_REFLOW_FIGURE_ZOOM" aria-label="放大插图" @click="increaseZoom">
        +
      </button>
    </div>
    <div ref="frame" class="reader-figure__frame" tabindex="0" :aria-label="label">
      <img
        :src="detailUrl || block.imageUrl"
        :alt="label"
        :width="block.imageWidth"
        :height="block.imageHeight"
        :style="{ width: `${zoom}%` }"
        decoding="async"
        loading="lazy"
      />
    </div>
  </figure>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import type { PDFPageProxy, RenderTask } from 'pdfjs-dist'
import type { ReadingBlock } from '@/utils/pdfReadingLayout'
import {
  DEFAULT_REFLOW_FIGURE_ZOOM,
  MAX_REFLOW_FIGURE_ZOOM,
  MIN_REFLOW_FIGURE_ZOOM,
  REFLOW_FIGURE_ZOOM_STEP,
  clampReflowFigureZoom
} from '@/composables/useReaderPrefs'

const props = withDefaults(
  defineProps<{
    block: ReadingBlock
    pageNumber: number
    getPage: (pageNumber: number) => Promise<PDFPageProxy> | undefined
    defaultZoom?: number
  }>(),
  {
    defaultZoom: DEFAULT_REFLOW_FIGURE_ZOOM
  }
)
const emit = defineEmits<{
  setDefaultZoom: [zoom: number]
}>()

const defaultZoom = computed(() => clampReflowFigureZoom(props.defaultZoom))
const label = computed(() => `第 ${props.pageNumber} 页图解`)
const frame = ref<HTMLElement>()
const frameWidth = ref(0)
const visible = ref(false)
const zoom = ref(defaultZoom.value)
const detailUrl = ref('')
let renderedWidth = 0
let resize: ResizeObserver | undefined
let intersection: IntersectionObserver | undefined

function decreaseZoom() {
  zoom.value = Math.max(MIN_REFLOW_FIGURE_ZOOM, zoom.value - REFLOW_FIGURE_ZOOM_STEP)
}

function increaseZoom() {
  zoom.value = Math.min(MAX_REFLOW_FIGURE_ZOOM, zoom.value + REFLOW_FIGURE_ZOOM_STEP)
}

function releaseImage() {
  if (detailUrl.value) URL.revokeObjectURL(detailUrl.value)
  detailUrl.value = ''
  renderedWidth = 0
}

watch(
  () => props.block,
  () => {
    releaseImage()
    zoom.value = defaultZoom.value
  }
)

watch(defaultZoom, (nextDefault) => {
  zoom.value = nextDefault
})

// Retain the inexpensive preview until the visible figure needs more source pixels.
watch([() => props.block, visible, frameWidth, zoom], async ([block, inView, width, percent], _, onCleanup) => {
  const region = block.imageRegion
  if (!region || !inView || !width) return
  const aspect = (block.imageHeight || 1) / (block.imageWidth || 1)
  const target = Math.ceil(((width * percent) / 100) * Math.min(2, window.devicePixelRatio || 1))
  const pixels = Math.floor(Math.min(target, 3072, 3072 / aspect))
  if (pixels <= Math.max(block.imageWidth || 0, renderedWidth)) return

  let stale = false
  let task: RenderTask | undefined
  onCleanup(() => {
    stale = true
    task?.cancel()
  })
  const canvas = document.createElement('canvas')
  try {
    const page = await props.getPage(props.pageNumber)
    if (!page || stale) return
    const base = page.getViewport({ scale: 1 })
    const scale = pixels / (base.width * (region.rightRatio - region.leftRatio))
    const viewport = page.getViewport({ scale })
    canvas.width = pixels
    canvas.height = Math.max(1, Math.ceil(viewport.height * (region.bottomRatio - region.topRatio)))
    task = page.render({
      canvas,
      viewport,
      transform: [1, 0, 0, 1, -region.leftRatio * viewport.width, -region.topRatio * viewport.height]
    })
    await task.promise
    if (stale) return
    const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, 'image/png'))
    if (stale || !blob) return
    releaseImage()
    detailUrl.value = URL.createObjectURL(blob)
    renderedWidth = pixels
  } catch {
    // A cancelled or unavailable PDF page can still display its preview.
  } finally {
    canvas.width = canvas.height = 0
  }
})

onMounted(() => {
  if (typeof ResizeObserver !== 'undefined' && frame.value) {
    resize = new ResizeObserver(([entry]) => {
      if (entry) frameWidth.value = entry.contentRect.width
    })
    resize.observe(frame.value)
  }
  if (typeof IntersectionObserver !== 'undefined' && frame.value) {
    intersection = new IntersectionObserver(([entry]) => {
      if (entry) visible.value = entry.isIntersecting
    })
    intersection.observe(frame.value)
  }
})
onBeforeUnmount(() => {
  resize?.disconnect()
  intersection?.disconnect()
  releaseImage()
})
</script>

<style scoped>
.reader-figure {
  margin: 18px 0;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--panel);
  overflow: hidden;
}
.reader-figure__tools {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 2px;
  padding: 3px 8px;
  border-bottom: 1px solid var(--line);
}
.reader-figure__tools button {
  min-width: 32px;
  height: 30px;
  padding: 0 5px;
  border: 0;
  border-radius: 6px;
  color: var(--text-secondary);
  background: transparent;
  font: inherit;
  font-size: 14px;
  cursor: pointer;
}
.reader-figure__tools .reader-figure__default-btn {
  margin-right: auto;
  padding: 0 8px;
  color: var(--brand);
  font-size: 12px;
  font-weight: 500;
}
.reader-figure__tools button:hover:enabled {
  background: var(--bg-secondary);
}
.reader-figure__tools button:disabled {
  opacity: 0.4;
  cursor: default;
}
.reader-figure__frame {
  overflow: auto;
  -webkit-overflow-scrolling: touch;
  background: white;
}
.reader-figure img {
  display: block;
  max-width: none;
  height: auto;
  margin: 0 auto;
}
</style>
