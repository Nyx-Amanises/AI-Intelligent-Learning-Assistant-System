<template>
  <span class="type-badge" :style="{ '--badge-size': size + 'px' }" aria-hidden="true">
    <img class="type-badge__img" :src="iconSrc" :width="size" :height="size" alt="" decoding="async" />
  </span>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import htmlIcon from '@/assets/icons/file-types/html.svg'
import jpegIcon from '@/assets/icons/file-types/jpeg.svg'
import otherIcon from '@/assets/icons/file-types/other.svg'
import pdfIcon from '@/assets/icons/file-types/pdf.svg'
import pngIcon from '@/assets/icons/file-types/png.svg'
import pptIcon from '@/assets/icons/file-types/ppt.svg'
import txtIcon from '@/assets/icons/file-types/txt.svg'
import wordIcon from '@/assets/icons/file-types/word.svg'

/** 资料文件类型图标：按资料类型与文件名后缀匹配常见文档 SVG 图标。纯装饰，类型文字另在正文中给出。 */
const props = withDefaults(defineProps<{ type?: string | null; filename?: string | null; size?: number }>(), {
  type: '',
  filename: '',
  size: 36
})

const iconSrc = computed(() => {
  const kind = String(props.type || '')
    .trim()
    .toUpperCase()
  const name = String(props.filename || '')
    .trim()
    .toLowerCase()

  if (kind === 'PDF') return pdfIcon
  if (kind === 'DOCX' || kind === 'DOC' || kind === 'WORD') return wordIcon
  if (kind === 'PPTX' || kind === 'PPT') return pptIcon
  if (kind === 'TXT' || kind === 'TEXT' || kind === 'MARKDOWN' || kind === 'MD') return txtIcon
  if (kind === 'WEB' || kind === 'HTML' || kind === 'HTM' || kind === 'URL') return htmlIcon
  if (kind === 'PNG') return pngIcon
  if (kind === 'JPG' || kind === 'JPEG') return jpegIcon
  if (kind === 'IMAGE' || kind === 'IMG') {
    return /\.jpe?g(\?|$)/i.test(name) ? jpegIcon : pngIcon
  }

  // 当未传或无法识别枚举类型时，按文件名后缀兜底匹配
  if (/\.pdf(\?|$)/i.test(name)) return pdfIcon
  if (/\.docx?(\?|$)/i.test(name)) return wordIcon
  if (/\.pptx?(\?|$)/i.test(name)) return pptIcon
  if (/\.(txt|md|markdown)(\?|$)/i.test(name)) return txtIcon
  if (/\.html?(\?|$)/i.test(name)) return htmlIcon
  if (/\.png(\?|$)/i.test(name)) return pngIcon
  if (/\.jpe?g(\?|$)/i.test(name)) return jpegIcon
  return otherIcon
})
</script>

<style scoped>
.type-badge {
  display: inline-grid;
  flex: 0 0 var(--badge-size);
  place-items: center;
  width: var(--badge-size);
  height: var(--badge-size);
  user-select: none;
}

.type-badge__img {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: contain;
  filter: drop-shadow(0 1px 2px rgb(24 34 31 / 8%));
}
</style>
