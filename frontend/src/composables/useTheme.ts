import { ref, computed } from 'vue'
import type { RichIconName } from '@/assets/icons/iconifyIcons'

export type ThemeMode = 'light' | 'dark' | 'system'
export type EffectiveTheme = 'light' | 'dark'
export type ThemeIconName = Extract<RichIconName, 'sun' | 'moon' | 'system'>

export interface ThemeOption {
  key: ThemeMode
  label: string
  hint: string
  icon: ThemeIconName
  color: string
}

export const themeRichIcon = (mode: ThemeMode): ThemeIconName =>
  mode === 'dark' ? 'moon' : mode === 'system' ? 'system' : 'sun'

export const THEME_STORAGE_KEY = 'ai-learning-theme'
export const DEFAULT_THEME: ThemeMode = 'light'

export const THEME_OPTIONS: ThemeOption[] = [
  {
    key: 'light',
    label: '浅色',
    hint: '浅色',
    icon: 'sun',
    color: '#ffffff'
  },
  {
    key: 'dark',
    label: '深色',
    hint: '深色',
    icon: 'moon',
    color: '#18191e'
  },
  {
    key: 'system',
    label: '跟随系统',
    hint: '跟随系统',
    icon: 'system',
    color: '#eef5ff'
  }
]

const VALID_THEMES: ThemeMode[] = ['light', 'dark', 'system']
const currentTheme = ref<ThemeMode>(DEFAULT_THEME)

const readSystemPrefersDark = (): boolean =>
  typeof window !== 'undefined' &&
  typeof window.matchMedia === 'function' &&
  window.matchMedia('(prefers-color-scheme: dark)').matches

const systemPrefersDark = ref<boolean>(readSystemPrefersDark())
let mediaQueryBound = false

export const resolveEffectiveTheme = (mode: ThemeMode): EffectiveTheme => {
  if (mode === 'system') {
    return systemPrefersDark.value ? 'dark' : 'light'
  }
  return mode
}

const applyThemeToDom = (theme: ThemeMode, instant = false) => {
  if (typeof document === 'undefined') return
  const effective = resolveEffectiveTheme(theme)
  const root = document.documentElement
  let disableStyle: HTMLStyleElement | null = null
  if (instant && document.head) {
    disableStyle = document.createElement('style')
    disableStyle.textContent = '*, *::before, *::after { transition: none !important; }'
    document.head.appendChild(disableStyle)
  }
  root.setAttribute('data-theme', effective)
  root.classList.toggle('dark', effective === 'dark')
  if (disableStyle) {
    void root.offsetHeight
    disableStyle.remove()
  }
  const themeMeta = document.querySelector<HTMLMetaElement>('meta[name="theme-color"]')
  if (themeMeta) {
    themeMeta.content = effective === 'dark' ? '#0b0c0e' : '#ffffff'
  }
}

const ensureSystemListener = () => {
  if (mediaQueryBound || typeof window === 'undefined' || typeof window.matchMedia !== 'function') return
  mediaQueryBound = true
  const mql = window.matchMedia('(prefers-color-scheme: dark)')
  systemPrefersDark.value = mql.matches
  const onChange = (event: MediaQueryListEvent) => {
    systemPrefersDark.value = event.matches
    if (currentTheme.value === 'system') {
      applyThemeToDom('system', true)
    }
  }
  if (typeof mql.addEventListener === 'function') {
    mql.addEventListener('change', onChange)
  } else if (typeof mql.addListener === 'function') {
    mql.addListener(onChange)
  }
}

export const initTheme = (): ThemeMode => {
  ensureSystemListener()
  systemPrefersDark.value = readSystemPrefersDark()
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
  ensureSystemListener()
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
  const effectiveTheme = computed<EffectiveTheme>(() => resolveEffectiveTheme(currentTheme.value))
  const isDark = computed(() => effectiveTheme.value === 'dark')

  return {
    currentTheme,
    effectiveTheme,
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
