<template>
  <header class="topbar" :class="{ 'is-scrolled': scrolled, 'topbar--home': isHome }">
    <div class="topbar__inner">
      <RouterLink to="/dashboard" class="topbar__brand" :aria-label="APP_NAME + '，返回首页'">
        <span class="topbar__brand-text">{{ APP_NAME }}</span>
      </RouterLink>

      <nav ref="navRef" class="topbar__nav" aria-label="主要导航">
        <RouterLink
          v-for="item in desktopLinks"
          :key="item.key"
          :to="item.path"
          class="topbar__nav-item"
          :class="{ 'is-active': activeKey === item.key }"
          :aria-current="activeKey === item.key ? 'page' : undefined"
        >
          <AppIcon v-if="item.key === 'home'" name="home" :size="18" />
          <MobileIcon v-else :name="item.icon" :size="18" />
          <span>{{ item.label }}</span>
        </RouterLink>
        <span class="topbar__nav-indicator" :style="indicatorStyle" aria-hidden="true" />
      </nav>

      <div class="topbar__actions">
        <button type="button" class="topbar__search" aria-label="搜索资料（Ctrl K）" @click="emit('search')">
          <AppIcon name="search" :size="17" />
          <span>搜索资料</span>
          <kbd>Ctrl K</kbd>
        </button>
        <div class="topbar__theme-switch" role="group" aria-label="切换界面主题">
          <button
            v-for="opt in themeOptions"
            :key="opt.key"
            type="button"
            class="topbar__theme-btn"
            :class="{ 'is-active': currentTheme === opt.key }"
            :aria-label="opt.label"
            :aria-pressed="currentTheme === opt.key"
            :title="opt.label"
            @click="handleThemeCommand(opt.key)"
          >
            <RichIcon :name="themeRichIcon(opt.key)" :size="16" :tone="currentTheme === opt.key ? 'default' : 'muted'" />
          </button>
        </div>
        <WorkspaceAccountMenu />
      </div>
    </div>
    <div class="mobile-topbar" :class="{ 'mobile-topbar--home': isHome }">
      <WorkspaceAccountMenu v-if="isHome" class="mobile-topbar__account" />
      <RouterLink v-else :to="mobileBack.path" class="mobile-topbar__button" :aria-label="mobileBack.label">
        <MobileIcon :name="mobileBack.path === '/dashboard' && !isPracticePath(route.path) ? 'down' : 'back'" :size="24" />
      </RouterLink>
      <span v-if="isHome" class="mobile-topbar__title">{{ APP_NAME }}</span>
      <template v-else>
        <nav v-if="showLearningTabs" class="mobile-topbar__tabs" aria-label="学习与偏好">
          <RouterLink
            to="/analytics"
            :class="{ 'is-active': route.path === '/analytics' }"
            :aria-current="route.path === '/analytics' ? 'page' : undefined"
            >我的学习</RouterLink
          >
          <RouterLink
            to="/profile"
            :class="{ 'is-active': route.path === '/profile' }"
            :aria-current="route.path === '/profile' ? 'page' : undefined"
            >学习偏好</RouterLink
          >
        </nav>
        <span v-else class="mobile-topbar__title">{{ mobileTitle }}</span>
      </template>
      <div class="mobile-topbar__right">
        <button
          v-if="isHome"
          type="button"
          class="mobile-topbar__button"
          :aria-label="currentThemeOption.label"
          :title="currentThemeOption.label"
          @click="handleCycleTheme"
        >
          <RichIcon :name="themeRichIcon(currentTheme)" :size="20" />
        </button>
        <button type="button" class="mobile-topbar__button" aria-label="搜索资料" @click="emit('search')">
          <MobileIcon name="search" :size="22" />
        </button>
      </div>
    </div>
  </header>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { RouterLink, useRoute } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import MobileIcon from '@/components/MobileIcon.vue'
import RichIcon from '@/components/RichIcon.vue'
import WorkspaceAccountMenu from '@/components/layout/WorkspaceAccountMenu.vue'
import { APP_NAME } from '@/config/brand'
import { activeNavigationKey, findNavigationItem, isPracticePath, primaryLinks } from '@/config/navigation'
import { useSlidingIndicator } from '@/composables/useSlidingIndicator'
import { useTheme, type ThemeMode } from '@/composables/useTheme'
import { resourceReturnPath } from '@/utils/resourceNavigation'

/** 顶栏：品牌、主导航（当前项背后有跟随滑动的底色）、搜索、主题和账户菜单。 */
defineProps<{ scrolled: boolean }>()
const emit = defineEmits<{ search: [] }>()

const route = useRoute()
const isHome = computed(() => route.path === '/dashboard')
const isMaterialLibrary = computed(
  () =>
    route.path === '/materials' &&
    (route.query.view === 'library' ||
      route.query.keyword !== undefined ||
      route.query.materialId !== undefined ||
      route.query.action === 'upload')
)
const PROFILE_SUBVIEWS = ['account', 'email', 'password']
const showLearningTabs = computed(
  () =>
    (route.path === '/analytics' && !['overview', 'calendar'].includes(String(route.query.view))) ||
    (route.path === '/profile' && !PROFILE_SUBVIEWS.includes(String(route.query.view || '')))
)
const mobileTitle = computed(() => {
  if (route.path === '/materials') return isMaterialLibrary.value ? '资料库' : '我的内容'
  if (route.path === '/analytics') {
    if (route.query.view === 'overview') return '概览'
    if (route.query.view === 'calendar') return '学习日历'
  }
  if (route.path === '/profile') {
    if (route.query.view === 'email') return '绑定邮箱'
    if (route.query.view === 'password') return '修改密码'
    if (route.query.view === 'account') return '个人信息'
  }
  return findNavigationItem(route.path)?.label || APP_NAME
})
const mobileBack = computed(() => {
  if (route.path === '/materials' && route.query.from === 'resources') {
    return { path: resourceReturnPath(route.query), label: '返回找资料' }
  }
  if (route.path === '/resources') {
    if (route.query.from === 'mastery') return { path: '/mastery', label: '返回知识掌握' }
    if (route.query.from === 'home') return { path: '/dashboard', label: '返回首页' }
    return { path: '/materials', label: '返回我的内容' }
  }
  if (route.query.from === 'home' && (route.path === '/materials' || isPracticePath(route.path))) {
    return { path: '/dashboard', label: '返回首页' }
  }
  if (isMaterialLibrary.value || ['/summary', '/notes'].includes(route.path) || isPracticePath(route.path))
    return { path: '/materials', label: '返回我的内容' }
  if (route.path === '/analytics' && !showLearningTabs.value) return { path: '/analytics', label: '返回我的学习' }
  if (route.path === '/mastery') return { path: '/analytics', label: '返回我的学习' }
  if (route.path === '/profile' && ['email', 'password'].includes(String(route.query.view || ''))) {
    return { path: '/profile?view=account', label: '返回个人信息' }
  }
  if (
    (route.path === '/profile' && route.query.view === 'account') ||
    ['/ai-config', '/ai-tasks', '/rag-eval'].includes(route.path)
  ) {
    return { path: '/profile', label: '返回学习偏好' }
  }
  return { path: '/dashboard', label: '返回首页' }
})
const navRef = ref<HTMLElement | null>(null)
const desktopLabels: Record<string, { label: string; icon: string }> = {
  library: { label: '我的内容', icon: 'archive' },
  insight: { label: '我的学习', icon: 'chart-settings' }
}
const desktopLinks = primaryLinks.map((item) => ({ ...item, ...desktopLabels[item.key] }))
const activeKey = computed(() => activeNavigationKey(route.path))
const { indicatorStyle } = useSlidingIndicator(navRef, '.topbar__nav-item.is-active', activeKey)
const { currentTheme, themeOptions, currentThemeOption, setTheme, cycleTheme } = useTheme()

const handleThemeCommand = (command: ThemeMode) => {
  if (command === currentTheme.value) return
  setTheme(command)
  ElMessage.success(`已切换到${currentThemeOption.value.label}主题`)
}

const handleCycleTheme = () => {
  cycleTheme()
  ElMessage.success(`已切换到${currentThemeOption.value.label}主题`)
}

const themeRichIcon = (mode: ThemeMode) => (mode === 'dark' ? 'moon' : mode === 'eye-care' ? 'leaf' : 'sun')
</script>

<style scoped>
.topbar {
  position: sticky;
  top: 0;
  z-index: 30;
  height: var(--shell-header-height);
  border-bottom: 1px solid transparent;
  background: var(--topbar-bg);
  backdrop-filter: saturate(1.4) blur(14px);
  -webkit-backdrop-filter: saturate(1.4) blur(14px);
  transition:
    border-color var(--duration) ease,
    box-shadow var(--duration) ease;
}
.topbar.is-scrolled {
  border-bottom-color: var(--line);
  box-shadow: 0 6px 20px -14px rgb(29 42 36 / 30%);
}
.topbar__inner {
  display: flex;
  align-items: center;
  gap: 40px;
  height: 100%;
  max-width: 1200px;
  margin: 0 auto;
  padding: 0 32px;
}
.topbar__brand {
  display: flex;
  align-items: center;
  flex: 0 0 auto;
  border-radius: var(--radius-xs);
}
.topbar__brand-text {
  color: var(--text);
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 0.02em;
  white-space: nowrap;
}
.topbar__nav {
  position: relative;
  display: flex;
  align-items: center;
  gap: 4px;
  margin-right: auto;
}
.topbar__nav-item {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  gap: 7px;
  height: 40px;
  padding: 0 14px;
  border-radius: 14px;
  color: var(--text-secondary);
  font-size: 14px;
  font-weight: 500;
  white-space: nowrap;
  transition: color var(--duration-fast) ease;
}
.topbar__nav-item:hover {
  color: var(--text);
}
.topbar__nav-item.is-active {
  color: var(--text);
  font-weight: 600;
}
.topbar__nav-item.is-active :is(.app-icon, .mobile-icon) {
  color: var(--brand);
}
.topbar__nav-indicator {
  position: absolute;
  top: 0;
  left: 0;
  border-radius: 14px;
  background: var(--panel);
  box-shadow: 0 1px 4px rgb(37 38 43 / 4%);
  pointer-events: none;
  transition:
    transform var(--duration-slow) var(--ease-out),
    width var(--duration-slow) var(--ease-out),
    opacity var(--duration-fast) ease;
}
.topbar__actions {
  display: flex;
  align-items: center;
  gap: 6px;
}
.topbar__search {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 184px;
  height: 38px;
  padding: 0 8px 0 12px;
  border: 1px solid transparent;
  border-radius: 13px;
  background: var(--bg-secondary);
  color: var(--muted);
  font: inherit;
  font-size: 14px;
  cursor: pointer;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease;
}
.topbar__search span {
  flex: 1;
  text-align: left;
}
.topbar__search:hover {
  border-color: var(--el-border-color-hover);
  color: var(--text-secondary);
}
.topbar__search kbd {
  padding: 0 6px;
  border: 1px solid var(--line);
  border-radius: var(--radius-xs);
  background: var(--panel-hover);
  font: inherit;
  font-size: 11px;
  line-height: 20px;
}
.topbar__search:focus-visible,
.mobile-topbar__button:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 3px;
}
.topbar__theme-switch {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 3px;
  border: 1px solid var(--line);
  border-radius: 11px;
  background: var(--bg-secondary);
}
.topbar__theme-btn {
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  padding: 0;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease;
}
.topbar__theme-btn:hover {
  color: var(--text);
}
.topbar__theme-btn.is-active {
  background: var(--panel);
  color: var(--brand);
  box-shadow: var(--shadow-sm);
}
.topbar__theme-btn:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 2px;
}
.mobile-topbar {
  display: none;
}
@media (max-width: 1180px) {
  .topbar__inner {
    gap: 24px;
    padding: 0 32px;
  }
  .topbar__search {
    width: 38px;
    padding: 0;
    justify-content: center;
    border-color: transparent;
    background: transparent;
  }
  .topbar__search:hover {
    border-color: transparent;
    background: var(--bg-secondary);
  }
  .topbar__search span,
  .topbar__search kbd {
    display: none;
  }
}
@media (max-width: 900px) {
  .topbar__inner {
    gap: 16px;
  }
  .topbar__nav-item {
    padding: 0 10px;
  }
}
@media (max-width: 760px) {
  .topbar {
    padding-top: env(safe-area-inset-top);
    background: var(--topbar-bg);
    color: var(--text);
    border: 0;
    box-shadow: none;
  }
  .topbar__inner {
    display: none;
  }
  .mobile-topbar {
    display: grid;
    grid-template-columns: auto minmax(0, 1fr) auto;
    align-items: center;
    gap: 8px;
    height: 56px;
    padding: 0 12px;
  }
  .mobile-topbar__account {
    justify-self: start;
  }
  .mobile-topbar__right {
    display: flex;
    align-items: center;
    justify-self: end;
    gap: 2px;
  }
  .mobile-topbar__button {
    display: grid;
    place-items: center;
    width: 40px;
    height: 40px;
    padding: 0;
    border: 0;
    border-radius: 50%;
    background: transparent;
    color: inherit;
    cursor: pointer;
    -webkit-tap-highlight-color: transparent;
  }
  .mobile-topbar__button:active {
    opacity: 0.55;
  }
  .mobile-topbar__title {
    overflow: hidden;
    font-size: 16px;
    font-weight: 650;
    text-align: center;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .mobile-topbar__tabs {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    justify-self: center;
    width: min(220px, 100%);
    padding: 3px;
    border-radius: 22px;
    background: var(--bg-secondary);
  }
  .mobile-topbar__tabs a {
    display: grid;
    place-items: center;
    min-height: 33px;
    border-radius: 18px;
    color: var(--muted);
    font-size: 15px;
    font-weight: 600;
    white-space: nowrap;
  }
  .mobile-topbar__tabs a.is-active {
    background: var(--panel);
    color: var(--text);
    box-shadow: 0 1px 3px rgb(0 0 0 / 4%);
  }
  .topbar.topbar--home {
    border-bottom: 1px solid var(--line);
    background: var(--topbar-bg);
    color: var(--text);
    backdrop-filter: blur(14px);
    -webkit-backdrop-filter: blur(14px);
  }
  .mobile-topbar--home {
    padding: 0 12px;
  }
}
</style>
