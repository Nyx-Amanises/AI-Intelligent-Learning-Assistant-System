import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import LearningNoteContent from '@/components/LearningNoteContent.vue'

describe('LearningNoteContent Markdown 渲染与安全校验', () => {
  it('将 Markdown 链接渲染为可点击新标签页链接，并支持嵌套列表与引用角标', () => {
    const md = [
      '### 关键信息确认',
      '- **现任职务**：第105任首相 [首相官邸](https://www.kantei.go.jp/) [1](https://www.kantei.go.jp/jp/rekidainaikaku/index.html)',
      '  - 子要点说明'
    ].join('\n')

    const wrapper = mount(LearningNoteContent, { props: { text: md } })

    const links = wrapper.findAll('a')
    expect(links).toHaveLength(2)
    expect(links[0].attributes('href')).toBe('https://www.kantei.go.jp/')
    expect(links[0].attributes('target')).toBe('_blank')
    expect(links[0].attributes('rel')).toContain('noopener')
    expect(links[0].classes()).toContain('learning-note__link')
    expect(links[1].classes()).toContain('learning-note__citation')
    expect(wrapper.findAll('ul ul li')).toHaveLength(1)
    expect(wrapper.text()).not.toContain('https://www.kantei.go.jp/')
  })

  it('拦截 javascript: 链接与原始 HTML 脚本注入，保证 XSS 安全', () => {
    const malicious = '<script>alert(1)</script> <img src=x onerror=alert(2)> [危险链接](javascript:alert(3))'
    const wrapper = mount(LearningNoteContent, { props: { text: malicious } })

    expect(wrapper.find('script').exists()).toBe(false)
    expect(wrapper.find('img').exists()).toBe(false)
    expect(wrapper.find('a').exists()).toBe(false)
  })
})
