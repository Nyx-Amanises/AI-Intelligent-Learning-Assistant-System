import { describe, expect, it, vi } from 'vitest'
import { reactive } from 'vue'
import { mount } from '@vue/test-utils'
import AssistantCitations from '@/components/assistant/AssistantCitations.vue'
import { useAssistantPageBinding } from '@/composables/useAssistantPageBinding'
import {
  patchActiveReaderMaterialId,
  useReaderAssistantContext
} from '@/composables/useReaderAssistantContext'

const mockRoute = reactive({
  path: '/resources',
  query: {} as Record<string, string>
})

vi.mock('vue-router', () => ({
  RouterLink: { template: '<a><slot /></a>' },
  useRoute: () => mockRoute
}))

describe('阅读器伴读上下文自动绑定', () => {
  it('续聊只回填关联，不绕过公共 PDF 的首次导入校验，翻页后仍能定位引用', async () => {
    const reader = useReaderAssistantContext()
    const jumpToPage = vi.fn()
    const context = { source: 'resource' as const, resourceId: 501, title: '教材', totalPages: 8, jumpToPage, importable: true }
    reader.setContext(context)
    patchActiveReaderMaterialId(501, 82, false)
    reader.setContext({ ...context, currentPage: 2 })
    expect(reader.activeReaderContext.value?.linkedMaterialId).toBe(82)
    expect(useAssistantPageBinding().currentBinding.value.payload).toMatchObject({ contextType: 'RESOURCE' })
    const wrapper = mount(AssistantCitations, {
      props: {
        evidence: { materialId: 82, citations: [
          { index: 1, locationText: '第 5 页', pageNo: 5 },
          { index: 2, locationText: '第 13 段', segmentNo: 13 },
          { index: 3, locationText: '其他书', pageNo: 4, materialId: 222 },
          { index: 4, locationText: '错误页码', pageNo: 9 }
        ] }
      }
    })
    try {
      const summaries = wrapper.findAll('summary')
      expect(summaries[0].text()).toContain('定位原页')
      for (const summary of summaries) await summary.trigger('click')
      expect(jumpToPage).toHaveBeenCalledTimes(1)
      expect(jumpToPage).toHaveBeenCalledWith(5)
      expect(wrapper.text()).toContain('没有有效页码')
      reader.setContext({ ...context, resourceId: 502 })
      patchActiveReaderMaterialId(501, 82)
      expect(reader.activeReaderContext.value?.linkedMaterialId).toBeUndefined()
      await wrapper.vm.$nextTick()
      expect(summaries[0].text()).not.toContain('定位原页')
    } finally {
      wrapper.unmount()
      reader.clearContext()
    }
  })

  it('在找资料打开未导入的站内书籍时自动绑定 RESOURCE 上下文，导入后自动切换为 MATERIAL', () => {
    const reader = useReaderAssistantContext()
    const { currentBinding } = useAssistantPageBinding()

    reader.setContext({
      source: 'resource',
      resourceId: 501,
      title: 'Hello 算法',
      currentPage: 12,
      totalPages: 348,
      importable: true
    })

    expect(currentBinding.value.bindable).toBe(true)
    expect(currentBinding.value.label).toBe('《Hello 算法》')
    expect(currentBinding.value.helperText).toContain('第 12/348 页')
    expect(currentBinding.value.payload).toEqual({
      contextType: 'RESOURCE',
      contextId: 501,
      resourceId: 501
    })

    patchActiveReaderMaterialId(501, 88)
    expect(currentBinding.value.payload).toEqual({
      contextType: 'MATERIAL',
      contextId: 88,
      materialId: 88
    })

    reader.clearContext()
    expect(currentBinding.value.bindable).toBe(false)
    expect(currentBinding.value.label).toBe('通用对话')
  })

  it('在我的资料打开书籍时直接绑定 MATERIAL 上下文', () => {
    const reader = useReaderAssistantContext()
    const { currentBinding } = useAssistantPageBinding()

    reader.setContext({
      source: 'material',
      materialId: 77,
      title: '操作系统进程调度笔记'
    })

    expect(currentBinding.value.bindable).toBe(true)
    expect(currentBinding.value.label).toBe('《操作系统进程调度笔记》')
    expect(currentBinding.value.payload).toEqual({
      contextType: 'MATERIAL',
      contextId: 77,
      materialId: 77
    })

    reader.clearContext()
  })
})
