<template>
  <section class="checkin-card surface" aria-labelledby="checkin-card-title" :aria-busy="loading">
    <header class="checkin-card__head">
      <h2 id="checkin-card-title" class="visually-hidden">学习打卡日历</h2>
      <div v-if="overview" class="checkin-month-nav" aria-label="切换月份">
        <button
          type="button"
          class="checkin-month-btn"
          aria-label="上个月"
          :disabled="activeMonth <= '2000-01'"
          @click="changeMonth(-1)"
        >
          <AppIcon name="chevron-right" :size="16" class="is-flipped" />
        </button>
        <span class="checkin-month-label">{{ monthLabel }}</span>
        <button
          type="button"
          class="checkin-month-btn"
          aria-label="下个月"
          :disabled="activeMonth >= currentMonth"
          @click="changeMonth(1)"
        >
          <AppIcon name="chevron-right" :size="16" />
        </button>
      </div>

      <button
        v-if="overview"
        type="button"
        class="checkin-cta-btn"
        :class="{ 'is-done': overview.checkedInToday }"
        :disabled="submitting || overview.checkedInToday"
        @click="handleCheckinClick"
      >
        <AppIcon v-if="overview.checkedInToday" name="check" :size="14" />
        <span>{{ submitting ? '打卡中…' : overview.checkedInToday ? '已打卡' : '打卡' }}</span>
      </button>
    </header>

    <div v-if="loading && !overview" class="checkin-card__skeleton" aria-hidden="true">
      <span class="skeleton" />
      <span class="skeleton" />
      <span class="skeleton" />
    </div>

    <div v-else-if="error && !overview" class="checkin-card__error" role="alert">
      <span>打卡数据暂时未能加载。</span>
      <button type="button" class="text-link" @click="emit('reload')">重新加载</button>
    </div>

    <template v-else-if="overview">
      <div class="checkin-card__calendar">
        <StudyCalendarDates
          density="month"
          :today="overview.today"
          :cells="monthCells"
          :selected-date="selectedDate || undefined"
          @select="selectedDate = $event"
        />
      </div>

      <p class="checkin-card__selected" aria-live="polite">
        {{ selectedDateSummary }}
      </p>

      <footer class="checkin-card__footer">
        <dl class="checkin-summary-grid" aria-label="学习打卡概览">
          <div>
            <dt>本月学习</dt>
            <dd>
              <strong>{{ monthCount }}</strong>
              <span>天</span>
            </dd>
          </div>
          <div>
            <dt>连续打卡</dt>
            <dd>
              <strong>{{ overview.currentStreak }}</strong>
              <span>天</span>
            </dd>
          </div>
        </dl>
        <p class="checkin-card__legend">
          <i aria-hidden="true" />
          <span>橙点标记已打卡的日期</span>
        </p>
      </footer>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { DailyCheckinDay, DailyCheckinOverview, DailyCheckinPayload } from '@/api/modules/checkin'
import AppIcon from '@/components/AppIcon.vue'
import StudyCalendarDates from '@/components/StudyCalendarDates.vue'
import { calendarMonthDates, shiftYearMonth } from '@/utils/studyCalendar'

const props = defineProps<{
  loading: boolean
  error: boolean
  submitting: boolean
  overview: DailyCheckinOverview | null
}>()

const emit = defineEmits<{
  reload: []
  checkin: [payload: DailyCheckinPayload]
}>()

const selectedDate = ref<string | null>(null)
const activeMonth = ref('')

watch(
  () => props.overview,
  (next, previous) => {
    if (!next) return
    if (next.today !== previous?.today) {
      selectedDate.value = next.today
      activeMonth.value = next.today.slice(0, 7)
    } else if (!activeMonth.value) {
      activeMonth.value = next.today.slice(0, 7)
    }
  },
  { immediate: true }
)

const currentMonth = computed(() => props.overview?.today.slice(0, 7) || '')
const monthLabel = computed(() => {
  if (!activeMonth.value) return ''
  const [y, m] = activeMonth.value.split('-')
  return `${Number(y)}年${Number(m)}月`
})

const recordsByDate = computed(() => {
  const map = new Map<string, DailyCheckinDay>()
  for (const day of props.overview?.checkinDays || []) {
    map.set(day.date, day)
  }
  for (const day of props.overview?.recentDays || []) {
    map.set(day.date, day)
  }
  return map
})

const formatShortDate = (date: string) => {
  const [, m, d] = date.split('-')
  return `${Number(m)} 月 ${Number(d)} 日`
}

const dayTooltip = (day: DailyCheckinDay) => (day.checkedIn ? `${day.date} · 已打卡` : `${day.date} · 未打卡`)

const monthCells = computed(() => {
  const today = props.overview?.today
  if (!today || !activeMonth.value) return []
  return calendarMonthDates(activeMonth.value).map((date) => {
    if (!date) return { date: '', label: '', marked: false }
    const day = recordsByDate.value.get(date)
    const checked = Boolean(day?.checkedIn) || (date === today && Boolean(props.overview?.checkedInToday))
    const label = day ? dayTooltip(day) : `${date} · ${checked ? '已打卡' : '未打卡'}`
    return { date, marked: checked, label }
  })
})

const monthCount = computed(() => monthCells.value.filter((cell) => cell.marked).length)

const selectedDateSummary = computed(() => {
  const target = selectedDate.value || props.overview?.today
  if (!target) return ''
  const day = recordsByDate.value.get(target)
  const checked = Boolean(day?.checkedIn) || (target === props.overview?.today && Boolean(props.overview?.checkedInToday))
  return `${formatShortDate(target)} · ${checked ? '已打卡' : '未打卡'}`
})

const changeMonth = (delta: number) => {
  if (!activeMonth.value || !currentMonth.value) return
  const next = shiftYearMonth(activeMonth.value, delta)
  if (next > currentMonth.value || next < '2000-01') return
  activeMonth.value = next
}

const handleCheckinClick = () => {
  if (!props.overview || props.submitting || props.overview.checkedInToday) return
  emit('checkin', {})
}
</script>

<style scoped>
.checkin-card {
  --calendar-accent: #f97316;
  --calendar-accent-soft: color-mix(in srgb, #f97316 12%, var(--panel));
  --calendar-accent-ring: color-mix(in srgb, #f97316 48%, var(--line));
  display: flex;
  flex-direction: column;
  height: 100%;
  padding: 20px 24px 18px;
  border-radius: 16px;
  background: var(--panel);
  box-shadow: var(--shadow);
}

.checkin-card__head {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 36px;
  padding-bottom: 14px;
  border-bottom: 1px solid var(--line-subtle);
}

.checkin-month-nav {
  display: inline-flex;
  align-items: center;
  gap: 20px;
}

.checkin-month-btn {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  padding: 0;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.checkin-month-btn:hover:not(:disabled) {
  background: var(--bg-secondary);
  color: var(--nav-active, #1677ff);
}

.checkin-month-btn:disabled {
  color: var(--line-strong);
  cursor: default;
}

.checkin-month-btn .is-flipped {
  transform: rotate(180deg);
}

.checkin-month-label {
  min-width: 96px;
  color: var(--text);
  font-size: 16px;
  font-weight: 600;
  text-align: center;
  font-variant-numeric: tabular-nums;
}

.checkin-cta-btn {
  position: absolute;
  right: 0;
  top: 2px;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 32px;
  padding: 0 14px;
  border: 0;
  border-radius: 999px;
  background: #f97316;
  color: #ffffff;
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  white-space: nowrap;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    transform var(--duration-fast) ease,
    opacity var(--duration-fast) ease;
}

.checkin-cta-btn:hover:not(:disabled) {
  background: #ea580c;
}

.checkin-cta-btn:active:not(:disabled) {
  transform: scale(0.96);
}

.checkin-cta-btn.is-done {
  background: color-mix(in srgb, #f97316 12%, var(--panel));
  color: #ea580c;
  cursor: default;
}

.checkin-cta-btn:disabled:not(.is-done) {
  opacity: 0.65;
  cursor: wait;
}

.checkin-card__calendar {
  flex: 1 0 auto;
}

.checkin-card__selected {
  margin: 10px 0 0;
  color: var(--muted);
  font-size: 12.5px;
  text-align: center;
  font-variant-numeric: tabular-nums;
}

.checkin-card__footer {
  margin-top: 14px;
  padding-top: 14px;
  border-top: 1px solid var(--line-subtle);
}

.checkin-summary-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
  margin: 0;
}

.checkin-summary-grid dt {
  color: var(--muted);
  font-size: 12.5px;
}

.checkin-summary-grid dd {
  display: flex;
  align-items: baseline;
  gap: 5px;
  margin: 4px 0 0;
  color: var(--text);
  font-variant-numeric: tabular-nums;
}

.checkin-summary-grid dd strong {
  font-size: 24px;
  font-weight: 700;
  line-height: 1.2;
}

.checkin-summary-grid dd span {
  color: var(--muted);
  font-size: 12.5px;
}

.checkin-card__legend {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  margin: 12px 0 0;
  color: var(--muted);
  font-size: 12px;
}

.checkin-card__legend i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #f97316;
}

.checkin-card__skeleton {
  display: grid;
  gap: 10px;
  margin-top: 16px;
}

.checkin-card__skeleton span {
  height: 52px;
  border-radius: 10px;
}

.checkin-card__error {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 16px;
  color: var(--muted);
  font-size: 13px;
}

@media (max-width: 760px) {
  .checkin-card {
    padding: 18px 16px;
  }
  .checkin-card__head {
    justify-content: space-between;
  }
  .checkin-cta-btn {
    position: static;
  }
}
</style>
