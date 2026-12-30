import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import PageBackButton from '@/components/layout/PageBackButton.vue'
import WorkspaceSidebar from '@/components/layout/WorkspaceSidebar.vue'
import { useLoginPrompt } from '@/composables/useLoginPrompt'
import { useUserStore } from '@/stores/user'
import { useAssistantReturn } from '@/composables/useAssistantReturn'

const createTestRouter = () => createRouter({
  history: createMemoryHistory(),
  routes: ['/resources', '/notes', '/quiz', '/summary', '/admin/system', '/ai-config', '/rag-eval', '/profile',
    '/materials', '/ai-tasks', '/practice', '/analytics', '/wrong-questions', '/mastery']
    .map(path => ({ path, component: { template: '<div />' } }))
})

describe('页面来源和浏览器历史', () => {
  it.each(['quiz', 'summary'])('没有上一条历史时，%s 按来源恢复阅读页，提取范围不影响阅读位置', async path => {
    const router = createTestRouter()
    await router.push('/' + path + '?from=reader&readerId=1048&readerPage=17&startPage=3&endPage=45')
    const wrapper = mount(PageBackButton, { global: { plugins: [router] } })
    await wrapper.get('[aria-label="返回阅读器"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/resources?resourceId=1048&page=17')
    wrapper.unmount()
  })

  it.each([
    ['/resources?resourceId=1048&page=17', '/quiz?from=reader&readerId=1048&readerPage=17', '返回阅读器'],
    ['/admin/system?tab=audit', '/rag-eval?from=system', '返回系统管理'],
    ['/admin/system?tab=users', '/ai-config?tab=logs', '返回系统管理'],
    ['/resources?assistant=workspace', '/notes?noteId=6&from=assistant', '返回 AI 助教']
  ])('返回历史中的 %s 不重复压入页面', async (from, target, label) => {
    const router = createTestRouter()
    await router.push(from)
    await router.push(target)
    // MemoryHistory 本身不记录 webHistory 的 back 字段。
    Object.assign(router.options.history.state, { back: from })
    const back = vi.spyOn(router, 'back')
    const wrapper = mount(PageBackButton, { global: { plugins: [router] } })
    await wrapper.get('[aria-label="' + label + '"]').trigger('click')
    await flushPromises()
    expect(back).toHaveBeenCalledOnce()
    expect(router.currentRoute.value.fullPath).toBe(from)
    wrapper.unmount()
  })

  it('分享链接不采信无效阅读器标识，AI 深链仍能发起恢复请求', async () => {
    const router = createTestRouter()
    await router.push('/quiz?from=reader&readerId=1e3')
    const wrapper = mount(PageBackButton, { global: { plugins: [router] } })
    expect(wrapper.get('a').attributes('href')).toBe('/materials')
    await router.push('/notes?noteId=6&from=assistant')
    await wrapper.get('[aria-label="返回 AI 助教"]').trigger('click')
    await flushPromises()
    expect(useAssistantReturn().restoreRequest.value?.fullscreen).toBe(true)
    expect(router.currentRoute.value.fullPath).toBe('/notes?noteId=6')
    useAssistantReturn().clearRestoreRequest()
    wrapper.unmount()
  })
})

describe('个人设置菜单', () => {
  it('游客登录框交还焦点时不展开，登录状态允许正常展开、Esc 和点按外部关闭', async () => {
    const router = createTestRouter()
    await router.push('/resources')
    const pinia = createPinia()
    const store = useUserStore(pinia)
    store.token = ''
    const wrapper = mount(WorkspaceSidebar, { global: { plugins: [router, pinia] } })
    const button = wrapper.findAll('button').find(item => item.text().includes('个人设置'))!
    const prompt = useLoginPrompt()
    router.beforeEach(() => {
      prompt.openLoginPrompt()
      return false
    })
    await button.trigger('mouseenter')
    await button.trigger('click')
    await flushPromises()
    expect(prompt.state.visible).toBe(true)
    prompt.closeLoginPrompt()
    await button.trigger('focus')
    expect(wrapper.find('[role="menu"]').exists()).toBe(false)
    store.token = 'test'
    await flushPromises()
    for (const event of [new KeyboardEvent('keydown', { key: 'Escape' }), new Event('pointerdown')]) {
      await button.trigger('mouseenter')
      expect(wrapper.find('[role="menu"]').exists()).toBe(true)
      document.dispatchEvent(event)
      await flushPromises()
      expect(wrapper.find('[role="menu"]').exists()).toBe(false)
    }
    wrapper.unmount()
  })
})
