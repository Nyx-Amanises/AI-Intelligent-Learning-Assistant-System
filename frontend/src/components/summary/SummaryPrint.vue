<template>
  <Teleport to="body">
    <article v-if="printing" ref="sheet" class="summary-print" inert>
      <h1>{{ printing.title }}</h1>
      <p v-if="printing.mock">这份总结由演示模式生成，内容仅供体验。</p>
      <LearningNoteContent :text="printing.text" />
    </article>
  </Teleport>
</template>

<script setup lang="ts">
import { nextTick, onBeforeUnmount, ref } from 'vue'
import { ElMessage } from 'element-plus'
import LearningNoteContent from '@/components/LearningNoteContent.vue'
import { renderMathInContainer } from '@/utils/markdownMath'

const sheet = ref<HTMLElement>()
const printing = ref<{ title: string; text: string; mock: boolean }>()
let cleanupTimer: number | undefined
const PREPARE_TIMEOUT_MS = 10000

const clear = () => {
  window.removeEventListener('afterprint', clear)
  window.clearTimeout(cleanupTimer)
  printing.value = undefined
}

// 使用独立的连续排版区域，避免打印侧栏或只输出阅读弹窗可视区域。
const print = async (title: string, text: string, mock: boolean) => {
  if (printing.value) return
  printing.value = { title, text, mock }
  try {
    await nextTick()
    if (!sheet.value) return
    // 打印副本在屏幕外，浏览器不会自动请求懒加载图片。
    const images = Array.from(sheet.value.querySelectorAll('img'))
    for (const image of images) image.loading = 'eager'
    const deadline = Date.now() + PREPARE_TIMEOUT_MS
    await renderMathInContainer(sheet.value)
    while (sheet.value && Date.now() < deadline &&
      (sheet.value.querySelector('.mermaid-card__loading') || images.some(image => !image.complete))) {
      await new Promise(resolve => window.setTimeout(resolve, 100))
    }
    if (!sheet.value) return
    if (images.some(image => !image.complete || !image.naturalWidth)) {
      ElMessage.warning('部分图片加载失败或超时，请检查图片链接和网络后重新打印')
      clear()
      return
    }
    if (sheet.value.querySelector('.mermaid-card__loading')) {
      ElMessage.warning('图表加载时间较长，请稍后再试')
      clear()
      return
    }
    await document.fonts?.ready
    if (!sheet.value) return
    window.addEventListener('afterprint', clear, { once: true })
    window.print()
    if (printing.value) cleanupTimer = window.setTimeout(clear, 1000)
  } catch {
    clear()
    ElMessage.error('无法打开打印窗口，请检查浏览器的打印设置')
  }
}

onBeforeUnmount(clear)
defineExpose({ print })
</script>

<style>
.summary-print {
  position: fixed;
  top: 0;
  left: -200vw;
  width: 180mm;
  opacity: 0;
  pointer-events: none;
}
@media print {
  html:has(.summary-print), body:has(.summary-print) {
    height: auto !important;
    overflow: visible !important;
    background: white !important;
  }
  body:has(.summary-print) > :not(.summary-print),
  .summary-print .learning-note__copy,
  .summary-print .gen-ui__action-btn,
  .summary-print .gen-ui__followup,
  .summary-print .gen-ui__reset,
  .summary-print .mermaid-card__bar,
  .summary-print .learning-note__table-bar {
    display: none !important;
  }
  .summary-print {
    position: static;
    width: auto;
    opacity: 1;
    overflow-wrap: anywhere;
  }
  .summary-print, .summary-print * {
    color: #111 !important;
    background: white !important;
  }
  .summary-print pre, .summary-print code {
    white-space: pre-wrap !important;
    overflow-wrap: anywhere !important;
  }
  .summary-print table {
    width: 100%;
    table-layout: fixed;
  }
  .summary-print .learning-note__table th {
    white-space: normal !important;
    overflow-wrap: anywhere;
  }
  .summary-print img {
    max-width: 100%;
    max-height: 240mm;
    object-fit: contain;
  }
  .summary-print tr, .summary-print figure {
    break-inside: avoid;
  }
}
</style>
