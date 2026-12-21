import { mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import MobileLearningPreferences from '@/components/mobile/MobileLearningPreferences.vue'
import ReflowFigure from '@/components/resources/ReflowFigure.vue'
import {
  DEFAULT_REFLOW_FIGURE_ZOOM,
  REFLOW_FIGURE_ZOOM_STORAGE_KEY,
  setReflowFigureDefaultZoom,
  syncReflowFigureDefaultZoom,
  useReaderPrefs
} from '@/composables/useReaderPrefs'
import type { ReadingBlock } from '@/utils/pdfReadingLayout'

const mockBlock = (imageUrl = 'data:image/png;base64,a'): ReadingBlock => ({
  type: 'figure',
  text: '',
  runs: [],
  imageUrl,
  imageWidth: 400,
  imageHeight: 200
})

vi.mock('vue-router', async (importOriginal) => {
  const actual = await importOriginal<typeof import('vue-router')>()
  return {
    ...actual,
    RouterLink: {
      props: ['to'],
      template: '<a :href="typeof to === \'string\' ? to : to.path"><slot /></a>'
    },
    useRouter: () => ({ push: vi.fn() })
  }
})

vi.mock('element-plus', async (importOriginal) => {
  const actual = await importOriginal<typeof import('element-plus')>()
  return {
    ...actual,
    ElMessage: {
      success: vi.fn(),
      error: vi.fn(),
      warning: vi.fn(),
      info: vi.fn()
    }
  }
})

describe('useReaderPrefs', () => {
  beforeEach(() => {
    window.localStorage.clear()
    syncReflowFigureDefaultZoom()
  })

  it('defaults to 100%, persists valid values, and clamps out-of-range values', () => {
    const prefs = useReaderPrefs()
    expect(prefs.reflowFigureDefaultZoom.value).toBe(DEFAULT_REFLOW_FIGURE_ZOOM)

    expect(setReflowFigureDefaultZoom(75)).toBe(75)
    expect(prefs.reflowFigureDefaultZoom.value).toBe(75)
    expect(window.localStorage.getItem(REFLOW_FIGURE_ZOOM_STORAGE_KEY)).toBe('75')

    expect(setReflowFigureDefaultZoom(20)).toBe(50)
    expect(prefs.reflowFigureDefaultZoom.value).toBe(50)
    expect(window.localStorage.getItem(REFLOW_FIGURE_ZOOM_STORAGE_KEY)).toBe('50')

    expect(setReflowFigureDefaultZoom(400)).toBe(250)
    expect(prefs.reflowFigureDefaultZoom.value).toBe(250)

    window.localStorage.setItem(REFLOW_FIGURE_ZOOM_STORAGE_KEY, 'not-a-number')
    expect(syncReflowFigureDefaultZoom()).toBe(100)

    window.localStorage.setItem(REFLOW_FIGURE_ZOOM_STORAGE_KEY, '85.4')
    expect(syncReflowFigureDefaultZoom()).toBe(85)
  })
})

describe('ReflowFigure default zoom', () => {
  it('initializes with defaultZoom, resets to defaultZoom, clamps bounds, and emits setDefaultZoom', async () => {
    const wrapper = mount(ReflowFigure, {
      props: {
        block: mockBlock(),
        pageNumber: 3,
        getPage: () => undefined,
        defaultZoom: 60
      }
    })

    const img = wrapper.get('img')
    expect(img.attributes('style')).toContain('width: 60%')
    expect(wrapper.find('.reader-figure__default-btn').exists()).toBe(false)

    // Stepping down from 60 clamps cleanly to 50 instead of going to 35.
    await wrapper.get('button[aria-label="缩小插图"]').trigger('click')
    expect(img.attributes('style')).toContain('width: 50%')
    expect(wrapper.get('button[aria-label="缩小插图"]').attributes('disabled')).toBeDefined()
    expect(wrapper.find('.reader-figure__default-btn').exists()).toBe(true)

    await wrapper.get('.reader-figure__default-btn').trigger('click')
    expect(wrapper.emitted('setDefaultZoom')?.[0]).toEqual([50])

    // Reset button returns to defaultZoom (60%), not hardcoded 100%.
    await wrapper.get('button[aria-label="恢复插图默认大小 60%"]').trigger('click')
    expect(img.attributes('style')).toContain('width: 60%')
    expect(wrapper.find('.reader-figure__default-btn').exists()).toBe(false)

    // Updating defaultZoom prop immediately updates figure width.
    await wrapper.setProps({ defaultZoom: 125 })
    expect(img.attributes('style')).toContain('width: 125%')

    // Changing block resets zoom back to current defaultZoom.
    await wrapper.get('button[aria-label="放大插图"]').trigger('click')
    expect(img.attributes('style')).toContain('width: 150%')
    await wrapper.setProps({ block: mockBlock('data:image/png;base64,b') })
    expect(img.attributes('style')).toContain('width: 125%')

    wrapper.unmount()
  })
})

describe('MobileLearningPreferences reflow image size setting', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    window.localStorage.clear()
    syncReflowFigureDefaultZoom()
  })

  it('expands and updates the default reflow figure zoom via presets and slider', async () => {
    const wrapper = mount(MobileLearningPreferences, {
      global: {
        stubs: {
          ElSwitch: { template: '<button type="button" class="el-switch-stub" />' },
          AppIcon: true,
          MobileIcon: true,
          RichIcon: true
        }
      }
    })

    const toggle = wrapper.get('button[aria-controls="mobile-reflow-figure-zoom"]')
    expect(toggle.text()).toContain('重排图片默认大小')
    expect(toggle.text()).toContain('100%')

    await toggle.trigger('click')
    const panel = wrapper.get('#mobile-reflow-figure-zoom')
    const preset75 = panel.findAll('.preference-figure-zoom__presets button').find((btn) => btn.text() === '75%')
    expect(preset75).toBeTruthy()
    await preset75!.trigger('click')

    expect(toggle.text()).toContain('75%')
    expect(preset75!.attributes('aria-pressed')).toBe('true')
    expect(window.localStorage.getItem(REFLOW_FIGURE_ZOOM_STORAGE_KEY)).toBe('75')

    const slider = panel.get('input[type="range"]')
    await slider.setValue('140')
    expect(toggle.text()).toContain('140%')
    expect(window.localStorage.getItem(REFLOW_FIGURE_ZOOM_STORAGE_KEY)).toBe('140')

    wrapper.unmount()
  })
})
