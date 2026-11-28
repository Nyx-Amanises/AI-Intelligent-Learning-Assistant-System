<template>
  <section class="mobile-study-home" aria-labelledby="mobile-study-title">
    <StudyLandscape class="mobile-study-home__scene" />
    <div class="mobile-study-home__top">
      <div class="mobile-study-home__headline">
        <span class="mobile-study-home__eyebrow">{{ greetingLabel }}</span>
        <h1 id="mobile-study-title">{{ displayName ? `${displayName}，学而有序` : '学而有序' }}</h1>
        <p>{{ subtitleText }}</p>
      </div>
      <div class="mobile-study-home__quick-links" aria-label="快捷入口">
        <RouterLink to="/resources" class="mobile-study-home__chip">
          <AppIcon name="book-open" :size="15" />找教材
        </RouterLink>
        <RouterLink to="/notes" class="mobile-study-home__chip">
          <AppIcon name="summary" :size="15" />个人笔记
        </RouterLink>
        <RouterLink to="/study-plan" class="mobile-study-home__chip">
          <AppIcon name="calendar" :size="15" />学习计划
        </RouterLink>
        <RouterLink to="/wrong-questions" class="mobile-study-home__chip">
          <AppIcon name="wrong" :size="15" />错题本
        </RouterLink>
      </div>
    </div>
    <p v-if="error" class="mobile-study-home__notice" role="alert">资料暂时没有加载出来，点学习重新加载</p>
    <div class="mobile-study-home__actions">
      <button
        type="button"
        :disabled="loading"
        class="mobile-study-home__action mobile-study-home__action--primary"
        @click="startLearning"
      >
        <span class="mobile-study-home__action-head">
          <strong>{{ practice ? '继续学习' : '开始学习' }}</strong>
          <AppIcon name="arrow-right" :size="18" class="mobile-study-home__action-arrow" />
        </span>
        <span v-if="loading" class="mobile-study-home__count">准备中…</span>
        <span v-else-if="practice" class="mobile-study-home__count"
          >{{ answeredCount }} / {{ practice.answered.length }} <small>道已答</small></span
        >
        <span v-else-if="error" class="mobile-study-home__count">重新加载</span>
        <span v-else-if="!material" class="mobile-study-home__count mobile-study-home__start">去发现学习资料</span>
        <span v-else class="mobile-study-home__count">{{ materialCount ?? '—' }} <small>份个人资料</small></span>
      </button>
      <RouterLink :to="{ path: '/review', query: { from: 'home' } }" class="mobile-study-home__action">
        <span class="mobile-study-home__action-head">
          <strong>今日复习</strong>
          <AppIcon name="arrow-right" :size="18" class="mobile-study-home__action-arrow" />
        </span>
        <span class="mobile-study-home__count">
          {{ dueReviewCount ?? wrongCount ?? '—' }} <small>{{ dueReviewCount !== null ? '项待复习' : '道错题' }}</small>
        </span>
      </RouterLink>
      <RouterLink
        :to="{ path: '/study-plan', query: { from: 'home' } }"
        class="mobile-study-home__action mobile-study-home__action--desktop"
      >
        <span class="mobile-study-home__action-head">
          <strong>今日计划</strong>
          <AppIcon name="arrow-right" :size="18" class="mobile-study-home__action-arrow" />
        </span>
        <span class="mobile-study-home__count">
          <template v-if="todayPlanTotal !== null && todayPlanTotal > 0">
            {{ todayPlanCompleted ?? 0 }} / {{ todayPlanTotal }} <small>项已完成</small>
          </template>
          <template v-else-if="todayPlanTotal === 0">
            <span class="mobile-study-home__start">设定备考目标</span>
          </template>
          <template v-else>—</template>
        </span>
      </RouterLink>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import type { MaterialPageItem } from '@/api/modules/material'
import AppIcon from '@/components/AppIcon.vue'
import { useUserStore } from '@/stores/user'
import type { ContinuePractice } from './DashboardContinueCard.vue'
import StudyLandscape from './StudyLandscape.vue'
import { materialRoute, practiceRoute } from './routes'

const props = withDefaults(
  defineProps<{
    loading: boolean
    error: boolean
    practice: ContinuePractice | null
    material: MaterialPageItem | null
    materialCount: number | null
    wrongCount: number | null
    dueReviewCount: number | null
    todayPlanCompleted?: number | null
    todayPlanTotal?: number | null
  }>(),
  {
    todayPlanCompleted: null,
    todayPlanTotal: null
  }
)
const emit = defineEmits<{ reload: [] }>()
const router = useRouter()
const userStore = useUserStore()

const displayName = computed(() => userStore.profile?.nickname?.trim() || '')
const greetingLabel = computed(() => {
  const hour = new Date().getHours()
  if (hour < 6) return '夜深人静 · 专注时刻'
  if (hour < 12) return '早安 · 开启今日学习'
  if (hour < 18) return '午后 · 保持学习节奏'
  return '晚上好 · 温故而知新'
})
const subtitleText = computed(() => {
  if (props.practice) return `上次练习《${props.practice.sessionName}》还未交卷，接着继续吧。`
  if (props.dueReviewCount && props.dueReviewCount > 0)
    return `今天有 ${props.dueReviewCount} 项知识等待复习巩固，趁热打铁效果最好。`
  return '阅读教材、沉淀笔记、按遗忘曲线稳步巩固每一个知识点。'
})
const answeredCount = computed(() => props.practice?.answered.filter(Boolean).length || 0)
const startLearning = () => {
  if (props.loading) return
  if (!props.practice && !props.material && props.error) return emit('reload')
  const target = props.practice
    ? practiceRoute(props.practice.sessionId)
    : props.material
      ? materialRoute(props.material.id)
      : { path: '/resources', query: {} }
  void router.push({ ...target, query: { ...target.query, from: 'home' } })
}
</script>

<style scoped>
.mobile-study-home {
  display: none;
}
@media (min-width: 761px) {
  .mobile-study-home {
    position: relative;
    display: flex;
    flex-direction: column;
    justify-content: space-between;
    min-height: 316px;
    padding: 32px 36px 28px;
    overflow: hidden;
    border: 1px solid color-mix(in srgb, var(--line-strong) 55%, transparent);
    border-radius: 24px;
    color: #1f2b29;
    box-shadow: 0 18px 40px -28px rgb(31 54 48 / 28%);
    isolation: isolate;
  }
  .mobile-study-home__scene {
    position: absolute;
    inset: 0;
    z-index: -1;
    opacity: 0.92;
  }
  .mobile-study-home__top {
    display: flex;
    align-items: flex-start;
    justify-content: space-between;
    gap: 24px;
  }
  .mobile-study-home__headline {
    max-width: 600px;
  }
  .mobile-study-home__eyebrow {
    display: inline-flex;
    align-items: center;
    padding: 4px 11px;
    border: 1px solid rgb(255 255 255 / 60%);
    border-radius: 999px;
    background: rgb(255 255 255 / 58%);
    color: #365653;
    font-size: 12px;
    font-weight: 500;
    backdrop-filter: blur(8px);
  }
  .mobile-study-home__headline h1 {
    margin: 12px 0 0;
    font-size: clamp(28px, 2.7vw, 36px);
    font-weight: 700;
    line-height: 1.3;
    letter-spacing: 0.02em;
    color: #1b2827;
  }
  .mobile-study-home__headline p {
    margin: 8px 0 0;
    color: #425a5b;
    font-size: 14px;
    line-height: 1.65;
  }
  .mobile-study-home__quick-links {
    display: flex;
    flex-wrap: wrap;
    justify-content: flex-end;
    gap: 8px;
    max-width: 340px;
    padding-top: 2px;
  }
  .mobile-study-home__chip {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    min-height: 36px;
    padding: 0 13px;
    border: 1px solid rgb(255 255 255 / 65%);
    border-radius: 999px;
    background: rgb(255 255 255 / 64%);
    color: #263938;
    font-size: 13px;
    font-weight: 500;
    text-decoration: none;
    backdrop-filter: blur(10px);
    transition:
      background-color 0.18s ease,
      transform 0.18s ease,
      color 0.18s ease;
  }
  .mobile-study-home__chip:hover {
    background: rgb(255 255 255 / 90%);
    color: var(--brand);
    transform: translateY(-1px);
  }
  .mobile-study-home__actions {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: 14px;
    margin-top: 26px;
  }
  .mobile-study-home__action {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    justify-content: space-between;
    gap: 10px;
    min-width: 0;
    min-height: 92px;
    padding: 16px 20px;
    border: 1px solid rgb(255 255 255 / 68%);
    border-radius: 16px;
    background: rgb(255 255 255 / 74%);
    color: inherit;
    font: inherit;
    text-align: left;
    text-decoration: none;
    cursor: pointer;
    backdrop-filter: blur(12px);
    box-shadow: 0 8px 20px -16px rgb(24 44 42 / 35%);
    transition:
      background-color 0.2s ease,
      transform 0.2s ease,
      box-shadow 0.2s ease;
  }
  .mobile-study-home__action--primary {
    border-color: color-mix(in srgb, var(--brand) 26%, rgb(255 255 255 / 80%));
    background: linear-gradient(145deg, rgb(255 250 245 / 90%), rgb(255 241 230 / 84%));
  }
  .mobile-study-home__action-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    width: 100%;
    gap: 8px;
  }
  .mobile-study-home__action strong {
    font-size: 16px;
    font-weight: 650;
    line-height: 1.4;
    color: #1f2b29;
  }
  .mobile-study-home__action-arrow {
    color: #5a7272;
    transition:
      transform 0.18s ease,
      color 0.18s ease;
  }
  .mobile-study-home__action:enabled:hover .mobile-study-home__action-arrow,
  a.mobile-study-home__action:hover .mobile-study-home__action-arrow {
    color: var(--brand);
    transform: translateX(3px);
  }
  .mobile-study-home__count {
    color: var(--brand);
    font-size: 23px;
    font-weight: 700;
    line-height: 1.2;
    font-variant-numeric: tabular-nums;
  }
  .mobile-study-home__count small {
    color: #516667;
    font-size: 12px;
    font-weight: 500;
  }
  .mobile-study-home__count.mobile-study-home__start,
  .mobile-study-home__count .mobile-study-home__start {
    font-size: 14px;
    font-weight: 600;
    line-height: 1.6;
  }
  .mobile-study-home__action:enabled:hover,
  a.mobile-study-home__action:hover {
    background: rgb(255 255 255 / 92%);
    transform: translateY(-2px);
    box-shadow: 0 14px 26px -18px rgb(24 44 42 / 42%);
  }
  .mobile-study-home__action:focus-visible {
    outline: 2px solid var(--brand);
    outline-offset: 4px;
  }
  .mobile-study-home__action:active {
    transform: scale(0.98);
  }
  .mobile-study-home__action:disabled {
    opacity: 0.7;
    cursor: wait;
  }
  .mobile-study-home__notice {
    margin: 12px 0 0;
    color: #526769;
    font-size: 12px;
  }
}
@media (min-width: 761px) and (max-width: 960px) {
  .mobile-study-home__top {
    flex-direction: column;
  }
  .mobile-study-home__quick-links {
    justify-content: flex-start;
    max-width: none;
  }
}
@media (max-width: 760px) {
  .mobile-study-home {
    position: relative;
    display: block;
    min-height: 100svh;
    margin-top: calc(-1 * var(--shell-header-height, 56px));
    overflow: hidden;
    color: #232a2b;
    isolation: isolate;
  }
  .mobile-study-home__scene {
    position: absolute;
    inset: 0;
    z-index: -1;
  }
  .mobile-study-home__top {
    position: absolute;
    inset: 24% 20px auto;
    text-align: center;
  }
  .mobile-study-home__eyebrow {
    display: inline-block;
    padding: 3px 10px;
    border-radius: 999px;
    background: rgb(255 255 255 / 54%);
    color: #466062;
    font-size: 11px;
    backdrop-filter: blur(8px);
  }
  .mobile-study-home__headline h1 {
    margin: 10px 0 0;
    font-size: clamp(28px, 8.2vw, 36px);
    font-weight: 650;
    line-height: 1.35;
    letter-spacing: 0.03em;
  }
  .mobile-study-home__headline p {
    margin: 10px auto 0;
    max-width: 280px;
    color: #4c6265;
    font-size: 12px;
    line-height: 1.6;
  }
  .mobile-study-home__quick-links,
  .mobile-study-home__action--desktop,
  .mobile-study-home__action-arrow {
    display: none;
  }
  .mobile-study-home__count.mobile-study-home__start {
    font-size: 13px;
    line-height: 1.6;
  }
  .mobile-study-home__actions {
    position: absolute;
    right: 16px;
    bottom: calc(104px + env(safe-area-inset-bottom));
    left: 16px;
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 14px;
  }
  .mobile-study-home__action {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    justify-content: center;
    gap: 2px;
    min-width: 0;
    min-height: 78px;
    padding: 12px 16px;
    border: 1px solid rgb(255 255 255 / 55%);
    border-radius: 14px;
    background: rgb(252 254 253 / 62%);
    color: inherit;
    font: inherit;
    text-align: left;
    cursor: pointer;
    backdrop-filter: blur(12px);
    transition:
      background-color 0.2s ease,
      transform 0.2s ease;
  }
  .mobile-study-home__action strong {
    font-size: 19px;
    font-weight: 650;
    line-height: 1.4;
  }
  .mobile-study-home__count {
    color: var(--mobile-accent);
    font-size: 21px;
    font-weight: 650;
    line-height: 1.2;
    font-variant-numeric: tabular-nums;
  }
  .mobile-study-home__count small {
    font-size: 11px;
    font-weight: 400;
  }
  .mobile-study-home__action:active {
    transform: scale(0.98);
    background: rgb(255 255 255 / 78%);
  }
  .mobile-study-home__action:disabled {
    opacity: 0.7;
    cursor: wait;
  }
  .mobile-study-home__notice {
    position: absolute;
    bottom: calc(194px + env(safe-area-inset-bottom));
    right: 20px;
    left: 20px;
    margin: 0;
    color: #526769;
    font-size: 12px;
    text-align: center;
  }
}
@media (min-width: 761px) and (prefers-reduced-motion: reduce) {
  .mobile-study-home__action,
  .mobile-study-home__chip {
    transition: none;
  }
}
</style>
