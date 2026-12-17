import { ref, computed } from 'vue'
import type { RichIconName } from '@/assets/icons/iconifyIcons'

export type ThemeMode = 'light' | 'eye-care' | 'dark'
export type ThemeIconName = Extract<RichIconName, 'sun' | 'leaf' | 'moon'>

export interface ThemeOption {
  key: ThemeMode
  label: string
  hint: string
  icon: ThemeIconName
  color: string
}

export const themeRichIcon = (mode: ThemeMode): ThemeIconName =>
  mode === 'dark' ? 'moon' : mode === 'eye-care' ? 'leaf' : 'sun'

export const THEME_STORAGE_KEY = 'ai-learning-theme'
export const DEFAULT_THEME: ThemeMode = 'light'

export const THEME_OPTIONS: ThemeOption[] = [
  {
    key: 'light',
    label: '白天',
    hint: '白天',
    icon: 'sun',
    color: '#ffffff'
  },
  {
    key: 'eye-care',
    label: '护眼',
    hint: '护眼',
    icon: 'leaf',
    color: '#f3ecd9'
  },
  {
    key: 'dark',
    label: '黑夜',
    hint: '黑夜',
    icon: 'moon',
    color: '#181f1d'
  }
]

const VALID_THEMES: ThemeMode[] = ['light', 'eye-care', 'dark']
const currentTheme = ref<ThemeMode>(DEFAULT_THEME)

const applyThemeToDom = (theme: ThemeMode, instant = false) => {
  if (typeof document === 'undefined') return
  const root = document.documentElement
  let disableStyle: HTMLStyleElement | null = null
  if (instant && document.head) {
    disableStyle = document.createElement('style')
    disableStyle.textContent = '*, *::before, *::after { transition: none !important; }'
    document.head.appendChild(disableStyle)
  }
  root.setAttribute('data-theme', theme)
  root.classList.toggle('dark', theme === 'dark')
  if (disableStyle) {
    void root.offsetHeight
    disableStyle.remove()
  }
  const themeMeta = document.querySelector<HTMLMetaElement>('meta[name="theme-color"]')
  if (themeMeta) {
    themeMeta.content = theme === 'dark' ? '#101413' : theme === 'eye-care' ? '#f3ecd9' : '#ffffff'
  }
}

export const initTheme = (): ThemeMode => {
  let theme: ThemeMode = DEFAULT_THEME
  try {
    const saved = localStorage.getItem(THEME_STORAGE_KEY)
    if (saved && VALID_THEMES.includes(saved as ThemeMode)) {
      theme = saved as ThemeMode
    }
  } catch {
    // ignore localStorage access issues
  }
  currentTheme.value = theme
  applyThemeToDom(theme)
  return theme
}

export const useTheme = () => {
  const setTheme = (theme: ThemeMode) => {
    if (!VALID_THEMES.includes(theme)) return
    currentTheme.value = theme
    try {
      localStorage.setItem(THEME_STORAGE_KEY, theme)
    } catch {
      // ignore
    }
    applyThemeToDom(theme, true)
  }

  const cycleTheme = () => {
    const idx = VALID_THEMES.indexOf(currentTheme.value)
    setTheme(VALID_THEMES[(idx + 1) % VALID_THEMES.length])
  }

  const currentThemeOption = computed(() => THEME_OPTIONS.find((t) => t.key === currentTheme.value) || THEME_OPTIONS[0])

  const isDark = computed(() => currentTheme.value === 'dark')

  return {
    currentTheme,
    themeOptions: THEME_OPTIONS,
    currentThemeOption,
    isDark,
    setTheme,
    cycleTheme,
    initTheme
  }
}

// 模块加载时立即初始化一次，保证在页面挂载前生效
if (typeof window !== 'undefined') {
  initTheme()
}
