<template>
  <section
    class="mobile-study-calendar"
    :class="{ 'mobile-study-calendar--compact': compact }"
    :aria-busy="loading || checkinLoading"
    :aria-label="compact ? '本周学习日历' : '学习日历'"
  >
    <RouterLink
      v-if="compact"
      class="mobile-study-calendar__heading"
      :to="{ path: '/analytics', query: { view: 'calendar' } }"
    >
      <h3>学习日历</h3>
      <span
        >{{ loading ? '正在加载' : error ? '' : `本周练习 ${activeDays} 天` }}<MobileIcon name="next" :size="17"
      /></span>
    </RouterLink>
    <div v-else class="mobile-study-calendar__month">
      <div class="mobile-study-calendar__month-nav">
        <button type="button" aria-label="上个月" :disabled="month <= '1000-01'" @click="changeMonth(-1)">
          <MobileIcon name="next" class="mobile-study-calendar__previous" :size="22" />
        </button>
        <h2>{{ monthLabel }}</h2>
        <button type="button" aria-label="下个月" :disabled="month >= today.slice(0, 7)" @click="changeMonth(1)">
          <MobileIcon name="next" :size="22" />
        </button>
      </div>
      <button
        type="button"
        class="mobile-study-calendar__checkin-btn"
        :class="{ 'is-done': checkedInToday }"
        :disabled="checkinSubmitting || checkedInToday || !hasTodayStatus"
        @click="handleDailyCheckin"
      >
        {{ checkinLabel }}
      </button>
    </div>
    <StudyCalendarDates
      :today="today"
      :cells="calendarCells"
      :compact="compact"
      :selected-date="compact ? undefined : selectedDate"
      :disabled="loading || error"
      @select="selectDate"
    />
    <div v-if="checkinError" class="mobile-study-calendar__error" role="alert">
      <span>打卡记录暂时无法同步</span><button type="button" @click="loadCheckins">重试</button>
    </div>
    <div v-if="error" class="mobile-study-calendar__error" role="alert">
      <span>学习日历暂时无法加载</span><button type="button" @click="loadCalendar">重试</button>
    </div>
    <template v-else-if="!compact">
      <p class="mobile-study-calendar__selection" aria-live="polite">
        {{
          loading
            ? '正在读取学习记录…'
            : selectedDate
              ? `${Number(selectedDate.slice(5, 7))} 月 ${Number(selectedDate.slice(-2))} 日 · ${isManualCheckedIn(selectedDate) ? '已打卡 · ' : ''}${countForDate(selectedDate)} 次练习`
              : '选择日期查看打卡与练习记录'
        }}
      </p>
      <dl class="mobile-study-calendar__metrics">
        <div>
          <dt>本月学习</dt>
          <dd>{{ loading ? '—' : activeDays }}<small>天</small></dd>
        </div>
        <div>
          <dt>完成练习</dt>
          <dd>{{ loading ? '—' : totalCount }}<small>次</small></dd>
        </div>
      </dl>
      <p class="mobile-study-calendar__note"><i aria-hidden="true" />橙点标记已打卡或已完成练习的日期</p>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { RouterLink, useRouter } from 'vue-router'
import MobileIcon from '@/components/MobileIcon.vue'
import StudyCalendarDates from '@/components/StudyCalendarDates.vue'
import { calendarMonthDates, calendarWeekDates } from '@/utils/studyCalendar'
import { getDailyCheckinOverviewApi, submitDailyCheckinApi, type DailyCheckinOverview } from '@/api/modules/checkin'
import { getLearningAnalyticsOverviewApi, type PracticeCountTrend } from '@/api/modules/learningAnalytics'

const props = withDefaults(defineProps<{ compact?: boolean }>(), { compact: false })
const router = useRouter()
// 和服务端一样按北京时间零点换日，避免停留在日历页时昨天的打卡状态锁住今天。
const shanghaiDate = () => new Date(Date.now() + 8 * 3600000).toISOString().slice(0, 10)
const today = ref(shanghaiDate())
const month = ref(today.value.slice(0, 7))
const selectedDate = ref(today.value)
const loading = ref(false)
const error = ref(false)
const trend = ref<PracticeCountTrend | null>(null)
const checkinOverview = ref<DailyCheckinOverview | null>(null)
const checkinSubmitting = ref(false)
const checkinLoading = ref(false)
const checkinError = ref(false)
let requestId = 0
let checkinRequestId = 0
let disposed = false
const dateFromIso = (value: string) => new Date(`${value}T00:00:00Z`)
const isoFromDate = (value: Date) => value.toISOString().slice(0, 10)
const monthLabel = computed(() => `${Number(month.value.slice(0, 4))}年${Number(month.value.slice(5, 7))}月`)
const displayedDates = computed(() =>
  props.compact ? calendarWeekDates(today.value) : calendarMonthDates(month.value)
)
const counts = computed(
  () =>
    new Map(
      (trend.value?.granularity === 'DAY' ? trend.value.points : [])
        .filter((point) => point.startDate <= today.value && displayedDates.value.includes(point.startDate))
        .map((point) => [point.startDate, point.count])
    )
)
const countForDate = (date: string) => counts.value.get(date) || 0
const manualCheckinSet = computed(() => {
  const set = new Set<string>()
  for (const day of checkinOverview.value?.checkinDays || []) {
    if (day.checkedIn) set.add(day.date)
  }
  for (const day of checkinOverview.value?.recentDays || []) {
    if (day.checkedIn) set.add(day.date)
  }
  if (checkinOverview.value?.checkedInToday) {
    set.add(checkinOverview.value.today)
  }
  return set
})
const hasTodayStatus = computed(() => checkinOverview.value?.today === today.value)
const checkedInToday = computed(() => hasTodayStatus.value && Boolean(checkinOverview.value?.checkedInToday))
const checkinLabel = computed(() => {
  if (checkinSubmitting.value) return '打卡中…'
  if (checkedInToday.value) return '已打卡'
  if (!hasTodayStatus.value) return checkinLoading.value ? '读取中…' : '未同步'
  return '打卡'
})
const isManualCheckedIn = (date: string) => manualCheckinSet.value.has(date)
const calendarCells = computed(() =>
  displayedDates.value.map((date) => {
    const count = countForDate(date)
    const checked = isManualCheckedIn(date)
    const summary =
      loading.value || error.value ? '' : `，${checked ? '已打卡，' : ''}${count} 次练习`
    return {
      date,
      label: `${date}${date === today.value ? '，今天' : ''}${summary}`,
      marked: checked || count > 0
    }
  })
)
const activeDays = computed(
  () =>
    displayedDates.value.filter(
      (date) => Boolean(date) && date <= today.value && (isManualCheckedIn(date) || countForDate(date) > 0)
    ).length
)
const totalCount = computed(() => [...counts.value.values()].reduce((sum, count) => sum + count, 0))
// 练习统计和打卡分别回写，避免慢统计延迟应用一份已经过期的打卡结果。
const loadCheckins = async () => {
  const currentRequest = ++checkinRequestId
  checkinLoading.value = true
  checkinError.value = false
  try {
    const { data } = await getDailyCheckinOverviewApi()
    if (currentRequest !== checkinRequestId) return
    const overview = data?.data
    if (overview?.today !== today.value || typeof overview.checkedInToday !== 'boolean') {
      throw new Error('打卡日期或状态异常')
    }
    if (!checkedInToday.value || overview.checkedInToday) checkinOverview.value = overview
  } catch {
    if (currentRequest === checkinRequestId) checkinError.value = true
  } finally {
    if (currentRequest === checkinRequestId) checkinLoading.value = false
  }
}
const loadCalendar = async () => {
  const currentRequest = ++requestId
  void loadCheckins()
  loading.value = true
  error.value = false
  trend.value = null
  const dates = displayedDates.value.filter(Boolean)
  const startDate = dates[0]
  const lastDate = dates[dates.length - 1]
  const endDate = lastDate > today.value ? today.value : lastDate
  try {
    const response = await getLearningAnalyticsOverviewApi({ startDate, endDate, trendLimit: 5 })
    if (currentRequest !== requestId) return
    const result = response.data.data.practiceCountTrend as PracticeCountTrend | null
    if (!result || result.granularity !== 'DAY') throw new Error('Daily practice data unavailable')
    trend.value = result
  } catch {
    if (currentRequest === requestId) error.value = true
  } finally {
    if (currentRequest === requestId) loading.value = false
  }
}
const handleDailyCheckin = async () => {
  if (checkinSubmitting.value || checkedInToday.value || !hasTodayStatus.value) return
  checkinSubmitting.value = true
  try {
    const res = await submitDailyCheckinApi({})
    if (disposed) return
    const overview = res.data?.data
    if (overview?.today !== today.value || overview.checkedInToday !== true) {
      throw new Error('打卡结果未确认')
    }
    // 使所有在提交成功之前启动的查询失效，包括提交过程中切月发起的请求。
    checkinRequestId++
    checkinLoading.value = false
    checkinError.value = false
    checkinOverview.value = overview
    ElMessage.success('今日打卡成功')
  } catch {
    if (!disposed) {
      ElMessage.error('暂未确认打卡结果，正在重新同步')
      await loadCheckins()
    }
  } finally {
    checkinSubmitting.value = false
  }
}
const changeMonth = (delta: number) => {
  const date = dateFromIso(`${month.value}-01`)
  date.setUTCMonth(date.getUTCMonth() + delta)
  const nextMonth = isoFromDate(date).slice(0, 7)
  if (nextMonth > today.value.slice(0, 7) || nextMonth < '1000-01') return
  month.value = nextMonth
  selectedDate.value = month.value === today.value.slice(0, 7) ? today.value : `${month.value}-01`
}
const selectDate = (date: string) => {
  if (props.compact) {
    void router.push({ path: '/analytics', query: { view: 'calendar' } })
    return
  }
  selectedDate.value = date
}
watch([month, today], () => void loadCalendar(), { immediate: true })
let midnightTimer: number | undefined
const syncDay = () => {
  const date = shanghaiDate()
  if (today.value !== date) {
    if (selectedDate.value === today.value) {
      selectedDate.value = date
      month.value = date.slice(0, 7)
    }
    today.value = date
  }
  window.clearTimeout(midnightTimer)
  const midnight = Date.parse(`${date}T00:00:00+08:00`) + 86400000
  midnightTimer = window.setTimeout(syncDay, Math.max(1, midnight - Date.now()))
}
onMounted(() => {
  syncDay()
  document.addEventListener('visibilitychange', syncDay)
  window.addEventListener('pageshow', syncDay)
})
onUnmounted(() => {
  disposed = true
  requestId++
  checkinRequestId++
  window.clearTimeout(midnightTimer)
  document.removeEventListener('visibilitychange', syncDay)
  window.removeEventListener('pageshow', syncDay)
})
</script>

<style scoped>
.mobile-study-calendar {
  padding: 16px 16px 20px;
  overflow: hidden;
  background: var(--panel);
  border-radius: 14px;
  color: var(--text);
}
.mobile-study-calendar__heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: 32px;
  gap: 8px;
  color: inherit;
  text-decoration: none;
}
.mobile-study-calendar__heading h3 {
  margin: 0;
  font-size: 15px;
  font-weight: 500;
}
.mobile-study-calendar__heading > span {
  display: flex;
  align-items: center;
  gap: 2px;
  color: var(--muted);
  font-size: 10px;
}
.mobile-study-calendar__month {
  position: relative;
  display: flex;
  justify-content: center;
  align-items: center;
  padding: 10px 0 18px;
  border-bottom: 1px solid var(--line);
}
.mobile-study-calendar__month-nav {
  display: inline-flex;
  align-items: center;
  gap: 18px;
}
.mobile-study-calendar__checkin-btn {
  position: absolute;
  right: 0;
  height: 36px;
  padding: 0 20px;
  border: 0;
  border-radius: 999px;
  background: linear-gradient(135deg, #ff8a2b 0%, #f97316 100%);
  color: #ffffff;
  font: inherit;
  font-size: 14px;
  font-weight: 600;
  letter-spacing: 0.04em;
  box-shadow: 0 4px 12px -4px rgb(249 115 22 / 48%);
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease,
    filter var(--duration-fast) ease,
    transform var(--duration-fast) ease;
}
.mobile-study-calendar__checkin-btn:hover:not(:disabled) {
  filter: brightness(1.06);
  box-shadow: 0 6px 16px -4px rgb(249 115 22 / 56%);
}
.mobile-study-calendar__checkin-btn:active:not(:disabled) {
  transform: scale(0.96);
}
.mobile-study-calendar__checkin-btn.is-done {
  background: color-mix(in srgb, #f97316 14%, var(--panel));
  color: #ea580c;
  box-shadow: none;
  cursor: default;
}
.mobile-study-calendar__month h2 {
  min-width: 116px;
  margin: 0;
  text-align: center;
  font-size: 16px;
  font-weight: 500;
}
.mobile-study-calendar__month-nav button {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
  transition: background-color var(--duration-fast) ease, color var(--duration-fast) ease;
}
.mobile-study-calendar__month-nav button:hover:not(:disabled) {
  background: var(--bg-secondary);
  color: var(--text);
}
.mobile-study-calendar__month-nav button:disabled {
  color: var(--line-strong);
  cursor: default;
}
.mobile-study-calendar__previous {
  transform: rotate(180deg);
}
.mobile-study-calendar__selection {
  min-height: 36px;
  margin: 14px 0 0;
  color: var(--muted);
  font-size: 11px;
  text-align: center;
  line-height: 36px;
}
.mobile-study-calendar__metrics {
  display: grid;
  grid-template-columns: 1fr 1fr;
  margin: 22px 16px 0;
}
.mobile-study-calendar__metrics dt {
  color: var(--muted);
  font-size: 12px;
}
.mobile-study-calendar__metrics dd {
  display: flex;
  align-items: baseline;
  gap: 5px;
  margin: 10px 0 0;
  font-size: 24px;
  font-weight: 600;
  line-height: 1;
}
.mobile-study-calendar__metrics small {
  color: var(--muted);
  font-size: 11px;
  font-weight: 400;
}
.mobile-study-calendar__note {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  margin: 27px 0 0;
  color: var(--muted);
  font-size: 10px;
}
.mobile-study-calendar__note i {
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: #ff791f;
}
.mobile-study-calendar__error {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  margin-top: 10px;
  color: var(--muted);
  font-size: 11px;
}
.mobile-study-calendar__error button {
  min-height: 36px;
  padding: 0 8px;
  border: 0;
  background: transparent;
  color: #c5540b;
  font: inherit;
}
.mobile-study-calendar--compact {
  padding-top: 12px;
  padding-bottom: 12px;
}
.mobile-study-calendar button:focus-visible,
.mobile-study-calendar a:focus-visible {
  outline: 2px solid #df6411;
  outline-offset: 2px;
}
@media (min-width: 761px) {
  .mobile-study-calendar {
    padding: 20px 28px 24px;
    border-radius: 16px;
  }
  .mobile-study-calendar__heading {
    min-height: 40px;
  }
  .mobile-study-calendar__heading h3 {
    font-size: 16px;
  }
  .mobile-study-calendar__heading > span,
  .mobile-study-calendar__selection,
  .mobile-study-calendar__note {
    font-size: 12px;
  }
  .mobile-study-calendar__month-nav button {
    width: 40px;
    height: 40px;
  }
  .mobile-study-calendar--compact {
    padding: 12px 20px 20px;
  }
}
@media (max-width: 640px) {
  .mobile-study-calendar {
    padding: 14px 14px 18px;
  }
  .mobile-study-calendar__month {
    justify-content: space-between;
    gap: 8px;
    padding: 4px 0 14px;
  }
  .mobile-study-calendar__month-nav {
    gap: 2px;
    min-width: 0;
  }
  .mobile-study-calendar__month h2 {
    min-width: 96px;
    font-size: 15.5px;
    font-weight: 600;
  }
  .mobile-study-calendar__month-nav button {
    width: 32px;
    height: 32px;
  }
  .mobile-study-calendar__checkin-btn {
    position: static;
    flex-shrink: 0;
    height: 34px;
    padding: 0 15px;
    font-size: 13.5px;
  }
}
</style>
