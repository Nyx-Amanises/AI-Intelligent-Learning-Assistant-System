<template>
  <section class="checkin-card surface" aria-labelledby="checkin-card-title" :aria-busy="loading">
    <header class="checkin-card__head">
      <h2 id="checkin-card-title">学习日历</h2>
      <button
        v-if="overview"
        type="button"
        class="checkin-week-summary"
        aria-controls="home-checkin-details"
        :aria-expanded="Boolean(selectedDate)"
        :aria-label="`本周打卡 ${weekCount} 天，${selectedDate ? '收起' : '展开'}打卡详情`"
        @click="selectedDate = selectedDate ? null : overview.today"
      >
        本周打卡 {{ weekCount }} 天
        <MobileIcon name="next" :size="17" aria-hidden="true" />
      </button>
    </header>

    <div v-if="loading && !overview" class="checkin-card__skeleton" aria-hidden="true">
      <span class="skeleton" />
      <span class="skeleton" />
    </div>

    <div v-else-if="error && !overview" class="checkin-card__error" role="alert">
      <span>打卡数据暂时未能加载。</span>
      <button type="button" class="text-link" @click="emit('reload')">重新加载</button>
    </div>

    <template v-else-if="overview">
      <StudyCalendarDates
        compact
        :today="overview.today"
        :cells="weekCells"
        :selected-date="selectedDate || undefined"
        @select="selectedDate = $event"
      />
      <div v-show="selectedDate" id="home-checkin-details" class="checkin-details">
        <section v-if="selectedDate !== overview.today && selectedDay" class="checkin-history-day" aria-live="polite">
          <p>{{ dayTooltip(selectedDay) }}</p>
          <button type="button" class="text-link" @click="selectedDate = overview.today">查看今日打卡</button>
        </section>
        <div v-else-if="overview.checkedInToday && !editing" class="checkin-done-bar">
          <div class="checkin-done-bar__info">
            <span class="checkin-done-bar__badge">
              <AppIcon name="check" :size="13" />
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
              <AppIcon :name="overview.checkedInToday ? 'check' : 'flame'" :size="15" />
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
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { DailyCheckinDay, DailyCheckinOverview, DailyCheckinPayload } from '@/api/modules/checkin'
import AppIcon from '@/components/AppIcon.vue'
import MobileIcon from '@/components/MobileIcon.vue'
import StudyCalendarDates from '@/components/StudyCalendarDates.vue'
import { calendarWeekDates } from '@/utils/studyCalendar'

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

watch(
  () => props.overview,
  (next, previous) => {
    if (!next) return
    if (next.today !== previous?.today) selectedDate.value = null
    selectedMood.value = next.todayMoodTag || '专注'
    noteDraft.value = next.todayStudyNote || ''
    editing.value = false
  },
  { immediate: true }
)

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

const recordsByDate = computed(() => new Map(props.overview?.recentDays.map((day) => [day.date, day])))
const selectedDay = computed(() => recordsByDate.value.get(selectedDate.value || ''))
const weekCells = computed(() => {
  const today = props.overview?.today
  if (!today) return []
  return calendarWeekDates(today).map((date) => {
    const day = recordsByDate.value.get(date)
    const label = day ? dayTooltip(day) : date
    return { date, marked: Boolean(day?.checkedIn), label: date === today ? `今日打卡 · ${label}` : label }
  })
})
const weekCount = computed(() => weekCells.value.filter((cell) => cell.marked).length)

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
  padding: 12px 20px 20px;
  border-radius: 16px;
  background: var(--panel);
}

.checkin-card__head,
.checkin-week-summary {
  display: flex;
  align-items: center;
}

.checkin-card__head {
  justify-content: space-between;
  gap: 8px;
  min-height: 40px;
}

.checkin-card__head h2 {
  margin: 0;
  color: var(--text);
  font-size: 16px;
  font-weight: 500;
}

.checkin-week-summary {
  gap: 2px;
  min-height: 34px;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--muted);
  font: inherit;
  font-size: 12px;
  cursor: pointer;
}

.checkin-week-summary[aria-expanded='true'] svg {
  transform: rotate(90deg);
}

.checkin-details {
  margin-top: 14px;
  padding-top: 14px;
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
  margin-top: 14px;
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
  margin: 12px 0 0;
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
  max-height: 220px;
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
  height: 28px;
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
  border-color: color-mix(in srgb, var(--brand) 45%, var(--line));
  background: var(--brand-light);
  color: var(--brand);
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
  height: 38px;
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
  border-color: var(--brand);
  box-shadow: 0 0 0 3px var(--brand-soft);
}

.checkin-submit-btn {
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: 6px;
  height: 38px;
  padding: 0 15px;
  border: 1px solid color-mix(in srgb, var(--brand) 44%, var(--line-strong));
  border-radius: 10px;
  background: var(--brand-light);
  color: var(--brand);
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
}

.checkin-submit-btn:hover:not(:disabled) {
  border-color: var(--brand);
  background: var(--brand-soft);
}

.checkin-submit-btn:disabled {
  opacity: 0.6;
  cursor: wait;
}

.checkin-cancel-btn {
  height: 38px;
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
  background: var(--brand-light);
  color: var(--brand);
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
}

.checkin-card__skeleton span {
  height: 44px;
  border-radius: 10px;
}

.checkin-card__error {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--muted);
  font-size: 13px;
}

@media (max-width: 760px) {
  .checkin-card {
    padding: 12px 16px;
    border-radius: 14px;
  }
  .checkin-card__head {
    min-height: 32px;
  }
  .checkin-card__head h2 {
    font-size: 15px;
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
