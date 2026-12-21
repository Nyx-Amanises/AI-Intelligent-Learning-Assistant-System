<template>
  <nav v-if="showBottomNav" class="bottom-nav" aria-label="移动端主导航">
    <RouterLink
      to="/resources"
      class="bottom-nav__item"
      :class="{ 'is-active': !assistantActive && route.path === '/resources' }"
      :aria-current="!assistantActive && route.path === '/resources' ? 'page' : undefined"
      @click="emit('close-assistant')"
    >
      <AppIcon name="search" :size="21" />
      <span>找资料</span>
    </RouterLink>

    <button
      type="button"
      class="bottom-nav__item"
      :class="{ 'is-active': assistantActive }"
      aria-label="打开 AI 助教"
      @click="emit('open-assistant')"
    >
      <AppIcon name="assistant" :size="21" />
      <span>AI 助教</span>
    </button>

    <RouterLink
      to="/materials"
      class="bottom-nav__item"
      :class="{ 'is-active': !assistantActive && isContentActive }"
      :aria-current="!assistantActive && isContentActive ? 'page' : undefined"
      @click="emit('close-assistant')"
    >
      <AppIcon name="grid" :size="21" />
      <span>我的内容</span>
    </RouterLink>

    <RouterLink
      to="/analytics"
      class="bottom-nav__item"
      :class="{ 'is-active': !assistantActive && isLearningActive }"
      :aria-current="!assistantActive && isLearningActive ? 'page' : undefined"
      @click="emit('close-assistant')"
    >
      <AppIcon name="analytics" :size="21" />
      <span>我的学习</span>
    </RouterLink>
  </nav>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import { isPracticePath } from '@/config/navigation'

const props = defineProps<{
  assistantActive?: boolean
}>()

const emit = defineEmits<{
  'open-assistant': []
  'close-assistant': []
}>()

const route = useRoute()

const isContentActive = computed(
  () => ['/materials', '/summary', '/notes'].includes(route.path) || isPracticePath(route.path)
)
const isLearningActive = computed(() => ['/analytics', '/mastery', '/profile'].includes(route.path))

const showBottomNav = computed(() => {
  if (props.assistantActive) return true
  if (route.path === '/resources') return true
  if (route.path === '/materials' && !route.query.materialId) return true
  if (route.path === '/analytics' && route.query.view !== 'details') return true
  if (route.path === '/profile' && !route.query.view) return true
  return false
})
</script>

<style scoped>
.bottom-nav {
  display: none;
}

@media (max-width: 760px) {
  .bottom-nav {
    position: fixed;
    right: 0;
    bottom: 0;
    left: 0;
    z-index: 40;
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    align-items: center;
    height: calc(62px + env(safe-area-inset-bottom));
    padding: 4px 8px calc(6px + env(safe-area-inset-bottom));
    border-top: 1px solid var(--line);
    background: var(--topbar-bg);
    backdrop-filter: blur(12px);
  }

  .bottom-nav__item {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 3px;
    height: 48px;
    padding: 4px 2px;
    border: 0;
    border-radius: 10px;
    background: transparent;
    color: var(--muted);
    font: inherit;
    font-size: 11px;
    font-weight: 500;
    line-height: 1.2;
    text-decoration: none;
    cursor: pointer;
    -webkit-tap-highlight-color: transparent;
    transition: color var(--duration-fast) ease;
  }

  .bottom-nav__item.is-active {
    color: var(--nav-active, var(--brand));
    font-weight: 600;
  }

  .bottom-nav__item:active {
    opacity: 0.7;
  }
}
</style>
