<template>
  <template v-for="(run, index) in runs" :key="index">
    <sup v-if="run.script === 'sup'" class="book-text-run book-text-run--sup" :style="runStyle(run)">{{
      run.text
    }}</sup>
    <sub v-else-if="run.script === 'sub'" class="book-text-run book-text-run--sub" :style="runStyle(run)">{{
      run.text
    }}</sub>
    <span v-else class="book-text-run" :style="runStyle(run)">{{ run.text }}</span>
  </template>
</template>

<script setup lang="ts">
import { getPdfReadingColorStyle } from '@/utils/pdfReadingContrast'
import type { ReadingRun } from '@/utils/pdfReadingLayout'

defineProps<{ runs: ReadingRun[] }>()

const runStyle = (run: ReadingRun) => ({
  ...getPdfReadingColorStyle(run.color),
  fontWeight: run.bold ? 700 : undefined,
  fontStyle: run.italic ? 'italic' : undefined,
  fontFamily: run.monospace ? 'ui-monospace, SFMono-Regular, Consolas, monospace' : undefined
})
</script>

<style scoped>
.book-text-run {
  -webkit-box-decoration-break: clone;
  box-decoration-break: clone;
}
.book-text-run--sup,
.book-text-run--sub {
  position: relative;
  font-size: 0.74em;
  line-height: 0;
  vertical-align: baseline;
}
.book-text-run--sup {
  top: -0.42em;
}
.book-text-run--sub {
  bottom: -0.22em;
}
</style>
