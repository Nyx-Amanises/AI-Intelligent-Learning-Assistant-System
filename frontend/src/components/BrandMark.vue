<template>
  <svg
    class="brand-mark"
    :width="size"
    :height="size"
    viewBox="0 0 64 64"
    fill="none"
    aria-hidden="true"
    focusable="false"
  >
    <rect class="brand-mark__mint" x="11" y="31" width="11" height="23" rx="5.5" />
    <rect class="brand-mark__coral" x="26.5" y="21" width="11" height="33" rx="5.5" />
    <rect class="brand-mark__navy" x="42" y="26" width="11" height="28" rx="5.5" />
    <path
      class="brand-mark__star"
      d="M47.5 8.5 Q48.5 15 54.5 16 Q48.5 17 47.5 23.5 Q46.5 17 40.5 16 Q46.5 15 47.5 8.5 Z"
    />
  </svg>
</template>

<script setup lang="ts">
withDefaults(defineProps<{ size?: number | string }>(), {
  size: 36
})
</script>

<style scoped>
.brand-mark {
  display: block;
  flex-shrink: 0;
}

.brand-mark__mint {
  fill: #7ec4b8;
}

.brand-mark__coral {
  fill: #f29f7d;
}

.brand-mark__navy {
  fill: #3b527a;
}

.brand-mark__star {
  fill: #f4bc4d;
}

:global(html[data-theme='dark'] .brand-mark__mint) {
  fill: #82d0c3;
}

:global(html[data-theme='dark'] .brand-mark__coral) {
  fill: #f6af91;
}

:global(html[data-theme='dark'] .brand-mark__navy) {
  fill: #6e9ef6;
}

:global(html[data-theme='dark'] .brand-mark__star) {
  fill: #f9ce60;
}
</style>
