import { reactive } from 'vue'

export interface LoginPromptState {
  visible: boolean
  title: string
  description: string
  redirect: string
}

const state = reactive<LoginPromptState>({
  visible: false,
  title: '登录后继续操作',
  description: '登录账号后即可收藏资料、使用 AI 助教、记笔记、刷题并同步你的学习记录。',
  redirect: '/resources'
})

export function useLoginPrompt() {
  const openLoginPrompt = (options?: { title?: string; description?: string; redirect?: string }) => {
    state.title = options?.title || '登录后继续操作'
    state.description =
      options?.description || '登录账号后即可收藏资料、使用 AI 助教、记笔记、刷题并同步你的学习记录。'
    state.redirect = options?.redirect || window.location.pathname + window.location.search
    state.visible = true
  }

  const closeLoginPrompt = () => {
    state.visible = false
  }

  return {
    state,
    openLoginPrompt,
    closeLoginPrompt
  }
}
