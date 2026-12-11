<template>
  <section class="checkin-card surface" aria-labelledby="checkin-card-title" :aria-busy="loading">
    <header class="checkin-card__head">
      <div class="checkin-card__title-wrap">
        <span class="card-icon" aria-hidden="true">
          <RichIcon name="checkin" :size="20" tone="inherit" />
        </span>
        <div>
          <h2 id="checkin-card-title">学习日历</h2>
          <p v-if="overview" class="checkin-card__sub">
            本月已打卡 <strong>{{ monthCount }}</strong> 天 · 连续 <strong>{{ overview.currentStreak }}</strong> 天
          </p>
          <p v-else class="checkin-card__sub">每日学习打卡与专注足迹</p>
        </div>
      </div>

      <div v-if="overview" class="checkin-card__controls">
        <div class="checkin-month-nav" aria-label="切换月份">
          <button
            type="button"
            class="checkin-month-btn"
            aria-label="上个月"
            :disabled="activeMonth <= '2000-01'"
            @click="changeMonth(-1)"
          >
            <AppIcon name="chevron-right" :size="14" class="is-flipped" />
          </button>
          <span class="checkin-month-label">{{ monthLabel }}</span>
          <button
            type="button"
            class="checkin-month-btn"
            aria-label="下个月"
            :disabled="activeMonth >= currentMonth"
            @click="changeMonth(1)"
          >
            <AppIcon name="chevron-right" :size="14" />
          </button>
        </div>

        <button
          type="button"
          class="checkin-cta-btn"
          :class="{ 'is-done': overview.checkedInToday }"
          aria-controls="home-checkin-details"
          :aria-expanded="Boolean(selectedDate)"
          @click="toggleTodayCheckin"
        >
          <RichIcon name="checkin" :size="15" tone="inherit" />
          <span>{{ overview.checkedInToday ? '已打卡' : '今日打卡' }}</span>
        </button>
      </div>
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

      <div v-show="selectedDate" id="home-checkin-details" class="checkin-details">
        <section v-if="selectedDate && selectedDate !== overview.today" class="checkin-history-day" aria-live="polite">
          <p>{{ selectedDay ? dayTooltip(selectedDay) : `${selectedDate} · 未打卡` }}</p>
          <button type="button" class="text-link" @click="jumpToToday">查看今日打卡</button>
        </section>

        <div v-else-if="overview.checkedInToday && !editing" class="checkin-done-bar">
          <div class="checkin-done-bar__info">
            <span class="checkin-done-bar__badge">
              <RichIcon name="checkin" :size="13" tone="inherit" />
              今日已打卡
            </span>
            <span v-if="overview.todayMoodTag" class="checkin-done-bar__mood">{{ overview.todayMoodTag }}</span>
            <span v-if="todayTimeText" class="checkin-done-bar__time">{{ todayTimeText }}</span>
            <p v-if="overview.todayStudyNote" class="checkin-done-bar__note">{{ overview.todayStudyNote }}</p>
          </div>
          <button type="button" class="checkin-edit-btn" @click="startEdit">编辑心得</button>
        </div>

        <form v-else class="checkin-form" @submit.prevent="submit">
          <div class="checkin-moods" role="radiogroup" aria-label="今日学习状态">
            <button
              v-for="mood in MOOD_OPTIONS"
              :key="mood"
              type="button"
              class="checkin-mood-pill"
              :class="{ 'is-active': selectedMood === mood }"
              :aria-checked="selectedMood === mood"
              :disabled="submitting"
              role="radio"
              @click="selectedMood = mood"
            >
              {{ mood }}
            </button>
          </div>
          <div class="checkin-form__row">
            <input
              v-model="noteDraft"
              type="text"
              maxlength="200"
              placeholder="写一句今天的学习目标或打卡心得（选填）…"
              aria-label="今日打卡心得"
              :disabled="submitting"
            />
            <button
              v-if="editing"
              type="button"
              class="checkin-cancel-btn"
              :disabled="submitting"
              @click="editing = false"
            >
              取消
            </button>
            <button type="submit" class="checkin-submit-btn" :disabled="submitting">
              <RichIcon name="checkin" :size="15" tone="inherit" />
              <span>{{ submitting ? '打卡中…' : overview.checkedInToday ? '保存心得' : '立即打卡' }}</span>
            </button>
          </div>
        </form>

        <details class="checkin-history">
          <summary>打卡记录与统计</summary>
          <dl class="checkin-card__metrics" aria-label="打卡统计">
            <div>
              <dt>连续</dt>
              <dd>
                <strong>{{ overview.currentStreak }}</strong> 天
              </dd>
            </div>
            <div>
              <dt>最长</dt>
              <dd>
                <strong>{{ overview.longestStreak }}</strong> 天
              </dd>
            </div>
            <div>
              <dt>累计</dt>
              <dd>
                <strong>{{ overview.totalDays }}</strong> 天
              </dd>
            </div>
          </dl>
          <p v-if="overview.milestoneLabel" class="checkin-history__milestone">{{ overview.milestoneLabel }}</p>
          <ol aria-label="近 14 天学习打卡记录">
            <li v-for="day in overview.recentDays" :key="day.date">
              <time :datetime="day.date">{{ day.date }}</time>
              <span>{{
                day.checkedIn ? [day.moodTag || '已打卡', day.studyNote].filter(Boolean).join(' · ') : '未打卡'
              }}</span>
            </li>
          </ol>
        </details>
      </div>

      <footer v-if="!selectedDate" class="checkin-card__footer">
        <div class="checkin-footer-stats" aria-label="打卡统计概览">
          <span>累计 <strong>{{ overview.totalDays }}</strong> 天</span>
          <i aria-hidden="true" />
          <span>最长 <strong>{{ overview.longestStreak }}</strong> 天</span>
          <template v-if="overview.milestoneLabel">
            <i aria-hidden="true" />
            <span class="checkin-footer-milestone">{{ overview.milestoneLabel }}</span>
          </template>
        </div>
        <button type="button" class="checkin-footer-trigger" @click="toggleTodayCheckin">
          {{ overview.checkedInToday ? '查看心得' : '写今日心得' }}
        </button>
      </footer>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { DailyCheckinDay, DailyCheckinOverview, DailyCheckinPayload } from '@/api/modules/checkin'
import AppIcon from '@/components/AppIcon.vue'
import RichIcon from '@/components/RichIcon.vue'
import StudyCalendarDates from '@/components/StudyCalendarDates.vue'
import { calendarMonthDates, shiftYearMonth } from '@/utils/studyCalendar'

const MOOD_OPTIONS = ['专注', '复习', '刷题', '整理'] as const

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

const selectedMood = ref<string>('专注')
const noteDraft = ref('')
const editing = ref(false)
const selectedDate = ref<string | null>(null)
const activeMonth = ref('')

watch(
  () => props.overview,
  (next, previous) => {
    if (!next) return
    if (next.today !== previous?.today) {
      selectedDate.value = null
      activeMonth.value = next.today.slice(0, 7)
    } else if (!activeMonth.value) {
      activeMonth.value = next.today.slice(0, 7)
    }
    selectedMood.value = next.todayMoodTag || '专注'
    noteDraft.value = next.todayStudyNote || ''
    editing.value = false
  },
  { immediate: true }
)

const currentMonth = computed(() => props.overview?.today.slice(0, 7) || '')
const monthLabel = computed(() => {
  if (!activeMonth.value) return ''
  const [y, m] = activeMonth.value.split('-')
  return `${Number(y)}年${Number(m)}月`
})

const todayTimeText = computed(() => {
  const raw = props.overview?.todayCheckinTime
  if (!raw) return ''
  const match = raw.match(/(\d{2}:\d{2})/)
  return match ? match[1] : ''
})

const dayTooltip = (day: DailyCheckinDay) => {
  if (!day.checkedIn) return `${day.date} · 未打卡`
  const parts = [`${day.date} · 已打卡`]
  if (day.moodTag) parts.push(day.moodTag)
  if (day.studyNote) parts.push(day.studyNote)
  return parts.join(' · ')
}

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

const selectedDay = computed(() => recordsByDate.value.get(selectedDate.value || ''))

const monthCells = computed(() => {
  const today = props.overview?.today
  if (!today || !activeMonth.value) return []
  return calendarMonthDates(activeMonth.value).map((date) => {
    if (!date) return { date: '', label: '', marked: false }
    const day = recordsByDate.value.get(date)
    const label = day ? dayTooltip(day) : `${date} · 未打卡`
    return { date, marked: Boolean(day?.checkedIn), label: date === today ? `今日打卡 · ${label}` : label }
  })
})

const monthCount = computed(() => monthCells.value.filter((cell) => cell.marked).length)

const changeMonth = (delta: number) => {
  if (!activeMonth.value || !currentMonth.value) return
  const next = shiftYearMonth(activeMonth.value, delta)
  if (next > currentMonth.value || next < '2000-01') return
  activeMonth.value = next
}

const jumpToToday = () => {
  if (!props.overview) return
  activeMonth.value = props.overview.today.slice(0, 7)
  selectedDate.value = props.overview.today
}

const toggleTodayCheckin = () => {
  if (!props.overview) return
  if (selectedDate.value === props.overview.today) {
    selectedDate.value = null
    return
  }
  jumpToToday()
}

const startEdit = () => {
  selectedMood.value = props.overview?.todayMoodTag || '专注'
  noteDraft.value = props.overview?.todayStudyNote || ''
  editing.value = true
}

const submit = () => {
  if (props.submitting) return
  emit('checkin', {
    moodTag: selectedMood.value,
    studyNote: noteDraft.value.trim() || undefined
  })
}
</script>

<style scoped>
.checkin-card {
  --calendar-accent: #208b78;
  --calendar-accent-soft: color-mix(in srgb, #208b78 12%, var(--panel));
  --calendar-accent-ring: color-mix(in srgb, #208b78 46%, var(--line));
  display: flex;
  flex-direction: column;
  height: 100%;
  padding: 22px 24px 20px;
  border-radius: 16px;
  background: var(--panel);
  box-shadow: var(--shadow);
}

.checkin-card__head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px 12px;
}

.checkin-card__title-wrap {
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
  background: color-mix(in srgb, #208b78 12%, var(--panel));
  color: #208b78;
}

.checkin-card__head h2 {
  margin: 0;
  color: var(--text);
  font-size: 16px;
  font-weight: 600;
}

.checkin-card__sub {
  margin: 2px 0 0;
  color: var(--muted);
  font-size: 12.5px;
  font-variant-numeric: tabular-nums;
}

.checkin-card__sub strong {
  color: #208b78;
  font-weight: 600;
}

.checkin-card__controls {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  margin-left: auto;
}

.checkin-month-nav {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  height: 32px;
  padding: 0 4px;
  border: 1px solid var(--line);
  border-radius: 9px;
  background: var(--bg);
}

.checkin-month-btn {
  display: grid;
  place-items: center;
  width: 24px;
  height: 24px;
  padding: 0;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
}

.checkin-month-btn:hover:not(:disabled) {
  background: var(--panel);
  color: var(--text);
}

.checkin-month-btn:disabled {
  color: var(--line-strong);
  cursor: default;
}

.checkin-month-btn .is-flipped {
  transform: rotate(180deg);
}

.checkin-month-label {
  min-width: 74px;
  color: var(--text);
  font-size: 12.5px;
  font-weight: 600;
  text-align: center;
  font-variant-numeric: tabular-nums;
}

.checkin-cta-btn {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 32px;
  padding: 0 11px;
  border: 1px solid color-mix(in srgb, #208b78 36%, var(--line));
  border-radius: 9px;
  background: color-mix(in srgb, #208b78 10%, var(--panel));
  color: #1c7c6b;
  font: inherit;
  font-size: 12.5px;
  font-weight: 600;
  white-space: nowrap;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease;
}

.checkin-cta-btn:hover {
  border-color: #208b78;
  background: color-mix(in srgb, #208b78 16%, var(--panel));
}

.checkin-cta-btn.is-done {
  border-color: var(--line);
  background: var(--bg);
  color: var(--text-secondary);
}

.checkin-cta-btn.is-done:hover {
  border-color: var(--line-strong);
  color: var(--text);
}

.checkin-card__calendar {
  flex: 1 0 auto;
}

.checkin-card__footer {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px 12px;
  margin-top: auto;
  padding-top: 12px;
  border-top: 1px solid var(--line);
}

.checkin-footer-stats {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  color: var(--muted);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.checkin-footer-stats strong {
  color: var(--text);
  font-weight: 600;
}

.checkin-footer-stats i {
  width: 3px;
  height: 3px;
  border-radius: 50%;
  background: var(--line-strong);
}

.checkin-footer-milestone {
  color: #208b78;
  font-weight: 500;
}

.checkin-footer-trigger {
  padding: 0;
  border: 0;
  background: transparent;
  color: #208b78;
  font: inherit;
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
}

.checkin-footer-trigger:hover {
  text-decoration: underline;
  text-underline-offset: 3px;
}

.checkin-details {
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px solid var(--line);
}

.checkin-history-day {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: 6px 14px;
  font-size: 13px;
}

.checkin-history-day p {
  margin: 0;
  overflow-wrap: anywhere;
}

.checkin-history {
  margin-top: 12px;
  color: var(--muted);
  font-size: 12px;
}

.checkin-history summary {
  width: fit-content;
  cursor: pointer;
}

.checkin-card__metrics,
.checkin-card__metrics > div {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 5px;
}

.checkin-card__metrics {
  gap: 8px 18px;
  margin: 10px 0 0;
}

.checkin-card__metrics dd {
  margin: 0;
  color: var(--text);
}

.checkin-history__milestone {
  margin: 6px 0 0;
}

.checkin-history ol {
  display: grid;
  gap: 6px;
  max-height: 180px;
  overflow: auto;
  padding: 0;
  list-style: none;
}

.checkin-history li {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: 12px;
  overflow-wrap: anywhere;
}

.checkin-form {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.checkin-moods {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.checkin-mood-pill {
  height: 27px;
  padding: 0 11px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: var(--panel);
  color: var(--text-secondary);
  font: inherit;
  font-size: 12px;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.checkin-mood-pill:hover {
  border-color: var(--line-strong);
  color: var(--text);
}

.checkin-mood-pill.is-active {
  border-color: color-mix(in srgb, #208b78 45%, var(--line));
  background: color-mix(in srgb, #208b78 10%, var(--panel));
  color: #1c7c6b;
  font-weight: 600;
}

.checkin-form__row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.checkin-form__row input {
  flex: 1;
  min-width: 0;
  height: 36px;
  padding: 0 12px;
  border: 1px solid var(--line-strong);
  border-radius: 10px;
  background: var(--panel);
  color: var(--text);
  font: inherit;
  font-size: 13px;
  outline: none;
}

.checkin-form__row input:focus {
  border-color: #208b78;
  box-shadow: 0 0 0 3px color-mix(in srgb, #208b78 14%, transparent);
}

.checkin-submit-btn {
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: 6px;
  height: 36px;
  padding: 0 14px;
  border: 1px solid color-mix(in srgb, #208b78 44%, var(--line-strong));
  border-radius: 10px;
  background: color-mix(in srgb, #208b78 10%, var(--panel));
  color: #1c7c6b;
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
}

.checkin-submit-btn:hover:not(:disabled) {
  border-color: #208b78;
  background: color-mix(in srgb, #208b78 16%, var(--panel));
}

.checkin-submit-btn:disabled {
  opacity: 0.6;
  cursor: wait;
}

.checkin-cancel-btn {
  height: 36px;
  padding: 0 12px;
  border: 1px solid var(--line-strong);
  border-radius: 10px;
  background: var(--panel);
  color: var(--text-secondary);
  font: inherit;
  font-size: 13px;
  cursor: pointer;
}

.checkin-done-bar {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  padding: 11px 14px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--bg);
}

.checkin-done-bar__info {
  display: flex;
  flex: 1;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 10px;
  min-width: 0;
}

.checkin-done-bar__badge {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 9px;
  border-radius: 999px;
  background: color-mix(in srgb, #208b78 12%, var(--panel));
  color: #1c7c6b;
  font-size: 12px;
  font-weight: 600;
}

.checkin-done-bar__mood {
  padding: 2px 8px;
  border-radius: 6px;
  background: var(--panel);
  border: 1px solid var(--line);
  color: var(--text-secondary);
  font-size: 11.5px;
}

.checkin-done-bar__time {
  color: var(--muted);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.checkin-done-bar__note {
  width: 100%;
  margin: 4px 0 0;
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.6;
  overflow-wrap: anywhere;
}

.checkin-edit-btn {
  flex: none;
  padding: 4px 10px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: var(--panel);
  color: var(--text-secondary);
  font: inherit;
  font-size: 12px;
  cursor: pointer;
}

.checkin-edit-btn:hover {
  border-color: var(--line-strong);
  color: var(--text);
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
  .checkin-card__controls {
    width: 100%;
    justify-content: space-between;
  }
  .checkin-form__row {
    flex-wrap: wrap;
  }
  .checkin-form__row input {
    flex: 1 1 100%;
  }
  .checkin-submit-btn {
    margin-left: auto;
  }
}
</style>
