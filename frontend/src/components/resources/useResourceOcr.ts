import { computed, onUnmounted, reactive, watch, type Ref } from 'vue'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'
import {
  getResourceAdminDetailApi,
  getResourceMetadataApi,
  triggerAdminResourceOcrApi,
  type ResourceVO
} from '@/api/modules/resource'
import type { ResourceItems } from './useResourceItems'

export function useResourceOcr(items: ResourceItems, sourceVisible: Ref<boolean>, detailTargetId: Ref<number | null>) {
  const userStore = useUserStore()
  const { resources, detail } = items
  let disposed = false
  const ocrPending = reactive(new Set<number>())
  let ocrPollTimer: number | null = null
  let ocrPollVersion = 0
  const awaitingCopy = computed(
    () => detail.value?.ocrStatus === 'COMPLETED' && detail.value.bookmarked && !detail.value.materialId
  )

  const stopOcrPolling = () => {
    ocrPollVersion++
    if (ocrPollTimer !== null) {
      window.clearTimeout(ocrPollTimer)
      ocrPollTimer = null
    }
  }
  const triggerResourceOcr = async (item: ResourceVO) => {
    if (!userStore.isAdmin || disposed || ocrPending.has(item.id)) return
    ocrPending.add(item.id)
    try {
      const requestVersion = items.version
      const resp = await triggerAdminResourceOcrApi(item.id)
      if (disposed) return
      if (resp.data.data) {
        const updated = items.hydrateResource(resp.data.data, requestVersion)
        if (detail.value?.id === item.id) detail.value = updated
        resources.value = resources.value.map((row) =>
          row.id === item.id ? { ...row, ocrStatus: updated.ocrStatus, ocrMessage: updated.ocrMessage } : row
        )
      }
      ElMessage.success('已提交后台本地 OCR 任务，完成后将自动生成双层可搜索 PDF')
      scheduleOcrPoll(item.id)
    } catch (err: unknown) {
      if (disposed) return
      const e = err as { response?: { data?: { message?: string } }; message?: string }
      ElMessage.error(e?.response?.data?.message || e?.message || '触发 OCR 失败，请确认已启用 OCRmyPDF 引擎')
    } finally {
      ocrPending.delete(item.id)
    }
  }

  const scheduleOcrPoll = (id: number, failures = 0, copyAttempt = 0) => {
    if (disposed || !sourceVisible.value || detailTargetId.value !== id) return
    stopOcrPolling()
    const pollVersion = ocrPollVersion
    ocrPollTimer = window.setTimeout(
      async () => {
        ocrPollTimer = null
        if (disposed || !sourceVisible.value || detailTargetId.value !== id) return
        try {
          const requestVersion = items.version
          const resp = userStore.isAdmin
            ? await getResourceAdminDetailApi(id)
            : await getResourceMetadataApi(id, { recordView: false })
          if (pollVersion !== ocrPollVersion || disposed || !sourceVisible.value || detailTargetId.value !== id) return
          const latest = resp.data.data ? items.hydrateResource(resp.data.data, requestVersion) : undefined
          if (latest?.id === id) {
            const justCompleted = detail.value?.ocrStatus !== 'COMPLETED' && latest.ocrStatus === 'COMPLETED'
            detail.value = { ...(detail.value || latest), ...latest }
            resources.value = resources.value.map((row) =>
              row.id === id
                ? {
                    ...row,
                    ocrStatus: latest.ocrStatus,
                    ocrMessage: latest.ocrMessage,
                    contentLength: latest.contentLength,
                    materialId: latest.materialId ?? row.materialId
                  }
                : row
            )
            if (latest.ocrStatus === 'PENDING' || latest.ocrStatus === 'PROCESSING') {
              scheduleOcrPoll(id)
            } else if (justCompleted) {
              ElMessage.success(`《${latest.title}》后台 OCR 已完成，已升级为双层可搜索 PDF`)
            } else if (awaitingCopy.value && copyAttempt > 0 && copyAttempt < 3) {
              scheduleOcrPoll(id, 0, copyAttempt + 1)
            }
          }
        } catch {
          if (pollVersion !== ocrPollVersion || disposed || !sourceVisible.value || detailTargetId.value !== id) return
          if (copyAttempt > 0) {
            if (copyAttempt < 3) scheduleOcrPoll(id, 0, copyAttempt + 1)
          } else if (failures < 3) scheduleOcrPoll(id, failures + 1)
          else ElMessage.error('暂时无法更新文字识别进度，请稍后重新打开教材查看')
        }
      },
      Math.min(30000, 5000 * 2 ** failures)
    )
  }

  watch(
    [sourceVisible, () => detail.value?.id, () => detail.value?.ocrStatus, awaitingCopy],
    ([visible, id, status, pendingCopy], [, previousId, previousStatus]) => {
      if (visible && id && (status === 'PENDING' || status === 'PROCESSING')) {
        scheduleOcrPoll(id)
      } else if (visible && id && id === previousId && pendingCopy &&
          (previousStatus === 'PENDING' || previousStatus === 'PROCESSING')) {
        // OCR 结果先提交，收藏副本随后逐用户写入。只补查元数据，避免重建用户删除的副本。
        scheduleOcrPoll(id, 0, 1)
      } else {
        stopOcrPolling()
      }
    }
  )

  onUnmounted(() => {
    disposed = true
    stopOcrPolling()
  })
  return { ocrPending, triggerResourceOcr, stopOcrPolling }
}
