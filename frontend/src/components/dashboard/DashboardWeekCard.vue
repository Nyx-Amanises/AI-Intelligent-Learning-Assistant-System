<template>
  <section class="week-card surface" aria-labelledby="week-card-title">
    <header class="week-card__head">
      <div class="week-card__title-wrap">
        <span class="card-icon"><RichIcon name="trending" :size="20" tone="inherit" /></span>
        <div>
          <h2 id="week-card-title">近 7 天学习节奏</h2>
          <p v-if="rangeLabel">{{ rangeLabel }}</p>
        </div>
      </div>
      <RouterLink to="/analytics" class="text-link">学习统计<AppIcon name="arrow-right" :size="14" /></RouterLink>
    </header>

    <div v-if="loading" class="week-card__loading" aria-hidden="true">
      <span class="skeleton" />
      <span class="skeleton" />
    </div>
    <div v-else-if="error" class="week-card__error" role="alert">
      <p>统计没有加载出来</p>
      <button type="button" class="text-link" @click="emit('reload')">重新加载</button>
    </div>
    <template v-else>
      <p class="week-card__total">
        <strong>{{ totalCount }}</strong>
        <span>次练习</span>
      </p>
      <div class="week-card__chart" role="img" :aria-label="chartLabel">
        <div
          v-for="(day, index) in days"
          :key="day.date"
          class="week-card__day"
          :class="{ 'is-today': day.isToday }"
          :title="`${day.dateLabel} · ${day.count} 次练习`"
        >
          <span class="week-card__tooltip">{{ day.dateLabel }} · {{ day.count }} 次</span>
          <span class="week-card__track">
            <span
              class="week-card__bar"
              :class="{ 'is-empty': !day.count }"
              :style="{ height: barHeight(day.count), '--bar': index }"
            />
          </span>
          <small>{{ day.label }}</small>
        </div>
      </div>
      <dl class="week-card__stats">
        <div class="week-stat week-stat--mint">
          <dt><RichIcon name="medal" :size="13" tone="inherit" />正确率</dt>
          <dd>{{ accuracyText }}</dd>
        </div>
        <div class="week-stat week-stat--blue">
          <dt><RichIcon name="clock" :size="13" tone="inherit" />练习时长</dt>
          <dd>{{ durationText }}</dd>
        </div>
        <div class="week-stat week-stat--amber">
          <dt><RichIcon name="clipboard" :size="13" tone="inherit" />作答</dt>
          <dd>{{ attempts }} 题</dd>
        </div>
      </dl>
      <p class="week-card__hint">
        {{ totalCount ? `近 7 天累计完成 ${totalCount} 次练习，继续保持每日节奏。` : '完成一次练习后，这里会自动绘制 7 天学习趋势。' }}
      </p>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import RichIcon from '@/components/RichIcon.vue'

interface DayPoint {
  startDate: string
  count: number
}

/** 首页“近 7 天学习节奏”：每天的交卷次数柱状图，加上正确率、时长和作答题数。 */
const props = defineProps<{
  loading: boolean
  error: boolean
  points: DayPoint[]
  accuracyRate: number
  studySeconds: number
  attempts: number
}>()
const emit = defineEmits<{ reload: [] }>()

const WEEKDAYS = ['日', '一', '二', '三', '四', '五', '六']
const weekdayOf = (date: string) => WEEKDAYS[new Date(`${date}T00:00:00Z`).getUTCDay()] ?? ''
const shortDate = (date: string) => `${Number(date.slice(5, 7))}月${Number(date.slice(8, 10))}日`

const days = computed(() =>
  props.points.map((point, index) => {
    const isToday = index === props.points.length - 1
    return {
      date: point.startDate,
      dateLabel: shortDate(point.startDate),
      count: point.count,
      isToday,
      label: isToday ? '今' : weekdayOf(point.startDate)
    }
  })
)
const totalCount = computed(() => props.points.reduce((sum, point) => sum + point.count, 0))
const peak = computed(() => Math.max(1, ...props.points.map((point) => point.count)))
const barHeight = (count: number) => (count ? `${Math.max(14, Math.round((count / peak.value) * 100))}%` : '4px')
const rangeLabel = computed(() =>
  props.points.length ? `${shortDate(props.points[0].startDate)} – ${shortDate(props.points.at(-1)!.startDate)}` : ''
)
const accuracyText = computed(() => (props.attempts ? `${Math.round(props.accuracyRate)}%` : '—'))
const durationText = computed(() => {
  const minutes = props.studySeconds > 0 ? Math.max(1, Math.round(props.studySeconds / 60)) : 0
  return minutes >= 60 ? `${(minutes / 60).toFixed(1)} 小时` : `${minutes} 分钟`
})
const chartLabel = computed(
  () =>
    `近 7 天每天的练习次数：` +
    days.value.map((day) => `${day.isToday ? '今天' : '星期' + day.label} ${day.count} 次`).join('，')
)
</script>

<style scoped>
.week-card {
  display: flex;
  flex-direction: column;
  height: 100%;
  padding: 22px 24px 20px;
  border-radius: 16px;
  box-shadow: var(--shadow);
}
.week-card__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}
.week-card__title-wrap {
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
  background: color-mix(in srgb, #ad691d 12%, var(--panel));
  color: #ad691d;
}
.week-card__head h2 {
  margin: 0;
  color: var(--text);
  font-size: 16px;
  font-weight: 600;
}
.week-card__head p {
  margin: 2px 0 0;
  color: var(--muted);
  font-size: 12.5px;
  font-variant-numeric: tabular-nums;
}
.week-card__head .text-link {
  display: inline-flex;
  align-items: center;
  min-height: 32px;
  color: #ad691d;
  font-size: 13px;
}
.week-card__total {
  display: flex;
  align-items: baseline;
  gap: 6px;
  margin: 14px 0 0;
}
.week-card__total strong {
  color: var(--text);
  font-family: var(--font-serif);
  font-size: 36px;
  font-weight: 600;
  line-height: 1;
  font-variant-numeric: tabular-nums;
}
.week-card__total span {
  color: var(--muted);
  font-size: 13px;
}
.week-card__chart {
  display: grid;
  flex: 1 0 auto;
  align-items: end;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  gap: 8px;
  margin-top: 18px;
}
.week-card__day {
  position: relative;
  display: grid;
  justify-items: center;
  gap: 8px;
}
.week-card__tooltip {
  position: absolute;
  top: -22px;
  padding: 2px 7px;
  border-radius: 6px;
  background: var(--text);
  color: var(--panel);
  font-size: 11px;
  white-space: nowrap;
  opacity: 0;
  pointer-events: none;
  transition: opacity var(--duration-fast) ease;
}
.week-card__day:hover .week-card__tooltip {
  opacity: 1;
}
.week-card__track {
  display: flex;
  align-items: flex-end;
  justify-content: center;
  width: 100%;
  height: 98px;
  padding-bottom: 2px;
  border-bottom: 1px solid var(--line);
}
.week-card__bar {
  display: block;
  width: min(20px, 100%);
  border-radius: 5px 5px 2px 2px;
  background: color-mix(in srgb, #ad691d 36%, var(--panel));
  transform-origin: bottom;
  animation: week-bar-grow 0.6s var(--ease-out) both;
  animation-delay: calc(0.12s + var(--bar, 0) * 45ms);
}
.week-card__day:hover .week-card__bar:not(.is-empty),
.week-card__day.is-today .week-card__bar:not(.is-empty) {
  background: #ad691d;
}
.week-card__bar.is-empty {
  background: color-mix(in srgb, #ad691d 14%, var(--line));
}
.week-card__day small {
  color: var(--muted);
  font-size: 12px;
}
.week-card__day.is-today small {
  color: #ad691d;
  font-weight: 600;
}
.week-card__stats {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  margin: 16px 0 0;
  padding: 0;
}
.week-stat {
  --stat-accent: #ad691d;
  padding: 10px 11px;
  border-radius: 11px;
  background: color-mix(in srgb, var(--stat-accent) 7%, var(--panel));
}
.week-stat--mint {
  --stat-accent: #228f7a;
}
.week-stat--blue {
  --stat-accent: #4075d6;
}
.week-stat--amber {
  --stat-accent: #ad691d;
}
.week-card__stats dt {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--stat-accent);
  font-size: 11.5px;
  font-weight: 500;
}
.week-card__stats dd {
  margin: 4px 0 0;
  color: var(--text);
  font-size: 15.5px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}
.week-card__hint {
  margin: 12px 0 0;
  padding-top: 12px;
  border-top: 1px solid var(--line);
  color: var(--muted);
  font-size: 12.5px;
  line-height: 1.6;
}
.week-card__loading {
  display: grid;
  gap: 14px;
  margin-top: 14px;
}
.week-card__loading span:first-child {
  width: 90px;
  height: 34px;
}
.week-card__loading span:last-child {
  height: 96px;
}
.week-card__error {
  display: grid;
  justify-items: start;
  gap: 4px;
  margin: 18px 0;
  color: var(--text-secondary);
  font-size: 14px;
}
.week-card__error p {
  margin: 0;
}
@keyframes week-bar-grow {
  from {
    transform: scaleY(0);
  }
}
@media (max-width: 760px) {
  .week-card {
    padding: 18px 16px;
  }
}
@media (prefers-reduced-motion: reduce) {
  .week-card__bar {
    animation: none;
  }
}
</style>
