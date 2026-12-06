<template>
  <!-- eslint-disable vue/no-v-html -->
  <svg
    class="rich-icon"
    :class="`rich-icon--${tone}`"
    :width="sizeValue"
    :height="sizeValue"
    :viewBox="icon.viewBox"
    fill="none"
    aria-hidden="true"
    focusable="false"
    v-html="icon.body"
  />
  <!-- eslint-enable vue/no-v-html -->
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { RICH_ICONS, type RichIconName } from '@/assets/icons/iconifyIcons'

const props = withDefaults(
  defineProps<{
    name: RichIconName
    size?: number | string
    tone?: 'default' | 'inherit' | 'warn' | 'muted'
  }>(),
  {
    size: 20,
    tone: 'default'
  }
)

const sizeValue = computed(() => (typeof props.size === 'number' ? `${props.size}px` : props.size))
const icon = computed(() => RICH_ICONS[props.name])
</script>

<style scoped>
.rich-icon {
  display: block;
  flex: 0 0 auto;
}
.rich-icon--default {
  --rich-ink: var(--text);
  --rich-accent: var(--brand);
}
.rich-icon--inherit {
  --rich-ink: currentColor;
  --rich-accent: currentColor;
}
.rich-icon--warn {
  --rich-ink: var(--text);
  --rich-accent: var(--red);
}
.rich-icon--muted {
  --rich-ink: var(--muted);
  --rich-accent: var(--brand);
}
</style>
