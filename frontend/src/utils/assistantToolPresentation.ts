import type { AssistantToolCall } from '@/api/modules/assistant'
import { toTimeValue } from '@/utils/assistantFormat'

const TOOL_LABELS: Record<string, string> = {
  'action.confirm': '核对任务配置',
  'practice.detail': '读取练习作答',
  'practice.list': '查找练习记录',
  'material.list': '查找学习资料',
  'material.search': '搜索学习资料',
  'material.detail': '读取资料信息',
  'material.chapter_outline': '整理资料章节',
  'question_set.list': '查找题集',
  'question_set.detail': '读取题集',
  'rag.retrieve': '检索资料依据',
  'web.search': '联网搜索',
  'note.personal': '个人笔记联动',
  'wrong_question.analyze': '错题本错因分析',
  'study_resource.recommend': '学习资源库推荐',
  'study_resource.action': '导入或收藏公共资源',
  'study_checkin.manage': '每日学习打卡',
  'study_plan.manage': '学习计划联动',
  'learning_analytics.overview': '学习统计与掌握度诊断',
  'app.navigate': '安全页面快捷导航',
  'ui.ask_clarification': '向用户发起求证选择',
  'task.list': '查询学习任务',
  'task.get_status': '查询任务进度',
  'task.submit_summary': '提交总结任务',
  'task.submit_question_generate': '提交出题任务'
}
const STATUS_LABELS: Record<string, string> = {
  SUCCESS: '已完成',
  FAILED: '失败',
  ERROR: '失败',
  RUNNING: '进行中',
  WAITING: '等待中',
  PENDING: '等待中',
  CANCELLED: '已取消',
  CANCELED: '已取消',
  SKIPPED: '已跳过'
}
export const readableToolName = (tool?: string) => TOOL_LABELS[tool || ''] || '执行工具操作'
export const readableToolStatus = (status?: string) => STATUS_LABELS[String(status || '').toUpperCase()] || '状态未知'
export const toolFailed = (tool: AssistantToolCall) =>
  ['FAILED', 'ERROR'].includes(String(tool.status || '').toUpperCase())
export const clipToolText = (text: string, limit = 320) => (text.length <= limit ? text : `${text.slice(0, limit)}…`)

const parseObject = (value?: string): Record<string, unknown> => {
  if (!value || value.length > 200000) return {}
  try {
    const parsed: unknown = JSON.parse(value)
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? (parsed as Record<string, unknown>) : {}
  } catch {
    return {}
  }
}
const readableValue = (value: unknown) => (typeof value === 'string' || typeof value === 'number' ? String(value) : '')
export const toolQueryObject = (tool: AssistantToolCall) => {
  const args = parseObject(tool.toolArgsJson)
  const parts: string[] = []
  for (const [key, label] of [
    ['practiceSessionId', '练习'],
    ['materialId', '资料'],
    ['questionSetId', '题集'],
    ['taskId', '任务']
  ]) {
    const value = readableValue(args[key])
    if (value) parts.push(`${label} #${value}`)
  }
  const query = readableValue(
    args.queryText || args.keyword || args.knowledgePoint || args.materialQuery || args.title || args.query
  )
  if (query) parts.push(`查询：${clipToolText(query, 100)}`)
  return parts.join(' · ')
}
export const toolDuration = (tool: AssistantToolCall) => {
  const start = toTimeValue(tool.startedAt),
    end = toTimeValue(tool.finishedAt)
  if (!start || !end || end < start) return ''
  const ms = end - start
  return ms < 1000 ? `${ms} 毫秒` : `${Math.round(ms / 100) / 10} 秒`
}
export interface ToolPracticeRecord {
  id: number
  label: string
}
export interface ToolEntityLink {
  key: string
  label: string
  actionLabel: string
  to: { path: string; query?: Record<string, string | number> }
}
export const toolEntityLinks = (tool: AssistantToolCall): ToolEntityLink[] => {
  if (String(tool.status || '').toUpperCase() !== 'SUCCESS') return []
  const result = parseObject(tool.toolResultJson)
  const links: ToolEntityLink[] = []

  if (tool.toolName === 'note.personal') {
    const rawNotes = Array.isArray(result.notes) ? result.notes : result.note ? [result.note] : []
    for (const item of rawNotes.slice(0, 6)) {
      if (!item || typeof item !== 'object') continue
      const row = item as Record<string, unknown>
      const id = Number(row.id)
      if (!Number.isSafeInteger(id) || id <= 0) continue
      const title = readableValue(row.title).trim() || `笔记 #${id}`
      links.push({
        key: `note-${id}`,
        label: `笔记 · ${clipToolText(title, 60)}`,
        actionLabel: '打开笔记 →',
        to: { path: '/notes', query: { noteId: id } }
      })
    }
    return links
  }

  if (tool.toolName === 'wrong_question.analyze') {
    const focus = readableValue(result.focusKnowledgePoint).trim()
    links.push({
      key: 'wrong-book',
      label: focus ? `错题本 · 聚焦「${clipToolText(focus, 40)}」` : '前往错题本集中复盘',
      actionLabel: '去错题本 →',
      to: focus ? { path: '/wrong-questions', query: { knowledgePoint: focus } } : { path: '/wrong-questions' }
    })
    const resources = Array.isArray(result.recommendedResources) ? result.recommendedResources : []
    for (const item of resources.slice(0, 4)) {
      if (!item || typeof item !== 'object') continue
      const row = item as Record<string, unknown>
      const id = Number(row.id)
      if (!Number.isSafeInteger(id) || id <= 0) continue
      const title = readableValue(row.title).trim() || `资源 #${id}`
      links.push({
        key: `wq-res-${id}`,
        label: `配套资源 · ${clipToolText(title, 60)}`,
        actionLabel: '查看资源 →',
        to: { path: '/resources', query: { resourceId: id } }
      })
    }
    return links
  }

  if (tool.toolName === 'study_resource.recommend') {
    const resources = Array.isArray(result.resources) ? result.resources : []
    for (const item of resources.slice(0, 6)) {
      if (!item || typeof item !== 'object') continue
      const row = item as Record<string, unknown>
      const id = Number(row.id)
      if (!Number.isSafeInteger(id) || id <= 0) continue
      const title = readableValue(row.title).trim() || `资源 #${id}`
      links.push({
        key: `res-${id}`,
        label: `资源 · ${clipToolText(title, 60)}`,
        actionLabel: '打开资源 →',
        to: { path: '/resources', query: { resourceId: id } }
      })
    }
    return links
  }

  return links
}
export interface ToolExternalLink {
  key: string
  title: string
  url: string
  source?: string
  pageRead?: boolean
}
export interface ToolWebSearchSummary {
  searchedCount: number
  relevantCount: number
  readPages: ToolExternalLink[]
  nativeProvider?: boolean
  queries?: string[]
}
export const toolWebLinks = (tool: AssistantToolCall): ToolExternalLink[] => {
  if (tool.toolName !== 'web.search' || String(tool.status || '').toUpperCase() !== 'SUCCESS') return []
  const result = parseObject(tool.toolResultJson)
  const items = Array.isArray(result.items) ? result.items : []
  const links: ToolExternalLink[] = []
  for (let i = 0; i < Math.min(items.length, 6); i++) {
    const raw = items[i]
    if (!raw || typeof raw !== 'object') continue
    const row = raw as Record<string, unknown>
    const url = readableValue(row.url).trim()
    if (!/^https?:\/\//i.test(url)) continue
    const title = readableValue(row.title).trim() || url
    const source = readableValue(row.source).trim()
    links.push({
      key: `web-${i}-${url}`,
      title: clipToolText(title, 72),
      url,
      source: source || undefined,
      pageRead: Boolean(row.pageRead)
    })
  }
  return links
}
export const summarizeWebSearch = (tools: AssistantToolCall[]): ToolWebSearchSummary | null => {
  const webTools = tools.filter(
    (tool) => tool.toolName === 'web.search' && String(tool.status || '').toUpperCase() === 'SUCCESS'
  )
  if (!webTools.length) return null
  let searchedCount = 0
  let relevantCount = 0
  let nativeProvider = false
  const querySet = new Set<string>()
  const readMap = new Map<string, ToolExternalLink>()
  for (const tool of webTools) {
    const result = parseObject(tool.toolResultJson)
    if (result.provider === 'deepseek_native') {
      nativeProvider = true
    }
    if (Array.isArray(result.queries)) {
      for (const q of result.queries) {
        if (typeof q === 'string' && q.trim()) querySet.add(q.trim())
      }
    }
    const totalCandidates = Number(result.totalCandidates)
    const count = Number(result.count)
    if (Number.isFinite(totalCandidates) && totalCandidates > 0) {
      searchedCount += totalCandidates
    } else if (Array.isArray(result.attempts)) {
      for (const attempt of result.attempts) {
        if (attempt && typeof attempt === 'object') {
          const returned = Number((attempt as Record<string, unknown>).returned)
          if (Number.isFinite(returned) && returned > 0) searchedCount += returned
        }
      }
    }
    if (Number.isFinite(count) && count > 0) {
      relevantCount += count
    }
    for (const link of toolWebLinks(tool)) {
      if (link.pageRead && !readMap.has(link.url)) {
        readMap.set(link.url, link)
      }
    }
  }
  if (!searchedCount && !relevantCount && !querySet.size) return null
  return {
    searchedCount: Math.max(searchedCount, relevantCount),
    relevantCount,
    readPages: [...readMap.values()],
    nativeProvider,
    queries: [...querySet]
  }
}
export const toolPracticeRecords = (tool: AssistantToolCall): ToolPracticeRecord[] => {
  if (String(tool.status || '').toUpperCase() !== 'SUCCESS') return []
  const result = parseObject(tool.toolResultJson)
  const records =
    tool.toolName === 'practice.list' && Array.isArray(result.records)
      ? result.records
      : tool.toolName === 'practice.detail'
        ? [{ ...result, id: result.sessionId || parseObject(tool.toolArgsJson).practiceSessionId }]
        : []
  const seen = new Set<number>()
  return records.slice(0, 20).flatMap((record: unknown) => {
    if (!record || typeof record !== 'object') return []
    const item = record as Record<string, unknown>
    const id = Number(item.id)
    if (!Number.isSafeInteger(id) || id <= 0 || seen.has(id)) return []
    seen.add(id)
    const name = readableValue(item.sessionName).trim()
    return [{ id, label: name ? `${clipToolText(name, 80)} · #${id}` : `练习 #${id}` }]
  })
}
export const toolSummary = (tool: AssistantToolCall) => {
  if (tool.summaryText?.trim()) return clipToolText(tool.summaryText.trim())
  if (toolFailed(tool))
    return tool.errorMessage ? clipToolText(tool.errorMessage) : '操作未完成，可查看错误说明后重试。'
  const result = parseObject(tool.toolResultJson)
  if (Array.isArray(result.records))
    return `找到 ${readableValue(result.total) || result.records.length} 条记录，本次返回 ${result.records.length} 条。`
  if (Array.isArray(result.citations)) return `找到 ${result.citations.length} 条资料依据。`
  if (tool.toolName === 'practice.detail' && result.sessionName) {
    const score =
      result.obtainedScore !== undefined && result.totalScore !== undefined
        ? `，得分 ${result.obtainedScore}/${result.totalScore}`
        : ''
    return clipToolText(`已读取「${readableValue(result.sessionName)}」${score}。`)
  }
  if (String(tool.status || '').toUpperCase() === 'SUCCESS') return '操作已完成，展开详情可查看返回结果。'
  return ['RUNNING', 'WAITING', 'PENDING'].includes(String(tool.status || '').toUpperCase())
    ? '正在处理，请稍候。'
    : '展开详情可查看操作记录。'
}
export interface ClarificationOptionPayload {
  id: string
  label: string
  description?: string | null
  badge?: string | null
}

export interface ClarificationSpecPayload {
  question: string
  description?: string | null
  selectionMode: 'single' | 'multiple'
  allowCustomInput: boolean
  confirmLabel: string
  options: ClarificationOptionPayload[]
}

export const extractClarificationSpec = (tools: AssistantToolCall[]): ClarificationSpecPayload | null => {
  const tool = tools.find((item) => item.toolName === 'ui.ask_clarification')
  if (!tool) return null
  const parsed = parseObject(tool.toolResultJson)
  const question = readableValue(parsed.question).trim()
  const rawOptions = Array.isArray(parsed.options) ? parsed.options : []
  const options: ClarificationOptionPayload[] = rawOptions
    .filter((opt): opt is Record<string, unknown> => Boolean(opt && typeof opt === 'object'))
    .map((opt, index) => ({
      id: readableValue(opt.id).trim() || `opt_${index + 1}`,
      label: readableValue(opt.label).trim(),
      description: readableValue(opt.description).trim() || null,
      badge: readableValue(opt.badge).trim() || null
    }))
    .filter((opt) => Boolean(opt.label))
  if (!question || options.length < 2) return null
  return {
    question,
    description: readableValue(parsed.description).trim() || null,
    selectionMode: String(parsed.selectionMode || '').toLowerCase() === 'multiple' ? 'multiple' : 'single',
    allowCustomInput: parsed.allowCustomInput !== false,
    confirmLabel: readableValue(parsed.confirmLabel).trim() || '确认并继续',
    options
  }
}

export const toolDetailText = (value?: string) => {
  if (!value) return '未记录'
  const limit = 12000
  let text = value
  if (value.length <= 200000) {
    try {
      text = JSON.stringify(JSON.parse(value), null, 2)
    } catch {
      /* 旧工具可能返回普通文本，仍按文本显示。 */
    }
  }
  return text.length > limit ? `${text.slice(0, limit)}\n…（结果较长，显示前 ${limit} 个字符）` : text
}
