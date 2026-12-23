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

  it('支持安全 Markdown 图片渲染、Emoji 短码展开与提示引用块', () => {
    const md = [
      ':sparkles: **重点梳理** :books:',
      '',
      '![二叉树结构图](/open-books/algo/cover.webp)',
      '![拦截危险图片](javascript:alert(1))',
      '',
      '> [!TIP] 建议先手画一遍遍历顺序。'
    ].join('\n')

    const wrapper = mount(LearningNoteContent, { props: { text: md } })

    expect(wrapper.text()).toContain('✨')
    expect(wrapper.text()).toContain('📚')
    const imgs = wrapper.findAll('img.learning-note__image')
    expect(imgs).toHaveLength(1)
    expect(imgs[0].attributes('src')).toBe('/open-books/algo/cover.webp')
    expect(wrapper.find('.learning-note__quote--tip').exists()).toBe(true)
  })

  it('支持动态组件注入（Generative UI）：渲染可交互随堂小测验与步骤条', async () => {
    const md = [
      '先做一道小测验检验理解：',
      '```ui:quiz',
      '{"title":"随堂小测","question":"二分查找的时间复杂度是？","options":["A. O(n)","B. O(log n)","C. O(n^2)"],"answerIndex":1,"explanation":"每次都将区间折半。"}',
      '```',
      '```ui:steps',
      '{"title":"复习步骤","steps":[{"title":"通读概念","duration":"10分钟"},{"title":"手写代码","duration":"15分钟"}]}',
      '```'
    ].join('\n')

    const wrapper = mount(LearningNoteContent, { props: { text: md } })

    const quizOpts = wrapper.findAll('.gen-ui__quiz-opt')
    expect(quizOpts).toHaveLength(3)
    await quizOpts[1].trigger('click')
    expect(wrapper.text()).toContain('回答正确')
    expect(wrapper.text()).toContain('每次都将区间折半')

    const stepBtns = wrapper.findAll('.gen-ui__step-check')
    expect(stepBtns).toHaveLength(2)
    await stepBtns[0].trigger('click')
    expect(wrapper.text()).toContain('1 / 2 已完成')
  })

  it('正确解析 \\(...\\) 与 $...$ 行内 LaTeX 公式而不被 escape 规则剥离成纯文本', () => {
    const md = '当输入规模 \\(n>1\\) 时，递归规模 \\(n\\) 的时间复杂度为 $O(n \\log n)$。'
    const wrapper = mount(LearningNoteContent, { props: { text: md } })

    const mathNodes = wrapper.findAll('.learning-note__math')
    expect(mathNodes).toHaveLength(3)
    expect(mathNodes[0].attributes('data-math')).toBe('n>1')
    expect(mathNodes[1].attributes('data-math')).toBe('n')
    expect(mathNodes[2].attributes('data-math')).toBe('O(n \\log n)')
  })
})
