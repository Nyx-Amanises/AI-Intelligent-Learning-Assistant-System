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
            <AssistantResizeHandles v-if="!isCompactLayout && !panelMaximized" @resize="startPanelResize" />
            <div v-if="mobileSidebarOpen" class="assistant-mobile-scrim" @click="closeMobileSidebar" />
            <AssistantSessionSidebar
              ref="sidebarComponentRef"
              :sessions="sessionPage.records"
              :total="sessionPage.total"
              :has-more="hasMoreSessions"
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
              @load-more="loadMoreSessions"
              @select="selectSession"
              @command="handleSessionCommand"
              @toggle-selection-mode="setSelectionMode"
              @update-selection="updateSelection"
              @batch-delete="requestDeletion(selectedSessionIds)"
              @toggle-collapse="desktopSidebarCollapsed = true"
              @close-mobile="closeMobileSidebar"
            />

            <AssistantDropZone :inert="isCompactLayout && mobileSidebarOpen" @add-files="addAttachmentFiles">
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
                <el-button
                  text
                  type="primary"
                  :disabled="sendingMessage || hasPendingAttachments"
                  @click="swapSavedDraft"
                >
                  {{ draftMessage || attachments.length ? '交换草稿' : '恢复草稿' }}
                </el-button>
                <el-button text @click="discardSavedDraft">丢弃一条</el-button>
              </div>
              <div v-if="sessionDetail?.currentContextType === 'MATERIALS'" class="assistant-draft-notice">
                <span>正在对 {{ sessionDetail.currentMaterialIds?.length }} 份附件提问。上传新附件可替换本组。</span>
                <el-button
                  text
                  type="primary"
                  :disabled="sendingMessage || sessionSwitching"
                  @click="createSession(false)"
                  >新建普通对话</el-button
                >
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
                @retry-attachment="retryAttachment"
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
                @retry-attachment="retryAttachment"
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
            </AssistantDropZone>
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
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import AssistantFocusTrap from 'element-plus/es/components/focus-trap/index.mjs'
import { getAiConfigApi } from '@/api/modules/ai'
import { type AssistantMessage, updateAssistantMessageFeedbackApi } from '@/api/modules/assistant'
import { getErrorMessage } from '@/utils/errorMessage'
import { appendAssistantPrompt, assistantQuickPrompts } from '@/utils/assistantPrompts'
import { useUserStore } from '@/stores/user'
import AssistantMark from '@/components/assistant/AssistantMark.vue'
import AssistantSessionSidebar from '@/components/assistant/AssistantSessionSidebar.vue'
import AssistantTopbar from '@/components/assistant/AssistantTopbar.vue'
import AssistantHome from '@/components/assistant/AssistantHome.vue'
import AssistantConversation from '@/components/assistant/AssistantConversation.vue'
import type { AssistantThreadAnchor } from '@/components/assistant/AssistantThread.vue'
import AssistantDeleteDialog from '@/components/assistant/AssistantDeleteDialog.vue'
import AssistantResizeHandles from '@/components/assistant/AssistantResizeHandles.vue'
import AssistantDropZone from '@/components/assistant/AssistantDropZone.vue'
import { ASSISTANT_NAME } from '@/config/brand'
import { useAssistantPageBinding } from '@/composables/useAssistantPageBinding'
import { activeReaderContext, patchActiveReaderMaterialId } from '@/composables/useReaderAssistantContext'
import { useAssistantReturn } from '@/composables/useAssistantReturn'
import { useAssistantSessions } from '@/composables/useAssistantSessions'
import { useAssistantStream } from '@/composables/useAssistantStream'
import { useAssistantActions } from '@/composables/useAssistantActions'
import { useAssistantPanel } from '@/composables/useAssistantPanel'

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
const savedReturnAnchor = ref<AssistantThreadAnchor | null>(null)
const greetingName = computed(() => userStore.profile?.nickname || userStore.profile?.username || '同学')

const { currentBinding } = useAssistantPageBinding()

onBeforeUnmount(() => cancelReaderSession())

const {
  readerHost,
  desktopSidebarCollapsed,
  panelMaximized,
  workspaceDocked,
  panelDragging,
  panelResizing,
  viewport,
  overlayStyle,
  overlayZIndex,
  panelStyle,
  isCompactLayout,
  mobileSidebarOpen,
  openPanel,
  closePanel,
  openMobileSidebar,
  closeMobileSidebar,
  handlePanelKeydown,
  trapPanelFocus,
  startPanelDrag,
  startPanelResize,
  togglePanelMaximize,
  openWithMode,
  openFloatingPanel
} = useAssistantPanel({
  visible,
  panelRef,
  sidebarRef,
  launcherRef: focusLauncherRef,
  mobileMenuRef,
  onEscape: (event) => handleAssistantEscape(event),
  onOpen: () => {
    // 布局持续挂载，收起后保留会话、未发送草稿以及正在生成的回复。
    void loadAiConfigNotice()
    if (!sessionPageLoading.value) void loadSessionPage(false)
  }
})

const {
  sessionPage,
  sessionPageLoading,
  hasMoreSessions,
  loadMoreSessions,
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
  retryAttachment,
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
  loadSessionPage,
  loadSessionDetail,
  createSession,
  shouldBindCurrentPage: () => currentBinding.value.bindable,
  resolveMessageContext: () => {
    if (!readerHost.value || !currentBinding.value.bindable || sessionDetail.value?.currentContextType === 'MATERIALS')
      return null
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
  if (
    materialId &&
    sessionDetail.value?.currentContextType === 'MATERIAL' &&
    sessionDetail.value.currentMaterialId === materialId
  )
    return
  if (sending || removing) {
    waitingForReader.value = true
    return
  }
  if (book === previousBook && sessionSwitching.value) return
  const query =
    reader.source === 'resource' && reader.resourceId
      ? { resourceId: reader.resourceId }
      : materialId
        ? { materialId }
        : null
  if (!query) return
  readerResume = resumeReaderSession(query).then((detail) => {
    if (detail && book === readerBook.value && 'resourceId' in query) {
      patchActiveReaderMaterialId(query.resourceId, detail.currentMaterialId, false)
    }
  })
})

watch(
  () => userStore.token,
  () => {
    waitingForReader.value = false
    readerResume = null
    resetStreamState()
    resetAccountSessions()
  },
  { flush: 'sync' }
)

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

const quickPrompts = computed(() =>
  assistantQuickPrompts(sessionDetail.value, currentBinding.value.payload.contextType)
)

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
  const combined = appendAssistantPrompt(draftMessage.value, prompt)
  if (combined === null) {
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

const openPracticeAnalysis = async (practiceSessionId: number) => {
  if (openingPractice.value) return
  if (sendingMessage.value) {
    ElMessage.info('助手正在回复，请先停止生成，再分析这次练习。')
    openFloatingPanel()
    return
  }
  if (currentBinding.value.payload.practiceSessionId !== practiceSessionId) {
    ElMessage.warning('练习记录正在切换，请打开记录后重试。')
    return
  }
  openingPractice.value = true
  try {
    openFloatingPanel()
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
  openFloatingPanel()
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
