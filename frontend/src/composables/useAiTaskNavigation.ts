import { onScopeDispose, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getAiTaskDetailApi, type AiTaskDetail, type AiTaskPageItem } from '@/api/modules/ai'
import { useUserStore } from '@/stores/user'
import { isAiTaskTerminal, resolveAiTaskRoute } from '@/utils/aiTask'
import { getErrorMessage } from '@/utils/errorMessage'

export function useAiTaskNavigation(options: {
  onChecked: (detail: AiTaskDetail) => void
  onError: (id: number, message: string) => void
}) {
  const router = useRouter()
  const user = useUserStore()
  const openingId = ref<number | null>(null)
  let pending: AbortController | undefined

  const cancelOpening = () => {
    pending?.abort()
    pending = undefined
    openingId.value = null
  }
  watch([() => router.currentRoute.value, () => user.token], cancelOpening, { flush: 'sync' })
  onScopeDispose(cancelOpening)

  const openResult = async (item: AiTaskPageItem) => {
    if (openingId.value === item.id || !resolveAiTaskRoute(item)) return false
    cancelOpening()
    const request = new AbortController()
    pending = request
    openingId.value = item.id
    try {
      let task = item
      // 终态不再随列表轮询。点击时复核一次，以便发现另一标签页删除题集、练习或任务。
      if (isAiTaskTerminal(item.status)) {
        const res = await getAiTaskDetailApi(item.id, request.signal)
        if (request.signal.aborted) return false
        const detail = res.data.data as AiTaskDetail
        if (!detail || detail.id !== item.id) throw new Error('这条任务记录不存在或已被删除。')
        options.onChecked(detail)
        task = detail
      }
      const target = resolveAiTaskRoute(task)
      if (!target) {
        ElMessage.warning(task.bizUnavailableReason || '关联内容不可用，请刷新任务列表。')
        return false
      }
      void router.push(target)
      return true
    } catch (error) {
      if (!request.signal.aborted) {
        const message = getErrorMessage(error, '无法确认关联内容，请稍后重试。')
        ElMessage.error(message)
        options.onError(item.id, message)
      }
      return false
    } finally {
      if (pending === request) {
        pending = undefined
        openingId.value = null
      }
    }
  }
  return { openingId, cancelOpening, openResult }
}
