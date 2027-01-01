import { onUnmounted, ref, watch, type Ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { RecentReadingItem } from '@/composables/useRecentReading'
import { useUserStore } from '@/stores/user'
import { useAssistantReturn } from '@/composables/useAssistantReturn'
import { popLayer, previousWorkspace, pushLayer, replacePage } from '@/utils/overlayHistory'
import { useLatestRequest } from '@/composables/useLatestRequest'
import {
  getResourceAdminDetailApi,
  getResourceDetailApi,
  getResourceMetadataApi,
  type ResourceVO
} from '@/api/modules/resource'
import { resolveOpenBookPdfUrl, resolveOpenBookTextUrl } from './resourceHelpers'
import type { ResourceItems } from './useResourceItems'
import type { ResourceCatalog } from './useResourceCatalog'

const hasStaticDocument = (item: ResourceVO) =>
  Boolean(resolveOpenBookPdfUrl(item.documentUrl) || resolveOpenBookTextUrl(item.documentUrl))

export function useResourceReaderNavigation(
  items: ResourceItems,
  catalog: ResourceCatalog,
  sourceVisible: Ref<boolean>
) {
  const route = useRoute()
  const router = useRouter()
  const userStore = useUserStore()
  const { resources, detail, hydrateResource, syncItemMetrics } = items
  const { activeTab, linkedResourceId, linkedBookPage, currentPage, cancelSearch, listKey, updateQuery } = catalog
  const resourceGrid = ref<HTMLElement>()
  const readerStartPage = ref<number>()
  const detailTargetId = ref<number | null>(null)
  const detailInitialInfo = ref(false)
  const detailLoading = ref(false)
  const detailError = ref(false)
  const detailRequest = useLatestRequest()
  let disposed = false
  const loadDetail = async (id: number) => {
    if (disposed) return
    const requestId = detailRequest.begin()
    const requestVersion = items.version
    const candidate = resources.value.find((item) => item.id === id)
    // 若列表项已包含完整直读信息（如 PDF 或独立全文），先用列表数据即时进入全屏阅读器，避免先闪现一个居中小弹窗再切全屏。
    const hasInstantStaticDoc = candidate && !detailInitialInfo.value && hasStaticDocument(candidate)
    detailLoading.value = !hasInstantStaticDoc
    detailError.value = false
    detail.value = hasInstantStaticDoc && candidate ? hydrateResource(candidate, requestVersion) : null
    try {
      if (activeTab.value === 'admin' && userStore.isAdmin) {
        const response = await getResourceAdminDetailApi(id)
        if (disposed || !sourceVisible.value || !detailRequest.isLatest(requestId)) return
        detail.value = hydrateResource(response.data.data, requestVersion)
        return
      }

      if (candidate) {
        // PDF 与独立托管完整文本文件直接按静态资源流式加载，只请求轻量元数据；其余站内教材拉取全文。
        const response = hasStaticDocument(candidate)
          ? await getResourceMetadataApi(id)
          : await getResourceDetailApi(id)
        if (disposed || !sourceVisible.value || !detailRequest.isLatest(requestId)) return
        const hydrated = hydrateResource(response.data.data, requestVersion)
        detail.value = hydrated
        syncItemMetrics(hydrated)
        return
      }

      const metaResponse = await getResourceMetadataApi(id)
      if (disposed || !sourceVisible.value || !detailRequest.isLatest(requestId)) return
      const meta = hydrateResource(metaResponse.data.data, requestVersion)
      syncItemMetrics(meta)
      if (!hasStaticDocument(meta) && meta.resourceType === 'INTERNAL') {
        const fullResponse = await getResourceDetailApi(id)
        if (disposed || !sourceVisible.value || !detailRequest.isLatest(requestId)) return
        const hydrated = hydrateResource(fullResponse.data.data, requestVersion)
        detail.value = hydrated
        syncItemMetrics(hydrated)
        return
      }
      detail.value = meta
    } catch {
      if (!disposed && detailRequest.isLatest(requestId)) detailError.value = true
    } finally {
      if (!disposed && detailRequest.isLatest(requestId)) detailLoading.value = false
    }
  }

  const openResource = (id: number, page?: number, info = false) => {
    cancelSearch()
    return pushLayer(router, 'reader', {
      resourceId: String(id),
      page: page && page > 0 ? String(page) : undefined,
      listPage: currentPage.value > 1 ? String(currentPage.value) : undefined,
      info: info ? '1' : undefined
    })
  }

  const openSource = (item: ResourceVO) => openResource(item.id)
  const openRecent = (recent: RecentReadingItem) => openResource(recent.resourceId, recent.currentPage)
  const openInfo = (item: ResourceVO) => openResource(item.id, undefined, true)

  const onReaderPage = (page?: number) => {
    if (!sourceVisible.value || route.path !== '/resources' || linkedResourceId.value !== detailTargetId.value) return
    readerStartPage.value = page
    if (route.query.info !== 'reader') void replacePage(router, page)
  }

  const toggleReaderInfo = (open: boolean) => {
    if (!sourceVisible.value || route.path !== '/resources' || linkedResourceId.value !== detailTargetId.value) return
    if (open) {
      void pushLayer(router, 'readerInfo', { info: 'reader' })
    } else if (route.query.info === 'reader' && !popLayer(router, 'readerInfo')) {
      void router.replace({ path: route.path, hash: route.hash, query: { ...route.query, info: undefined } })
    }
  }

  const { requestReturnToAssistant } = useAssistantReturn()

  // 首次阅读会在列表上方插入「最近阅读」，只恢复原 scrollY 会把用户正在浏览的卡片推下去。
  let listPosition: { key: string; gridTop: number; scrollY: number } | undefined

  // 浏览器后退同样会触发弹窗的 closed 事件。待弹窗退出后再校正位置，不额外导航。
  const closeSource = () => {
    if (sourceVisible.value) return
    const position = listPosition
    listPosition = undefined
    if (position && route.path === '/resources' && position.key === listKey.value && resourceGrid.value) {
      const delta = resourceGrid.value.getBoundingClientRect().top - position.gridTop
      const top = position.scrollY === 0 ? 0 : Math.max(0, window.scrollY + delta)
      if (Math.abs(top - window.scrollY) >= 1) window.scrollTo({ top, behavior: 'auto' })
    }
    detailRequest.invalidate()
    detail.value = null
    detailTargetId.value = null
    detailInitialInfo.value = false
    detailLoading.value = false
    readerStartPage.value = undefined
  }

  const dismissSource = async (removed = false) => {
    if (!sourceVisible.value || route.path !== '/resources') return
    sourceVisible.value = false
    if (!removed && popLayer(router, 'reader')) return
    const cameFromAssistant = route.query.from === 'assistant'
    if (cameFromAssistant && previousWorkspace(router)) {
      router.back()
      return
    }
    const query = { ...route.query }
    delete query.resourceId
    query.page = query.listPage
    delete query.listPage
    delete query.info
    if (cameFromAssistant) delete query.from
    await router.replace({ path: '/resources', query, hash: route.hash, state: { openLayer: null } })
    if (cameFromAssistant) requestReturnToAssistant(true)
  }

  watch(
    () => userStore.isAdmin,
    (isAdmin) => {
      if (!isAdmin && route.query.tab === 'admin') {
        sourceVisible.value = false
        closeSource()
        void updateQuery({
          tab: undefined,
          status: undefined,
          page: undefined,
          resourceId: undefined,
          listPage: undefined,
          info: undefined
        })
      }
    },
    { immediate: true }
  )

  watch(sourceVisible, (visible) => {
    if (!visible) {
      detailRequest.invalidate()
    }
  })

  watch(activeTab, () => {
    sourceVisible.value = false
    closeSource()
  })

  watch(
    [linkedResourceId, linkedBookPage, () => route.query.info, activeTab],
    ([id], [previousId]) => {
      if (route.path !== '/resources') return
      if (!id) {
        if (previousId) sourceVisible.value = false
        return
      }
      if (!previousId && resourceGrid.value) {
        listPosition = {
          key: listKey.value,
          gridTop: resourceGrid.value.getBoundingClientRect().top,
          scrollY: window.scrollY
        }
      }
      readerStartPage.value = linkedBookPage.value
      detailInitialInfo.value = route.query.info === '1'
      if (sourceVisible.value && detailTargetId.value === id) return
      detailTargetId.value = id
      sourceVisible.value = true
      void loadDetail(id)
    },
    { immediate: true }
  )

  onUnmounted(() => {
    disposed = true
    detailRequest.invalidate()
  })
  return {
    resourceGrid,
    readerStartPage,
    detailTargetId,
    detailInitialInfo,
    detailLoading,
    detailError,
    loadDetail,
    openSource,
    openRecent,
    openInfo,
    onReaderPage,
    toggleReaderInfo,
    closeSource,
    dismissSource
  }
}
