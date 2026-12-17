<template>
  <aside
    class="workspace-sidebar"
    :class="{ 'is-collapsed': collapsed }"
    aria-label="左侧工作台导航"
  >
    <div class="sidebar__brand-row">
      <RouterLink
        to="/dashboard"
        class="sidebar__brand"
        :title="collapsed ? APP_NAME + ' · 返回首页' : undefined"
        :aria-label="APP_NAME + '，返回首页'"
      >
        <span class="sidebar__brand-mark" aria-hidden="true">
          <BrandLogo variant="mark" />
        </span>
        <span v-if="!collapsed" class="sidebar__brand-text">
          <strong>{{ APP_NAME }}</strong>
          <small>AI 学习工作台</small>
        </span>
      </RouterLink>
      <button
        v-if="!collapsed"
        type="button"
        class="sidebar__toggle"
        aria-label="收起侧边栏"
        title="收起侧边栏"
        @click="emit('toggle')"
      >
        <AppIcon name="panel-left-close" :size="17" />
      </button>
    </div>

    <div class="sidebar__quick">
      <button
        type="button"
        class="sidebar__ai-btn"
        :title="collapsed ? `打开 ${ASSISTANT_NAME}` : undefined"
        :aria-label="`打开${ASSISTANT_NAME}`"
        @click="emit('open-assistant')"
      >
        <AppIcon name="spark" :size="17" />
        <span v-if="!collapsed">问 {{ ASSISTANT_NAME }}</span>
      </button>
    </div>

    <nav class="sidebar__scroll" aria-label="主功能导航">
      <ul class="sidebar__list">
        <li>
          <RouterLink
            :to="homeItem.path"
            class="sidebar__item"
            :class="{ 'is-active': route.path === homeItem.path }"
            :aria-current="route.path === homeItem.path ? 'page' : undefined"
            :title="collapsed ? homeItem.label : undefined"
          >
            <AppIcon :name="homeItem.icon" :size="18" />
            <span v-if="!collapsed" class="sidebar__item-label">{{ homeItem.label }}</span>
          </RouterLink>
        </li>
      </ul>

      <section v-for="group in mainGroups" :key="group.key" class="sidebar__group">
        <p v-if="!collapsed" class="sidebar__group-title">{{ group.title }}</p>
        <span v-else class="sidebar__group-divider" aria-hidden="true" />
        <ul class="sidebar__list">
          <li v-for="item in group.items" :key="item.path + (item.query?.view || '')">
            <RouterLink
              :to="{ path: item.path, query: item.query }"
              class="sidebar__item"
              :class="{ 'is-active': isItemActive(item) }"
              :aria-current="isItemActive(item) ? 'page' : undefined"
              :title="collapsed ? item.label : undefined"
            >
              <AppIcon :name="item.icon" :size="18" />
              <span v-if="!collapsed" class="sidebar__item-label">{{ item.label }}</span>
            </RouterLink>
          </li>
        </ul>
      </section>
    </nav>

    <div class="sidebar__footer">
      <ul class="sidebar__list">
        <li v-for="item in utilityItems" :key="item.path + (item.query?.view || '')">
          <RouterLink
            :to="{ path: item.path, query: item.query }"
            class="sidebar__item sidebar__item--subtle"
            :class="{ 'is-active': isItemActive(item) }"
            :aria-current="isItemActive(item) ? 'page' : undefined"
            :title="collapsed ? item.label : undefined"
          >
            <AppIcon :name="item.icon" :size="17" />
            <span v-if="!collapsed" class="sidebar__item-label">{{ item.label }}</span>
          </RouterLink>
        </li>
      </ul>
      <button
        v-if="collapsed"
        type="button"
        class="sidebar__expand-btn"
        aria-label="展开侧边栏"
        title="展开侧边栏"
        @click="emit('toggle')"
      >
        <AppIcon name="panel-left-open" :size="18" />
      </button>
    </div>
  </aside>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import BrandLogo from '@/components/BrandLogo.vue'
import { APP_NAME, ASSISTANT_NAME } from '@/config/brand'
import { homeItem, isPracticePath, navigationSections, type NavigationItem } from '@/config/navigation'
import { useUserStore } from '@/stores/user'

defineProps<{ collapsed: boolean }>()
const emit = defineEmits<{
  toggle: []
  'open-assistant': []
}>()

const route = useRoute()
const userStore = useUserStore()

const mainGroups = computed(() => {
  const librarySection = navigationSections.find((section) => section.key === 'library')
  const insightSection = navigationSections.find((section) => section.key === 'insight')
  const libraryItems = (librarySection?.items || []).filter((item) => !item.adminOnly || userStore.isAdmin)
  const knowledgeItems = libraryItems.filter((item) => !isPracticePath(item.path))
  const practiceItems = libraryItems.filter((item) => isPracticePath(item.path))
  const insightItems = (insightSection?.items || []).filter((item) => !item.adminOnly || userStore.isAdmin)

  return [
    { key: 'knowledge', title: '资料与知识', items: knowledgeItems },
    { key: 'practice', title: '练习与巩固', items: practiceItems },
    { key: 'insight', title: '数据与洞察', items: insightItems }
  ].filter((group) => group.items.length > 0)
})

const utilityItems = computed(() => {
  const accountSection = navigationSections.find((section) => section.key === 'account')
  if (!accountSection) return []
  return accountSection.items.filter((item) => !item.adminOnly || userStore.isAdmin)
})

const isItemActive = (item: NavigationItem) => route.path === item.path
</script>

<style scoped>
.workspace-sidebar {
  position: fixed;
  inset: 0 auto 0 0;
  z-index: 40;
  display: flex;
  flex-direction: column;
  width: var(--shell-sidebar-width, 244px);
  border-right: 1px solid var(--line);
  background: var(--sidebar-bg);
  transition: width var(--duration) var(--ease-out);
  user-select: none;
}

.sidebar__brand-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  height: var(--shell-header-height, 60px);
  padding: 0 12px 0 16px;
  border-bottom: 1px solid var(--line-subtle);
  flex-shrink: 0;
}

.is-collapsed .sidebar__brand-row {
  justify-content: center;
  padding: 0 8px;
}

.sidebar__brand {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  border-radius: var(--radius-sm);
  text-decoration: none;
}

.sidebar__brand-mark {
  display: grid;
  place-items: center;
  flex: 0 0 32px;
  width: 32px;
  height: 32px;
  border-radius: 10px;
  background: var(--brand-light);
  padding: 4px;
}

.sidebar__brand-mark :deep(.brand-logo) {
  width: 24px;
  height: 24px;
}

.sidebar__brand-text {
  display: flex;
  flex-direction: column;
  min-width: 0;
  line-height: 1.2;
}

.sidebar__brand-text strong {
  overflow: hidden;
  color: var(--text);
  font-size: 14.5px;
  font-weight: 700;
  letter-spacing: 0.01em;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.sidebar__brand-text small {
  margin-top: 2px;
  color: var(--muted);
  font-size: 11px;
  font-weight: 500;
  white-space: nowrap;
}

.sidebar__toggle,
.sidebar__expand-btn {
  display: grid;
  place-items: center;
  flex: 0 0 32px;
  width: 32px;
  height: 32px;
  padding: 0;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--muted);
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.sidebar__toggle:hover,
.sidebar__expand-btn:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.sidebar__expand-btn {
  width: 100%;
  height: 38px;
  margin-top: 6px;
}

.sidebar__quick {
  padding: 12px 12px 4px;
  flex-shrink: 0;
}

.is-collapsed .sidebar__quick {
  padding: 12px 10px 4px;
}

.sidebar__ai-btn {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  width: 100%;
  height: 38px;
  padding: 0 12px;
  border: 1px solid color-mix(in srgb, var(--brand) 22%, var(--line));
  border-radius: 11px;
  background: var(--brand-light);
  color: var(--brand);
  font: inherit;
  font-size: 13.5px;
  font-weight: 600;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.sidebar__ai-btn:hover {
  border-color: color-mix(in srgb, var(--brand) 38%, var(--line));
  background: var(--brand-soft);
  color: var(--brand-hover);
}

.is-collapsed .sidebar__ai-btn {
  padding: 0;
}

.sidebar__scroll {
  flex: 1 1 auto;
  min-height: 0;
  overflow-y: auto;
  overflow-x: hidden;
  padding: 10px 10px 14px;
  scrollbar-width: thin;
  scrollbar-color: var(--line-strong) transparent;
}

.sidebar__group {
  margin-top: 16px;
}

.sidebar__group-title {
  margin: 0 0 6px;
  padding: 0 10px;
  color: var(--muted);
  font-size: 11.5px;
  font-weight: 600;
  letter-spacing: 0.04em;
  white-space: nowrap;
}

.sidebar__group-divider {
  display: block;
  width: 24px;
  height: 1px;
  margin: 10px auto 10px;
  background: var(--line);
}

.sidebar__list {
  display: flex;
  flex-direction: column;
  gap: 2px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.sidebar__item {
  position: relative;
  display: flex;
  align-items: center;
  gap: 11px;
  height: 38px;
  padding: 0 11px;
  border-radius: 10px;
  color: var(--text-secondary);
  font-size: 13.5px;
  font-weight: 500;
  text-decoration: none;
  white-space: nowrap;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.is-collapsed .sidebar__item {
  justify-content: center;
  padding: 0;
}

.sidebar__item :deep(.app-icon) {
  color: var(--muted);
  transition: color var(--duration-fast) ease;
}

.sidebar__item:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.sidebar__item:hover :deep(.app-icon) {
  color: var(--text);
}

.sidebar__item.is-active {
  background: var(--brand-soft);
  color: var(--brand-ink);
  font-weight: 600;
}

.sidebar__item.is-active :deep(.app-icon) {
  color: var(--brand);
}

.sidebar__item.is-active::before {
  position: absolute;
  top: 8px;
  bottom: 8px;
  left: 0;
  width: 3px;
  border-radius: 0 3px 3px 0;
  background: var(--brand);
  content: '';
}

.is-collapsed .sidebar__item.is-active::before {
  display: none;
}

.sidebar__item-label {
  overflow: hidden;
  text-overflow: ellipsis;
}

.sidebar__item--subtle {
  height: 35px;
  font-size: 13px;
}

.sidebar__footer {
  flex-shrink: 0;
  padding: 10px 10px 12px;
  border-top: 1px solid var(--line-subtle);
}

.sidebar__brand:focus-visible,
.sidebar__toggle:focus-visible,
.sidebar__expand-btn:focus-visible,
.sidebar__ai-btn:focus-visible,
.sidebar__item:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 2px;
}

@media (max-width: 760px) {
  .workspace-sidebar {
    display: none;
  }
}
</style>
