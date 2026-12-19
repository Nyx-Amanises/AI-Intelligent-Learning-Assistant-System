<template>
  <div
    class="learning-shell"
    :class="{
      'learning-shell--home': route.path === '/resources'
    }"
  >
    <span ref="scrollSentinel" class="learning-shell__sentinel" aria-hidden="true" />
    <div
      v-if="pageProgress.visible.value"
      class="workspace-progress-bar"
      :style="{ width: `${pageProgress.progress.value}%`, opacity: pageProgress.progress.value === 100 ? 0 : 1 }"
      aria-hidden="true"
    />
    <a class="skip-to-content" href="#workspace-content">跳到主要内容</a>

    <WorkspaceSidebar
      :assistant-active="assistantVisible && assistantWorkspaceOpen"
      @open-assistant="openAssistant({ fullscreen: true })"
    />

    <div class="learning-shell__main">
      <WorkspaceTopbar :scrolled="scrolled" @search="searchVisible = true" />

      <main
        id="workspace-content"
        class="workspace-content"
        tabindex="-1"
        @touchstart.passive="handleTouchStart"
        @touchend.passive="handleTouchEnd"
      >
        <PwaStatusBanner />
        <div class="workspace-view-container">
          <RouterView v-slot="{ Component, route: currentRoute }">
            <Transition name="page" mode="out-in">
              <div :key="currentRoute.path" class="workspace-view-page">
                <component :is="Component" @open-assistant="openAssistant" />
              </div>
            </Transition>
          </RouterView>
        </div>
      </main>
    </div>

    <WorkspaceBottomNav />
    <WorkspaceSearchDialog v-model="searchVisible" />
    <LoginPromptDialog />
    <NoteEditorDrawer v-if="noteRequest" @ask-assistant="openAssistant" />
    <SelectionAssistant @ask="openAssistant" />
    <FloatingAssistant
      ref="floatingAssistantRef"
      :open="assistantVisible"
      :suppressed="searchVisible"
      @open="openAssistant({ fullscreen: false })"
    />
    <AssistantDrawer
      ref="assistantDrawerRef"
      v-model="assistantVisible"
      :show-launcher="false"
      :launcher-element="floatingAssistantRef?.buttonRef"
    />
  </div>
</template>

<script setup lang="ts">
import { defineAsyncComponent, onMounted, onUnmounted, ref, watch } from 'vue'
import { RouterView, useRoute, useRouter } from 'vue-router'
import { getProfileApi } from '@/api/modules/auth'
import AssistantDrawer from '@/components/AssistantDrawer.vue'
import FloatingAssistant from '@/components/FloatingAssistant.vue'
import SelectionAssistant from '@/components/SelectionAssistant.vue'
import WorkspaceBottomNav from '@/components/layout/WorkspaceBottomNav.vue'
import WorkspaceSearchDialog from '@/components/layout/WorkspaceSearchDialog.vue'
import WorkspaceSidebar from '@/components/layout/WorkspaceSidebar.vue'
import WorkspaceTopbar from '@/components/layout/WorkspaceTopbar.vue'
import LoginPromptDialog from '@/components/layout/LoginPromptDialog.vue'
import PwaStatusBanner from '@/components/layout/PwaStatusBanner.vue'
import { APP_NAME } from '@/config/brand'
import { findNavigationItem, primaryLinks } from '@/config/navigation'
import { usePageProgress } from '@/composables/usePageProgress'
import { useUserStore } from '@/stores/user'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'
import { useLoginPrompt } from '@/composables/useLoginPrompt'
import { useAssistantReturn } from '@/composables/useAssistantReturn'

const NoteEditorDrawer = defineAsyncComponent(() => import('@/components/notes/NoteEditorDrawer.vue'))
const { request: noteRequest } = useNoteWorkspace()

const userStore = useUserStore()
const { openLoginPrompt } = useLoginPrompt()
const pageProgress = usePageProgress()
const router = useRouter()
const route = useRoute()
const assistantVisible = ref(false)
const assistantWorkspaceOpen = ref(false)
const assistantDrawerRef = ref<InstanceType<typeof AssistantDrawer> | null>(null)
const floatingAssistantRef = ref<InstanceType<typeof FloatingAssistant> | null>(null)
const searchVisible = ref(false)
const scrollSentinel = ref<HTMLElement | null>(null)
const scrolled = ref(false)
let sentinelObserver: IntersectionObserver | null = null

function openAssistant(request?: { practiceSessionId?: number; prompt?: string; fullscreen?: boolean } | Event) {
  if (!userStore.token) {
    openLoginPrompt({
      title: '登录后使用 AI 助教',
      description: 'AI 助教支持结合你的学习资料进行溯源问答、总结与出题，请先登录账号。',
      redirect: route.fullPath
    })
    return
  }
  searchVisible.value = false
  if (request && 'practiceSessionId' in request && request.practiceSessionId) {
    void assistantDrawerRef.value?.openPracticeAnalysis(request.practiceSessionId)
    return
  }
  if (request && 'prompt' in request && request.prompt) {
    void assistantDrawerRef.value?.openWithPrompt(request.prompt)
    return
  }
  const fullscreen = Boolean(request && 'fullscreen' in request && request.fullscreen)
  assistantWorkspaceOpen.value = fullscreen
  assistantDrawerRef.value?.openWithMode(fullscreen)
}

const { restoreRequest, clearRestoreRequest } = useAssistantReturn()

watch(restoreRequest, (req) => {
  if (!req) return
  clearRestoreRequest()
  if (!userStore.token) return
  searchVisible.value = false
  assistantWorkspaceOpen.value = req.fullscreen
  void assistantDrawerRef.value?.restoreConversation(req.sessionId, req.fullscreen)
})

watch(assistantVisible, (open) => {
  if (!open) assistantWorkspaceOpen.value = false
})

function handleShortcut(event: KeyboardEvent) {
  if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k' && !assistantVisible.value) {
    event.preventDefault()
    searchVisible.value = !searchVisible.value
  }
}

const syncTitle = () => {
  const item = findNavigationItem(route.path)
  let label = item?.label
  if (route.path === '/materials' && !Object.keys(route.query).length) label = '我的内容'
  if (route.path === '/profile') {
    const profileTitles: Record<string, string> = { account: '个人信息', email: '绑定邮箱', password: '修改密码' }
    label = profileTitles[String(route.query.view || '')] || '学习偏好'
  }
  if (route.path === '/analytics') {
    const titles: Record<string, string> = { overview: '学习概览', calendar: '学习日历', details: '详细统计' }
    label = titles[String(route.query.view)] || '我的学习'
  }
  if (route.path === '/admin/system') {
    label = route.query.tab === 'audit' ? '安全审计日志' : route.query.tab === 'health' ? '运行健康探针' : '用户管理'
  }
  document.title = label ? `${label} · ${APP_NAME}` : APP_NAME
}
watch(() => route.fullPath, syncTitle)

// 手机上左右滑动切换主导航；从可横向滚动的区域或输入控件开始的滑动不处理。
const SWIPE_PATHS = primaryLinks.map((item) => item.path)
const SWIPE_IGNORE = 'input, textarea, select, [contenteditable], .el-slider, .el-input-number, .floating-assistant'
let touchStartX = 0
let touchStartY = 0
let touchStartTime = 0
let touchIgnored = false

const startsInScrollableRow = (target: EventTarget | null) => {
  for (let node = target as HTMLElement | null; node && node !== document.body; node = node.parentElement) {
    if (node.scrollWidth > node.clientWidth + 1 && /auto|scroll/.test(getComputedStyle(node).overflowX)) return true
  }
  return false
}
function handleTouchStart(event: TouchEvent) {
  if (event.touches.length !== 1) return
  const target = event.target as HTMLElement | null
  touchIgnored = Boolean(target?.closest(SWIPE_IGNORE)) || startsInScrollableRow(target)
  touchStartX = event.touches[0].clientX
  touchStartY = event.touches[0].clientY
  touchStartTime = Date.now()
}

function handleTouchEnd(event: TouchEvent) {
  if (touchIgnored || event.changedTouches.length !== 1) return
  const deltaX = event.changedTouches[0].clientX - touchStartX
  const deltaY = event.changedTouches[0].clientY - touchStartY
  if (Date.now() - touchStartTime > 400 || Math.abs(deltaX) < 60 || Math.abs(deltaX) < Math.abs(deltaY) * 1.5) return
  const index = SWIPE_PATHS.indexOf(route.path)
  if (index === -1) return
  const next = SWIPE_PATHS[index + (deltaX < 0 ? 1 : -1)]
  if (next) void router.push(next)
}

onMounted(() => {
  window.addEventListener('keydown', handleShortcut)
  syncTitle()
  if (typeof IntersectionObserver !== 'undefined' && scrollSentinel.value) {
    sentinelObserver = new IntersectionObserver(([entry]) => {
      scrolled.value = !entry.isIntersecting
    })
    sentinelObserver.observe(scrollSentinel.value)
  }
  if (userStore.token && route.path !== '/profile') {
    const requestToken = userStore.token
    const previousProfile = userStore.profile
    void getProfileApi()
      .then((response) => {
        if (response.data.data && userStore.token === requestToken && userStore.profile === previousProfile) {
          userStore.setProfile(response.data.data)
        }
      })
      .catch(() => {
        /* 登录失效由共享拦截器统一处理。 */
      })
  }
})

onUnmounted(() => {
  window.removeEventListener('keydown', handleShortcut)
  sentinelObserver?.disconnect()
})
</script>
<style scoped>
.learning-shell {
  --shell-header-height: 60px;
  --shell-sidebar-width: var(--sidebar-rail-width, 82px);
  min-height: 100dvh;
  background: var(--bg);
}
.learning-shell__sentinel {
  position: absolute;
  top: 0;
  left: 0;
  width: 1px;
  height: 1px;
  pointer-events: none;
}
.learning-shell__main {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 100dvh;
  padding-left: var(--shell-sidebar-width);
  transition: padding-left var(--duration) var(--ease-out);
}
.workspace-content {
  width: 100%;
  min-height: calc(100dvh - var(--shell-header-height));
  padding: 24px 32px 48px;
  outline: none;
  overflow-x: clip;
}
/* 页内锚点和题号跳转时，目标停在吸顶栏下方而不是被它挡住。 */
.workspace-content :deep([id]) {
  scroll-margin-top: calc(var(--shell-header-height) + 16px);
}
.workspace-view-container {
  position: relative;
  width: 100%;
  max-width: var(--content-max-wide, 1600px);
  margin: 0 auto;
  min-height: calc(100dvh - var(--shell-header-height) - 120px);
}
.workspace-view-page {
  width: 100%;
}
/* 换页：Vertical Slide-Fade Out-In 纵向滑移淡入淡出 */
.page-enter-active {
  transition:
    opacity 0.2s cubic-bezier(0.22, 1, 0.36, 1),
    transform 0.22s cubic-bezier(0.22, 1, 0.36, 1);
}
.page-leave-active {
  transition:
    opacity 0.14s cubic-bezier(0.4, 0, 1, 1),
    transform 0.14s cubic-bezier(0.4, 0, 1, 1);
}
.page-enter-from {
  opacity: 0;
  transform: translate3d(0, 14px, 0);
}
.page-leave-to {
  opacity: 0;
  transform: translate3d(0, -10px, 0);
}
.workspace-progress-bar {
  position: fixed;
  top: 0;
  left: 0;
  z-index: 10000;
  height: 2px;
  background: linear-gradient(90deg, var(--brand), color-mix(in srgb, var(--brand) 55%, var(--accent)));
  pointer-events: none;
  transition:
    width 0.22s var(--ease-out),
    opacity 0.28s ease;
}
.skip-to-content {
  position: fixed;
  top: -80px;
  left: 20px;
  z-index: 4000;
  padding: 10px 16px;
  border-radius: var(--radius-sm);
  background: var(--brand);
  color: var(--on-brand);
}
.skip-to-content:focus {
  top: 10px;
}
@media (max-width: 1020px) {
  .workspace-content {
    padding: 20px 20px 40px;
  }
}
@media (max-width: 760px) {
  .learning-shell {
    --shell-header-height: calc(56px + env(safe-area-inset-top));
    --shell-sidebar-width: 0px;
    padding-bottom: env(safe-area-inset-bottom);
  }
  .learning-shell__main {
    padding-left: 0;
  }
  .workspace-content {
    padding: 16px 16px 28px;
  }
  .learning-shell--home .workspace-content {
    padding: 16px 16px 92px;
  }
}
</style>
