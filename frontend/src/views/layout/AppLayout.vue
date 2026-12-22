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
      @close-assistant="assistantVisible = false"
    />

    <div class="learning-shell__main">
      <WorkspaceTopbar :scrolled="scrolled" @search="searchVisible = true" />

      <main id="workspace-content" class="workspace-content" tabindex="-1">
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

    <WorkspaceBottomNav
      :assistant-active="assistantVisible && assistantWorkspaceOpen"
      @open-assistant="openAssistant({ fullscreen: true })"
      @close-assistant="assistantVisible = false"
    />
    <WorkspaceSearchDialog v-model="searchVisible" />
    <LoginPromptDialog />
    <NoteEditorDrawer v-if="noteRequest" @ask-assistant="openAssistant" />
    <SelectionAssistant @ask="openAssistant" />
    <FloatingAssistant
      ref="floatingAssistantRef"
      :open="assistantVisible"
      :suppressed="searchVisible"
      :study-context="isStudyContext"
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
import { computed, defineAsyncComponent, onMounted, onUnmounted, ref, watch } from 'vue'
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
import { resolveRouteBreadcrumb } from '@/config/navigation'
import { isStudyContextPath } from '@/composables/useAssistantLauncherPrefs'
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
const route = useRoute()
const router = useRouter()
const isStudyContext = computed(() => isStudyContextPath(route.path))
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

const { lastAssistantState, restoreRequest, requestReturnToAssistant, clearRestoreRequest } = useAssistantReturn()
let removeAfterEachHook: (() => void) | null = null
let pendingBackReturnFromAssistant = false

const handleBrowserPopstate = () => {
  // 浏览器原生后退时：先在 popstate 标记，或如果 Vue Router 已先完成切换则由 afterEach 补接。
  if (pendingBackReturnFromAssistant && userStore.token && lastAssistantState.value.sessionId && !assistantVisible.value) {
    pendingBackReturnFromAssistant = false
    requestReturnToAssistant(true)
  }
}

watch(restoreRequest, (req) => {
  if (!req) return
  clearRestoreRequest()
  if (!userStore.token) return
  searchVisible.value = false
  assistantWorkspaceOpen.value = req.fullscreen
  void assistantDrawerRef.value?.restoreConversation(req.sessionId, req.fullscreen, req.anchor)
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
  const { pageLabel } = resolveRouteBreadcrumb(route, { hasPassword: userStore.profile?.hasPassword })
  document.title = pageLabel ? `${pageLabel} · ${APP_NAME}` : APP_NAME
}
watch(() => route.fullPath, syncTitle)

onMounted(() => {
  window.addEventListener('keydown', handleShortcut)
  window.addEventListener('popstate', handleBrowserPopstate, true)
  removeAfterEachHook = router.afterEach((to, from) => {
    const leavingAssistantTarget = from.query.from === 'assistant' && to.query.from !== 'assistant'
    if (leavingAssistantTarget && userStore.token && lastAssistantState.value.sessionId && !assistantVisible.value) {
      // 浏览器原生后退（window.history.state.forward 非空且方向为回退）时，即使 afterEach 与 popstate 时序交错也能稳健恢复。
      const navType = (window.history.state as { forward?: string | null } | null)?.forward
      if (navType) {
        pendingBackReturnFromAssistant = false
        requestReturnToAssistant(true)
        return
      }
      pendingBackReturnFromAssistant = true
      window.setTimeout(() => {
        pendingBackReturnFromAssistant = false
      }, 400)
    }
  })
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
  window.removeEventListener('popstate', handleBrowserPopstate, true)
  removeAfterEachHook?.()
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
    padding: 16px 16px 88px;
  }
  .learning-shell--home .workspace-content {
    padding: 16px 16px 92px;
  }
}
</style>
