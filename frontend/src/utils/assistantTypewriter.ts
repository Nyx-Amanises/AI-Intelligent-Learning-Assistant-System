import type { AssistantMessage, AssistantToolStep, AssistantToolStepStatus } from '@/api/modules/assistant'

export interface TypewriterQueueOptions {
  /** 每帧吐出一段平滑字符时回调。 */
  onEmit: (chunk: string) => void
  /** 每批最短间隔（毫秒），默认 18ms，呈现类似 DeepSeek/ChatGPT 的自然逐字感。 */
  frameIntervalMs?: number
}

export interface TypewriterQueue {
  push: (text: string) => void
  /** 等待缓冲区内所有字符平滑吐完。 */
  drain: () => Promise<void>
  /** 立即一次性吐出所有残余字符。 */
  flushImmediate: () => void
  /** 立即清空缓冲区并停止定时器（用于停止生成或切换会话）。 */
  cancel: () => void
  readonly pendingLength: number
}

const computeStepSize = (backlog: number): number => {
  if (backlog <= 18) return 1
  if (backlog <= 55) return 2
  if (backlog <= 120) return 4
  if (backlog <= 260) return 8
  return Math.max(10, Math.ceil(backlog / 24))
}

/**
 * 字符级平滑打字机缓冲队列：
 * - 按 Unicode 码点切分（不破坏 emoji / 代理对）
 * - 队列短时逐字输出（1 字/帧），队列积压大时自适应加速追赶，避免长文滞后
 */
export const createTypewriterQueue = (options: TypewriterQueueOptions): TypewriterQueue => {
  const interval = Math.max(0, options.frameIntervalMs ?? 18)
  let buffer: string[] = []
  let timerId: number | null = null
  let rafId: number | null = null
  let lastEmitAt = 0
  let drainResolvers: Array<() => void> = []

  const resolveDrains = () => {
    if (!drainResolvers.length) return
    const list = drainResolvers
    drainResolvers = []
    list.forEach((resolve) => resolve())
  }

  const clearScheduled = () => {
    if (timerId !== null) {
      window.clearTimeout(timerId)
      timerId = null
    }
    if (rafId !== null && typeof window.cancelAnimationFrame === 'function') {
      window.cancelAnimationFrame(rafId)
      rafId = null
    }
  }

  const runTick = () => {
    timerId = null
    rafId = null
    if (!buffer.length) {
      resolveDrains()
      return
    }
    const now = Date.now()
    const elapsed = lastEmitAt > 0 ? now - lastEmitAt : interval
    if (interval > 0 && elapsed < interval) {
      const waitMs = Math.max(4, interval - elapsed)
      timerId = window.setTimeout(runTick, waitMs)
      return
    }
    const step = computeStepSize(buffer.length)
    const chunk = buffer.splice(0, step).join('')
    lastEmitAt = Date.now()
    if (chunk) {
      options.onEmit(chunk)
    }
    if (buffer.length) {
      scheduleNext()
    } else {
      resolveDrains()
    }
  }

  const scheduleNext = () => {
    if (timerId !== null || rafId !== null) return
    if (!buffer.length) {
      resolveDrains()
      return
    }
    if (typeof window !== 'undefined' && typeof window.requestAnimationFrame === 'function') {
      rafId = window.requestAnimationFrame(runTick)
    } else {
      timerId = window.setTimeout(runTick, Math.max(4, interval))
    }
  }

  return {
    push(text: string) {
      if (!text) return
      buffer.push(...Array.from(text))
      scheduleNext()
    },
    drain() {
      if (!buffer.length) return Promise.resolve()
      return new Promise<void>((resolve) => {
        drainResolvers.push(resolve)
        scheduleNext()
      })
    },
    flushImmediate() {
      clearScheduled()
      if (buffer.length) {
        const rest = buffer.join('')
        buffer = []
        options.onEmit(rest)
      }
      resolveDrains()
    },
    cancel() {
      clearScheduled()
      buffer = []
      resolveDrains()
    },
    get pendingLength() {
      return buffer.length
    }
  }
}

export interface ParsedThinkingInfo {
  text: string
  durationMs?: number
}

/**
 * 统一解析助手消息中的思考过程（优先读取实时流字段，其次解析持久化 reasoningJson）。
 */
export const extractMessageThinking = (message: AssistantMessage): ParsedThinkingInfo | null => {
  if (/mock|demo/i.test(message.modelName || '')) return null
  if (message.thinkingText && message.thinkingText.trim()) {
    return {
      text: message.thinkingText,
      durationMs: message.thinkingDurationMs
    }
  }
  if (!message.reasoningJson) {
    return null
  }
  try {
    const parsed = JSON.parse(message.reasoningJson) as {
      thinkingText?: unknown
      thinkingDurationMs?: unknown
      thinkingSource?: unknown
    }
    if (
      parsed?.thinkingSource === 'PROVIDER' &&
      typeof parsed.thinkingText === 'string' &&
      parsed.thinkingText.trim()
    ) {
      return {
        text: parsed.thinkingText.trim(),
        durationMs: typeof parsed.thinkingDurationMs === 'number' ? parsed.thinkingDurationMs : undefined
      }
    }
  } catch {
    // 非 JSON 或无思考字段时忽略
  }
  return null
}

const VALID_STEP_STATUSES = new Set<AssistantToolStepStatus>([
  'RUNNING',
  'SUCCESS',
  'EMPTY',
  'FAILED',
  'WAITING',
  'SKIPPED'
])

/**
 * 统一读取助手消息的执行步骤（优先实时流内存状态，刷新或切会话后回退解析 reasoningJson）。
 */
export const extractMessageToolSteps = (message: AssistantMessage): AssistantToolStep[] => {
  if (message.toolSteps?.length) {
    return message.toolSteps
  }
  if (!message.reasoningJson) {
    return []
  }
  try {
    const parsed = JSON.parse(message.reasoningJson) as { toolSteps?: unknown }
    if (!Array.isArray(parsed?.toolSteps)) {
      return []
    }
    const result: AssistantToolStep[] = []
    for (const raw of parsed.toolSteps) {
      if (!raw || typeof raw !== 'object' || Array.isArray(raw)) continue
      const row = raw as Record<string, unknown>
      const stepId = typeof row.stepId === 'string' ? row.stepId.trim() : ''
      const toolName = typeof row.toolName === 'string' ? row.toolName.trim() : ''
      const label = typeof row.label === 'string' ? row.label.trim() : ''
      if (!stepId || !toolName || !label) continue
      const rawStatus = typeof row.status === 'string' ? row.status.trim().toUpperCase() : 'SUCCESS'
      const status: AssistantToolStepStatus = VALID_STEP_STATUSES.has(rawStatus as AssistantToolStepStatus)
        ? (rawStatus as AssistantToolStepStatus)
        : 'SUCCESS'
      result.push({
        stepId,
        toolName,
        label,
        status,
        detail: typeof row.detail === 'string' ? row.detail : undefined,
        round: typeof row.round === 'number' && Number.isFinite(row.round) ? row.round : undefined
      })
    }
    return result
  } catch {
    return []
  }
}

/**
 * 统一读取助手消息的总耗时（毫秒）。
 */
export const extractMessageTotalDurationMs = (message: AssistantMessage): number | undefined => {
  if (
    typeof message.totalDurationMs === 'number' &&
    Number.isFinite(message.totalDurationMs) &&
    message.totalDurationMs >= 0
  ) {
    return message.totalDurationMs
  }
  if (!message.reasoningJson) {
    return undefined
  }
  try {
    const parsed = JSON.parse(message.reasoningJson) as { totalDurationMs?: unknown }
    if (
      typeof parsed?.totalDurationMs === 'number' &&
      Number.isFinite(parsed.totalDurationMs) &&
      parsed.totalDurationMs >= 0
    ) {
      return parsed.totalDurationMs
    }
  } catch {
    // 非 JSON 或无耗时字段时忽略
  }
  return undefined
}

export const formatDurationText = (ms?: number): string => {
  if (ms === undefined || !Number.isFinite(ms) || ms < 0) return ''
  if (ms < 1000) return '不足 1 秒'
  const seconds = ms / 1000
  return seconds < 10 ? `${seconds.toFixed(1)} 秒` : `${Math.round(seconds)} 秒`
}
