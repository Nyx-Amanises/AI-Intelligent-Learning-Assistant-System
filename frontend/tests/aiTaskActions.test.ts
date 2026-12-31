import { flushPromises, shallowMount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { createMemoryHistory, createRouter } from 'vue-router'
import { describe, expect, it, vi } from 'vitest'
import { useUserStore } from '@/stores/user'
import AiTaskCenterView from '@/views/AiTaskCenterView.vue'
import TopbarTaskCapsule from '@/components/layout/TopbarTaskCapsule.vue'
import { canCancelAiTask, canDeleteAiTask, canRecoverAiTask, formatAiTaskModel, resolveAiTaskRoute } from '@/utils/aiTask'

const api = vi.hoisted(() => ({
  page: vi.fn(), detail: vi.fn(), error: vi.fn(), warning: vi.fn(), notify: vi.fn()
}))
vi.mock('@/api/modules/ai', () => ({ getAiTaskPageApi: api.page, getAiTaskDetailApi: api.detail }))
vi.mock('element-plus', () => ({
  ElMessage: { warning: api.warning, error: api.error },
  ElNotification: api.notify
}))

const review = { id: 25, taskType: 'PRACTICE_REVIEW', bizType: 'PRACTICE_SESSION', bizId: 5, status: 'SUCCESS' }
const unavailable = { ...review, bizUnavailableReason: '练习已删除或不可用', modelNote: '规则评分' }
const response = (data: unknown) => ({ data: { data: structuredClone(data) } })
const setup = async () => {
  const pinia = createPinia()
  useUserStore(pinia).setLogin('mock', { id: 7 })
  const router = createRouter({
    history: createMemoryHistory(),
    routes: ['/ai-tasks', '/practice'].map(path => ({ path, component: { template: '<div />' } }))
  })
  await router.push('/ai-tasks')
  const stubs = {
    ElButton: { template: '<button><slot /></button>' }, ElPopover: { template: '<div><slot /></div>' },
    ElDrawer: { template: '<aside><slot /></aside>' }, ElSelect: true, ElOption: true,
    ElPagination: true, ElAlert: true
  }
  api.page.mockResolvedValue(response({ records: [review], total: 1 }))
  return { router, global: { plugins: [pinia, router], stubs } }
}

describe('任务中心操作权限', () => {
  it.each(['PENDING', 'RUNNING'])('独立 OCR 队列处于 %s 时不能取消或删除追踪记录', (status) => {
    const task = { taskType: 'PDF_OCR', status }
    expect(canCancelAiTask(task)).toBe(false)
    expect(canDeleteAiTask(task)).toBe(false)
  })

  it.each(['PRACTICE_REVIEW', 'EMBEDDING'])('%s 仅在排队时可以取消', (taskType) => {
    const pending = { taskType, status: 'PENDING' }
    const running = { taskType, status: 'RUNNING' }
    expect(canCancelAiTask(pending)).toBe(true)
    expect(canDeleteAiTask(pending)).toBe(true)
    expect(canCancelAiTask(running)).toBe(false)
    expect(canDeleteAiTask(running)).toBe(false)
  })

  it.each(['QUESTION_GENERATE', 'SUMMARY'])('%s 生成中可以取消或删除', (taskType) => {
    const task = { taskType, status: 'RUNNING' }
    expect(canCancelAiTask(task)).toBe(true)
    expect(canDeleteAiTask(task)).toBe(true)
  })

  it.each(['SUCCESS', 'FAILED', 'CANCELLED'])('任务结束后允许删除 %s 记录', (status) => {
    const task = { taskType: 'PDF_OCR', status }
    expect(canCancelAiTask(task)).toBe(false)
    expect(canDeleteAiTask(task)).toBe(true)
  })

  it.each(['PENDING', 'FAILED'] as const)('失效的 %s 任务不再提供业务入口、重新派发或重试', status => {
    expect(canRecoverAiTask({ ...review, status }, status)).toBe(true)
    const item = { ...unavailable, status }
    expect(canRecoverAiTask(item, status)).toBe(false)
    expect(resolveAiTaskRoute(item)).toBeNull()
    expect(canDeleteAiTask(item)).toBe(true)
  })

  it('OCR 按来源分别跳转资料和公共书库，缺少关联 ID 不跳转', () => {
    const task = { taskType: 'PDF_OCR', status: 'SUCCESS', bizId: 8 }
    expect(resolveAiTaskRoute({ ...task, bizType: 'RESOURCE' })).toEqual({
      path: '/resources', query: { resourceId: '8', info: '1' }
    })
    expect(resolveAiTaskRoute({ ...task, bizType: 'MATERIAL' })).toEqual({
      path: '/materials', query: { view: 'library', materialId: '8' }
    })
    expect(resolveAiTaskRoute({ ...review, bizId: undefined })).toBeNull()
  })

  it('按执行说明、真实模型、状态提示的顺序显示，未知模型不推测', () => {
    expect(formatAiTaskModel({ ...unavailable, modelName: 'unused' })).toBe('规则评分')
    expect(formatAiTaskModel({ ...review, modelName: 'name' })).toBe('name')
    expect(formatAiTaskModel(review)).toBe('未记录')
    expect(formatAiTaskModel({ status: 'PENDING' })).toBe('待确定')
  })
})

describe('任务结果跳转', () => {
  it('旧任务点击前仅复核一次，内容已删除时同步更新当前列表与抽屉', async () => {
    const { global, router } = await setup()
    api.detail.mockResolvedValueOnce(response(review)).mockResolvedValueOnce(response(unavailable))
    const view = shallowMount(AiTaskCenterView, { global })
    await flushPromises()
    expect(api.detail).not.toHaveBeenCalled()
    await view.get('.workspace-action-row button').trigger('click')
    await flushPromises()
    const open = view.get('.task-detail-actions button')
    await Promise.all([open.trigger('click'), open.trigger('click')])
    await flushPromises()
    expect(api.detail).toHaveBeenCalledTimes(2)
    for (const section of ['.workspace-table__row', 'aside']) {
      const text = view.get(section).text()
      expect(text).toContain('规则评分')
      expect(text).toContain('练习已删除或不可用')
      expect(text).not.toContain('打开对应页面')
      expect(text).toContain('删除记录')
    }
    expect(router.currentRoute.value.path).toBe('/ai-tasks')
    view.unmount()
  })

  it('切到另一条任务详情后，之前的点击即使后返回也不会触发跳转', async () => {
    const { global, router } = await setup()
    const another = { ...unavailable, id: 33, bizTitle: '另一份练习' }
    api.page.mockResolvedValueOnce(response({ records: [review, another], total: 2 }))
    let finish!: (data: unknown) => void
    api.detail.mockReturnValueOnce(new Promise(resolve => { finish = resolve })).mockResolvedValueOnce(response(another))
    const view = shallowMount(AiTaskCenterView, { global })
    await flushPromises()
    const rows = view.findAll('.workspace-action-row')
    await rows[0].findAll('button')[1].trigger('click')
    await rows[1].get('button').trigger('click')
    await flushPromises()
    finish(response(review))
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/ai-tasks')
    expect(view.get('aside').text()).toContain('另一份练习')
    view.unmount()
  })

  it('任务记录也已删除时提示并刷新，正常任务跳转至准确的练习', async () => {
    const { global, router } = await setup()
    api.detail.mockRejectedValueOnce(new Error('任务不存在')).mockResolvedValueOnce(response(review))
    const view = shallowMount(AiTaskCenterView, { global })
    await flushPromises()
    await view.findAll('.workspace-action-row button')[1].trigger('click')
    await flushPromises()
    expect(api.error).toHaveBeenCalledWith('任务不存在')
    expect(api.page).toHaveBeenCalledTimes(2)
    expect(router.currentRoute.value.path).toBe('/ai-tasks')
    await view.findAll('.workspace-action-row button')[1].trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/practice?sessionId=5')
    view.unmount()
  })

  it('顶栏新完成通知复核失败后更新提醒，点击失效提醒仅打开任务详情', async () => {
    const { global, router } = await setup()
    api.page.mockResolvedValueOnce(response({ records: [{ ...review, status: 'RUNNING' }] }))
    api.detail.mockResolvedValueOnce(response(unavailable))
    api.notify.mockReturnValueOnce({ close: vi.fn() })
    const view = shallowMount(TopbarTaskCapsule, { global })
    await flushPromises()
    window.dispatchEvent(new Event('xingyue:task-submitted'))
    await flushPromises()
    expect(api.notify).toHaveBeenCalledOnce()
    api.notify.mock.calls[0][0].message.children[1].props.onClick()
    await flushPromises()
    expect(api.warning).toHaveBeenCalledWith('练习已删除或不可用')
    expect(view.get('.task-popover__row').text()).toContain('任务详情')
    await view.get('.task-popover__row').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/ai-tasks?taskId=25')
    expect(api.detail).toHaveBeenCalledOnce()
    view.unmount()
  })
})
