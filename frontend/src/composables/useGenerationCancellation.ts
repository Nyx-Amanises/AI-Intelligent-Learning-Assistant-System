import { onScopeDispose, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { cancelAiTaskApi, type AiTaskDetail } from '@/api/modules/ai'
import { confirmDanger } from '@/utils/confirm'
import { getErrorMessage } from '@/utils/errorMessage'
import { readStorage } from '@/utils/storage'
import { waitForAiTaskUntilTerminal } from '@/utils/aiTask'

// 顶栏和页面可能同时显示同一个任务。只有服务端确认取消，才结束对应的长轮询。
const cancellingId = ref<number | null>(null)
const listeners = new Set<(task: AiTaskDetail) => void>()

export function useGenerationCancellation(onCancelled: (task: AiTaskDetail) => void) {
  let disposed = false
  let pending: { id: number; controller: AbortController } | undefined
  const receive = (task: AiTaskDetail) => {
    if (pending?.id === task.id) pending.controller.abort()
    onCancelled(task)
  }
  listeners.add(receive)
  onScopeDispose(() => {
    disposed = true
    listeners.delete(receive)
    pending?.controller.abort()
  })

  const waitForGeneration = async (id: number, onProgress: (task: AiTaskDetail) => void) => {
    const controller = new AbortController()
    pending = { id, controller }
    try {
      return await waitForAiTaskUntilTerminal(id, { signal: controller.signal, onProgress })
    } finally {
      if (pending?.controller === controller) pending = undefined
    }
  }

  const cancelGeneration = async (id: number, type: string) => {
    if (disposed || cancellingId.value !== null || !Number.isSafeInteger(id) || id < 1) return
    if (type !== 'SUMMARY' && type !== 'QUESTION_GENERATE') return
    const token = readStorage('token')
    const label = type === 'SUMMARY' ? '总结' : '题集'
    cancellingId.value = id
    try {
      const confirmed = await confirmDanger(
        `取消后不再保存本次生成的${label}，已发出的模型请求可能仍会计费。确定取消吗？`,
        { title: '取消任务确认', confirmText: '确认取消', cancelText: '继续生成' }
      )
      if (!confirmed || disposed || token !== readStorage('token')) return
      const res = await cancelAiTaskApi(id)
      if (token !== readStorage('token')) return
      const result = res.data.data as AiTaskDetail
      if (result?.id !== id || result.status !== 'CANCELLED' || result.taskType !== type) {
        throw new Error('任务状态已变化，请刷新后查看')
      }
      for (const listener of listeners) listener(result)
      ElMessage.success('任务已取消')
    } catch (error) {
      if (!disposed && token === readStorage('token')) ElMessage.error(getErrorMessage(error, '取消任务失败'))
    } finally {
      cancellingId.value = null
    }
  }
  return { cancellingId, cancelGeneration, waitForGeneration }
}
