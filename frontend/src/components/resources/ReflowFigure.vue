<template>
  <figure class="reader-figure" :aria-label="label">
    <div class="reader-figure__tools" role="group" :aria-label="`${label}缩放`">
      <button type="button" :disabled="zoom <= 50" aria-label="缩小插图" @click="zoom -= 25">−</button>
      <button type="button" aria-label="恢复插图栏宽" title="恢复栏宽" @click="zoom = 100">{{ zoom }}%</button>
      <button type="button" :disabled="zoom >= 250" aria-label="放大插图" @click="zoom += 25">+</button>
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

const props = defineProps<{
  block: ReadingBlock
  pageNumber: number
  getPage: (pageNumber: number) => Promise<PDFPageProxy> | undefined
}>()
const label = computed(() => `第 ${props.pageNumber} 页图解`)
const frame = ref<HTMLElement>()
const frameWidth = ref(0)
const visible = ref(false)
const zoom = ref(100)
const detailUrl = ref('')
let renderedWidth = 0
let resize: ResizeObserver
let intersection: IntersectionObserver

function releaseImage() {
  if (detailUrl.value) URL.revokeObjectURL(detailUrl.value)
  detailUrl.value = ''
  renderedWidth = 0
}

watch(
  () => props.block,
  () => {
    releaseImage()
    zoom.value = 100
  }
)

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
  resize = new ResizeObserver(([entry]) => {
    frameWidth.value = entry.contentRect.width
  })
  intersection = new IntersectionObserver(([entry]) => {
    visible.value = entry.isIntersecting
  })
  resize.observe(frame.value!)
  intersection.observe(frame.value!)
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
.reader-figure__tools button:hover:enabled {
  background: var(--bg-secondary);
}
.reader-figure__tools button:disabled {
  opacity: 0.4;
  cursor: default;
}
.reader-figure__frame {
  overflow: auto;
  background: white;
}
.reader-figure img {
  display: block;
  max-width: none;
  height: auto;
  margin: 0 auto;
}
</style>
