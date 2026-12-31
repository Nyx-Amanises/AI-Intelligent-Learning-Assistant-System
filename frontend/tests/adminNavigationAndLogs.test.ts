import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import SecurityAuditPanel from '@/components/admin/SecurityAuditPanel.vue'
import AiUserUsagePanel from '@/components/ai/AiUserUsagePanel.vue'
import AiUsageLogsPanel from '@/components/ai/AiUsageLogsPanel.vue'
import WorkspaceSidebar from '@/components/layout/WorkspaceSidebar.vue'
import { resolveRouteBreadcrumb } from '@/config/navigation'
import { useUserStore } from '@/stores/user'

const api = vi.hoisted(() => ({ users: vi.fn(), logs: vi.fn(), audit: vi.fn() }))
vi.mock('@/api/modules/ai', () => ({
  getAiUserUsagePageApi: api.users,
  getAiUsageLogsApi: api.logs
}))
vi.mock('@/api/modules/admin', () => ({
  getSecurityAuditLogsApi: api.audit,
  AUDIT_EVENT_LABELS: { LOGIN_SUCCESS: '登录成功' },
  AUDIT_RESULT_LABELS: { SUCCESS: '成功' },
  AUDIT_EVENT_OPTIONS: [],
  AUDIT_RESULT_OPTIONS: []
}))

const createTestRouter = () => createRouter({
  history: createMemoryHistory(),
  routes: ['/resources', '/admin/system', '/ai-config', '/rag-eval']
    .map(path => ({ path, component: { template: '<div />' } }))
})

const stubs = {
  ElSelect: true,
  ElOption: true,
  ElInput: true,
  ElButton: { template: '<button><slot /></button>' },
  ElPagination: true,
  ElDialog: { template: '<section role="dialog"><slot /></section>' },
  CompactDateRangePicker: true
}
const page = (row: object) => ({ data: { data: { records: [row], total: 1 } } })

describe('系统管理导航与日志明细', () => {
  it('七个子页的主菜单、二级菜单和页面标题一致，AI 配置默认落到档案', async () => {
    const router = createTestRouter()
    const pinia = createPinia()
    useUserStore(pinia).profile = { roleCode: 'ADMIN' }
    await router.push('/ai-config')
    expect(resolveRouteBreadcrumb(router.currentRoute.value).pageLabel).toBe('密钥与模型配置')
    const wrapper = mount(WorkspaceSidebar, { global: { plugins: [router, pinia] } })
    for (const [url, title] of [
      ['/ai-config?tab=usage', '模型调用分析'],
      ['/ai-config?tab=profiles', '密钥与模型配置'],
      ['/ai-config?tab=logs', '使用日志'],
      ['/rag-eval', '检索评测'],
      ['/admin/system?tab=users', '用户管理'],
      ['/admin/system?tab=audit', '安全审计日志'],
      ['/admin/system?tab=health', '运行健康探针']
    ]) {
      await router.push(url)
      const button = wrapper.get('.rail__item.is-active[aria-current="location"]')
      expect(button.text()).toBe('系统管理')
      await button.trigger('mouseenter')
      expect(wrapper.get('.rail-flyout__link.is-active').text()).toBe(title)
      expect(resolveRouteBreadcrumb(router.currentRoute.value).pageLabel).toBe(title)
    }
    wrapper.unmount()
  })

  it('用户用量按不同统计口径分列，查看明细继承筛选条件且支持取消筛选和展开错误', async () => {
    const router = createTestRouter()
    await router.push('/ai-config?tab=usage')
    const global = { plugins: [router], stubs }
    const filters = { startDate: '2026-12-01', endDate: '2026-12-20', modelName: 'chat-v4', bizScene: 'SUMMARY' }
    api.users.mockResolvedValueOnce(page({
      userId: 5, nickname: '管理员', username: 'test', roleCode: 'ADMIN', calls: 12,
      successRate: 95, topModel: 'chat-v4', topSceneLabel: '文本向量化', totalTokens: 10
    }))
    const users = mount(AiUserUsagePanel, {
      props: {
        dateRange: { days: 0, startDate: filters.startDate, endDate: filters.endDate },
        modelName: filters.modelName, bizScene: filters.bizScene, totalWindowTokens: 20, refreshKey: 1
      },
      global
    })
    await flushPromises()
    expect(users.get('.user-cell__name').text()).toBe('管理员')
    expect(users.findAll('td').map(td => td.text())).toEqual(expect.arrayContaining(['chat-v4', '文本向量化']))
    await users.get('tbody button').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query).toMatchObject({ tab: 'logs', userId: '5', ...filters })
    api.logs.mockResolvedValue(page({
      id: 24, status: 'FAILED', errorMessage: '调用超时', estimatedCost: 0, cachedTokens: 148, httpStatus: 504
    }))
    const logs = mount(AiUsageLogsPanel, { global })
    users.unmount()
    await flushPromises()
    expect(api.logs).toHaveBeenCalledWith(expect.objectContaining({ userId: 5, ...filters }))
    await logs.get('tbody tr').trigger('click')
    expect(logs.get('.log-detail').text()).toContain('调用超时')
    expect(logs.get('.log-detail').text()).toContain('148')
    await logs.get('[aria-label="清除用户筛选"]').trigger('click')
    await flushPromises()
    expect(api.logs).toHaveBeenLastCalledWith(expect.objectContaining({ ...filters, userId: undefined }))
    expect(api.logs).toHaveBeenCalledTimes(2)
    await router.push('/ai-config?tab=logs&days=30&userId=0')
    await flushPromises()
    expect(api.logs).toHaveBeenLastCalledWith(expect.objectContaining({ userId: 0, days: 30, modelName: undefined }))
    expect(logs.text()).toContain('系统 / 匿名调用')
    logs.unmount()
  })

  it('审计日志通过操作按钮展示完整路径、时间和详情', async () => {
    api.audit.mockResolvedValueOnce(page({
      id: 30, eventType: 'LOGIN_SUCCESS', result: 'SUCCESS', requestPath: '/api/session',
      createdAt: '2026-12-17T11:14:22', detail: '查看完整审计记录'
    }))
    const wrapper = mount(SecurityAuditPanel, { global: { stubs } })
    await flushPromises()
    await wrapper.get('tbody button').trigger('click')
    const detail = wrapper.get('.log-detail').text()
    expect(detail).toContain('11:14:22')
    expect(detail).toContain('/api/session')
    expect(detail).toContain('查看完整审计记录')
    wrapper.unmount()
  })
})
