import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { ElMessage } from 'element-plus'
import AiProfilesPanel from '@/components/ai/AiProfilesPanel.vue'
import AiUsageDashboard from '@/components/ai/AiUsageDashboard.vue'

const mocks = vi.hoisted(() => ({
  getGlobalConfig: vi.fn(),
  testProfile: vi.fn(),
  listProfiles: vi.fn(),
  getOverview: vi.fn()
}))

vi.mock('@/api/modules/ai', () => ({
  getGlobalAiConfigApi: mocks.getGlobalConfig,
  updateGlobalAiConfigApi: vi.fn(),
  listAiProfilesApi: mocks.listProfiles,
  createAiProfileApi: vi.fn(),
  updateAiProfileApi: vi.fn(),
  toggleAiProfileApi: vi.fn(),
  activateAiProfileApi: vi.fn(),
  deleteAiProfileApi: vi.fn(),
  testAiProfileApi: mocks.testProfile,
  getAiUsageOverviewApi: mocks.getOverview
}))

vi.mock('element-plus', () => ({
  ElMessage: { success: vi.fn(), error: vi.fn(), warning: vi.fn() }
}))

describe('AI 配置中心：多密钥档案首尾脱敏与用量分析看板', () => {
  it('模型档案卡片展示首尾脱敏 API Key（不展示全星号），并区分对话与向量模型', async () => {
    mocks.getGlobalConfig.mockResolvedValue({
      data: { data: { enabled: true, mockMode: false, autoSummary: true, autoEmbedding: true } }
    })
    mocks.listProfiles.mockResolvedValue({
      data: {
        data: [
          {
            id: 1,
            name: 'DeepSeek 主力',
            profileType: 'CHAT',
            providerType: 'DEEPSEEK',
            baseUrl: 'https://api.deepseek.com/v1',
            apiPath: '/v1/chat/completions',
            modelName: 'deepseek-chat',
            apiKeyPreview: 'sk-12ab••••••89cd',
            enabled: true,
            active: true,
            inputPricePerMillion: 0.27,
            outputPricePerMillion: 1.1
          },
          {
            id: 2,
            name: 'OpenAI 向量',
            profileType: 'EMBEDDING',
            providerType: 'OPENAI_COMPATIBLE',
            baseUrl: 'https://api.openai.com',
            apiPath: '/v1/embeddings',
            modelName: 'text-embedding-3-small',
            apiKeyPreview: 'sk-99xy••••••33zz',
            enabled: true,
            active: false,
            inputPricePerMillion: 0.02,
            outputPricePerMillion: 0
          }
        ]
      }
    })

    const wrapper = mount(AiProfilesPanel, {
      global: {
        stubs: {
          ElSwitch: true,
          ElButton: { template: '<button type="button"><slot /></button>' },
          ElDialog: true,
          ElForm: true,
          ElFormItem: true,
          ElInput: true,
          ElSelect: true,
          ElOption: true,
          ElInputNumber: true,
          ElCheckbox: true
        }
      }
    })
    await flushPromises()

    const previews = wrapper.findAll('.key-preview').map((el) => el.text())
    expect(previews).toEqual(['sk-12ab••••••89cd', 'sk-99xy••••••33zz'])
    expect(wrapper.text()).toContain('当前生效')
    expect(wrapper.text()).toContain('DeepSeek 主力')
    expect(wrapper.text()).toContain('OpenAI 向量')
    const endpoint = wrapper.get('.is-url')
    expect(endpoint.text()).toBe('https://api.deepseek.com/v1/chat/completions')
    expect(endpoint.attributes('title')).toBe(endpoint.text())
    const testButton = wrapper.findAll('button').find(button => button.text() === '测试连通')!
    mocks.testProfile.mockResolvedValueOnce({ data: { data: { latencyMs: 2850, replyPreview: 'OK' } } })
    await testButton.trigger('click')
    await flushPromises()
    expect(ElMessage.success).toHaveBeenCalledWith(expect.stringContaining('连接成功'))
    expect(wrapper.get('.profile-item__test').text()).toContain('2850ms')
    mocks.testProfile.mockRejectedValueOnce(new Error('服务不可用'))
    await testButton.trigger('click')
    await flushPromises()
    expect(ElMessage.error).toHaveBeenCalledWith(expect.stringContaining('连接失败'))
    expect(wrapper.get('.profile-item__test').text()).toContain('服务不可用')
    wrapper.unmount()
  })

  it('用量看板展示核心 KPI 并支持柱状图/面积图与模型/场景分布切换', async () => {
    mocks.getOverview.mockResolvedValue({
      data: {
        data: {
          totalCalls: 70,
          successCalls: 68,
          failedCalls: 2,
          successRate: 97.1,
          totalTokens: 2684000,
          inputTokens: 1800000,
          outputTokens: 884000,
          cachedTokens: 420000,
          estimatedCost: 9.26,
          avgLatencyMs: 840,
          avgRpm: 0.05,
          avgTpm: 1863.8,
          granularity: 'HOUR',
          buckets: [
            {
              bucketKey: '2026-12-14 08',
              label: '12-14 08:00',
              calls: 15,
              successCalls: 15,
              failedCalls: 0,
              totalTokens: 600000,
              inputTokens: 400000,
              outputTokens: 200000,
              estimatedCost: 2.6,
              avgLatencyMs: 790
            },
            {
              bucketKey: '2026-12-14 14',
              label: '12-14 14:00',
              calls: 25,
              successCalls: 24,
              failedCalls: 1,
              totalTokens: 1100000,
              inputTokens: 700000,
              outputTokens: 400000,
              estimatedCost: 3.8,
              avgLatencyMs: 910
            }
          ],
          byModel: [
            {
              modelName: 'deepseek-chat',
              callType: 'CHAT',
              calls: 70,
              totalTokens: 2684000,
              inputTokens: 1800000,
              outputTokens: 884000,
              estimatedCost: 9.26,
              avgLatencyMs: 840,
              successRate: 97.1
            }
          ],
          byScene: [
            {
              bizScene: 'ASSISTANT_CHAT',
              sceneLabel: 'AI 助教对话',
              calls: 45,
              totalTokens: 1800000,
              estimatedCost: 6.1,
              avgLatencyMs: 820,
              successRate: 97.8
            }
          ],
          availableModels: ['deepseek-chat']
        }
      }
    })

    const wrapper = mount(AiUsageDashboard, {
      global: {
        stubs: {
          ElSelect: true,
          ElOption: true,
          ElButton: { template: '<button type="button"><slot /></button>' }
        }
      }
    })
    await flushPromises()

    expect(wrapper.text()).toContain('70')
    expect(wrapper.text()).toContain('$9.26')
    expect(wrapper.text()).toContain('268.4万')
    expect(wrapper.findAll('.kpi-tile')).toHaveLength(7)

    // 切换到模型分布与业务场景
    const buttons = wrapper.findAll('button')
    await buttons.find((b) => b.text() === '模型分布')!.trigger('click')
    expect(wrapper.text()).toContain('deepseek-chat')
    await buttons.find((b) => b.text() === '业务场景')!.trigger('click')
    expect(wrapper.text()).toContain('AI 助教对话')
    wrapper.unmount()
  })
})
