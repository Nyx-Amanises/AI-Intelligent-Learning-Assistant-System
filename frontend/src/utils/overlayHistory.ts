import type { LocationQuery, LocationQueryRaw, Router } from 'vue-router'

type Layer = 'reader' | 'readerInfo' | 'workspace'

/** 只让由本页主动打开的浮层消费一次后退，分享链接没有这个历史标记。 */
export const pushLayer = (router: Router, layer: Layer, patch: LocationQueryRaw) => {
  const { path, query, hash } = router.currentRoute.value
  return router.push({ path, hash, query: { ...query, ...patch }, state: { openLayer: layer } })
}

export const popLayer = (router: Router, layer: Layer) => {
  if (router.options.history.state.openLayer !== layer) return false
  router.back()
  return true
}

export const previousWorkspace = (router: Router) => {
  const back = router.options.history.state.back
  return typeof back === 'string' && back.startsWith('/') && router.resolve(back).query.assistant === 'workspace'
}

export const readingPage = (page: LocationQuery[string]) => {
  const n = Number(page)
  return typeof page === 'string' && Number.isSafeInteger(n) && n > 0 ? n : undefined
}

export const replacePage = (router: Router, page: number | undefined) => {
  const { path, query, hash } = router.currentRoute.value
  if (!page || page <= 0 || !Number.isSafeInteger(page) || String(page) === query.page) return
  const openLayer = router.options.history.state.openLayer
  return router.replace({ path, hash, query: { ...query, page: String(page) }, state: { openLayer } })
}
