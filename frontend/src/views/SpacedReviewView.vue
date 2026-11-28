<template>
  <section class="learning-page review-view" aria-labelledby="review-view-title">
    <header class="page-header">
      <div>
        <h1 id="review-view-title" class="page-title">间隔复习</h1>
        <p class="page-desc">基于 SM-2 艾宾浩斯遗忘曲线，自动调度错题、薄弱知识点与记忆闪卡的下次复习时间。</p>
      </div>
      <div class="toolbar toolbar--flush">
        <el-button :loading="syncing" @click="handleSync">同步错题与知识点</el-button>
        <el-button type="primary" @click="createDialogVisible = true">
          <AppIcon name="plus" :size="16" />新建闪卡
        </el-button>
      </div>
    </header>

    <div class="review-summary-grid" role="region" aria-label="复习概览指标">
      <div class="review-metric-card surface">
        <span>今日待复习</span>
        <strong>{{ overviewLoading ? '—' : (overview?.dueCount ?? 0) }}</strong>
        <small>
          错题 {{ overview?.dueWrongQuestionCount ?? 0 }} · 知识点 {{ overview?.dueKnowledgePointCount ?? 0 }} · 闪卡
          {{ overview?.dueFlashcardCount ?? 0 }}
        </small>
      </div>
      <div class="review-metric-card surface">
        <span>今日已完成</span>
        <strong>{{ overviewLoading ? '—' : (overview?.reviewedTodayCount ?? 0) }}</strong>
        <small>连续复习 {{ overview?.streakDays ?? 0 }} 天</small>
      </div>
      <div class="review-metric-card surface">
        <span>记忆卡库</span>
        <strong>{{ overviewLoading ? '—' : (overview?.totalActiveCards ?? 0) }}</strong>
        <small>长期掌握 {{ overview?.masteredCards ?? 0 }} 张</small>
      </div>
      <div class="review-metric-card review-forecast-card surface">
        <span>未来 7 天复习负荷</span>
        <div class="review-forecast-bars" role="img" aria-label="未来 7 天复习计划柱状图">
          <div
            v-for="(day, index) in forecastBars"
            :key="day.date"
            class="review-forecast-day"
            :class="{ 'is-today': index === 0 }"
          >
            <span class="review-forecast-track">
              <span
                class="review-forecast-bar"
                :style="{ height: day.height }"
                :title="`${day.date}：${day.count} 张`"
              />
            </span>
            <small>{{ day.label }}</small>
          </div>
        </div>
      </div>
    </div>

    <div class="review-mode-tabs" role="tablist" aria-label="复习视图切换">
      <button type="button" role="tab" :aria-selected="activeTab === 'queue'" @click="activeTab = 'queue'">
        今日刷卡（{{ overview?.dueCount ?? 0 }}）
      </button>
      <button type="button" role="tab" :aria-selected="activeTab === 'deck'" @click="switchToDeck">全部卡片库</button>
    </div>

    <template v-if="activeTab === 'queue'">
      <div v-if="overviewLoading && !overview" class="state-block surface">正在根据遗忘曲线生成今日复习队列…</div>
      <EmptyState v-else-if="overviewError" variant="error" title="复习队列暂时无法加载" :description="overviewError">
        <el-button type="primary" @click="loadOverview">重新加载</el-button>
      </EmptyState>
      <FlashcardReviewStage
        v-else
        :card="currentDueCard"
        :remaining-count="dueQueue.length"
        :rating-loading="ratingLoading"
        @rate="handleRateCard"
        @create="createDialogVisible = true"
        @sync="handleSync"
      />
    </template>

    <div v-else class="workspace-panel">
      <div class="workspace-toolbar workspace-toolbar--filter">
        <div class="filter-bar" role="search" aria-label="筛选记忆卡片">
          <el-input
            v-model="filters.keyword"
            clearable
            placeholder="搜索题干、知识点或资料"
            aria-label="搜索记忆卡片"
            @keyup.enter="autoQuery.runNow"
          >
            <template #prefix><AppIcon name="search" :size="16" /></template>
          </el-input>
          <el-select v-model="filters.sourceType" clearable placeholder="全部来源" aria-label="按来源筛选">
            <el-option v-for="(label, value) in SOURCE_TYPE_LABELS" :key="value" :label="label" :value="value" />
          </el-select>
          <el-select v-model="filters.status" placeholder="全部状态" aria-label="按状态筛选">
            <el-option label="全部状态" value="ALL" />
            <el-option label="现在待复习" value="DUE" />
            <el-option label="复习中" value="ACTIVE" />
            <el-option label="已掌握" value="MASTERED" />
            <el-option label="已暂停" value="SUSPENDED" />
          </el-select>
        </div>
        <el-button text :loading="deckLoading" @click="loadDeck">
          <AppIcon v-if="!deckLoading" name="refresh" :size="16" />刷新
        </el-button>
      </div>

      <div v-if="deckLoading" class="state-block" role="status">正在加载记忆卡片…</div>
      <EmptyState v-else-if="deckError" variant="error" title="卡片库暂时无法加载" :description="deckError">
        <el-button type="primary" @click="loadDeck">重新加载</el-button>
      </EmptyState>
      <EmptyState
        v-else-if="!deckCards.length"
        icon="spark"
        title="还没有匹配的记忆卡片"
        description="点击上方「新建闪卡」，或在学习总结、个人笔记中一键转成闪卡。"
      >
        <el-button type="primary" @click="createDialogVisible = true">新建闪卡</el-button>
      </EmptyState>
      <ul v-else class="review-deck-list">
        <li v-for="card in deckCards" :key="card.id" class="review-deck-item">
          <div class="review-deck-item__main">
            <div class="review-deck-item__meta">
              <span class="review-badge review-badge--brand">{{ formatReviewSourceType(card.sourceType) }}</span>
              <span class="review-badge" :class="{ 'review-badge--due': card.dueNow }">
                {{ formatNextReviewBadge(card) }}
              </span>
              <span v-if="card.knowledgePoint" class="review-badge">{{ card.knowledgePoint }}</span>
              <span class="review-deck-item__stats">
                留存 {{ card.retentionPercent }}% · 间隔 {{ formatIntervalDays(card.intervalDays) }} · EF
                {{ Number(card.easeFactor || 2.5).toFixed(2) }}
              </span>
            </div>
            <h3>{{ card.frontText }}</h3>
            <p>{{ card.backText }}</p>
          </div>
          <div class="review-deck-item__actions">
            <el-button v-if="card.status !== 'SUSPENDED'" size="small" text @click="toggleStatus(card, 'SUSPENDED')">
              暂停
            </el-button>
            <el-button v-else size="small" text type="primary" @click="toggleStatus(card, 'ACTIVE')">恢复</el-button>
            <el-button size="small" text type="danger" @click="handleDelete(card)">删除</el-button>
          </div>
        </li>
      </ul>

      <footer v-if="!deckLoading && !deckError && deckTotal > 0" class="workspace-pagination">
        <span class="workspace-pagination__meta">共 {{ deckTotal }} 张卡片</span>
        <el-pagination
          v-model:current-page="page.current"
          v-model:page-size="page.size"
          :page-sizes="[12, 24, 48]"
          :pager-count="5"
          layout="sizes, prev, pager, next"
          :total="deckTotal"
          @current-change="loadDeck"
          @size-change="loadDeck"
        />
      </footer>
    </div>

    <ReviewCardCreateDialog v-model="createDialogVisible" :materials="materials" @created="handleCardCreated" />
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  deleteReviewCardApi,
  getReviewCardPageApi,
  getReviewTodayApi,
  rateReviewCardApi,
  syncReviewCardsApi,
  updateReviewCardStatusApi,
  type ReviewCardItem,
  type ReviewCardStatus,
  type ReviewRating,
  type ReviewSourceType,
  type ReviewTodayOverview
} from '@/api/modules/review'
import AppIcon from '@/components/AppIcon.vue'
import EmptyState from '@/components/EmptyState.vue'
import FlashcardReviewStage from '@/components/review/FlashcardReviewStage.vue'
import ReviewCardCreateDialog from '@/components/review/ReviewCardCreateDialog.vue'
import {
  SOURCE_TYPE_LABELS,
  formatIntervalDays,
  formatNextReviewBadge,
  formatReviewSourceType
} from '@/components/review/reviewHelpers'
import { useAutoListQuery } from '@/composables/useAutoListQuery'
import { useLatestRequest } from '@/composables/useLatestRequest'
import { useParsedMaterials } from '@/composables/useParsedMaterials'
import { confirmDanger } from '@/utils/confirm'
import { getErrorMessage } from '@/utils/errorMessage'

const WEEKDAYS = ['日', '一', '二', '三', '四', '五', '六']

const { materials, load: loadMaterials } = useParsedMaterials()
const activeTab = ref<'queue' | 'deck'>('queue')
const overview = ref<ReviewTodayOverview | null>(null)
const overviewLoading = ref(true)
const overviewError = ref('')
const ratingLoading = ref(false)
const syncing = ref(false)
const createDialogVisible = ref(false)

const deckCards = ref<ReviewCardItem[]>([])
const deckTotal = ref(0)
const deckLoading = ref(false)
const deckError = ref('')
const page = reactive({ current: 1, size: 12 })
const filters = reactive({
  keyword: '',
  sourceType: '' as ReviewSourceType | '',
  status: 'ALL' as 'DUE' | 'ACTIVE' | 'MASTERED' | 'SUSPENDED' | 'ALL'
})

const overviewRequest = useLatestRequest()
const deckRequest = useLatestRequest()
let disposed = false

const dueQueue = computed(() => overview.value?.dueCards || [])
const currentDueCard = computed(() => dueQueue.value[0] || null)

const forecastBars = computed(() => {
  const days = overview.value?.forecastDays || []
  const max = Math.max(1, ...days.map((d) => d.count))
  return days.map((day, index) => {
    const weekday = WEEKDAYS[new Date(`${day.date}T00:00:00Z`).getUTCDay()] ?? ''
    return {
      date: day.date,
      count: day.count,
      label: index === 0 ? '今' : weekday,
      height: day.count > 0 ? `${Math.max(16, Math.round((day.count / max) * 100))}%` : '4px'
    }
  })
})

const loadOverview = async () => {
  const reqId = overviewRequest.begin()
  overviewLoading.value = true
  overviewError.value = ''
  try {
    const res = await getReviewTodayApi(30)
    if (disposed || !overviewRequest.isLatest(reqId)) return
    overview.value = res.data.data
  } catch (error) {
    if (!disposed && overviewRequest.isLatest(reqId)) {
      overviewError.value = getErrorMessage(error, '暂时无法加载今日复习计划')
    }
  } finally {
    if (!disposed && overviewRequest.isLatest(reqId)) overviewLoading.value = false
  }
}

const loadDeck = async () => {
  const reqId = deckRequest.begin()
  deckLoading.value = true
  deckError.value = ''
  try {
    const res = await getReviewCardPageApi({
      current: page.current,
      size: page.size,
      sourceType: filters.sourceType || undefined,
      status: filters.status,
      keyword: filters.keyword.trim() || undefined
    })
    if (disposed || !deckRequest.isLatest(reqId)) return
    deckCards.value = res.data.data.records || []
    deckTotal.value = res.data.data.total || 0
  } catch (error) {
    if (!disposed && deckRequest.isLatest(reqId)) {
      deckError.value = getErrorMessage(error, '暂时无法读取记忆卡片库')
    }
  } finally {
    if (!disposed && deckRequest.isLatest(reqId)) deckLoading.value = false
  }
}

const autoQuery = useAutoListQuery([() => filters.keyword, () => filters.sourceType, () => filters.status], () => {
  if (activeTab.value !== 'deck') return
  page.current = 1
  return loadDeck()
})

const switchToDeck = () => {
  activeTab.value = 'deck'
  void loadDeck()
}

const handleRateCard = async (cardId: number, quality: ReviewRating) => {
  if (ratingLoading.value) return
  ratingLoading.value = true
  try {
    const res = await rateReviewCardApi(cardId, quality)
    const updated = res.data.data
    const nextHint = quality === 1 ? '10 分钟后再次巩固' : `下次复习：${formatIntervalDays(updated.intervalDays)}`
    ElMessage.success(`已记录复习进度（${nextHint}）`)
    await loadOverview()
    if (activeTab.value === 'deck') void loadDeck()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '提交复习评分失败'))
  } finally {
    ratingLoading.value = false
  }
}

const handleSync = async () => {
  if (syncing.value) return
  syncing.value = true
  try {
    const res = await syncReviewCardsApi()
    const count = res.data.data?.syncedCount ?? 0
    ElMessage.success(count > 0 ? `已新同步 ${count} 张待复习卡片` : '错题与薄弱知识点已是最新')
    await loadOverview()
    if (activeTab.value === 'deck') await loadDeck()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '同步失败，请稍后重试'))
  } finally {
    syncing.value = false
  }
}

const handleCardCreated = async () => {
  await loadOverview()
  if (activeTab.value === 'deck') await loadDeck()
}

const toggleStatus = async (card: ReviewCardItem, status: ReviewCardStatus) => {
  try {
    await updateReviewCardStatusApi(card.id, status)
    ElMessage.success(status === 'SUSPENDED' ? '卡片已暂停' : '卡片已恢复复习')
    await Promise.all([loadOverview(), loadDeck()])
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '更新卡片状态失败'))
  }
}

const handleDelete = async (card: ReviewCardItem) => {
  const confirmed = await confirmDanger('删除后这张记忆卡片将移出复习计划，确定删除吗？')
  if (!confirmed) return
  try {
    await deleteReviewCardApi(card.id)
    ElMessage.success('卡片已删除')
    await Promise.all([loadOverview(), loadDeck()])
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '删除卡片失败'))
  }
}

onMounted(() => {
  void Promise.all([loadOverview(), loadMaterials()])
})

onUnmounted(() => {
  disposed = true
  overviewRequest.invalidate()
  deckRequest.invalidate()
})
</script>

<style scoped>
.review-summary-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 20px;
}
.review-metric-card {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 18px 20px;
  border-radius: 16px;
}
.review-metric-card > span {
  color: var(--muted);
  font-size: 13px;
}
.review-metric-card > strong {
  color: var(--text);
  font-size: 30px;
  font-weight: 600;
  line-height: 1.15;
  font-variant-numeric: tabular-nums;
}
.review-metric-card > small {
  color: var(--muted);
  font-size: 12px;
  line-height: 1.5;
}
.review-forecast-bars {
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  gap: 6px;
  margin-top: 4px;
}
.review-forecast-day {
  display: grid;
  justify-items: center;
  gap: 4px;
}
.review-forecast-track {
  display: flex;
  align-items: flex-end;
  justify-content: center;
  width: 100%;
  height: 44px;
}
.review-forecast-bar {
  width: 12px;
  border-radius: 4px 4px 2px 2px;
  background: color-mix(in srgb, var(--blue) 42%, var(--panel));
}
.review-forecast-day.is-today .review-forecast-bar {
  background: var(--brand);
}
.review-forecast-day small {
  color: var(--muted);
  font-size: 11px;
}
.review-mode-tabs {
  display: flex;
  gap: 8px;
  margin-bottom: 16px;
}
.review-mode-tabs button {
  min-height: 42px;
  padding: 0 18px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--panel);
  color: var(--muted);
  font: inherit;
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
}
.review-mode-tabs button[aria-selected='true'] {
  border-color: var(--brand);
  background: var(--brand-light);
  color: var(--brand);
  font-weight: 600;
}
.review-deck-list {
  margin: 0;
  padding: 0;
  list-style: none;
}
.review-deck-item {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  padding: 18px 20px;
  border-bottom: 1px solid var(--line);
}
.review-deck-item:last-child {
  border-bottom: 0;
}
.review-deck-item__main {
  flex: 1;
  min-width: 0;
}
.review-deck-item__meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-bottom: 8px;
}
.review-badge {
  display: inline-flex;
  align-items: center;
  min-height: 24px;
  padding: 0 8px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 12px;
}
.review-badge--brand {
  background: var(--blue-soft);
  color: var(--blue);
  font-weight: 600;
}
.review-badge--due {
  background: var(--brand-light);
  color: var(--brand);
  font-weight: 600;
}
.review-deck-item__stats {
  color: var(--muted);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}
.review-deck-item h3 {
  margin: 0 0 6px;
  color: var(--text);
  font-size: 15px;
  font-weight: 600;
  line-height: 1.55;
  overflow-wrap: anywhere;
}
.review-deck-item p {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  overflow: hidden;
  margin: 0;
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.65;
}
.review-deck-item__actions {
  display: flex;
  flex: 0 0 auto;
  gap: 4px;
}
@media (max-width: 980px) {
  .review-summary-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 760px) {
  .review-summary-grid {
    grid-template-columns: 1fr;
  }
  .review-deck-item {
    flex-direction: column;
    padding: 16px;
  }
}
</style>
