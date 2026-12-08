<template>
  <section class="checkin-card surface" aria-labelledby="checkin-card-title" :aria-busy="loading">
    <header class="checkin-card__head">
      <div class="checkin-card__title-wrap">
        <span class="checkin-card__icon" :class="{ 'is-done': overview?.checkedInToday }" aria-hidden="true">
          <AppIcon :name="overview?.checkedInToday ? 'check' : 'flame'" :size="18" />
        </span>
        <div>
          <div class="checkin-card__title-row">
            <h2 id="checkin-card-title">每日学习打卡</h2>
            <span v-if="overview?.milestoneLabel" class="checkin-card__milestone">{{ overview.milestoneLabel }}</span>
          </div>
          <p class="checkin-card__sub">每天花 1 分钟记录节奏，保持学习连续性</p>
        </div>
      </div>

      <dl v-if="overview" class="checkin-card__metrics" aria-label="打卡统计">
        <div>
          <dt>连续</dt>
          <dd><strong>{{ overview.currentStreak }}</strong> 天</dd>
        </div>
        <div>
          <dt>最长</dt>
          <dd><strong>{{ overview.longestStreak }}</strong> 天</dd>
        </div>
        <div>
          <dt>累计</dt>
          <dd><strong>{{ overview.totalDays }}</strong> 天</dd>
        </div>
      </dl>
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
      <div class="checkin-calendar" role="list" aria-label="近 14 天学习打卡记录">
        <div
          v-for="day in overview.recentDays"
          :key="day.date"
          class="checkin-day"
          :class="{ 'is-checked': day.checkedIn, 'is-today': day.today }"
          role="listitem"
          :title="dayTooltip(day)"
        >
          <small>{{ day.today ? '今' : weekdayShort(day.date) }}</small>
          <span class="checkin-day__dot">
            <AppIcon v-if="day.checkedIn" name="check" :size="12" />
            <template v-else>{{ Number(day.date.slice(-2)) }}</template>
          </span>
        </div>
      </div>

      <div v-if="overview.checkedInToday && !editing" class="checkin-done-bar">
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
          <button v-if="editing" type="button" class="checkin-cancel-btn" :disabled="submitting" @click="editing = false">
            取消
          </button>
          <button type="submit" class="checkin-submit-btn" :disabled="submitting">
            <AppIcon :name="overview.checkedInToday ? 'check' : 'flame'" :size="15" />
            <span>{{ submitting ? '打卡中…' : overview.checkedInToday ? '保存心得' : '立即打卡' }}</span>
          </button>
        </div>
      </form>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { DailyCheckinDay, DailyCheckinOverview, DailyCheckinPayload } from '@/api/modules/checkin'
import AppIcon from '@/components/AppIcon.vue'

const MOOD_OPTIONS = ['专注', '复习', '刷题', '整理'] as const
const WEEKDAYS = ['日', '一', '二', '三', '四', '五', '六']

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

watch(
  () => props.overview,
  (next) => {
    if (!next) return
    if (next.todayMoodTag) selectedMood.value = next.todayMoodTag
    if (next.checkedInToday && !editing.value) {
      noteDraft.value = next.todayStudyNote || ''
    }
  },
  { immediate: true }
)

const todayTimeText = computed(() => {
  const raw = props.overview?.todayCheckinTime
  if (!raw) return ''
  const match = raw.match(/(\d{2}:\d{2})/)
  return match ? match[1] : ''
})

const weekdayShort = (isoDate: string) => {
  const parsed = new Date(`${isoDate}T00:00:00Z`)
  return Number.isNaN(parsed.getTime()) ? '' : WEEKDAYS[parsed.getUTCDay()] || ''
}

const dayTooltip = (day: DailyCheckinDay) => {
  if (!day.checkedIn) return `${day.date} · 未打卡`
  const parts = [`${day.date} · 已打卡`]
  if (day.moodTag) parts.push(day.moodTag)
  if (day.studyNote) parts.push(day.studyNote)
  return parts.join(' · ')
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
  editing.value = false
}
</script>

<style scoped>
.checkin-card {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 20px 24px;
  border-radius: 16px;
  box-shadow: var(--shadow);
}

.checkin-card__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px 16px;
}

.checkin-card__title-wrap {
  display: flex;
  align-items: flex-start;
  gap: 11px;
  min-width: 0;
}

.checkin-card__icon {
  display: grid;
  flex: none;
  place-items: center;
  width: 38px;
  height: 38px;
  border-radius: 11px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
}

.checkin-card__icon.is-done {
  background: var(--brand-light);
  color: var(--brand);
}

.checkin-card__title-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.checkin-card__head h2 {
  margin: 0;
  color: var(--text);
  font-size: 16px;
  font-weight: 600;
}

.checkin-card__milestone {
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 11.5px;
  font-weight: 500;
}

.checkin-card__sub {
  margin: 2px 0 0;
  color: var(--muted);
  font-size: 12.5px;
}

.checkin-card__metrics {
  display: flex;
  align-items: center;
  gap: 16px;
  margin: 0;
}

.checkin-card__metrics > div {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 1px;
}

.checkin-card__metrics dt {
  color: var(--muted);
  font-size: 11px;
}

.checkin-card__metrics dd {
  margin: 0;
  color: var(--text-secondary);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.checkin-card__metrics strong {
  color: var(--text);
  font-family: var(--font-serif);
  font-size: 18px;
  font-weight: 650;
}

.checkin-calendar {
  display: grid;
  grid-template-columns: repeat(14, minmax(0, 1fr));
  gap: 4px;
  padding: 10px 8px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--bg);
}

.checkin-day {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 5px;
}

.checkin-day small {
  color: var(--muted);
  font-size: 11px;
}

.checkin-day.is-today small {
  color: var(--text);
  font-weight: 600;
}

.checkin-day__dot {
  display: grid;
  place-items: center;
  width: 26px;
  height: 26px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: var(--panel);
  color: var(--muted);
  font-size: 11.5px;
  font-variant-numeric: tabular-nums;
}

.checkin-day.is-today .checkin-day__dot {
  border-color: var(--brand);
  color: var(--brand);
  font-weight: 600;
}

.checkin-day.is-checked .checkin-day__dot {
  border-color: color-mix(in srgb, var(--brand) 38%, var(--line));
  background: var(--brand-soft);
  color: var(--brand);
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
    padding: 18px 16px;
  }
  .checkin-calendar {
    grid-template-columns: repeat(7, minmax(0, 1fr));
    row-gap: 8px;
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
