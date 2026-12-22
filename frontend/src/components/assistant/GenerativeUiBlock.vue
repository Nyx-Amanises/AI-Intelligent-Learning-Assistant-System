<template>
  <!-- 1. 交互式随堂小测验卡片 (ui:quiz) -->
  <section v-if="uiType === 'quiz' && quizData" class="gen-ui gen-ui--quiz" aria-label="随堂自测卡片">
    <header class="gen-ui__head">
      <span class="gen-ui__eyebrow">🎯 {{ quizData.title || '随堂小测' }}</span>
      <button v-if="pickedQuizIndex !== null" type="button" class="gen-ui__reset" @click="pickedQuizIndex = null">
        重新作答
      </button>
    </header>
    <p class="gen-ui__question">{{ quizData.question }}</p>
    <div class="gen-ui__quiz-options">
      <button
        v-for="(opt, idx) in quizData.options"
        :key="idx"
        type="button"
        class="gen-ui__quiz-opt"
        :class="{
          'is-correct': pickedQuizIndex !== null && idx === quizData.answerIndex,
          'is-wrong': pickedQuizIndex === idx && idx !== quizData.answerIndex
        }"
        @click="pickedQuizIndex = idx"
      >
        <span class="gen-ui__quiz-idx">{{ String.fromCharCode(65 + idx) }}</span>
        <span>{{ opt.replace(/^[A-Fa-f][.、\s]+/, '') }}</span>
      </button>
    </div>
    <div v-if="pickedQuizIndex !== null" class="gen-ui__quiz-feedback" :class="quizCorrect ? 'is-ok' : 'is-bad'">
      <strong>{{
        quizCorrect ? '✅ 回答正确！' : `❌ 正确答案是 ${String.fromCharCode(65 + quizData.answerIndex)}`
      }}</strong>
      <p v-if="quizData.explanation">{{ quizData.explanation }}</p>
    </div>
  </section>

  <!-- 2. 可勾选学习路线/步骤条 (ui:steps) -->
  <section v-else-if="uiType === 'steps' && stepsData" class="gen-ui gen-ui--steps" aria-label="学习步骤路线">
    <header class="gen-ui__head">
      <span class="gen-ui__eyebrow">🗺️ {{ stepsData.title || '建议步骤' }}</span>
      <span class="gen-ui__meta">{{ checkedSteps.size }} / {{ stepsData.steps.length }} 已完成</span>
    </header>
    <ol class="gen-ui__step-list">
      <li
        v-for="(step, idx) in stepsData.steps"
        :key="idx"
        class="gen-ui__step"
        :class="{ 'is-done': checkedSteps.has(idx) }"
      >
        <button type="button" class="gen-ui__step-check" @click="toggleStep(idx)">
          <AppIcon v-if="checkedSteps.has(idx)" name="check" :size="12" />
          <template v-else>{{ idx + 1 }}</template>
        </button>
        <div class="gen-ui__step-body">
          <div class="gen-ui__step-top">
            <strong>{{ step.title }}</strong>
            <span v-if="step.duration" class="gen-ui__step-time">⏱️ {{ step.duration }}</span>
          </div>
          <p v-if="step.detail">{{ step.detail }}</p>
        </div>
      </li>
    </ol>
  </section>

  <!-- 3. 结构化要点/概念对比卡片网格 (ui:cards) -->
  <section v-else-if="uiType === 'cards' && cardsData" class="gen-ui gen-ui--cards" aria-label="结构化要点卡片">
    <header v-if="cardsData.title" class="gen-ui__head">
      <span class="gen-ui__eyebrow">📌 {{ cardsData.title }}</span>
    </header>
    <div class="gen-ui__card-grid">
      <article v-for="(item, idx) in cardsData.items" :key="idx" class="gen-ui__mini-card">
        <div class="gen-ui__mini-card-top">
          <strong>{{ item.title }}</strong>
          <span v-if="item.badge" class="gen-ui__badge">{{ item.badge }}</span>
        </div>
        <p v-if="item.detail">{{ item.detail }}</p>
      </article>
    </div>
  </section>

  <!-- 4. 进度/掌握度可视化卡片 (ui:progress) -->
  <section v-else-if="uiType === 'progress' && progressData" class="gen-ui gen-ui--progress" aria-label="进度与掌握度">
    <header v-if="progressData.title" class="gen-ui__head">
      <span class="gen-ui__eyebrow">📊 {{ progressData.title }}</span>
    </header>
    <div class="gen-ui__progress-list">
      <div v-for="(item, idx) in progressData.items" :key="idx" class="gen-ui__progress-row">
        <div class="gen-ui__progress-top">
          <span>{{ item.label }}</span>
          <strong>{{ item.percent }}%</strong>
        </div>
        <div class="gen-ui__progress-track">
          <i
            :style="{ width: `${Math.max(2, Math.min(100, item.percent))}%` }"
            :class="{ 'is-warn': item.percent < 60 }"
          />
        </div>
      </div>
    </div>
  </section>

  <!-- 5. 语义高亮提示卡片 (ui:callout) -->
  <aside
    v-else-if="uiType === 'callout' && calloutData"
    class="gen-ui gen-ui--callout"
    :class="`gen-ui--tone-${calloutData.tone || 'tip'}`"
  >
    <strong>{{ calloutIcon(calloutData.tone) }} {{ calloutData.title || '学习提示' }}</strong>
    <p>{{ calloutData.content }}</p>
  </aside>

  <!-- 6. 通用横排动作卡片 (ui:action)：左侧图标 + 标题简介 + 右侧主操作胶囊按钮 -->
  <div v-else-if="uiType === 'action' && actionData" class="gen-ui-action-wrap">
    <section class="gen-ui gen-ui--action" :aria-label="actionData.title">
      <span
        class="gen-ui__action-icon"
        :class="{ 'is-done': actionDone || Boolean(importedMaterialId) }"
        aria-hidden="true"
      >
        <AppIcon :name="actionDone || importedMaterialId ? 'check' : actionData.icon" :size="19" />
      </span>
      <div class="gen-ui__action-body">
        <strong class="gen-ui__action-title" :title="actionData.title">{{ actionData.title }}</strong>
        <p v-if="actionData.description" class="gen-ui__action-desc">{{ actionData.description }}</p>
      </div>

      <RouterLink
        v-if="(actionData.actionType === 'navigate' || actionData.actionType === 'open_settings') && actionData.path"
        :to="actionLink"
        class="gen-ui__action-btn"
        @click="emit('navigate')"
      >
        {{ actionData.buttonLabel }}
      </RouterLink>

      <RouterLink
        v-else-if="actionData.actionType === 'import_resource' && importedMaterialId"
        :to="importedMaterialLink"
        class="gen-ui__action-btn gen-ui__action-btn--done"
        @click="emit('navigate')"
      >
        <AppIcon name="check" :size="14" />
        <span>{{ actionData.doneLabel }}</span>
      </RouterLink>

      <button
        v-else
        type="button"
        class="gen-ui__action-btn"
        :class="{ 'gen-ui__action-btn--done': actionDone }"
        :disabled="actionButtonDisabled"
        @click="handleActionClick"
      >
        <AppIcon v-if="actionDone" name="check" :size="14" />
        <span>{{ actionButtonText }}</span>
      </button>
    </section>
    <div v-if="actionDone && actionData.followUpPrompt && !followUpSent" class="gen-ui__followup">
      <button type="button" class="gen-ui__followup-btn" :disabled="Boolean(busy)" @click="handleFollowUpClick">
        <AppIcon name="spark" :size="13" />
        <span>{{ actionData.followUpLabel || '继续问助教' }}</span>
        <AppIcon name="arrow-right" :size="13" />
      </button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { RouterLink } from 'vue-router'
import { submitDailyCheckinApi } from '@/api/modules/checkin'
import { importResourceApi } from '@/api/modules/resource'
import AppIcon from '@/components/AppIcon.vue'
import { useLoginPrompt } from '@/composables/useLoginPrompt'
import { parseActionCardSpec } from '@/utils/assistantActionCard'
import { clearUiState, readUiState, writeUiState } from '@/utils/assistantUiState'
import { getErrorMessage } from '@/utils/errorMessage'

export type GenerativeUiType = 'quiz' | 'steps' | 'cards' | 'progress' | 'callout' | 'action'

interface StoredUiState {
  pickedQuizIndex?: number | null
  checkedSteps?: number[]
  actionDone?: boolean
  importedMaterialId?: number | null
  followUpSent?: boolean
}

const props = defineProps<{
  uiType: GenerativeUiType
  data: Record<string, unknown>
  busy?: boolean
  /** 用于跨刷新恢复答题、勾选步骤与已完成动作状态。 */
  stateKey?: string | null
}>()

const emit = defineEmits<{
  navigate: []
  actionPrompt: [prompt: string]
}>()

const { openLoginPrompt } = useLoginPrompt()
const pickedQuizIndex = ref<number | null>(null)
const checkedSteps = ref<Set<number>>(new Set())
const actionSubmitting = ref(false)
const actionDone = ref(false)
const importedMaterialId = ref<number | null>(null)
const followUpSent = ref(false)

const restorePersistedState = () => {
  const stored = readUiState<StoredUiState>(props.stateKey)
  pickedQuizIndex.value = typeof stored?.pickedQuizIndex === 'number' ? stored.pickedQuizIndex : null
  checkedSteps.value = new Set(
    Array.isArray(stored?.checkedSteps)
      ? stored.checkedSteps.filter((idx): idx is number => Number.isInteger(idx) && idx >= 0)
      : []
  )
  actionDone.value = Boolean(stored?.actionDone)
  importedMaterialId.value =
    typeof stored?.importedMaterialId === 'number' && stored.importedMaterialId > 0 ? stored.importedMaterialId : null
  followUpSent.value = Boolean(stored?.followUpSent)
}

const persistState = (patch: Partial<StoredUiState>) => {
  if (!props.stateKey) return
  const current = readUiState<StoredUiState>(props.stateKey) || {}
  writeUiState(props.stateKey, { ...current, ...patch })
}

watch(
  [() => props.stateKey, () => props.data],
  () => {
    actionSubmitting.value = false
    restorePersistedState()
  },
  { immediate: true }
)

watch(pickedQuizIndex, (next) => {
  if (props.uiType !== 'quiz' || !props.stateKey) return
  if (next === null) clearUiState(props.stateKey)
  else persistState({ pickedQuizIndex: next })
})

const quizData = computed(() => {
  if (props.uiType !== 'quiz') return null
  const question = typeof props.data.question === 'string' ? props.data.question.trim() : ''
  const options = Array.isArray(props.data.options)
    ? props.data.options.filter((o): o is string => typeof o === 'string' && Boolean(o.trim()))
    : []
  const answerIndex = Number(props.data.answerIndex)
  if (
    !question ||
    options.length < 2 ||
    !Number.isInteger(answerIndex) ||
    answerIndex < 0 ||
    answerIndex >= options.length
  ) {
    return null
  }
  return {
    title: typeof props.data.title === 'string' ? props.data.title.trim() : '',
    question,
    options,
    answerIndex,
    explanation: typeof props.data.explanation === 'string' ? props.data.explanation.trim() : ''
  }
})

const quizCorrect = computed(() => quizData.value !== null && pickedQuizIndex.value === quizData.value.answerIndex)

const stepsData = computed(() => {
  if (props.uiType !== 'steps') return null
  const rawSteps = Array.isArray(props.data.steps) ? props.data.steps : []
  const steps = rawSteps
    .filter((s): s is Record<string, unknown> => Boolean(s && typeof s === 'object'))
    .map((s) => ({
      title: String(s.title || '').trim(),
      detail: typeof s.detail === 'string' ? s.detail.trim() : '',
      duration: typeof s.duration === 'string' ? s.duration.trim() : ''
    }))
    .filter((s) => Boolean(s.title))
  if (!steps.length) return null
  return {
    title: typeof props.data.title === 'string' ? props.data.title.trim() : '',
    steps
  }
})

const toggleStep = (idx: number) => {
  const next = new Set(checkedSteps.value)
  if (next.has(idx)) next.delete(idx)
  else next.add(idx)
  checkedSteps.value = next
  if (props.uiType === 'steps') {
    persistState({ checkedSteps: Array.from(next).sort((a, b) => a - b) })
  }
}

const cardsData = computed(() => {
  if (props.uiType !== 'cards') return null
  const rawItems = Array.isArray(props.data.items) ? props.data.items : []
  const items = rawItems
    .filter((i): i is Record<string, unknown> => Boolean(i && typeof i === 'object'))
    .map((i) => ({
      title: String(i.title || '').trim(),
      badge: typeof i.badge === 'string' ? i.badge.trim() : '',
      detail: typeof i.detail === 'string' ? i.detail.trim() : ''
    }))
    .filter((i) => Boolean(i.title))
  if (!items.length) return null
  return {
    title: typeof props.data.title === 'string' ? props.data.title.trim() : '',
    items
  }
})

const progressData = computed(() => {
  if (props.uiType !== 'progress') return null
  const rawItems = Array.isArray(props.data.items) ? props.data.items : []
  const items = rawItems
    .filter((i): i is Record<string, unknown> => Boolean(i && typeof i === 'object'))
    .map((i) => ({
      label: String(i.label || i.title || '').trim(),
      percent: Math.round(Number(i.percent) || 0)
    }))
    .filter((i) => Boolean(i.label))
  if (!items.length) return null
  return {
    title: typeof props.data.title === 'string' ? props.data.title.trim() : '',
    items
  }
})

const calloutData = computed(() => {
  if (props.uiType !== 'callout') return null
  const content = typeof props.data.content === 'string' ? props.data.content.trim() : ''
  if (!content) return null
  return {
    tone: typeof props.data.tone === 'string' ? props.data.tone.trim().toLowerCase() : 'tip',
    title: typeof props.data.title === 'string' ? props.data.title.trim() : '',
    content
  }
})

const calloutIcon = (tone?: string) => {
  if (tone === 'warning') return '⚠️'
  if (tone === 'success') return '✅'
  if (tone === 'info') return 'ℹ️'
  return '💡'
}

const actionData = computed(() => (props.uiType === 'action' ? parseActionCardSpec(props.data) : null))

const actionLink = computed(() => ({
  path: actionData.value?.path || '/resources',
  query: { ...(actionData.value?.query || {}), from: 'assistant' }
}))

const importedMaterialLink = computed(() => ({
  path: '/materials',
  query: { view: 'library', materialId: String(importedMaterialId.value || ''), from: 'assistant' }
}))

const actionButtonDisabled = computed(() => {
  if (!actionData.value || actionSubmitting.value) return true
  if (actionDone.value) return true
  if (actionData.value.actionType === 'send_prompt' && props.busy) return true
  return false
})

const actionButtonText = computed(() => {
  const spec = actionData.value
  if (!spec) return ''
  if (actionDone.value) return spec.doneLabel
  if (actionSubmitting.value) {
    if (spec.actionType === 'checkin') return '打卡中…'
    if (spec.actionType === 'import_resource') return '导入中…'
    return '处理中…'
  }
  return spec.buttonLabel
})

const handleFollowUpClick = () => {
  const spec = actionData.value
  if (!spec?.followUpPrompt || followUpSent.value || props.busy) return
  followUpSent.value = true
  persistState({ followUpSent: true })
  emit('actionPrompt', spec.followUpPrompt)
}

const handleActionClick = async () => {
  const spec = actionData.value
  if (!spec || actionButtonDisabled.value) return

  if (spec.actionType === 'send_prompt' && spec.prompt) {
    actionDone.value = true
    persistState({ actionDone: true })
    emit('actionPrompt', spec.prompt)
    return
  }

  if (spec.actionType === 'open_login') {
    openLoginPrompt({
      title: spec.title,
      description: spec.description || '登录后可同步个人资料库、笔记与学习进度。'
    })
    return
  }

  if (spec.actionType === 'checkin') {
    actionSubmitting.value = true
    try {
      const res = await submitDailyCheckinApi({ moodTag: '专注' })
      const next = res.data?.data
      actionDone.value = true
      persistState({ actionDone: true })
      if (next?.currentStreak) {
        ElMessage.success(`打卡成功！已连续学习 ${next.currentStreak} 天`)
      } else {
        ElMessage.success('打卡成功！')
      }
    } catch (error) {
      ElMessage.error(getErrorMessage(error, '打卡失败，请稍后重试'))
    } finally {
      actionSubmitting.value = false
    }
    return
  }

  if (spec.actionType === 'import_resource' && spec.resourceId) {
    actionSubmitting.value = true
    try {
      const res = await importResourceApi(spec.resourceId)
      const matId = Number(res.data?.data?.materialId)
      if (matId > 0) importedMaterialId.value = matId
      actionDone.value = true
      persistState({ actionDone: true, importedMaterialId: matId > 0 ? matId : null })
      ElMessage.success(`已将《${spec.title}》导入你的个人资料库`)
    } catch (error) {
      ElMessage.error(getErrorMessage(error, '导入资料失败'))
    } finally {
      actionSubmitting.value = false
    }
  }
}
</script>

<style scoped>
.gen-ui {
  margin: 14px 0 18px;
  padding: 15px 17px;
  border: 1px solid var(--line);
  border-radius: 13px;
  background: var(--panel);
}

.gen-ui__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 10px;
}

.gen-ui__eyebrow {
  color: var(--text);
  font-size: 13.5px;
  font-weight: 650;
}

.gen-ui__meta {
  color: var(--muted);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.gen-ui__reset {
  padding: 3px 9px;
  border: 1px solid var(--line);
  border-radius: 7px;
  background: var(--bg);
  color: var(--text-secondary);
  font: inherit;
  font-size: 12px;
  cursor: pointer;
}

.gen-ui__question {
  margin: 0 0 11px;
  color: var(--text);
  font-size: 14.5px;
  font-weight: 500;
  line-height: 1.65;
}

.gen-ui__quiz-options {
  display: grid;
  gap: 8px;
}

.gen-ui__quiz-opt {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 12px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--bg);
  color: var(--text);
  font: inherit;
  font-size: 13.5px;
  text-align: left;
  cursor: pointer;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease;
}

.gen-ui__quiz-opt:hover {
  border-color: color-mix(in srgb, #4d6bfe 45%, var(--line));
}

.gen-ui__quiz-opt.is-correct {
  border-color: var(--green);
  background: var(--green-soft);
}

.gen-ui__quiz-opt.is-wrong {
  border-color: var(--red);
  background: var(--red-soft);
}

.gen-ui__quiz-idx {
  display: inline-grid;
  flex: none;
  place-items: center;
  width: 22px;
  height: 22px;
  border-radius: 6px;
  background: var(--panel);
  border: 1px solid var(--line);
  font-size: 12px;
  font-weight: 600;
}

.gen-ui__quiz-feedback {
  margin-top: 10px;
  padding: 10px 12px;
  border-radius: 10px;
  font-size: 13px;
  line-height: 1.6;
}

.gen-ui__quiz-feedback.is-ok {
  background: var(--green-soft);
  color: var(--text);
}

.gen-ui__quiz-feedback.is-bad {
  background: var(--red-soft);
  color: var(--text);
}

.gen-ui__quiz-feedback p {
  margin: 4px 0 0;
  color: var(--text-secondary);
}

.gen-ui__step-list {
  display: flex;
  flex-direction: column;
  gap: 9px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.gen-ui__step {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 9px 11px;
  border-radius: 10px;
  background: var(--bg);
}

.gen-ui__step-check {
  display: grid;
  flex: none;
  place-items: center;
  width: 22px;
  height: 22px;
  margin-top: 1px;
  padding: 0;
  border: 1.5px solid var(--line-strong);
  border-radius: 50%;
  background: var(--panel);
  color: var(--text-secondary);
  font: inherit;
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
}

.gen-ui__step.is-done .gen-ui__step-check {
  border-color: var(--brand);
  background: var(--brand);
  color: #fff;
}

.gen-ui__step-body {
  flex: 1;
  min-width: 0;
}

.gen-ui__step-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.gen-ui__step-top strong {
  color: var(--text);
  font-size: 13.5px;
}

.gen-ui__step.is-done .gen-ui__step-top strong {
  color: var(--muted);
  text-decoration: line-through;
}

.gen-ui__step-time {
  color: var(--muted);
  font-size: 11.5px;
  white-space: nowrap;
}

.gen-ui__step-body p {
  margin: 3px 0 0;
  color: var(--text-secondary);
  font-size: 12.5px;
  line-height: 1.55;
}

.gen-ui__card-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: 10px;
}

.gen-ui__mini-card {
  padding: 11px 13px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--bg);
}

.gen-ui__mini-card-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}

.gen-ui__mini-card-top strong {
  color: var(--text);
  font-size: 13.5px;
}

.gen-ui__badge {
  padding: 1px 7px;
  border-radius: 999px;
  background: var(--brand-light);
  color: var(--brand);
  font-size: 11px;
  font-weight: 600;
}

.gen-ui__mini-card p {
  margin: 5px 0 0;
  color: var(--text-secondary);
  font-size: 12.5px;
  line-height: 1.55;
}

.gen-ui__progress-list {
  display: flex;
  flex-direction: column;
  gap: 9px;
}

.gen-ui__progress-top {
  display: flex;
  justify-content: space-between;
  font-size: 13px;
  color: var(--text);
  margin-bottom: 4px;
}

.gen-ui__progress-track {
  height: 6px;
  border-radius: 999px;
  background: var(--bg-secondary);
  overflow: hidden;
}

.gen-ui__progress-track i {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: var(--brand);
}

.gen-ui__progress-track i.is-warn {
  background: var(--red);
}

.gen-ui--callout {
  padding: 12px 15px;
  border: 1px solid color-mix(in srgb, var(--brand) 16%, transparent);
  border-left: 3px solid var(--brand);
  border-radius: 12px;
  background: color-mix(in srgb, var(--brand) 6%, var(--panel));
}

.gen-ui--tone-warning {
  border-color: color-mix(in srgb, #d97706 18%, transparent);
  border-left-color: #d97706;
  background: color-mix(in srgb, #d97706 7%, var(--panel));
}

.gen-ui--tone-success {
  border-color: color-mix(in srgb, #16a34a 18%, transparent);
  border-left-color: #16a34a;
  background: color-mix(in srgb, #16a34a 7%, var(--panel));
}

.gen-ui--tone-info {
  border-color: color-mix(in srgb, #1a73e8 18%, transparent);
  border-left-color: #1a73e8;
  background: color-mix(in srgb, #1a73e8 6%, var(--panel));
}

.gen-ui--callout strong {
  display: block;
  margin-bottom: 3px;
  color: var(--text);
  font-size: 13.5px;
  font-weight: 600;
}

.gen-ui--callout p {
  margin: 0;
  color: var(--text-secondary);
  font-size: 13.5px;
  line-height: 1.65;
}

.gen-ui--action {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 11px 14px;
  border-radius: 14px;
  border: 1px solid var(--line);
  background: var(--panel);
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease;
}

.gen-ui--action:hover {
  border-color: color-mix(in srgb, #1a73e8 28%, var(--line));
}

.gen-ui__action-icon {
  display: inline-grid;
  flex: none;
  place-items: center;
  width: 38px;
  height: 38px;
  border-radius: 11px;
  border: 0;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.gen-ui__action-icon.is-done {
  background: color-mix(in srgb, #16a34a 11%, var(--panel));
  color: #15803d;
}

.gen-ui__action-body {
  flex: 1;
  min-width: 0;
}

.gen-ui__action-title {
  display: block;
  overflow: hidden;
  color: var(--text);
  font-size: 14px;
  font-weight: 600;
  line-height: 1.35;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.gen-ui__action-desc {
  display: -webkit-box;
  margin: 2px 0 0;
  overflow: hidden;
  color: var(--muted);
  font-size: 12.5px;
  line-height: 1.45;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 1;
}

.gen-ui__action-btn {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  gap: 5px;
  min-height: 32px;
  padding: 0 15px;
  border: 0;
  border-radius: 999px;
  background: color-mix(in srgb, #1a73e8 10%, var(--panel));
  color: #1a73e8;
  font: inherit;
  font-size: 13px;
  font-weight: 550;
  line-height: 1;
  text-decoration: none;
  white-space: nowrap;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease,
    transform var(--duration-fast) ease,
    opacity var(--duration-fast) ease;
}

.gen-ui__action-btn:hover:not(:disabled) {
  background: #1a73e8;
  color: #ffffff;
}

.gen-ui__action-btn:active:not(:disabled) {
  transform: scale(0.97);
}

.gen-ui__action-btn:disabled {
  opacity: 0.6;
  cursor: default;
}

.gen-ui__action-btn--done,
.gen-ui__action-btn--done:disabled {
  background: color-mix(in srgb, #16a34a 11%, var(--panel));
  color: #15803d;
  opacity: 1;
}

:global(html[data-theme='dark'] .gen-ui__action-icon) {
  background: rgb(255 255 255 / 7%);
  color: #c4c9d4;
}

:global(html[data-theme='dark'] .gen-ui__action-icon.is-done) {
  background: rgb(74 222 128 / 15%);
  color: #86efac;
}

:global(html[data-theme='dark'] .gen-ui__action-btn) {
  background: rgb(138 180 248 / 14%);
  color: #8ab4f8;
}

:global(html[data-theme='dark'] .gen-ui__action-btn:hover:not(:disabled)) {
  background: #8ab4f8;
  color: #0b1220;
}

:global(html[data-theme='dark'] .gen-ui__action-btn--done),
:global(html[data-theme='dark'] .gen-ui__action-btn--done:disabled) {
  background: rgb(74 222 128 / 15%);
  color: #86efac;
}

@media (max-width: 480px) {
  .gen-ui--action {
    gap: 10px;
    padding: 10px 12px;
  }

  .gen-ui__action-icon {
    width: 34px;
    height: 34px;
    border-radius: 10px;
  }

  .gen-ui__action-title {
    font-size: 13.5px;
  }

  .gen-ui__action-desc {
    font-size: 12px;
  }

  .gen-ui__action-btn {
    min-height: 30px;
    padding: 0 12px;
    font-size: 12.5px;
  }
}

.gen-ui-action-wrap {
  margin: 10px 0 12px;
}

.gen-ui-action-wrap > .gen-ui--action {
  margin: 0;
}

.gen-ui__followup {
  display: flex;
  justify-content: flex-end;
  margin-top: 8px;
}

.gen-ui__followup-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 5px 12px;
  border: 1px solid color-mix(in srgb, var(--brand) 32%, var(--line));
  border-radius: 999px;
  background: var(--brand-light);
  color: var(--brand);
  font: inherit;
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease;
}

.gen-ui__followup-btn:hover:not(:disabled) {
  border-color: var(--brand);
  background: var(--brand-soft);
}

.gen-ui__followup-btn:disabled {
  opacity: 0.55;
  cursor: default;
}
</style>
