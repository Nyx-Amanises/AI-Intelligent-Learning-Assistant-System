import { flushPromises, shallowMount } from '@vue/test-utils'
import { defineComponent } from 'vue'
import { createPinia } from 'pinia'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { useUserStore } from '@/stores/user'
import ResourceDiscoveryView from '@/views/ResourceDiscoveryView.vue'
import MaterialView from '@/views/MaterialView.vue'
import AppLayout from '@/views/layout/AppLayout.vue'
import ResourceCard from '@/components/resources/ResourceCard.vue'
import ResourceSourceDrawer from '@/components/resources/ResourceSourceDrawer.vue'
import MaterialDetailDrawer from '@/components/materials/MaterialDetailDrawer.vue'
import WorkspaceSidebar from '@/components/layout/WorkspaceSidebar.vue'
import { useAssistantReturn } from '@/composables/useAssistantReturn'

const book = {
  id: 104, title: 'Hello 算法', resourceType: 'INTERNAL', resourceKind: 'TEXTBOOK',
  documentUrl: '/open-books/hello-algo-zh-complete/book.pdf', status: 'PUBLISHED'
}
const response = (data: unknown) => ({ data: { data } })
const api = vi.hoisted(() => ({ metadata: vi.fn(), resources: vi.fn(), material: vi.fn(), restore: vi.fn() }))
vi.mock('@/api/http', () => ({ default: {} }))
vi.mock('@/api/modules/auth', () => ({ getProfileApi: async () => response({ id: 77 }) }))
vi.mock('@/api/modules/resource', () => ({
  getResourcePageApi: api.resources,
  getResourceMetadataApi: api.metadata
}))
vi.mock('@/api/modules/material', () => ({
  getMaterialPageApi: async () => response({ records: [book], total: 1 }),
  getMaterialReaderApi: api.material
}))

const drawer = defineComponent({
  name: 'AssistantDrawer',
  props: { modelValue: Boolean },
  emits: ['update:modelValue'],
  methods: {
    openWithMode() { this.$emit('update:modelValue', true) },
    restoreConversation: api.restore
  },
  template: '<div />'
})
const stubs = {
  AssistantDrawer: drawer, ElPopover: true,
  ElInput: true, ElSelect: true, ElOption: true, ElButton: true, ElPagination: true, ElTooltip: true,
  ElDropdown: true, ElDropdownMenu: true, ElDropdownItem: true, ElForm: true, ElFormItem: true
}
const setup = async (path: string) => {
  const pinia = createPinia()
  useUserStore(pinia).setLogin('login', { id: 77 })
  const router = createRouter({
    history: createMemoryHistory(),
    routes: ['/quiz', '/resources', '/materials', '/notes'].map(path => ({ path, component: { template: '<div />' } }))
  })
  await router.push('/quiz')
  await router.push(path)
  return { router, global: { plugins: [pinia, router], stubs } }
}
const travel = async (router: Router, delta: number) => {
  router.go(delta)
  await flushPromises()
}
beforeEach(() => {
  vi.clearAllMocks()
  api.resources.mockResolvedValue(response({ records: [book], total: 120 }))
  api.metadata.mockResolvedValue(response(book))
  api.material.mockResolvedValue(response(book))
})

describe('阅读器和工作台的浏览器历史', () => {
  it('从列表第 3 页打开书，翻页只替换当前记录，后退逐层关闭详情和阅读器，前进回到第 17 页', async () => {
    const path = '/resources?keyword=abc&page=3'
    const { router, global } = await setup(path)
    const view = shallowMount(ResourceDiscoveryView, { global })
    await flushPromises()
    const source = view.getComponent(ResourceSourceDrawer)
    view.getComponent(ResourceCard).vm.$emit('open', book)
    await flushPromises()
    expect(router.currentRoute.value.query).toMatchObject({ resourceId: '104', listPage: '3' })
    expect(source.props('startPage')).toBeUndefined()
    for (const page of [16, 17]) {
      source.vm.$emit('update:startPage', page)
      await flushPromises()
    }
    expect(router.currentRoute.value.query.page).toBe('17')
    source.vm.$emit('update:readerInfo', true)
    await flushPromises()
    expect(source.props('readerInfo')).toBe(true)
    await travel(router, -1)
    expect(source.props('readerInfo')).toBe(false)
    expect(source.props('modelValue')).toBe(true)
    expect(source.props('startPage')).toBe(17)
    expect(api.metadata).toHaveBeenCalledTimes(1)
    await travel(router, -1)
    expect(source.props('modelValue')).toBe(false)
    expect(router.currentRoute.value.fullPath).toBe(path)
    expect(api.resources).toHaveBeenCalledTimes(1)
    await travel(router, 1)
    expect(source.props('startPage')).toBe(17)
    expect(source.props('modelValue')).toBe(true)
    source.vm.$emit('update:modelValue', false)
    await flushPromises()
    source.vm.$emit('closed')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe(path)
    await travel(router, -1)
    expect(router.currentRoute.value.path).toBe('/quiz')
    view.unmount()
  })

  it('分享链接的关闭按钮回到资料列表，来源与筛选不丢失', async () => {
    const { router, global } = await setup('/resources?keyword=abc&from=mastery&resourceId=104&page=17')
    const view = shallowMount(ResourceDiscoveryView, { global })
    await flushPromises()
    const source = view.getComponent(ResourceSourceDrawer)
    source.vm.$emit('update:readerInfo', true)
    await flushPromises()
    source.vm.$emit('update:readerInfo', false)
    await flushPromises()
    expect(source.props('startPage')).toBe(17)
    source.vm.$emit('update:modelValue', false)
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/resources?keyword=abc&from=mastery')
    view.unmount()
  })

  it('资料列表分页失效时只重置列表，不覆盖分享链接的第 17 页', async () => {
    const { router, global } = await setup('/resources?resourceId=104&page=17&listPage=500')
    const view = shallowMount(ResourceDiscoveryView, { global })
    await flushPromises()
    const source = view.getComponent(ResourceSourceDrawer)
    expect(router.currentRoute.value.query.listPage).not.toBe('500')
    expect(router.currentRoute.value.query.page).toBe('17')
    expect(source.props('startPage')).toBe(17)
    expect(api.resources).toHaveBeenCalledTimes(2)
    expect(api.metadata).toHaveBeenCalledTimes(1)
    view.unmount()
  })

  it('个人资料 PDF 加载中后退不会被迟到的响应重新打开，前进仍可阅读', async () => {
    const { router, global } = await setup('/materials?view=library')
    let finish!: (value: unknown) => void
    api.material.mockReturnValueOnce(new Promise(resolve => { finish = resolve }))
    const view = shallowMount(MaterialView, { global })
    await flushPromises()
    await view.get('button[title="Hello 算法"]').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.query.materialId).toBe('104')
    const source = view.getComponent(MaterialDetailDrawer)
    await travel(router, -1)
    finish(response(book))
    await flushPromises()
    expect(source.props('modelValue')).toBe(false)
    await travel(router, 1)
    expect(source.props('modelValue')).toBe(true)
    source.vm.$emit('page-change', 17)
    await flushPromises()
    expect(router.currentRoute.value.query.page).toBe('17')
    source.vm.$emit('close-request')
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/materials?view=library')
    view.unmount()
  })

  it('工作台后退和前进保持原页面，卡片导航不多退一步，手动关闭只消费一次历史', async () => {
    const { router, global } = await setup('/resources?keyword=abc')
    const layout = shallowMount(AppLayout, { global })
    const sidebar = layout.getComponent(WorkspaceSidebar)
    const assistant = layout.getComponent(drawer)
    sidebar.vm.$emit('open-assistant')
    await flushPromises()
    expect(router.currentRoute.value.query.assistant).toBe('workspace')
    expect(assistant.props('modelValue')).toBe(true)
    await travel(router, -1)
    expect(router.currentRoute.value.fullPath).toBe('/resources?keyword=abc')
    expect(assistant.props('modelValue')).toBe(false)
    await travel(router, 1)
    expect(assistant.props('modelValue')).toBe(true)
    await router.push('/notes?noteId=6&from=assistant')
    expect(assistant.props('modelValue')).toBe(false)
    await travel(router, -1)
    expect(assistant.props('modelValue')).toBe(true)
    assistant.vm.$emit('update:modelValue', false)
    await flushPromises()
    expect(router.currentRoute.value.fullPath).toBe('/resources?keyword=abc')
    expect(assistant.props('modelValue')).toBe(false)
    await travel(router, -1)
    expect(router.currentRoute.value.path).toBe('/quiz')
    layout.unmount()
  })

  it('外部请求恢复原会话时写入工作台历史，带回会话和滚动锚点', async () => {
    const { router, global } = await setup('/notes')
    const layout = shallowMount(AppLayout, { global })
    const { rememberAssistantReturn, requestReturnToAssistant } = useAssistantReturn()
    rememberAssistantReturn(75, true, { sessionId: 75, messageId: 88, scrollTop: 120 })
    requestReturnToAssistant()
    await flushPromises()
    expect(router.currentRoute.value.query.assistant).toBe('workspace')
    expect(api.restore).toHaveBeenCalledWith(75, true, expect.objectContaining({ messageId: 88, scrollTop: 120 }))
    await travel(router, -1)
    expect(router.currentRoute.value.fullPath).toBe('/notes')
    layout.unmount()
  })
})
