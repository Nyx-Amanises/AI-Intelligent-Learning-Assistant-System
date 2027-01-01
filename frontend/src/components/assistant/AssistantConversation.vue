<template>
  <section class="assistant-conversation">
    <div class="visually-hidden" aria-live="polite">{{ liveAnnouncement }}</div>

    <AssistantThread
      ref="threadRef"
      :messages="session.messages"
      :has-more-messages="session.hasMoreMessages"
      :loading-history="loadingHistory"
      :history-error="historyError"
      @load-earlier="emit('loadEarlier')"
      :session-id="session.id"
      :streaming-message-id="streamingMessageId"
      :related-tool-calls="relatedToolCalls"
      :memory-map="memoryMap"
      :quick-prompts="quickPrompts"
      :busy="sending || Boolean(disabled)"
      :action="action"
      :action-loading="actionLoading"
      :action-error="actionError"
      :action-busy="actionBusy"
      :restore-anchor="restoreAnchor"
      @pick-prompt="emit('pick-prompt', $event)"
      @open-practice="emit('openPractice', $event)"
      @submit-clarification="emit('submitClarification', $event)"
      @feedback="(messageId, value) => emit('feedback', messageId, value)"
      @regenerate="emit('regenerate', $event)"
      @decide-action="emit('decideAction', $event)"
      @refresh-action="emit('refreshAction')"
      @anchor-restored="emit('anchorRestored')"
    />

    <div class="assistant-conversation__dock">
      <AssistantComposer
        :model-value="draft"
        variant="dock"
        :sending="sending"
        :disabled="disabled || Boolean(actionBusy)"
        :deep-thinking="deepThinking"
        :thinking-effort="thinkingEffort"
        :web-search="webSearch"
        :attachments="attachments"
        :has-pending-attachments="hasPendingAttachments"
        @update:model-value="emit('update:draft', $event)"
        @update:deep-thinking="emit('update:deepThinking', $event)"
        @update:thinking-effort="emit('update:thinkingEffort', $event)"
        @update:web-search="emit('update:webSearch', $event)"
        @add-files="emit('add-files', $event)"
        @remove-attachment="emit('remove-attachment', $event)"
        @retry-attachment="emit('retry-attachment', $event)"
        @send="emit('send')"
        @steer="emit('steer')"
        @stop="emit('stop')"
      />
      <p class="assistant-conversation__disclaimer">星阅 AI 可能会出错，请核查重要信息。</p>
    </div>
  </section>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import type {
  AssistantAction,
  AssistantActionDecision,
  AssistantMessage,
  AssistantRelevantMemory,
  AssistantSessionDetail,
  AssistantToolCall
} from '@/api/modules/assistant'
import AssistantComposer from '@/components/assistant/AssistantComposer.vue'
import AssistantThread, { type AssistantThreadAnchor } from '@/components/assistant/AssistantThread.vue'

import type { AssistantAttachment } from '@/composables/useAssistantAttachments'
import type { ThinkingEffort } from '@/composables/useAssistantLauncherPrefs'

defineProps<{
  session: AssistantSessionDetail
  loadingHistory?: boolean
  historyError?: string
  draft: string
  deepThinking: boolean
  thinkingEffort: ThinkingEffort
  webSearch: boolean
  attachments?: AssistantAttachment[]
  hasPendingAttachments?: boolean
  sending: boolean
  disabled?: boolean
  streamingMessageId: number | null
  relatedToolCalls: Map<number, AssistantToolCall[]>
  memoryMap: Record<number, AssistantRelevantMemory[]>
  quickPrompts: string[]
  /** 供读屏软件播报的整轮结果。 */
  liveAnnouncement: string
  action: AssistantAction | null
  actionLoading: boolean
  actionError: string
  actionBusy: AssistantActionDecision | null
  restoreAnchor?: AssistantThreadAnchor | null
}>()

const emit = defineEmits<{
  (event: 'loadEarlier'): void
  (event: 'update:draft', value: string): void
  (event: 'update:deepThinking', value: boolean): void
  (event: 'update:thinkingEffort', value: ThinkingEffort): void
  (event: 'update:webSearch', value: boolean): void
  (event: 'add-files', files: FileList | File[]): void
  (event: 'remove-attachment', id: string): void
  (event: 'retry-attachment', id: string): void
  (event: 'send'): void
  (event: 'steer'): void
  (event: 'stop'): void
  (event: 'delete'): void
  (event: 'pick-prompt', prompt: string): void
  (event: 'openPractice', messageId?: number): void
  (event: 'submitClarification', answerText: string): void
  (event: 'feedback', messageId: number, value: 'UP' | 'DOWN' | null): void
  (event: 'regenerate', parent: AssistantMessage): void
  (event: 'decideAction', decision: AssistantActionDecision): void
  (event: 'refreshAction'): void
  (event: 'anchorRestored'): void
}>()

const threadRef = ref<InstanceType<typeof AssistantThread> | null>(null)

defineExpose({
  scrollToBottom: (force?: boolean) => threadRef.value?.scrollToBottom(force),
  getScrollTop: () => threadRef.value?.getScrollTop() ?? 0
})
</script>

<style scoped>
.assistant-conversation {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
  overflow: hidden;
}

.assistant-conversation__dock {
  position: relative;
  flex: 0 0 auto;
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 6px 0 2px;
  z-index: 2;
}

.assistant-conversation__dock::before {
  content: '';
  position: absolute;
  right: 0;
  bottom: 100%;
  left: 0;
  height: 36px;
  background: linear-gradient(to top, var(--panel) 18%, transparent);
  pointer-events: none;
}

.assistant-conversation__disclaimer {
  margin: 10px 0 0;
  color: var(--muted);
  font-size: 11.5px;
  line-height: 1.4;
  text-align: center;
  user-select: none;
}

@media (max-width: 760px) {
  .assistant-conversation__dock {
    padding: 4px 0 0;
  }

  .assistant-conversation__dock::before {
    display: none;
  }

  .assistant-conversation__disclaimer {
    display: none;
  }
}
</style>
