<template>
  <div class="usage-dashboard">
    <!-- 图2 风格顶部轻量工具栏：左侧视图胶囊，右侧时间胶囊 + 筛选按钮 + 刷新 -->
    <div class="usage-dashboard__topbar">
      <div class="usage-dashboard__tabs" role="tablist" aria-label="模型分析视角">
        <button
          type="button"
          role="tab"
          :aria-selected="boardScope === 'overview'"
          :class="{ 'is-active': boardScope === 'overview' }"
          @click="boardScope = 'overview'"
        >
          模型调用分析
        </button>
        <button
          type="button"
          role="tab"
          :aria-selected="boardScope === 'split'"
          :class="{ 'is-active': boardScope === 'split' }"
          @click="boardScope = 'split'"
        >
          分流分布
        </button>
        <button
          type="button"
          role="tab"
          :aria-selected="boardScope === 'users'"
          :class="{ 'is-active': boardScope === 'users' }"
          @click="boardScope = 'users'"
        >
          用户用量
        </button>
      </div>

      <div class="usage-dashboard__tools">
        <CompactDateRangePicker
          v-model="dateRange"
          align="right"
          @change="handleDateRangeChange"
        />

        <div ref="filterPopoverRef" class="filter-popover-wrap">
          <button
            type="button"
            class="pill-tool-btn"
            :class="{ 'is-active': filterOpen || activeExtraFilterCount > 0 }"
            :aria-expanded="filterOpen"
            @click="filterOpen = !filterOpen"
          >
            <AppIcon name="filter" :size="14" />
            <span>筛选</span>
            <span v-if="activeExtraFilterCount > 0" class="pill-tool-btn__dot">{{ activeExtraFilterCount }}</span>
          </button>

          <Transition name="filter-pop">
            <div v-if="filterOpen" class="filter-popover" role="dialog" aria-label="高级筛选">
              <div class="filter-popover__row">
                <label>模型名称</label>
                <el-select
                  v-model="filters.modelName"
                  clearable
                  placeholder="全部模型"
                  size="small"
                  @change="loadOverview"
                >
                  <el-option v-for="m in overview?.availableModels || []" :key="m" :label="m" :value="m" />
                </el-select>
              </div>
              <div class="filter-popover__row">
                <label>业务场景</label>
                <el-select
                  v-model="filters.bizScene"
                  clearable
                  placeholder="全部业务场景"
                  size="small"
                  @change="loadOverview"
                >
                  <el-option v-for="s in SCENE_OPTIONS" :key="s.value" :label="s.label" :value="s.value" />
                </el-select>
              </div>
              <div class="filter-popover__actions">
                <button type="button" class="filter-popover__clear" @click="clearExtraFilters">重置筛选</button>
                <button type="button" class="filter-popover__done" @click="filterOpen = false">完成</button>
              </div>
            </div>
          </Transition>
        </div>

        <button
          type="button"
          class="pill-tool-btn"
          :disabled="loading"
          title="刷新数据"
          aria-label="刷新数据"
          @click="loadOverview"
        >
          <AppIcon name="refresh" :size="14" />
          <span>刷新</span>
        </button>
      </div>
    </div>

    <div v-if="loading && !overview" class="surface usage-dashboard__state">正在统计全站 AI 调用用量…</div>
    <div v-else-if="error && !overview" class="surface usage-dashboard__state usage-dashboard__state--err">
      <span>{{ error }}</span>
      <el-button size="small" @click="loadOverview">重新加载</el-button>
    </div>

    <template v-else-if="overview">
      <!-- 核心 7 指标一体式 KPI 横条（复刻图6圆形浅彩底 + 精致线性图标） -->
      <section class="kpi-strip surface" aria-label="核心用量指标">
        <div class="kpi-tile">
          <div class="kpi-tile__head">
            <span class="kpi-icon kpi-icon--blue"><AppIcon name="hash" :size="14" /></span>
            <span>总数</span>
          </div>
          <strong class="kpi-tile__val">{{ formatCount(overview.totalCalls) }}</strong>
          <small class="kpi-tile__sub">成功 {{ overview.successCalls }} · 失败 {{ overview.failedCalls }}</small>
        </div>

        <div class="kpi-tile">
          <div class="kpi-tile__head">
            <span class="kpi-icon kpi-icon--mint"><AppIcon name="coins" :size="14" /></span>
            <span>总额度</span>
          </div>
          <strong class="kpi-tile__val">${{ formatCostDisplay(overview.estimatedCost) }}</strong>
          <small class="kpi-tile__sub">按档案或参考单价估算</small>
        </div>

        <div class="kpi-tile">
          <div class="kpi-tile__head">
            <span class="kpi-icon kpi-icon--purple"><AppIcon name="layers" :size="14" /></span>
            <span>总 TOKEN 数</span>
          </div>
          <strong class="kpi-tile__val">{{ formatCompactTokens(overview.totalTokens) }}</strong>
          <small class="kpi-tile__sub">入 {{ formatCompactTokens(overview.inputTokens) }} · 出 {{ formatCompactTokens(overview.outputTokens) }}</small>
        </div>

        <div class="kpi-tile">
          <div class="kpi-tile__head">
            <span class="kpi-icon kpi-icon--indigo"><AppIcon name="cache-in" :size="14" /></span>
            <span>缓存读取</span>
          </div>
          <strong class="kpi-tile__val">{{ formatCompactTokens(overview.cachedTokens) }}</strong>
          <small class="kpi-tile__sub">Prompt Cache 命中</small>
        </div>

        <div class="kpi-tile">
          <div class="kpi-tile__head">
            <span class="kpi-icon kpi-icon--teal"><AppIcon name="check-circle" :size="14" /></span>
            <span>成功率</span>
          </div>
          <strong class="kpi-tile__val">{{ overview.successRate.toFixed(1) }}%</strong>
          <small class="kpi-tile__sub">真实接口返回统计</small>
        </div>

        <div class="kpi-tile">
          <div class="kpi-tile__head">
            <span class="kpi-icon kpi-icon--sky"><AppIcon name="gauge" :size="14" /></span>
            <span>平均 RPM</span>
          </div>
          <strong class="kpi-tile__val">{{ overview.avgRpm.toFixed(2) }}</strong>
          <small class="kpi-tile__sub">平均耗时 {{ formatLatency(overview.avgLatencyMs) }}</small>
        </div>

        <div class="kpi-tile">
          <div class="kpi-tile__head">
            <span class="kpi-icon kpi-icon--amber"><AppIcon name="bolt" :size="14" /></span>
            <span>平均 TPM</span>
          </div>
          <strong class="kpi-tile__val">{{ formatCompactNumber(overview.avgTpm) }}</strong>
          <small class="kpi-tile__sub">每分钟 Token 数</small>
        </div>
      </section>

      <template v-if="boardScope === 'overview'">
        <!-- 图表卡片 1：消耗分布 -->
        <section class="chart-card surface" aria-labelledby="usage-cost-title">
          <header class="chart-card__head">
            <div class="chart-card__title-wrap">
              <span class="chart-badge chart-badge--mint"><AppIcon name="bar-chart" :size="14" /></span>
              <h2 id="usage-cost-title">消耗分布</h2>
              <span class="chart-card__total">
                {{
                  consumeMetric === 'tokens'
                    ? `总计：${formatCompactTokens(overview.totalTokens)} Tokens`
                    : `总计：$${formatCostDisplay(overview.estimatedCost)}`
                }}
              </span>
            </div>
            <div class="chart-card__controls">
              <div class="segmented-pills" role="group" aria-label="消耗指标">
                <button type="button" :class="{ 'is-active': consumeMetric === 'tokens' }" @click="consumeMetric = 'tokens'">
                  Token
                </button>
                <button type="button" :class="{ 'is-active': consumeMetric === 'cost' }" @click="consumeMetric = 'cost'">
                  预估费用
                </button>
              </div>
              <div class="segmented-pills" role="group" aria-label="消耗图表类型">
                <button type="button" :class="{ 'is-active': consumeChartMode === 'bar' }" @click="consumeChartMode = 'bar'">
                  <AppIcon name="bar-chart" :size="13" />
                  <span>柱状图</span>
                </button>
                <button type="button" :class="{ 'is-active': consumeChartMode === 'area' }" @click="consumeChartMode = 'area'">
                  <AppIcon name="area-chart" :size="13" />
                  <span>面积图</span>
                </button>
              </div>
            </div>
          </header>

          <AiUsageChart
            :points="consumePoints"
            :mode="consumeChartMode"
            :series-name="consumeMetric === 'tokens' ? 'Token 消耗' : '预估费用 (USD)'"
            :value-formatter="consumeMetric === 'tokens' ? formatCompactTokens : (v) => `$${formatCostDisplay(v)}`"
            accent-color="#1677ff"
            aria-label="全站 AI Token 与费用消耗分布图"
          />
        </section>

        <!-- 图表卡片 2：模型调用分析 -->
        <section class="chart-card surface" aria-labelledby="usage-analysis-title">
          <header class="chart-card__head">
            <div class="chart-card__title-wrap">
              <span class="chart-badge chart-badge--purple"><AppIcon name="pie-chart" :size="14" /></span>
              <h2 id="usage-analysis-title">模型调用分析</h2>
              <span class="chart-card__total">总计：{{ overview.totalCalls }}</span>
            </div>
            <div class="segmented-pills" role="group" aria-label="模型调用分析维度">
              <button type="button" :class="{ 'is-active': analysisView === 'trend' }" @click="analysisView = 'trend'">
                调用趋势
              </button>
              <button type="button" :class="{ 'is-active': analysisView === 'model' }" @click="analysisView = 'model'">
                模型分布
              </button>
              <button type="button" :class="{ 'is-active': analysisView === 'scene' }" @click="analysisView = 'scene'">
                业务场景
              </button>
            </div>
          </header>

          <template v-if="analysisView === 'trend'">
            <p class="chart-card__sub-title">调用趋势</p>
            <AiUsageChart
              :points="callTrendPoints"
              mode="area"
              series-name="调用次数"
              :value-formatter="(v) => `${Math.round(v)} 次`"
              accent-color="#1677ff"
              aria-label="全站 AI 调用次数趋势图"
            />
          </template>

          <div v-else-if="analysisView === 'model'" class="breakdown-list">
            <p v-if="!overview.byModel.length" class="breakdown-empty">当前范围内暂无模型分布数据</p>
            <div v-for="m in overview.byModel" :key="m.modelName" class="breakdown-row">
              <div class="breakdown-row__top">
                <div class="breakdown-row__name">
                  <strong>{{ m.modelName }}</strong>
                  <span class="breakdown-tag">{{ m.callType === 'EMBEDDING' ? '向量' : '对话' }}</span>
                </div>
                <div class="breakdown-row__meta">
                  <span>{{ m.calls }} 次</span>
                  <span>{{ formatCompactTokens(m.totalTokens) }} Tokens</span>
                  <span>${{ formatCostDisplay(m.estimatedCost) }}</span>
                  <span>均耗 {{ formatLatency(m.avgLatencyMs) }}</span>
                  <span>成功率 {{ m.successRate.toFixed(1) }}%</span>
                </div>
              </div>
              <div class="breakdown-track">
                <i :style="{ width: `${modelShare(m.totalTokens)}%` }" />
              </div>
            </div>
          </div>

          <div v-else class="breakdown-list">
            <p v-if="!overview.byScene.length" class="breakdown-empty">当前范围内暂无业务场景分布数据</p>
            <div v-for="s in overview.byScene" :key="s.bizScene" class="breakdown-row">
              <div class="breakdown-row__top">
                <div class="breakdown-row__name">
                  <strong>{{ s.sceneLabel }}</strong>
                  <span class="breakdown-tag">{{ s.bizScene }}</span>
                </div>
                <div class="breakdown-row__meta">
                  <span>{{ s.calls }} 次</span>
                  <span>{{ formatCompactTokens(s.totalTokens) }} Tokens</span>
                  <span>${{ formatCostDisplay(s.estimatedCost) }}</span>
                  <span>均耗 {{ formatLatency(s.avgLatencyMs) }}</span>
                  <span>成功率 {{ s.successRate.toFixed(1) }}%</span>
                </div>
              </div>
              <div class="breakdown-track breakdown-track--teal">
                <i :style="{ width: `${sceneShare(s.calls)}%` }" />
              </div>
            </div>
          </div>
        </section>
      </template>

      <!-- 分流分布视角：左右双栏展示模型分布与业务场景分流 -->
      <div v-else-if="boardScope === 'split'" class="split-grid">
        <section class="chart-card surface">
          <header class="chart-card__head">
            <div class="chart-card__title-wrap">
              <span class="chart-badge chart-badge--purple"><AppIcon name="layers" :size="14" /></span>
              <h2>模型分流占比</h2>
              <span class="chart-card__total">{{ overview.byModel.length }} 个模型</span>
            </div>
          </header>
          <div class="breakdown-list">
            <p v-if="!overview.byModel.length" class="breakdown-empty">当前范围内暂无模型分布数据</p>
            <div v-for="m in overview.byModel" :key="m.modelName" class="breakdown-row">
              <div class="breakdown-row__top">
                <div class="breakdown-row__name">
                  <strong>{{ m.modelName }}</strong>
                  <span class="breakdown-tag">{{ m.callType === 'EMBEDDING' ? '向量' : '对话' }}</span>
                </div>
                <div class="breakdown-row__meta">
                  <span>{{ m.calls }} 次</span>
                  <span>{{ formatCompactTokens(m.totalTokens) }} Tokens</span>
                  <span>${{ formatCostDisplay(m.estimatedCost) }}</span>
                </div>
              </div>
              <div class="breakdown-track">
                <i :style="{ width: `${modelShare(m.totalTokens)}%` }" />
              </div>
            </div>
          </div>
        </section>

        <section class="chart-card surface">
          <header class="chart-card__head">
            <div class="chart-card__title-wrap">
              <span class="chart-badge chart-badge--mint"><AppIcon name="pie-chart" :size="14" /></span>
              <h2>业务场景分流</h2>
              <span class="chart-card__total">{{ overview.byScene.length }} 个场景</span>
            </div>
          </header>
          <div class="breakdown-list">
            <p v-if="!overview.byScene.length" class="breakdown-empty">当前范围内暂无业务场景分布数据</p>
            <div v-for="s in overview.byScene" :key="s.bizScene" class="breakdown-row">
              <div class="breakdown-row__top">
                <div class="breakdown-row__name">
                  <strong>{{ s.sceneLabel }}</strong>
                  <span class="breakdown-tag">{{ s.bizScene }}</span>
                </div>
                <div class="breakdown-row__meta">
                  <span>{{ s.calls }} 次</span>
                  <span>{{ formatCompactTokens(s.totalTokens) }} Tokens</span>
                  <span>成功率 {{ s.successRate.toFixed(1) }}%</span>
                </div>
              </div>
              <div class="breakdown-track breakdown-track--teal">
                <i :style="{ width: `${sceneShare(s.calls)}%` }" />
              </div>
            </div>
          </div>
        </section>
      </div>

      <!-- 用户用量视角：按用户汇总 Token、费用与调用明细下钻 -->
      <AiUserUsagePanel
        v-else
        :date-range="dateRange"
        :model-name="filters.modelName"
        :biz-scene="filters.bizScene"
        :total-window-tokens="overview.totalTokens"
        :refresh-key="userUsageRefreshKey"
      />
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { getAiUsageOverviewApi, type AiUsageOverviewPayload } from '@/api/modules/ai'
import AppIcon from '@/components/AppIcon.vue'
import CompactDateRangePicker, { type DateRangeValue } from '@/components/CompactDateRangePicker.vue'
import AiUsageChart, { type UsageChartPoint } from './AiUsageChart.vue'
import AiUserUsagePanel from './AiUserUsagePanel.vue'
import { getErrorMessage } from '@/utils/errorMessage'

const SCENE_OPTIONS = [
  { label: 'AI 助教对话', value: 'ASSISTANT_CHAT' },
  { label: '资料总结', value: 'SUMMARY' },
  { label: '智能出题', value: 'QUIZ_GENERATE' },
  { label: '简答题判分', value: 'PRACTICE_GRADE' },
  { label: '文本向量化', value: 'EMBEDDING' },
  { label: '学习计划', value: 'STUDY_PLAN' },
  { label: '连通性测试', value: 'CONNECTION_TEST' }
]

const dateRange = ref<DateRangeValue>({
  days: 7,
  startDate: '',
  endDate: '',
  presetKey: '7d'
})

const filters = reactive({
  modelName: '',
  bizScene: ''
})

const boardScope = ref<'overview' | 'split' | 'users'>('overview')
const userUsageRefreshKey = ref(0)
const filterOpen = ref(false)
const filterPopoverRef = ref<HTMLElement | null>(null)
const overview = ref<AiUsageOverviewPayload | null>(null)
const loading = ref(false)
const error = ref('')
const consumeMetric = ref<'tokens' | 'cost'>('tokens')
const consumeChartMode = ref<'bar' | 'area'>('bar')
const analysisView = ref<'trend' | 'model' | 'scene'>('trend')

const activeExtraFilterCount = computed(() => Number(Boolean(filters.modelName)) + Number(Boolean(filters.bizScene)))

const formatCount = (n: number) => (n || 0).toLocaleString('zh-CN')
const formatCompactTokens = (n: number) => {
  if (!n) return '0'
  if (n >= 100_000_000) return `${(n / 100_000_000).toFixed(2)}亿`
  if (n >= 10_000) return `${(n / 10_000).toFixed(1)}万`
  return Math.round(n).toLocaleString('zh-CN')
}
const formatCompactNumber = (n: number) => {
  if (!n) return '0'
  if (n >= 10_000) return `${(n / 10_000).toFixed(1)}万`
  return n >= 100 ? n.toFixed(0) : n.toFixed(1)
}
const formatCostDisplay = (c: number) => {
  const num = Number(c) || 0
  if (num === 0) return '0.00'
  if (num >= 1) return num.toFixed(2)
  if (num >= 0.01) return num.toFixed(4)
  return num.toFixed(6)
}
const formatLatency = (ms: number) => {
  if (!ms) return '0 ms'
  return ms >= 1000 ? `${(ms / 1000).toFixed(2)} s` : `${Math.round(ms)} ms`
}

const consumePoints = computed<UsageChartPoint[]>(() =>
  (overview.value?.buckets || []).map((b) => ({
    key: b.bucketKey,
    label: b.label,
    value: consumeMetric.value === 'tokens' ? b.totalTokens : Number(b.estimatedCost) || 0,
    sub:
      consumeMetric.value === 'tokens'
        ? `入 ${formatCompactTokens(b.inputTokens)} / 出 ${formatCompactTokens(b.outputTokens)} · ${b.calls} 次`
        : `${formatCompactTokens(b.totalTokens)} Tokens · ${b.calls} 次`
  }))
)

const callTrendPoints = computed<UsageChartPoint[]>(() =>
  (overview.value?.buckets || []).map((b) => ({
    key: b.bucketKey,
    label: b.label,
    value: b.calls,
    sub: `成功 ${b.successCalls} · 失败 ${b.failedCalls} · 均耗 ${formatLatency(b.avgLatencyMs)}`
  }))
)

const maxModelTokens = computed(() =>
  Math.max(1, ...(overview.value?.byModel || []).map((m) => m.totalTokens || m.calls))
)
const modelShare = (tokens: number) => Math.max(4, Math.min(100, Math.round((tokens / maxModelTokens.value) * 100)))

const maxSceneCalls = computed(() => Math.max(1, ...(overview.value?.byScene || []).map((s) => s.calls)))
const sceneShare = (calls: number) => Math.max(4, Math.min(100, Math.round((calls / maxSceneCalls.value) * 100)))

async function loadOverview() {
  userUsageRefreshKey.value += 1
  loading.value = true
  error.value = ''
  try {
    const range = dateRange.value
    const res = await getAiUsageOverviewApi({
      days: range.startDate && range.endDate ? undefined : range.days || 7,
      startDate: range.startDate || undefined,
      endDate: range.endDate || undefined,
      modelName: filters.modelName || undefined,
      bizScene: filters.bizScene || undefined
    })
    overview.value = res.data.data
  } catch (err) {
    error.value = getErrorMessage(err, '无法加载 AI 用量分析')
  } finally {
    loading.value = false
  }
}

function handleDateRangeChange() {
  void loadOverview()
}

function clearExtraFilters() {
  filters.modelName = ''
  filters.bizScene = ''
  void loadOverview()
}

function handleOutsideClick(event: MouseEvent) {
  if (!filterOpen.value) return
  if (filterPopoverRef.value && !filterPopoverRef.value.contains(event.target as Node)) {
    filterOpen.value = false
  }
}

onMounted(() => {
  document.addEventListener('mousedown', handleOutsideClick)
  void loadOverview()
})

onBeforeUnmount(() => {
  document.removeEventListener('mousedown', handleOutsideClick)
})
</script>

<style scoped>
.usage-dashboard {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.usage-dashboard__topbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px 14px;
}

.usage-dashboard__tabs {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 3px;
  border-radius: 999px;
  background: var(--bg-secondary);
}

.usage-dashboard__tabs button {
  height: 30px;
  padding: 0 13px;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--muted);
  font: inherit;
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease, box-shadow 0.15s ease;
}

.usage-dashboard__tabs button:hover {
  color: var(--text);
}

.usage-dashboard__tabs button.is-active {
  background: var(--panel);
  color: var(--text);
  font-weight: 600;
  box-shadow: var(--shadow-sm);
}

.usage-dashboard__tools {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.filter-popover-wrap {
  position: relative;
}

.pill-tool-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 36px;
  padding: 0 13px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: var(--panel);
  color: var(--text);
  font: inherit;
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.pill-tool-btn:hover:not(:disabled) {
  border-color: var(--line-strong);
  background: var(--panel-hover);
}

.pill-tool-btn.is-active {
  border-color: color-mix(in srgb, var(--nav-active, #1677ff) 45%, var(--line));
  background: var(--nav-active-soft, #eef5ff);
  color: var(--nav-active, #1677ff);
}

.pill-tool-btn:disabled {
  opacity: 0.55;
  cursor: wait;
}

.pill-tool-btn__dot {
  display: inline-grid;
  place-items: center;
  min-width: 17px;
  height: 17px;
  padding: 0 5px;
  border-radius: 999px;
  background: var(--nav-active, #1677ff);
  color: #ffffff;
  font-size: 11px;
  font-weight: 600;
}

.filter-popover {
  position: absolute;
  top: calc(100% + 8px);
  right: 0;
  z-index: 60;
  display: flex;
  flex-direction: column;
  gap: 12px;
  width: 268px;
  padding: 14px 16px;
  border: 1px solid var(--line);
  border-radius: 16px;
  background: var(--panel);
  box-shadow: 0 18px 44px -14px rgb(15 23 42 / 20%), 0 2px 10px rgb(15 23 42 / 6%);
}

.filter-popover__row {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.filter-popover__row label {
  color: var(--muted);
  font-size: 12px;
  font-weight: 500;
}

.filter-popover__actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-top: 6px;
  border-top: 1px solid var(--line-subtle);
}

.filter-popover__clear,
.filter-popover__done {
  height: 30px;
  padding: 0 12px;
  border: 0;
  border-radius: 999px;
  font: inherit;
  font-size: 12.5px;
  cursor: pointer;
}

.filter-popover__clear {
  background: transparent;
  color: var(--muted);
}

.filter-popover__clear:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.filter-popover__done {
  background: var(--nav-active, #1677ff);
  color: #ffffff;
  font-weight: 600;
}

.filter-pop-enter-active,
.filter-pop-leave-active {
  transition: opacity 0.14s ease, transform 0.16s var(--ease-out);
}

.filter-pop-enter-from,
.filter-pop-leave-to {
  opacity: 0;
  transform: translateY(-6px);
}

.usage-dashboard__state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  min-height: 220px;
  border-radius: 16px;
  color: var(--muted);
  font-size: 14px;
}

.usage-dashboard__state--err {
  color: var(--red);
}

.segmented-pills {
  display: inline-flex;
  padding: 3px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: var(--bg-secondary);
}

.segmented-pills button {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 28px;
  padding: 0 12px;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 12.5px;
  white-space: nowrap;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease, box-shadow 0.15s ease;
}

.segmented-pills button.is-active {
  background: var(--panel);
  color: var(--text);
  font-weight: 600;
  box-shadow: var(--shadow-sm);
}

/* 7 格统一 KPI 横条（图2极简白卡片层次） */
.kpi-strip {
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  border-radius: 16px;
  overflow: hidden;
}

.kpi-tile {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 18px 16px;
  min-width: 0;
}

.kpi-tile + .kpi-tile {
  border-left: 1px solid var(--line-subtle);
}

.kpi-tile__head {
  display: flex;
  align-items: center;
  gap: 7px;
  color: var(--muted);
  font-size: 12px;
  font-weight: 500;
}

.kpi-icon {
  display: inline-grid;
  place-items: center;
  width: 28px;
  height: 28px;
  border-radius: 999px;
  flex-shrink: 0;
}

.kpi-icon--blue {
  background: color-mix(in srgb, #1677ff 12%, var(--panel));
  color: #1677ff;
}
.kpi-icon--mint {
  background: color-mix(in srgb, #10b981 13%, var(--panel));
  color: #059669;
}
.kpi-icon--purple {
  background: color-mix(in srgb, #c026d3 11%, var(--panel));
  color: #a855f7;
}
.kpi-icon--indigo {
  background: color-mix(in srgb, #6366f1 12%, var(--panel));
  color: #6366f1;
}
.kpi-icon--teal {
  background: color-mix(in srgb, #10b981 12%, var(--panel));
  color: #10b981;
}
.kpi-icon--sky {
  background: color-mix(in srgb, #06b6d4 13%, var(--panel));
  color: #0891b2;
}
.kpi-icon--amber {
  background: color-mix(in srgb, #f59e0b 14%, var(--panel));
  color: #d97706;
}

.kpi-tile__val {
  color: var(--text);
  font-size: 22px;
  font-weight: 700;
  line-height: 1.2;
  font-variant-numeric: tabular-nums;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.kpi-tile__sub {
  color: var(--muted);
  font-size: 11.5px;
  line-height: 1.4;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 图表卡片 */
.chart-card {
  padding: 20px 24px 18px;
  border-radius: 16px;
}

.chart-card__head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px 16px;
  margin-bottom: 16px;
}

.chart-card__title-wrap {
  display: flex;
  align-items: center;
  gap: 9px;
}

.chart-badge {
  display: inline-grid;
  place-items: center;
  width: 26px;
  height: 26px;
  border-radius: 999px;
  font-size: 12.5px;
  font-weight: 700;
}

.chart-badge--mint {
  background: color-mix(in srgb, #10b981 12%, var(--panel));
  color: #0d9488;
}

.chart-badge--purple {
  background: color-mix(in srgb, #8b5cf6 12%, var(--panel));
  color: #7c3aed;
}

.chart-card__head h2 {
  margin: 0;
  color: var(--text);
  font-size: 15px;
  font-weight: 600;
}

.chart-card__total {
  color: var(--muted);
  font-size: 12.5px;
  font-variant-numeric: tabular-nums;
}

.chart-card__controls {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.chart-card__sub-title {
  margin: 0 0 8px;
  color: var(--text);
  font-size: 13.5px;
  font-weight: 600;
}

.split-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}

.breakdown-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 6px 0 4px;
}

.breakdown-empty {
  margin: 24px 0;
  color: var(--muted);
  font-size: 13.5px;
  text-align: center;
}

.breakdown-row {
  display: flex;
  flex-direction: column;
  gap: 7px;
}

.breakdown-row__top {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 6px 14px;
}

.breakdown-row__name {
  display: flex;
  align-items: center;
  gap: 8px;
}

.breakdown-row__name strong {
  color: var(--text);
  font-size: 13.5px;
  font-weight: 600;
}

.breakdown-tag {
  padding: 1px 7px;
  border-radius: 6px;
  background: var(--bg-secondary);
  color: var(--muted);
  font-size: 11px;
}

.breakdown-row__meta {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  color: var(--text-secondary);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.breakdown-track {
  height: 8px;
  border-radius: 999px;
  background: var(--bg-secondary);
  overflow: hidden;
}

.breakdown-track i {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: #1677ff;
}

.breakdown-track--teal i {
  background: #14b8a6;
}

@media (max-width: 1120px) {
  .kpi-strip {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
  .kpi-tile:nth-child(n + 5) {
    border-top: 1px solid var(--line-subtle);
  }
  .kpi-tile:nth-child(5) {
    border-left: 0;
  }
  .split-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 760px) {
  .kpi-strip {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .kpi-tile {
    padding: 14px;
  }
  .kpi-tile:nth-child(odd) {
    border-left: 0;
  }
  .kpi-tile:nth-child(n + 3) {
    border-top: 1px solid var(--line-subtle);
  }
  .chart-card {
    padding: 16px;
  }
}
</style>
