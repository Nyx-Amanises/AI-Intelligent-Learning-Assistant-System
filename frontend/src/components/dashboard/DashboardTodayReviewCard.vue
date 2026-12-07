<template>
  <section class="today-review-card surface" aria-labelledby="today-review-title" :aria-busy="loading">
    <header class="today-review-card__head">
      <div class="today-review-card__title-wrap">
        <span class="card-icon"><RichIcon name="layers" :size="20" tone="inherit" /></span>
        <div>
          <h2 id="today-review-title">今日待复习清单</h2>
          <p class="today-review-card__sub">按艾宾浩斯遗忘曲线调度错题、薄弱知识点与记忆闪卡</p>
        </div>
      </div>
      <RouterLink to="/review" class="text-link">去刷卡<AppIcon name="arrow-right" :size="14" /></RouterLink>
    </header>

    <div v-if="loading && !overview" class="today-review-card__loading" aria-hidden="true">
      <span class="skeleton" />
      <span class="skeleton" />
    </div>
    <div v-else-if="error && !overview" class="today-review-card__empty" role="alert">
      <p>今日复习清单暂时没有加载出来。</p>
      <button type="button" class="text-link" @click="emit('reload')">重新加载</button>
    </div>
    <template v-else-if="overview">
      <div class="today-review-card__stats">
        <div class="review-stat review-stat--coral">
          <strong :class="{ 'is-warn': overview.dueCount > 0 }">{{ overview.dueCount }}</strong>
          <span><RichIcon name="clock" :size="13" tone="inherit" />今日待复习</span>
        </div>
        <div class="review-stat review-stat--mint">
          <strong>{{ overview.reviewedTodayCount }}</strong>
          <span><RichIcon name="shield" :size="13" tone="inherit" />今日已完成</span>
        </div>
        <div class="review-stat review-stat--amber">
          <strong>{{ overview.streakDays }} 天</strong>
          <span><RichIcon name="streak" :size="13" tone="inherit" />连续打卡</span>
        </div>
      </div>

      <ul v-if="overview.dueCards.length" class="today-review-card__list">
        <li v-for="card in overview.dueCards.slice(0, 4)" :key="card.id">
          <RouterLink to="/review" class="today-review-card__row">
            <span class="today-review-card__tag" :class="sourceTagClass(card.sourceType)">
              {{ formatReviewSourceType(card.sourceType) }}
            </span>
            <span class="today-review-card__text">
              <strong>{{ card.frontText }}</strong>
              <small>{{ card.knowledgePoint || card.materialTitle || '记忆巩固' }}</small>
            </span>
            <span class="today-review-card__retention">
              <span>留存 {{ card.retentionPercent }}%</span>
              <span class="retention-bar" :class="{ 'is-low': card.retentionPercent < 50 }" aria-hidden="true">
                <i :style="{ width: `${Math.min(100, Math.max(0, card.retentionPercent))}%` }" />
              </span>
            </span>
            <AppIcon name="chevron-right" :size="15" class="today-review-card__go" />
          </RouterLink>
        </li>
      </ul>
      <div v-else class="today-review-card__done">
        <p>今日待复习已清零，去学习总结或个人笔记一键转闪卡，提前巩固核心考点。</p>
        <RouterLink to="/review" class="text-link">进入间隔复习<AppIcon name="arrow-right" :size="14" /></RouterLink>
      </div>
    </template>
  </section>
</template>

<script setup lang="ts">
import { RouterLink } from 'vue-router'
import type { ReviewSourceType, ReviewTodayOverview } from '@/api/modules/review'
import AppIcon from '@/components/AppIcon.vue'
import RichIcon from '@/components/RichIcon.vue'
import { formatReviewSourceType } from '@/components/review/reviewHelpers'

defineProps<{
  loading: boolean
  error: boolean
  overview: ReviewTodayOverview | null
}>()

const emit = defineEmits<{ reload: [] }>()

const sourceTagClass = (sourceType: ReviewSourceType) => {
  if (sourceType === 'WRONG_QUESTION') return 'today-review-card__tag--wrong'
  if (sourceType === 'KNOWLEDGE_POINT') return 'today-review-card__tag--weak'
  return ''
}
</script>

<style scoped>
.today-review-card {
  display: flex;
  flex-direction: column;
  padding: 22px 24px 20px;
  border-radius: 16px;
  box-shadow: var(--shadow);
}
.today-review-card__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}
.today-review-card__title-wrap {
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
  background: color-mix(in srgb, #4075d6 12%, var(--panel));
  color: #4075d6;
}
.today-review-card__head h2 {
  margin: 0;
  color: var(--text);
  font-size: 16px;
  font-weight: 600;
}
.today-review-card__sub {
  margin: 2px 0 0;
  color: var(--muted);
  font-size: 12.5px;
}
.today-review-card__head .text-link {
  display: inline-flex;
  align-items: center;
  flex-shrink: 0;
  min-height: 32px;
  color: #4075d6;
  font-size: 13px;
}
.today-review-card__stats {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
  margin-top: 16px;
}
.review-stat {
  --stat-accent: #4075d6;
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px 14px;
  border-radius: 12px;
  background: color-mix(in srgb, var(--stat-accent) 7.5%, var(--panel));
}
.review-stat--coral {
  --stat-accent: #cf5a45;
}
.review-stat--mint {
  --stat-accent: #228f7a;
}
.review-stat--amber {
  --stat-accent: #b88016;
}
.today-review-card__stats strong {
  color: var(--text);
  font-family: var(--font-serif);
  font-size: 22px;
  font-weight: 600;
  line-height: 1.25;
  font-variant-numeric: tabular-nums;
}
.today-review-card__stats strong.is-warn {
  color: #cf5a45;
}
.today-review-card__stats span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--stat-accent);
  font-size: 12px;
  font-weight: 500;
}
.today-review-card__list {
  margin: 12px 0 0;
  padding: 0;
  list-style: none;
}
.today-review-card__list li + li .today-review-card__row {
  border-top: 1px solid var(--line-subtle, var(--line));
}
.today-review-card__row {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) 86px auto;
  align-items: center;
  gap: 12px;
  padding: 11px 8px;
  border-radius: 10px;
  color: inherit;
  text-decoration: none;
}
.today-review-card__row:hover {
  background: var(--panel-hover);
}
.today-review-card__tag {
  flex: 0 0 auto;
  padding: 2px 8px;
  border-radius: 6px;
  background: var(--brand-light);
  color: var(--brand);
  font-size: 11px;
  font-weight: 600;
  white-space: nowrap;
}
.today-review-card__tag--wrong {
  background: var(--red-soft);
  color: var(--red);
}
.today-review-card__tag--weak {
  background: var(--accent-soft);
  color: var(--accent);
}
.today-review-card__text {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
  gap: 2px;
}
.today-review-card__text strong {
  overflow: hidden;
  color: var(--text);
  font-size: 13.5px;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.today-review-card__text small {
  color: var(--muted);
  font-size: 12px;
}
.today-review-card__retention {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
}
.today-review-card__retention > span:first-child {
  color: var(--text-secondary);
  font-size: 11.5px;
  font-variant-numeric: tabular-nums;
}
.retention-bar {
  width: 100%;
  height: 4px;
  overflow: hidden;
  border-radius: 999px;
  background: var(--bg-secondary);
}
.retention-bar i {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: linear-gradient(90deg, #228f7a, #238697);
}
.retention-bar.is-low i {
  background: #cf5a45;
}
.today-review-card__go {
  color: var(--muted);
}
.today-review-card__done,
.today-review-card__empty {
  margin-top: 14px;
  padding: 12px 4px 2px;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.7;
}
.today-review-card__done p,
.today-review-card__empty p {
  margin: 0 0 8px;
}
.today-review-card__loading {
  display: grid;
  gap: 10px;
  margin-top: 14px;
}
.today-review-card__loading span {
  height: 44px;
  border-radius: 10px;
}
@media (max-width: 760px) {
  .today-review-card {
    padding: 18px 16px;
  }
  .today-review-card__row {
    grid-template-columns: auto minmax(0, 1fr) auto;
  }
  .today-review-card__retention {
    display: none;
  }
}
</style>
