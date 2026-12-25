<template>
  <div class="oauth-divider"><span>或使用第三方账号继续</span></div>
  <div class="oauth-buttons">
    <button
      type="button"
      class="oauth-provider-btn"
      aria-label="使用 Google 继续"
      title="使用 Google 继续"
      :disabled="disabled || loadingProvider !== null"
      @click="emit('select', 'GOOGLE')"
    >
      <AppIcon name="google" :size="20" />
      <span>{{ loadingProvider === 'GOOGLE' ? '跳转中…' : '使用 Google 继续' }}</span>
    </button>
    <button
      type="button"
      class="oauth-provider-btn"
      aria-label="使用 GitHub 继续"
      title="使用 GitHub 继续"
      :disabled="disabled || loadingProvider !== null"
      @click="emit('select', 'GITHUB')"
    >
      <AppIcon name="github" :size="20" />
      <span>{{ loadingProvider === 'GITHUB' ? '跳转中…' : '使用 GitHub 继续' }}</span>
    </button>
  </div>
</template>

<script setup lang="ts">
import AppIcon from '@/components/AppIcon.vue'

defineProps<{
  disabled: boolean
  loadingProvider: 'GOOGLE' | 'GITHUB' | null
}>()

const emit = defineEmits<{
  select: [provider: 'GOOGLE' | 'GITHUB']
}>()
</script>
