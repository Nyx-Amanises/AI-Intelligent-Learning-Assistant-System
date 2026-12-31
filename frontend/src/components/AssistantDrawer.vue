<template>
  <button
    v-if="!visible && showLauncher"
    ref="launcherRef"
    type="button"
    class="assistant-fab"
    :aria-label="`打开${ASSISTANT_NAME}`"
    aria-haspopup="dialog"
    @click="openPanel"
  >
    <span class="assistant-fab__icon">
      <AssistantMark :size="26" />
    </span>
    <span class="assistant-fab__label">{{ ASSISTANT_NAME }}</span>
  </button>

  <Teleport :to="readerHost || 'body'">
    <transition name="assistant-overlay">
      <div
        v-if="visible"
        class="assistant-overlay"
        :class="{
          'assistant-overlay--short': viewport.height < 540,
          'assistant-overlay--maximized': panelMaximized,
          'assistant-overlay--workspace': workspaceDocked,
          'assistant-overlay--reader': readerHost
        }"
        :style="overlayStyle"
        @click.self="closePanel"
      >
        <AssistantFocusTrap
          :trapped="visible && trapPanelFocus && !deleteConfirmationOpen"
          :loop="trapPanelFocus"
          :focus-trap-el="(isCompactLayout && mobileSidebarOpen ? sidebarRef : panelRef) || undefined"
          focus-start-el="container"
          @focus-after-released.prevent
          @release-requested="handleAssistantEscape"
        >
          <div
            id="global-assistant-panel"
            ref="panelRef"
            class="assistant-panel"
            :class="{
              'assistant-panel--dragging': panelDragging || panelResizing,
              'assistant-panel--sidebar-collapsed': desktopSidebarCollapsed,
              'assistant-panel--maximized': panelMaximized
            }"
            :style="panelStyle"
            role="dialog"
            :aria-modal="readerHost ? undefined : true"
            :aria-label="ASSISTANT_NAME"
            tabindex="-1"
            @keydown="handleAssistantEscape"
          >
            <template v-if="!isCompactLayout && !panelMaximized">
              <div
                class="assistant-resize-handle assistant-resize-handle--e"
                aria-hidden="true"
                @pointerdown="startPanelResize('e', $event)"
              />
              <div
                class="assistant-resize-handle assistant-resize-handle--w"
                aria-hidden="true"
                @pointerdown="startPanelResize('w', $event)"
              />
              <div
                class="assistant-resize-handle assistant-resize-handle--s"
                aria-hidden="true"
                @pointerdown="startPanelResize('s', $event)"
              />
              <div
                class="assistant-resize-handle assistant-resize-handle--n"
                aria-hidden="true"
                @pointerdown="startPanelResize('n', $event)"
              />
              <div
                class="assistant-resize-handle assistant-resize-handle--se"
                title="拖动调整窗口大小"
                aria-hidden="true"
                @pointerdown="startPanelResize('se', $event)"
              />
              <div
                class="assistant-resize-handle assistant-resize-handle--sw"
                aria-hidden="true"
                @pointerdown="startPanelResize('sw', $event)"
              />
              <div
                class="assistant-resize-handle assistant-resize-handle--ne"
                aria-hidden="true"
                @pointerdown="startPanelResize('ne', $event)"
              />
              <div
                class="assistant-resize-handle assistant-resize-handle--nw"
                aria-hidden="true"
                @pointerdown="startPanelResize('nw', $event)"
              />
            </template>
            <div v-if="mobileSidebarOpen" class="assistant-mobile-scrim" @click="closeMobileSidebar" />
            <AssistantSessionSidebar
              ref="sidebarComponentRef"
              :sessions="sessionPage.records"
              :total="sessionPage.total"
              :active-session-id="activeSessionId"
              :loading="sessionPageLoading"
              :creating="creatingBlank"
              :deleting="deleting"
              :selection-mode="selectionMode"
              :selected-ids="selectedSessionIds"
              :busy-session-ids="busySessionIds"
              :binding-label="currentBinding.label"
              :binding-helper-text="currentBinding.helperText"
              :collapsed="!isCompactLayout && desktopSidebarCollapsed"
              :mobile-open="mobileSidebarOpen"
              :sidebar-inert="isCompactLayout ? !mobileSidebarOpen : desktopSidebarCollapsed"
                @create="createFromSidebar"
              @refresh="loadSessionPage(!readerHost)"
              @select="selectSession"
              @command="handleSessionCommand"
              @toggle-selection-mode="setSelectionMode"
              @update-selection="updateSelection"
              @batch-delete="requestDeletion(selectedSessionIds)"
              @toggle-collapse="desktopSidebarCollapsed = true"
              @close-mobile="closeMobileSidebar"
            />

            <main
              class="assistant-main"
              :class="{ 'assistant-main--file-drag': fileDragActive }"
              :inert="isCompactLayout && mobileSidebarOpen"
              @dragenter.prevent="handlePanelDragEnter"
              @dragover.prevent
              @dragleave.prevent="handlePanelDragLeave"
              @drop.capture="resetPanelDrag"
              @drop.prevent="handlePanelDrop"
            >
              <Transition name="fade-drop">
                <div v-if="fileDragActive" class="assistant-drop-mask" aria-hidden="true">
                  <div class="assistant-drop-mask__card">
                    <svg
                      width="28"
                      height="28"
                      viewBox="0 0 24 24"
                      fill="none"
                      stroke="currentColor"
                      stroke-width="1.8"
                      stroke-linecap="round"
                      stroke-linejoin="round"
                    >
                      <path d="M12 16V4m0 0-4 4m4-4 4 4" />
                      <path d="M4 17v2a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-2" />
                    </svg>
                    <strong>松开即可上传文件或图片</strong>
                    <span>支持 PDF、Word、PPT、TXT、Markdown 及常见图片</span>
                  </div>
                </div>
              </Transition>
              <AssistantTopbar
                ref="topbarRef"
                :title="sessionDetail ? sessionDetail.title || '新对话' : ASSISTANT_NAME"
                :show-title="Boolean(sessionDetail && sessionDetail.messages.length)"
                :loading="sessionPageLoading"
                :sidebar-collapsed="!isCompactLayout && desktopSidebarCollapsed"
                :mobile-sidebar-open="mobileSidebarOpen"
                :draggable="!isCompactLayout && !panelMaximized"
                :maximized="panelMaximized"
                :workspace-mode="workspaceDocked"
                :deep-thinking="deepThinking"
                :thinking-effort="thinkingEffort"
                @update:thinking-effort="thinkingEffort = $event"
                @open-menu="openMobileSidebar"
                @expand-sidebar="desktopSidebarCollapsed = false"
                @search-sessions="handleExpandAndSearch"
                @create-session="createFromSidebar"
                @refresh="loadSessionPage(!readerHost)"
                @close="closePanel"
                @toggle-maximize="togglePanelMaximize"
                @drag-start="startPanelDrag"
              />

              <div v-if="aiMockMode" class="assistant-mock-notice" role="status">
                <strong>演示模式</strong>
                <span v-if="userStore.isAdmin">当前使用模拟回复。连接真实模型，可前往「AI 配置」切换使用方式。</span>
                <span v-else>当前处于演示模式，如需连接真实模型请联系管理员在后台配置。</span>
              </div>

              <div v-if="waitingForReader" class="assistant-draft-notice" role="status">
                {{ sendingMessage ? '上一段对话仍在生成' : '正在处理上一段对话' }}，完成后将切换到当前书籍。
              </div>
              <div v-else-if="sessionSwitching" class="assistant-draft-notice" role="status">正在加载对话…</div>
              <div v-else-if="savedDrafts.length" class="assistant-draft-notice" role="status">
                <span>本对话另有 {{ savedDrafts.length }} 条草稿，刷新页面后清除。</span>
                <el-button text type="primary" :disabled="sendingMessage || hasPendingAttachments" @click="swapSavedDraft">
                  {{ draftMessage || attachments.length ? '交换草稿' : '恢复草稿' }}
                </el-button>
                <el-button text @click="discardSavedDraft">丢弃一条</el-button>
              </div>
              <div v-if="sessionDetail?.currentContextType === 'MATERIALS'" class="assistant-draft-notice">
                <span>正在对 {{ sessionDetail.currentMaterialIds?.length }} 份附件提问。上传新附件可替换本组。</span>
                <el-button text type="primary" :disabled="sendingMessage || sessionSwitching" @click="createSession(false)">新建普通对话</el-button>
              </div>
              <AssistantHome
                v-if="!sessionDetail || !sessionDetail.messages.length"
                :key="sessionDetail?.id ?? 'home'"
                :disabled="composerLocked"
                v-model:draft="draftMessage"
                v-model:deep-thinking="deepThinking"
                v-model:thinking-effort="thinkingEffort"
                v-model:web-search="webSearch"
                :attachments="attachments"
                :has-pending-attachments="hasPendingAttachments"
                :greeting-name="greetingName"
                :binding-label="currentBinding.label"
                :quick-prompts="quickPrompts"
                :sending="sendingMessage"
                @add-files="addAttachmentFiles"
                @remove-attachment="removeAttachment"
                @send="sendMessage"
                @pick-prompt="fillPrompt"
              />

              <AssistantConversation
                v-else
                ref="conversationRef"
                :key="sessionDetail.id"
                :disabled="composerLocked"
                v-model:draft="draftMessage"
                v-model:deep-thinking="deepThinking"
                v-model:thinking-effort="thinkingEffort"
                v-model:web-search="webSearch"
                :attachments="attachments"
                :has-pending-attachments="hasPendingAttachments"
                :session="sessionDetail"
                :loading-history="loadingHistory"
                :history-error="historyError"
                @load-earlier="loadEarlierMessages"
                :sending="sendingMessage"
                :streaming-message-id="streamingMessageId"
                :related-tool-calls="relatedToolCallMap"
                :memory-map="memoryMap"
                :quick-prompts="quickPrompts"
                :live-announcement="liveAnnouncement"
                :action="pendingAction"
                :action-loading="actionLoading"
                :action-error="actionError"
                :action-busy="actionBusy"
                :restore-anchor="savedReturnAnchor"
                @add-files="addAttachmentFiles"
                @remove-attachment="removeAttachment"
                @send="handleSendMessage"
                @steer="handleSteerMessage"
                @stop="stopStreaming"
                @delete="removeSession(sessionDetail.id)"
                @pick-prompt="fillPrompt"
                @open-practice="handleNavigateFromCard"
                @submit-clarification="handleClarificationSubmit"
                @feedback="handleMessageFeedback"
                @regenerate="handleRegenerate"
                @decide-action="decideAction"
                @refresh-action="refreshAction"
                @anchor-restored="savedReturnAnchor = null"
              />
            </main>
          </div>
        </AssistantFocusTrap>
      </div>
    </transition>

    <AssistantDeleteDialog
      :open="deleteConfirmationOpen"
      :count="pendingDeleteIds.length"
      :deleting="deleting"
      :error="deleteError"
      :z-index="overlayZIndex + 10"
      @cancel="cancelDeletion"
      @confirm="confirmDeletion"
    />
  </Teleport>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, shallowRef, watch } from 'vue'
import { ElMessage, useZIndex } from 'element-plus'
import AssistantFocusTrap from 'element-plus/es/components/focus-trap/index.mjs'
import { getAiConfigApi } from '@/api/modules/ai'
import { type AssistantMessage, updateAssistantMessageFeedbackApi } from '@/api/modules/assistant'
import { getErrorMessage } from '@/utils/errorMessage'
import { useUserStore } from '@/stores/user'
import AssistantMark from '@/components/assistant/AssistantMark.vue'
import AssistantSessionSidebar from '@/components/assistant/AssistantSessionSidebar.vue'
import AssistantTopbar from '@/components/assistant/AssistantTopbar.vue'
import AssistantHome from '@/components/assistant/AssistantHome.vue'
import AssistantConversation from '@/components/assistant/AssistantConversation.vue'
import type { AssistantThreadAnchor } from '@/components/assistant/AssistantThread.vue'
import AssistantDeleteDialog from '@/components/assistant/AssistantDeleteDialog.vue'
import { ASSISTANT_NAME } from '@/config/brand'
import { useAssistantPageBinding } from '@/composables/useAssistantPageBinding'
import { activeReaderContext, patchActiveReaderMaterialId } from '@/composables/useReaderAssistantContext'
import { useAssistantReturn } from '@/composables/useAssistantReturn'
import { useAssistantSessions } from '@/composables/useAssistantSessions'
import { useAssistantStream } from '@/composables/useAssistantStream'
import { useAssistantActions } from '@/composables/useAssistantActions'
import { useModalShell } from '@/composables/useModalShell'
import { isSurfaceVisible, topVisibleDialog } from '@/utils/dialogSurface'

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    showLauncher?: boolean
    launcherElement?: HTMLElement | null
  }>(),
  {
    showLauncher: true
  }
)

const emit = defineEmits<{
  (event: 'update:modelValue', value: boolean): void
}>()

const userStore = useUserStore()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const panelRef = ref<HTMLElement | null>(null)
const launcherRef = ref<HTMLButtonElement | null>(null)
const focusLauncherRef = computed(() => props.launcherElement || launcherRef.value)
const sidebarComponentRef = ref<InstanceType<typeof AssistantSessionSidebar> | null>(null)
const topbarRef = ref<InstanceType<typeof AssistantTopbar> | null>(null)
const conversationRef = ref<InstanceType<typeof AssistantConversation> | null>(null)
const sidebarRef = computed(() => sidebarComponentRef.value?.rootRef ?? null)
const mobileMenuRef = computed(() => topbarRef.value?.menuButtonRef ?? null)

const aiMockMode = ref(false)
const aiConfigChecking = ref(false)
const readerHost = shallowRef<HTMLElement | null>(null)
const readerSidebarCollapsed = ref(true)
const modalSidebarCollapsed = ref(false)
const desktopSidebarCollapsed = computed({
  get: () => (readerHost.value ? readerSidebarCollapsed.value : modalSidebarCollapsed.value),
  set: (value) => {
    if (readerHost.value) readerSidebarCollapsed.value = value
    else modalSidebarCollapsed.value = value
  }
})
let readerObserver: MutationObserver | undefined
const savedReturnAnchor = ref<AssistantThreadAnchor | null>(null)
const { nextZIndex } = useZIndex()
const overlayZIndex = ref(0)
const viewport = reactive({ height: 0, width: 0, top: 0, left: 0 })
type ResizeDirection = 'n' | 's' | 'e' | 'w' | 'ne' | 'nw' | 'se' | 'sw'

const panelOffset = reactive({ x: 0, y: 0 })
const panelSize = reactive<{ width: number | null; height: number | null }>({ width: null, height: null })
const panelDragging = ref(false)
const panelResizing = ref(false)
const panelMaximized = ref(false)
/** 从左侧导航栏进入的全屏 AI 工作台模式：保留左侧 82px 导航栏且禁止缩小窗口。 */
const workspaceDocked = ref(false)
const PANEL_MIN_WIDTH = 560
const PANEL_MIN_HEIGHT = 440
const PANEL_PAD = 16
let panelDragOrigin: { pointerId: number; startX: number; startY: number; originX: number; originY: number } | null =
  null
let panelResizeOrigin: {
  pointerId: number
  direction: ResizeDirection
  startX: number
  startY: number
  originWidth: number
  originHeight: number
  originX: number
  originY: number
} | null = null
const overlayStyle = computed(() => {
  if (workspaceDocked.value && !isCompactLayout.value) {
    const sidebarWidth = document.querySelector<HTMLElement>('.workspace-sidebar')?.getBoundingClientRect().width || 82
    return {
      zIndex: 42,
      top: `${viewport.top}px`,
      left: `${viewport.left + sidebarWidth}px`,
      width: `${Math.max(0, viewport.width - sidebarWidth)}px`,
      height: `${viewport.height}px`
    }
  }
  // 移动端通过底栏打开 AI 助教时，保留下方 4 格导航栏，不遮挡切换入口
  if (workspaceDocked.value && viewport.width <= 760 && !readerHost.value) {
    const bottomNavHeight = document.querySelector<HTMLElement>('.bottom-nav')?.getBoundingClientRect().height || 62
    return {
      zIndex: 35,
      top: `${viewport.top}px`,
      left: `${viewport.left}px`,
      width: `${viewport.width}px`,
      height: `${Math.max(0, viewport.height - bottomNavHeight)}px`
    }
  }
  return {
    zIndex: overlayZIndex.value,
    top: `${viewport.top}px`,
    left: `${viewport.left}px`,
    width: `${viewport.width}px`,
    height: `${viewport.height}px`
  }
})
const panelStyle = computed(() => {
  if (isCompactLayout.value || panelMaximized.value) return undefined
  const style: Record<string, string> = {}
  if (panelSize.width) style.width = `${panelSize.width}px`
  if (panelSize.height) style.height = `${panelSize.height}px`
  if (panelOffset.x !== 0 || panelOffset.y !== 0) {
    style.transform = `translate3d(${panelOffset.x}px, ${panelOffset.y}px, 0)`
  }
  return Object.keys(style).length ? style : undefined
})

const clampPanelOffset = (nextX: number, nextY: number, widthOverride?: number, heightOverride?: number) => {
  const panel = panelRef.value
  const pw = widthOverride ?? panel?.offsetWidth ?? 900
  const ph = heightOverride ?? panel?.offsetHeight ?? 760
  const vw = viewport.width || window.innerWidth
  const vh = viewport.height || window.innerHeight
  // 阅读浮窗以右侧为原点，普通弹窗以视口中心为原点。
  const maxShiftX = Math.max(0, (vw - pw) / 2 - PANEL_PAD)
  const maxShiftY = Math.max(0, (vh - ph) / 2 - PANEL_PAD)
  return {
    x: readerHost.value
      ? Math.min(0, Math.max(-2 * maxShiftX, nextX))
      : Math.min(maxShiftX, Math.max(-maxShiftX, nextX)),
    y: Math.min(maxShiftY, Math.max(-maxShiftY, nextY))
  }
}

const onPanelPointerMove = (event: PointerEvent) => {
  if (!panelDragOrigin || event.pointerId !== panelDragOrigin.pointerId) return
  const clamped = clampPanelOffset(
    panelDragOrigin.originX + (event.clientX - panelDragOrigin.startX),
    panelDragOrigin.originY + (event.clientY - panelDragOrigin.startY)
  )
  panelOffset.x = clamped.x
  panelOffset.y = clamped.y
}

const stopPanelDrag = () => {
  if (!panelDragOrigin) return
  panelDragOrigin = null
  panelDragging.value = false
  window.removeEventListener('pointermove', onPanelPointerMove)
  window.removeEventListener('pointerup', stopPanelDrag)
  window.removeEventListener('pointercancel', stopPanelDrag)
}

const startPanelDrag = (event: PointerEvent) => {
  if (isCompactLayout.value || panelMaximized.value || !event.isPrimary || event.button !== 0) return
  panelDragOrigin = {
    pointerId: event.pointerId,
    startX: event.clientX,
    startY: event.clientY,
    originX: panelOffset.x,
    originY: panelOffset.y
  }
  panelDragging.value = true
  window.addEventListener('pointermove', onPanelPointerMove)
  window.addEventListener('pointerup', stopPanelDrag)
  window.addEventListener('pointercancel', stopPanelDrag)
}

const onPanelResizeMove = (event: PointerEvent) => {
  if (!panelResizeOrigin || event.pointerId !== panelResizeOrigin.pointerId) return
  const vw = viewport.width || window.innerWidth
  const vh = viewport.height || window.innerHeight
  const maxW = Math.max(PANEL_MIN_WIDTH, vw - PANEL_PAD * 2)
  const maxH = Math.max(PANEL_MIN_HEIGHT, vh - PANEL_PAD * 2)
  const minW = Math.min(PANEL_MIN_WIDTH, maxW)
  const minH = Math.min(PANEL_MIN_HEIGHT, maxH)
  const dx = event.clientX - panelResizeOrigin.startX
  const dy = event.clientY - panelResizeOrigin.startY
  const dir = panelResizeOrigin.direction

  let nextWidth = panelResizeOrigin.originWidth
  let nextHeight = panelResizeOrigin.originHeight
  let nextX = panelResizeOrigin.originX
  let nextY = panelResizeOrigin.originY

  if (dir.includes('e')) {
    const rawW = Math.min(maxW, Math.max(minW, panelResizeOrigin.originWidth + dx))
    nextX = panelResizeOrigin.originX + (rawW - panelResizeOrigin.originWidth) * (readerHost.value ? 1 : 0.5)
    nextWidth = rawW
  } else if (dir.includes('w')) {
    const rawW = Math.min(maxW, Math.max(minW, panelResizeOrigin.originWidth - dx))
    nextX = panelResizeOrigin.originX - (rawW - panelResizeOrigin.originWidth) * (readerHost.value ? 0 : 0.5)
    nextWidth = rawW
  }

  if (dir.includes('s')) {
    const rawH = Math.min(maxH, Math.max(minH, panelResizeOrigin.originHeight + dy))
    nextY = panelResizeOrigin.originY + (rawH - panelResizeOrigin.originHeight) / 2
    nextHeight = rawH
  } else if (dir.includes('n')) {
    const rawH = Math.min(maxH, Math.max(minH, panelResizeOrigin.originHeight - dy))
    nextY = panelResizeOrigin.originY - (rawH - panelResizeOrigin.originHeight) / 2
    nextHeight = rawH
  }

  panelSize.width = Math.round(nextWidth)
  panelSize.height = Math.round(nextHeight)
  const clamped = clampPanelOffset(nextX, nextY, panelSize.width, panelSize.height)
  panelOffset.x = clamped.x
  panelOffset.y = clamped.y
}

const stopPanelResize = () => {
  if (!panelResizeOrigin) return
  panelResizeOrigin = null
  panelResizing.value = false
  window.removeEventListener('pointermove', onPanelResizeMove)
  window.removeEventListener('pointerup', stopPanelResize)
  window.removeEventListener('pointercancel', stopPanelResize)
}

const startPanelResize = (direction: ResizeDirection, event: PointerEvent) => {
  if (isCompactLayout.value || panelMaximized.value || !event.isPrimary || event.button !== 0 || !panelRef.value) return
  event.preventDefault()
  event.stopPropagation()
  panelResizeOrigin = {
    pointerId: event.pointerId,
    direction,
    startX: event.clientX,
    startY: event.clientY,
    originWidth: panelRef.value.offsetWidth,
    originHeight: panelRef.value.offsetHeight,
    originX: panelOffset.x,
    originY: panelOffset.y
  }
  panelResizing.value = true
  window.addEventListener('pointermove', onPanelResizeMove)
  window.addEventListener('pointerup', stopPanelResize)
  window.addEventListener('pointercancel', stopPanelResize)
}

const togglePanelMaximize = async () => {
  stopPanelDrag()
  stopPanelResize()
  panelMaximized.value = !panelMaximized.value
  await nextTick()
  if (!panelMaximized.value) syncViewport()
}

const syncViewport = () => {
  const visual = window.visualViewport
  viewport.height = visual?.height || window.innerHeight
  viewport.width = visual?.width || window.innerWidth
  viewport.top = visual?.offsetTop || 0
  viewport.left = visual?.offsetLeft || 0
  if (panelSize.width) {
    panelSize.width = Math.min(panelSize.width, Math.max(PANEL_MIN_WIDTH, viewport.width - PANEL_PAD * 2))
  }
  if (panelSize.height) {
    panelSize.height = Math.min(panelSize.height, Math.max(PANEL_MIN_HEIGHT, viewport.height - PANEL_PAD * 2))
  }
  if (!panelMaximized.value && (panelOffset.x !== 0 || panelOffset.y !== 0)) {
    const clamped = clampPanelOffset(
      panelOffset.x,
      panelOffset.y,
      panelSize.width ?? undefined,
      panelSize.height ?? undefined
    )
    panelOffset.x = clamped.x
    panelOffset.y = clamped.y
  }
}

const handleWindowEscape = (event: KeyboardEvent) => {
  if (event.key !== 'Escape' || event.defaultPrevented || event.isComposing) return
  if (!visible.value || !workspaceDocked.value) return
  if (panelRef.value?.contains(document.activeElement)) return
  handleAssistantEscape(event)
}

onMounted(() => {
  syncViewport()
  window.addEventListener('resize', syncViewport)
  window.addEventListener('keydown', handleWindowEscape)
  window.visualViewport?.addEventListener('resize', syncViewport)
  window.visualViewport?.addEventListener('scroll', syncViewport)
})

onBeforeUnmount(() => {
  cancelReaderSession()
  readerObserver?.disconnect()
  stopPanelDrag()
  stopPanelResize()
  window.removeEventListener('resize', syncViewport)
  window.removeEventListener('keydown', handleWindowEscape)
  window.visualViewport?.removeEventListener('resize', syncViewport)
  window.visualViewport?.removeEventListener('scroll', syncViewport)
})

const greetingName = computed(() => userStore.profile?.nickname || userStore.profile?.username || '同学')

const { currentBinding } = useAssistantPageBinding()

const {
  isCompactLayout,
  mobileSidebarOpen,
  openPanel,
  closePanel,
  openMobileSidebar,
  closeMobileSidebar,
  handlePanelKeydown
} = useModalShell({
  visible,
  panelRef,
  sidebarRef,
  launcherRef: focusLauncherRef,
  mobileMenuRef,
  externalFocusTrap: true,
  isModal: () => !readerHost.value && !workspaceDocked.value,
  onOpen: () => {
    const requestedMax = pendingOpenMaximized
    pendingOpenMaximized = null
    const { element } = topVisibleDialog()
    const reader =
      !requestedMax && element?.matches('.resource-source-dialog, .material-detail-dialog') ? element : null
    if (reader || readerHost.value) {
      panelSize.width = null
      panelSize.height = null
      panelMaximized.value = false
    }
    readerHost.value = reader
    if (requestedMax === true && !reader) {
      workspaceDocked.value = true
      panelMaximized.value = true
    } else {
      workspaceDocked.value = false
      if (!reader && requestedMax !== null) {
        panelMaximized.value = requestedMax
      }
    }
    if (reader) {
      readerSidebarCollapsed.value = true
      // Element Plus hides dialogs after their leave transition and can keep their content mounted.
      readerObserver = new MutationObserver(() => {
        if (!reader.isConnected || !isSurfaceVisible(reader)) closePanel()
      })
      for (
        let ancestor: HTMLElement | null = reader;
        ancestor && ancestor !== document.documentElement;
        ancestor = ancestor.parentElement
      ) {
        readerObserver.observe(ancestor, {
          childList: true,
          attributes: true,
          attributeFilter: ['style', 'class', 'hidden']
        })
      }
    }
    overlayZIndex.value = nextZIndex()
    panelOffset.x = 0
    panelOffset.y = 0
    syncViewport()
    mobileSidebarOpen.value = false
    // 布局持续挂载，收起后保留会话、未发送草稿以及正在生成的回复。
    void loadAiConfigNotice()
    if (!sessionPageLoading.value) void loadSessionPage(false)
  }
})

const trapPanelFocus = computed(() => (!readerHost.value && !workspaceDocked.value) || mobileSidebarOpen.value)
watch(visible, (open) => {
  if (open) return
  workspaceDocked.value = false
  readerObserver?.disconnect()
  readerObserver = undefined
  stopPanelDrag()
  stopPanelResize()
})

const {
  sessionPage,
  sessionPageLoading,
  creatingBlank,
  deleting,
  selectionMode,
  selectedSessionIds,
  pendingDeleteIds,
  deleteError,
  deleteConfirmationOpen,
  updateSelection,
  setSelectionMode,
  requestDeletion,
  cancelDeletion,
  confirmDeletion,
  activeSessionId,
  sessionDetail,
  sessionSwitching,
  loadingHistory,
  historyError,
  loadEarlierMessages,
  sessionActionBusy,
  resumeReaderSession,
  cancelReaderSession,
  resetAccountSessions,
  loadSessionPage,
  loadSessionDetail,
  selectSession,
  createSession,
  removeSession,
  handleSessionCommand
} = useAssistantSessions({
  resolveBoundPayload: () => (currentBinding.value.bindable ? currentBinding.value.payload : null),
  beforeSwitch: () => abortStreamingIfNeeded(),
  isStreamingSession: (sessionId) => pendingTurn.value?.sessionId === sessionId,
  onDetailLoaded: (detail) => ingestToolCalls(detail.recentToolCalls),
  afterSelect: () => closeMobileSidebar(),
  onDeleted: (id) => releaseSessionDrafts(id)
})

const waitingForReader = ref(false)
const composerLocked = computed(() => sessionSwitching.value || deleting.value || waitingForReader.value)
// 翻页、切章和公共教材自动导入时书的身份不变，不应重载对话。
const readerBook = computed(() => {
  const reader = activeReaderContext.value
  if (!visible.value || !readerHost.value || !reader) return null
  const id = reader.source === 'resource' ? reader.resourceId : reader.materialId
  return id ? `${reader.source}:${id}` : null
})
const {
  draftMessage,
  savedDrafts,
  swapSavedDraft,
  discardSavedDraft,
  deepThinking,
  thinkingEffort,
  webSearch,
  attachments,
  hasPendingAttachments,
  addAttachmentFiles,
  removeAttachment,
  sendingMessage,
  pendingTurn,
  liveAnnouncement,
  memoryMap,
  streamingMessageId,
  relatedToolCallMap,
  ingestToolCalls,
  resetStreamState,
  releaseSessionDrafts,
  recoverHomeDraft,
  sendClarification,
  regenerateMessage,
  sendMessage,
  steerMessage,
  stopStreaming,
  abortStreamingIfNeeded
} = useAssistantStream({
  sessionDetail,
  homeDraftKey: readerBook,
  activeSessionId,
  sessionSwitching: composerLocked,
  sessionPage,
  loadSessionPage,
  loadSessionDetail,
  createSession,
  shouldBindCurrentPage: () => currentBinding.value.bindable,
  resolveMessageContext: () => {
    if (!readerHost.value || !currentBinding.value.bindable || sessionDetail.value?.currentContextType === 'MATERIALS') return null
    const payload = currentBinding.value.payload
    const boundMaterialId = sessionDetail.value?.currentMaterialId
    if (payload.materialId && boundMaterialId === payload.materialId) return null
    return payload
  },
  requestScroll: (force) => conversationRef.value?.scrollToBottom(force)
})

let readerResume: Promise<void> | null = null
watch([readerBook, sendingMessage, deleting], ([book, sending, removing], [previousBook]) => {
  if (book === previousBook && !waitingForReader.value) return
  waitingForReader.value = false
  cancelReaderSession()
  readerResume = null
  const reader = activeReaderContext.value
  if (!book || !reader || !userStore.token) return
  const materialId = reader.materialId ?? reader.linkedMaterialId
  if (materialId && sessionDetail.value?.currentContextType === 'MATERIAL' &&
    sessionDetail.value.currentMaterialId === materialId) return
  if (sending || removing) {
    waitingForReader.value = true
    return
  }
  if (book === previousBook && sessionSwitching.value) return
  const query = reader.source === 'resource' && reader.resourceId
    ? { resourceId: reader.resourceId }
    : materialId ? { materialId } : null
  if (!query) return
  readerResume = resumeReaderSession(query).then((detail) => {
    if (detail && book === readerBook.value && 'resourceId' in query) {
      patchActiveReaderMaterialId(query.resourceId, detail.currentMaterialId, false)
    }
  })
})

watch(() => userStore.token, () => {
  waitingForReader.value = false
  readerResume = null
  resetStreamState()
  resetAccountSessions()
}, { flush: 'sync' })

const actionSessionId = computed(() => (visible.value ? sessionDetail.value?.id || null : null))
const {
  action: pendingAction,
  loading: actionLoading,
  error: actionError,
  busy: actionBusy,
  refresh: refreshAction,
  decide: decideAction
} = useAssistantActions({ sessionId: actionSessionId, sending: sendingMessage })

const busySessionIds = computed(() => sessionPage.records.map((item) => item.id).filter((id) => sessionActionBusy(id)))

const quickPrompts = computed(() => {
  const sessionContextType = String(sessionDetail.value?.currentContextType || '').toUpperCase()
  const bindingContextType = String(currentBinding.value.payload.contextType || '').toUpperCase()
  const contextType = sessionDetail.value?.messages?.length ? sessionContextType : bindingContextType || sessionContextType

  if (contextType === 'MATERIALS') {
    return ['逐份概括这些附件的核心内容', '比较它们的共同点和差异', '按资料来源整理复习提纲']
  }
  if (contextType === 'MATERIAL' || contextType === 'RESOURCE') {
    return ['这本书主要讲什么？', '帮我梳理核心知识点与章节脉络', '给我一份循序渐进的阅读与复习建议']
  }

  if (contextType === 'PRACTICE_SESSION') {
    return ['帮我分析这次练习的薄弱点', '简答题为什么容易丢分', '根据这次练习给我一个复习顺序']
  }

  if (contextType === 'QUESTION_SET') {
    return ['这套题主要覆盖了哪些知识点', '这套题的难度分布怎么样', '刷完这套题后下一步怎么复习']
  }

  return [
    '帮我找一份 Python 或数据结构教材资料',
    '帮我完成今日学习打卡并汇总近期学习记录',
    '分析我的错题本高频错因并推荐对应课程资源',
    '看看我近 7 天的学习统计与薄弱知识点'
  ]
})

const loadAiConfigNotice = async () => {
  if (aiConfigChecking.value) {
    return
  }
  aiConfigChecking.value = true
  try {
    const res = await getAiConfigApi()
    aiMockMode.value = Boolean(res.data?.data?.mockMode)
  } catch {
    aiMockMode.value = false
  } finally {
    aiConfigChecking.value = false
  }
}

const createFromSidebar = async () => {
  const bindPage = Boolean(readerHost.value && currentBinding.value.bindable)
  const created = await createSession(bindPage)
  if (created && !bindPage) recoverHomeDraft()
}

const fillPrompt = (prompt: string) => {
  if (composerLocked.value) return
  const existing = draftMessage.value
  const combined = existing.trim() && existing.trim() !== prompt ? `${existing}\n\n${prompt}` : prompt
  if (combined.length > 4000) {
    ElMessage.warning('输入框已有较长草稿，请先发送或整理草稿后再引用。')
    return
  }
  draftMessage.value = combined
  panelRef.value?.querySelector<HTMLTextAreaElement>('textarea')?.focus()
}

const handleClarificationSubmit = (answerText: string) => {
  if (sendingMessage.value || !answerText.trim()) return
  savedReturnAnchor.value = null
  void sendClarification(answerText)
}

const handleRegenerate = (parent: AssistantMessage) => {
  savedReturnAnchor.value = null
  void regenerateMessage(parent)
}

const handleMessageFeedback = async (messageId: number, value: 'UP' | 'DOWN' | null) => {
  const detail = sessionDetail.value
  if (!detail) return
  const target = detail.messages.find((item) => item.id === messageId)
  if (!target) return
  const previous = target.feedback ?? null
  target.feedback = value
  try {
    const res = await updateAssistantMessageFeedbackApi(detail.id, messageId, value)
    const updated = res.data?.data
    if (updated) {
      target.feedback = updated.feedback ?? null
      target.feedbackAt = updated.feedbackAt ?? null
    }
    if (value === 'UP') ElMessage.success('感谢点赞反馈')
    else if (value === 'DOWN') ElMessage.success('已记录反馈，我们会继续优化')
  } catch (error) {
    target.feedback = previous
    ElMessage.error(getErrorMessage(error, '反馈提交失败，请稍后重试'))
  }
}

const handleSendMessage = () => {
  savedReturnAnchor.value = null
  void sendMessage()
}

const handleSteerMessage = () => {
  savedReturnAnchor.value = null
  void steerMessage()
}

const { rememberAssistantReturn } = useAssistantReturn()

const handleNavigateFromCard = (messageId?: number) => {
  const currentSessionId = sessionDetail.value?.id ?? null
  const anchor = currentSessionId
    ? {
        sessionId: currentSessionId,
        scrollTop: conversationRef.value?.getScrollTop() ?? 0,
        messageId,
        token: Date.now()
      }
    : null
  if (anchor) {
    savedReturnAnchor.value = anchor
  }
  rememberAssistantReturn(currentSessionId, workspaceDocked.value || panelMaximized.value, anchor)
  // 工作台由路由统一收起，避免在 RouterLink 的目标跳转之前触发第二次导航。
  if (!workspaceDocked.value) closePanel()
}

const handleExpandAndSearch = async () => {
  desktopSidebarCollapsed.value = false
  await nextTick()
  void sidebarComponentRef.value?.focusSearch()
}

const handleAssistantEscape = (event?: KeyboardEvent) => {
  if (deleteConfirmationOpen.value) {
    if (!event || event.key === 'Escape') {
      cancelDeletion()
    }
    return
  }
  if (selectionMode.value && event?.key === 'Escape') {
    event.preventDefault()
    event.stopPropagation()
    setSelectionMode(false)
    return
  }
  handlePanelKeydown(event as KeyboardEvent)
}

const openingPractice = ref(false)
let pendingOpenMaximized: boolean | null = null

const openWithMode = (maximized: boolean) => {
  if (visible.value) {
    if (maximized && !readerHost.value) {
      workspaceDocked.value = true
      panelMaximized.value = true
    } else if (!maximized) {
      workspaceDocked.value = false
      panelMaximized.value = false
    }
    return
  }
  pendingOpenMaximized = maximized
  openPanel()
}

const openPracticeAnalysis = async (practiceSessionId: number) => {
  if (openingPractice.value) return
  if (sendingMessage.value) {
    ElMessage.info('助手正在回复，请先停止生成，再分析这次练习。')
    pendingOpenMaximized = false
    openPanel()
    return
  }
  if (currentBinding.value.payload.practiceSessionId !== practiceSessionId) {
    ElMessage.warning('练习记录正在切换，请打开记录后重试。')
    return
  }
  openingPractice.value = true
  try {
    pendingOpenMaximized = false
    openPanel()
    await nextTick()
    if (currentBinding.value.payload.practiceSessionId !== practiceSessionId) return
    const detail = await createSession(true, true)
    if (detail?.currentPracticeSessionId === practiceSessionId) {
      fillPrompt('请分析这次练习的作答情况、失分原因，并给出下一步复习建议。')
    }
  } finally {
    openingPractice.value = false
  }
}

const openWithPrompt = async (prompt?: string) => {
  pendingOpenMaximized = false
  openPanel()
  const trimmed = prompt?.trim()
  if (!trimmed) return
  await nextTick()
  // 划词提问也会首次打开面板，等续聊结束后再把选中内容填入正确的输入框。
  const pending = readerResume
  if (pending) await pending
  if (!visible.value || pending !== readerResume) return
  fillPrompt(trimmed)
}

const restoreConversation = async (
  sessionId: number | null,
  fullscreen: boolean,
  anchor?: AssistantThreadAnchor | null
) => {
  const nextAnchor = anchor || savedReturnAnchor.value
  if (nextAnchor) {
    savedReturnAnchor.value = { ...nextAnchor, token: Date.now() }
  }
  openWithMode(fullscreen)
  await nextTick()
  if (sessionId && sessionDetail.value?.id !== sessionId) {
    await selectSession(sessionId)
  }
}

const fileDragActive = ref(false)
let fileDragDepth = 0

const handlePanelDragEnter = (event: DragEvent) => {
  if (!event.dataTransfer?.types?.includes('Files')) return
  fileDragDepth++
  fileDragActive.value = true
}

const handlePanelDragLeave = () => {
  fileDragDepth = Math.max(0, fileDragDepth - 1)
  if (fileDragDepth === 0) fileDragActive.value = false
}

const resetPanelDrag = () => {
  fileDragDepth = 0
  fileDragActive.value = false
}

const handlePanelDrop = (event: DragEvent) => {
  const files = event.dataTransfer?.files
  if (files && files.length > 0) {
    addAttachmentFiles(files)
  }
}

defineExpose({ openWithMode, openPracticeAnalysis, openWithPrompt, restoreConversation })
</script>

<style scoped>
.assistant-fab {
  position: fixed;
  right: 24px;
  bottom: 24px;
  z-index: 1500;
  display: inline-flex;
  align-items: center;
  gap: 10px;
  min-height: 52px;
  padding: 12px 18px;
  border: 1px solid color-mix(in srgb, var(--brand) 38%, var(--line-strong));
  border-radius: var(--radius-lg);
  background: var(--panel);
  color: var(--brand);
  box-shadow: var(--shadow-lg);
  cursor: pointer;
}

.assistant-fab__icon {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  border-radius: 50%;
  background: var(--brand-light);
  color: var(--brand);
}

.assistant-fab__label {
  font-size: 14px;
  font-weight: 500;
}

.assistant-overlay {
  position: fixed;
  display: flex;
  align-items: center;
  justify-content: center;
  box-sizing: border-box;
  padding: 16px;
  background: rgb(27 42 32 / 14%);
}

.assistant-overlay--reader {
  justify-content: flex-end;
  background: transparent;
  pointer-events: none;
}
.assistant-overlay--reader .assistant-panel {
  pointer-events: auto;
}
.assistant-overlay--reader:not(.assistant-overlay--maximized) .assistant-panel {
  width: min(572px, 100%);
  height: min(596px, 100%);
}
@media (max-width: 900px) {
  .assistant-overlay--reader:not(.assistant-overlay--maximized) {
    align-items: flex-end;
  }
  .assistant-overlay--reader:not(.assistant-overlay--maximized) .assistant-panel {
    height: min(596px, 68%, calc(100% - 48px));
    min-height: min(260px, calc(100% - 48px));
  }
}

.assistant-overlay-enter-active,
.assistant-overlay-leave-active {
  transition: opacity var(--duration) ease;
}

.assistant-overlay-enter-from,
.assistant-overlay-leave-to {
  opacity: 0;
}
.assistant-overlay-enter-active .assistant-panel,
.assistant-overlay-leave-active .assistant-panel {
  transition: transform var(--duration) var(--ease-out);
}
.assistant-overlay-enter-from .assistant-panel,
.assistant-overlay-leave-to .assistant-panel {
  transform: translateY(8px);
}

.assistant-mobile-scrim {
  display: none;
}

.assistant-panel {
  position: relative;
  display: grid;
  grid-template-columns: clamp(192px, 24%, 280px) minmax(0, 1fr);
  width: min(1040px, 100%);
  height: min(760px, 100%);
  min-width: min(560px, 100%);
  min-height: min(440px, 100%);
  max-width: 100%;
  max-height: 100%;
  border: 1px solid var(--line);
  border-radius: 20px;
  background: var(--panel);
  box-shadow: var(--shadow-xl);
  outline: none;
  overflow: hidden;
}
.assistant-panel--sidebar-collapsed {
  grid-template-columns: minmax(0, 1fr);
}
.assistant-overlay.assistant-overlay--maximized {
  padding: 0;
}
.assistant-overlay.assistant-overlay--workspace {
  background: var(--panel);
}
.assistant-panel.assistant-panel--maximized {
  width: 100%;
  height: 100%;
  border-radius: 0;
}
.assistant-overlay--workspace .assistant-panel {
  border: 0;
  box-shadow: none;
}
.assistant-panel--dragging {
  transition: none !important;
  user-select: none;
}
.assistant-resize-handle {
  position: absolute;
  z-index: 6;
  touch-action: none;
}
.assistant-resize-handle--n {
  top: 0;
  right: 12px;
  left: 12px;
  height: 6px;
  cursor: ns-resize;
}
.assistant-resize-handle--s {
  right: 12px;
  bottom: 0;
  left: 12px;
  height: 6px;
  cursor: ns-resize;
}
.assistant-resize-handle--e {
  top: 12px;
  right: 0;
  bottom: 12px;
  width: 6px;
  cursor: ew-resize;
}
.assistant-resize-handle--w {
  top: 12px;
  bottom: 12px;
  left: 0;
  width: 6px;
  cursor: ew-resize;
}
.assistant-resize-handle--nw {
  top: 0;
  left: 0;
  width: 14px;
  height: 14px;
  cursor: nwse-resize;
}
.assistant-resize-handle--ne {
  top: 0;
  right: 0;
  width: 14px;
  height: 14px;
  cursor: nesw-resize;
}
.assistant-resize-handle--sw {
  bottom: 0;
  left: 0;
  width: 14px;
  height: 14px;
  cursor: nesw-resize;
}
.assistant-resize-handle--se {
  right: 0;
  bottom: 0;
  width: 16px;
  height: 16px;
  cursor: nwse-resize;
}
.assistant-resize-handle--se::after {
  content: '';
  position: absolute;
  right: 5px;
  bottom: 5px;
  width: 7px;
  height: 7px;
  border-right: 2px solid color-mix(in srgb, var(--muted) 55%, transparent);
  border-bottom: 2px solid color-mix(in srgb, var(--muted) 55%, transparent);
  border-bottom-right-radius: 2px;
  pointer-events: none;
}

/* 子组件里的按钮也统一使用品牌色焦点环。 */
.assistant-panel :deep(button:focus-visible),
.assistant-panel :deep(summary:focus-visible),
.assistant-fab:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 3px;
}

.assistant-main {
  position: relative;
  display: flex;
  flex-direction: column;
  box-sizing: border-box;
  min-width: 0;
  min-height: 0;
  height: 100%;
  padding: 12px 24px 18px;
  background: var(--panel);
  overflow: hidden;
}

.assistant-drop-mask {
  position: absolute;
  inset: 12px;
  z-index: 45;
  display: grid;
  place-items: center;
  border: 2px dashed color-mix(in srgb, #1a73e8 65%, var(--line));
  border-radius: 22px;
  background: color-mix(in srgb, #eef5ff 86%, transparent);
  backdrop-filter: blur(6px);
  pointer-events: none;
}

.assistant-drop-mask__card {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  padding: 20px 28px;
  border-radius: 18px;
  background: var(--panel);
  color: #1a73e8;
  box-shadow: 0 12px 32px -12px rgb(26 115 232 / 24%);
  text-align: center;
}

.assistant-drop-mask__card strong {
  color: var(--text);
  font-size: 15px;
  font-weight: 600;
}

.assistant-drop-mask__card span {
  color: var(--muted);
  font-size: 12.5px;
}

:global(html[data-theme='dark'] .assistant-drop-mask) {
  background: rgb(17 24 39 / 78%);
  border-color: rgb(138 180 248 / 65%);
}

:global(html[data-theme='dark'] .assistant-drop-mask__card) {
  color: #8ab4f8;
}

.fade-drop-enter-active,
.fade-drop-leave-active {
  transition: opacity 0.14s ease;
}

.fade-drop-enter-from,
.fade-drop-leave-to {
  opacity: 0;
}

.assistant-draft-notice {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
  gap: 4px;
  color: var(--text-secondary);
  font-size: 13px;
  padding: 2px 12px;
  background: var(--bg-secondary);
}

.assistant-mock-notice {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 4px 10px;
  width: min(780px, 100%);
  margin: 0 auto 10px;
  padding: 8px 14px;
  border: 1px solid var(--accent-soft);
  border-radius: 12px;
  background: var(--accent-soft);
  color: var(--text);
  line-height: 1.5;
  flex-shrink: 0;
}

.assistant-mock-notice strong {
  color: var(--accent);
  font-size: 12.5px;
  font-weight: 600;
}

.assistant-mock-notice span {
  font-size: 12px;
}

@media (max-width: 900px) {
  .assistant-overlay {
    padding: max(8px, env(safe-area-inset-top)) 8px max(8px, env(safe-area-inset-bottom));
  }

  .assistant-panel {
    grid-template-columns: 1fr;
    width: 100%;
    height: min(740px, 100%);
    max-height: 100%;
    border-radius: 20px;
  }

  .assistant-mobile-scrim {
    position: absolute;
    inset: 0;
    z-index: 2;
    display: block;
    background: rgb(27 42 32 / 30%);
  }

  .assistant-main {
    padding: 0 16px 12px;
  }
  .assistant-panel :deep(.assistant-sidebar) {
    width: min(88%, 320px);
    padding: 18px 16px;
  }
}

@media (max-width: 760px) {
  .assistant-overlay,
  .assistant-overlay--workspace,
  .assistant-overlay--maximized {
    padding: 0;
    background: var(--panel);
  }

  .assistant-panel,
  .assistant-panel--maximized {
    width: 100%;
    height: 100%;
    max-height: 100%;
    border: 0;
    border-radius: 0;
    background: linear-gradient(180deg, #ffffff 0%, #ffffff 46%, #f0f7ff 76%, #dcebff 100%);
    box-shadow: none;
  }

  .assistant-main {
    background: transparent;
    padding: env(safe-area-inset-top, 0px) 16px max(12px, env(safe-area-inset-bottom));
  }

  .assistant-overlay--workspace .assistant-main {
    padding-bottom: 16px;
  }
  .assistant-fab {
    right: 16px;
    bottom: 18px;
    padding: 10px;
    border: 1px solid color-mix(in srgb, var(--brand) 38%, var(--line-strong));
    border-radius: 50%;
    background: var(--panel);
    color: var(--brand);
  }
  .assistant-fab__icon {
    background: transparent;
    color: inherit;
  }

  .assistant-fab__label {
    display: none;
  }

  .assistant-mock-notice {
    width: 100%;
    margin: 0 0 10px;
    padding: 8px 10px;
    border: 0;
    border-radius: 12px;
    font-size: 13px;
  }
}
@media (max-width: 760px) {
  :global(html[data-theme='dark'] .assistant-panel),
  :global(html[data-theme='dark'] .assistant-panel--maximized) {
    background: linear-gradient(180deg, #111317 0%, #111317 48%, #131c2e 80%, #172642 100%) !important;
  }
}

@media (max-width: 360px) {
  .assistant-main {
    padding-inline: 12px;
  }
}

.assistant-overlay--short .assistant-mock-notice,
.assistant-overlay--short :deep(.assistant-home__hero),
.assistant-overlay--short :deep(.assistant-conversation__hero) {
  display: none;
}
.assistant-overlay--short :deep(.assistant-home) {
  gap: 8px;
  padding-top: 0;
}
.assistant-overlay--short :deep(.assistant-composer) {
  padding: 8px 12px;
}
.assistant-overlay--short :deep(.assistant-textarea) {
  min-height: 44px;
  max-height: 70px;
}
.assistant-overlay--short :deep(.assistant-composer__topline) {
  display: none;
}
.assistant-overlay--short :deep(.assistant-topbar) {
  min-height: 44px;
  margin-bottom: 4px;
  padding-block: 0;
}

@media (prefers-reduced-motion: reduce) {
  .assistant-overlay-enter-active,
  .assistant-overlay-leave-active,
  .assistant-overlay-enter-active .assistant-panel,
  .assistant-overlay-leave-active .assistant-panel,
  .assistant-panel :deep(button) {
    transition: none;
  }
}
</style>
