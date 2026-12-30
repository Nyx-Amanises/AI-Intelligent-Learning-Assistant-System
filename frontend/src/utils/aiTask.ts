import { waitAiTaskApi, type AiTaskDetail } from '@/api/modules/ai'

const TERMINAL_STATUSES = new Set(['SUCCESS', 'FAILED', 'CANCELLED'])

export const normalizeAiTaskStatus = (status?: string) => (status || '').trim().toUpperCase()

export const isAiTaskTerminal = (status?: string) => TERMINAL_STATUSES.has(normalizeAiTaskStatus(status))

export const isAiTaskSuccess = (status?: string) => normalizeAiTaskStatus(status) === 'SUCCESS'

type TaskState = Pick<AiTaskDetail, 'taskType' | 'status'>

export const canCancelAiTask = ({ taskType, status }: TaskState) => {
  if (taskType === 'PDF_OCR') return false
  if (status === 'PENDING') return true
  return status === 'RUNNING' && (taskType === 'SUMMARY' || taskType === 'QUESTION_GENERATE')
}

export const canDeleteAiTask = (task: TaskState) => isAiTaskTerminal(task.status) || canCancelAiTask(task)

export const parseAiTaskResult = <T>(task?: Pick<AiTaskDetail, 'resultJson'> | null): T | null => {
  if (!task?.resultJson) {
    return null
  }
  return JSON.parse(task.resultJson) as T
}

export const waitForAiTask = async (taskId: number, timeoutMs = 20000, signal?: AbortSignal) => {
  const res = signal ? await waitAiTaskApi(taskId, timeoutMs, signal) : await waitAiTaskApi(taskId, timeoutMs)
  return res.data.data as AiTaskDetail
}

const sleep = (ms: number) => new Promise<void>((resolve) => window.setTimeout(resolve, ms))

/**
 * 一直等到任务进入终态（成功/失败/取消）。
 *
 * 后端单次长轮询有时长上限，评分、总结等慢任务可能需要多轮；期间偶发的网络错误会自动重试，
 * 连续失败三次才向调用方抛出。`shouldStop` 返回 true 时提前结束并返回最近一次拿到的任务。
 */
export const waitForAiTaskUntilTerminal = async (
  taskId: number,
  options: { shouldStop?: () => boolean; onProgress?: (task: AiTaskDetail) => void; timeoutMs?: number; signal?: AbortSignal } = {}
) => {
  const { shouldStop = () => false, onProgress, timeoutMs, signal } = options
  let latest: AiTaskDetail | null = null
  let failures = 0
  while (!shouldStop() && !signal?.aborted) {
    try {
      latest = await waitForAiTask(taskId, timeoutMs, signal)
      if (signal?.aborted || shouldStop()) return null
      failures = 0
      onProgress?.(latest)
      if (isAiTaskTerminal(latest.status)) {
        return latest
      }
    } catch (error) {
      if (signal?.aborted || shouldStop()) return null
      failures += 1
      if (failures >= 3) {
        throw error
      }
      await sleep(3000)
    }
  }
  return latest
}
