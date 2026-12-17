<template>
  <span class="brand-logo" :class="{ 'brand-logo--mark': variant === 'mark' }" :aria-label="APP_NAME">
    <AppIcon name="book-open" :size="variant === 'mark' ? 22 : 24" />
    <span v-if="variant !== 'mark'" class="brand-logo__text">{{ APP_NAME }}</span>
  </span>
</template>

<script setup lang="ts">
import AppIcon from '@/components/AppIcon.vue'
import { APP_NAME } from '@/config/brand'

withDefaults(defineProps<{ variant?: 'horizontal' | 'mark' }>(), {
  variant: 'horizontal'
})
</script>

<style scoped>
.brand-logo {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
  color: var(--nav-active, #1677ff);
  user-select: none;
}

.brand-logo__text {
  color: var(--text);
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 0.01em;
}
</style>
