import http from '@/api/http'

export interface AdminUserItem {
  id: number
  username: string
  nickname?: string
  email?: string
  avatarUrl?: string
  roleCode: string
  status: number
  hasPassword: boolean
  totalAiCalls?: number
  totalTokens?: number
  estimatedAiCost?: number
  lastLoginTime?: string
  createdAt?: string
}

export interface AdminUserStats {
  totalUsers: number
  activeUsers: number
  disabledUsers: number
  adminUsers: number
}

export interface AdminUserPagePayload {
  current: number
  size: number
  total: number
  pages: number
  records: AdminUserItem[]
}

export interface SecurityAuditLogItem {
  id: number
  eventType: string
  userId?: number
  username?: string
  clientIp?: string
  requestPath?: string
  result: string
  detail?: string
  createdAt?: string
}

export interface SecurityAuditPagePayload {
  current: number
  size: number
  total: number
  pages: number
  records: SecurityAuditLogItem[]
}

export const AUDIT_EVENT_OPTIONS: { label: string; value: string }[] = [
  { label: '登录成功', value: 'LOGIN_SUCCESS' },
  { label: '登录失败', value: 'LOGIN_FAILURE' },
  { label: '登录锁定', value: 'LOGIN_LOCKED' },
  { label: '注册成功', value: 'REGISTER_SUCCESS' },
  { label: '修改密码', value: 'PASSWORD_CHANGED' },
  { label: '发送重置验证码', value: 'PASSWORD_RESET_CODE_SENT' },
  { label: '重置密码成功', value: 'PASSWORD_RESET_SUCCESS' },
  { label: '发送邮箱验证码', value: 'EMAIL_CODE_SENT' },
  { label: '邮箱验证绑定', value: 'EMAIL_VERIFIED' },
  { label: '限流拦截', value: 'RATE_LIMIT_BLOCKED' },
  { label: 'AI 全局配置变更', value: 'GLOBAL_AI_CONFIG_UPDATED' },
  { label: '账号状态变更', value: 'ADMIN_USER_STATUS_UPDATED' },
  { label: '强制用户下线', value: 'ADMIN_USER_TOKENS_REVOKED' }
]

export const AUDIT_EVENT_LABELS: Record<string, string> = Object.fromEntries(
  AUDIT_EVENT_OPTIONS.map((item) => [item.value, item.label])
)

export const AUDIT_RESULT_OPTIONS: { label: string; value: string }[] = [
  { label: '成功', value: 'SUCCESS' },
  { label: '失败', value: 'FAILURE' },
  { label: '已拦截', value: 'BLOCKED' }
]

export const AUDIT_RESULT_LABELS: Record<string, string> = {
  SUCCESS: '成功',
  FAILURE: '失败',
  BLOCKED: '已拦截'
}

export const getAdminUsersPageApi = (params: {
  current?: number
  size?: number
  keyword?: string
  roleCode?: string
  status?: number
}) => http.get('/admin/users/page', { params })

export const getAdminUserStatsApi = () => http.get('/admin/users/stats')

export const updateAdminUserStatusApi = (userId: number, data: { status: 0 | 1; reason?: string }) =>
  http.put(`/admin/users/${userId}/status`, data)

export const forceLogoutAdminUserApi = (userId: number) => http.post(`/admin/users/${userId}/force-logout`)

export interface SystemHealthComponent {
  status: string
  details?: Record<string, unknown>
  components?: Record<string, SystemHealthComponent>
}

export interface SystemHealthPayload {
  status: string
  components: Record<string, SystemHealthComponent>
  jvm: {
    uptimeSeconds: number
    usedMemoryMb: number
    totalMemoryMb: number
    maxMemoryMb: number
    availableProcessors: number
  }
}

export const getSecurityAuditLogsApi = (params: {
  current?: number
  size?: number
  eventType?: string
  result?: string
  keyword?: string
}) => http.get('/admin/security-audit/page', { params })

export const getAdminSystemHealthApi = () => http.get('/admin/system/health')
