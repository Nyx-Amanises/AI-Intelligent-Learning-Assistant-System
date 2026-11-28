<template>
  <section class="mobile-study-home" aria-labelledby="mobile-study-title">
    <StudyLandscape class="mobile-study-home__scene" />
    <div class="mobile-study-home__top">
      <p class="mobile-study-home__date">{{ todayLabel }}</p>
      <h1 id="mobile-study-title">{{ headingText }}</h1>
      <p class="mobile-study-home__subtitle">{{ subtitleText }}</p>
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
          <AppIcon name="arrow-right" :size="16" class="mobile-study-home__action-arrow" />
        </span>
        <span v-if="loading" class="mobile-study-home__count">准备中…</span>
        <span v-else-if="practice" class="mobile-study-home__count"
          >{{ answeredCount }} / {{ practice.answered.length }} <small>道已答</small></span
        >
        <span v-else-if="error" class="mobile-study-home__count">重新加载</span>
        <span v-else-if="!material" class="mobile-study-home__count mobile-study-home__start">浏览学习资料</span>
        <span v-else class="mobile-study-home__count">{{ materialCount ?? '—' }} <small>份资料</small></span>
      </button>
      <RouterLink :to="{ path: '/review', query: { from: 'home' } }" class="mobile-study-home__action">
        <span class="mobile-study-home__action-head">
          <strong>今日复习</strong>
          <AppIcon name="arrow-right" :size="16" class="mobile-study-home__action-arrow" />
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
          <AppIcon name="arrow-right" :size="16" class="mobile-study-home__action-arrow" />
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

const WEEKDAYS = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'] as const
const todayLabel = computed(() => {
  const now = new Date()
  return `${now.getMonth() + 1} 月 ${now.getDate()} 日 · ${WEEKDAYS[now.getDay()]}`
})

const displayName = computed(() => userStore.profile?.nickname?.trim() || '')
const headingText = computed(() => {
  const hour = new Date().getHours()
  const greeting = hour < 6 ? '夜深了' : hour < 12 ? '早上好' : hour < 18 ? '下午好' : '晚上好'
  return displayName.value ? `${greeting}，${displayName.value}` : greeting
})

const subtitleText = computed(() => {
  if (props.practice) return `《${props.practice.sessionName}》还有未完成的题目，随时可以继续。`
  if (props.dueReviewCount && props.dueReviewCount > 0)
    return `今天有 ${props.dueReviewCount} 项待复习，按自己的节奏来。`
  if (props.todayPlanTotal && props.todayPlanTotal > 0) {
    return `今日计划已完成 ${props.todayPlanCompleted ?? 0} / ${props.todayPlanTotal} 项。`
  }
  return '选一份资料，或翻翻笔记，开始今天的专注。'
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
    min-height: 276px;
    padding: 34px 36px 28px;
    overflow: hidden;
    border: 1px solid color-mix(in srgb, var(--line) 85%, transparent);
    border-radius: 20px;
    color: #1c2224;
    isolation: isolate;
  }
  .mobile-study-home__scene {
    position: absolute;
    inset: 0;
    z-index: -1;
  }
  .mobile-study-home__top {
    max-width: 560px;
  }
  .mobile-study-home__date {
    margin: 0;
    color: #4f5d61;
    font-size: 13px;
    font-weight: 500;
    letter-spacing: 0.02em;
  }
  .mobile-study-home__top h1 {
    margin: 8px 0 0;
    font-size: clamp(28px, 2.5vw, 34px);
    font-weight: 650;
    line-height: 1.28;
    letter-spacing: -0.015em;
    color: #181e20;
  }
  .mobile-study-home__subtitle {
    margin: 8px 0 0;
    color: #455256;
    font-size: 14px;
    line-height: 1.6;
  }
  .mobile-study-home__actions {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: 12px;
    margin-top: 28px;
  }
  .mobile-study-home__action {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    justify-content: space-between;
    gap: 8px;
    min-width: 0;
    min-height: 86px;
    padding: 15px 18px;
    border: 1px solid rgb(255 255 255 / 72%);
    border-radius: 14px;
    background: rgb(255 255 255 / 76%);
    color: inherit;
    font: inherit;
    text-align: left;
    text-decoration: none;
    cursor: pointer;
    backdrop-filter: blur(12px);
    transition:
      background-color 0.18s ease,
      border-color 0.18s ease,
      transform 0.18s ease;
  }
  .mobile-study-home__action--primary {
    background: rgb(255 255 255 / 88%);
  }
  .mobile-study-home__action-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    width: 100%;
    gap: 8px;
  }
  .mobile-study-home__action strong {
    font-size: 15px;
    font-weight: 600;
    line-height: 1.4;
    color: #1c2224;
  }
  .mobile-study-home__action-arrow {
    color: #6b787c;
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
    color: #1c2224;
    font-size: 22px;
    font-weight: 650;
    line-height: 1.2;
    font-variant-numeric: tabular-nums;
  }
  .mobile-study-home__action--primary .mobile-study-home__count {
    color: var(--brand);
  }
  .mobile-study-home__count small {
    color: #5b686c;
    font-size: 12px;
    font-weight: 450;
  }
  .mobile-study-home__count.mobile-study-home__start,
  .mobile-study-home__count .mobile-study-home__start {
    font-size: 14px;
    font-weight: 550;
    line-height: 1.6;
  }
  .mobile-study-home__action:enabled:hover,
  a.mobile-study-home__action:hover {
    border-color: rgb(255 255 255 / 95%);
    background: rgb(255 255 255 / 94%);
    transform: translateY(-1px);
  }
  .mobile-study-home__action:focus-visible {
    outline: 2px solid var(--brand);
    outline-offset: 3px;
  }
  .mobile-study-home__action:active {
    transform: scale(0.99);
  }
  .mobile-study-home__action:disabled {
    opacity: 0.7;
    cursor: wait;
  }
  .mobile-study-home__notice {
    margin: 12px 0 0;
    color: #526165;
    font-size: 12px;
  }
}

@media (max-width: 760px) {
  .mobile-study-home {
    position: relative;
    display: block;
    min-height: 100svh;
    margin-top: calc(-1 * var(--shell-header-height, 56px));
    overflow: hidden;
    color: #1c2224;
    isolation: isolate;
  }
  .mobile-study-home__scene {
    position: absolute;
    inset: 0;
    z-index: -1;
  }
  .mobile-study-home__top {
    position: absolute;
    inset: 25% 24px auto;
    text-align: center;
  }
  .mobile-study-home__date {
    margin: 0;
    color: #4b5a5f;
    font-size: 12px;
    font-weight: 500;
  }
  .mobile-study-home__top h1 {
    margin: 8px 0 0;
    font-size: clamp(28px, 8vw, 35px);
    font-weight: 650;
    line-height: 1.3;
    letter-spacing: -0.01em;
  }
  .mobile-study-home__subtitle {
    margin: 10px auto 0;
    max-width: 280px;
    color: #465559;
    font-size: 13px;
    line-height: 1.6;
  }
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
    gap: 12px;
  }
  .mobile-study-home__action {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    justify-content: center;
    gap: 4px;
    min-width: 0;
    min-height: 78px;
    padding: 13px 16px;
    border: 1px solid rgb(255 255 255 / 66%);
    border-radius: 14px;
    background: rgb(255 255 255 / 72%);
    color: inherit;
    font: inherit;
    text-align: left;
    text-decoration: none;
    cursor: pointer;
    backdrop-filter: blur(12px);
    transition:
      background-color 0.18s ease,
      transform 0.18s ease;
  }
  .mobile-study-home__action strong {
    font-size: 17px;
    font-weight: 600;
    line-height: 1.35;
  }
  .mobile-study-home__count {
    color: var(--mobile-accent, var(--brand));
    font-size: 20px;
    font-weight: 650;
    line-height: 1.2;
    font-variant-numeric: tabular-nums;
  }
  .mobile-study-home__count small {
    color: #5b686c;
    font-size: 11px;
    font-weight: 450;
  }
  .mobile-study-home__action:active {
    transform: scale(0.98);
    background: rgb(255 255 255 / 88%);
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
    color: #4f5e62;
    font-size: 12px;
    text-align: center;
  }
}

@media (min-width: 761px) and (prefers-reduced-motion: reduce) {
  .mobile-study-home__action {
    transition: none;
  }
}
</style>
