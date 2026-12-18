<template>
  <span class="brand-logo" :class="{ 'brand-logo--mark': variant === 'mark' }" :aria-label="APP_NAME">
    <img :src="xingyueMark" class="brand-logo__img" :alt="APP_NAME" />
    <span v-if="variant !== 'mark'" class="brand-logo__text">{{ APP_NAME }}</span>
  </span>
</template>

<script setup lang="ts">
import xingyueMark from '@/assets/brand/xingyue-mark.png'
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
  user-select: none;
}

.brand-logo__img {
  display: block;
  width: 28px;
  height: 28px;
  border-radius: 7px;
  object-fit: cover;
  flex-shrink: 0;
}

.brand-logo--mark .brand-logo__img {
  width: 26px;
  height: 26px;
}

.brand-logo__text {
  color: var(--text);
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 0.02em;
}
</style>
