<template>
  <div
    class="assistant-turn"
    :class="{
      'assistant-turn--user': isUser,
      'assistant-turn--assistant': !isUser
    }"
  >
    <!-- 对标 Gemini 的极简步骤折叠轨迹：无边框灰字单行摘要 + 默认收起，展开后为细竖线时间轴 -->
    <div v-if="!isUser && toolSteps.length" class="assistant-steps" :class="{ 'is-active': hasRunningToolStep }">
      <button type="button" class="assistant-steps__toggle" :aria-expanded="stepsExpanded" @click="toggleSteps">
        <span v-if="hasRunningToolStep" class="assistant-steps__spinner" aria-hidden="true" />
        <span class="assistant-steps__summary">{{ toolStepsSummaryLabel }}</span>
        <AppIcon
          name="chevron-down"
          :size="15"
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
          <span class="assistant-steps__icon" aria-hidden="true">
            <span v-if="step.status === 'RUNNING'" class="assistant-steps__spinner" />
            <svg
              v-else-if="isSearchTool(step.toolName)"
              width="14"
              height="14"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <circle cx="11" cy="11" r="7" />
              <path d="m20 20-3.5-3.5" />
            </svg>
            <svg
              v-else
              width="14"
              height="14"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <path
                d="M14.7 6.3a1 1 0 0 0 0 1.4l1.6 1.6a1 1 0 0 0 1.4 0l3.77-3.77a6 6 0 0 1-7.94 7.94l-6.91 6.91a2.12 2.12 0 0 1-3-3l6.91-6.91a6 6 0 0 1 7.94-7.94l-3.76 3.76Z"
              />
            </svg>
          </span>
          <div class="assistant-steps__body">
            <div class="assistant-steps__head">
              <span class="assistant-steps__title">{{ step.label }}</span>
              <span v-if="step.round && step.round >= 2" class="assistant-steps__round">
                {{ step.round === 2 ? '补调' : `第 ${step.round} 轮` }}
              </span>
            </div>
            <p v-if="step.detail" class="assistant-steps__detail">{{ step.detail }}</p>
          </div>
        </li>
        <li v-if="!hasRunningToolStep" class="assistant-steps__item assistant-steps__item--done">
          <span class="assistant-steps__icon" aria-hidden="true">
            <svg
              width="14"
              height="14"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <circle cx="12" cy="12" r="9" />
              <path d="m9 12 2 2 4-4" />
            </svg>
          </span>
          <span class="assistant-steps__title">已完成</span>
        </li>
      </ol>
    </div>

    <!-- 实时联网检索与浏览轨迹条 -->
    <div v-if="!isUser && webSearchSummary" class="assistant-web-trace">
      <div class="assistant-web-trace__row">
        <AppIcon name="search" :size="14" class="assistant-web-trace__icon" />
        <span v-if="webSearchSummary.nativeProvider" class="assistant-web-trace__provider">联网搜索</span>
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

    <div v-if="streaming && !message.contentText && !toolSteps.length" class="assistant-thinking">
      <span class="assistant-thinking__dot" />
      <span class="assistant-thinking__dot" />
      <span class="assistant-thinking__dot" />
      <span>正在思考…</span>
    </div>

    <div
      v-if="isUser || displayText"
      class="assistant-turn__content"
      :class="{
        'assistant-turn__content--assistant': !isUser,
        'assistant-turn__content--streaming': streaming && Boolean(message.contentText)
      }"
    >
      <LearningNoteContent
        v-if="!isUser"
        :text="displayText"
        :tool-calls="toolCalls"
        :streaming="streaming"
        :busy="busy"
        :scope-id="message.id"
        @navigate="emit('openPractice')"
        @action-prompt="emit('submitClarification', $event)"
      />
      <template v-else>{{ message.contentText || '' }}</template>
    </div>
    <p v-if="interrupted" class="assistant-turn__note" :class="{ 'assistant-turn__note--warn': message.localStatus === 'timeout' }">
      {{ message.localStatus === 'timeout' ? '助手长时间没有响应，已停止等待' : '已停止生成' }}
      <button
        v-if="canRegenerate"
        type="button"
        class="assistant-turn__retry"
        :disabled="busy"
        aria-label="重试回复"
        @click="emit('regenerate')"
      >
        <AppIcon name="refresh" :size="14" />重试
      </button>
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
        v-if="canRegenerate && !interrupted"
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
      <span v-if="isSpeaking" class="assistant-turn__speech-state" role="status">
        {{ speechStarted ? '正在朗读' : '准备朗读…' }}
      </span>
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
      :exclude="fallbackExcludedCardKeys"
      :exclude-resource-ids="inlineCardTargets.resourceIds"
      :exclude-material-ids="inlineCardTargets.materialIds"
      @navigate="emit('openPractice')"
    />

    <AssistantCitations v-if="!isUser && evidence" :evidence="evidence" />
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { AssistantMessage, AssistantRelevantMemory, AssistantToolCall } from '@/api/modules/assistant'
import { createNoteApi } from '@/api/modules/note'
import { assistantNoteFields } from '@/utils/assistantNote'
import AppIcon from '@/components/AppIcon.vue'
import LearningNoteContent from '@/components/LearningNoteContent.vue'
import AssistantCitations from '@/components/assistant/AssistantCitations.vue'
import AssistantClarificationCard from '@/components/assistant/AssistantClarificationCard.vue'
import AssistantGenerativeCards from '@/components/assistant/AssistantGenerativeCards.vue'
import { isUserMessage, parseRagEvidence } from '@/utils/assistantFormat'
import {
  extractInlineCardTargets,
  stripInlineCardMarkers,
  type InlineToolCardKey
} from '@/utils/assistantInlineCards'
import {
  clearActiveTtsStop,
  isTtsSupported,
  pickPreferredChineseVoice,
  registerActiveTtsStop,
  toSpeakableText
} from '@/utils/assistantSpeech'
import { extractClarificationSpec, summarizeWebSearch } from '@/utils/assistantToolPresentation'
import { extractMessageToolSteps } from '@/utils/assistantTypewriter'
import { getErrorMessage } from '@/utils/errorMessage'
import { safeRandomUuid } from '@/utils/uuid'

const props = defineProps<{
  message: AssistantMessage
  /** 这条助手消息是否正在流式生成。 */
  streaming: boolean
  /** 该版本回复对应的工具调用。 */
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
const interrupted = computed(() => !isUser.value && Boolean(props.message.localStatus || props.message.messageType === 'INTERRUPTED'))
const displayText = computed(() => {
  const text = props.message.contentText || ''
  return props.message.messageType === 'INTERRUPTED' ? text.replace(/(?:^|\n\n)（回答已停止）$/, '') : text
})
const canFeedback = computed(() => !isUser.value && !interrupted.value && Number.isSafeInteger(props.message.id) && props.message.id > 0)
const toggleFeedback = (target: 'UP' | 'DOWN') => {
  const next = props.message.feedback === target ? null : target
  emit('feedback', next)
}
const inlineCardTargets = computed(() =>
  isUser.value ? { keys: [], resourceIds: [], materialIds: [] } : extractInlineCardTargets(props.message.contentText)
)
const fallbackExcludedCardKeys = computed<InlineToolCardKey[]>(() => {
  const keys = new Set<InlineToolCardKey>(inlineCardTargets.value.keys)
  // 若模型已通过 [[card:resource:ID]] / [[card:material:ID]] 在正文重点位置精准展示了单本卡片，
  // 底部不再重复堆砌整组候选书架，保持回答清爽聚焦。
  if (inlineCardTargets.value.resourceIds.length > 0) keys.add('resources')
  if (inlineCardTargets.value.materialIds.length > 0) keys.add('materials')
  return Array.from(keys)
})
const hasCopyableContent = computed(() => Boolean(stripInlineCardMarkers(displayText.value)))
const hasNoteableContent = computed(() => stripInlineCardMarkers(displayText.value).length >= 12)
const savingNote = ref(false)
const savedNoteId = ref<number | null>(null)
const copied = ref(false)
let copiedTimer: number | undefined
let copyAttempt = 0

const clearCopyFeedback = () => {
  copyAttempt++
  window.clearTimeout(copiedTimer)
  copied.value = false
}

const toolSteps = computed(() => (isUser.value ? [] : extractMessageToolSteps(props.message)))
const hasRunningToolStep = computed(() => toolSteps.value.some((step) => step.status === 'RUNNING'))
const stepsExpanded = ref(false)

const isSearchTool = (toolName?: string) =>
  Boolean(
    toolName &&
      ['study_resource.recommend', 'material.list', 'material.search', 'rag.retrieve', 'web.search'].includes(toolName)
  )

const ttsSupported = ref(false)
const isSpeaking = ref(false)
const speechStarted = ref(false)
let activeUtterance: SpeechSynthesisUtterance | null = null
let speechStartTimer: number | undefined

const finishSpeaking = () => {
  window.clearTimeout(speechStartTimer)
  activeUtterance = null
  speechStarted.value = false
  isSpeaking.value = false
  clearActiveTtsStop(stopSpeaking)
}

const stopSpeaking = () => {
  if (!activeUtterance) return
  finishSpeaking()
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
  const text = toSpeakableText(displayText.value)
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
    utterance.onstart = () => {
      if (activeUtterance !== utterance) return
      window.clearTimeout(speechStartTimer)
      speechStarted.value = true
    }
    utterance.onend = () => {
      if (activeUtterance !== utterance) return
      if (!speechStarted.value) ElMessage.warning('未能启动朗读，请检查系统语音设置')
      finishSpeaking()
    }
    utterance.onerror = (event) => {
      if (activeUtterance !== utterance) return
      finishSpeaking()
      const error = event?.error
      if (error === 'canceled' || error === 'interrupted') return
      ElMessage.warning(error === 'language-unavailable' || error === 'voice-unavailable'
        ? '缺少可用的中文语音，请检查系统语音设置'
        : error === 'not-allowed' ? '浏览器未允许朗读，请检查网站的声音权限' : '朗读失败，请检查系统语音设置后重试')
    }
    activeUtterance = utterance
    isSpeaking.value = true
    speechStartTimer = window.setTimeout(() => {
      if (activeUtterance !== utterance || speechStarted.value) return
      stopSpeaking()
      ElMessage.warning('朗读未响应，请检查浏览器声音权限和系统语音设置')
    }, 8000)
    window.speechSynthesis.speak(utterance)
  } catch {
    finishSpeaking()
    ElMessage.warning('语音朗读启动失败，请稍后重试')
  }
}

onMounted(() => {
  ttsSupported.value = isTtsSupported()
})

onBeforeUnmount(() => {
  clearCopyFeedback()
  stopSpeaking()
})

watch(
  () => props.message.id,
  () => {
    stepsExpanded.value = false
    clearCopyFeedback()
    stopSpeaking()
  },
  { immediate: true }
)

const toggleSteps = () => {
  stepsExpanded.value = !stepsExpanded.value
}

const toolStepsSummaryLabel = computed(() => {
  const running = toolSteps.value.find((step) => step.status === 'RUNNING')
  if (running) {
    return running.detail ? `${running.label} · ${running.detail}` : `${running.label}…`
  }
  const labels = [...new Set(toolSteps.value.map((step) => step.label).filter(Boolean))]
  if (labels.length === 1) {
    return `已完成${labels[0]}`
  }
  if (labels.length === 2) {
    return `已完成${labels[0]}与${labels[1]}`
  }
  return `已完成 ${toolSteps.value.length} 个查询步骤`
})

const webSearchSummary = computed(() => (isUser.value ? null : summarizeWebSearch(props.toolCalls)))
const clarificationSpec = computed(() => (isUser.value ? null : extractClarificationSpec(props.toolCalls)))

const copyReply = async () => {
  const text = stripInlineCardMarkers(displayText.value)
  if (!text) return
  const attempt = ++copyAttempt
  try {
    await navigator.clipboard.writeText(text)
    if (attempt !== copyAttempt) return
    window.clearTimeout(copiedTimer)
    copied.value = true
    ElMessage.success('回复已复制')
    copiedTimer = window.setTimeout(() => {
      copied.value = false
    }, 1800)
  } catch {
    if (attempt !== copyAttempt) return
    clearCopyFeedback()
    ElMessage.warning('复制失败，请检查剪贴板权限或手动选中复制')
  }
}

const saveExplanationToNote = async () => {
  if (savingNote.value || savedNoteId.value !== null) return
  savingNote.value = true
  try {
    const fields = assistantNoteFields(displayText.value)
    if (!fields) {
      ElMessage.info('这条回复没有可以写入笔记的内容')
      return
    }
    const res = await createNoteApi({
      clientKey: safeRandomUuid(),
      ...fields,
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
  width: min(760px, 100%);
  margin: 0 auto 32px;
}

.assistant-turn--user {
  align-items: flex-end;
  margin-bottom: 26px;
}

/* 对标 Gemini 的极简无边框步骤折叠轨迹 */
.assistant-steps {
  width: 100%;
  margin: 0 0 12px;
}

.assistant-steps__toggle {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  max-width: 100%;
  min-height: 28px;
  padding: 2px 6px 2px 0;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 13.5px;
  font-weight: 450;
  line-height: 1.5;
  cursor: pointer;
  transition: color var(--duration-fast) ease;
}

.assistant-steps__toggle:hover {
  color: var(--text);
}

.assistant-steps.is-active .assistant-steps__toggle {
  color: var(--text);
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
  gap: 10px;
  margin: 8px 0 6px;
  padding: 2px 0 4px 2px;
  list-style: none;
}

.assistant-steps__item {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  min-width: 0;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.55;
}

.assistant-steps__item--done {
  align-items: center;
  color: var(--text-secondary);
}

.assistant-steps__icon {
  display: inline-grid;
  place-items: center;
  width: 18px;
  height: 18px;
  margin-top: 2px;
  color: var(--muted);
  flex-shrink: 0;
}

.assistant-steps__item--done .assistant-steps__icon {
  margin-top: 0;
  color: var(--text-secondary);
}

.assistant-steps__spinner {
  width: 12px;
  height: 12px;
  border: 1.6px solid color-mix(in srgb, var(--muted) 32%, transparent);
  border-top-color: var(--text-secondary);
  border-radius: 50%;
  flex-shrink: 0;
  animation: assistant-step-spin 0.8s linear infinite;
}

.assistant-steps__body {
  display: flex;
  flex-direction: column;
  gap: 4px;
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
  color: var(--text-secondary);
  font-weight: 450;
}

.assistant-steps__round {
  padding: 0 6px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--muted);
  font-size: 11px;
  font-weight: 500;
}

.assistant-steps__detail {
  margin: 0;
  padding: 1px 0 1px 12px;
  border-left: 1.5px solid var(--line);
  color: var(--muted);
  font-size: 12.5px;
  line-height: 1.55;
  word-break: break-word;
}

@keyframes assistant-step-spin {
  to {
    transform: rotate(360deg);
  }
}

/* 联网检索与阅读轨迹 */
.assistant-web-trace {
  display: flex;
  flex-direction: column;
  gap: 6px;
  width: 100%;
  margin: 0 0 10px;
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
  background: color-mix(in srgb, #1a73e8 10%, var(--panel));
  color: #1a73e8;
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
  border-color: color-mix(in srgb, #1a73e8 40%, var(--line));
  color: #1a73e8;
}

.assistant-turn__content {
  width: 100%;
  margin-top: 0;
  color: #1f1f1f;
  font-size: 15.5px;
  line-height: 1.78;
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
  margin-bottom: 15px;
}

.assistant-turn__content--assistant :deep(.learning-note__heading) {
  margin-top: 24px;
}

/* 流式打字机时把闪烁光标贴在最后一个块的末尾 */
.assistant-turn__content--streaming :deep(.learning-note > :last-child)::after {
  content: '▍';
  display: inline-block;
  margin-left: 2px;
  color: #1a73e8;
  animation: assistant-cursor 0.85s steps(1) infinite;
}

.assistant-turn--user .assistant-turn__content {
  width: auto;
  max-width: min(600px, 80%);
  margin-top: 0;
  padding: 12px 18px;
  border: 0;
  border-radius: 22px 6px 22px 22px;
  background: #f0f4f9;
  color: #1f1f1f;
  font-size: 15.5px;
  line-height: 1.65;
  text-align: left;
}

:global(html[data-theme='dark'] .assistant-turn__content) {
  color: #e3e6eb;
}

:global(html[data-theme='dark'] .assistant-turn--user .assistant-turn__content) {
  background: #282c36;
  color: #e8eaed;
}

.assistant-turn__note {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 8px 0 0;
  color: var(--muted);
  font-size: 12px;
}

.assistant-turn__retry {
  display: inline-flex;
  align-items: center;
  min-height: 30px;
  gap: 4px;
  padding: 0 8px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: transparent;
  font: inherit;
  color: var(--accent);
  cursor: pointer;
}
.assistant-turn__retry:disabled {
  opacity: 0.5;
  cursor: default;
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

.assistant-turn__speech-state {
  color: var(--brand);
  font-size: 12px;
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
  gap: 7px;
  max-width: 100%;
  margin-top: 2px;
  padding: 4px 0;
  color: var(--muted);
  font-size: 13.5px;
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
    margin-bottom: 26px;
  }

  .assistant-turn__content {
    font-size: 15px;
    line-height: 1.76;
  }

  .assistant-turn--user .assistant-turn__content {
    max-width: 88%;
    padding: 11px 16px;
    border-radius: 20px 6px 20px 20px;
    font-size: 15px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .assistant-thinking__dot,
  .assistant-steps__spinner,
  .assistant-turn__icon-btn.is-speaking,
  .assistant-turn__content--streaming :deep(.learning-note > :last-child)::after {
    animation: none;
  }
}
</style>
