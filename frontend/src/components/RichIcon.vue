<template>
  <!-- eslint-disable vue/no-v-html -->
  <svg
    class="rich-icon"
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
  }>(),
  {
    size: 20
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
</style>
