<template>
  <div ref="container" class="pdf-selectable-text" :style="{ '--total-scale-factor': scale * page.userUnit }" />
</template>

<script setup lang="ts">
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
import type { PDFPageProxy, TextLayer } from 'pdfjs-dist'

const props = defineProps<{ page: PDFPageProxy; scale: number }>()
const container = ref<HTMLElement>()
let layer: TextLayer | undefined
let revision = 0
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
  opacity: 0.28;
  mix-blend-mode: multiply;
  -webkit-text-size-adjust: none;
  text-size-adjust: none;
  forced-color-adjust: none;
  transform-origin: 0 0;
  user-select: text;
}
:global([data-theme='dark']) .pdf-selectable-text {
  opacity: 0.36;
  mix-blend-mode: screen;
}
.pdf-selectable-text :deep(:is(span, br)) {
  position: absolute;
  color: transparent;
  -webkit-text-fill-color: transparent;
  white-space: pre;
  cursor: text;
  transform-origin: 0% 0%;
}
/* 轻微向右与向下扩展透明 span 选区盒，弥合 PDF.js 相邻字块间的白色细缝；
   因为 transform-origin 锚定在左上角 (0%, 0%)，字形定位不偏移，且整层统一 opacity 下重叠区无色差。 */
.pdf-selectable-text :deep(span:not(.markedContent):not([role='img'])) {
  padding: 0 0.18em 0.08em 0;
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
/* 在整层 opacity 合成组内使用 100% 不透明纯蓝选区：
   重叠 span 不再产生双重透明度叠深色条，且文字保持透明不出现重影。 */
.pdf-selectable-text :deep(::selection) {
  color: transparent;
  -webkit-text-fill-color: transparent;
  background: rgb(37 118 255);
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
