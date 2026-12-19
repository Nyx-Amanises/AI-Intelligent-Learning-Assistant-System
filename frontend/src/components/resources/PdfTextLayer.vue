<template>
  <div
    ref="container"
    class="pdf-selectable-text"
    :class="{ 'is-selecting': isSelecting }"
    :style="{ '--total-scale-factor': scale * page.userUnit }"
    @pointerdown="handlePointerDown"
  />
</template>

<script setup lang="ts">
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
import type { PDFPageProxy, TextLayer } from 'pdfjs-dist'

const props = defineProps<{ page: PDFPageProxy; scale: number }>()
const container = ref<HTMLElement>()
const isSelecting = ref(false)
let layer: TextLayer | undefined
let revision = 0

function resetEndOfContent() {
  const element = container.value
  const endEl = element?.querySelector<HTMLElement>('.endOfContent')
  if (endEl) endEl.style.top = ''
  isSelecting.value = false
}

function handlePointerDown(event: PointerEvent) {
  if (event.button !== 0) return
  const element = container.value
  if (!element) return
  const endEl = element.querySelector<HTMLElement>('.endOfContent')
  if (endEl) {
    // PDF.js 官方防溢出选区技巧：拖动起点时将 endOfContent 顶边挪到当前行下方，
    // 鼠标微偏到空白区域时选区停在当前行尾，不会误吞后面整段甚至整页文字。
    const rect = element.getBoundingClientRect()
    const relativeY = Math.max(0, Math.min(rect.height, event.clientY - rect.top))
    endEl.style.top = `${relativeY}px`
  }
  isSelecting.value = true
}

function handleGlobalPointerUp() {
  if (isSelecting.value) {
    resetEndOfContent()
  }
}

window.addEventListener('pointerup', handleGlobalPointerUp, { passive: true })
window.addEventListener('pointercancel', handleGlobalPointerUp, { passive: true })

watch(
  () => [props.page, props.scale],
  async () => {
    const current = ++revision
    layer?.cancel()
    await nextTick()
    const element = container.value
    if (!element || current !== revision) return
    element.replaceChildren()
    try {
      const { TextLayer } = await import('pdfjs-dist')
      if (current !== revision) return
      layer = new TextLayer({
        textContentSource: props.page.streamTextContent(),
        container: element,
        viewport: props.page.getViewport({ scale: props.scale })
      })
      await layer.render()
      if (current !== revision) return
      if (!element.querySelector('.endOfContent')) {
        const endOfContent = document.createElement('div')
        endOfContent.className = 'endOfContent'
        element.append(endOfContent)
      }
    } catch {
      // A missing text layer must not prevent viewing image-only/scanned pages.
      if (current === revision) element.replaceChildren()
    }
  },
  { immediate: true, flush: 'post' }
)
onBeforeUnmount(() => {
  revision++
  layer?.cancel()
  window.removeEventListener('pointerup', handleGlobalPointerUp)
  window.removeEventListener('pointercancel', handleGlobalPointerUp)
})
</script>

<style scoped>
/* PDF.js 5.4 writes font-size, scaleX and glyph rotation on each span inline.
   Its measuring canvas is appended to body and must stay outside page layout. */
:global(canvas.hiddenCanvasElement) {
  position: absolute;
  top: 0;
  left: 0;
  width: 0;
  height: 0;
  display: none;
}
.pdf-selectable-text {
  --scale-round-x: 1px;
  --scale-round-y: 1px;
  position: absolute;
  inset: 0;
  z-index: 1;
  overflow: clip;
  text-align: initial;
  line-height: 1;
  -webkit-text-size-adjust: none;
  text-size-adjust: none;
  forced-color-adjust: none;
  transform-origin: 0 0;
  user-select: text;
  /* 整层统一设置透明度并配合纯色选区，防止相邻字块与行间重叠时颜色叠加变深。 */
  opacity: 0.28;
}
.pdf-selectable-text :deep(:is(span, br)) {
  position: absolute;
  color: transparent;
  -webkit-text-fill-color: transparent;
  white-space: pre;
  cursor: text;
  transform-origin: 0% 0%;
}
/* 仅横向微补相邻字块缝隙，纵向不向外扩 padding，避免鼠标扫到行间空白误触下一段。 */
.pdf-selectable-text :deep(span:not(.markedContent):not([role='img'])) {
  padding: 0 0.06em 0 0;
}
.pdf-selectable-text :deep(span.markedContent) {
  top: 0;
  height: 0;
}
.pdf-selectable-text :deep(> :not(.markedContent)),
.pdf-selectable-text :deep(.markedContent span:not(.markedContent)) {
  z-index: 1;
}
.pdf-selectable-text :deep(span[role='img']) {
  user-select: none;
  cursor: default;
}
.pdf-selectable-text :deep(.endOfContent) {
  display: block;
  position: absolute;
  inset: 100% 0 0;
  z-index: -1;
  cursor: default;
  user-select: none;
}
.pdf-selectable-text.is-selecting :deep(.endOfContent) {
  top: 0;
  z-index: 0;
}
/* 选区使用不透明纯色，由容器 opacity 统一合成，避免行间与 span 重叠处出现深蓝条纹。 */
.pdf-selectable-text :deep(::selection) {
  color: transparent;
  -webkit-text-fill-color: transparent;
  background: rgb(37 118 255);
}
:global(html[data-theme='dark'] .pdf-selectable-text) {
  opacity: 0.34;
}
:global(html[data-theme='dark'] .pdf-selectable-text ::selection) {
  background: rgb(96 165 250);
}
.pdf-selectable-text :deep(br::selection) {
  color: transparent;
  -webkit-text-fill-color: transparent;
  background: transparent;
}
.pdf-selectable-text[data-main-rotation='90'] {
  transform: rotate(90deg) translateY(-100%);
}
.pdf-selectable-text[data-main-rotation='180'] {
  transform: rotate(180deg) translate(-100%, -100%);
}
.pdf-selectable-text[data-main-rotation='270'] {
  transform: rotate(270deg) translateX(-100%);
}
</style>
