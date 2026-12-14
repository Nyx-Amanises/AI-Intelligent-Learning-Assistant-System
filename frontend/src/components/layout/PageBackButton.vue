<template>
  <RouterLink
    :to="resolved.to"
    class="page-back-btn"
    :aria-label="resolved.label"
    :title="resolved.label"
  >
    <AppIcon name="arrow-left" :size="18" />
  </RouterLink>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute, type RouteLocationRaw } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import { findSection } from '@/config/navigation'
import { resourceReturnPath } from '@/utils/resourceNavigation'

const props = defineProps<{
  to?: RouteLocationRaw
  label?: string
}>()

const route = useRoute()

const resolved = computed<{ to: RouteLocationRaw; label: string }>(() => {
  if (props.to) {
    return { to: props.to, label: props.label || '返回上一级' }
  }
  if (route.path === '/materials' && route.query.from === 'resources') {
    return { to: resourceReturnPath(route.query), label: '返回找资料' }
  }
  if (route.query.from === 'home') {
    return { to: '/dashboard', label: '返回首页' }
  }
  if (route.path === '/resources' && route.query.from === 'mastery') {
    return { to: '/mastery', label: '返回知识掌握' }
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
  return { to: '/dashboard', label: '返回首页' }
})
</script>

<style scoped>
.page-back-btn {
  display: inline-grid;
  flex: 0 0 36px;
  place-items: center;
  width: 36px;
  height: 36px;
  padding: 0;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--panel);
  color: var(--text-secondary);
  text-decoration: none;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.page-back-btn:hover {
  border-color: var(--line-strong);
  background: var(--panel-hover);
  color: var(--text);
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
