<template>
  <section class="usage-logs surface" aria-label="AI 调用使用日志">
    <div class="usage-logs__toolbar">
      <div class="usage-logs__filters">
        <CompactDateRangePicker v-model="dateRange" @change="handleDateRangeChange" />

        <el-select v-model="filters.bizScene" clearable placeholder="全部业务场景" size="small" class="usage-logs__select" @change="reloadFirstPage">
          <el-option v-for="s in SCENE_OPTIONS" :key="s.value" :label="s.label" :value="s.value" />
        </el-select>

        <el-select v-model="filters.status" clearable placeholder="全部状态" size="small" class="usage-logs__select usage-logs__select--sm" @change="reloadFirstPage">
          <el-option label="成功" value="SUCCESS" />
          <el-option label="失败" value="FAILED" />
        </el-select>

        <el-input
          v-model="filters.keyword"
          clearable
          size="small"
          class="usage-logs__search"
          placeholder="搜索模型名、档案或报错"
          @keyup.enter="reloadFirstPage"
          @clear="reloadFirstPage"
        />

        <span v-if="filters.userId !== undefined" class="user-filter-chip">
          <span>仅看用户：{{ filterUserLabel }}</span>
          <button type="button" aria-label="清除用户筛选" @click="clearUserFilter">×</button>
        </span>
      </div>

      <el-button size="small" :loading="loading" @click="loadLogs">
        <AppIcon v-if="!loading" name="refresh" :size="14" />刷新
      </el-button>
    </div>

    <div v-if="loading && !logs.length" class="usage-logs__state">正在加载调用日志…</div>
    <div v-else-if="error" class="usage-logs__state usage-logs__state--error">
      <span>{{ error }}</span>
      <el-button size="small" @click="loadLogs">重试</el-button>
    </div>
    <div v-else-if="!logs.length" class="usage-logs__state">当前筛选条件下暂无真实 AI 调用日志</div>

    <div v-else class="usage-logs__table-wrap">
      <table class="usage-logs__table">
        <thead>
          <tr>
            <th>调用时间</th>
            <th>用户</th>
            <th>业务场景</th>
            <th>模型 / 档案</th>
            <th>Token 消耗</th>
            <th>预估费用</th>
            <th>耗时</th>
            <th>状态</th>
            <th>详情 / 失败原因</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in logs" :key="row.id">
            <td class="is-mono">{{ formatTime(row.createdAt) }}</td>
            <td>
              <div class="model-cell">
                <strong>{{ row.nickname || row.username || (row.userId ? `用户 #${row.userId}` : '系统调用') }}</strong>
                <small v-if="row.userId">UID #{{ row.userId }}</small>
              </div>
            </td>
            <td>
              <span class="scene-chip">{{ row.sceneLabel }}</span>
            </td>
            <td>
              <div class="model-cell">
                <strong>{{ row.modelName }}</strong>
                <small v-if="row.profileName">{{ row.profileName }}</small>
              </div>
            </td>
            <td class="is-mono">
              <div class="token-cell">
                <strong>{{ formatInt(row.totalTokens) }}</strong>
                <small>入 {{ formatInt(row.inputTokens) }} / 出 {{ formatInt(row.outputTokens) }}</small>
              </div>
            </td>
            <td class="is-mono">${{ formatCost(row.estimatedCost) }}</td>
            <td class="is-mono">{{ formatLatency(row.latencyMs) }}</td>
            <td>
              <span class="status-pill" :class="row.status === 'SUCCESS' ? 'is-ok' : 'is-fail'">
                {{ row.status === 'SUCCESS' ? '成功' : '失败' }}
              </span>
            </td>
            <td class="error-cell">
              <span v-if="row.errorMessage" class="error-cell__text" :title="row.errorMessage">{{ row.errorMessage }}</span>
              <span v-else class="error-cell__ok">{{ row.httpStatus ? `HTTP ${row.httpStatus}` : '正常完成' }}</span>
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <footer v-if="total > 0" class="usage-logs__footer">
      <span>共 {{ total }} 条调用记录</span>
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
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getAiUsageLogsApi, type AiUsageLogItem } from '@/api/modules/ai'
import AppIcon from '@/components/AppIcon.vue'
import CompactDateRangePicker, { type DateRangeValue } from '@/components/CompactDateRangePicker.vue'
import { getErrorMessage } from '@/utils/errorMessage'

const SCENE_OPTIONS = [
  { label: 'AI 助教对话', value: 'ASSISTANT_CHAT' },
  { label: '资料总结', value: 'SUMMARY' },
  { label: '智能出题', value: 'QUIZ_GENERATE' },
  { label: '简答题判分', value: 'PRACTICE_GRADE' },
  { label: '文本向量化', value: 'EMBEDDING' },
  { label: '连通性测试', value: 'CONNECTION_TEST' }
]

const route = useRoute()
const router = useRouter()

const parseUserIdQuery = (raw: unknown): number | undefined => {
  if (raw === undefined || raw === null || raw === '') return undefined
  const num = Number(raw)
  return Number.isInteger(num) && num >= 0 ? num : undefined
}

const dateRange = ref<DateRangeValue>({
  days: 7,
  startDate: '',
  endDate: '',
  presetKey: '7d'
})

const filters = reactive({
  bizScene: '',
  status: '',
  keyword: '',
  userId: parseUserIdQuery(route.query.userId),
  username: typeof route.query.username === 'string' ? route.query.username : ''
})

const filterUserLabel = computed(() => {
  if (filters.userId === 0) return '系统 / 匿名调用'
  if (filters.username) return `${filters.username} (#${filters.userId})`
  return `UID #${filters.userId}`
})

const logs = ref<AiUsageLogItem[]>([])
const current = ref(1)
const pageSize = 15
const total = ref(0)
const loading = ref(false)
const error = ref('')

const formatTime = (raw: string) => (raw ? raw.replace('T', ' ').slice(0, 19) : '—')
const formatInt = (n: number) => (n || 0).toLocaleString('zh-CN')
const formatCost = (c: number) => (c >= 0.01 ? c.toFixed(4) : c.toFixed(6))
const formatLatency = (ms: number) => (ms >= 1000 ? `${(ms / 1000).toFixed(2)}s` : `${ms}ms`)

async function loadLogs() {
  loading.value = true
  error.value = ''
  try {
    const range = dateRange.value
    const res = await getAiUsageLogsApi({
      current: current.value,
      size: pageSize,
      days: range.startDate && range.endDate ? undefined : range.days || 7,
      startDate: range.startDate || undefined,
      endDate: range.endDate || undefined,
      bizScene: filters.bizScene || undefined,
      status: filters.status || undefined,
      keyword: filters.keyword.trim() || undefined,
      userId: filters.userId
    })
    const page = res.data.data
    logs.value = page.records || []
    total.value = page.total || 0
  } catch (err) {
    error.value = getErrorMessage(err, '无法加载 AI 调用日志')
  } finally {
    loading.value = false
  }
}

function reloadFirstPage() {
  current.value = 1
  void loadLogs()
}

function handleDateRangeChange() {
  reloadFirstPage()
}

function changePage(p: number) {
  current.value = p
  void loadLogs()
}

function clearUserFilter() {
  filters.userId = undefined
  filters.username = ''
  const nextQuery = { ...route.query }
  delete nextQuery.userId
  delete nextQuery.username
  void router.replace({ path: route.path, query: nextQuery })
  reloadFirstPage()
}

watch(
  () => [route.query.userId, route.query.username] as const,
  ([rawUid, rawUsername]) => {
    const parsed = parseUserIdQuery(rawUid)
    const uname = typeof rawUsername === 'string' ? rawUsername : ''
    if (parsed !== filters.userId || uname !== filters.username) {
      filters.userId = parsed
      filters.username = uname
      reloadFirstPage()
    }
  }
)

onMounted(() => {
  void loadLogs()
})
</script>

<style scoped>
.usage-logs {
  padding: 20px 22px;
  border-radius: 16px;
}

.usage-logs__toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px 12px;
  margin-bottom: 16px;
}

.usage-logs__filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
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
  cursor: pointer;
}

.segmented-pills button.is-active {
  background: var(--panel);
  color: var(--text);
  font-weight: 600;
  box-shadow: var(--shadow-sm);
}

.usage-logs__select {
  width: 140px;
}

.usage-logs__select--sm {
  width: 112px;
}

.usage-logs__search {
  width: 200px;
}

.user-filter-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 28px;
  padding: 0 10px;
  border-radius: 999px;
  background: rgba(59, 130, 246, 0.12);
  color: var(--brand);
  font-size: 12px;
  font-weight: 600;
}

.user-filter-chip button {
  padding: 0;
  border: 0;
  background: transparent;
  color: inherit;
  font-size: 14px;
  line-height: 1;
  cursor: pointer;
}

.usage-logs__state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  min-height: 200px;
  color: var(--muted);
  font-size: 13.5px;
}

.usage-logs__state--error {
  color: var(--red);
}

.usage-logs__table-wrap {
  overflow-x: auto;
}

.usage-logs__table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}

.usage-logs__table th,
.usage-logs__table td {
  padding: 11px 10px;
  border-bottom: 1px solid var(--line);
  text-align: left;
  vertical-align: middle;
}

.usage-logs__table th {
  color: var(--muted);
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}

.usage-logs__table tbody tr:hover td {
  background: var(--panel-hover);
}

.is-mono {
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.scene-chip {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 6px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 12px;
  white-space: nowrap;
}

.model-cell,
.token-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.model-cell strong,
.token-cell strong {
  color: var(--text);
  font-weight: 600;
}

.model-cell small,
.token-cell small {
  color: var(--muted);
  font-size: 11.5px;
}

.status-pill {
  display: inline-flex;
  align-items: center;
  padding: 2px 9px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 600;
  white-space: nowrap;
}

.status-pill.is-ok {
  background: color-mix(in srgb, #16a34a 13%, var(--panel));
  color: #15803d;
}

.status-pill.is-fail {
  background: color-mix(in srgb, #dc2626 13%, var(--panel));
  color: #dc2626;
}

.error-cell {
  max-width: 240px;
}

.error-cell__text {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  color: var(--red);
  font-size: 12px;
  line-height: 1.5;
}

.error-cell__ok {
  color: var(--muted);
  font-size: 12px;
}

.usage-logs__footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 16px;
  color: var(--muted);
  font-size: 12.5px;
}
</style>
