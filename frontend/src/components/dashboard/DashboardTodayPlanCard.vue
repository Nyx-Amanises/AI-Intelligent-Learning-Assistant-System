<template>
  <section class="today-plan-card surface" aria-labelledby="today-plan-title" :aria-busy="loading">
    <header class="today-plan-card__head">
      <div class="today-plan-card__title-wrap">
        <span class="card-icon"><RichIcon name="calendar" :size="20" tone="inherit" /></span>
        <div>
          <h2 id="today-plan-title">今日学习计划 · 日历打卡</h2>
          <p class="today-plan-card__sub">
            <template v-if="overview?.activePlan">
              {{ overview.activePlan.title }} · 距目标日 {{ overview.activePlan.daysRemaining }} 天
            </template>
            <template v-else>根据考试日期与薄弱知识点，自动拆解每日学习任务</template>
          </p>
        </div>
      </div>
      <RouterLink to="/study-plan" class="text-link">
        {{ overview?.activePlan ? '全部计划' : '生成计划' }}
        <AppIcon name="arrow-right" :size="14" />
      </RouterLink>
    </header>

    <div v-if="loading && !overview" class="today-plan-card__loading" aria-hidden="true">
      <span class="skeleton" />
      <span class="skeleton" />
    </div>
    <div v-else-if="error && !overview" class="today-plan-card__empty" role="alert">
      <p>学习计划暂时没有加载出来。</p>
      <button type="button" class="text-link" @click="emit('reload')">重新加载</button>
    </div>
    <template v-else-if="overview?.activePlan">
      <div class="today-plan-calendar" role="list" aria-label="近 7 天学习计划打卡日历">
        <div
          v-for="day in recentCalendarDays"
          :key="day.date"
          class="today-plan-calendar__day"
          :class="{ 'is-today': day.date === todayDate, 'is-checked': day.checkedIn }"
          role="listitem"
          :title="`${day.date}：完成 ${day.completedCount}/${day.plannedCount} 项`"
        >
          <small>{{ day.date === todayDate ? '今' : formatWeekdayShort(day.date).replace('周', '') }}</small>
          <span>{{ Number(day.date.slice(-2)) }}</span>
          <i v-if="day.checkedIn" aria-hidden="true" />
          <em v-else-if="day.plannedCount > 0" aria-hidden="true" />
        </div>
      </div>

      <div class="today-plan-progress">
        <div class="today-plan-card__bar">
          <span>
            今日进度 <strong>{{ overview.todayCompletedTasks }} / {{ overview.todayTotalTasks }}</strong>
          </span>
          <span class="today-plan-card__bar-meta">
            <span class="meta-inline"><RichIcon name="clock" :size="14" tone="muted" />预计 {{ overview.todayEstimatedMinutes }} 分钟</span>
            <span class="meta-inline meta-inline--brand"><RichIcon name="streak" :size="14" />连续打卡 {{ overview.streakDays }} 天</span>
          </span>
        </div>
        <div class="today-plan-progress__track" aria-hidden="true">
          <div class="today-plan-progress__fill" :style="{ width: `${progressPercent}%` }" />
        </div>
      </div>

      <ul v-if="overview.todayTasks.length" class="today-plan-card__list">
        <li
          v-for="task in overview.todayTasks.slice(0, 4)"
          :key="task.id"
          class="today-plan-card__row"
          :class="{ 'is-done': task.status === 'COMPLETED' }"
        >
          <button
            type="button"
            class="today-plan-check"
            :aria-label="task.status === 'COMPLETED' ? `取消打卡：${task.title}` : `完成打卡：${task.title}`"
            :aria-pressed="task.status === 'COMPLETED'"
            :disabled="togglingTaskId === task.id"
            @click="emit('toggle-task', task)"
          >
            <AppIcon v-if="task.status === 'COMPLETED'" name="check" :size="13" />
          </button>
          <div class="today-plan-card__text">
            <strong>{{ task.title }}</strong>
            <div class="today-plan-card__meta">
              <span class="today-plan-card__chip">{{ formatTaskTypeLabel(task.taskType) }}</span>
              <small>{{ task.estimatedMinutes }} 分钟</small>
            </div>
          </div>
          <RouterLink v-if="task.targetRoute" :to="task.targetRoute" class="today-plan-card__go">
            {{ formatTaskActionLabel(task.taskType) }}
          </RouterLink>
        </li>
      </ul>
      <p v-else class="today-plan-card__hint">今天暂无排期任务，可在学习计划页查看本周安排。</p>
    </template>
    <div v-else class="today-plan-card__empty">
      <p>设定考试日期和每日学习时长，系统将自动拆解「读章节 → 复盘错题 → 刷专项小测」每日计划。</p>
      <RouterLink to="/study-plan" class="text-link">去创建学习计划<AppIcon name="arrow-right" :size="14" /></RouterLink>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink } from 'vue-router'
import type { StudyPlanTaskItem, StudyPlanTodayOverview } from '@/api/modules/studyPlan'
import AppIcon from '@/components/AppIcon.vue'
import RichIcon from '@/components/RichIcon.vue'
import {
  formatTaskActionLabel,
  formatTaskTypeLabel,
  formatWeekdayShort,
  localIsoDate
} from '@/components/plan/studyPlanHelpers'

const props = defineProps<{
  loading: boolean
  error: boolean
  overview: StudyPlanTodayOverview | null
  togglingTaskId: number | null
}>()

const emit = defineEmits<{
  reload: []
  'toggle-task': [task: StudyPlanTaskItem]
}>()

const todayDate = localIsoDate(0)

const recentCalendarDays = computed(() => {
  const days = props.overview?.calendarDays || []
  if (days.length <= 7) return days
  const todayIndex = days.findIndex((item) => item.date === todayDate)
  if (todayIndex === -1) return days.slice(0, 7)
  const start = Math.max(0, Math.min(days.length - 7, todayIndex - 3))
  return days.slice(start, start + 7)
})

const progressPercent = computed(() => {
  const total = props.overview?.todayTotalTasks || 0
  if (!total) return 0
  return Math.min(100, Math.round(((props.overview?.todayCompletedTasks || 0) / total) * 100))
})
</script>

<style scoped>
.today-plan-card {
  display: flex;
  flex-direction: column;
  padding: 22px 24px 20px;
  border-radius: 16px;
  box-shadow: var(--shadow);
}
.today-plan-card__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}
.today-plan-card__title-wrap {
  display: flex;
  align-items: flex-start;
  gap: 11px;
  min-width: 0;
}
.card-icon {
  display: grid;
  flex: 0 0 38px;
  place-items: center;
  width: 38px;
  height: 38px;
  border-radius: 11px;
  background: color-mix(in srgb, #238697 12%, var(--panel));
  color: #238697;
}
.today-plan-card__head h2 {
  margin: 0;
  color: var(--text);
  font-size: 16px;
  font-weight: 600;
}
.today-plan-card__sub {
  margin: 2px 0 0;
  color: var(--muted);
  font-size: 12.5px;
}
.today-plan-card__head .text-link {
  display: inline-flex;
  align-items: center;
  flex-shrink: 0;
  min-height: 32px;
  color: #238697;
  font-size: 13px;
}
.today-plan-calendar {
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  gap: 6px;
  margin-top: 16px;
  padding: 10px;
  border: 1px solid color-mix(in srgb, #238697 16%, var(--line));
  border-radius: 12px;
  background: color-mix(in srgb, #238697 6%, var(--panel));
}
.today-plan-calendar__day {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 3px;
  padding: 7px 2px;
  border-radius: 9px;
}
.today-plan-calendar__day small {
  color: var(--muted);
  font-size: 11px;
}
.today-plan-calendar__day span {
  color: var(--text);
  font-size: 14px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}
.today-plan-calendar__day.is-today {
  background: var(--panel);
  box-shadow: inset 0 0 0 1px #238697;
}
.today-plan-calendar__day.is-today small,
.today-plan-calendar__day.is-today span {
  color: #238697;
}
.today-plan-calendar__day i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #238697;
}
.today-plan-calendar__day em {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--line-strong);
}
.today-plan-progress {
  margin-top: 16px;
}
.today-plan-card__bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 6px 12px;
  margin-bottom: 8px;
  color: var(--text-secondary);
  font-size: 12.5px;
  font-variant-numeric: tabular-nums;
}
.today-plan-card__bar strong {
  color: var(--brand);
  font-weight: 600;
}
.today-plan-card__bar-meta {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
}
.meta-inline {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--muted);
}
.meta-inline--brand {
  color: var(--brand);
  font-weight: 500;
}
.today-plan-progress__track {
  height: 6px;
  overflow: hidden;
  border-radius: 999px;
  background: var(--bg-secondary);
}
.today-plan-progress__fill {
  height: 100%;
  border-radius: inherit;
  background: var(--brand);
  transition: width 0.35s var(--ease-out);
}
.today-plan-card__list {
  margin: 14px 0 0;
  padding: 0;
  list-style: none;
}
.today-plan-card__row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 11px 6px;
  border-top: 1px solid var(--line-subtle, var(--line));
  border-radius: 10px;
}
.today-plan-card__row:first-child {
  border-top-color: var(--line);
}
.today-plan-card__row:hover {
  background: var(--panel-hover);
}
.today-plan-check {
  display: grid;
  flex: 0 0 21px;
  place-items: center;
  width: 21px;
  height: 21px;
  padding: 0;
  border: 1.5px solid var(--line-strong);
  border-radius: 6px;
  background: var(--panel);
  color: var(--on-brand);
  cursor: pointer;
}
.today-plan-card__row.is-done .today-plan-check {
  border-color: var(--brand);
  background: var(--brand);
}
.today-plan-card__text {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
  gap: 3px;
}
.today-plan-card__text strong {
  overflow: hidden;
  color: var(--text);
  font-size: 14px;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.today-plan-card__row.is-done .today-plan-card__text strong {
  color: var(--muted);
  text-decoration: line-through;
}
.today-plan-card__meta {
  display: flex;
  align-items: center;
  gap: 8px;
}
.today-plan-card__chip {
  padding: 1px 7px;
  border-radius: 6px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 11px;
  font-weight: 500;
}
.today-plan-card__text small {
  color: var(--muted);
  font-size: 12px;
}
.today-plan-card__go {
  flex-shrink: 0;
  padding: 5px 12px;
  border: 1px solid var(--line-strong);
  border-radius: 9px;
  background: linear-gradient(180deg, var(--panel) 0%, var(--panel-hover) 100%);
  color: var(--brand);
  font-size: 12px;
  font-weight: 600;
  text-decoration: none;
  box-shadow: var(--shadow-sm);
}
.today-plan-card__go:hover {
  border-color: var(--brand);
  background: var(--brand-light);
}
.today-plan-card__empty,
.today-plan-card__hint {
  margin-top: 14px;
  padding: 14px 16px;
  border-radius: 12px;
  background: color-mix(in srgb, #238697 6.5%, var(--panel));
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.7;
}
.today-plan-card__empty p {
  margin: 0 0 10px;
}
.today-plan-card__empty .text-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 5px 12px;
  border-radius: 999px;
  background: var(--panel);
  color: #238697;
  font-weight: 600;
  box-shadow: var(--shadow-sm);
}
.today-plan-card__loading {
  display: grid;
  gap: 10px;
  margin-top: 14px;
}
.today-plan-card__loading span {
  height: 44px;
  border-radius: 10px;
}
@media (max-width: 760px) {
  .today-plan-card {
    padding: 18px 16px;
  }
}
</style>
