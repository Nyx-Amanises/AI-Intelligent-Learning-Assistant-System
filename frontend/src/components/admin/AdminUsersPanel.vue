<template>
  <div class="admin-users">
    <div class="admin-stats-grid" aria-label="用户统计概览">
      <div class="admin-stat-card surface">
        <span class="admin-stat-card__label">注册用户总数</span>
        <strong class="admin-stat-card__value">{{ stats.totalUsers }}</strong>
      </div>
      <div class="admin-stat-card surface">
        <span class="admin-stat-card__label">正常启用</span>
        <strong class="admin-stat-card__value is-ok">{{ stats.activeUsers }}</strong>
      </div>
      <div class="admin-stat-card surface">
        <span class="admin-stat-card__label">已禁用账号</span>
        <strong class="admin-stat-card__value" :class="{ 'is-warn': stats.disabledUsers > 0 }">{{
          stats.disabledUsers
        }}</strong>
      </div>
      <div class="admin-stat-card surface">
        <span class="admin-stat-card__label">系统管理员</span>
        <strong class="admin-stat-card__value is-brand">{{ stats.adminUsers }}</strong>
      </div>
    </div>

    <section class="admin-panel surface" aria-label="注册用户列表">
      <div class="admin-panel__toolbar">
        <div class="admin-panel__filters">
          <el-input
            v-model="filters.keyword"
            clearable
            size="small"
            class="admin-panel__search"
            placeholder="搜索用户名、昵称或邮箱"
            @keyup.enter="reloadFirstPage"
            @clear="reloadFirstPage"
          />

          <el-select
            v-model="filters.roleCode"
            clearable
            size="small"
            class="admin-panel__select"
            placeholder="全部角色"
            @change="reloadFirstPage"
          >
            <el-option label="普通用户" value="USER" />
            <el-option label="管理员" value="ADMIN" />
          </el-select>

          <el-select
            v-model="filters.status"
            clearable
            size="small"
            class="admin-panel__select"
            placeholder="全部状态"
            @change="reloadFirstPage"
          >
            <el-option label="正常启用" :value="1" />
            <el-option label="已禁用" :value="0" />
          </el-select>
        </div>

        <el-button size="small" :loading="loading" @click="refreshAll">
          <AppIcon v-if="!loading" name="refresh" :size="14" />刷新
        </el-button>
      </div>

      <div v-if="loading && !users.length" class="admin-panel__state">正在加载用户列表…</div>
      <div v-else-if="error" class="admin-panel__state admin-panel__state--error">
        <span>{{ error }}</span>
        <el-button size="small" @click="refreshAll">重试</el-button>
      </div>
      <div v-else-if="!users.length" class="admin-panel__state">当前筛选条件下暂无匹配用户</div>

      <div v-else class="admin-panel__table-wrap">
        <table class="admin-panel__table">
          <thead>
            <tr>
              <th>用户</th>
              <th>邮箱</th>
              <th>角色</th>
              <th>累计 AI 用量</th>
              <th>密码状态</th>
              <th>账号状态</th>
              <th>最近登录</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in users" :key="row.id">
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
                      <span v-if="isSelf(row)" class="self-badge">当前账号</span>
                    </div>
                    <small>@{{ row.username }} · #{{ row.id }}</small>
                  </div>
                </div>
              </td>
              <td class="email-cell">{{ row.email || '未绑定' }}</td>
              <td>
                <span class="role-chip" :class="row.roleCode === 'ADMIN' ? 'is-admin' : ''">
                  {{ row.roleCode === 'ADMIN' ? '管理员' : '普通用户' }}
                </span>
              </td>
              <td class="is-mono">
                <div class="usage-cell">
                  <strong>{{ formatCompactTokens(row.totalTokens || 0) }} Tokens</strong>
                  <small>{{ row.totalAiCalls || 0 }} 次 · ${{ formatCost(row.estimatedAiCost || 0) }}</small>
                </div>
              </td>
              <td>
                <span class="muted-text">{{ row.hasPassword ? '已设密' : '免密 / OAuth' }}</span>
              </td>
              <td>
                <span class="status-pill" :class="row.status === 1 ? 'is-ok' : 'is-fail'">
                  {{ row.status === 1 ? '正常' : '已禁用' }}
                </span>
              </td>
              <td>{{ formatDateTime(row.lastLoginTime) }}</td>
              <td>
                <div class="action-row">
                  <el-button link type="primary" size="small" @click="openUserUsageLogs(row)">用量明细</el-button>
                  <el-button
                    v-if="row.status === 1"
                    link
                    type="danger"
                    size="small"
                    :disabled="isSelf(row) || pendingUserId === row.id"
                    @click="toggleStatus(row, 0)"
                  >
                    禁用
                  </el-button>
                  <el-button
                    v-else
                    link
                    type="primary"
                    size="small"
                    :disabled="pendingUserId === row.id"
                    @click="toggleStatus(row, 1)"
                  >
                    启用
                  </el-button>
                  <el-button
                    link
                    size="small"
                    :disabled="isSelf(row) || pendingUserId === row.id"
                    @click="forceLogout(row)"
                  >
                    强制下线
                  </el-button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <footer v-if="total > 0" class="admin-panel__footer">
        <span>共 {{ total }} 位用户</span>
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
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  forceLogoutAdminUserApi,
  getAdminUsersPageApi,
  getAdminUserStatsApi,
  updateAdminUserStatusApi,
  type AdminUserItem,
  type AdminUserPagePayload,
  type AdminUserStats
} from '@/api/modules/admin'
import AppIcon from '@/components/AppIcon.vue'
import { useUserStore } from '@/stores/user'
import { resolveAvatarUrl } from '@/utils/avatar'
import { getErrorMessage } from '@/utils/errorMessage'
import { formatDateTime } from '@/utils/format'

const userStore = useUserStore()
const router = useRouter()

const stats = reactive<AdminUserStats>({
  totalUsers: 0,
  activeUsers: 0,
  disabledUsers: 0,
  adminUsers: 0
})

const filters = reactive({
  keyword: '',
  roleCode: '',
  status: undefined as number | undefined
})

const users = ref<AdminUserItem[]>([])
const loading = ref(false)
const error = ref('')
const current = ref(1)
const pageSize = ref(15)
const total = ref(0)
const pendingUserId = ref<number | null>(null)

const isSelf = (row: AdminUserItem) => userStore.profile?.id === row.id

const avatarInitial = (row: AdminUserItem) =>
  Array.from(row.nickname || row.username || '学')[0]?.toUpperCase() || '学'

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

const openUserUsageLogs = (row: AdminUserItem) => {
  void router.push({
    path: '/ai-config',
    query: { tab: 'logs', userId: String(row.id), username: row.username }
  })
}

const loadStats = async () => {
  try {
    const res = await getAdminUserStatsApi()
    const data = res.data.data as AdminUserStats | undefined
    if (data) {
      stats.totalUsers = data.totalUsers
      stats.activeUsers = data.activeUsers
      stats.disabledUsers = data.disabledUsers
      stats.adminUsers = data.adminUsers
    }
  } catch {
    /* 概览失败不阻塞主列表 */
  }
}

const loadUsers = async () => {
  loading.value = true
  error.value = ''
  try {
    const res = await getAdminUsersPageApi({
      current: current.value,
      size: pageSize.value,
      keyword: filters.keyword.trim() || undefined,
      roleCode: filters.roleCode || undefined,
      status: filters.status
    })
    const payload = res.data.data as AdminUserPagePayload
    users.value = payload.records || []
    total.value = payload.total || 0
  } catch (err) {
    error.value = getErrorMessage(err, '加载用户列表失败')
  } finally {
    loading.value = false
  }
}

const refreshAll = () => {
  void Promise.all([loadStats(), loadUsers()])
}

const reloadFirstPage = () => {
  current.value = 1
  void loadUsers()
}

const changePage = (page: number) => {
  current.value = page
  void loadUsers()
}

const toggleStatus = async (row: AdminUserItem, nextStatus: 0 | 1) => {
  const isDisabling = nextStatus === 0
  let reason = ''
  try {
    if (isDisabling) {
      const promptRes = await ElMessageBox.prompt(
        `禁用后账号「${row.username}」将无法登录，且已签发的令牌会立刻失效。可填写操作备注（选填）：`,
        '确认禁用账号',
        {
          confirmButtonText: '确认禁用',
          cancelButtonText: '取消',
          inputPlaceholder: '例如：异常高频请求 / 违规测试账号',
          type: 'warning'
        }
      )
      reason = promptRes.value?.trim() || ''
    } else {
      await ElMessageBox.confirm(`确定重新启用账号「${row.username}」吗？`, '确认启用账号', {
        confirmButtonText: '确认启用',
        cancelButtonText: '取消',
        type: 'info'
      })
    }
  } catch {
    return
  }

  pendingUserId.value = row.id
  try {
    const res = await updateAdminUserStatusApi(row.id, { status: nextStatus, reason: reason || undefined })
    ElMessage.success(res.data.message || (isDisabling ? '已禁用该账号' : '已启用该账号'))
    await Promise.all([loadStats(), loadUsers()])
  } catch (err) {
    ElMessage.error(getErrorMessage(err, '更新账号状态失败'))
  } finally {
    pendingUserId.value = null
  }
}

const forceLogout = async (row: AdminUserItem) => {
  try {
    await ElMessageBox.confirm(
      `确定强制「${row.username}」下线吗？该用户所有设备的登录状态会立刻失效，需要重新登录。`,
      '强制下线确认',
      {
        confirmButtonText: '确认下线',
        cancelButtonText: '取消',
        type: 'warning'
      }
    )
  } catch {
    return
  }

  pendingUserId.value = row.id
  try {
    const res = await forceLogoutAdminUserApi(row.id)
    ElMessage.success(res.data.message || '已强制下线')
  } catch (err) {
    ElMessage.error(getErrorMessage(err, '强制下线失败'))
  } finally {
    pendingUserId.value = null
  }
}

onMounted(() => {
  refreshAll()
})
</script>

<style scoped>
.admin-users {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.admin-stats-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.admin-stat-card {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 16px 18px;
  border-radius: 14px;
}

.admin-stat-card__label {
  color: var(--muted);
  font-size: 12.5px;
}

.admin-stat-card__value {
  color: var(--text);
  font-size: 24px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  line-height: 1.2;
}

.admin-stat-card__value.is-ok {
  color: #15803d;
}

.admin-stat-card__value.is-warn {
  color: var(--red, #dc2626);
}

.admin-stat-card__value.is-brand {
  color: var(--brand);
}

.admin-panel {
  padding: 20px 22px;
  border-radius: 16px;
}

.admin-panel__toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px 12px;
  margin-bottom: 16px;
}

.admin-panel__filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.admin-panel__search {
  width: 220px;
}

.admin-panel__select {
  width: 124px;
}

.admin-panel__state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  min-height: 200px;
  color: var(--muted);
  font-size: 13.5px;
}

.admin-panel__state--error {
  color: var(--red);
}

.admin-panel__table-wrap {
  overflow-x: auto;
}

.admin-panel__table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}

.admin-panel__table th,
.admin-panel__table td {
  padding: 11px 10px;
  border-bottom: 1px solid var(--line);
  text-align: left;
  vertical-align: middle;
}

.admin-panel__table th {
  color: var(--muted);
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}

.admin-panel__table tbody tr:hover td {
  background: var(--panel-hover);
}

.admin-panel__table :is(th, td):last-child {
  position: sticky;
  right: 0;
  background: var(--panel);
  box-shadow: -1px 0 var(--line);
}

.email-cell {
  min-width: 112px;
  overflow-wrap: anywhere;
}

.user-cell {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 170px;
}

.user-cell__avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  border-radius: 50%;
  object-fit: cover;
  flex-shrink: 0;
  background: var(--bg-secondary);
  color: var(--text);
  font-size: 13px;
  font-weight: 600;
}

.user-cell__meta {
  overflow-wrap: anywhere;
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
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
  font-size: 12px;
}

.self-badge {
  padding: 1px 6px;
  border-radius: 999px;
  background: var(--brand-soft, rgba(59, 130, 246, 0.12));
  color: var(--brand);
  font-size: 11px;
  font-weight: 600;
}

.role-chip {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 6px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 12px;
  white-space: nowrap;
}

.role-chip.is-admin {
  background: rgba(59, 130, 246, 0.12);
  color: var(--brand);
  font-weight: 600;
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

.muted-text {
  color: var(--muted);
  font-size: 12.5px;
}

.is-mono {
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.usage-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.usage-cell strong {
  color: var(--text);
  font-weight: 600;
}

.usage-cell small {
  color: var(--muted);
  font-size: 11.5px;
}

.action-row {
  display: flex;
  align-items: center;
  gap: 4px;
  white-space: nowrap;
}

.action-row :deep(.el-button + .el-button) {
  margin-left: 0;
}

@media (max-width: 1280px) {
  .admin-panel__table :is(th, td) {
    padding-inline: 6px;
  }
}

@media (max-width: 760px) {
  .action-row {
    flex-direction: column;
  }
}

.admin-panel__footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 16px;
  color: var(--muted);
  font-size: 12.5px;
}

@media (max-width: 900px) {
  .admin-stats-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
