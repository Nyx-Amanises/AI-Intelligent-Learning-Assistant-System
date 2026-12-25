<template>
  <template v-for="(block, index) in blocks" :key="index">
    <ReflowFigure
      v-if="block.type === 'figure' && block.imageUrl"
      :block="block"
      :page-number="pageNumber"
      :get-page="getPage"
      :default-zoom="defaultZoom"
      @set-default-zoom="(value) => emit('set-default-zoom', value)"
    />
    <h3 v-else-if="block.type === 'heading'"><BookTextRuns :runs="block.runs" /></h3>
    <pre v-else-if="block.type === 'code'"><code><BookTextRuns :runs="block.runs" /></code></pre>
    <p v-else :class="{ 'book-reader__caption': block.type === 'caption' }">
      <BookTextRuns :runs="block.runs" />
    </p>
  </template>
</template>

<script setup lang="ts">
import type { PDFPageProxy } from 'pdfjs-dist'
import type { ReadingBlock } from '@/utils/pdfReadingLayout'
import BookTextRuns from './BookTextRuns.vue'
import ReflowFigure from './ReflowFigure.vue'

defineProps<{
  blocks: ReadingBlock[]
  pageNumber: number
  getPage: (pageIndex: number) => Promise<PDFPageProxy> | undefined
  defaultZoom: number
}>()

const emit = defineEmits<{
  'set-default-zoom': [value: number]
}>()
</script>
