<template>
  <section class="assistant-conversation">
    <div class="visually-hidden" aria-live="polite">{{ liveAnnouncement }}</div>

    <AssistantThread
      ref="threadRef"
      :messages="session.messages"
      :session-id="session.id"
      :streaming-message-id="streamingMessageId"
      :related-tool-calls="relatedToolCalls"
      :memory-map="memoryMap"
      :quick-prompts="quickPrompts"
      :busy="sending"
      :action="action"
      :action-loading="actionLoading"
      :action-error="actionError"
      :action-busy="actionBusy"
      @pick-prompt="emit('pick-prompt', $event)"
      @open-practice="emit('openPractice')"
      @decide-action="emit('decideAction', $event)"
      @refresh-action="emit('refreshAction')"
    />

    <AssistantComposer
      :model-value="draft"
      variant="dock"
      :sending="sending"
      :disabled="Boolean(actionBusy)"
      :deep-thinking="deepThinking"
      :context-label="contextLabel"
      @update:model-value="emit('update:draft', $event)"
      @update:deep-thinking="emit('update:deepThinking', $event)"
      @send="emit('send')"
      @stop="emit('stop')"
    />
  </section>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import type {
  AssistantAction,
  AssistantActionDecision,
  AssistantRelevantMemory,
  AssistantSessionDetail,
  AssistantToolCall
} from '@/api/modules/assistant'
import AssistantComposer from '@/components/assistant/AssistantComposer.vue'
import AssistantThread from '@/components/assistant/AssistantThread.vue'
import { formatContextLabel } from '@/utils/assistantFormat'

const props = defineProps<{
  session: AssistantSessionDetail
  draft: string
  deepThinking: boolean
  sending: boolean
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
}>()

const emit = defineEmits<{
  (event: 'update:draft', value: string): void
  (event: 'update:deepThinking', value: boolean): void
  (event: 'send'): void
  (event: 'stop'): void
  (event: 'delete'): void
  (event: 'pick-prompt', prompt: string): void
  (event: 'openPractice'): void
  (event: 'decideAction', decision: AssistantActionDecision): void
  (event: 'refreshAction'): void
}>()

const threadRef = ref<InstanceType<typeof AssistantThread> | null>(null)

const contextLabel = computed(() =>
  formatContextLabel(props.session.currentContextType, props.session.currentContextId, props.session)
)

defineExpose({
  scrollToBottom: (force?: boolean) => threadRef.value?.scrollToBottom(force)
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
</style>
