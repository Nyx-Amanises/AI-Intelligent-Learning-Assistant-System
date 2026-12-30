import { computed } from 'vue'
import { useRoute, useRouter, type LocationQuery, type RouteLocationNormalizedLoaded } from 'vue-router'
import { resolveRouteBreadcrumb } from '@/config/navigation'
import { useAssistantReturn } from './useAssistantReturn'

const positiveId = (value: LocationQuery[string]) =>
  typeof value === 'string' && /^[1-9]\d*$/.test(value) && Number.isSafeInteger(Number(value)) ? value : undefined

const systemPages = ['/admin/system', '/ai-config', '/rag-eval']

/** 来源只接受本站已知路由。刷新或另开标签时由有限的业务参数重建入口。 */
export function useSourceNavigation() {
  const route = useRoute()
  const router = useRouter()
  const { requestReturnToAssistant } = useAssistantReturn()

  const previous = () => {
    const back = router.options?.history?.state?.back
    if (typeof back !== 'string' || !/^\/[^/\\]/.test(back)) return
    const resolved = router.resolve(back)
    if (resolved.matched.length && resolved.name !== 'not-found' && resolved.path !== '/login') return resolved
  }

  const returnToAssistant = async () => {
    if (previous()?.query.assistant === 'workspace') {
      router.back()
      return
    }
    const query = { ...route.query }
    delete query.from
    const failure = await router.replace({ path: route.path, hash: route.hash, query })
    if (!failure) requestReturnToAssistant(true)
  }

  const sourceBack = computed(() => {
    const { path, query } = route
    if (query.from === 'assistant') return { label: '返回 AI 助教', go: returnToAssistant }
    const readerId = positiveId(query.readerId)
    const readerPage = positiveId(query.readerPage)
    if (query.from === 'reader' && readerId && (path === '/quiz' || path === '/summary')) {
      return {
        label: '返回阅读器',
        go: () => {
          const last = previous()
          if (last?.path === '/resources' && last.query.resourceId === readerId &&
            (!readerPage || last.query.page === readerPage)) {
            router.back()
          } else {
            void router.replace({ path: '/resources', query: { resourceId: readerId, page: readerPage } })
          }
        }
      }
    }
    if (!systemPages.includes(path)) return null
    const last = previous()
    if (last && last.fullPath !== route.fullPath && (query.from !== 'system' || systemPages.includes(last.path))) {
      const title = last.path === '/admin/system' ? '系统管理'
        : resolveRouteBreadcrumb(last as RouteLocationNormalizedLoaded).pageLabel
      return { label: title ? '返回' + title : '返回上一页', go: () => router.back() }
    }
    if (query.from === 'system') return { label: '返回系统管理', go: () => router.replace('/admin/system') }
    return { label: '返回学习偏好', go: () => router.replace('/profile') }
  })
  return { returnToAssistant, sourceBack }
}
