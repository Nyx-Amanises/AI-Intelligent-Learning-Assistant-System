<template>
  <section class="usage-logs surface" aria-label="AI 调用使用日志">
    <div class="usage-logs__toolbar">
      <div class="usage-logs__filters">
        <CompactDateRangePicker :model-value="dateRange" @change="handleDateRangeChange" />

        <el-select :model-value="bizScene" clearable placeholder="全部业务场景" size="small" class="usage-logs__select" @change="replaceFilter({ bizScene: $event || undefined })">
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

        <span v-if="modelName" class="user-filter-chip">
          <span>仅看模型：{{ modelName }}</span>
          <button type="button" aria-label="清除模型筛选" @click="replaceFilter({ modelName: undefined })">×</button>
        </span>
        <span v-if="userId !== undefined" class="user-filter-chip">
          <span>仅看用户：{{ filterUserLabel }}</span>
          <button type="button" aria-label="清除用户筛选" @click="replaceFilter({ userId: undefined, username: undefined })">×</button>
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
            <th>响应 / 失败原因</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in logs" :key="row.id" @click="selected = row">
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
              <span v-else class="error-cell__ok">{{ row.httpStatus ? `HTTP ${row.httpStatus}` : row.status === 'SUCCESS' ? '正常完成' : '无响应信息' }}</span>
            </td>
            <td><el-button link type="primary" size="small" @click.stop="selected = row">查看详情</el-button></td>
          </tr>
        </tbody>
      </table>
    </div>

    <AdminLogDetailDialog
      v-if="selected"
      :title="`使用日志详情 #${selected.id}`"
      :fields="{
        调用时间: formatTime(selected.createdAt),
        用户: selected.userId ? selected.username || selected.nickname : '系统 / 匿名调用',
        用户编号: selected.userId,
        业务场景: selected.sceneLabel,
        调用类型: selected.callType,
        服务商: selected.providerType,
        模型: selected.modelName,
        配置档案: selected.profileName,
        '总 Token': formatInt(selected.totalTokens),
        '输入 / 输出 / 缓存': [selected.inputTokens, selected.outputTokens, selected.cachedTokens].map(formatInt).join(' / '),
        预估费用: '$' + formatCost(selected.estimatedCost),
        耗时: formatLatency(selected.latencyMs),
        状态: selected.status === 'SUCCESS' ? '成功' : '失败',
        'HTTP 状态码': selected.httpStatus,
        失败原因: selected.errorMessage
      }"
      @close="selected = null"
    />

    <footer v-if="total > 0" class="usage-logs__footer">
      <span>共 {{ total }} 条调用记录</span>
      <el-pagination
        :current-page="current"
        :page-size="pageSize"
        :total="total"
        layout="prev, pager, next"
        size="small"
        @current-change="changePage"
      />
    </footer>
  </section>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getAiUsageLogsApi, type AiUsageLogItem } from '@/api/modules/ai'
import AppIcon from '@/components/AppIcon.vue'
import AdminLogDetailDialog from '@/components/admin/AdminLogDetailDialog.vue'
import CompactDateRangePicker, { type DateRangeValue } from '@/components/CompactDateRangePicker.vue'
import { getErrorMessage } from '@/utils/errorMessage'
import { SCENE_OPTIONS } from './usageScenes'

const route = useRoute()
const router = useRouter()

const queryText = (value: unknown) => typeof value === 'string' ? value.trim() : ''
const dateRange = computed<DateRangeValue>(() => {
  const startDate = queryText(route.query.startDate)
  const endDate = queryText(route.query.endDate)
  const datePattern = /^\d{4}-\d{2}-\d{2}$/
  if (datePattern.test(startDate) && datePattern.test(endDate) && startDate <= endDate) {
    return { startDate, endDate, days: 0 }
  }
  const days = Number(route.query.days)
  return { days: [1, 7, 30].includes(days) ? days : 7, startDate: '', endDate: '' }
})

const filters = reactive({ status: '', keyword: '' })
const modelName = computed(() => queryText(route.query.modelName))
const bizScene = computed(() => SCENE_OPTIONS.find(s => s.value === route.query.bizScene)?.value || '')
const userId = computed(() => {
  const raw = queryText(route.query.userId)
  return /^\d+$/.test(raw) && Number.isSafeInteger(Number(raw)) ? Number(raw) : undefined
})

const filterUserLabel = computed(() => {
  if (userId.value === 0) return '系统 / 匿名调用'
  const username = queryText(route.query.username)
  return username ? `${username} (#${userId.value})` : `UID #${userId.value}`
})

const logs = ref<AiUsageLogItem[]>([])
const selected = ref<AiUsageLogItem | null>(null)
const current = ref(1)
const pageSize = 15
const total = ref(0)
const loading = ref(false)
const error = ref('')

const formatTime = (raw: string) => (raw ? raw.replace('T', ' ').slice(0, 19) : '—')
const formatInt = (n: number) => (n || 0).toLocaleString('zh-CN')
const formatCost = (c: number) => (c >= 0.01 ? c.toFixed(4) : c.toFixed(6))
const formatLatency = (ms: number) => {
  if (!Number.isFinite(ms)) return '—'
  return ms >= 1000 ? `${(ms / 1000).toFixed(2)}s` : `${ms}ms`
}

let logRequest = 0
async function loadLogs() {
  const request = ++logRequest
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
      modelName: modelName.value || undefined,
      bizScene: bizScene.value || undefined,
      status: filters.status || undefined,
      keyword: filters.keyword.trim() || undefined,
      userId: userId.value
    })
    if (request !== logRequest) return
    const page = res.data.data
    logs.value = page.records || []
    total.value = page.total || 0
  } catch (err) {
    if (request === logRequest) error.value = getErrorMessage(err, '无法加载 AI 调用日志')
  } finally {
    if (request === logRequest) loading.value = false
  }
}

function reloadFirstPage() {
  current.value = 1
  void loadLogs()
}

function replaceFilter(values: Record<string, string | undefined>) {
  void router.replace({ path: route.path, query: { ...route.query, ...values } })
}

function handleDateRangeChange(range: DateRangeValue) {
  replaceFilter({
    days: range.days ? String(range.days) : undefined,
    startDate: range.startDate || undefined,
    endDate: range.endDate || undefined
  })
}

function changePage(p: number) {
  current.value = p
  void loadLogs()
}

watch(
  [userId, modelName, bizScene, () => dateRange.value.days, () => dateRange.value.startDate, () => dateRange.value.endDate],
  () => {
    selected.value = null
    logs.value = []
    total.value = 0
    reloadFirstPage()
  },
  { immediate: true }
)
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

.usage-logs__table tbody tr {
  cursor: pointer;
}

.usage-logs__table :is(th, td):last-child {
  position: sticky;
  right: 0;
  background: var(--panel);
  box-shadow: -1px 0 var(--line);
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
