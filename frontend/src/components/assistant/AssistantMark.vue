<template>
  <AppIcon name="assistant" :size="numericSize" />
</template>

<script setup lang="ts">
import { computed } from 'vue'
import AppIcon from '@/components/AppIcon.vue'

const props = withDefaults(defineProps<{ size?: number | string }>(), { size: 24 })

const numericSize = computed(() => {
  const n = typeof props.size === 'number' ? props.size : Number.parseFloat(String(props.size))
  return Number.isFinite(n) && n > 0 ? n : 24
})
</script>
