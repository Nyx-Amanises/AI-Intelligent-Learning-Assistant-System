<template>
  <img
    class="assistant-mark"
    :src="aiAssistantIcon"
    :style="{ width: widthValue, height: heightValue }"
    alt=""
    aria-hidden="true"
    decoding="async"
  />
</template>

<script setup lang="ts">
import { computed } from 'vue'
import aiAssistantIcon from '@/assets/icons/ai-assistant.svg'

const props = withDefaults(defineProps<{ size?: number | string }>(), { size: 28 })

const numericSize = computed(() => {
  const n = typeof props.size === 'number' ? props.size : Number.parseFloat(String(props.size))
  return Number.isFinite(n) && n > 0 ? n : 28
})

/** 保持原 SVG 1218:1024 纵横比，视觉视觉居中不裁切。 */
const heightValue = computed(() => `${numericSize.value}px`)
const widthValue = computed(() => `${Math.round(numericSize.value * (1218 / 1024) * 10) / 10}px`)
</script>

<style scoped>
.assistant-mark {
  display: block;
  flex-shrink: 0;
  object-fit: contain;
  pointer-events: none;
  user-select: none;
}
</style>
