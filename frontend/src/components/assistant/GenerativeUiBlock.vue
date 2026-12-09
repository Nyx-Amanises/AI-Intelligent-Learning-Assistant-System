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
      <strong>{{ quizCorrect ? '✅ 回答正确！' : `❌ 正确答案是 ${String.fromCharCode(65 + quizData.answerIndex)}` }}</strong>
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
          <i :style="{ width: `${Math.max(2, Math.min(100, item.percent))}%` }" :class="{ 'is-warn': item.percent < 60 }" />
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
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import AppIcon from '@/components/AppIcon.vue'

export type GenerativeUiType = 'quiz' | 'steps' | 'cards' | 'progress' | 'callout'

const props = defineProps<{
  uiType: GenerativeUiType
  data: Record<string, unknown>
}>()

const pickedQuizIndex = ref<number | null>(null)
const checkedSteps = ref<Set<number>>(new Set())

const quizData = computed(() => {
  if (props.uiType !== 'quiz') return null
  const question = typeof props.data.question === 'string' ? props.data.question.trim() : ''
  const options = Array.isArray(props.data.options)
    ? props.data.options.filter((o): o is string => typeof o === 'string' && Boolean(o.trim()))
    : []
  const answerIndex = Number(props.data.answerIndex)
  if (!question || options.length < 2 || !Number.isInteger(answerIndex) || answerIndex < 0 || answerIndex >= options.length) {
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
  transition: border-color var(--duration-fast) ease, background-color var(--duration-fast) ease;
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
  border-left: 3.5px solid var(--brand);
  background: var(--brand-light);
}

.gen-ui--tone-warning {
  border-left-color: #d97706;
  background: color-mix(in srgb, #d97706 8%, var(--panel));
}

.gen-ui--tone-success {
  border-left-color: var(--green);
  background: var(--green-soft);
}

.gen-ui--tone-info {
  border-left-color: #4d6bfe;
  background: color-mix(in srgb, #4d6bfe 8%, var(--panel));
}

.gen-ui--callout strong {
  display: block;
  margin-bottom: 4px;
  font-size: 13.5px;
}

.gen-ui--callout p {
  margin: 0;
  color: var(--text-secondary);
  font-size: 13.5px;
  line-height: 1.65;
}
</style>
