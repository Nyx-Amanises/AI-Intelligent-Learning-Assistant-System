import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import RichIcon from '@/components/RichIcon.vue'
import { THEME_OPTIONS, themeRichIcon } from '@/composables/useTheme'

describe('RichIcon 动态主题图标复刻', () => {
  it('白天 sun 图标包含实心太阳内核与公转圆点光束', () => {
    const wrapper = mount(RichIcon, {
      props: { name: 'sun', size: 16 }
    })

    const svg = wrapper.find('svg.rich-icon--theme-sun')
    expect(svg.exists()).toBe(true)
    expect(svg.attributes('viewBox')).toBe('0 0 24 24')
    expect(svg.find('circle.rich-sun__core').exists()).toBe(true)
    expect(svg.find('g.rich-sun__orbit').exists()).toBe(true)
    expect(svg.find('path.rich-sun__cardinal').exists()).toBe(true)
    expect(svg.find('path.rich-sun__diagonal').exists()).toBe(true)
  })

  it('黑夜 moon 图标包含描边新月与四颗交替闪烁的四芒星', () => {
    const wrapper = mount(RichIcon, {
      props: { name: 'moon', size: 16 }
    })

    const svg = wrapper.find('svg.rich-icon--theme-moon')
    expect(svg.exists()).toBe(true)
    expect(svg.attributes('viewBox')).toBe('0 0 24 24')
    expect(svg.find('path.rich-moon__crescent').exists()).toBe(true)
    expect(svg.findAll('path.rich-moon__star')).toHaveLength(4)
  })

  it('护眼 leaf 与其他图标保持双色静态矢量渲染，主题映射一致', () => {
    const wrapper = mount(RichIcon, {
      props: { name: 'leaf', size: 16 }
    })

    expect(wrapper.find('svg.rich-icon').attributes('viewBox')).toBe('0 0 1024 1024')
    expect(themeRichIcon('light')).toBe('sun')
    expect(themeRichIcon('eye-care')).toBe('leaf')
    expect(themeRichIcon('dark')).toBe('moon')
    expect(THEME_OPTIONS.map((item) => item.icon)).toEqual(['sun', 'leaf', 'moon'])
  })
})
