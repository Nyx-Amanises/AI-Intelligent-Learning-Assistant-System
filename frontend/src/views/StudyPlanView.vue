<template>
  <section class="learning-page study-plan-view" aria-labelledby="study-plan-title">
    <header class="page-header">
      <div class="page-title-row">
        <PageBackButton />
        <div>
          <h1 id="study-plan-title" class="page-title">学习计划</h1>
          <p class="page-desc">
            结合考试日期、资料章节大纲与薄弱知识点，自动拆解按周/按天任务，并与首页学习日历联动打卡。
          </p>
        </div>
      </div>
      <div class="toolbar toolbar--flush">
        <el-button type="primary" @click="generateDialogVisible = true">
          <AppIcon name="plus" :size="16" />生成学习计划
        </el-button>
      </div>
    </header>

    <div v-if="loading && !plans.length" class="state-block surface" role="status">正在加载学习计划…</div>
    <EmptyState v-else-if="loadError" variant="error" title="学习计划暂时无法加载" :description="loadError">
      <el-button type="primary" @click="loadAll">重新加载</el-button>
    </EmptyState>
    <EmptyState
      v-else-if="!plans.length"
      icon="calendar"
      title="还没有个性化学习计划"
      description="设定目标考试日期与每日学习时长，AI 会自动结合你的章节大纲、薄弱知识点与错题本生成每日打卡清单。"
    >
      <el-button type="primary" @click="generateDialogVisible = true">立即生成计划</el-button>
    </EmptyState>

    <template v-else-if="detail">
      <div class="plan-switcher" role="tablist" aria-label="切换学习计划">
        <button
          v-for="item in plans"
          :key="item.id"
          type="button"
          role="tab"
          :aria-selected="selectedPlanId === item.id"
          @click="selectPlan(item.id)"
        >
          <span>{{ item.title }}</span>
          <small>{{ formatPlanStatus(item.status) }} · {{ item.progressPercent }}%</small>
        </button>
      </div>

      <section class="plan-hero surface" aria-label="当前计划概览">
        <div class="plan-hero__top">
          <div>
            <div class="plan-hero__badges">
              <span class="plan-chip plan-chip--brand">{{ formatPlanStatus(detail.plan.status) }}</span>
              <span class="plan-chip"
                >距目标日 {{ detail.plan.daysRemaining }} 天（{{ detail.plan.targetExamDate }}）</span
              >
              <span class="plan-chip">每日 {{ detail.plan.dailyMinutes }} 分钟</span>
              <GenerationModeBadge :mode="detail.plan.generationMode" />
            </div>
            <h2>{{ detail.plan.title }}</h2>
            <p v-if="detail.plan.goalDescription" class="plan-hero__goal">{{ detail.plan.goalDescription }}</p>
            <p v-if="detail.plan.strategySummary" class="plan-hero__strategy">{{ detail.plan.strategySummary }}</p>
          </div>
          <div class="plan-hero__progress">
            <strong>{{ detail.plan.progressPercent }}%</strong>
            <span>已完成 {{ detail.plan.completedTasks }} / {{ detail.plan.totalTasks }} 项</span>
            <el-button size="small" text type="danger" @click="handleDeletePlan(detail.plan.id)">删除计划</el-button>
          </div>
        </div>
        <div
          class="plan-progress-bar"
          role="progressbar"
          :aria-valuenow="detail.plan.progressPercent"
          aria-valuemin="0"
          aria-valuemax="100"
        >
          <span :style="{ width: `${detail.plan.progressPercent}%` }" />
        </div>
      </section>

      <div class="plan-week-tabs" role="tablist" aria-label="按周查看任务">
        <button
          v-for="week in detail.weeks"
          :key="week.weekNo"
          type="button"
          role="tab"
          :aria-selected="selectedWeekNo === week.weekNo"
          @click="selectedWeekNo = week.weekNo"
        >
          <strong>第 {{ week.weekNo }} 周</strong>
          <span>{{ week.theme }} · {{ week.completedTasks }}/{{ week.totalTasks }}</span>
        </button>
      </div>

      <div v-if="activeWeek" class="plan-days-grid">
        <article
          v-for="day in activeWeek.days"
          :key="day.date"
          class="plan-day-card surface"
          :class="{ 'is-today': day.date === todayDate, 'is-checked': day.checkedIn }"
        >
          <header class="plan-day-card__head">
            <div>
              <h3>
                {{ formatShortMonthDay(day.date) }}
                <small>{{ formatWeekdayShort(day.date) }}</small>
                <span v-if="day.date === todayDate" class="plan-today-tag">今天</span>
              </h3>
              <p>{{ day.completedTasks }} / {{ day.totalTasks }} 项完成 · 约 {{ day.totalMinutes }} 分钟</p>
            </div>
            <span class="plan-checkin-pill" :class="{ 'is-done': day.checkedIn }">
              {{ day.checkedIn ? '已打卡' : '待打卡' }}
            </span>
          </header>

          <ul class="plan-task-list">
            <li
              v-for="task in day.tasks"
              :key="task.id"
              class="plan-task-item"
              :class="{ 'is-completed': task.status === 'COMPLETED' }"
            >
              <button
                type="button"
                class="plan-task-check"
                :aria-label="task.status === 'COMPLETED' ? `取消打卡：${task.title}` : `完成打卡：${task.title}`"
                :aria-pressed="task.status === 'COMPLETED'"
                :disabled="togglingTaskIds.has(task.id)"
                @click="toggleTask(task)"
              >
                <AppIcon v-if="task.status === 'COMPLETED'" name="check" :size="14" />
              </button>
              <div class="plan-task-item__body">
                <div class="plan-task-item__meta">
                  <span class="plan-type-badge" :class="`plan-type-badge--${formatTaskTypeTone(task.taskType)}`">
                    {{ formatTaskTypeLabel(task.taskType) }}
                  </span>
                  <span v-if="task.knowledgePoint" class="plan-kp-badge">{{ task.knowledgePoint }}</span>
                  <span class="plan-task-mins">{{ task.estimatedMinutes }} 分钟</span>
                </div>
                <strong>{{ task.title }}</strong>
                <p v-if="task.detail">{{ task.detail }}</p>
              </div>
              <RouterLink v-if="task.targetRoute" :to="task.targetRoute" class="plan-task-go">
                {{ formatTaskActionLabel(task.taskType) }}
                <AppIcon name="arrow-right" :size="14" />
              </RouterLink>
            </li>
          </ul>
        </article>
      </div>
    </template>

    <StudyPlanGenerateDialog v-model="generateDialogVisible" :materials="materials" @generated="handlePlanGenerated" />
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  deleteStudyPlanApi,
  getStudyPlanDetailApi,
  listStudyPlansApi,
  updateStudyPlanTaskStatusApi,
  type StudyPlanDetail,
  type StudyPlanSummary,
  type StudyPlanTaskItem
} from '@/api/modules/studyPlan'
import AppIcon from '@/components/AppIcon.vue'
import PageBackButton from '@/components/layout/PageBackButton.vue'
import EmptyState from '@/components/EmptyState.vue'
import GenerationModeBadge from '@/components/GenerationModeBadge.vue'
import StudyPlanGenerateDialog from '@/components/plan/StudyPlanGenerateDialog.vue'
import {
  formatPlanStatus,
  formatShortMonthDay,
  formatTaskActionLabel,
  formatTaskTypeLabel,
  formatTaskTypeTone,
  formatWeekdayShort,
  localIsoDate
} from '@/components/plan/studyPlanHelpers'
import { useLatestRequest } from '@/composables/useLatestRequest'
import { useParsedMaterials } from '@/composables/useParsedMaterials'
import { confirmDanger } from '@/utils/confirm'
import { getErrorMessage } from '@/utils/errorMessage'

const { materials, load: loadMaterials } = useParsedMaterials()
const plans = ref<StudyPlanSummary[]>([])
const detail = ref<StudyPlanDetail | null>(null)
const selectedPlanId = ref<number | null>(null)
const selectedWeekNo = ref(1)
const loading = ref(true)
const loadError = ref('')
const generateDialogVisible = ref(false)
const togglingTaskIds = reactive(new Set<number>())
const todayDate = localIsoDate(0)

const listRequest = useLatestRequest()
const detailRequest = useLatestRequest()
let disposed = false

const activeWeek = computed(() => {
  if (!detail.value?.weeks.length) return null
  return detail.value.weeks.find((w) => w.weekNo === selectedWeekNo.value) || detail.value.weeks[0]
})

const selectDefaultWeek = (planDetail: StudyPlanDetail) => {
  const todayWeek = planDetail.weeks.find((week) => week.days.some((day) => day.date === todayDate))
  selectedWeekNo.value = todayWeek?.weekNo ?? planDetail.weeks[0]?.weekNo ?? 1
}

const loadDetail = async (planId: number) => {
  const reqId = detailRequest.begin()
  try {
    const res = await getStudyPlanDetailApi(planId)
    if (disposed || !detailRequest.isLatest(reqId)) return
    detail.value = res.data.data
    selectedPlanId.value = planId
    if (!detail.value.weeks.some((w) => w.weekNo === selectedWeekNo.value)) {
      selectDefaultWeek(detail.value)
    }
  } catch (error) {
    if (!disposed && detailRequest.isLatest(reqId)) {
      loadError.value = getErrorMessage(error, '暂时无法读取学习计划详情')
    }
  }
}

const loadAll = async () => {
  const reqId = listRequest.begin()
  loading.value = true
  loadError.value = ''
  try {
    const res = await listStudyPlansApi()
    if (disposed || !listRequest.isLatest(reqId)) return
    plans.value = res.data.data || []
    if (!plans.value.length) {
      detail.value = null
      selectedPlanId.value = null
      return
    }
    const targetId =
      selectedPlanId.value && plans.value.some((p) => p.id === selectedPlanId.value)
        ? selectedPlanId.value
        : plans.value[0].id
    await loadDetail(targetId)
    if (detail.value) selectDefaultWeek(detail.value)
  } catch (error) {
    if (!disposed && listRequest.isLatest(reqId)) {
      loadError.value = getErrorMessage(error, '暂时无法读取学习计划')
    }
  } finally {
    if (!disposed && listRequest.isLatest(reqId)) loading.value = false
  }
}

const selectPlan = async (planId: number) => {
  selectedPlanId.value = planId
  await loadDetail(planId)
  if (detail.value) selectDefaultWeek(detail.value)
}

const handlePlanGenerated = async (created: StudyPlanDetail) => {
  detail.value = created
  selectedPlanId.value = created.plan.id
  selectDefaultWeek(created)
  await loadAll()
}

const toggleTask = async (task: StudyPlanTaskItem) => {
  if (togglingTaskIds.has(task.id)) return
  const nextStatus = task.status === 'COMPLETED' ? 'PENDING' : 'COMPLETED'
  togglingTaskIds.add(task.id)
  try {
    await updateStudyPlanTaskStatusApi(task.id, nextStatus)
    ElMessage.success(nextStatus === 'COMPLETED' ? '已完成打卡，学习日历已同步更新' : '已取消该任务打卡')
    if (selectedPlanId.value) {
      await Promise.all([
        loadDetail(selectedPlanId.value),
        listStudyPlansApi().then((r) => (plans.value = r.data.data || []))
      ])
    }
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '更新打卡状态失败'))
  } finally {
    togglingTaskIds.delete(task.id)
  }
}

const handleDeletePlan = async (planId: number) => {
  const confirmed = await confirmDanger('删除后该计划及所有每日打卡任务将不可恢复，确定删除吗？')
  if (!confirmed) return
  try {
    await deleteStudyPlanApi(planId)
    ElMessage.success('学习计划已删除')
    selectedPlanId.value = null
    await loadAll()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '删除计划失败'))
  }
}

onMounted(() => {
  void Promise.all([loadAll(), loadMaterials()])
})

onUnmounted(() => {
  disposed = true
  listRequest.invalidate()
  detailRequest.invalidate()
})
</script>

<style scoped>
.plan-switcher {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 16px;
}
.plan-switcher button {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
  padding: 10px 14px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--panel);
  color: var(--text);
  font: inherit;
  text-align: left;
  cursor: pointer;
}
.plan-switcher button span {
  font-size: 14px;
  font-weight: 600;
}
.plan-switcher button small {
  color: var(--muted);
  font-size: 12px;
}
.plan-switcher button[aria-selected='true'] {
  border-color: var(--brand);
  background: var(--brand-light);
}
.plan-hero {
  padding: 22px 24px;
  border-radius: 20px;
  margin-bottom: 18px;
}
.plan-hero__top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 20px;
}
.plan-hero__badges {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
}
.plan-chip {
  display: inline-flex;
  align-items: center;
  min-height: 26px;
  padding: 0 10px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 12px;
}
.plan-chip--brand {
  background: var(--brand-light);
  color: var(--brand);
  font-weight: 600;
}
.plan-hero h2 {
  margin: 0;
  color: var(--text);
  font-size: 20px;
  font-weight: 650;
}
.plan-hero__goal {
  margin: 8px 0 0;
  color: var(--text-secondary);
  font-size: 14px;
  line-height: 1.65;
}
.plan-hero__strategy {
  margin: 10px 0 0;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--bg);
  color: var(--muted);
  font-size: 13px;
  line-height: 1.7;
}
.plan-hero__progress {
  display: flex;
  flex: 0 0 auto;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
}
.plan-hero__progress strong {
  color: var(--brand);
  font-size: 32px;
  font-weight: 700;
  line-height: 1.1;
  font-variant-numeric: tabular-nums;
}
.plan-hero__progress span {
  color: var(--muted);
  font-size: 12px;
}
.plan-progress-bar {
  height: 8px;
  margin-top: 16px;
  overflow: hidden;
  border-radius: 999px;
  background: var(--bg-secondary);
}
.plan-progress-bar > span {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: var(--brand);
  transition: width 0.25s ease;
}
.plan-week-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 16px;
}
.plan-week-tabs button {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
  padding: 10px 16px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--panel);
  color: var(--text);
  font: inherit;
  cursor: pointer;
}
.plan-week-tabs button strong {
  font-size: 14px;
}
.plan-week-tabs button span {
  color: var(--muted);
  font-size: 12px;
}
.plan-week-tabs button[aria-selected='true'] {
  border-color: var(--blue);
  background: var(--blue-soft);
  color: var(--blue);
}
.plan-days-grid {
  display: grid;
  gap: 14px;
}
.plan-day-card {
  padding: 18px 20px;
  border-radius: 16px;
  border: 1px solid var(--line);
}
.plan-day-card.is-today {
  border-color: var(--brand);
}
.plan-day-card__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--line);
}
.plan-day-card__head h3 {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 0;
  color: var(--text);
  font-size: 16px;
}
.plan-day-card__head h3 small {
  color: var(--muted);
  font-size: 13px;
  font-weight: 400;
}
.plan-day-card__head p {
  margin: 4px 0 0;
  color: var(--muted);
  font-size: 12px;
}
.plan-today-tag {
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--brand);
  color: var(--on-brand);
  font-size: 11px;
  font-weight: 600;
}
.plan-checkin-pill {
  flex-shrink: 0;
  padding: 4px 10px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--muted);
  font-size: 12px;
}
.plan-checkin-pill.is-done {
  background: var(--brand-light);
  color: var(--brand);
  font-weight: 600;
}
.plan-task-list {
  margin: 0;
  padding: 0;
  list-style: none;
}
.plan-task-item {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 14px 0;
  border-bottom: 1px solid var(--line);
}
.plan-task-item:last-child {
  padding-bottom: 2px;
  border-bottom: 0;
}
.plan-task-check {
  display: grid;
  flex: 0 0 24px;
  place-items: center;
  width: 24px;
  height: 24px;
  margin-top: 2px;
  padding: 0;
  border: 2px solid var(--line-strong);
  border-radius: 7px;
  background: transparent;
  color: var(--on-brand);
  cursor: pointer;
}
.plan-task-item.is-completed .plan-task-check {
  border-color: var(--brand);
  background: var(--brand);
}
.plan-task-item__body {
  flex: 1;
  min-width: 0;
}
.plan-task-item__meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-bottom: 6px;
}
.plan-type-badge {
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
}
.plan-type-badge--blue {
  background: var(--blue-soft);
  color: var(--blue);
}
.plan-type-badge--brand {
  background: var(--brand-light);
  color: var(--brand);
}
.plan-type-badge--danger {
  background: var(--red-soft);
  color: var(--red);
}
.plan-type-badge--warning {
  background: rgb(217 119 6 / 12%);
  color: #b45309;
}
.plan-kp-badge {
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 11px;
}
.plan-task-mins {
  color: var(--muted);
  font-size: 12px;
}
.plan-task-item__body strong {
  display: block;
  color: var(--text);
  font-size: 15px;
  font-weight: 600;
  line-height: 1.5;
}
.plan-task-item.is-completed .plan-task-item__body strong {
  color: var(--muted);
  text-decoration: line-through;
}
.plan-task-item__body p {
  margin: 4px 0 0;
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.65;
}
.plan-task-go {
  display: inline-flex;
  align-items: center;
  flex-shrink: 0;
  gap: 4px;
  min-height: 36px;
  padding: 0 12px;
  border-radius: 10px;
  background: var(--bg);
  color: var(--blue);
  font-size: 13px;
  font-weight: 500;
  text-decoration: none;
}
.plan-task-go:hover {
  background: var(--blue-soft);
}
@media (max-width: 760px) {
  .plan-hero {
    padding: 16px;
  }
  .plan-hero__top {
    flex-direction: column;
  }
  .plan-hero__progress {
    align-items: flex-start;
  }
  .plan-task-item {
    flex-wrap: wrap;
  }
  .plan-task-go {
    margin-left: 36px;
  }
}
</style>
