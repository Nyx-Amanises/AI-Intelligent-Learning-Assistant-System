<template>
  <div class="assistant-thread-wrap">
    <div
      ref="threadRef"
      class="assistant-thread"
      role="log"
      aria-label="对话消息"
      :aria-busy="busy"
      @scroll.passive="handleScroll"
    >
      <div v-if="hasMoreMessages" class="assistant-thread__history">
        <span v-if="historyError" role="alert">{{ historyError }}</span>
        <button type="button" :disabled="loadingHistory" @click="emit('loadEarlier')">
          {{ loadingHistory ? '正在加载…' : historyError ? '重试' : '加载更早的消息' }}
        </button>
      </div>
      <div v-if="!messages.length" class="assistant-thread__empty">
        <strong>还没有对话内容</strong>
        <p>输入问题，或选择下面的示例问题。</p>
        <div class="assistant-suggestion-row">
          <button
            v-for="prompt in quickPrompts"
            :key="prompt"
            type="button"
            class="assistant-suggestion-chip"
            @click="emit('pick-prompt', prompt)"
          >
            {{ prompt }}
          </button>
        </div>
      </div>

      <div
        v-for="(message, index) in messages"
        :key="message.id"
        :data-message-id="message.id"
        class="assistant-thread__turn-wrap"
        :class="{ 'is-restored-anchor': highlightedMessageId === message.id }"
      >
        <AssistantMessageTurn
          :message="message"
          :streaming="streamingMessageId === message.id"
          :tool-calls="relatedToolCalls.get(message.id) || EMPTY_TOOL_CALLS"
          :memories="memoryMap[message.id] || EMPTY_MEMORIES"
          :clarification-answered="index < messageLinks.lastUser"
          :busy="busy"
          :can-regenerate="messageLinks.parents.has(index)"
          @open-practice="emit('openPractice', message.id)"
          @submit-clarification="emit('submitClarification', $event)"
          @feedback="emit('feedback', message.id, $event)"
          @regenerate="handleRegenerate(index)"
        />
      </div>
      <AssistantActionCard
        v-if="action"
        :action="action"
        :busy="actionBusy"
        :loading="actionLoading"
        :sending="busy"
        :error="actionError"
        @decide="emit('decideAction', $event)"
        @navigate="emit('openPractice')"
        @refresh="emit('refreshAction')"
      />
      <div v-else-if="actionError" class="assistant-thread__action-error" role="alert">
        <p>{{ actionError }}</p>
        <button type="button" :disabled="actionLoading" @click="emit('refreshAction')">重新加载确认状态</button>
      </div>
    </div>

    <button
      v-if="!stickToBottom"
      type="button"
      class="assistant-thread__jump"
      :class="{ 'assistant-thread__jump--unread': hasUnreadBelow }"
      :aria-label="hasUnreadBelow ? '跳到最新回复（有新内容）' : '回到最新消息'"
      :title="hasUnreadBelow ? '有新内容，点击查看' : '回到最新'"
      @click="jumpToLatest"
    >
      <svg
        width="17"
        height="17"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        stroke-width="2.1"
        stroke-linecap="round"
        stroke-linejoin="round"
        aria-hidden="true"
      >
        <path d="M12 5v14" />
        <path d="m19 12-7 7-7-7" />
      </svg>
      <span v-if="hasUnreadBelow" class="assistant-thread__jump-dot" aria-hidden="true" />
    </button>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import type {
  AssistantAction,
  AssistantActionDecision,
  AssistantMessage,
  AssistantRelevantMemory,
  AssistantToolCall
} from '@/api/modules/assistant'
import AssistantMessageTurn from '@/components/assistant/AssistantMessageTurn.vue'
import AssistantActionCard from '@/components/assistant/AssistantActionCard.vue'

export interface AssistantThreadAnchor {
  sessionId: number
  scrollTop: number
  messageId?: number
  token?: number
}

const props = defineProps<{
  messages: AssistantMessage[]
  hasMoreMessages?: boolean
  loadingHistory?: boolean
  historyError?: string
  /** 当前会话 id；切换会话时重置滚动状态并回到底部。 */
  sessionId: number
  /** 正在流式生成的助手消息 id。 */
  streamingMessageId: number | null
  /** 助手消息 id -> 本轮工具调用，由上层一次性算好。 */
  relatedToolCalls: Map<number, AssistantToolCall[]>
  memoryMap: Record<number, AssistantRelevantMemory[]>
  quickPrompts: string[]
  busy: boolean
  action: AssistantAction | null
  actionLoading: boolean
  actionError: string
  actionBusy: AssistantActionDecision | null
  /** 从卡片跳转到其他页面后再次返回时恢复到的滚动/卡片锚点。 */
  restoreAnchor?: AssistantThreadAnchor | null
}>()

const emit = defineEmits<{
  (event: 'loadEarlier'): void
  (event: 'pick-prompt', prompt: string): void
  (event: 'openPractice', messageId?: number): void
  (event: 'submitClarification', answerText: string): void
  (event: 'feedback', messageId: number, value: 'UP' | 'DOWN' | null): void
  (event: 'regenerate', parent: AssistantMessage): void
  (event: 'decideAction', decision: AssistantActionDecision): void
  (event: 'refreshAction'): void
  (event: 'anchorRestored'): void
}>()

// 一次遍历建立跨页父消息和澄清状态，避免每条回复重复扫描整段历史。
const messageLinks = computed(() => {
  const users = new Map<number, AssistantMessage>()
  const parents = new Map<number, AssistantMessage>()
  let lastUser = -1
  let previous: AssistantMessage | undefined
  props.messages.forEach((message, index) => {
    if (message.role?.toUpperCase() === 'USER') {
      lastUser = index
      if (message.contentText?.trim()) {
        previous = message
        users.set(message.id, message)
      }
    } else if (message.messageType !== 'ACTION_RESULT') {
      // 已有明确父消息编号时，缺页不能回退到邻近的另一轮问题。
      const parent = message.replyToMessageId ? users.get(message.replyToMessageId) : previous
      if (parent) parents.set(index, parent)
    }
  })
  return { parents, lastUser }
})

const handleRegenerate = (index: number) => {
  const parent = messageLinks.value.parents.get(index)
  if (parent) emit('regenerate', parent)
}

const EMPTY_TOOL_CALLS: AssistantToolCall[] = []
const EMPTY_MEMORIES: AssistantRelevantMemory[] = []
const THREAD_BOTTOM_THRESHOLD = 48

const threadRef = ref<HTMLElement | null>(null)
/** 用户是否停留在消息列表底部；只有在底部时新内容才会自动滚动。 */
const stickToBottom = ref(true)
/** 用户上翻期间是否有新内容到达。 */
const hasUnreadBelow = ref(false)
/** 返回到之前点击的卡片所在消息时短暂高亮，帮助视线立刻定位。 */
const highlightedMessageId = ref<number | null>(null)
let scrollFrame: number | undefined
let highlightTimer: number | undefined
let restoreTimers: number[] = []

const cancelPendingRestoreTimers = () => {
  for (const id of restoreTimers) {
    window.clearTimeout(id)
  }
  restoreTimers = []
}

const isNearBottom = (element: HTMLElement) =>
  element.scrollHeight - element.scrollTop - element.clientHeight <= THREAD_BOTTOM_THRESHOLD

const handleScroll = () => {
  const element = threadRef.value
  if (!element) {
    return
  }
  const nearBottom = isNearBottom(element)
  if (element.scrollTop <= 48 && !nearBottom && props.hasMoreMessages && !props.loadingHistory && !props.historyError) {
    emit('loadEarlier')
  }
  stickToBottom.value = nearBottom
  if (nearBottom) {
    hasUnreadBelow.value = false
  }
}

/**
 * 滚动到底部（rAF 节流）。默认只在用户本来就停留在底部时才滚动，避免用户上翻阅读时被强行拉回；
 * `force` 用于用户主动发送消息、切换会话等场景。
 */
const scrollToBottom = (force = false) => {
  if (!threadRef.value) {
    return
  }
  if (force) {
    stickToBottom.value = true
  } else if (!stickToBottom.value) {
    hasUnreadBelow.value = true
    return
  }
  if (scrollFrame !== undefined) {
    return
  }
  scrollFrame = window.requestAnimationFrame(() => {
    scrollFrame = undefined
    const target = threadRef.value
    if (!target || !stickToBottom.value) {
      return
    }
    target.scrollTop = target.scrollHeight
    stickToBottom.value = true
    hasUnreadBelow.value = false
  })
}

const jumpToLatest = () => {
  scrollToBottom(true)
}

watch(
  () => [props.messages.length, props.messages[0]?.id] as const,
  async ([length, first], [oldLength, oldFirst]) => {
    const element = threadRef.value
    if (element && length > oldLength && first && oldFirst && first > 0 && first < oldFirst) {
      // 记录旧首条消息在屏幕上的位置，插入前一页时保持用户正在看的段落不动。
      const anchor = element.querySelector<HTMLElement>(`[data-message-id="${oldFirst}"]`)
      const top = anchor?.getBoundingClientRect().top
      if (scrollFrame !== undefined) window.cancelAnimationFrame(scrollFrame)
      scrollFrame = undefined
      stickToBottom.value = false
      await nextTick()
      if (anchor && top !== undefined && element.contains(anchor)) {
        element.scrollTop += anchor.getBoundingClientRect().top - top
        stickToBottom.value = isNearBottom(element)
      }
      return
    }
    if (length === oldLength) return
    await nextTick()
    scrollToBottom()
  }
)

watch(
  () => [props.action?.actionId, props.action?.status, props.actionError],
  async () => {
    await nextTick()
    scrollToBottom()
  }
)

const getScrollTop = () => threadRef.value?.scrollTop ?? 0

const applyRestoreAnchor = (anchor: AssistantThreadAnchor) => {
  cancelPendingRestoreTimers()
  let cancelledByUser = false
  const element = threadRef.value
  const markUserInteracted = () => {
    cancelledByUser = true
    cancelPendingRestoreTimers()
  }
  if (element) {
    element.addEventListener('wheel', markUserInteracted, { once: true, passive: true })
    element.addEventListener('touchstart', markUserInteracted, { once: true, passive: true })
    element.addEventListener('pointerdown', markUserInteracted, { once: true, passive: true })
  }
  const applyScroll = () => {
    if (cancelledByUser) return
    const target = threadRef.value
    if (!target) return
    const maxScroll = Math.max(0, target.scrollHeight - target.clientHeight)
    let nextTop = Number.isFinite(anchor.scrollTop) && anchor.scrollTop > 0 ? anchor.scrollTop : -1
    if (anchor.messageId) {
      const targetNode = target.querySelector<HTMLElement>(`[data-message-id="${anchor.messageId}"]`)
      if (targetNode) {
        const nodeOffset = Math.max(
          0,
          targetNode.offsetTop - Math.max(16, (target.clientHeight - targetNode.offsetHeight) / 3)
        )
        // 如果之前用户恰好停在顶部（scrollTop=0）但卡片位于消息中下部，优先对齐消息位置；
        // 否则精准恢复用户离开前的滚动像素位置。
        if (nextTop < 0) nextTop = nodeOffset
      }
    }
    target.scrollTop = Math.min(maxScroll, Math.max(0, nextTop >= 0 ? nextTop : 0))
    stickToBottom.value = isNearBottom(target)
    hasUnreadBelow.value = false
  }
  applyScroll()
  if (anchor.messageId) {
    highlightedMessageId.value = anchor.messageId
    window.clearTimeout(highlightTimer)
    highlightTimer = window.setTimeout(() => {
      highlightedMessageId.value = null
    }, 1800)
  }
  // 在首帧、过渡动画中段与卡片图片布局稳定后各校准一次，确保精确停在原位置。
  window.requestAnimationFrame(() => {
    applyScroll()
    window.requestAnimationFrame(() => applyScroll())
  })
  restoreTimers.push(
    window.setTimeout(() => applyScroll(), 120),
    window.setTimeout(() => {
      applyScroll()
      if (element) {
        element.removeEventListener('wheel', markUserInteracted)
        element.removeEventListener('touchstart', markUserInteracted)
        element.removeEventListener('pointerdown', markUserInteracted)
      }
      emit('anchorRestored')
    }, 260)
  )
  return true
}

watch(
  () => [props.sessionId, props.restoreAnchor?.token ?? props.restoreAnchor?.scrollTop ?? null] as const,
  async ([sessionId], prev) => {
    const sessionChanged = !prev || prev[0] !== sessionId
    if (sessionChanged) {
      hasUnreadBelow.value = false
    }
    await nextTick()
    if (props.restoreAnchor && props.restoreAnchor.sessionId === sessionId) {
      applyRestoreAnchor(props.restoreAnchor)
      return
    }
    if (sessionChanged) {
      stickToBottom.value = true
      scrollToBottom(true)
    }
  },
  { immediate: true }
)

onBeforeUnmount(() => {
  if (scrollFrame !== undefined) {
    window.cancelAnimationFrame(scrollFrame)
  }
  cancelPendingRestoreTimers()
  window.clearTimeout(highlightTimer)
})

defineExpose({ scrollToBottom, jumpToLatest, getScrollTop })
</script>

<style scoped>
.assistant-thread-wrap {
  position: relative;
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
}

.assistant-thread {
  flex: 1;
  min-height: 0;
  margin-top: 10px;
  padding: 4px 0 40px;
  overflow-x: hidden;
  overflow-y: auto;
  overscroll-behavior: contain;
  overflow-anchor: none;
  scrollbar-gutter: stable;
}

.assistant-thread__history {
  display: flex;
  justify-content: center;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  color: var(--muted);
  font-size: 13px;
}

.assistant-thread__history button {
  padding: 8px 14px;
  color: var(--el-color-primary);
  border: 0;
  background: transparent;
  cursor: pointer;
}

.assistant-thread::-webkit-scrollbar {
  width: 8px;
}

.assistant-thread::-webkit-scrollbar-track {
  background: transparent;
}

.assistant-thread::-webkit-scrollbar-thumb {
  border-radius: 999px;
  background: var(--line);
}

.assistant-thread::-webkit-scrollbar-thumb:hover {
  background: var(--muted);
}

.assistant-thread__turn-wrap {
  border-radius: 16px;
  transition:
    box-shadow 0.25s ease,
    background-color 0.25s ease;
}

.assistant-thread__turn-wrap.is-restored-anchor {
  background: color-mix(in srgb, #4d6bfe 7%, transparent);
  box-shadow: 0 0 0 2px color-mix(in srgb, #4d6bfe 28%, transparent);
}

.assistant-thread__empty {
  width: min(920px, 100%);
  margin: 0 auto;
  padding: 12px 0 18px;
}
.assistant-thread__action-error {
  width: min(920px, 100%);
  margin: 12px auto;
  color: var(--red);
  font-size: 12px;
}
.assistant-thread__action-error button {
  min-height: 44px;
  border: 0;
  padding: 0;
  background: transparent;
  color: var(--brand);
  cursor: pointer;
  font: inherit;
}

.assistant-thread__empty strong {
  display: block;
  font-size: 23px;
  font-weight: 600;
}

.assistant-thread__empty p {
  margin: 10px 0 0;
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.7;
}

.assistant-suggestion-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-start;
  gap: 10px;
  margin-top: 18px;
  max-width: 820px;
}

.assistant-suggestion-chip {
  display: inline-flex;
  align-items: center;
  min-height: 44px;
  padding: 10px 14px;
  border: 1px solid var(--line);
  border-radius: var(--el-border-radius-base);
  background: var(--panel);
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.6;
  text-align: left;
  cursor: pointer;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.assistant-suggestion-chip:hover {
  border-color: var(--brand);
  background: var(--brand-light);
  color: var(--brand);
}

.assistant-thread__jump {
  position: absolute;
  bottom: 14px;
  left: 50%;
  z-index: 5;
  display: inline-grid;
  place-items: center;
  width: 36px;
  height: 36px;
  padding: 0;
  border: 1px solid var(--line);
  border-radius: 50%;
  background: var(--panel);
  color: var(--text-secondary);
  box-shadow:
    0 4px 14px -4px rgb(15 23 42 / 16%),
    0 1px 3px rgb(15 23 42 / 6%);
  transform: translateX(-50%);
  cursor: pointer;
  transition:
    color 0.15s ease,
    border-color 0.15s ease,
    background-color 0.15s ease,
    transform 0.15s ease;
}

.assistant-thread__jump:hover {
  border-color: color-mix(in srgb, #1a73e8 35%, var(--line));
  background: var(--bg);
  color: var(--text);
  transform: translateX(-50%) translateY(-1px);
}

.assistant-thread__jump--unread {
  border-color: color-mix(in srgb, #1a73e8 40%, var(--line));
  color: #1a73e8;
}

.assistant-thread__jump-dot {
  position: absolute;
  top: 2px;
  right: 2px;
  width: 8px;
  height: 8px;
  border: 1.5px solid var(--panel);
  border-radius: 50%;
  background: #1a73e8;
}

@media (max-width: 760px) {
  .assistant-thread {
    margin-top: 10px;
    padding: 4px 0 28px;
    scrollbar-gutter: auto;
    scrollbar-width: none;
    -webkit-mask-image: linear-gradient(to bottom, #000 0%, #000 calc(100% - 22px), transparent 100%);
    mask-image: linear-gradient(to bottom, #000 0%, #000 calc(100% - 22px), transparent 100%);
  }

  .assistant-thread::-webkit-scrollbar {
    display: none;
  }

  .assistant-thread__empty {
    padding: 20px 0 24px;
  }

  .assistant-thread__empty strong {
    font-size: 28px;
  }

  .assistant-suggestion-row {
    flex-direction: column;
    align-items: stretch;
    width: 100%;
    gap: 0;
  }

  .assistant-suggestion-chip {
    width: 100%;
    min-height: 56px;
    padding: 16px 0;
    border: 0;
    border-bottom: 1px solid var(--line);
    border-radius: 0;
    background: transparent;
    font-size: 14px;
  }
  .assistant-thread__jump {
    bottom: 10px;
    width: 36px;
    height: 36px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .assistant-suggestion-chip,
  .assistant-thread__jump {
    transition: none;
  }
}
</style>
