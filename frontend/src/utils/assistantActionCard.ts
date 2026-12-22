export type ActionCardType = 'navigate' | 'open_settings' | 'send_prompt' | 'checkin' | 'import_resource' | 'open_login'

export interface ActionCardSpec {
  title: string
  description: string
  icon: string
  buttonLabel: string
  doneLabel: string
  actionType: ActionCardType
  path?: string
  query?: Record<string, string>
  prompt?: string
  resourceId?: number
  followUpPrompt?: string
  followUpLabel?: string
}

interface RouteTarget {
  path: string
  defaultQuery: Record<string, string>
  defaultIcon: string
  defaultTitle: string
}

const ROUTE_ALLOWLIST: Record<string, RouteTarget> = {
  resources: { path: '/resources', defaultQuery: {}, defaultIcon: 'book-open', defaultTitle: '找资料' },
  materials: {
    path: '/materials',
    defaultQuery: { view: 'library' },
    defaultIcon: 'folder',
    defaultTitle: '个人资料库'
  },
  content_hub: { path: '/materials', defaultQuery: {}, defaultIcon: 'folder', defaultTitle: '我的内容' },
  summary: { path: '/summary', defaultQuery: {}, defaultIcon: 'summary', defaultTitle: '学习总结' },
  notes: { path: '/notes', defaultQuery: {}, defaultIcon: 'pencil-line', defaultTitle: '我的笔记' },
  quiz: { path: '/quiz', defaultQuery: {}, defaultIcon: 'quiz', defaultTitle: '题集出题' },
  practice: { path: '/practice', defaultQuery: {}, defaultIcon: 'practice', defaultTitle: '练习记录' },
  wrong_questions: { path: '/wrong-questions', defaultQuery: {}, defaultIcon: 'wrong', defaultTitle: '错题本' },
  analytics: {
    path: '/analytics',
    defaultQuery: { view: 'overview' },
    defaultIcon: 'analytics',
    defaultTitle: '学习统计'
  },
  calendar: {
    path: '/analytics',
    defaultQuery: { view: 'calendar' },
    defaultIcon: 'calendar',
    defaultTitle: '学习日历'
  },
  mastery: { path: '/mastery', defaultQuery: {}, defaultIcon: 'target', defaultTitle: '知识掌握' },
  ai_tasks: { path: '/ai-tasks', defaultQuery: {}, defaultIcon: 'tasks', defaultTitle: '任务中心' },
  profile: {
    path: '/profile',
    defaultQuery: { view: 'preferences' },
    defaultIcon: 'sliders',
    defaultTitle: '学习偏好'
  },
  preferences: {
    path: '/profile',
    defaultQuery: { view: 'preferences' },
    defaultIcon: 'sliders',
    defaultTitle: '学习偏好'
  },
  account: { path: '/profile', defaultQuery: { view: 'account' }, defaultIcon: 'user', defaultTitle: '账户资料' }
}

const PATH_TO_TARGET_KEY = new Map<string, string>([
  ['/resources', 'resources'],
  ['/materials', 'content_hub'],
  ['/summary', 'summary'],
  ['/notes', 'notes'],
  ['/quiz', 'quiz'],
  ['/practice', 'practice'],
  ['/wrong-questions', 'wrong_questions'],
  ['/analytics', 'analytics'],
  ['/mastery', 'mastery'],
  ['/ai-tasks', 'ai_tasks'],
  ['/profile', 'profile']
])

const ALLOWED_QUERY_KEYS = new Set([
  'keyword',
  'knowledgePoint',
  'materialId',
  'taskId',
  'noteId',
  'resourceId',
  'sessionId',
  'view'
])

const ALLOWED_VIEW_VALUES = new Set(['library', 'overview', 'calendar', 'preferences', 'account'])

const ICON_MAP: Record<string, string> = {
  resources: 'book-open',
  book: 'book-open',
  'book-open': 'book-open',
  materials: 'folder',
  folder: 'folder',
  summary: 'summary',
  notes: 'pencil-line',
  note: 'pencil-line',
  pencil: 'pencil-line',
  'pencil-line': 'pencil-line',
  quiz: 'quiz',
  practice: 'practice',
  wrong: 'wrong',
  wrong_questions: 'wrong',
  analytics: 'analytics',
  chart: 'analytics',
  mastery: 'target',
  target: 'target',
  tasks: 'tasks',
  ai_tasks: 'tasks',
  checkin: 'calendar',
  calendar: 'calendar',
  flame: 'flame',
  streak: 'flame',
  settings: 'sliders',
  sliders: 'sliders',
  profile: 'sliders',
  spark: 'spark',
  ai: 'spark',
  user: 'user',
  login: 'user',
  search: 'search',
  send: 'send',
  prompt: 'send',
  message: 'send',
  download: 'download',
  import: 'import',
  import_resource: 'import',
  upload: 'upload',
  check: 'check-circle',
  'check-circle': 'check-circle'
}

const VALID_ACTION_TYPES = new Set<ActionCardType>([
  'navigate',
  'open_settings',
  'send_prompt',
  'checkin',
  'import_resource',
  'open_login'
])

const trimText = (value: unknown, maxLength: number): string => {
  if (typeof value !== 'string') return ''
  return value.trim().slice(0, maxLength)
}

const resolveRouteTarget = (rawTarget: unknown): RouteTarget | null => {
  const raw = trimText(rawTarget, 120)
  if (!raw) return null
  const normalizedKey = raw.toLowerCase().replace(/-/g, '_')
  if (ROUTE_ALLOWLIST[normalizedKey]) return ROUTE_ALLOWLIST[normalizedKey]
  const pathOnly = raw.split('?')[0].split('#')[0]
  const mappedKey = PATH_TO_TARGET_KEY.get(pathOnly)
  return mappedKey ? ROUTE_ALLOWLIST[mappedKey] : null
}

const sanitizeQuery = (rawQuery: unknown, defaults: Record<string, string>): Record<string, string> => {
  const result: Record<string, string> = { ...defaults }
  if (!rawQuery || typeof rawQuery !== 'object' || Array.isArray(rawQuery)) return result
  for (const [key, rawValue] of Object.entries(rawQuery as Record<string, unknown>)) {
    if (!ALLOWED_QUERY_KEYS.has(key)) continue
    if (typeof rawValue !== 'string' && typeof rawValue !== 'number') continue
    const val = String(rawValue).trim().slice(0, 80)
    if (!val) continue
    if (key === 'view' && !ALLOWED_VIEW_VALUES.has(val)) continue
    if (
      (key === 'materialId' || key === 'taskId' || key === 'noteId' || key === 'resourceId' || key === 'sessionId') &&
      !/^[1-9]\d*$/.test(val)
    ) {
      continue
    }
    result[key] = val
  }
  return result
}

const resolveIcon = (rawIcon: unknown, fallback: string): string => {
  const key = trimText(rawIcon, 40).toLowerCase()
  return ICON_MAP[key] || fallback
}

const resolveActionType = (raw: unknown): ActionCardType | null => {
  const normalized = trimText(raw, 40).toLowerCase().replace(/-/g, '_') as ActionCardType
  return VALID_ACTION_TYPES.has(normalized) ? normalized : null
}

/**
 * 校验并标准化模型输出的 `ui:action` 动作卡片 JSON，仅放行白名单动作与安全站内路由。
 */
export const parseActionCardSpec = (data: Record<string, unknown>): ActionCardSpec | null => {
  const actionType = resolveActionType(data.actionType ?? data.type)
  if (!actionType) return null

  const title = trimText(data.title, 48)
  const description = trimText(data.description ?? data.subtitle ?? data.detail, 120)
  const customButtonLabel = trimText(data.buttonLabel ?? data.cta ?? data.label, 20)
  const customDoneLabel = trimText(data.doneLabel, 20)

  if (actionType === 'navigate' || actionType === 'open_settings') {
    const route =
      actionType === 'open_settings' ? ROUTE_ALLOWLIST.preferences : resolveRouteTarget(data.target ?? data.path)
    if (!route) return null
    const finalTitle = title || route.defaultTitle
    if (!finalTitle) return null
    return {
      title: finalTitle,
      description,
      icon: resolveIcon(data.icon, route.defaultIcon),
      buttonLabel: customButtonLabel || (actionType === 'open_settings' ? '去设置' : '前往'),
      doneLabel: customDoneLabel || '已打开',
      actionType,
      path: route.path,
      query: sanitizeQuery(data.query, route.defaultQuery)
    }
  }

  if (actionType === 'send_prompt') {
    const prompt = trimText(data.prompt, 300)
    if (!prompt || !title) return null
    return {
      title,
      description,
      icon: resolveIcon(data.icon, 'spark'),
      buttonLabel: customButtonLabel || '立即执行',
      doneLabel: customDoneLabel || '已发送',
      actionType,
      prompt
    }
  }

  const followUpPrompt = trimText(data.followUpPrompt, 300)
  const followUpLabel = trimText(data.followUpLabel, 20) || '继续问助教'

  if (actionType === 'checkin') {
    return {
      title: title || '每日学习打卡',
      description: description || '记录今日学习进度，延续连续打卡天数',
      icon: resolveIcon(data.icon, 'flame'),
      buttonLabel: customButtonLabel || '立即打卡',
      doneLabel: customDoneLabel || '已打卡',
      actionType,
      ...(followUpPrompt ? { followUpPrompt, followUpLabel } : {})
    }
  }

  if (actionType === 'import_resource') {
    const resourceId = Number(data.resourceId)
    if (!Number.isSafeInteger(resourceId) || resourceId <= 0) return null
    const resolvedIcon = resolveIcon(data.icon, 'import')
    return {
      title: title || `推荐资料 #${resourceId}`,
      description,
      icon: resolvedIcon === 'book-open' ? 'import' : resolvedIcon,
      buttonLabel: customButtonLabel || '导入',
      doneLabel: customDoneLabel || '去阅读',
      actionType,
      resourceId,
      ...(followUpPrompt ? { followUpPrompt, followUpLabel } : {})
    }
  }

  if (actionType === 'open_login') {
    return {
      title: title || '登录账号',
      description: description || '登录后可同步个人资料库、笔记与学习进度',
      icon: resolveIcon(data.icon, 'user'),
      buttonLabel: customButtonLabel || '去登录',
      doneLabel: customDoneLabel || '已打开',
      actionType
    }
  }

  return null
}
