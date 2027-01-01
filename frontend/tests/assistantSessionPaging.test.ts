import { mount } from '@vue/test-utils'
import { reactive } from 'vue'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import AssistantSessionSidebar from '@/components/assistant/AssistantSessionSidebar.vue'
import { useAssistantSessions } from '@/composables/useAssistantSessions'

const api = vi.hoisted(() => ({
  page: vi.fn(), detail: vi.fn(), pin: vi.fn(), remove: vi.fn(), error: vi.fn(), success: vi.fn()
}))
const user = reactive({ token: 'user-a' })

vi.mock('@/stores/user', () => ({ useUserStore: () => user }))
vi.mock('element-plus', () => ({ ElMessage: { error: api.error, success: api.success } }))
vi.mock('@/api/modules/assistant', () => ({
  getAssistantSessionPageApi: api.page,
  getAssistantSessionDetailApi: api.detail,
  updateAssistantSessionPinnedApi: api.pin,
  deleteAssistantSessionApi: api.remove
}))

const row = (id: number) => ({ id, title: '对话' + id, pinned: 0 })
const response = <T>(data: T) => ({ data: { data } })
const page = (current: number, rows: ReturnType<typeof row>[]) =>
  response({
    current, size: 30, total: rows.length, pages: Math.ceil(rows.length / 30),
    records: rows.slice((current - 1) * 30, current * 30)
  })

function pendingPage() {
  let resolve!: (value: ReturnType<typeof page>) => void
  api.page.mockReturnValueOnce(new Promise(done => { resolve = done }))
  return resolve
}

const setup = async () => {
  const rows = Array.from({ length: 105 }, (_, index) => row(index + 1))
  api.page.mockImplementation(({ current }) => page(current, rows))
  api.detail.mockImplementation((id: number) => response({ ...row(id), messages: [], recentToolCalls: [] }))
  const sessions = useAssistantSessions({
    resolveBoundPayload: () => null, beforeSwitch: vi.fn(), isStreamingSession: () => false,
    onDetailLoaded: vi.fn(), afterSelect: vi.fn()
  })
  await sessions.loadSessionPage(false)
  return { sessions, rows }
}

beforeEach(() => {
  vi.resetAllMocks()
  user.token = 'user-a'
})

describe('助手历史会话分页', () => {
  it('首屏只取 30 条，按需翻到第 105 条后停止，刷新保留当前旧会话', async () => {
    const { sessions, rows } = await setup()
    expect(api.page).toHaveBeenCalledTimes(1)
    expect(api.page).toHaveBeenCalledWith({ current: 1, size: 30 })
    expect(sessions.sessionPage.records).toHaveLength(30)
    for (let current = 2; current <= 4; current++) {
      await sessions.loadMoreSessions()
      expect(api.page).toHaveBeenLastCalledWith({ current, size: 30 })
    }
    expect(sessions.hasMoreSessions.value).toBe(false)
    await sessions.loadMoreSessions()
    expect(api.page).toHaveBeenCalledTimes(4)
    expect(sessions.sessionPage.records).toHaveLength(105)
    await sessions.selectSession(105)
    await sessions.loadSessionPage(true)
    expect(api.page).toHaveBeenCalledTimes(5)
    expect(api.page).toHaveBeenLastCalledWith({ current: 1, size: 30 })
    expect(sessions.sessionDetail.value?.id).toBe(105)
    expect(sessions.sessionPage.records).toContainEqual(row(105))
    expect(api.detail).toHaveBeenCalledTimes(1)
    await sessions.loadMoreSessions()
    expect(sessions.sessionPage.records).toEqual([...rows.slice(0, 60), row(105)])
    await sessions.loadMoreSessions()
    await sessions.loadMoreSessions()
    expect(sessions.sessionPage.records).toEqual(rows)
  })

  it('同时点击只请求一次，重叠记录去重，请求失败和页码错误可在原位置重试', async () => {
    const { sessions, rows } = await setup()
    const resolve = pendingPage()
    const loading = sessions.loadMoreSessions()
    await sessions.loadMoreSessions()
    expect(api.page).toHaveBeenCalledTimes(2)
    rows.unshift(row(106))
    resolve(page(2, rows))
    await loading
    expect(sessions.sessionPage.records).toHaveLength(59)
    expect(sessions.sessionPage.records.filter(item => item.id === 30)).toHaveLength(1)
    api.page.mockRejectedValueOnce(new Error('断网')).mockResolvedValueOnce(page(1, rows))
    await sessions.loadMoreSessions()
    await sessions.loadMoreSessions()
    expect(api.error).toHaveBeenCalledTimes(2)
    expect(sessions.sessionPage.current).toBe(2)
    expect(sessions.sessionPageLoading.value).toBe(false)
    await sessions.loadMoreSessions()
    expect(sessions.sessionPage.current).toBe(3)
    expect(api.page).toHaveBeenLastCalledWith({ current: 3, size: 30 })
  })

  it('置顶老对话后重新加载首页，后续翻页不会覆盖选中项或重复置顶行', async () => {
    const { sessions, rows } = await setup()
    await sessions.loadMoreSessions()
    await sessions.selectSession(51)
    const item = rows.splice(50, 1)[0]
    const pinned = { ...item, pinned: 1 }
    rows.unshift(pinned)
    api.pin.mockResolvedValueOnce(response(pinned))
    await sessions.updateSessionPinned(item, true)
    expect(sessions.sessionDetail.value?.pinned).toBe(1)
    expect(sessions.sessionPage.records[0]).toEqual(pinned)
    await sessions.loadMoreSessions()
    expect(sessions.sessionPage.records).toEqual(rows.slice(0, 60))
    expect(sessions.activeSessionId.value).toBe(51)
  })

  it('跨页多选在刷新后仍有效，部分删除失败仅重试失败项，旧分页回包不复活已删对话', async () => {
    const { sessions, rows } = await setup()
    sessions.setSelectionMode(true)
    sessions.updateSelection([9])
    await sessions.loadMoreSessions()
    sessions.updateSelection([9, 48])
    await sessions.loadSessionPage(false)
    expect(sessions.selectedSessionIds.value).toEqual([9, 48])
    const resolve = pendingPage()
    const previous = page(2, rows)
    const loading = sessions.loadMoreSessions()
    sessions.requestDeletion(sessions.selectedSessionIds.value)
    api.remove.mockImplementationOnce(() => rows.splice(8, 1)).mockRejectedValueOnce(new Error('断网'))
    const deleting = sessions.confirmDeletion()
    await sessions.loadMoreSessions()
    await deleting
    resolve(previous)
    await loading
    expect(sessions.pendingDeleteIds.value).toEqual([48])
    expect(sessions.selectedSessionIds.value).toEqual([48])
    expect(sessions.sessionPage.records).toContainEqual(row(48))
    expect(sessions.sessionPage.records).not.toContainEqual(row(9))
    expect(sessions.sessionPage.current).toBe(1)
    api.remove.mockImplementationOnce(() => rows.splice(rows.findIndex(item => item.id === 48), 1))
    await sessions.confirmDeletion()
    await sessions.loadMoreSessions()
    expect(sessions.sessionPage.records).toEqual(rows.slice(0, 60))
    expect(sessions.selectionMode.value).toBe(false)
    expect(api.remove.mock.calls.map(([id]) => id)).toEqual([9, 48, 48])
  })

  it('列表刷新和切换账号分别作废在途的下一页，不提前结束新请求', async () => {
    const { sessions, rows } = await setup()
    const resolveOld = pendingPage()
    const old = sessions.loadMoreSessions()
    const resolveRefresh = pendingPage()
    const refresh = sessions.loadSessionPage(false)
    resolveOld(page(2, rows))
    await old
    expect(sessions.sessionPageLoading.value).toBe(true)
    expect(sessions.sessionPage.records).toHaveLength(30)
    resolveRefresh(page(1, rows))
    await refresh
    const resolveMore = pendingPage()
    const more = sessions.loadMoreSessions()
    sessions.resetAccountSessions()
    api.page.mockResolvedValueOnce(page(1, [row(220)]))
    await sessions.loadSessionPage(false)
    resolveMore(page(2, rows))
    await more
    expect(sessions.sessionPage.records).toEqual([row(220)])
    expect(sessions.hasMoreSessions.value).toBe(false)
    expect(sessions.sessionPageLoading.value).toBe(false)
  })

  it('删除后刷新失败，继续加载会从首页重试补齐移动到前页的对话', async () => {
    const { sessions, rows } = await setup()
    await sessions.loadMoreSessions()
    sessions.requestDeletion([3])
    api.remove.mockImplementationOnce(() => rows.splice(2, 1))
    api.page.mockRejectedValueOnce(new Error('刷新失败'))
    await sessions.confirmDeletion()
    expect(sessions.sessionPage.records).not.toContainEqual(row(3))
    await sessions.loadMoreSessions()
    expect(api.page).toHaveBeenLastCalledWith({ current: 1, size: 30 })
    await sessions.loadMoreSessions()
    expect(sessions.sessionPage.records).toEqual(rows.slice(0, 60))
  })

  it('置顶后的刷新晚于切换账号返回，不能在新账号弹出成功提示', async () => {
    const { sessions, rows } = await setup()
    const resolve = pendingPage()
    api.pin.mockResolvedValueOnce(response({ ...row(3), pinned: 1 }))
    const pinning = sessions.updateSessionPinned(row(3), true)
    await Promise.resolve()
    expect(sessions.sessionPageLoading.value).toBe(true)
    sessions.resetAccountSessions()
    resolve(page(1, rows))
    await pinning
    expect(api.success).not.toHaveBeenCalled()
    expect(sessions.sessionPage.records).toEqual([])
  })

  it('搜索仅限已加载标题，无匹配仍可翻页，新行参与筛选并保留其他已选项', async () => {
    const wrapper = mount(AssistantSessionSidebar, {
      props: {
        sessions: [row(1)], total: 2, hasMore: true, activeSessionId: null, loading: false,
        creating: false, busySessionIds: [], bindingLabel: '', bindingHelperText: '',
        mobileOpen: false, sidebarInert: false, selectionMode: true, selectedIds: [1]
      },
      global: { stubs: { AppIcon: true, AssistantMark: true, ElDropdown: true, ElDropdownMenu: true, ElDropdownItem: true } }
    })
    await wrapper.get('button[aria-label="搜索已加载的对话标题"]').trigger('click')
    await wrapper.get('input').setValue('对话2')
    expect(wrapper.text()).toContain('已加载的对话中没有匹配项')
    const more = wrapper.get('.assistant-session-more')
    expect(more.text()).toContain('加载更多并继续搜索')
    await more.trigger('click')
    expect(wrapper.emitted('load-more')).toHaveLength(1)
    await wrapper.setProps({ loading: true })
    expect(more.attributes('disabled')).toBeDefined()
    await wrapper.setProps({ loading: false, sessions: [row(1), row(2)], hasMore: false })
    expect(wrapper.find('.assistant-session-more').exists()).toBe(false)
    expect(wrapper.get('.assistant-session-card__title').text()).toBe('对话2')
    await wrapper.get('.assistant-batch-select-all').trigger('click')
    expect(wrapper.emitted('update-selection')).toEqual([[[1, 2]]])
    user.token = 'user-b'
    await wrapper.vm.$nextTick()
    expect(wrapper.find('input').exists()).toBe(false)
    expect(wrapper.findAll('.assistant-session-card')).toHaveLength(2)
    wrapper.unmount()
  })
})
