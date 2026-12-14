<template>
  <div class="usage-dashboard">
    <!-- 顶部筛选条 -->
    <div class="usage-dashboard__bar">
      <div class="usage-dashboard__filters">
        <div class="segmented-pills" role="group" aria-label="统计时间范围">
          <button
            v-for="opt in DAY_OPTIONS"
            :key="opt.value"
            type="button"
            :class="{ 'is-active': filters.days === opt.value }"
            @click="selectDays(opt.value)"
          >
            {{ opt.label }}
          </button>
        </div>

        <el-select
          v-model="filters.modelName"
          clearable
          placeholder="全部模型"
          size="small"
          class="usage-dashboard__select"
          @change="loadOverview"
        >
          <el-option v-for="m in overview?.availableModels || []" :key="m" :label="m" :value="m" />
        </el-select>

        <el-select
          v-model="filters.bizScene"
          clearable
          placeholder="全部业务场景"
          size="small"
          class="usage-dashboard__select"
          @change="loadOverview"
        >
          <el-option v-for="s in SCENE_OPTIONS" :key="s.value" :label="s.label" :value="s.value" />
        </el-select>
      </div>

      <el-button size="small" :loading="loading" @click="loadOverview">
        <AppIcon v-if="!loading" name="refresh" :size="14" />刷新数据
      </el-button>
    </div>

    <div v-if="loading && !overview" class="surface usage-dashboard__state">正在统计全站 AI 调用用量…</div>
    <div v-else-if="error && !overview" class="surface usage-dashboard__state usage-dashboard__state--err">
      <span>{{ error }}</span>
      <el-button size="small" @click="loadOverview">重新加载</el-button>
    </div>

    <template v-else-if="overview">
      <!-- 核心 7 指标统一 KPI 横条（参考截图风格） -->
      <section class="kpi-strip surface" aria-label="核心用量指标">
        <div class="kpi-tile">
          <div class="kpi-tile__head">
            <span class="kpi-icon kpi-icon--blue">#</span>
            <span>调用次数</span>
          </div>
          <strong class="kpi-tile__val">{{ formatCount(overview.totalCalls) }}</strong>
          <small class="kpi-tile__sub">成功 {{ overview.successCalls }} · 失败 {{ overview.failedCalls }}</small>
        </div>

        <div class="kpi-tile">
          <div class="kpi-tile__head">
            <span class="kpi-icon kpi-icon--mint">$</span>
            <span>预估费用</span>
          </div>
          <strong class="kpi-tile__val">${{ formatCostDisplay(overview.estimatedCost) }}</strong>
          <small class="kpi-tile__sub">按档案或参考单价估算</small>
        </div>

        <div class="kpi-tile">
          <div class="kpi-tile__head">
            <span class="kpi-icon kpi-icon--purple">T</span>
            <span>总 Token 数</span>
          </div>
          <strong class="kpi-tile__val">{{ formatCompactTokens(overview.totalTokens) }}</strong>
          <small class="kpi-tile__sub">入 {{ formatCompactTokens(overview.inputTokens) }} · 出 {{ formatCompactTokens(overview.outputTokens) }}</small>
        </div>

        <div class="kpi-tile">
          <div class="kpi-tile__head">
            <span class="kpi-icon kpi-icon--indigo">C</span>
            <span>缓存命中</span>
          </div>
          <strong class="kpi-tile__val">{{ formatCompactTokens(overview.cachedTokens) }}</strong>
          <small class="kpi-tile__sub">Prompt Cache 读取</small>
        </div>

        <div class="kpi-tile">
          <div class="kpi-tile__head">
            <span class="kpi-icon kpi-icon--teal">✓</span>
            <span>成功率</span>
          </div>
          <strong class="kpi-tile__val">{{ overview.successRate.toFixed(1) }}%</strong>
          <small class="kpi-tile__sub">真实接口返回统计</small>
        </div>

        <div class="kpi-tile">
          <div class="kpi-tile__head">
            <span class="kpi-icon kpi-icon--sky">⏱</span>
            <span>平均耗时</span>
          </div>
          <strong class="kpi-tile__val">{{ formatLatency(overview.avgLatencyMs) }}</strong>
          <small class="kpi-tile__sub">平均 RPM {{ overview.avgRpm.toFixed(2) }}</small>
        </div>

        <div class="kpi-tile">
          <div class="kpi-tile__head">
            <span class="kpi-icon kpi-icon--amber">⚡</span>
            <span>平均 TPM</span>
          </div>
          <strong class="kpi-tile__val">{{ formatCompactNumber(overview.avgTpm) }}</strong>
          <small class="kpi-tile__sub">每分钟 Token 吞吐</small>
        </div>
      </section>

      <!-- 图表卡片 1：消耗分布（柱状图 / 面积图切换） -->
      <section class="chart-card surface" aria-labelledby="usage-cost-title">
        <header class="chart-card__head">
          <div class="chart-card__title-wrap">
            <span class="chart-badge chart-badge--mint">▤</span>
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
                柱状图
              </button>
              <button type="button" :class="{ 'is-active': consumeChartMode === 'area' }" @click="consumeChartMode = 'area'">
                面积图
              </button>
            </div>
          </div>
        </header>

        <AiUsageChart
          :points="consumePoints"
          :mode="consumeChartMode"
          :series-name="consumeMetric === 'tokens' ? 'Token 消耗' : '预估费用 (USD)'"
          :value-formatter="consumeMetric === 'tokens' ? formatCompactTokens : (v) => `$${formatCostDisplay(v)}`"
          accent-color="#1d63ed"
          aria-label="全站 AI Token 与费用消耗分布图"
        />
      </section>

      <!-- 图表卡片 2：模型调用分析（调用趋势 / 模型分布 / 业务场景切换） -->
      <section class="chart-card surface" aria-labelledby="usage-analysis-title">
        <header class="chart-card__head">
          <div class="chart-card__title-wrap">
            <span class="chart-badge chart-badge--purple">◷</span>
            <h2 id="usage-analysis-title">模型调用分析</h2>
            <span class="chart-card__total">总计：{{ overview.totalCalls }} 次</span>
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
            accent-color="#2563eb"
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
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { getAiUsageOverviewApi, type AiUsageOverviewPayload } from '@/api/modules/ai'
import AppIcon from '@/components/AppIcon.vue'
import AiUsageChart, { type UsageChartPoint } from './AiUsageChart.vue'
import { getErrorMessage } from '@/utils/errorMessage'

const DAY_OPTIONS = [
  { label: '24小时', value: 1 },
  { label: '近7天', value: 7 },
  { label: '近14天', value: 14 },
  { label: '近30天', value: 30 }
]

const SCENE_OPTIONS = [
  { label: 'AI 助教对话', value: 'ASSISTANT_CHAT' },
  { label: '资料总结', value: 'SUMMARY' },
  { label: '智能出题', value: 'QUIZ_GENERATE' },
  { label: '简答题判分', value: 'PRACTICE_GRADE' },
  { label: '文本向量化', value: 'EMBEDDING' },
  { label: '学习计划', value: 'STUDY_PLAN' },
  { label: '连通性测试', value: 'CONNECTION_TEST' }
]

const filters = reactive({
  days: 7,
  modelName: '',
  bizScene: ''
})

const overview = ref<AiUsageOverviewPayload | null>(null)
const loading = ref(false)
const error = ref('')
const consumeMetric = ref<'tokens' | 'cost'>('tokens')
const consumeChartMode = ref<'bar' | 'area'>('bar')
const analysisView = ref<'trend' | 'model' | 'scene'>('trend')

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
  loading.value = true
  error.value = ''
  try {
    const res = await getAiUsageOverviewApi({
      days: filters.days,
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

function selectDays(d: number) {
  filters.days = d
  void loadOverview()
}

onMounted(() => {
  void loadOverview()
})
</script>

<style scoped>
.usage-dashboard {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.usage-dashboard__bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px 12px;
}

.usage-dashboard__filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.usage-dashboard__select {
  width: 150px;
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
  border-radius: 10px;
  background: var(--bg);
}

.segmented-pills button {
  height: 28px;
  padding: 0 11px;
  border: 0;
  border-radius: 7px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 12.5px;
  white-space: nowrap;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.segmented-pills button.is-active {
  background: var(--panel);
  color: var(--text);
  font-weight: 600;
  box-shadow: var(--shadow-sm);
}

/* 7 格统一 KPI 横条（复刻参考截图层次） */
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
  border-left: 1px solid var(--line);
}

.kpi-tile__head {
  display: flex;
  align-items: center;
  gap: 7px;
  color: var(--muted);
  font-size: 12.5px;
  font-weight: 500;
}

.kpi-icon {
  display: inline-grid;
  place-items: center;
  width: 24px;
  height: 24px;
  border-radius: 7px;
  font-size: 12px;
  font-weight: 700;
  flex-shrink: 0;
}

.kpi-icon--blue {
  background: color-mix(in srgb, #2563eb 12%, var(--panel));
  color: #2563eb;
}
.kpi-icon--mint {
  background: color-mix(in srgb, #10b981 13%, var(--panel));
  color: #0d9488;
}
.kpi-icon--purple {
  background: color-mix(in srgb, #8b5cf6 13%, var(--panel));
  color: #7c3aed;
}
.kpi-icon--indigo {
  background: color-mix(in srgb, #6366f1 13%, var(--panel));
  color: #4f46e5;
}
.kpi-icon--teal {
  background: color-mix(in srgb, #14b8a6 13%, var(--panel));
  color: #0f766e;
}
.kpi-icon--sky {
  background: color-mix(in srgb, #0ea5e9 13%, var(--panel));
  color: #0284c7;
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
  border-radius: 7px;
  font-size: 13px;
}

.chart-badge--mint {
  background: color-mix(in srgb, #10b981 13%, var(--panel));
  color: #0d9488;
}

.chart-badge--purple {
  background: color-mix(in srgb, #8b5cf6 13%, var(--panel));
  color: #7c3aed;
}

.chart-card__head h2 {
  margin: 0;
  color: var(--text);
  font-size: 15.5px;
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
  font-size: 14px;
  font-weight: 600;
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
  background: #2563eb;
}

.breakdown-track--teal i {
  background: #14b8a6;
}

@media (max-width: 1120px) {
  .kpi-strip {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
  .kpi-tile {
    border-bottom: 1px solid var(--line);
  }
}

@media (max-width: 720px) {
  .kpi-strip {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .chart-card {
    padding: 16px;
  }
}
</style>
