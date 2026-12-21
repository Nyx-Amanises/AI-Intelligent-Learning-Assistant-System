import { computed, ref } from 'vue'

export type FloatingAssistantMode = 'study' | 'always' | 'hidden'
export type ThinkingEffort = 'low' | 'medium' | 'high'

const STORAGE_KEY = 'xingyue-floating-assistant-mode'
const DEEP_THINKING_STORAGE_KEY = 'xingyue-assistant-deep-thinking'
const THINKING_EFFORT_STORAGE_KEY = 'xingyue-assistant-thinking-effort'
const STUDY_PATHS = new Set(['/materials', '/summary', '/notes', '/quiz', '/practice', '/wrong-questions'])

export const FLOATING_ASSISTANT_OPTIONS: Array<{
  value: FloatingAssistantMode
  label: string
  description: string
}> = [
  { value: 'study', label: '仅伴读场景显示', description: '在阅读器、我的资料、笔记、总结与做题页显示伴读问答' },
  { value: 'always', label: '全站显示', description: '在所有页面右下角保留悬浮伴读入口' },
  { value: 'hidden', label: '隐藏悬浮球', description: '仅通过左侧「AI 工作台」或划词打开 AI' }
]

export const THINKING_EFFORT_OPTIONS: Array<{
  value: ThinkingEffort
  shortLabel: string
  label: string
  description: string
}> = [
  { value: 'low', shortLabel: '低', label: '低', description: '快速且高效' },
  { value: 'medium', shortLabel: '中', label: '中', description: '平衡深度' },
  { value: 'high', shortLabel: '高', label: '高', description: '格外彻底' }
]

const readMode = (): FloatingAssistantMode => {
  if (typeof localStorage === 'undefined') return 'study'
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (raw === 'always' || raw === 'hidden' || raw === 'study') return raw
  } catch {
    // ignore storage errors
  }
  return 'study'
}

const readDeepThinkingEnabled = (): boolean => {
  if (typeof localStorage === 'undefined') return true
  try {
    const raw = localStorage.getItem(DEEP_THINKING_STORAGE_KEY)
    if (raw === '0') return false
  } catch {
    // ignore storage errors
  }
  return true
}

const readThinkingEffort = (): ThinkingEffort => {
  if (typeof localStorage === 'undefined') return 'high'
  try {
    const raw = localStorage.getItem(THINKING_EFFORT_STORAGE_KEY)
    if (raw === 'low' || raw === 'medium' || raw === 'high') return raw
  } catch {
    // ignore storage errors
  }
  return 'high'
}

const mode = ref<FloatingAssistantMode>(readMode())
const deepThinkingEnabled = ref<boolean>(readDeepThinkingEnabled())
const thinkingEffort = ref<ThinkingEffort>(readThinkingEffort())

export const setFloatingAssistantMode = (next: FloatingAssistantMode) => {
  mode.value = next
  if (typeof localStorage !== 'undefined') {
    try {
      localStorage.setItem(STORAGE_KEY, next)
    } catch {
      // ignore storage errors
    }
  }
}

export const setDeepThinkingEnabled = (enabled: boolean) => {
  deepThinkingEnabled.value = enabled
  if (typeof localStorage !== 'undefined') {
    try {
      localStorage.setItem(DEEP_THINKING_STORAGE_KEY, enabled ? '1' : '0')
    } catch {
      // ignore storage errors
    }
  }
}

export const setThinkingEffort = (effort: ThinkingEffort) => {
  thinkingEffort.value = effort
  if (typeof localStorage !== 'undefined') {
    try {
      localStorage.setItem(THINKING_EFFORT_STORAGE_KEY, effort)
    } catch {
      // ignore storage errors
    }
  }
}

export const isStudyContextPath = (path: string) => STUDY_PATHS.has(path)

export const useAssistantLauncherPrefs = () => ({
  floatingAssistantMode: mode,
  floatingAssistantOption: computed(
    () => FLOATING_ASSISTANT_OPTIONS.find((item) => item.value === mode.value) || FLOATING_ASSISTANT_OPTIONS[0]
  ),
  floatingAssistantOptions: FLOATING_ASSISTANT_OPTIONS,
  setFloatingAssistantMode,
  deepThinkingEnabled,
  setDeepThinkingEnabled,
  thinkingEffort,
  thinkingEffortOption: computed(
    () => THINKING_EFFORT_OPTIONS.find((item) => item.value === thinkingEffort.value) || THINKING_EFFORT_OPTIONS[0]
  ),
  thinkingEffortOptions: THINKING_EFFORT_OPTIONS,
  setThinkingEffort,
  isStudyContextPath
})
