import { computed, ref } from 'vue'

export type FloatingAssistantMode = 'study' | 'always' | 'hidden'

const STORAGE_KEY = 'xingyue-floating-assistant-mode'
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

const mode = ref<FloatingAssistantMode>(readMode())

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

export const isStudyContextPath = (path: string) => STUDY_PATHS.has(path)

export const useAssistantLauncherPrefs = () => ({
  floatingAssistantMode: mode,
  floatingAssistantOption: computed(
    () => FLOATING_ASSISTANT_OPTIONS.find((item) => item.value === mode.value) || FLOATING_ASSISTANT_OPTIONS[0]
  ),
  floatingAssistantOptions: FLOATING_ASSISTANT_OPTIONS,
  setFloatingAssistantMode,
  isStudyContextPath
})
