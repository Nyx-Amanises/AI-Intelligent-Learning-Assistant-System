import { describe, expect, it } from 'vitest'
import { joinAiEndpointUrl } from '@/utils/aiEndpoint'

describe('joinAiEndpointUrl', () => {
  it('joins standard root base URLs and default paths', () => {
    expect(joinAiEndpointUrl('https://api.openai.com', '/v1/chat/completions')).toBe(
      'https://api.openai.com/v1/chat/completions'
    )
    expect(joinAiEndpointUrl('https://api.deepseek.com/', '/chat/completions')).toBe(
      'https://api.deepseek.com/chat/completions'
    )
  })

  it('deduplicates repeated version segments and full endpoints across common providers', () => {
    expect(joinAiEndpointUrl('https://api.openai.com/v1', '/v1/chat/completions')).toBe(
      'https://api.openai.com/v1/chat/completions'
    )
    expect(joinAiEndpointUrl('https://dashscope.aliyuncs.com/compatible-mode/v1', '/v1/chat/completions')).toBe(
      'https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions'
    )
    expect(joinAiEndpointUrl('https://ark.cn-beijing.volces.com/api/v3', '/v1/chat/completions')).toBe(
      'https://ark.cn-beijing.volces.com/api/v3/chat/completions'
    )
    expect(joinAiEndpointUrl('https://ark.cn-beijing.volces.com/api/v3', '/api/v3/responses')).toBe(
      'https://ark.cn-beijing.volces.com/api/v3/responses'
    )
    expect(joinAiEndpointUrl('https://open.bigmodel.cn/api/paas/v4', '/v1/chat/completions')).toBe(
      'https://open.bigmodel.cn/api/paas/v4/chat/completions'
    )
    expect(joinAiEndpointUrl('https://api.siliconflow.cn/v1/chat/completions', '/v1/chat/completions')).toBe(
      'https://api.siliconflow.cn/v1/chat/completions'
    )
    expect(joinAiEndpointUrl('https://dashscope.aliyuncs.com/compatible-mode/v1', '/v1/embeddings')).toBe(
      'https://dashscope.aliyuncs.com/compatible-mode/v1/embeddings'
    )
  })
})
