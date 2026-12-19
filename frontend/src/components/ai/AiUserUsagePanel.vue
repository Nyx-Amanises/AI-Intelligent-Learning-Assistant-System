<template>
  <section class="user-usage surface" aria-label="用户 AI Token 用量统计">
    <div class="user-usage__toolbar">
      <div class="user-usage__title-group">
        <h2>用户 Token 用量排行</h2>
        <span>统计当前筛选时间窗内每位用户的 Token 消耗、预估费用与高频使用场景</span>
      </div>

      <div class="user-usage__controls">
        <el-input
          v-model="keyword"
          clearable
          size="small"
          class="user-usage__search"
          placeholder="搜索用户名、昵称、邮箱或 UID"
          @keyup.enter="reloadFirstPage"
          @clear="reloadFirstPage"
        />

        <el-select v-model="sortBy" size="small" class="user-usage__sort" @change="reloadFirstPage">
          <el-option label="按总 Token 降序" value="tokens" />
          <el-option label="按预估费用降序" value="cost" />
          <el-option label="按调用次数降序" value="calls" />
          <el-option label="按最近调用时间" value="lastCall" />
        </el-select>
      </div>
    </div>

    <div v-if="loading && !rows.length" class="user-usage__state">正在聚合每位用户的 Token 用量…</div>
    <div v-else-if="error" class="user-usage__state user-usage__state--error">
      <span>{{ error }}</span>
      <el-button size="small" @click="loadUserUsage">重试</el-button>
    </div>
    <div v-else-if="!rows.length" class="user-usage__state">当前时间范围与筛选条件下暂无用户调用记录</div>

    <div v-else class="user-usage__table-wrap">
      <table class="user-usage__table">
        <thead>
          <tr>
            <th>用户</th>
            <th>总 Token（输入 / 输出 / 缓存）</th>
            <th>占比</th>
            <th>预估费用</th>
            <th>调用次数 / 成功率</th>
            <th>主用模型 / 高频场景</th>
            <th>最近调用</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in rows" :key="row.userId ?? 'system'">
            <td>
              <div class="user-cell">
                <img
                  v-if="resolveAvatarUrl(row.avatarUrl)"
                  :src="resolveAvatarUrl(row.avatarUrl)"
                  alt=""
                  class="user-cell__avatar"
                />
                <span v-else class="user-cell__avatar">{{ avatarInitial(row) }}</span>
                <div class="user-cell__meta">
                  <div class="user-cell__name">
                    <strong>{{ row.nickname || row.username }}</strong>
                    <span v-if="row.roleCode === 'ADMIN'" class="role-badge is-admin">管理员</span>
                    <span v-if="row.status === 0" class="role-badge is-disabled">已禁用</span>
                  </div>
                  <small>
                    @{{ row.username }}<template v-if="row.userId"> · #{{ row.userId }}</template>
                  </small>
                </div>
              </div>
            </td>
            <td class="is-mono">
              <div class="token-stack">
                <strong>{{ formatCompactTokens(row.totalTokens) }}</strong>
                <small>
                  入 {{ formatCompactTokens(row.inputTokens) }} · 出 {{ formatCompactTokens(row.outputTokens) }}
                  <template v-if="row.cachedTokens > 0"> · 缓 {{ formatCompactTokens(row.cachedTokens) }}</template>
                </small>
              </div>
            </td>
            <td>
              <div class="share-cell">
                <div class="share-track">
                  <i :style="{ width: `${tokenSharePercent(row.totalTokens)}%` }" />
                </div>
                <span class="is-mono">{{ tokenSharePercent(row.totalTokens).toFixed(1) }}%</span>
              </div>
            </td>
            <td class="is-mono">${{ formatCost(row.estimatedCost) }}</td>
            <td class="is-mono">
              <div class="token-stack">
                <strong>{{ row.calls.toLocaleString('zh-CN') }} 次</strong>
                <small>成功 {{ row.successRate.toFixed(1) }}% · 均耗 {{ formatLatency(row.avgLatencyMs) }}</small>
              </div>
            </td>
            <td>
              <div class="token-stack">
                <strong>{{ row.topModel || '—' }}</strong>
                <small>{{ row.topSceneLabel || '—' }}</small>
              </div>
            </td>
            <td class="is-mono">{{ formatDateTime(row.lastCallAt || undefined) }}</td>
            <td>
              <el-button link type="primary" size="small" @click="openUserLogs(row)">查看明细</el-button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <footer v-if="total > 0" class="user-usage__footer">
      <span>共 {{ total }} 位活跃用户</span>
      <el-pagination
        :current-page="current"
        :page-size="pageSize"
        :total="total"
        layout="prev, pager, next"
        small
        @current-change="changePage"
      />
    </footer>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { getAiUserUsagePageApi, type AiUserUsageItem } from '@/api/modules/ai'
import type { DateRangeValue } from '@/components/CompactDateRangePicker.vue'
import { resolveAvatarUrl } from '@/utils/avatar'
import { getErrorMessage } from '@/utils/errorMessage'
import { formatDateTime } from '@/utils/format'

const props = defineProps<{
  dateRange: DateRangeValue
  modelName: string
  bizScene: string
  totalWindowTokens: number
  refreshKey: number
}>()

const router = useRouter()

const keyword = ref('')
const sortBy = ref<'tokens' | 'cost' | 'calls' | 'lastCall'>('tokens')
const rows = ref<AiUserUsageItem[]>([])
const current = ref(1)
const pageSize = 15
const total = ref(0)
const loading = ref(false)
const error = ref('')

const denominatorTokens = computed(() => {
  if (props.totalWindowTokens > 0) return props.totalWindowTokens
  return rows.value.reduce((sum, item) => sum + (item.totalTokens || 0), 0) || 1
})

const tokenSharePercent = (tokens: number) => Math.min(100, ((tokens || 0) / denominatorTokens.value) * 100)

const avatarInitial = (row: AiUserUsageItem) =>
  Array.from(row.nickname || row.username || '用')[0]?.toUpperCase() || '用'

const formatCompactTokens = (n: number) => {
  if (!n) return '0'
  if (n >= 100_000_000) return `${(n / 100_000_000).toFixed(2)}亿`
  if (n >= 10_000) return `${(n / 10_000).toFixed(1)}万`
  return Math.round(n).toLocaleString('zh-CN')
}

const formatCost = (c: number) => {
  const num = Number(c) || 0
  if (num === 0) return '0.00'
  if (num >= 1) return num.toFixed(2)
  if (num >= 0.01) return num.toFixed(4)
  return num.toFixed(6)
}

const formatLatency = (ms: number) => {
  if (!ms) return '0 ms'
  return ms >= 1000 ? `${(ms / 1000).toFixed(2)}s` : `${Math.round(ms)}ms`
}

async function loadUserUsage() {
  loading.value = true
  error.value = ''
  try {
    const range = props.dateRange
    const res = await getAiUserUsagePageApi({
      current: current.value,
      size: pageSize,
      days: range.startDate && range.endDate ? undefined : range.days || 7,
      startDate: range.startDate || undefined,
      endDate: range.endDate || undefined,
      modelName: props.modelName || undefined,
      bizScene: props.bizScene || undefined,
      keyword: keyword.value.trim() || undefined,
      sortBy: sortBy.value
    })
    const payload = res.data.data
    rows.value = payload.records || []
    total.value = payload.total || 0
  } catch (err) {
    error.value = getErrorMessage(err, '无法加载用户 Token 用量数据')
  } finally {
    loading.value = false
  }
}

function reloadFirstPage() {
  current.value = 1
  void loadUserUsage()
}

function changePage(page: number) {
  current.value = page
  void loadUserUsage()
}

function openUserLogs(row: AiUserUsageItem) {
  const query: Record<string, string> = { tab: 'logs' }
  if (row.userId != null) {
    query.userId = String(row.userId)
  } else {
    query.userId = '0'
  }
  if (row.username) {
    query.username = row.username
  }
  void router.push({ path: '/ai-config', query })
}

watch(
  () => [props.dateRange.days, props.dateRange.startDate, props.dateRange.endDate, props.modelName, props.bizScene, props.refreshKey],
  () => {
    reloadFirstPage()
  }
)

onMounted(() => {
  void loadUserUsage()
})
</script>

<style scoped>
.user-usage {
  padding: 20px 22px;
  border-radius: 16px;
}

.user-usage__toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px 16px;
  margin-bottom: 16px;
}

.user-usage__title-group h2 {
  margin: 0;
  color: var(--text);
  font-size: 15.5px;
  font-weight: 600;
}

.user-usage__title-group span {
  display: block;
  margin-top: 3px;
  color: var(--muted);
  font-size: 12.5px;
}

.user-usage__controls {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.user-usage__search {
  width: 220px;
}

.user-usage__sort {
  width: 152px;
}

.user-usage__state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  min-height: 200px;
  color: var(--muted);
  font-size: 13.5px;
}

.user-usage__state--error {
  color: var(--red);
}

.user-usage__table-wrap {
  overflow-x: auto;
}

.user-usage__table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}

.user-usage__table th,
.user-usage__table td {
  padding: 11px 10px;
  border-bottom: 1px solid var(--line);
  text-align: left;
  vertical-align: middle;
}

.user-usage__table th {
  color: var(--muted);
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}

.user-usage__table tbody tr:hover td {
  background: var(--panel-hover);
}

.user-cell {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 165px;
}

.user-cell__avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  border-radius: 50%;
  object-fit: cover;
  flex-shrink: 0;
  background: var(--bg-secondary);
  color: var(--text);
  font-size: 12.5px;
  font-weight: 600;
}

.user-cell__meta {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.user-cell__name {
  display: flex;
  align-items: center;
  gap: 6px;
}

.user-cell__name strong {
  color: var(--text);
  font-weight: 600;
}

.user-cell__meta small {
  color: var(--muted);
  font-size: 11.5px;
}

.role-badge {
  padding: 1px 6px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
}

.role-badge.is-admin {
  background: rgba(59, 130, 246, 0.12);
  color: var(--brand);
}

.role-badge.is-disabled {
  background: rgba(220, 38, 38, 0.12);
  color: #dc2626;
}

.token-stack {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.token-stack strong {
  color: var(--text);
  font-weight: 600;
}

.token-stack small {
  color: var(--muted);
  font-size: 11.5px;
}

.share-cell {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 110px;
}

.share-track {
  flex: 1;
  height: 7px;
  border-radius: 999px;
  background: var(--line);
  overflow: hidden;
}

.share-track i {
  display: block;
  height: 100%;
  border-radius: 999px;
  background: var(--brand);
}

.is-mono {
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.user-usage__footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 16px;
  color: var(--muted);
  font-size: 12.5px;
}
</style>
