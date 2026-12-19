<template>
  <aside
    class="workspace-sidebar"
    aria-label="左侧工作台导航"
    @mouseleave="scheduleClosePopover"
  >
    <div class="rail">
      <RouterLink to="/resources" class="rail__brand" :aria-label="`${APP_NAME}首页`" :title="APP_NAME">
        <img :src="xingyueMark" :alt="APP_NAME" class="rail__brand-img" />
      </RouterLink>
      <nav class="rail__nav" aria-label="主导航菜单">
        <template v-for="entry in railEntries" :key="entry.key">
          <button
            v-if="entry.action === 'assistant'"
            type="button"
            class="rail__item"
            :class="{ 'is-active': assistantActive }"
            :aria-label="`打开${ASSISTANT_NAME}`"
            @mouseenter="cancelAndClosePopover"
            @click="emit('open-assistant')"
          >
            <AppIcon :name="entry.icon" :size="22" />
            <span>{{ entry.label }}</span>
          </button>

          <RouterLink
            v-else-if="!entry.groups"
            :to="entry.to"
            class="rail__item"
            :class="{ 'is-active': activeRailKey === entry.key }"
            :aria-current="activeRailKey === entry.key ? 'page' : undefined"
            @mouseenter="cancelAndClosePopover"
            @click="closePopoverNow"
          >
            <AppIcon :name="entry.icon" :size="22" />
            <span>{{ entry.label }}</span>
          </RouterLink>

          <button
            v-else
            type="button"
            class="rail__item"
            :class="{
              'is-active': activeRailKey === entry.key,
              'is-open': openKey === entry.key
            }"
            :aria-expanded="openKey === entry.key"
            aria-haspopup="menu"
            @mouseenter="openPopover(entry.key, $event)"
            @focus="openPopover(entry.key, $event)"
            @click="handleRailClick(entry)"
          >
            <AppIcon :name="entry.icon" :size="22" />
            <span>{{ entry.label }}</span>
          </button>
        </template>
      </nav>
    </div>

    <Transition name="rail-flyout">
      <div
        v-if="activeFlyoutEntry && activeFlyoutEntry.groups"
        ref="flyoutRef"
        class="rail-flyout"
        :class="{ 'rail-flyout--single': activeFlyoutEntry.groups.length === 1 }"
        :style="{ top: `${flyoutTop}px` }"
        role="menu"
        :aria-label="`${activeFlyoutEntry.label}二级菜单`"
        @mouseenter="cancelClosePopover"
        @mouseleave="scheduleClosePopover"
      >
        <div
          v-for="column in flyoutColumns"
          :key="column.key"
          class="rail-flyout__col"
        >
          <section v-for="group in column.groups" :key="group.title" class="rail-flyout__group">
            <h3 class="rail-flyout__heading">{{ group.title }}</h3>
            <ul class="rail-flyout__list">
              <li v-for="item in group.items" :key="item.key">
                <RouterLink
                  :to="item.to"
                  role="menuitem"
                  class="rail-flyout__link"
                  :class="{ 'is-active': isSubItemActive(item) }"
                  :aria-current="isSubItemActive(item) ? 'page' : undefined"
                  @click="closePopoverNow"
                >
                  <AppIcon :name="item.icon" :size="18" />
                  <span>{{ item.label }}</span>
                </RouterLink>
              </li>
            </ul>
          </section>
        </div>
      </div>
    </Transition>
  </aside>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter, type RouteLocationRaw } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import xingyueMark from '@/assets/brand/xingyue-mark.png'
import { APP_NAME, ASSISTANT_NAME } from '@/config/brand'
import { isPracticePath } from '@/config/navigation'
import { useUserStore } from '@/stores/user'

interface SubMenuItem {
  key: string
  label: string
  icon: string
  to: RouteLocationRaw
  match: () => boolean
}

interface SubMenuGroup {
  title: string
  column?: 0 | 1
  items: SubMenuItem[]
}

interface RailEntry {
  key: string
  label: string
  icon: string
  to: RouteLocationRaw
  action?: 'assistant'
  groups?: SubMenuGroup[]
}

const props = defineProps<{
  assistantActive?: boolean
}>()

const emit = defineEmits<{
  'open-assistant': []
}>()

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const openKey = ref<string | null>(null)
const flyoutTop = ref(16)
const flyoutRef = ref<HTMLElement | null>(null)
let closeTimer: number | null = null

const isMaterialHub = computed(
  () =>
    route.path === '/materials' &&
    route.query.view !== 'library' &&
    route.query.keyword === undefined &&
    route.query.materialId === undefined &&
    route.query.action !== 'upload'
)

const isMaterialLibrary = computed(() => route.path === '/materials' && !isMaterialHub.value)

const currentAiTab = computed(() => {
  if (route.path !== '/ai-config') return ''
  if (route.hash === '#vector-model' || route.query.tab === 'profiles') return 'profiles'
  if (route.query.tab === 'logs') return 'logs'
  return 'usage'
})

const railEntries = computed<RailEntry[]>(() => {
  const entries: RailEntry[] = [
    {
      key: 'home',
      label: '首页',
      icon: 'home',
      to: '/resources'
    },
    {
      key: 'assistant',
      label: 'AI 助教',
      icon: 'assistant',
      to: '/resources',
      action: 'assistant'
    },
    {
      key: 'content',
      label: '我的内容',
      icon: 'grid',
      to: '/materials',
      groups: [
        {
          title: '资料与阅读',
          column: 0,
          items: [
            {
              key: 'content-hub',
              label: '内容总览',
              icon: 'grid',
              to: '/materials',
              match: () => isMaterialHub.value
            },
            {
              key: 'materials-library',
              label: '资料库',
              icon: 'materials',
              to: { path: '/materials', query: { view: 'library' } },
              match: () => isMaterialLibrary.value
            },
            {
              key: 'summary',
              label: '学习总结',
              icon: 'summary',
              to: '/summary',
              match: () => route.path === '/summary'
            },
            {
              key: 'notes',
              label: '我的笔记',
              icon: 'edit',
              to: '/notes',
              match: () => route.path === '/notes'
            }
          ]
        },
        {
          title: '练习与复盘',
          column: 1,
          items: [
            {
              key: 'quiz',
              label: '题集',
              icon: 'quiz',
              to: '/quiz',
              match: () => route.path === '/quiz'
            },
            {
              key: 'practice',
              label: '练习记录',
              icon: 'practice',
              to: '/practice',
              match: () => route.path === '/practice'
            },
            {
              key: 'wrong',
              label: '错题本',
              icon: 'wrong',
              to: '/wrong-questions',
              match: () => route.path === '/wrong-questions'
            }
          ]
        }
      ]
    },
    {
      key: 'insight',
      label: '我的学习',
      icon: 'analytics',
      to: '/analytics',
      groups: [
        {
          title: '学习洞察',
          column: 0,
          items: [
            {
              key: 'analytics-overview',
              label: '学习概览',
              icon: 'analytics',
              to: { path: '/analytics', query: { view: 'overview' } },
              match: () => route.path === '/analytics' && route.query.view !== 'details' && route.query.view !== 'calendar'
            },
            {
              key: 'analytics-calendar',
              label: '学习日历',
              icon: 'calendar-smile',
              to: { path: '/analytics', query: { view: 'calendar' } },
              match: () => route.path === '/analytics' && route.query.view === 'calendar'
            },
            {
              key: 'analytics-details',
              label: '详细统计',
              icon: 'bar-chart',
              to: { path: '/analytics', query: { view: 'details' } },
              match: () => route.path === '/analytics' && route.query.view === 'details'
            },
            {
              key: 'mastery',
              label: '知识掌握',
              icon: 'mastery',
              to: '/mastery',
              match: () => route.path === '/mastery'
            }
          ]
        }
      ]
    }
  ]

  if (userStore.isAdmin) {
    entries.push({
      key: 'ai',
      label: '系统管理',
      icon: 'config',
      to: { path: '/ai-config', query: { tab: 'usage' } },
      groups: [
        {
          title: 'AI 与检索',
          column: 0,
          items: [
            {
              key: 'ai-usage',
              label: '模型调用分析',
              icon: 'area-chart',
              to: { path: '/ai-config', query: { tab: 'usage' } },
              match: () => currentAiTab.value === 'usage'
            },
            {
              key: 'ai-profiles',
              label: '密钥与模型配置',
              icon: 'key',
              to: { path: '/ai-config', query: { tab: 'profiles' } },
              match: () => currentAiTab.value === 'profiles'
            },
            {
              key: 'ai-logs',
              label: '使用日志',
              icon: 'list',
              to: { path: '/ai-config', query: { tab: 'logs' } },
              match: () => currentAiTab.value === 'logs'
            },
            {
              key: 'rag-eval',
              label: '检索评测',
              icon: 'eval',
              to: '/rag-eval',
              match: () => route.path === '/rag-eval'
            }
          ]
        },
        {
          title: '用户与安全',
          column: 1,
          items: [
            {
              key: 'admin-users',
              label: '用户管理',
              icon: 'user',
              to: { path: '/admin/system', query: { tab: 'users' } },
              match: () => route.path === '/admin/system' && route.query.tab !== 'audit' && route.query.tab !== 'health'
            },
            {
              key: 'admin-audit',
              label: '安全审计日志',
              icon: 'lock',
              to: { path: '/admin/system', query: { tab: 'audit' } },
              match: () => route.path === '/admin/system' && route.query.tab === 'audit'
            },
            {
              key: 'admin-health',
              label: '运行健康探针',
              icon: 'bar-chart',
              to: { path: '/admin/system', query: { tab: 'health' } },
              match: () => route.path === '/admin/system' && route.query.tab === 'health'
            }
          ]
        }
      ]
    })
  }

  entries.push({
    key: 'account',
    label: '个人设置',
    icon: 'user',
    to: '/profile',
    groups: [
      {
        title: '账号与任务',
        column: 0,
        items: [
          {
            key: 'profile-pref',
            label: '学习偏好',
            icon: 'sliders',
            to: '/profile',
            match: () =>
              route.path === '/profile' &&
              !['account', 'email', 'password'].includes(String(route.query.view || ''))
          },
          {
            key: 'profile-account',
            label: '个人信息',
            icon: 'user',
            to: { path: '/profile', query: { view: 'account' } },
            match: () =>
              route.path === '/profile' && ['account', 'email', 'password'].includes(String(route.query.view || ''))
          },
          {
            key: 'ai-tasks',
            label: '任务中心',
            icon: 'tasks',
            to: '/ai-tasks',
            match: () => route.path === '/ai-tasks'
          }
        ]
      }
    ]
  })

  return entries
})

const activeRailKey = computed(() => {
  if (props.assistantActive) return 'assistant'
  const path = route.path
  if (path === '/resources' || path === '/dashboard') return 'home'
  if (['/materials', '/summary', '/notes'].includes(path) || isPracticePath(path)) return 'content'
  if (['/analytics', '/mastery'].includes(path)) return 'insight'
  if (['/ai-config', '/rag-eval', '/admin/system'].includes(path)) return 'ai'
  if (['/profile', '/ai-tasks'].includes(path)) return 'account'
  return ''
})

const activeFlyoutEntry = computed(() => railEntries.value.find((entry) => entry.key === openKey.value) || null)

const flyoutColumns = computed(() => {
  const groups = activeFlyoutEntry.value?.groups || []
  const col0 = groups.filter((g) => (g.column ?? 0) === 0)
  const col1 = groups.filter((g) => g.column === 1)
  const cols: { key: string; groups: SubMenuGroup[] }[] = []
  if (col0.length) cols.push({ key: 'col-0', groups: col0 })
  if (col1.length) cols.push({ key: 'col-1', groups: col1 })
  return cols
})

const isSubItemActive = (item: SubMenuItem) => item.match()

function cancelClosePopover() {
  if (closeTimer !== null) {
    window.clearTimeout(closeTimer)
    closeTimer = null
  }
}

function clampFlyoutPosition(anchorTop: number) {
  const viewportHeight = window.innerHeight || 800
  const panelHeight = flyoutRef.value?.offsetHeight || 280
  const maxTop = Math.max(12, viewportHeight - panelHeight - 16)
  flyoutTop.value = Math.max(12, Math.min(Math.round(anchorTop - 10), maxTop))
}

function openPopover(key: string, event?: MouseEvent | FocusEvent) {
  cancelClosePopover()
  const target = event?.currentTarget as HTMLElement | null
  const anchorTop = target ? target.getBoundingClientRect().top : 16
  openKey.value = key
  clampFlyoutPosition(anchorTop)
  void nextTick(() => {
    clampFlyoutPosition(anchorTop)
  })
}

function scheduleClosePopover() {
  cancelClosePopover()
  closeTimer = window.setTimeout(() => {
    openKey.value = null
    closeTimer = null
  }, 140)
}

function cancelAndClosePopover() {
  cancelClosePopover()
  openKey.value = null
}

function closePopoverNow() {
  cancelClosePopover()
  openKey.value = null
}

function handleRailClick(entry: RailEntry) {
  void router.push(entry.to)
  closePopoverNow()
}

watch(
  () => route.fullPath,
  () => {
    closePopoverNow()
  }
)

onBeforeUnmount(() => {
  cancelClosePopover()
})
</script>

<style scoped>
.workspace-sidebar {
  position: fixed;
  inset: 0 auto 0 0;
  z-index: 45;
  display: flex;
  width: var(--shell-sidebar-width, 82px);
  user-select: none;
}

.rail {
  position: relative;
  z-index: 2;
  display: flex;
  flex-direction: column;
  align-items: center;
  width: var(--shell-sidebar-width, 82px);
  height: 100%;
  padding: 14px 6px 16px;
  border-right: 1px solid var(--line);
  background: var(--sidebar-bg);
}

.rail__brand {
  display: grid;
  place-items: center;
  width: 52px;
  height: 52px;
  margin-bottom: 10px;
  border-radius: 10px;
  background: transparent;
  flex-shrink: 0;
  transition: transform var(--duration-fast) ease;
}

.rail__brand:hover {
  transform: scale(1.05);
}

.rail__brand-img {
  width: 100%;
  height: 100%;
  display: block;
  object-fit: contain;
}

.rail__nav {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  width: 100%;
  flex: 1 1 auto;
  overflow-y: auto;
  scrollbar-width: none;
}

.rail__nav::-webkit-scrollbar {
  display: none;
}

.rail__item {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 5px;
  width: 68px;
  min-height: 60px;
  padding: 8px 4px;
  border: 0;
  border-radius: 12px;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-size: 12px;
  font-weight: 500;
  line-height: 1.25;
  text-decoration: none;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.rail__item :deep(.app-icon) {
  color: currentColor;
}

.rail__item:hover,
.rail__item.is-open {
  background: var(--bg-secondary);
  color: var(--nav-active);
}

.rail__item.is-active {
  background: var(--nav-active-soft);
  color: var(--nav-active);
  font-weight: 600;
}

.rail__item--accent {
  margin-top: auto;
  color: var(--nav-active);
}

.rail__item--accent:hover {
  background: var(--nav-active-soft);
  color: var(--nav-active);
}

/* 二级悬浮卡片面板（跟随当前触发的一级菜单垂直定位） */
.rail-flyout {
  position: fixed;
  left: calc(var(--shell-sidebar-width, 82px) + 10px);
  z-index: 50;
  display: grid;
  grid-template-columns: repeat(2, minmax(186px, 210px));
  gap: 20px 24px;
  max-height: calc(100dvh - 24px);
  padding: 20px 20px 22px;
  overflow-y: auto;
  border: 1px solid var(--line);
  border-radius: 20px;
  background: var(--panel);
  box-shadow: 0 18px 48px -16px rgb(15 23 42 / 18%), 0 2px 8px rgb(15 23 42 / 6%);
  transition: top 0.16s var(--ease-out);
}

.rail-flyout--single {
  grid-template-columns: minmax(208px, 236px);
}

.rail-flyout__col {
  display: flex;
  flex-direction: column;
  gap: 18px;
  min-width: 0;
}

.rail-flyout__heading {
  margin: 0 0 8px;
  padding: 0 12px;
  color: var(--muted);
  font-size: 12.5px;
  font-weight: 500;
  line-height: 1.4;
}

.rail-flyout__list {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.rail-flyout__link {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 40px;
  padding: 0 12px;
  border-radius: 999px;
  color: var(--text);
  font-size: 14px;
  font-weight: 500;
  text-decoration: none;
  white-space: nowrap;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.rail-flyout__link :deep(.app-icon) {
  color: currentColor;
  flex-shrink: 0;
}

.rail-flyout__link:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.rail-flyout__link.is-active {
  background: var(--nav-active-soft);
  color: var(--nav-active);
  font-weight: 600;
}

.rail-flyout-enter-active,
.rail-flyout-leave-active {
  transition:
    opacity 0.16s var(--ease-out),
    transform 0.18s var(--ease-out);
}

.rail-flyout-enter-from,
.rail-flyout-leave-to {
  opacity: 0;
  transform: translateX(-8px) scale(0.985);
}

.rail__brand:focus-visible,
.rail__item:focus-visible,
.rail-flyout__link:focus-visible {
  outline: 2px solid var(--nav-active);
  outline-offset: 2px;
}

@media (max-width: 760px) {
  .workspace-sidebar {
    display: none;
  }
}
</style>
