<template>
  <section class="audit-logs surface" aria-label="安全审计日志列表">
    <div class="audit-logs__toolbar">
      <div class="audit-logs__filters">
        <el-select
          v-model="filters.eventType"
          clearable
          filterable
          size="small"
          class="audit-logs__select"
          placeholder="全部事件类型"
          @change="reloadFirstPage"
        >
          <el-option v-for="item in AUDIT_EVENT_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>

        <el-select
          v-model="filters.result"
          clearable
          size="small"
          class="audit-logs__select audit-logs__select--sm"
          placeholder="全部结果"
          @change="reloadFirstPage"
        >
          <el-option v-for="item in AUDIT_RESULT_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>

        <el-input
          v-model="filters.keyword"
          clearable
          size="small"
          class="audit-logs__search"
          placeholder="搜索用户名、来源 IP、路径或详情"
          @keyup.enter="reloadFirstPage"
          @clear="reloadFirstPage"
        />
      </div>

      <el-button size="small" :loading="loading" @click="loadLogs">
        <AppIcon v-if="!loading" name="refresh" :size="14" />刷新
      </el-button>
    </div>

    <div v-if="loading && !logs.length" class="audit-logs__state">正在加载安全审计日志…</div>
    <div v-else-if="error" class="audit-logs__state audit-logs__state--error">
      <span>{{ error }}</span>
      <el-button size="small" @click="loadLogs">重试</el-button>
    </div>
    <div v-else-if="!logs.length" class="audit-logs__state">当前筛选条件下暂无安全审计记录</div>

    <div v-else class="audit-logs__table-wrap">
      <table class="audit-logs__table">
        <thead>
          <tr>
            <th>时间</th>
            <th>事件类型</th>
            <th>结果</th>
            <th>操作主体</th>
            <th>来源 IP</th>
            <th>请求路径</th>
            <th>事件摘要</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in logs" :key="row.id" @click="selected = row">
            <td class="is-mono">{{ formatDateTime(row.createdAt) }}</td>
            <td>
              <span class="event-chip">{{ formatEventType(row.eventType) }}</span>
            </td>
            <td>
              <span class="status-pill" :class="resultClass(row.result)">
                {{ AUDIT_RESULT_LABELS[row.result] || row.result }}
              </span>
            </td>
            <td>
              <div class="actor-cell">
                <strong>{{ row.username || '匿名 / 未登录' }}</strong>
                <small v-if="row.userId">UID #{{ row.userId }}</small>
              </div>
            </td>
            <td class="is-mono">{{ row.clientIp || '—' }}</td>
            <td class="path-cell" :title="row.requestPath || ''">{{ row.requestPath || '—' }}</td>
            <td class="detail-cell" :title="row.detail || ''">{{ row.detail || '—' }}</td>
            <td><el-button link type="primary" size="small" @click.stop="selected = row">查看详情</el-button></td>
          </tr>
        </tbody>
      </table>
    </div>

    <AdminLogDetailDialog
      v-if="selected"
      :title="`安全审计详情 #${selected.id}`"
      :fields="{
        时间: formatDateTime(selected.createdAt, { withSeconds: true }),
        事件类型: formatEventType(selected.eventType),
        结果: AUDIT_RESULT_LABELS[selected.result] || selected.result,
        操作主体: selected.username || '匿名 / 未登录',
        用户编号: selected.userId,
        '来源 IP': selected.clientIp,
        请求路径: selected.requestPath,
        详情: selected.detail
      }"
      @close="selected = null"
    />

    <footer v-if="total > 0" class="audit-logs__footer">
      <span>共 {{ total }} 条安全审计记录</span>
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
import { onMounted, reactive, ref } from 'vue'
import {
  AUDIT_EVENT_LABELS,
  AUDIT_EVENT_OPTIONS,
  AUDIT_RESULT_LABELS,
  AUDIT_RESULT_OPTIONS,
  getSecurityAuditLogsApi,
  type SecurityAuditLogItem,
  type SecurityAuditPagePayload
} from '@/api/modules/admin'
import AppIcon from '@/components/AppIcon.vue'
import AdminLogDetailDialog from './AdminLogDetailDialog.vue'
import { getErrorMessage } from '@/utils/errorMessage'
import { formatDateTime } from '@/utils/format'

const filters = reactive({
  eventType: '',
  result: '',
  keyword: ''
})

const logs = ref<SecurityAuditLogItem[]>([])
const selected = ref<SecurityAuditLogItem | null>(null)
const loading = ref(false)
const error = ref('')
const current = ref(1)
const pageSize = ref(20)
const total = ref(0)

const formatEventType = (eventType?: string) => (eventType ? AUDIT_EVENT_LABELS[eventType] || eventType : '未知事件')

const resultClass = (result?: string) => {
  if (result === 'SUCCESS') return 'is-ok'
  if (result === 'BLOCKED') return 'is-blocked'
  return 'is-fail'
}

const loadLogs = async () => {
  loading.value = true
  error.value = ''
  try {
    const res = await getSecurityAuditLogsApi({
      current: current.value,
      size: pageSize.value,
      eventType: filters.eventType || undefined,
      result: filters.result || undefined,
      keyword: filters.keyword.trim() || undefined
    })
    const payload = res.data.data as SecurityAuditPagePayload
    logs.value = payload.records || []
    total.value = payload.total || 0
  } catch (err) {
    error.value = getErrorMessage(err, '加载安全审计日志失败')
  } finally {
    loading.value = false
  }
}

const reloadFirstPage = () => {
  current.value = 1
  void loadLogs()
}

const changePage = (page: number) => {
  current.value = page
  void loadLogs()
}

onMounted(() => {
  void loadLogs()
})
</script>

<style scoped>
.audit-logs {
  padding: 20px 22px;
  border-radius: 16px;
}

.audit-logs__toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px 12px;
  margin-bottom: 16px;
}

.audit-logs__filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.audit-logs__select {
  width: 164px;
}

.audit-logs__select--sm {
  width: 112px;
}

.audit-logs__search {
  width: 240px;
}

.audit-logs__state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  min-height: 200px;
  color: var(--muted);
  font-size: 13.5px;
}

.audit-logs__state--error {
  color: var(--red);
}

.audit-logs__table-wrap {
  overflow-x: auto;
}

.audit-logs__table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}

.audit-logs__table th,
.audit-logs__table td {
  padding: 11px 10px;
  border-bottom: 1px solid var(--line);
  text-align: left;
  vertical-align: middle;
}

.audit-logs__table th {
  color: var(--muted);
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}

.audit-logs__table tbody tr {
  cursor: pointer;
}

.audit-logs__table :is(th, td):last-child {
  position: sticky;
  right: 0;
  background: var(--panel);
  box-shadow: -1px 0 var(--line);
}

.audit-logs__table tbody tr:hover td {
  background: var(--panel-hover);
}

.is-mono {
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.event-chip {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 6px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 12px;
  white-space: nowrap;
}

.status-pill {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}

.status-pill.is-ok {
  background: rgba(22, 163, 74, 0.12);
  color: #15803d;
}

.status-pill.is-fail {
  background: rgba(220, 38, 38, 0.12);
  color: #dc2626;
}

.status-pill.is-blocked {
  background: rgba(217, 119, 6, 0.14);
  color: #b45309;
}

.actor-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
  white-space: nowrap;
}

.actor-cell strong {
  color: var(--text);
  font-weight: 600;
}

.actor-cell small {
  color: var(--muted);
  font-size: 11.5px;
}

.path-cell {
  max-width: 210px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--text-secondary);
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 12px;
}

.detail-cell {
  max-width: 340px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--text-secondary);
}

.audit-logs__footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 16px;
  color: var(--muted);
  font-size: 12.5px;
}
</style>
