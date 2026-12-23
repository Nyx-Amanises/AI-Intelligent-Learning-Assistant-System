import { describe, expect, it, vi } from 'vitest'
import { reactive } from 'vue'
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
  useRoute: () => mockRoute
}))

describe('阅读器伴读上下文自动绑定', () => {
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
