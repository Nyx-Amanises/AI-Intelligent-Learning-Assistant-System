<template>
  <div
    class="assistant-turn"
    :class="{
      'assistant-turn--user': isUser,
      'assistant-turn--assistant': !isUser
    }"
  >
    <div v-if="!isUser" class="assistant-turn__meta">
      <span class="assistant-turn__avatar assistant-turn__avatar--assistant">
        <AssistantMark :size="20" />
      </span>
      <span class="assistant-turn__name">{{ ASSISTANT_NAME }}</span>
      <span v-if="!streaming && totalDurationLabel" class="assistant-turn__duration">{{ totalDurationLabel }}</span>
      <span class="assistant-turn__time">{{ formatDateTime(message.createdAt) }}</span>
    </div>

    <!-- 多步规划与工具执行实时轨迹 -->
    <div
      v-if="!isUser && toolSteps.length"
      class="assistant-steps"
      :class="{ 'is-active': hasRunningToolStep, 'is-failed': hasFailedToolStep }"
    >
      <button type="button" class="assistant-steps__toggle" :aria-expanded="stepsExpanded" @click="toggleSteps">
        <span
          class="assistant-steps__status-dot"
          :class="{
            'is-running': hasRunningToolStep,
            'is-failed': !hasRunningToolStep && hasFailedToolStep
          }"
          aria-hidden="true"
        />
        <span class="assistant-steps__summary">{{ toolStepsSummaryLabel }}</span>
        <AppIcon
          name="chevron-down"
          :size="14"
          class="assistant-steps__chevron"
          :class="{ 'is-open': stepsExpanded }"
        />
      </button>
      <ol v-show="stepsExpanded" class="assistant-steps__list" aria-label="执行步骤">
        <li
          v-for="step in toolSteps"
          :key="step.stepId"
          class="assistant-steps__item"
          :class="`is-${String(step.status || 'SUCCESS').toLowerCase()}`"
        >
          <span class="assistant-steps__badge" aria-hidden="true">
            <span v-if="step.status === 'RUNNING'" class="assistant-steps__spinner" />
            <template v-else-if="step.status === 'SUCCESS'">✓</template>
            <template v-else-if="step.status === 'FAILED'">!</template>
            <template v-else-if="step.status === 'WAITING'">…</template>
            <template v-else-if="step.status === 'SKIPPED'">–</template>
            <template v-else>○</template>
          </span>
          <div class="assistant-steps__body">
            <div class="assistant-steps__head">
              <strong class="assistant-steps__title">{{ step.label }}</strong>
              <span v-if="step.round && step.round >= 2" class="assistant-steps__round">
                {{ step.round === 2 ? '补调' : `第 ${step.round} 轮` }}
              </span>
            </div>
            <p v-if="step.detail" class="assistant-steps__detail">{{ step.detail }}</p>
          </div>
        </li>
      </ol>
    </div>

    <!-- DeepSeek 风格实时联网检索与浏览轨迹条 -->
    <div v-if="!isUser && webSearchSummary" class="assistant-web-trace">
      <div class="assistant-web-trace__row">
        <AppIcon name="search" :size="14" class="assistant-web-trace__icon" />
        <span v-if="webSearchSummary.nativeProvider" class="assistant-web-trace__provider">DeepSeek 服务端搜索</span>
        <span>
          已搜索到 <strong>{{ webSearchSummary.searchedCount }}</strong> 个网页
          <template v-if="!webSearchSummary.nativeProvider"
            >（采纳 {{ webSearchSummary.relevantCount }} 条有效证据）</template
          >
        </span>
      </div>
      <div v-if="webSearchSummary.readPages.length" class="assistant-web-trace__row assistant-web-trace__pages">
        <AppIcon name="book-open" :size="14" class="assistant-web-trace__icon" />
        <span>已阅读 {{ webSearchSummary.readPages.length }} 个页面</span>
        <a
          v-for="page in webSearchSummary.readPages"
          :key="page.key"
          :href="page.url"
          target="_blank"
          rel="noopener noreferrer"
          class="assistant-web-trace__chip"
        >
          <span>{{ page.title }}</span>
          <AppIcon name="arrow-up-right" :size="12" />
        </a>
      </div>
    </div>

    <!-- DeepSeek 风格可折叠深度思考过程 -->
    <div v-if="!isUser && thinkingInfo" class="assistant-reasoning" :class="{ 'is-thinking': isActivelyThinking }">
      <button
        type="button"
        class="assistant-reasoning__toggle"
        :aria-expanded="reasoningExpanded"
        @click="toggleReasoning"
      >
        <span class="assistant-reasoning__icon" :class="{ 'is-spinning': isActivelyThinking }" aria-hidden="true">
          <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.85">
            <ellipse cx="12" cy="12" rx="9" ry="5" transform="rotate(45 12 12)" />
            <ellipse cx="12" cy="12" rx="9" ry="5" transform="rotate(-45 12 12)" />
            <circle cx="12" cy="12" r="2.2" fill="currentColor" stroke="none" />
          </svg>
        </span>
        <span class="assistant-reasoning__label">{{ reasoningLabel }}</span>
        <AppIcon
          name="chevron-down"
          :size="14"
          class="assistant-reasoning__chevron"
          :class="{ 'is-open': reasoningExpanded }"
        />
      </button>
      <div v-show="reasoningExpanded" class="assistant-reasoning__body">
        <p class="assistant-reasoning__text" :class="{ 'is-streaming': isActivelyThinking }">
          {{ thinkingInfo.text }}
        </p>
      </div>
    </div>

    <div v-if="streaming && !message.contentText && !thinkingInfo && !toolSteps.length" class="assistant-thinking">
      <span class="assistant-thinking__dot" />
      <span class="assistant-thinking__dot" />
      <span class="assistant-thinking__dot" />
      <span>正在准备回复…</span>
    </div>

    <div
      v-if="isUser || message.contentText"
      class="assistant-turn__content"
      :class="{
        'assistant-turn__content--assistant': !isUser,
        'assistant-turn__content--streaming': streaming && Boolean(message.contentText)
      }"
    >
      <LearningNoteContent
        v-if="!isUser"
        :text="message.contentText"
        :tool-calls="toolCalls"
        :streaming="streaming"
        :busy="busy"
        :scope-id="message.id"
        @navigate="emit('openPractice')"
        @action-prompt="emit('submitClarification', $event)"
      />
      <template v-else>{{ message.contentText || '' }}</template>
    </div>
    <p v-if="message.localStatus === 'stopped'" class="assistant-turn__note">已停止生成</p>
    <p v-else-if="message.localStatus === 'timeout'" class="assistant-turn__note assistant-turn__note--warn">
      助手长时间没有响应，已停止等待。可以重新发送试试。
    </p>

    <div v-if="!isUser && !streaming && hasCopyableContent" class="assistant-turn__actions">
      <button
        type="button"
        class="assistant-turn__icon-btn"
        :class="{ 'is-done': copied }"
        :data-tooltip="copied ? '已复制' : '复制'"
        :aria-label="copied ? '已复制' : '复制回复'"
        @click="copyReply"
      >
        <AppIcon :name="copied ? 'check' : 'copy'" :size="16" />
      </button>
      <template v-if="canFeedback">
        <button
          type="button"
          class="assistant-turn__icon-btn"
          :class="{ 'is-liked': message.feedback === 'UP' }"
          :data-tooltip="message.feedback === 'UP' ? '取消点赞' : '点赞'"
          :aria-label="message.feedback === 'UP' ? '取消点赞' : '赞这条回复'"
          :aria-pressed="message.feedback === 'UP'"
          @click="toggleFeedback('UP')"
        >
          <svg
            width="16"
            height="16"
            viewBox="0 0 24 24"
            :fill="message.feedback === 'UP' ? 'currentColor' : 'none'"
            stroke="currentColor"
            stroke-width="1.8"
            stroke-linecap="round"
            stroke-linejoin="round"
            aria-hidden="true"
          >
            <path d="M7 10v12" />
            <path
              d="M15 5.88 14 10h5.83a2 2 0 0 1 1.92 2.56l-2.33 8A2 2 0 0 1 17.5 22H4a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2h2.76a2 2 0 0 0 1.79-1.11L12 2a3.13 3.13 0 0 1 3 3.88Z"
            />
          </svg>
        </button>
        <button
          type="button"
          class="assistant-turn__icon-btn"
          :class="{ 'is-disliked': message.feedback === 'DOWN' }"
          :data-tooltip="message.feedback === 'DOWN' ? '取消点踩' : '点踩'"
          :aria-label="message.feedback === 'DOWN' ? '取消点踩' : '踩这条回复'"
          :aria-pressed="message.feedback === 'DOWN'"
          @click="toggleFeedback('DOWN')"
        >
          <svg
            width="16"
            height="16"
            viewBox="0 0 24 24"
            :fill="message.feedback === 'DOWN' ? 'currentColor' : 'none'"
            stroke="currentColor"
            stroke-width="1.8"
            stroke-linecap="round"
            stroke-linejoin="round"
            aria-hidden="true"
          >
            <path d="M17 14V2" />
            <path
              d="M9 18.12 10 14H4.17a2 2 0 0 1-1.92-2.56l2.33-8A2 2 0 0 1 6.5 2H20a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-2.76a2 2 0 0 0-1.79 1.11L12 22a3.13 3.13 0 0 1-3-3.88Z"
            />
          </svg>
        </button>
      </template>
      <button
        v-if="canRegenerate"
        type="button"
        class="assistant-turn__icon-btn"
        :disabled="busy"
        data-tooltip="重新生成"
        aria-label="重新生成回复"
        @click="emit('regenerate')"
      >
        <AppIcon name="refresh" :size="16" />
      </button>
      <button
        v-if="hasNoteableContent"
        type="button"
        class="assistant-turn__icon-btn"
        :class="{ 'is-done': savedNoteId !== null }"
        :data-tooltip="savingNote ? '正在写入笔记…' : savedNoteId ? '已写入个人笔记' : '写入个人笔记'"
        :aria-label="savingNote ? '正在写入笔记…' : savedNoteId ? '已写入个人笔记' : '写入个人笔记'"
        :disabled="savingNote || savedNoteId !== null"
        @click="saveExplanationToNote"
      >
        <AppIcon :name="savedNoteId ? 'check' : 'pencil-line'" :size="16" />
      </button>
      <button
        v-if="ttsSupported"
        type="button"
        class="assistant-turn__icon-btn"
        :class="{ 'is-speaking': isSpeaking }"
        :data-tooltip="isSpeaking ? '停止朗读' : '朗读回复'"
        :aria-label="isSpeaking ? '停止朗读' : '朗读回复'"
        :aria-pressed="isSpeaking"
        @click="toggleSpeakReply"
      >
        <svg v-if="isSpeaking" width="15" height="15" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
          <rect x="6" y="6" width="12" height="12" rx="2.5" />
        </svg>
        <svg
          v-else
          width="16"
          height="16"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="1.8"
          stroke-linecap="round"
          stroke-linejoin="round"
          aria-hidden="true"
        >
          <polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5" />
          <path d="M15.54 8.46a5 5 0 0 1 0 7.07" />
          <path d="M19.07 4.93a10 10 0 0 1 0 14.14" />
        </svg>
      </button>
      <RouterLink
        v-if="savedNoteId"
        class="assistant-turn__action-link"
        :to="{ path: '/notes', query: { noteId: savedNoteId, from: 'assistant' } }"
        @click="emit('openPractice')"
      >
        查看笔记 →
      </RouterLink>
    </div>

    <AssistantClarificationCard
      v-if="!isUser && clarificationSpec"
      :spec="clarificationSpec"
      :answered="clarificationAnswered"
      :busy="busy"
      @submit="emit('submitClarification', $event)"
    />

    <AssistantGenerativeCards
      v-if="!isUser && !streaming && toolCalls.length"
      :tools="toolCalls"
      :exclude="inlineCardKeys"
      @navigate="emit('openPractice')"
    />

    <AssistantCitations v-if="!isUser && evidence" :evidence="evidence" />

    <AssistantToolActivity
      v-if="!isUser && toolCalls.length"
      :tools="toolCalls"
      @open-practice="emit('openPractice')"
    />
    <details v-if="!isUser && memories.length" class="assistant-turn__trace">
      <summary>参考的学习记忆</summary>
      <div class="assistant-trace-block">
        <div class="assistant-trace-block__label">参考记忆</div>
        <div class="assistant-trace-chip-row">
          <span v-for="memory in memories" :key="memory.id" class="assistant-trace-chip assistant-trace-chip--memory">
            {{ memory.topicName || memory.memoryType || '会话记忆' }}
          </span>
        </div>
      </div>
    </details>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { AssistantMessage, AssistantRelevantMemory, AssistantToolCall } from '@/api/modules/assistant'
import { createNoteApi } from '@/api/modules/note'
import AppIcon from '@/components/AppIcon.vue'
import LearningNoteContent from '@/components/LearningNoteContent.vue'
import AssistantCitations from '@/components/assistant/AssistantCitations.vue'
import AssistantClarificationCard from '@/components/assistant/AssistantClarificationCard.vue'
import AssistantGenerativeCards from '@/components/assistant/AssistantGenerativeCards.vue'
import AssistantMark from '@/components/assistant/AssistantMark.vue'
import AssistantToolActivity from '@/components/assistant/AssistantToolActivity.vue'
import { ASSISTANT_NAME } from '@/config/brand'
import { formatDateTime, isUserMessage, parseRagEvidence } from '@/utils/assistantFormat'
import { extractInlineCardKeys, stripInlineCardMarkers } from '@/utils/assistantInlineCards'
import {
  clearActiveTtsStop,
  isTtsSupported,
  pickPreferredChineseVoice,
  registerActiveTtsStop,
  toSpeakableText
} from '@/utils/assistantSpeech'
import { extractClarificationSpec, summarizeWebSearch } from '@/utils/assistantToolPresentation'
import {
  extractMessageThinking,
  extractMessageToolSteps,
  extractMessageTotalDurationMs,
  formatDurationText
} from '@/utils/assistantTypewriter'
import { getErrorMessage } from '@/utils/errorMessage'
import { safeRandomUuid } from '@/utils/uuid'

const props = defineProps<{
  message: AssistantMessage
  /** 这条助手消息是否正在流式生成。 */
  streaming: boolean
  /** 本轮回复对应的工具调用（挂在对应的用户消息上）。 */
  toolCalls: AssistantToolCall[]
  memories: AssistantRelevantMemory[]
  /** 此轮结构化反问是否已有后续用户回复。 */
  clarificationAnswered?: boolean
  /** 当前会话是否正在发送回复。 */
  busy?: boolean
  /** 是否允许一键重新生成该条助手回复。 */
  canRegenerate?: boolean
}>()
const emit = defineEmits<{
  openPractice: []
  submitClarification: [answerText: string]
  feedback: [value: 'UP' | 'DOWN' | null]
  regenerate: []
}>()

const isUser = computed(() => isUserMessage(props.message.role))
const canFeedback = computed(() => !isUser.value && Number.isSafeInteger(props.message.id) && props.message.id > 0)
const toggleFeedback = (target: 'UP' | 'DOWN') => {
  const next = props.message.feedback === target ? null : target
  emit('feedback', next)
}
const inlineCardKeys = computed(() => (isUser.value ? [] : extractInlineCardKeys(props.message.contentText)))
const hasCopyableContent = computed(() => Boolean(stripInlineCardMarkers(props.message.contentText)))
const hasNoteableContent = computed(() => stripInlineCardMarkers(props.message.contentText).length >= 12)
const savingNote = ref(false)
const savedNoteId = ref<number | null>(null)
const copied = ref(false)

const thinkingInfo = computed(() => (isUser.value ? null : extractMessageThinking(props.message)))
const isActivelyThinking = computed(
  () => props.streaming && Boolean(props.message.isThinking || (thinkingInfo.value && !props.message.contentText))
)

const toolSteps = computed(() => (isUser.value ? [] : extractMessageToolSteps(props.message)))
const totalDurationLabel = computed(() => {
  if (isUser.value) return ''
  const ms = extractMessageTotalDurationMs(props.message)
  const text = formatDurationText(ms)
  return text ? `用时 ${text}` : ''
})
const hasRunningToolStep = computed(() => toolSteps.value.some((step) => step.status === 'RUNNING'))
const hasFailedToolStep = computed(() => toolSteps.value.some((step) => step.status === 'FAILED'))
const hasFollowUpRound = computed(() => toolSteps.value.some((step) => step.round === 2))
const stepsManualExpanded = ref<boolean | null>(null)

const ttsSupported = ref(false)
const isSpeaking = ref(false)
let activeUtterance: SpeechSynthesisUtterance | null = null

const stopSpeaking = () => {
  if (!isSpeaking.value && !activeUtterance) return
  activeUtterance = null
  isSpeaking.value = false
  clearActiveTtsStop(stopSpeaking)
  if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
    try {
      window.speechSynthesis.cancel()
    } catch {
      // 部分移动端浏览器在无活跃朗读时 cancel 可能抛错，忽略即可。
    }
  }
}

const toggleSpeakReply = () => {
  if (isSpeaking.value) {
    stopSpeaking()
    return
  }
  if (!isTtsSupported()) {
    ElMessage.warning('当前浏览器暂不支持语音朗读')
    return
  }
  const text = toSpeakableText(props.message.contentText)
  if (!text) {
    ElMessage.warning('没有可朗读的正文内容')
    return
  }
  registerActiveTtsStop(stopSpeaking)
  try {
    window.speechSynthesis.cancel()
    const utterance = new window.SpeechSynthesisUtterance(text)
    utterance.lang = 'zh-CN'
    utterance.rate = 1.0
    const voices = window.speechSynthesis.getVoices?.() || []
    const preferred = pickPreferredChineseVoice(voices)
    if (preferred) {
      utterance.voice = preferred
    }
    utterance.onend = () => {
      if (activeUtterance !== utterance) return
      activeUtterance = null
      isSpeaking.value = false
      clearActiveTtsStop(stopSpeaking)
    }
    utterance.onerror = () => {
      if (activeUtterance !== utterance) return
      activeUtterance = null
      isSpeaking.value = false
      clearActiveTtsStop(stopSpeaking)
    }
    activeUtterance = utterance
    isSpeaking.value = true
    window.speechSynthesis.speak(utterance)
  } catch {
    activeUtterance = null
    isSpeaking.value = false
    clearActiveTtsStop(stopSpeaking)
    ElMessage.warning('语音朗读启动失败，请稍后重试')
  }
}

onMounted(() => {
  ttsSupported.value = isTtsSupported()
})

onBeforeUnmount(() => {
  stopSpeaking()
})

watch(
  () => props.message.id,
  () => {
    stepsManualExpanded.value = null
    stopSpeaking()
  },
  { immediate: true }
)

const stepsExpanded = computed(() => {
  if (stepsManualExpanded.value !== null) {
    return stepsManualExpanded.value
  }
  return props.streaming && (hasRunningToolStep.value || !props.message.contentText)
})

const toggleSteps = () => {
  stepsManualExpanded.value = !stepsExpanded.value
}

const toolStepsSummaryLabel = computed(() => {
  const running = toolSteps.value.find((step) => step.status === 'RUNNING')
  if (running) {
    return running.detail ? `${running.label} · ${running.detail}` : `${running.label}…`
  }
  const total = toolSteps.value.length
  const suffix = hasFollowUpRound.value ? '（含补调）' : ''
  if (hasFailedToolStep.value) {
    return `已执行 ${total} 个步骤${suffix} · 部分失败`
  }
  return `已完成 ${total} 个步骤${suffix}`
})

/** 默认收起推理，让回答保持在阅读区；用户主动展开后保留其选择。 */
const reasoningExpanded = ref(false)

watch(
  () => props.message.id,
  () => {
    reasoningExpanded.value = false
  },
  { immediate: true }
)

const toggleReasoning = () => {
  reasoningExpanded.value = !reasoningExpanded.value
}

const reasoningLabel = computed(() => {
  const durationText = formatDurationText(thinkingInfo.value?.durationMs)
  if (isActivelyThinking.value) {
    return durationText ? `正在深度思考…（${durationText}）` : '正在深度思考…'
  }
  return durationText ? `已深度思考（用时 ${durationText}）` : '已深度思考'
})

const webSearchSummary = computed(() => (isUser.value ? null : summarizeWebSearch(props.toolCalls)))
const clarificationSpec = computed(() => (isUser.value ? null : extractClarificationSpec(props.toolCalls)))

const copyReply = async () => {
  const text = stripInlineCardMarkers(props.message.contentText)
  if (!text) return
  try {
    await navigator.clipboard.writeText(text)
    copied.value = true
    window.setTimeout(() => {
      copied.value = false
    }, 1800)
  } catch {
    ElMessage.warning('浏览器不支持自动复制，请手动选中复制')
  }
}

const buildNoteDocumentJson = (text: string) => {
  const blocks = text
    .replace(/\r\n/g, '\n')
    .split(/\n+/)
    .map((line) => line.trim())
    .filter(Boolean)
    .map((line) => {
      if (line.startsWith('### ')) {
        return { type: 'heading', attrs: { level: 3 }, content: [{ type: 'text', text: line.slice(4).trim() }] }
      }
      if (line.startsWith('## ')) {
        return { type: 'heading', attrs: { level: 2 }, content: [{ type: 'text', text: line.slice(3).trim() }] }
      }
      if (line.startsWith('# ')) {
        return { type: 'heading', attrs: { level: 1 }, content: [{ type: 'text', text: line.slice(2).trim() }] }
      }
      return { type: 'paragraph', content: [{ type: 'text', text: line }] }
    })
  return JSON.stringify({
    type: 'doc',
    content: blocks.length ? blocks : [{ type: 'paragraph' }]
  })
}

const buildNoteTitle = (text: string) => {
  const firstLine = text
    .split(/\r?\n/)
    .map((line) => line.replace(/^[#>*\-\d.\s]+/, '').trim())
    .find((line) => line.length >= 4)
  if (!firstLine) return 'AI 讲解笔记'
  return firstLine.length <= 48 ? firstLine : `${firstLine.slice(0, 48)}…`
}

const saveExplanationToNote = async () => {
  const contentText = stripInlineCardMarkers(props.message.contentText)
  if (!contentText || savingNote.value || savedNoteId.value !== null) return
  savingNote.value = true
  try {
    const res = await createNoteApi({
      clientKey: safeRandomUuid(),
      title: buildNoteTitle(contentText),
      contentText,
      contentJson: buildNoteDocumentJson(contentText),
      sourceType: 'GENERAL',
      favorite: false
    })
    savedNoteId.value = res.data.data.id
    ElMessage.success('已写入个人笔记')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '写入个人笔记失败'))
  } finally {
    savingNote.value = false
  }
}

/** 本轮资料问答的检索依据；没有调用 rag.retrieve 时为 null。 */
const evidence = computed(() => (isUser.value ? null : parseRagEvidence(props.toolCalls)))
</script>

<style scoped>
.assistant-turn {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  width: min(780px, 100%);
  margin: 0 auto 28px;
}

.assistant-turn--user {
  align-items: flex-end;
  margin-bottom: 22px;
}

.assistant-turn__meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  color: var(--muted);
  font-size: 12px;
  font-weight: 400;
}

.assistant-turn__avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  border-radius: 50%;
}

.assistant-turn__avatar--assistant {
  border-radius: 9px;
  background: color-mix(in srgb, #1296db 10%, var(--panel));
}

.assistant-turn__name {
  color: var(--text);
  font-size: 13px;
  font-weight: 600;
}

.assistant-turn__duration {
  padding: 1px 7px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--muted);
  font-size: 11px;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}

/* 多步规划与工具执行实时轨迹 */
.assistant-steps {
  width: 100%;
  margin-top: 10px;
}

.assistant-steps__toggle {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  max-width: 100%;
  min-height: 30px;
  padding: 4px 11px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font: inherit;
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.assistant-steps__toggle:hover {
  border-color: color-mix(in srgb, #1a73e8 36%, var(--line));
  color: var(--text);
}

.assistant-steps.is-active .assistant-steps__toggle {
  border-color: color-mix(in srgb, #1a73e8 32%, var(--line));
  background: color-mix(in srgb, #1a73e8 8%, var(--panel));
  color: #1a73e8;
}

.assistant-steps.is-failed:not(.is-active) .assistant-steps__toggle {
  border-color: color-mix(in srgb, var(--red, #ef4444) 30%, var(--line));
}

.assistant-steps__status-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #16a34a;
  flex-shrink: 0;
}

.assistant-steps__status-dot.is-running {
  background: #1a73e8;
  animation: assistant-think-pulse 1.3s ease-in-out infinite;
}

.assistant-steps__status-dot.is-failed {
  background: var(--red, #ef4444);
}

.assistant-steps__summary {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.assistant-steps__chevron {
  color: var(--muted);
  flex-shrink: 0;
  transition: transform 0.18s ease;
}

.assistant-steps__chevron.is-open {
  transform: rotate(180deg);
}

.assistant-steps__list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin: 8px 0 4px 6px;
  padding: 6px 0 4px 12px;
  border-left: 2px solid color-mix(in srgb, #1a73e8 22%, var(--line-strong));
  list-style: none;
}

.assistant-steps__item {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  min-width: 0;
  font-size: 12.5px;
  line-height: 1.45;
}

.assistant-steps__badge {
  display: inline-grid;
  place-items: center;
  width: 18px;
  height: 18px;
  margin-top: 1px;
  border-radius: 50%;
  background: var(--bg-secondary);
  color: var(--muted);
  font-size: 11px;
  font-weight: 700;
  flex-shrink: 0;
}

.assistant-steps__item.is-success .assistant-steps__badge {
  background: color-mix(in srgb, #16a34a 14%, var(--panel));
  color: #15803d;
}

.assistant-steps__item.is-running .assistant-steps__badge {
  background: color-mix(in srgb, #1a73e8 12%, var(--panel));
  color: #1a73e8;
}

.assistant-steps__item.is-failed .assistant-steps__badge {
  background: color-mix(in srgb, var(--red, #ef4444) 14%, var(--panel));
  color: var(--red, #ef4444);
}

.assistant-steps__item.is-waiting .assistant-steps__badge {
  background: color-mix(in srgb, #d97706 14%, var(--panel));
  color: #b45309;
}

.assistant-steps__spinner {
  width: 10px;
  height: 10px;
  border: 2px solid color-mix(in srgb, #1a73e8 28%, transparent);
  border-top-color: #1a73e8;
  border-radius: 50%;
  animation: assistant-step-spin 0.75s linear infinite;
}

.assistant-steps__body {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
  flex: 1;
}

.assistant-steps__head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.assistant-steps__title {
  color: var(--text);
  font-weight: 600;
}

.assistant-steps__round {
  padding: 0 6px;
  border-radius: 999px;
  background: color-mix(in srgb, #1a73e8 12%, var(--panel));
  color: #1a73e8;
  font-size: 10.5px;
  font-weight: 600;
}

.assistant-steps__detail {
  margin: 0;
  color: var(--muted);
  font-size: 12px;
  word-break: break-word;
}

@keyframes assistant-step-spin {
  to {
    transform: rotate(360deg);
  }
}

/* DeepSeek 风格联网检索与阅读轨迹 */
.assistant-web-trace {
  display: flex;
  flex-direction: column;
  gap: 6px;
  width: 100%;
  margin-top: 10px;
  padding: 8px 12px;
  border-radius: 12px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 12.5px;
  line-height: 1.5;
}

.assistant-web-trace__row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.assistant-web-trace__icon {
  color: var(--muted);
  flex-shrink: 0;
}

.assistant-web-trace__row strong {
  color: var(--text);
  font-weight: 600;
}

.assistant-web-trace__provider {
  padding: 1px 7px;
  border-radius: 999px;
  background: color-mix(in srgb, #4d6bfe 12%, var(--panel));
  color: #365be0;
  font-size: 11px;
  font-weight: 600;
}

.assistant-web-trace__chip {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  max-width: 280px;
  padding: 2px 8px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: var(--panel);
  color: var(--text-secondary);
  font-size: 12px;
  text-decoration: none;
  transition:
    border-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.assistant-web-trace__chip span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.assistant-web-trace__chip:hover {
  border-color: color-mix(in srgb, #4d6bfe 40%, var(--line));
  color: #365be0;
}

/* DeepSeek 风格可折叠深度思考面板 */
.assistant-reasoning {
  width: 100%;
  margin-top: 10px;
}

.assistant-reasoning__toggle {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  min-height: 32px;
  padding: 4px 12px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font: inherit;
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.assistant-reasoning__toggle:hover {
  border-color: color-mix(in srgb, #4d6bfe 36%, var(--line));
  background: color-mix(in srgb, #4d6bfe 7%, var(--panel));
  color: var(--text);
}

.assistant-reasoning.is-thinking .assistant-reasoning__toggle {
  border-color: color-mix(in srgb, #4d6bfe 32%, var(--line));
  background: color-mix(in srgb, #4d6bfe 8%, var(--panel));
  color: #3b63e8;
}

.assistant-reasoning__icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #4d6bfe;
}

.assistant-reasoning__icon.is-spinning {
  animation: assistant-think-pulse 1.6s ease-in-out infinite;
}

.assistant-reasoning__chevron {
  color: var(--muted);
  transition: transform 0.2s ease;
}

.assistant-reasoning__chevron.is-open {
  transform: rotate(180deg);
}

.assistant-reasoning__body {
  margin: 10px 0 6px 6px;
  padding: 2px 0 2px 14px;
  border-left: 2px solid color-mix(in srgb, #4d6bfe 28%, var(--line-strong));
}

.assistant-reasoning__text {
  margin: 0;
  color: var(--muted);
  font-size: 13.5px;
  line-height: 1.75;
  white-space: pre-wrap;
  word-break: break-word;
}

.assistant-reasoning__text.is-streaming::after {
  content: '▍';
  display: inline-block;
  margin-left: 2px;
  color: #4d6bfe;
  animation: assistant-cursor 0.85s steps(1) infinite;
}

.assistant-turn__content {
  width: 100%;
  margin-top: 10px;
  color: var(--text);
  font-size: 15px;
  line-height: 1.85;
  white-space: pre-wrap;
  word-break: break-word;
}

.assistant-turn__content--assistant {
  white-space: normal;
}

.assistant-turn__content--assistant :deep(.learning-note) {
  font-size: inherit;
  line-height: inherit;
}

.assistant-turn__content--assistant :deep(.learning-note__paragraph) {
  margin-bottom: 12px;
}

.assistant-turn__content--assistant :deep(.learning-note__heading) {
  margin-top: 18px;
}

/* 流式打字机时把闪烁光标贴在最后一个块的末尾 */
.assistant-turn__content--streaming :deep(.learning-note > :last-child)::after {
  content: '▍';
  display: inline-block;
  margin-left: 2px;
  color: #4d6bfe;
  animation: assistant-cursor 0.85s steps(1) infinite;
}

.assistant-turn--user .assistant-turn__content {
  width: auto;
  max-width: min(600px, 78%);
  margin-top: 0;
  padding: 11px 16px;
  border: 0;
  border-radius: 18px 18px 6px 18px;
  background: color-mix(in srgb, #4d6bfe 9%, var(--bg-secondary));
  color: var(--text);
  text-align: left;
}

.assistant-turn__note {
  margin: 8px 0 0;
  color: var(--muted);
  font-size: 12px;
}

.assistant-turn__note--warn {
  color: var(--accent);
}

.assistant-turn__actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px;
  margin-top: 8px;
}

.assistant-turn__icon-btn {
  position: relative;
  display: inline-grid;
  place-items: center;
  width: 30px;
  height: 30px;
  padding: 0;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
  transition:
    color var(--duration-fast) ease,
    background-color var(--duration-fast) ease;
}

.assistant-turn__icon-btn:hover:not(:disabled) {
  background: var(--bg-secondary);
  color: var(--text);
}

.assistant-turn__icon-btn.is-done,
.assistant-turn__icon-btn.is-liked {
  color: var(--brand);
}

.assistant-turn__icon-btn.is-speaking {
  background: color-mix(in srgb, #1a73e8 12%, var(--panel));
  color: #1a73e8;
  animation: assistant-think-pulse 1.3s ease-in-out infinite;
}

.assistant-turn__icon-btn.is-disliked {
  color: var(--red);
}

.assistant-turn__icon-btn:disabled {
  opacity: 0.72;
  cursor: default;
}

/* 悬停轻量 Tooltip，不占用常驻文字空间 */
.assistant-turn__icon-btn::after {
  content: attr(data-tooltip);
  position: absolute;
  bottom: calc(100% + 6px);
  left: 50%;
  transform: translate(-50%, 4px);
  padding: 4px 8px;
  border-radius: 6px;
  background: var(--text);
  color: var(--panel);
  font-size: 11.5px;
  line-height: 1.3;
  white-space: nowrap;
  pointer-events: none;
  opacity: 0;
  transition:
    opacity 0.14s ease,
    transform 0.14s ease;
  z-index: 10;
}

.assistant-turn__icon-btn:hover::after,
.assistant-turn__icon-btn:focus-visible::after {
  opacity: 1;
  transform: translate(-50%, 0);
}

.assistant-turn__action-link {
  color: #3b63e8;
  font-size: 12px;
  text-decoration: none;
}

.assistant-turn__action-link:hover {
  text-decoration: underline;
}

.assistant-thinking {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  max-width: 100%;
  margin-top: 10px;
  padding: 6px 12px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 13px;
}

.assistant-thinking__dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #4d6bfe;
  animation: assistant-bounce 1.1s ease-in-out infinite;
}

.assistant-thinking__dot:nth-child(2) {
  animation-delay: 0.14s;
}

.assistant-thinking__dot:nth-child(3) {
  animation-delay: 0.28s;
}

.assistant-turn__trace {
  width: 100%;
  margin-top: 10px;
  padding: 12px 0 0;
  border-top: 1px solid var(--line);
}

.assistant-turn__trace summary {
  min-height: 36px;
  padding-top: 8px;
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 700;
  cursor: pointer;
}

.assistant-trace-block + .assistant-trace-block {
  margin-top: 14px;
}

.assistant-trace-block__label {
  margin: 12px 0 8px;
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 700;
}

.assistant-trace-chip-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
}

.assistant-trace-chip {
  display: inline-flex;
  align-items: center;
  border-radius: 999px;
  color: var(--text-secondary);
  font-size: 12px;
}

.assistant-trace-chip.assistant-inline-chip--success {
  background: var(--green-soft);
}

.assistant-trace-chip.assistant-inline-chip--warning {
  background: var(--accent-soft);
}

.assistant-trace-chip.assistant-inline-chip--danger {
  background: var(--red-soft);
}

.assistant-trace-chip--memory {
  color: var(--brand);
}

.assistant-trace-block pre {
  margin: 0;
  padding: 12px 0 0;
  color: var(--text-secondary);
  font-size: 12px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
  overflow: auto;
}

@keyframes assistant-bounce {
  0%,
  80%,
  100% {
    opacity: 0.35;
    transform: translateY(0);
  }
  40% {
    opacity: 1;
    transform: translateY(-3px);
  }
}

@keyframes assistant-think-pulse {
  0%,
  100% {
    opacity: 1;
    transform: scale(1);
  }
  50% {
    opacity: 0.55;
    transform: scale(0.92);
  }
}

@keyframes assistant-cursor {
  0%,
  49% {
    opacity: 1;
  }
  50%,
  100% {
    opacity: 0;
  }
}

@media (max-width: 760px) {
  .assistant-turn {
    margin-bottom: 24px;
  }

  .assistant-turn__content {
    font-size: 15.5px;
    line-height: 1.85;
  }

  .assistant-turn--user .assistant-turn__content {
    max-width: 90%;
    padding: 12px 15px;
    border-radius: 16px 16px 4px 16px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .assistant-thinking__dot,
  .assistant-steps__status-dot.is-running,
  .assistant-steps__spinner,
  .assistant-turn__icon-btn.is-speaking,
  .assistant-reasoning__icon.is-spinning,
  .assistant-reasoning__text.is-streaming::after,
  .assistant-turn__content--streaming :deep(.learning-note > :last-child)::after {
    animation: none;
  }
}
</style>
