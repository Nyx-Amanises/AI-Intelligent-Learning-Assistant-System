import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import AssistantDeleteDialog from '@/components/assistant/AssistantDeleteDialog.vue'
import { useAssistantSessions } from '@/composables/useAssistantSessions'

const mockDeleteAssistantSessionApi = vi.fn()
const mockGetAssistantSessionPageApi = vi.fn()
const mockGetAssistantSessionDetailApi = vi.fn()

vi.mock('@/api/modules/assistant', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/modules/assistant')>()
  return {
    ...actual,
    deleteAssistantSessionApi: (...args: unknown[]) => mockDeleteAssistantSessionApi(...args),
    getAssistantSessionPageApi: (...args: unknown[]) => mockGetAssistantSessionPageApi(...args),
    getAssistantSessionDetailApi: (...args: unknown[]) => mockGetAssistantSessionDetailApi(...args)
  }
})

vi.mock('element-plus', () => ({
  ElMessage: {
    error: vi.fn(),
    success: vi.fn(),
    warning: vi.fn(),
    info: vi.fn()
  },
  ElMessageBox: {
    prompt: vi.fn(),
    confirm: vi.fn()
  }
}))

describe('助手对话删除确认与批量删除', () => {
  beforeEach(() => {
    mockDeleteAssistantSessionApi.mockReset()
    mockGetAssistantSessionPageApi.mockReset()
    mockGetAssistantSessionDetailApi.mockReset()
  })

  it('单条与批量删除弹窗渲染准确文案并触发确认/取消', async () => {
    const wrapper = mount(AssistantDeleteDialog, {
      props: { open: true, count: 1 },
      global: { stubs: { Teleport: true } }
    })

    expect(wrapper.find('#assistant-delete-title').text()).toBe('删除后，该对话将不可恢复')
    expect(wrapper.find('#assistant-delete-desc').text()).toBe('确定继续吗？')
    expect(wrapper.find('.assistant-delete-btn--confirm').text()).toBe('删除该对话')

    await wrapper.find('.assistant-delete-btn--cancel').trigger('click')
    expect(wrapper.emitted('cancel')).toHaveLength(1)

    await wrapper.setProps({ count: 3 })
    expect(wrapper.find('#assistant-delete-title').text()).toBe('删除后，这 3 条对话将不可恢复')
    expect(wrapper.find('.assistant-delete-btn--confirm').text()).toBe('删除 3 条对话')

    await wrapper.find('.assistant-delete-btn--confirm').trigger('click')
    expect(wrapper.emitted('confirm')).toHaveLength(1)
    wrapper.unmount()
  })

  it('支持多选批量删除并在删掉当前会话时清空流式状态', async () => {
    mockGetAssistantSessionPageApi.mockResolvedValue({
      data: {
        data: {
          current: 1,
          size: 100,
          total: 3,
          pages: 1,
          records: [
            { id: 1, title: '会话一' },
            { id: 2, title: '会话二' },
            { id: 3, title: '会话三' }
          ]
        }
      }
    })
    mockDeleteAssistantSessionApi.mockResolvedValue({ data: { code: 200 } })

    const onActiveDeleted = vi.fn()
    const sessions = useAssistantSessions({
      resolveBoundPayload: () => null,
      beforeSwitch: vi.fn(),
      isStreamingSession: () => false,
      onDetailLoaded: vi.fn(),
      afterSelect: vi.fn(),
      onActiveDeleted
    })

    await sessions.loadSessionPage(false)
    sessions.activeSessionId.value = 1
    sessions.setSelectionMode(true)
    sessions.updateSelection([1, 2])

    sessions.requestDeletion(sessions.selectedSessionIds.value)
    expect(sessions.deleteConfirmationOpen.value).toBe(true)
    expect(sessions.pendingDeleteIds.value).toEqual([1, 2])

    mockGetAssistantSessionPageApi.mockResolvedValue({
      data: {
        data: {
          current: 1,
          size: 100,
          total: 1,
          pages: 1,
          records: [{ id: 3, title: '会话三' }]
        }
      }
    })

    await sessions.confirmDeletion()
    await flushPromises()

    expect(mockDeleteAssistantSessionApi).toHaveBeenCalledTimes(2)
    expect(mockDeleteAssistantSessionApi).toHaveBeenCalledWith(1)
    expect(mockDeleteAssistantSessionApi).toHaveBeenCalledWith(2)
    expect(onActiveDeleted).toHaveBeenCalledTimes(1)
    expect(sessions.deleteConfirmationOpen.value).toBe(false)
    expect(sessions.selectionMode.value).toBe(false)
    expect(sessions.sessionPage.records.map((r) => r.id)).toEqual([3])
  })
})
