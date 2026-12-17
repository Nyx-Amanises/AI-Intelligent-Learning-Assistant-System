<template>
  <div class="home">
    <!-- 顶部书案导览：柔和明快的彩色层次 + 清爽操作 -->
    <section class="desk-header surface" aria-labelledby="desk-greeting-title">
      <div class="desk-header__intro">
        <div class="desk-date">
          <RichIcon name="calendar" :size="15" tone="inherit" />
          <span>{{ todayLabel }}</span>
        </div>
        <h1 id="desk-greeting-title" class="desk-greeting">{{ greetingText }}</h1>
        <p class="desk-summary">
          <template v-if="planOverview?.activePlan">
            距「{{ planOverview.activePlan.title }}」目标日还有
            <strong class="num-amber">{{ planOverview.activePlan.daysRemaining }} 天</strong>，今日余
            <strong class="num-teal">{{ remainingPlanTasks }}</strong> 项学习计划与
            <span :class="wrongCount > 0 ? 'num-warn' : 'num-mint'">{{ wrongCount }}</span> 道待复盘错题。
          </template>
          <template v-else-if="wrongCount > 0 || materialTotal > 0">
            资料库当前共有 <strong class="num-mint">{{ materialTotal }}</strong> 份资料，错题本有
            <span :class="wrongCount > 0 ? 'num-warn' : 'num-mint'">{{ wrongCount }}</span> 道待复盘错题等待巩固。
          </template>
          <template v-else>导入学习资料，即可开始 RAG 溯源问答、智能出题与错题复盘。</template>
        </p>
      </div>

      <div class="desk-controls">
        <div class="desk-actions">
          <button type="button" class="btn-primary" :disabled="continueLoading" @click="startLearning">
            <RichIcon name="play" :size="18" tone="inherit" />
            <span>{{ primaryActionTitle }}</span>
            <span v-if="primaryActionMeta" class="btn-primary__meta">{{ primaryActionMeta }}</span>
          </button>
          <RouterLink :to="{ path: '/wrong-questions', query: { from: 'home' } }" class="btn-quiet">
            <AppIcon name="wrong" :size="16" class="btn-quiet__icon" />
            <span>错题复盘</span>
            <span class="badge-count" :class="{ 'is-warn': wrongCount > 0 }">
              {{ wrongState.loaded && !wrongState.error ? wrongCount : '—' }}
            </span>
          </RouterLink>
        </div>

        <form class="ask-bar" @submit.prevent="submitInlineAsk">
          <AssistantMark :size="20" class="ask-bar__icon" />
          <input
            v-model="inlineQuestion"
            type="text"
            :placeholder="`向${ASSISTANT_NAME}提问，如：对比两个核心概念的异同`"
            :aria-label="`向${ASSISTANT_NAME}提问`"
          />
          <button type="submit" class="ask-bar__btn">
            <RichIcon name="send" :size="15" tone="inherit" />
            <span>问 {{ ASSISTANT_NAME }}</span>
          </button>
        </form>
      </div>
    </section>

    <!-- 清爽素雅快捷入口 -->
    <nav class="quick-strip" aria-label="高频学习入口">
      <RouterLink
        v-for="entry in quickEntries"
        :key="entry.path"
        :to="entry.to"
        class="quick-pill surface"
        :class="`quick-pill--${entry.palette}`"
        :title="entry.tooltip"
      >
        <span class="quick-pill__icon">
          <AppIcon v-if="entry.appIcon" :name="entry.appIcon" :size="20" />
          <RichIcon v-else :name="entry.icon" :size="20" tone="inherit" />
        </span>
        <span class="quick-pill__text">
          <strong>{{ entry.label }}</strong>
          <small v-if="entry.hint">{{ entry.hint }}</small>
        </span>
        <span class="quick-pill__arrow" aria-hidden="true">
          <AppIcon name="chevron-right" :size="14" />
        </span>
      </RouterLink>
    </nav>

    <!-- 严格对齐的双栏学习工作台（按行等高对齐） -->
    <div class="desk-grid">
      <DashboardCheckinCard
        class="desk-card reveal"
        style="--i: 0"
        :loading="checkinState.loading"
        :error="checkinState.error"
        :submitting="checkinSubmitting"
        :overview="checkinOverview"
        @reload="loadCheckinOverview"
        @checkin="handleDailyCheckin"
      />

      <DashboardWeekCard
        class="desk-card reveal"
        style="--i: 1"
        :loading="weekState.loading"
        :error="weekState.error"
        :points="weekPoints"
        :accuracy-rate="week?.averageAccuracyRate || 0"
        :study-seconds="week?.totalStudySeconds || 0"
        :attempts="week?.totalQuestionAttempts || 0"
        @reload="loadWeek"
      />

      <DashboardTodayPlanCard
        class="desk-card reveal"
        style="--i: 2"
        :loading="planState.loading"
        :error="planState.error"
        :overview="planOverview"
        :toggling-task-id="togglingPlanTaskId"
        @reload="loadPlanOverview"
        @toggle-task="handleTogglePlanTask"
      />

      <DashboardRecentCard
        class="desk-card reveal"
        style="--i: 3"
        :loading="materialsState.loading"
        :error="materialsState.error"
        :materials="materials"
        :total="materialTotal"
        @reload="loadMaterials"
      />

      <section
        v-if="weakPoints.length"
        class="weak-mini surface reveal"
        style="--i: 4"
        aria-labelledby="weak-mini-title"
      >
        <header class="weak-mini__head">
          <div class="weak-mini__title-wrap">
            <span class="card-icon-badge card-icon-badge--coral"><RichIcon name="target" :size="20" tone="inherit" /></span>
            <div>
              <h2 id="weak-mini-title">近期薄弱知识点</h2>
              <p>根据练习作答掌握度自动排序</p>
            </div>
          </div>
          <RouterLink to="/mastery" class="text-link">去强化<AppIcon name="arrow-right" :size="14" /></RouterLink>
        </header>
        <ul class="weak-mini__list">
          <li
            v-for="item in weakPoints"
            :key="String(item.materialId || 0) + '-' + item.knowledgePoint"
            class="weak-mini__item"
          >
            <div class="weak-mini__top">
              <strong :title="item.knowledgePoint">{{ item.knowledgePoint }}</strong>
              <span>掌握 {{ item.masteryPercent }}%</span>
            </div>
            <div class="weak-mini__track" aria-hidden="true">
              <i :class="{ 'is-warn': item.masteryPercent < 60 }" :style="{ width: `${item.masteryPercent}%` }" />
            </div>
          </li>
        </ul>
      </section>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { RouterLink, useRouter } from 'vue-router'
import {
  getDailyCheckinOverviewApi,
  submitDailyCheckinApi,
  type DailyCheckinOverview,
  type DailyCheckinPayload
} from '@/api/modules/checkin'
import { getKnowledgeMasteryOverviewApi, type KnowledgeMasteryItem } from '@/api/modules/knowledgeMastery'
import { getMaterialPageApi, type MaterialPageItem } from '@/api/modules/material'
import { getLearningAnalyticsOverviewApi, type LearningAnalyticsOverviewPayload } from '@/api/modules/learningAnalytics'
import { getPracticeDetailApi } from '@/api/modules/practice'
import {
  getStudyPlanTodayApi,
  updateStudyPlanTaskStatusApi,
  type StudyPlanTaskItem,
  type StudyPlanTodayOverview
} from '@/api/modules/studyPlan'
import { getWrongQuestionPageApi } from '@/api/modules/wrongQuestion'
import type { RichIconName } from '@/assets/icons/iconifyIcons'
import AppIcon from '@/components/AppIcon.vue'
import AssistantMark from '@/components/assistant/AssistantMark.vue'
import RichIcon from '@/components/RichIcon.vue'
import type { ContinuePractice } from '@/components/dashboard/DashboardContinueCard.vue'
import DashboardCheckinCard from '@/components/dashboard/DashboardCheckinCard.vue'
import DashboardRecentCard from '@/components/dashboard/DashboardRecentCard.vue'
import DashboardTodayPlanCard from '@/components/dashboard/DashboardTodayPlanCard.vue'
import DashboardWeekCard from '@/components/dashboard/DashboardWeekCard.vue'
import { materialRoute, practiceRoute } from '@/components/dashboard/routes'
import { groupAnswers, type PracticeDetail } from '@/components/practice/practiceHelpers'
import { ASSISTANT_NAME } from '@/config/brand'
import { useUserStore } from '@/stores/user'
import { readActiveDraftSessionId, readDraftAnswers } from '@/utils/practiceDraft'

const emit = defineEmits<{ openAssistant: [payload?: { prompt?: string }] }>()
const router = useRouter()
const userStore = useUserStore()
let isActive = true

const inlineQuestion = ref('')

const WEEKDAY_NAMES = ['星期日', '星期一', '星期二', '星期三', '星期四', '星期五', '星期六']
const now = new Date()
const todayLabel = `${now.getMonth() + 1} 月 ${now.getDate()} 日 · ${WEEKDAY_NAMES[now.getDay()]}`
const greetingPrefix = computed(() => {
  const hour = now.getHours()
  if (hour < 6) return '夜深了'
  if (hour < 12) return '上午好'
  if (hour < 18) return '下午好'
  return '晚上好'
})
const greetingText = computed(() => {
  const name = userStore.profile?.nickname || userStore.profile?.username
  return name ? `${greetingPrefix.value}，${name}` : `${greetingPrefix.value}，继续今天的节奏`
})

const quickEntries = computed<
  {
    path: string
    to: { path: string; query?: Record<string, string> }
    label: string
    hint?: string
    tooltip?: string
    icon: RichIconName
    appIcon?: string
    palette: 'blue' | 'mint' | 'amber' | 'teal'
  }[]
>(() => [
  {
    path: '/resources',
    to: { path: '/resources', query: { from: 'home' } },
    label: '找资料',
    icon: 'library',
    appIcon: 'materials',
    palette: 'blue'
  },
  {
    path: '/notes',
    to: { path: '/notes' },
    label: '我的笔记',
    icon: 'notebook',
    palette: 'mint'
  },
  {
    path: '/wrong-questions',
    to: { path: '/wrong-questions', query: { from: 'home' } },
    label: '错题本',
    tooltip: wrongState.loaded && !wrongState.error ? `待复盘 ${wrongCount.value} 道错题` : undefined,
    icon: 'wrong',
    appIcon: 'wrong',
    palette: 'amber'
  },
  {
    path: '/study-plan',
    to: { path: '/study-plan' },
    label: '学习计划',
    hint: planOverview.value?.activePlan ? `已坚持 ${planOverview.value.streakDays} 天` : undefined,
    icon: 'calendar',
    appIcon: 'plan',
    palette: 'teal'
  }
])

/** 每块数据单独加载、单独失败，一个接口出错不影响其他卡片。 */
const useSection = () => reactive({ loading: true, loaded: false, error: false })
const run = async <T,>(state: ReturnType<typeof useSection>, request: () => Promise<T>, apply: (value: T) => void) => {
  const token = userStore.token
  state.loading = true
  state.error = false
  try {
    const value = await request()
    if (!isActive || userStore.token !== token) return
    apply(value)
    state.loaded = true
  } catch {
    if (isActive && userStore.token === token) state.error = true
  } finally {
    if (isActive) state.loading = false
  }
}

const materials = ref<MaterialPageItem[]>([])
const materialTotal = ref(0)
const materialsState = useSection()
const loadMaterials = () =>
  run(
    materialsState,
    () => getMaterialPageApi({ current: 1, size: 4 }),
    (res) => {
      const page = res.data?.data
      if (!Array.isArray(page?.records)) throw new Error('Missing material records')
      materials.value = page.records
      materialTotal.value = Number(page.total) || page.records.length
    }
  )

const week = ref<LearningAnalyticsOverviewPayload | null>(null)
const weekState = useSection()
const loadWeek = () =>
  run(
    weekState,
    () => getLearningAnalyticsOverviewApi({ days: 7, trendLimit: 5 }),
    (res) => {
      week.value = res.data.data as LearningAnalyticsOverviewPayload
    }
  )
const weekPoints = computed(() =>
  (week.value?.practiceCountTrend?.points || []).map((point) => ({ startDate: point.startDate, count: point.count }))
)

const wrongCount = ref(0)
const wrongState = useSection()
const loadWrongCount = () =>
  run(
    wrongState,
    () => getWrongQuestionPageApi({ current: 1, size: 1 }),
    (res) => {
      wrongCount.value = Number(res.data?.data?.total) || 0
    }
  )

const checkinOverview = ref<DailyCheckinOverview | null>(null)
const checkinState = useSection()
const checkinSubmitting = ref(false)
const loadCheckinOverview = () =>
  run(
    checkinState,
    () => getDailyCheckinOverviewApi(),
    (res) => {
      checkinOverview.value = res.data.data
    }
  )

const handleDailyCheckin = async (payload: DailyCheckinPayload) => {
  if (checkinSubmitting.value) return
  checkinSubmitting.value = true
  try {
    const wasChecked = Boolean(checkinOverview.value?.checkedInToday)
    const res = await submitDailyCheckinApi(payload)
    checkinOverview.value = res.data.data
    ElMessage.success(wasChecked ? '今日打卡心得已更新' : `打卡成功！已连续学习 ${res.data.data.currentStreak} 天`)
  } catch {
    ElMessage.error('打卡失败，请稍后重试')
  } finally {
    checkinSubmitting.value = false
  }
}

const planOverview = ref<StudyPlanTodayOverview | null>(null)
const planState = useSection()
const togglingPlanTaskId = ref<number | null>(null)
const loadPlanOverview = () =>
  run(
    planState,
    () => getStudyPlanTodayApi(),
    (res) => {
      planOverview.value = res.data.data
    }
  )

const weakPoints = ref<KnowledgeMasteryItem[]>([])
const weakState = useSection()
const loadWeakPoints = () =>
  run(
    weakState,
    () => getKnowledgeMasteryOverviewApi({ current: 1, size: 3 }),
    (res) => {
      const payload = res.data?.data
      const list = Array.isArray(payload?.weakestPoints) ? payload.weakestPoints : []
      weakPoints.value = list.slice(0, 3)
    }
  )

const handleTogglePlanTask = async (task: StudyPlanTaskItem) => {
  if (togglingPlanTaskId.value !== null) return
  togglingPlanTaskId.value = task.id
  const nextStatus = task.status === 'COMPLETED' ? 'PENDING' : 'COMPLETED'
  try {
    await updateStudyPlanTaskStatusApi(task.id, nextStatus)
    ElMessage.success(nextStatus === 'COMPLETED' ? '今日计划任务已打卡' : '已取消该任务打卡')
    await loadPlanOverview()
  } catch {
    ElMessage.error('更新打卡状态失败，请重试')
  } finally {
    togglingPlanTaskId.value = null
  }
}

const draft = ref<ContinuePractice | null>(null)
const draftState = useSection()
const loadDraft = () =>
  run(
    draftState,
    async () => {
      const sessionId = readActiveDraftSessionId()
      if (!sessionId) return null
      try {
        return (await getPracticeDetailApi(sessionId)).data.data as PracticeDetail
      } catch {
        return null
      }
    },
    (detail) => {
      if (!detail?.sessionId || String(detail.sessionStatus || '').toUpperCase() === 'SUBMITTED') {
        draft.value = null
        return
      }
      const answers = readDraftAnswers(detail.sessionId)
      draft.value = {
        sessionId: detail.sessionId,
        sessionName: detail.sessionName,
        answered: groupAnswers(detail.answers)
          .flatMap((section) => section.items)
          .map((item) => Boolean(answers[item.questionId]?.trim()))
      }
    }
  )

const continueMaterial = computed(
  () => materials.value.find((item) => item.parseStatus === 'SUCCESS') || materials.value[0] || null
)
const continueLoading = computed(() => draftState.loading || (materialsState.loading && !materials.value.length))
const answeredDraftCount = computed(() => draft.value?.answered.filter(Boolean).length || 0)
const remainingPlanTasks = computed(() => {
  const total = planOverview.value?.todayTotalTasks ?? 0
  const done = planOverview.value?.todayCompletedTasks ?? 0
  return Math.max(0, total - done)
})

const primaryActionTitle = computed(() => {
  if (draft.value) return '继续上次练习'
  if (continueMaterial.value) return '继续学习资料'
  return '发现学习资料'
})
const primaryActionMeta = computed(() => {
  if (continueLoading.value) return '准备中…'
  if (draft.value) return `${answeredDraftCount.value} / ${draft.value.answered.length} 题`
  if (continueMaterial.value && materialTotal.value > 0) return `${materialTotal.value} 份资料`
  return ''
})

const startLearning = () => {
  if (continueLoading.value) return
  if (!draft.value && !continueMaterial.value && materialsState.error) {
    reloadAll()
    return
  }
  const target = draft.value
    ? practiceRoute(draft.value.sessionId)
    : continueMaterial.value
      ? materialRoute(continueMaterial.value.id)
      : { path: '/resources', query: {} }
  void router.push({ ...target, query: { ...target.query, from: 'home' } })
}

const submitInlineAsk = () => {
  const prompt = inlineQuestion.value.trim()
  inlineQuestion.value = ''
  emit('openAssistant', prompt ? { prompt } : undefined)
}

const reloadAll = () =>
  void Promise.all([
    loadCheckinOverview(),
    loadMaterials(),
    loadDraft(),
    loadWeek(),
    loadWrongCount(),
    loadPlanOverview(),
    loadWeakPoints()
  ])

onMounted(reloadAll)
onUnmounted(() => {
  isActive = false
})
</script>

<style scoped>
.home {
  width: 100%;
  max-width: var(--content-max-wide, 1600px);
  margin: 0 auto;
}

/* 顶部书案导览：纯净清爽卡片（无渐变） */
.desk-header {
  position: relative;
  display: grid;
  grid-template-columns: minmax(0, 1.12fr) minmax(0, 1fr);
  align-items: center;
  gap: 20px 28px;
  padding: 24px 26px;
  margin-bottom: 18px;
  border-radius: 18px;
  background: var(--panel);
  box-shadow: var(--shadow);
  overflow: hidden;
}

.desk-date {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 10px;
  padding: 4px 11px 4px 9px;
  border-radius: 999px;
  background: color-mix(in srgb, #4075d6 11%, var(--panel));
  color: #4075d6;
  font-size: 12.5px;
  font-weight: 600;
}

.desk-greeting {
  margin: 0;
  color: var(--text);
  font-family: var(--font-serif);
  font-size: clamp(24px, 2.4vw, 30px);
  font-weight: 600;
  line-height: 1.3;
  letter-spacing: 0.015em;
}

.desk-summary {
  margin: 8px 0 0;
  color: var(--text-secondary);
  font-size: 14px;
  line-height: 1.65;
}

.desk-summary strong {
  font-weight: 650;
  font-variant-numeric: tabular-nums;
}

.desk-summary .num-mint {
  color: #208b78;
  font-weight: 650;
}

.desk-summary .num-teal {
  color: #238697;
  font-weight: 650;
}

.desk-summary .num-amber {
  color: #ad691d;
  font-weight: 650;
}

.desk-summary .num-warn {
  color: #cf5a45;
  font-weight: 650;
  font-variant-numeric: tabular-nums;
}

.desk-controls {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.desk-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}

/* 清爽通透主按钮（标准科技蓝，去 AI 绿味） */
.btn-primary {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 44px;
  padding: 0 18px 0 15px;
  border: 1px solid #1677ff;
  border-radius: 12px;
  background: #1677ff;
  color: #ffffff;
  font: inherit;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  box-shadow: 0 4px 12px -4px rgb(22 119 255 / 42%);
  transition:
    transform var(--duration-fast) ease,
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease;
}

.btn-primary:hover:not(:disabled) {
  border-color: #0958d9;
  background: #0958d9;
  transform: translateY(-1px);
  box-shadow: 0 8px 18px -6px rgb(22 119 255 / 48%);
}

.btn-primary:active:not(:disabled) {
  transform: scale(0.97);
}

.btn-primary:disabled {
  cursor: wait;
  opacity: 0.72;
}

.btn-primary__meta {
  padding: 2px 8px;
  border-radius: 999px;
  background: rgb(255 255 255 / 20%);
  color: #ffffff;
  font-size: 12px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

/* 清爽次按钮（中性干净白底） */
.btn-quiet {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 44px;
  padding: 0 15px 0 13px;
  border: 1px solid var(--line-strong);
  border-radius: 12px;
  background: var(--panel);
  color: var(--text);
  font-size: 14px;
  font-weight: 500;
  text-decoration: none;
  box-shadow: var(--shadow-sm);
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease,
    transform var(--duration-fast) ease;
}

.btn-quiet__icon {
  color: #ef4444;
}

.btn-quiet:hover {
  border-color: color-mix(in srgb, var(--nav-active, #1677ff) 45%, var(--line));
  background: var(--nav-active-soft, #eef5ff);
  color: var(--nav-active, #1677ff);
  transform: translateY(-1px);
}

.btn-quiet:active {
  transform: scale(0.97);
}

.badge-count {
  display: inline-grid;
  place-items: center;
  min-width: 22px;
  height: 20px;
  padding: 0 6px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.badge-count.is-warn {
  background: color-mix(in srgb, #cf5a45 14%, var(--panel));
  color: #cf5a45;
}

.ask-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 46px;
  padding: 5px 5px 5px 13px;
  border: 1px solid color-mix(in srgb, #4075d6 22%, var(--line-strong));
  border-radius: 13px;
  background: var(--panel);
  box-shadow: var(--shadow-sm);
}

.ask-bar:focus-within {
  border-color: #4075d6;
  box-shadow: 0 0 0 3px color-mix(in srgb, #4075d6 14%, transparent);
}

.ask-bar__icon {
  flex-shrink: 0;
}

.ask-bar input {
  flex: 1;
  min-width: 0;
  border: 0;
  outline: none;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-size: 13.5px;
}

.ask-bar input::placeholder {
  color: var(--muted);
}

.ask-bar__btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 34px;
  padding: 0 13px;
  border: 1px solid color-mix(in srgb, #4075d6 24%, transparent);
  border-radius: 9px;
  background: color-mix(in srgb, #4075d6 10%, var(--panel));
  color: #3669c9;
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  white-space: nowrap;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease;
}

.ask-bar__btn:hover {
  border-color: color-mix(in srgb, #4075d6 48%, transparent);
  background: color-mix(in srgb, #4075d6 16%, var(--panel));
  color: #2b59b5;
}

/* 清爽素雅快捷入口（无花哨彩色底） */
.quick-strip {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 20px;
}

.quick-pill {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px 15px;
  border-radius: 16px;
  border-color: var(--line);
  background: var(--panel);
  box-shadow: var(--shadow-sm);
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease,
    transform var(--duration-fast) ease;
}

.quick-pill:hover {
  border-color: color-mix(in srgb, var(--nav-active, #1677ff) 35%, var(--line));
  background: var(--panel-hover);
  box-shadow: var(--shadow);
  transform: translateY(-1px);
}

.quick-pill:hover .quick-pill__text strong {
  color: var(--nav-active, #1677ff);
}

.quick-pill:active {
  transform: scale(0.985);
}

.quick-pill__icon {
  display: grid;
  flex: 0 0 40px;
  place-items: center;
  width: 40px;
  height: 40px;
  border-radius: 11px;
  background: var(--bg);
  color: var(--text-secondary);
}

.quick-pill--blue .quick-pill__icon {
  background: color-mix(in srgb, #4075d6 11%, var(--panel));
  color: #4075d6;
}

.quick-pill--mint .quick-pill__icon {
  background: color-mix(in srgb, #208b78 11%, var(--panel));
  color: #208b78;
}

.quick-pill--amber .quick-pill__icon {
  background: color-mix(in srgb, #ad691d 11%, var(--panel));
  color: #ad691d;
}

.quick-pill--teal .quick-pill__icon {
  background: color-mix(in srgb, #238697 11%, var(--panel));
  color: #238697;
}

.quick-pill__text {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
  gap: 2px;
}

.quick-pill__text strong {
  color: var(--text);
  font-size: 14px;
  font-weight: 600;
  line-height: 1.35;
}

.quick-pill__text small {
  overflow: hidden;
  color: var(--muted);
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.quick-pill__arrow {
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: var(--bg-secondary);
  color: var(--muted);
  transition:
    transform var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.quick-pill:hover .quick-pill__arrow {
  color: var(--text);
  transform: translateX(2px);
}

/* 按行等高对齐的双栏工作台 */
.desk-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.06fr) minmax(0, 0.94fr);
  align-items: stretch;
  gap: 20px;
}

.desk-card {
  min-width: 0;
}

/* 底部通栏薄弱知识点卡片（3 列均衡排布） */
.weak-mini {
  grid-column: 1 / -1;
  padding: 20px 24px 20px;
  border-radius: 16px;
  box-shadow: var(--shadow);
}

.weak-mini__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.weak-mini__title-wrap {
  display: flex;
  align-items: flex-start;
  gap: 11px;
  min-width: 0;
}

.card-icon-badge {
  display: grid;
  flex: 0 0 38px;
  place-items: center;
  width: 38px;
  height: 38px;
  border-radius: 11px;
  background: color-mix(in srgb, #cf5a45 12%, var(--panel));
  color: #cf5a45;
}

.weak-mini__head h2 {
  margin: 0;
  color: var(--text);
  font-size: 16px;
  font-weight: 600;
}

.weak-mini__head p {
  margin: 2px 0 0;
  color: var(--muted);
  font-size: 12.5px;
}

.weak-mini__list {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 14px 20px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.weak-mini__item {
  display: flex;
  flex-direction: column;
  gap: 7px;
  padding: 12px 14px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--bg);
}

.weak-mini__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  font-size: 13px;
}

.weak-mini__top strong {
  overflow: hidden;
  color: var(--text);
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.weak-mini__top span {
  flex-shrink: 0;
  color: var(--muted);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.weak-mini__track {
  height: 5px;
  overflow: hidden;
  border-radius: 999px;
  background: var(--bg-secondary);
}

.weak-mini__track i {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: var(--brand);
}

.weak-mini__track i.is-warn {
  background: var(--red);
}

@media (max-width: 1020px) {
  .desk-header,
  .desk-grid {
    grid-template-columns: minmax(0, 1fr);
  }
  .quick-strip {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 760px) {
  .desk-header {
    gap: 16px;
    padding: 18px 16px;
    margin-bottom: 16px;
  }
  .quick-strip {
    gap: 10px;
    margin-bottom: 16px;
  }
  .quick-pill {
    padding: 11px 12px;
  }
  .quick-pill__arrow {
    display: none;
  }
  .desk-grid {
    gap: 16px;
  }
  .weak-mini {
    padding: 18px 16px;
  }
  .weak-mini__list {
    grid-template-columns: minmax(0, 1fr);
    gap: 10px;
  }
}
</style>
