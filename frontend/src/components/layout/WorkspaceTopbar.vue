<template>
  <header class="topbar" :class="{ 'is-scrolled': scrolled, 'topbar--home': isHome }">
    <div class="topbar__inner">
      <div class="topbar__context" aria-label="当前位置">
        <span v-if="sectionLabel" class="topbar__crumb-parent">{{ sectionLabel }}</span>
        <AppIcon v-if="sectionLabel" name="chevron-right" :size="14" class="topbar__crumb-sep" />
        <span class="topbar__crumb-current">{{ currentPageLabel }}</span>
      </div>

      <div class="topbar__actions">
        <button type="button" class="topbar__search" aria-label="搜索资料（Ctrl K）" @click="emit('search')">
          <AppIcon name="search" :size="16" />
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
        <WorkspaceAccountMenu v-if="userStore.token" />
        <button v-else type="button" class="topbar__login-btn" @click="goLogin">登录</button>
      </div>
    </div>
    <div class="mobile-topbar" :class="{ 'mobile-topbar--home': isHome }">
      <template v-if="isHome">
        <WorkspaceAccountMenu v-if="userStore.token" class="mobile-topbar__account" />
        <button v-else type="button" class="mobile-topbar__login" @click="goLogin">登录</button>
      </template>
      <RouterLink v-else :to="mobileBack.path" class="mobile-topbar__button" :aria-label="mobileBack.label">
        <MobileIcon :name="mobileBack.path === '/resources' && !isPracticePath(route.path) ? 'down' : 'back'" :size="24" />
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
import { computed } from 'vue'
import { ElMessage } from 'element-plus'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import MobileIcon from '@/components/MobileIcon.vue'
import RichIcon from '@/components/RichIcon.vue'
import WorkspaceAccountMenu from '@/components/layout/WorkspaceAccountMenu.vue'
import { APP_NAME } from '@/config/brand'
import { findNavigationItem, findSection, isPracticePath } from '@/config/navigation'
import { useTheme, type ThemeMode } from '@/composables/useTheme'
import { useUserStore } from '@/stores/user'
import { resourceReturnPath } from '@/utils/resourceNavigation'

/** 通栏精简顶栏：桌面端显示页面位置、搜索、主题和账户菜单；移动端保留原有标题与返回逻辑。 */
defineProps<{ scrolled: boolean }>()
const emit = defineEmits<{ search: [] }>()

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const isHome = computed(() => route.path === '/resources')
const goLogin = () => {
  void router.push({
    path: '/login',
    query: route.fullPath && route.fullPath !== '/resources' ? { redirect: route.fullPath } : undefined
  })
}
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

const sectionLabel = computed(() => {
  if (isHome.value) return ''
  if (route.path === '/ai-config' || route.path === '/rag-eval') return 'AI 配置'
  if (['/materials', '/resources', '/summary', '/notes'].includes(route.path) || isPracticePath(route.path)) {
    return '我的内容'
  }
  const section = findSection(route.path)
  if (!section) return ''
  if (section.key === 'insight') return '我的学习'
  if (section.key === 'account') return '个人设置'
  return section.label
})

const currentPageLabel = computed(() => {
  if (isHome.value) return '学习资料库'
  if (route.path === '/materials') return isMaterialLibrary.value ? '资料库' : '内容总览'
  if (route.path === '/ai-config') {
    if (route.hash === '#vector-model' || route.query.tab === 'profiles') return '密钥与模型配置'
    if (route.query.tab === 'logs') return '使用日志'
    return '模型调用分析'
  }
  if (route.path === '/analytics') {
    const titles: Record<string, string> = { overview: '学习概览', calendar: '学习日历', details: '详细统计' }
    return titles[String(route.query.view)] || '学习概览'
  }
  if (route.path === '/profile') {
    const profileTitles: Record<string, string> = { account: '个人信息', email: '绑定邮箱', password: '修改密码' }
    return profileTitles[String(route.query.view || '')] || '学习偏好'
  }
  return findNavigationItem(route.path)?.label || APP_NAME
})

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
  border-bottom: 1px solid var(--line-subtle);
  background: var(--topbar-bg);
  backdrop-filter: saturate(1.4) blur(14px);
  -webkit-backdrop-filter: saturate(1.4) blur(14px);
  transition:
    border-color var(--duration) ease,
    box-shadow var(--duration) ease;
}
.topbar.is-scrolled {
  border-bottom-color: var(--line);
  box-shadow: 0 6px 20px -14px rgb(29 42 36 / 24%);
}
.topbar__inner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  width: 100%;
  height: 100%;
  padding: 0 28px;
}
.topbar__context {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  font-size: 13.5px;
  white-space: nowrap;
}
.topbar__crumb-parent {
  color: var(--muted);
  font-weight: 500;
}
.topbar__crumb-sep {
  color: var(--line-strong);
}
.topbar__crumb-current {
  overflow: hidden;
  color: var(--text);
  font-weight: 600;
  text-overflow: ellipsis;
}
.topbar__actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}
.topbar__search {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 224px;
  height: 36px;
  padding: 0 8px 0 12px;
  border: 1px solid var(--line);
  border-radius: 11px;
  background: var(--panel);
  color: var(--muted);
  font: inherit;
  font-size: 13px;
  cursor: pointer;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}
.topbar__search span {
  flex: 1;
  overflow: hidden;
  text-align: left;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.topbar__search:hover {
  border-color: var(--line-strong);
  color: var(--text-secondary);
}
.topbar__search kbd {
  padding: 0 6px;
  border: 1px solid var(--line);
  border-radius: var(--radius-xs);
  background: var(--bg-secondary);
  color: var(--muted);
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
  border-radius: 10px;
  background: var(--bg-secondary);
}
.topbar__theme-btn {
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  padding: 0;
  border: 0;
  border-radius: 7px;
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
.topbar__login-btn {
  height: 36px;
  padding: 0 18px;
  border: 0;
  border-radius: 999px;
  background: #1677ff;
  color: #ffffff;
  font: inherit;
  font-size: 13.5px;
  font-weight: 600;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    transform var(--duration-fast) ease;
}
.topbar__login-btn:hover {
  background: #0958d9;
}
.topbar__login-btn:active {
  transform: scale(0.96);
}
.mobile-topbar__login {
  height: 32px;
  padding: 0 14px;
  border: 0;
  border-radius: 999px;
  background: #1677ff;
  color: #ffffff;
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}
.mobile-topbar {
  display: none;
}
@media (max-width: 1020px) {
  .topbar__inner {
    padding: 0 20px;
  }
  .topbar__search {
    width: 176px;
  }
}
@media (max-width: 860px) {
  .topbar__search {
    width: 36px;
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
