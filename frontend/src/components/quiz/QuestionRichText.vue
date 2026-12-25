<template>
  <LearningNoteContent class="question-rich-text" :text="renderedText" />
</template>

<script setup lang="ts">
import { computed } from 'vue'
import LearningNoteContent from '@/components/LearningNoteContent.vue'

const props = defineProps<{
  text?: string | null
  prefix?: string
}>()

const renderedText = computed(() => {
  const raw = (props.text || '').trim()
  if (!raw) return ''
  return props.prefix ? `${props.prefix}${raw}` : raw
})
</script>

<style scoped>
.question-rich-text :deep(.learning-note__paragraph) {
  margin: 0 0 8px;
  font-size: inherit;
  font-weight: inherit;
  line-height: inherit;
  color: inherit;
}
.question-rich-text :deep(.learning-note__paragraph:last-child) {
  margin-bottom: 0;
}
.question-rich-text :deep(.learning-note__figure) {
  margin: 10px 0 4px;
}
.question-rich-text :deep(.learning-note__image) {
  max-width: min(100%, 520px);
  max-height: 360px;
  object-fit: contain;
  border-radius: 8px;
  border: 1px solid var(--line);
  background: #fff;
  cursor: zoom-in;
}
.question-rich-text :deep(.learning-note__figcaption) {
  margin-top: 4px;
  font-size: 12px;
  font-weight: 400;
  color: var(--muted);
}
</style>
