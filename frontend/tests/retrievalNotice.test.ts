import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import AssistantCitations from '@/components/assistant/AssistantCitations.vue'
import MaterialRetrievalDialog from '@/components/materials/MaterialRetrievalDialog.vue'
import { retrievalNotice } from '@/utils/retrievalNotice'

const preview = vi.hoisted(() => vi.fn())
vi.mock('@/api/modules/ai', () => ({
  previewMaterialRetrievalApi: preview, previewAcrossMaterialsRetrievalApi: vi.fn()
}))

describe('检索提示', () => {
  it.each([
    ['该资料尚未建立向量索引', '资料索引未就绪', false],
    ['资料向量索引未完整建立，请先完成所有分块的向量化', '资料索引未就绪', false],
    ['历史索引未记录向量来源，请重新生成向量索引', '资料索引需更新', false],
    ['查询向量模型与资料索引模型不一致', '资料索引需更新', false],
    ['查询向量与资料索引的模拟/真实模式不一致', '资料索引需更新', false],
    ['向量索引仍包含旧分块', '资料索引需更新', false],
    ['向量索引未返回可用片段', '向量检索未命中', false],
    ['向量检索服务未启用', '向量检索未启用', false],
    ['向量模型调用失败', '向量模型调用失败', true],
    ['向量数据库查询失败', '向量库查询失败', true],
    [null, '原因未确认', false]
  ] as const)('按实际检索记录解释 %s', (degradeReason, title, warning) => {
    expect(retrievalNotice({ degraded: true, materialId: 10, degradeReason }))
      .toMatchObject({ title: '文本检索 · ' + title, warning })
  })

  it('跨资料只提示范围内的索引问题，未知原因不回显原始信息，主动文本检索和章节直读无告警', async () => {
    const wrapper = mount(AssistantCitations, {
      props: { evidence: {
        retrievalMode: 'TEXT', degraded: true, citations: [],
        degradeReason: '目标资料尚未建立向量索引，已改用跨资料 BM25 文本检索'
      } },
      global: { stubs: { RouterLink: true } }
    })
    expect(wrapper.text()).toContain('资料索引未就绪')
    expect(wrapper.text()).toContain('检索范围内的部分资料')
    expect(wrapper.text()).not.toContain('服务')
    await wrapper.setProps({ evidence: {
      degraded: true, degradeReason: '提供方的内部错误信息', citations: []
    } })
    expect(wrapper.text()).toContain('原因未确认')
    expect(wrapper.text()).not.toContain('内部错误信息')
    await wrapper.setProps({ evidence: {
      retrievalMode: 'TEXT', degraded: false, citations: [{ index: 1, locationText: '第 1 章' }]
    } })
    expect(wrapper.find('.assistant-citations__badge').exists()).toBe(false)
    expect(wrapper.find('.assistant-citations__notice').exists()).toBe(false)
    wrapper.unmount()
  })

  it('预览采用相同的提示，换资料后旧请求的错误提示不会覆盖新结果', async () => {
    const material = {
      id: 2, title: '资料 A', materialType: 'PDF', parseStatus: 'SUCCESS',
      summaryStatus: 'PENDING', difficultyLevel: 1
    }
    const wrapper = mount(MaterialRetrievalDialog, {
      props: { modelValue: true, material },
      global: { stubs: {
        ElDialog: { template: '<section><slot /></section>' },
        ElAlert: { props: ['title', 'description'], template: '<aside>{{ title }} {{ description }}</aside>' },
        ElFormItem: { template: '<div><slot /></div>' },
        ElButton: { template: '<button><slot /></button>' },
        ElInput: { template: '<input @input="$emit(\'update:modelValue\', $event.target.value)" />' },
        ElSelect: true, ElOption: true, ElInputNumber: true
      } }
    })
    let rejectOld!: (reason: Error) => void
    preview.mockImplementationOnce(() => new Promise((_, reject) => { rejectOld = reject }))
    await wrapper.get('input').setValue('问题 A')
    await wrapper.get('button').trigger('click')
    await wrapper.setProps({ material: { ...material, id: 3, title: '资料 B' } })
    preview.mockResolvedValueOnce({ data: { data: {
      materialId: 3, degraded: true, degradeReason: '资料向量索引未完整建立',
      retrievalMode: 'TEXT', segments: [{ segmentId: 4 }], hitCount: 1
    } } })
    await wrapper.get('input').setValue('问题 B')
    await wrapper.get('button').trigger('click')
    await flushPromises()
    rejectOld(new Error('旧请求失败'))
    await flushPromises()
    expect(wrapper.get('aside').text()).toContain('资料索引未就绪')
    expect(wrapper.text()).not.toContain('旧请求失败')
    wrapper.unmount()
  })
})
