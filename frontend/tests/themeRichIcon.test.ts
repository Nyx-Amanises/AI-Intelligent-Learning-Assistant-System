import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import RichIcon from '@/components/RichIcon.vue'
import { THEME_OPTIONS, THEME_STORAGE_KEY, initTheme, themeRichIcon, useTheme } from '@/composables/useTheme'

describe('RichIcon 动态主题图标与主题状态管理', () => {
  it('浅色 sun 图标包含实心太阳内核与公转圆点光束', () => {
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

  it('深色 moon 图标包含描边新月与四颗交替闪烁的四芒星', () => {
    const wrapper = mount(RichIcon, {
      props: { name: 'moon', size: 16 }
    })

    const svg = wrapper.find('svg.rich-icon--theme-moon')
    expect(svg.exists()).toBe(true)
    expect(svg.attributes('viewBox')).toBe('0 0 24 24')
    expect(svg.find('path.rich-moon__crescent').exists()).toBe(true)
    expect(svg.findAll('path.rich-moon__star')).toHaveLength(4)
  })

  it('跟随系统 system 图标包含月亮、半日与扫光斜线，同一应用内多实例拥有独立 clipPath', () => {
    const wrapper = mount({
      components: { RichIcon },
      template: '<div><RichIcon name="system" :size="16" /><RichIcon name="system" :size="16" /></div>'
    })

    const svgs = wrapper.findAll('svg.rich-icon--theme-system')
    expect(svgs).toHaveLength(2)

    const svg = svgs[0]
    expect(svg.attributes('viewBox')).toBe('0 0 24 24')
    expect(svg.find('path.rich-system__moon').exists()).toBe(true)
    expect(svg.find('path.rich-system__sun').exists()).toBe(true)
    expect(svg.find('g.rich-system__rays').exists()).toBe(true)
    expect(svg.findAll('g.rich-system__rays path')).toHaveLength(4)
    expect(svg.find('path.rich-system__divider').exists()).toBe(true)

    const clips = wrapper.findAll('clipPath')
    expect(clips).toHaveLength(2)
    const clipId1 = clips[0].attributes('id')
    const clipId2 = clips[1].attributes('id')
    expect(clipId1).toBeTruthy()
    expect(clipId2).toBeTruthy()
    expect(clipId1).not.toBe(clipId2)
  })

  it('主题列表为浅色、深色、跟随系统，且兼容旧缓存与系统暗色偏好', () => {
    expect(THEME_OPTIONS.map((item) => [item.key, item.label, item.icon])).toEqual([
      ['light', '浅色', 'sun'],
      ['dark', '深色', 'moon'],
      ['system', '跟随系统', 'system']
    ])
    expect(themeRichIcon('light')).toBe('sun')
    expect(themeRichIcon('dark')).toBe('moon')
    expect(themeRichIcon('system')).toBe('system')

    localStorage.setItem(THEME_STORAGE_KEY, 'eye-care')
    expect(initTheme()).toBe('light')
    expect(document.documentElement.getAttribute('data-theme')).toBe('light')

    const originalMatchMedia = window.matchMedia
    window.matchMedia = vi.fn().mockImplementation((query: string) => ({
      matches: query === '(prefers-color-scheme: dark)',
      media: query,
      onchange: null,
      addListener: vi.fn(),
      removeListener: vi.fn(),
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
      dispatchEvent: vi.fn()
    }))

    try {
      const { currentTheme, effectiveTheme, isDark, setTheme } = useTheme()
      localStorage.setItem(THEME_STORAGE_KEY, 'system')
      initTheme()
      expect(currentTheme.value).toBe('system')
      expect(effectiveTheme.value).toBe('dark')
      expect(isDark.value).toBe(true)
      expect(document.documentElement.getAttribute('data-theme')).toBe('dark')

      setTheme('light')
      expect(effectiveTheme.value).toBe('light')
      expect(isDark.value).toBe(false)
    } finally {
      window.matchMedia = originalMatchMedia
      initTheme()
    }
  })
})
