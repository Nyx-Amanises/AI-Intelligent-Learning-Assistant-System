import { ref } from 'vue'
import type { ResourceVO, ResourceStatus } from '@/api/modules/resource'
import type { MutationOverride } from './resourceHelpers'

// 列表、阅读器和 OCR 共享同一份写入顺序，防止更早发起的请求撤销用户操作。
export function useResourceItems() {
  const resources = ref<ResourceVO[]>([])
  const detail = ref<ResourceVO | null>(null)
  const bookmarkOverrides = new Map<number, MutationOverride<boolean>>()
  const statusOverrides = new Map<number, MutationOverride<ResourceStatus>>()
  const materialOverrides = new Map<number, MutationOverride<number>>()
  let mutationVersion = 0

  const patchItem = (id: number, patch: Partial<ResourceVO>) => {
    resources.value = resources.value.map((item) => (item.id === id ? { ...item, ...patch } : item))
    if (detail.value?.id === id) detail.value = { ...detail.value, ...patch }
  }

  const hydrateResource = (item: ResourceVO, requestVersion: number): ResourceVO => {
    const bookmark = bookmarkOverrides.get(item.id)
    const status = statusOverrides.get(item.id)
    const material = materialOverrides.get(item.id)
    const hydrated = { ...item }
    if (bookmark && (bookmark.pending || bookmark.version > requestVersion)) {
      hydrated.bookmarked = bookmark.value
      const current = detail.value?.id === item.id ? detail.value : resources.value.find((row) => row.id === item.id)
      hydrated.bookmarkCount = current?.bookmarkCount ?? item.bookmarkCount
    }
    if (status && status.version > requestVersion) hydrated.status = status.value
    if (material && material.version > requestVersion) hydrated.materialId = material.value
    return hydrated
  }

  const updateBookmark = (id: number, bookmarked: boolean, pending: boolean, countDelta = 0) => {
    bookmarkOverrides.set(id, { value: bookmarked, version: ++mutationVersion, pending })
    const item = detail.value?.id === id ? detail.value : resources.value.find((row) => row.id === id)
    patchItem(id, { bookmarked, bookmarkCount: Math.max(0, (item?.bookmarkCount ?? 0) + countDelta) })
  }

  const syncMaterialId = (id: number, materialId: number) => {
    materialOverrides.set(id, { value: materialId, version: ++mutationVersion, pending: false })
    patchItem(id, { materialId })
  }

  const updateStatus = (id: number, status: ResourceStatus) => {
    statusOverrides.set(id, { value: status, version: ++mutationVersion, pending: false })
    patchItem(id, { status })
  }

  const syncItemMetrics = (updated: ResourceVO) => {
    resources.value = resources.value.map((item) =>
      item.id === updated.id
        ? {
            ...item,
            viewCount: updated.viewCount ?? item.viewCount,
            bookmarkCount: updated.bookmarkCount ?? item.bookmarkCount
          }
        : item
    )
  }

  return {
    resources,
    detail,
    patchItem,
    hydrateResource,
    updateBookmark,
    syncItemMetrics,
    syncMaterialId,
    updateStatus,
    get version() {
      return mutationVersion
    }
  }
}
export type ResourceItems = ReturnType<typeof useResourceItems>
