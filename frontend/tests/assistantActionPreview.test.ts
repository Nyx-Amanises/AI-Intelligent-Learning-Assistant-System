import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import AssistantActionCard from '@/components/assistant/AssistantActionCard.vue'
import type { AssistantPlannedTask } from '@/api/modules/assistant'

const card = (task: AssistantPlannedTask) =>
  mount(AssistantActionCard, {
    props: {
      action: { actionId: 'saved', sessionId: 7, revision: 1, status: 'PENDING', tasks: [task], taskIds: [] },
      busy: null,
      sending: false,
      loading: false,
      error: ''
    },
    global: { stubs: { RouterLink: true } }
  })

describe('助手操作确认', () => {
  it.each([
    [{ taskType: 'SAVE_NOTE', noteTitle: '复习', noteContent: '<b>复习内容</b>' }, '<b>复习内容</b>'],
    [{ taskType: 'CHECKIN', moodTag: '刷题', studyNote: '做了三题' }, '做了三题'],
    [{ taskType: 'IMPORT', resourceId: 45, resourceTitle: '算法' }, '算法 · #45'],
    [{ taskType: 'BOOKMARK', resourceId: 45, resourceTitle: '算法' }, '导入个人资料库'],
    [{ taskType: 'UNBOOKMARK', resourceId: 46, resourceTitle: '高数' }, '取消收藏']
  ] as [AssistantPlannedTask, string][])('展示待确认的具体操作 %o', async (task, expected) => {
    const wrapper = card(task)
    expect(wrapper.text()).toContain(expected)
    expect(wrapper.find('b').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('使用模型')
    expect(wrapper.emitted('decide')).toBeUndefined()
    await wrapper.get('.assistant-action-card__confirm').trigger('click')
    expect(wrapper.emitted('decide')).toEqual([['CONFIRM']])
    await wrapper.setProps({ sending: true })
    expect(wrapper.get('.assistant-action-card__confirm').attributes('disabled')).toBeDefined()
    wrapper.unmount()
  })

  it('取消只提交取消决定，等待期间禁用两个按钮，取消后不显示生成任务提示', async () => {
    const wrapper = card({ taskType: 'CHECKIN', moodTag: '复习' })
    expect(wrapper.text()).toContain('更新今天的记录')
    const buttons = wrapper.findAll('.assistant-action-card__actions button')
    await buttons[1]!.trigger('click')
    expect(wrapper.emitted('decide')).toEqual([['CANCEL']])
    await wrapper.setProps({ busy: 'CANCEL' })
    expect(buttons.every((button) => button.attributes('disabled') !== undefined)).toBe(true)
    await wrapper.setProps({ busy: null, action: { ...wrapper.props('action'), status: 'CANCELLED' } })
    expect(wrapper.text()).toContain('未执行任何操作')
    expect(wrapper.text()).not.toContain('生成')
    expect(wrapper.find('button').exists()).toBe(false)
    wrapper.unmount()
  })

  it('笔记确认成功后显示保存结果并关闭确认入口', async () => {
    const wrapper = card({ taskType: 'SAVE_NOTE', noteTitle: '复习', noteContent: '二分查找' })
    await wrapper.setProps({ action: { ...wrapper.props('action'), status: 'CONFIRMED', message: '已保存笔记 #12' } })
    expect(wrapper.text()).toContain('已保存笔记 #12')
    expect(wrapper.text()).not.toContain('任务已创建')
    expect(wrapper.find('button').exists()).toBe(false)
    wrapper.unmount()
  })

  it('保留生成任务的配置预览', () => {
    const wrapper = card({ taskType: 'QUESTION_GENERATE', questionCount: 30, multipleCount: 30 })
    expect(wrapper.text()).toContain('30 题')
    expect(wrapper.text()).toContain('确认并创建任务')
    wrapper.unmount()
  })
})
