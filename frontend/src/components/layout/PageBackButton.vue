<template>
  <button
    v-if="!to && sourceBack"
    type="button"
    class="page-back-btn"
    :aria-label="sourceBack.label"
    :title="sourceBack.label"
    @click="sourceBack.go()"
  >
    <AppIcon name="arrow-left" :size="22" />
  </button>
  <RouterLink
    v-else
    :to="resolved.to"
    class="page-back-btn"
    :aria-label="resolved.label"
    :title="resolved.label"
  >
    <AppIcon name="arrow-left" :size="22" />
  </RouterLink>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute, type RouteLocationRaw } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import { useSourceNavigation } from '@/composables/useSourceNavigation'
import { findSection } from '@/config/navigation'
import { resourceReturnPath } from '@/utils/resourceNavigation'

const props = defineProps<{
  to?: RouteLocationRaw
  label?: string
}>()

const route = useRoute()
const { sourceBack } = useSourceNavigation()

const resolved = computed<{ to: RouteLocationRaw; label: string }>(() => {
  if (props.to) {
    return { to: props.to, label: props.label || '返回上一级' }
  }
  if (route.path === '/materials' && route.query.from === 'resources') {
    return { to: resourceReturnPath(route.query), label: '返回找资料' }
  }
  if (route.query.from === 'home') {
    return { to: '/resources', label: '返回找资料' }
  }
  if (route.path === '/resources' && route.query.from === 'mastery') {
    return { to: '/mastery', label: '返回知识掌握' }
  }
  if (route.path === '/mastery' && route.query.from === 'content') {
    return { to: '/materials', label: '返回我的内容' }
  }
  const section = findSection(route.path)
  if (section?.key === 'library') {
    return { to: '/materials', label: '返回我的内容' }
  }
  if (section?.key === 'insight') {
    return { to: '/analytics', label: '返回我的学习' }
  }
  if (section?.key === 'account') {
    return { to: '/profile', label: '返回学习偏好' }
  }
  return { to: '/resources', label: '返回找资料' }
})
</script>

<style scoped>
.page-back-btn {
  display: inline-grid;
  flex: 0 0 38px;
  place-items: center;
  width: 38px;
  height: 38px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--text-secondary);
  text-decoration: none;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease,
    transform var(--duration-fast) ease;
}

.page-back-btn:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.page-back-btn:active {
  transform: scale(0.94);
}

.page-back-btn:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 2px;
}

@media (max-width: 760px) {
  .page-back-btn {
    display: none;
  }
}
</style>
