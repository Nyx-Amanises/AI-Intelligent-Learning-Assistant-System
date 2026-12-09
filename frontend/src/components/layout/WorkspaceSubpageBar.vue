<template>
  <nav class="subpage-bar" aria-label="返回上一级">
    <RouterLink
      :to="backTarget.to"
      class="subpage-bar__back"
      :aria-label="backTarget.label"
      :title="backTarget.label"
    >
      <AppIcon name="arrow-left" :size="16" />
    </RouterLink>
    <template v-if="currentTitle">
      <span class="subpage-bar__sep" aria-hidden="true">/</span>
      <span class="subpage-bar__current" aria-current="page">{{ currentTitle }}</span>
    </template>
  </nav>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute, type RouteLocationRaw } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import { findNavigationItem, isPracticePath, type NavigationSection } from '@/config/navigation'
import { resourceReturnPath } from '@/utils/resourceNavigation'

const props = defineProps<{
  section: NavigationSection
}>()

const route = useRoute()

const currentTitle = computed(() => {
  if (route.path === '/materials' || route.path === '/resources' || isPracticePath(route.path)) return ''
  if (route.path === '/analytics') {
    const map: Record<string, string> = { overview: '学习统计', calendar: '学习日历', details: '详细统计' }
    return map[String(route.query.view || '')] || '学习统计'
  }
  if (route.path === '/profile' && route.query.view === 'account') return '个人信息'
  return findNavigationItem(route.path)?.label || props.section.label
})

const backTarget = computed<{ to: RouteLocationRaw; label: string }>(() => {
  if (route.path === '/materials' && route.query.from === 'resources') {
    return { to: resourceReturnPath(route.query), label: '返回找资料' }
  }
  if (route.query.from === 'home') {
    return { to: '/dashboard', label: '返回首页' }
  }
  if (route.path === '/resources' && route.query.from === 'mastery') {
    return { to: '/mastery', label: '返回知识掌握' }
  }
  if (props.section.key === 'library') {
    return { to: '/materials', label: '返回我的内容' }
  }
  if (props.section.key === 'insight') {
    return { to: '/analytics', label: '返回我的学习' }
  }
  if (props.section.key === 'account') {
    return { to: '/profile', label: '返回学习偏好' }
  }
  return { to: '/dashboard', label: '返回首页' }
})
</script>

<style scoped>
.subpage-bar {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  margin: 0 0 18px;
  font-size: 13px;
}

.subpage-bar__back {
  display: inline-grid;
  place-items: center;
  width: 32px;
  height: 32px;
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

.subpage-bar__back:hover {
  border-color: var(--line-strong);
  background: var(--panel-hover);
  color: var(--text);
}

.subpage-bar__back:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 2px;
}

.subpage-bar__sep {
  color: var(--line-strong);
  user-select: none;
}

.subpage-bar__current {
  color: var(--text);
  font-weight: 600;
}

@media (max-width: 760px) {
  .subpage-bar {
    display: none;
  }
}
</style>
