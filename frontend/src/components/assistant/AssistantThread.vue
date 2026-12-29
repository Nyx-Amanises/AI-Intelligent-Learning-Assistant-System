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
        v-for="{ message, parent, versions, version, answered, pendingReply } in turns"
        :key="message.id"
        :data-message-id="message.id"
        class="assistant-thread__turn-wrap"
        :class="{ 'is-restored-anchor': highlightedMessageId === message.id }"
      >
        <div v-if="versions.length > 1" class="assistant-thread__versions" role="group" aria-label="回复版本">
          <button
            type="button"
            :disabled="version === 0 || busy"
            aria-label="上一个回复版本"
            @click="selectVersion(versions, version - 1)"
          >
            <AppIcon name="chevron-right" :size="16" class="assistant-thread__previous" />
          </button>
          <span aria-live="polite">{{ version + 1 }} / {{ versions.length }}</span>
          <button
            type="button"
            :disabled="version === versions.length - 1 || busy"
            aria-label="下一个回复版本"
            @click="selectVersion(versions, version + 1)"
          >
            <AppIcon name="chevron-right" :size="16" />
          </button>
        </div>
        <div v-if="message.replyToMessageId && !parent && message.messageType !== 'ACTION_RESULT'" class="assistant-thread__notice">
          原问题在更早的消息中
        </div>
        <AssistantMessageTurn
          :message="message"
          :streaming="streamingMessageId === message.id"
          :tool-calls="relatedToolCalls.get(message.id) || EMPTY_TOOL_CALLS"
          :memories="memoryMap[message.id] || EMPTY_MEMORIES"
          :clarification-answered="answered"
          :busy="busy"
          :can-regenerate="Boolean(parent)"
          @open-practice="emit('openPractice', message.id)"
          @submit-clarification="emit('submitClarification', $event)"
          @feedback="emit('feedback', message.id, $event)"
          @regenerate="parent && emit('regenerate', parent)"
        />
        <div v-if="pendingReply" class="assistant-thread__notice">
          暂未收到回复
          <button type="button" :disabled="busy" aria-label="重试回复" @click="emit('regenerate', message)">
            重试
          </button>
        </div>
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
import AppIcon from '@/components/AppIcon.vue'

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

// 保留服务端的原始顺序用于游标翻页。显示时按原始问题分组，不根据文本合并不同轮次。
const selectedVersions = ref(new Map<number, number>())
const selectVersion = (versions: AssistantMessage[], index: number) => {
  const target = versions[index]
  if (!target || props.busy) return
  // 以该组最新回复为键。重试产生新版时自动切到新回复，加载早期历史不改变选择。
  selectedVersions.value.set(versions[versions.length - 1].id, target.id)
}

type ThreadRow = {
  message: AssistantMessage
  parent?: AssistantMessage
  versions: AssistantMessage[]
  version: number
  answered: boolean
  pendingReply?: boolean
}

const turns = computed(() => {
  const groups = new Map<number, AssistantMessage[]>()
  const ungrouped = new Set<AssistantMessage>()
  let previous: AssistantMessage | undefined
  for (const message of props.messages) {
    if (message.role?.toUpperCase() === 'USER') {
      previous = message
      groups.set(message.id, [])
      continue
    }
    const parentId = message.replyToMessageId ?? previous?.id
    const versions = parentId && message.role?.toUpperCase() === 'ASSISTANT' && message.messageType !== 'ACTION_RESULT'
      ? groups.get(parentId) : undefined
    if (versions && (message.replyToMessageId || !versions.length)) versions.push(message)
    else ungrouped.add(message)
  }
  const rows: ThreadRow[] = []
  for (const message of props.messages) {
    const versions = groups.get(message.id)
    if (!versions && !ungrouped.has(message)) continue
    // 断开连接后，服务端可能尚未写入中断记录。只有已保存原问题快照的消息可以安全重试。
    const pendingReply = versions?.length === 0 && message.id > 0 && Boolean(message.replay)
    rows.push({ message, version: 0, versions: [], answered: false, pendingReply })
    if (!versions?.length) continue
    const last = versions.length - 1
    const latest = versions[last]
    const selected = selectedVersions.value.get(latest.id)
    let version = selected === undefined ? -1 : versions.findIndex(reply => reply.id === selected)
    if (version < 0) {
      version = last
      // 中断落库可能晚于重试成功。优先展示最新成功版本，进行中和刚被停止的本地版本除外。
      for (let i = last - 1; latest.id > 0 && latest.messageType === 'INTERRUPTED' && i >= 0; i--) {
        const reply = versions[i]
        if (reply.id > 0 && (!reply.messageType || reply.messageType === 'TEXT')) {
          version = i
          break
        }
      }
    }
    rows.push({
      message: versions[version], version, versions,
      parent: message.contentText?.trim() ? message : undefined,
      answered: message.id !== previous?.id
    })
  }
  return rows
})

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
  () => [turns.value.length, turns.value[0]?.message.id] as const,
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
      selectedVersions.value.clear()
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

.assistant-thread__notice {
  width: min(760px, 100%);
  margin: 8px auto;
  color: var(--muted);
  font-size: 13px;
}

.assistant-thread__history button,
.assistant-thread__notice button {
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

.assistant-thread__versions {
  display: flex;
  align-items: center;
  width: min(760px, 100%);
  margin: 0 auto 6px;
  gap: 4px;
  color: var(--muted);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.assistant-thread__versions button {
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  padding: 0;
  background: transparent;
  border: 0;
  border-radius: 8px;
  color: var(--text-secondary);
  cursor: pointer;
}

.assistant-thread__versions button:hover:not(:disabled) {
  background: var(--line);
}

.assistant-thread__versions button:disabled {
  opacity: 0.4;
  cursor: default;
}

.assistant-thread__previous {
  transform: rotate(180deg);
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
