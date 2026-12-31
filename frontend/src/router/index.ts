import { createRouter, createWebHistory } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { usePageProgress } from '@/composables/usePageProgress'
import { useLoginPrompt } from '@/composables/useLoginPrompt'
import { APP_NAME } from '@/config/brand'

const router = createRouter({
  history: createWebHistory(),
  scrollBehavior(to, from, savedPosition) {
    if (savedPosition) {
      return savedPosition
    }
    // PracticeView positions question anchors after the asynchronous paper has loaded.
    if (to.path === '/practice' && /^#question-[1-9]\d*$/.test(to.hash)) return
    if (to.hash) {
      return { el: to.hash, behavior: 'smooth' }
    }
    if (
      to.path !== from.path ||
      (['/ai-config', '/admin/system'].includes(to.path) && to.query.tab !== from.query.tab) ||
      (['/materials', '/analytics', '/profile'].includes(to.path) && to.query.view !== from.query.view)
    ) {
      return { top: 0, left: 0 }
    }
  },
  routes: [
    { path: '/login', name: 'login', component: () => import('@/views/LoginView.vue'), meta: { public: true } },
    {
      path: '/oauth/callback',
      name: 'oauth-callback',
      component: () => import('@/views/OAuthCallbackView.vue'),
      meta: { public: true }
    },
    {
      path: '/',
      component: () => import('@/views/layout/AppLayout.vue'),
      children: [
        { path: '', redirect: '/resources' },
        { path: '/dashboard', redirect: '/resources' },
        {
          path: '/resources',
          name: 'resources',
          component: () => import('@/views/ResourceDiscoveryView.vue'),
          meta: { public: true }
        },
        { path: '/materials', name: 'materials', component: () => import('@/views/MaterialView.vue'), meta: { requiresAuth: true } },
        { path: '/notes', name: 'notes', component: () => import('@/views/NotesView.vue'), meta: { requiresAuth: true } },
        { path: '/ai-tasks', name: 'ai-tasks', component: () => import('@/views/AiTaskCenterView.vue'), meta: { requiresAuth: true } },
        {
          path: '/rag-eval',
          name: 'rag-eval',
          component: () => import('@/views/RagEvalView.vue'),
          meta: { requiresAuth: true, requiresAdmin: true }
        },
        { path: '/summary', name: 'summary', component: () => import('@/views/SummaryView.vue'), meta: { requiresAuth: true } },
        { path: '/quiz', name: 'quiz', component: () => import('@/views/QuizView.vue'), meta: { requiresAuth: true } },
        { path: '/practice', name: 'practice', component: () => import('@/views/PracticeView.vue'), meta: { requiresAuth: true } },
        { path: '/wrong-questions', name: 'wrong-questions', component: () => import('@/views/WrongQuestionView.vue'), meta: { requiresAuth: true } },
        { path: '/mastery', name: 'mastery', component: () => import('@/views/KnowledgeMasteryView.vue'), meta: { requiresAuth: true } },
        { path: '/analytics', name: 'analytics', component: () => import('@/views/LearningAnalyticsView.vue'), meta: { requiresAuth: true } },
        { path: '/profile', name: 'profile', component: () => import('@/views/ProfileView.vue'), meta: { requiresAuth: true } },
        {
          path: '/ai-config',
          name: 'ai-config',
          component: () => import('@/views/AiConfigView.vue'),
          meta: { requiresAuth: true, requiresAdmin: true }
        },
        {
          path: '/admin/system',
          name: 'system-admin',
          component: () => import('@/views/SystemAdminView.vue'),
          meta: { requiresAuth: true, requiresAdmin: true }
        },
        {
          path: '/:pathMatch(.*)*',
          name: 'not-found',
          component: () => import('@/views/NotFoundView.vue'),
          meta: { public: true }
        }
      ]
    }
  ]
})

const DYNAMIC_IMPORT_RELOAD_KEY = 'ai-learning-assistant:dynamic-import-reload'

const isDynamicImportError = (error: unknown) => {
  const message = error instanceof Error ? error.message : String(error)
  return [
    'Failed to fetch dynamically imported module',
    'error loading dynamically imported module',
    'Importing a module script failed',
    'Failed to load module script'
  ].some((text) => message.includes(text))
}

router.beforeEach((to, from) => {
  const userStore = useUserStore()
  if (to.path !== from.path) {
    usePageProgress().start()
  }
  if (to.meta.requiresAuth && !userStore.token) {
    usePageProgress().finish()
    if (from.matched.length > 0 && from.path !== '/login') {
      const { openLoginPrompt } = useLoginPrompt()
      openLoginPrompt({
        title: '登录后使用完整学习功能',
        description: '该页面包含个人学习数据或 AI 功能，请先登录账号后再继续。',
        redirect: to.fullPath
      })
      return false
    }
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.path === '/login' && userStore.token) {
    return '/resources'
  }
  if (to.meta.requiresAdmin && !userStore.isAdmin) {
    return '/resources'
  }
  return true
})

router.afterEach((to) => {
  usePageProgress().finish()
  sessionStorage.removeItem(DYNAMIC_IMPORT_RELOAD_KEY)
  if (to.path === '/login' && typeof document !== 'undefined') {
    document.title = `登录 · ${APP_NAME}`
  }
})

router.onError((error, to) => {
  usePageProgress().finish()
  if (!isDynamicImportError(error)) {
    return
  }

  const targetPath = to?.fullPath || window.location.pathname
  const previousTarget = sessionStorage.getItem(DYNAMIC_IMPORT_RELOAD_KEY)
  if (previousTarget === targetPath) {
    sessionStorage.removeItem(DYNAMIC_IMPORT_RELOAD_KEY)
    return
  }

  sessionStorage.setItem(DYNAMIC_IMPORT_RELOAD_KEY, targetPath)
  window.location.assign(targetPath)
})

export default router
