<template>
  <section class="today-review-card surface" aria-labelledby="today-review-title" :aria-busy="loading">
    <header class="today-review-card__head">
      <div>
        <h2 id="today-review-title">今日待复习清单</h2>
        <p class="today-review-card__sub">按艾宾浩斯遗忘曲线调度错题、薄弱知识点与记忆闪卡</p>
      </div>
      <RouterLink to="/review" class="text-link"> 去刷卡 <AppIcon name="arrow-right" :size="15" /> </RouterLink>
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
        <div>
          <strong>{{ overview.dueCount }}</strong>
          <span>今日待复习</span>
        </div>
        <div>
          <strong>{{ overview.reviewedTodayCount }}</strong>
          <span>今日已完成</span>
        </div>
        <div>
          <strong>{{ overview.streakDays }} 天</strong>
          <span>连续打卡</span>
        </div>
      </div>

      <ul v-if="overview.dueCards.length" class="today-review-card__list">
        <li v-for="card in overview.dueCards.slice(0, 4)" :key="card.id">
          <RouterLink to="/review" class="today-review-card__row">
            <span class="today-review-card__tag">{{ formatReviewSourceType(card.sourceType) }}</span>
            <span class="today-review-card__text">
              <strong>{{ card.frontText }}</strong>
              <small>
                {{ card.knowledgePoint || card.materialTitle || '记忆巩固' }} · 留存约 {{ card.retentionPercent }}%
              </small>
            </span>
            <AppIcon name="chevron-right" :size="16" class="today-review-card__go" />
          </RouterLink>
        </li>
      </ul>
      <div v-else class="today-review-card__done">
        <p>今日待复习已清零，去学习总结或个人笔记一键转闪卡，提前巩固核心考点。</p>
        <RouterLink to="/review" class="text-link">进入间隔复习</RouterLink>
      </div>
    </template>
  </section>
</template>

<script setup lang="ts">
import { RouterLink } from 'vue-router'
import type { ReviewTodayOverview } from '@/api/modules/review'
import AppIcon from '@/components/AppIcon.vue'
import { formatReviewSourceType } from '@/components/review/reviewHelpers'

defineProps<{
  loading: boolean
  error: boolean
  overview: ReviewTodayOverview | null
}>()

const emit = defineEmits<{ reload: [] }>()
</script>

<style scoped>
.today-review-card {
  display: flex;
  flex-direction: column;
  padding: 20px 24px 16px;
  border-radius: 18px;
}
.today-review-card__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}
.today-review-card__head h2 {
  margin: 0;
  color: var(--text);
  font-size: 16px;
  font-weight: 600;
}
.today-review-card__sub {
  margin: 4px 0 0;
  color: var(--muted);
  font-size: 12px;
}
.today-review-card__head .text-link {
  display: inline-flex;
  align-items: center;
  flex-shrink: 0;
  min-height: 36px;
  font-size: 13px;
}
.today-review-card__stats {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin-top: 14px;
  padding: 12px 14px;
  border-radius: 12px;
  background: var(--bg);
}
.today-review-card__stats div {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.today-review-card__stats strong {
  color: var(--text);
  font-size: 20px;
  font-weight: 650;
  font-variant-numeric: tabular-nums;
}
.today-review-card__stats span {
  color: var(--muted);
  font-size: 12px;
}
.today-review-card__list {
  margin: 12px 0 0;
  padding: 0;
  list-style: none;
}
.today-review-card__row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 8px;
  border-radius: 12px;
  color: inherit;
  text-decoration: none;
  transition: background-color 0.16s ease;
}
.today-review-card__row:hover {
  background: var(--bg);
}
.today-review-card__tag {
  flex: 0 0 auto;
  padding: 3px 8px;
  border-radius: 999px;
  background: var(--blue-soft);
  color: var(--blue);
  font-size: 11px;
  font-weight: 600;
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
  font-size: 14px;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.today-review-card__text small {
  color: var(--muted);
  font-size: 12px;
}
.today-review-card__go {
  color: var(--muted);
}
.today-review-card__done,
.today-review-card__empty {
  margin-top: 14px;
  padding: 14px 4px 4px;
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
</style>
