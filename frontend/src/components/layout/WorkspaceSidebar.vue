<template>
  <aside
    ref="sidebarRef"
    class="workspace-sidebar"
    aria-label="左侧工作台导航"
    @mouseleave="scheduleClosePopover"
  >
    <div class="rail">
      <RouterLink
        to="/resources"
        class="rail__brand"
        :aria-label="`${APP_NAME} · 找资料`"
        :title="APP_NAME"
        @click="handleNavLinkClick"
      >
        <BrandMark :size="40" class="rail__brand-img" />
      </RouterLink>
      <nav class="rail__nav" aria-label="主导航菜单">
        <template v-for="entry in railEntries" :key="entry.key">
          <button
            v-if="entry.action === 'assistant'"
            type="button"
            class="rail__item"
            :class="{ 'is-active': assistantActive }"
            :aria-label="`打开${entry.label}`"
            title="AI 工作台（全屏深度对话与资料检索）"
            @mouseenter="closePopoverNow"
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
            @mouseenter="closePopoverNow"
            @click="handleNavLinkClick"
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
            :aria-current="activeRailKey === entry.key ? 'location' : undefined"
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
                  @click="handleNavLinkClick"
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
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import BrandMark from '@/components/BrandMark.vue'
import { APP_NAME } from '@/config/brand'
import {
  buildSidebarEntries,
  resolveRouteBreadcrumb,
  type SidebarRailEntry,
  type SidebarSubGroup,
  type SidebarSubItem
} from '@/config/navigation'
import { useUserStore } from '@/stores/user'
import { useLoginPrompt } from '@/composables/useLoginPrompt'

const props = defineProps<{
  assistantActive?: boolean
}>()

const emit = defineEmits<{
  'open-assistant': []
  'close-assistant': []
}>()

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const { state: loginPrompt } = useLoginPrompt()
const sidebarRef = ref<HTMLElement | null>(null)

const openKey = ref<string | null>(null)
const flyoutTop = ref(16)
const flyoutRef = ref<HTMLElement | null>(null)
let closeTimer: number | null = null

const railEntries = computed<SidebarRailEntry[]>(() => buildSidebarEntries(userStore.isAdmin))

const activeRailKey = computed(() => {
  if (props.assistantActive) return 'assistant'
  return resolveRouteBreadcrumb(route, { hasPassword: userStore.profile?.hasPassword }).railKey
})

const activeFlyoutEntry = computed(() => railEntries.value.find((entry) => entry.key === openKey.value) || null)

const flyoutColumns = computed(() => {
  const groups = activeFlyoutEntry.value?.groups || []
  const col0 = groups.filter((g) => (g.column ?? 0) === 0)
  const col1 = groups.filter((g) => g.column === 1)
  const cols: { key: string; groups: SidebarSubGroup[] }[] = []
  if (col0.length) cols.push({ key: 'col-0', groups: col0 })
  if (col1.length) cols.push({ key: 'col-1', groups: col1 })
  return cols
})

const isSubItemActive = (item: SidebarSubItem) => item.match(route)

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
  // 登录框关闭时会将焦点交还触发按钮，游客不能因此重新打开个人菜单。
  if (loginPrompt.visible || (key === 'account' && !userStore.token)) {
    closePopoverNow()
    return
  }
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

function closePopoverNow() {
  cancelClosePopover()
  openKey.value = null
}

function handleNavLinkClick() {
  closePopoverNow()
  if (props.assistantActive) {
    emit('close-assistant')
  }
}

function handleRailClick(entry: SidebarRailEntry) {
  closePopoverNow()
  if (props.assistantActive) {
    emit('close-assistant')
  }
  void router.push(entry.to)
}

watch([() => route.fullPath, () => loginPrompt.visible, () => userStore.token], closePopoverNow)

function handleOutside(event: Event) {
  if (openKey.value && event.target instanceof Node && !sidebarRef.value?.contains(event.target)) closePopoverNow()
}

function handleEscape(event: KeyboardEvent) {
  if (openKey.value && event.key === 'Escape') closePopoverNow()
}

onMounted(() => {
  document.addEventListener('pointerdown', handleOutside, true)
  document.addEventListener('focusin', handleOutside, true)
  document.addEventListener('keydown', handleEscape)
})

onBeforeUnmount(() => {
  cancelClosePopover()
  document.removeEventListener('pointerdown', handleOutside, true)
  document.removeEventListener('focusin', handleOutside, true)
  document.removeEventListener('keydown', handleEscape)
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
  width: 40px;
  height: 40px;
  display: block;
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
  box-shadow: inset 3px 0 var(--nav-active);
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
