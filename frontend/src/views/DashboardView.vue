<template>
  <div class="home">
    <!-- 顶部书案导览：时段问候、动态摘要、主行动与内嵌 AI 提问 -->
    <section class="desk-header" aria-labelledby="desk-greeting-title">
      <div class="desk-header__intro">
        <div class="desk-date">
          <span class="desk-date__dot" aria-hidden="true" />
          <span>{{ todayLabel }}</span>
        </div>
        <h1 id="desk-greeting-title" class="desk-greeting">{{ greetingText }}</h1>
        <p class="desk-summary">
          <template v-if="planOverview?.activePlan">
            距「{{ planOverview.activePlan.title }}」目标日还有
            <strong>{{ planOverview.activePlan.daysRemaining }} 天</strong>，今日余
            <strong>{{ remainingPlanTasks }}</strong> 项学习计划与
            <span :class="{ 'num-warn': dueReviewCount > 0 }">{{ dueReviewCount }}</span> 项待复习。
          </template>
          <template v-else-if="dueReviewCount > 0 || materialTotal > 0">
            资料库当前共有 <strong>{{ materialTotal }}</strong> 份资料，今日有
            <span :class="{ 'num-warn': dueReviewCount > 0 }">{{ dueReviewCount }}</span> 项待复习内容等待巩固。
          </template>
          <template v-else>导入学习资料，即可开始 RAG 溯源问答、智能出题与艾宾浩斯复习。</template>
        </p>
      </div>

      <div class="desk-controls">
        <div class="desk-actions">
          <button type="button" class="btn-primary" :disabled="continueLoading" @click="startLearning">
            <span>{{ primaryActionTitle }}</span>
            <span v-if="primaryActionMeta" class="btn-primary__meta">{{ primaryActionMeta }}</span>
          </button>
          <RouterLink :to="{ path: '/review', query: { from: 'home' } }" class="btn-quiet">
            <span>今日复习</span>
            <span class="badge-count" :class="{ 'is-warn': dueReviewCount > 0 }">
              {{ reviewState.loaded && !reviewState.error ? dueReviewCount : wrongState.loaded ? wrongCount : '—' }}
            </span>
          </RouterLink>
        </div>

        <form class="ask-bar" @submit.prevent="submitInlineAsk">
          <AppIcon name="spark" :size="16" class="ask-bar__icon" />
          <input
            v-model="inlineQuestion"
            type="text"
            :placeholder="`向${ASSISTANT_NAME}提问，如：对比两个核心概念的异同`"
            :aria-label="`向${ASSISTANT_NAME}提问`"
          />
          <button type="submit" class="ask-bar__btn">问 {{ ASSISTANT_NAME }}</button>
        </form>
      </div>
    </section>

    <!-- 非对称双栏学习工作台 -->
    <div class="desk-grid">
      <div class="desk-col">
        <DashboardTodayPlanCard
          class="reveal"
          style="--i: 0"
          :loading="planState.loading"
          :error="planState.error"
          :overview="planOverview"
          :toggling-task-id="togglingPlanTaskId"
          @reload="loadPlanOverview"
          @toggle-task="handleTogglePlanTask"
        />
        <DashboardTodayReviewCard
          class="reveal"
          style="--i: 1"
          :loading="reviewState.loading"
          :error="reviewState.error"
          :overview="reviewOverview"
          @reload="loadReviewOverview"
        />
      </div>

      <div class="desk-col">
        <DashboardWeekCard
          class="reveal"
          style="--i: 1"
          :loading="weekState.loading"
          :error="weekState.error"
          :points="weekPoints"
          :accuracy-rate="week?.averageAccuracyRate || 0"
          :study-seconds="week?.totalStudySeconds || 0"
          :attempts="week?.totalQuestionAttempts || 0"
          @reload="loadWeek"
        />
        <DashboardRecentCard
          class="reveal"
          style="--i: 2"
          :loading="materialsState.loading"
          :error="materialsState.error"
          :materials="materials"
          :total="materialTotal"
          @reload="loadMaterials"
        />
        <section v-if="weakPoints.length" class="weak-mini surface reveal" style="--i: 3" aria-labelledby="weak-mini-title">
          <header class="weak-mini__head">
            <div>
              <h2 id="weak-mini-title">近期薄弱知识点</h2>
              <p>根据练习作答掌握度自动排序</p>
            </div>
            <RouterLink to="/mastery" class="text-link">去强化</RouterLink>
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
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { RouterLink, useRouter } from 'vue-router'
import { getKnowledgeMasteryOverviewApi, type KnowledgeMasteryItem } from '@/api/modules/knowledgeMastery'
import { getMaterialPageApi, type MaterialPageItem } from '@/api/modules/material'
import { getLearningAnalyticsOverviewApi, type LearningAnalyticsOverviewPayload } from '@/api/modules/learningAnalytics'
import { getPracticeDetailApi } from '@/api/modules/practice'
import { getReviewTodayApi, type ReviewTodayOverview } from '@/api/modules/review'
import {
  getStudyPlanTodayApi,
  updateStudyPlanTaskStatusApi,
  type StudyPlanTaskItem,
  type StudyPlanTodayOverview
} from '@/api/modules/studyPlan'
import { getWrongQuestionPageApi } from '@/api/modules/wrongQuestion'
import AppIcon from '@/components/AppIcon.vue'
import type { ContinuePractice } from '@/components/dashboard/DashboardContinueCard.vue'
import DashboardRecentCard from '@/components/dashboard/DashboardRecentCard.vue'
import DashboardTodayPlanCard from '@/components/dashboard/DashboardTodayPlanCard.vue'
import DashboardTodayReviewCard from '@/components/dashboard/DashboardTodayReviewCard.vue'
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

const reviewOverview = ref<ReviewTodayOverview | null>(null)
const reviewState = useSection()
const loadReviewOverview = () =>
  run(
    reviewState,
    () => getReviewTodayApi(4),
    (res) => {
      reviewOverview.value = res.data.data
    }
  )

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

// 未交卷的练习只保存在本机草稿里（练习记录接口只返回已提交的练习）。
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
const dueReviewCount = computed(() => reviewOverview.value?.dueCount ?? 0)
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
    loadMaterials(),
    loadDraft(),
    loadWeek(),
    loadWrongCount(),
    loadReviewOverview(),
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
  max-width: 1180px;
  margin: 0 auto;
}

/* 顶部书案导览 */
.desk-header {
  position: relative;
  display: grid;
  grid-template-columns: minmax(0, 1.15fr) minmax(0, 1fr);
  align-items: end;
  gap: 24px 28px;
  padding-bottom: 24px;
  margin-bottom: 24px;
  border-bottom: 1px solid var(--line);
}

.desk-header::after {
  position: absolute;
  bottom: -1px;
  left: 0;
  width: 80px;
  height: 2px;
  background: var(--brand);
  content: '';
}

.desk-date {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 6px;
  color: var(--muted);
  font-size: 13px;
}

.desk-date__dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--brand);
}

.desk-greeting {
  margin: 0;
  color: var(--text);
  font-family: var(--font-serif);
  font-size: clamp(24px, 2.5vw, 30px);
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
  color: var(--brand);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.desk-summary .num-warn {
  color: var(--red);
  font-weight: 600;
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

.btn-primary {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  height: 44px;
  padding: 0 18px;
  border: 1px solid var(--brand);
  border-radius: 12px;
  background: var(--brand);
  color: var(--on-brand);
  font: inherit;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease,
    transform var(--duration-fast) ease;
}

.btn-primary:hover:not(:disabled) {
  background: var(--brand-hover);
  border-color: var(--brand-hover);
}

.btn-primary:active:not(:disabled) {
  transform: scale(0.99);
}

.btn-primary:disabled {
  cursor: wait;
  opacity: 0.72;
}

.btn-primary__meta {
  padding: 2px 8px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--on-brand) 18%, transparent);
  font-size: 12px;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}

.btn-quiet {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 44px;
  padding: 0 16px;
  border: 1px solid var(--line-strong);
  border-radius: 12px;
  background: var(--panel);
  color: var(--text);
  font-size: 14px;
  font-weight: 500;
  text-decoration: none;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease;
}

.btn-quiet:hover {
  border-color: var(--brand);
  background: var(--brand-light);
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
  background: var(--red-soft);
  color: var(--red);
}

.ask-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 44px;
  padding: 4px 5px 4px 14px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--panel);
  transition:
    border-color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease;
}

.ask-bar:focus-within {
  border-color: var(--brand);
  box-shadow: 0 0 0 3px var(--brand-soft);
}

.ask-bar__icon {
  flex-shrink: 0;
  color: var(--brand);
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
  height: 34px;
  padding: 0 13px;
  border: 0;
  border-radius: 8px;
  background: var(--brand-light);
  color: var(--brand);
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  white-space: nowrap;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.ask-bar__btn:hover {
  background: var(--brand);
  color: var(--on-brand);
}

/* 非对称双栏 */
.desk-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.18fr) minmax(0, 0.82fr);
  align-items: start;
  gap: 22px;
}

.desk-col {
  display: flex;
  flex-direction: column;
  gap: 22px;
  min-width: 0;
}

/* 右侧紧凑薄弱知识点卡片 */
.weak-mini {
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

.weak-mini__head h2 {
  margin: 0;
  color: var(--text);
  font-size: 16px;
  font-weight: 600;
}

.weak-mini__head p {
  margin: 3px 0 0;
  color: var(--muted);
  font-size: 12.5px;
}

.weak-mini__list {
  display: flex;
  flex-direction: column;
  gap: 11px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.weak-mini__item {
  display: flex;
  flex-direction: column;
  gap: 5px;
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
}

@media (max-width: 760px) {
  .desk-header {
    gap: 16px;
    padding-bottom: 18px;
    margin-bottom: 16px;
  }
  .desk-grid,
  .desk-col {
    gap: 16px;
  }
  .weak-mini {
    padding: 18px 16px;
  }
}
</style>
