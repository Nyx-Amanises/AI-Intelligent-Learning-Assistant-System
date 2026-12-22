export type InlineToolCardKey = 'resources' | 'materials' | 'checkin' | 'analytics' | 'nav'

export interface InlineCardTargets {
  keys: InlineToolCardKey[]
  resourceIds: number[]
  materialIds: number[]
}

export const INLINE_TOOL_CARD_KEYS: readonly InlineToolCardKey[] = [
  'resources',
  'materials',
  'checkin',
  'analytics',
  'nav'
]

export const INLINE_CARD_MARKER_REGEX =
  /\[\[\s*card\s*:\s*(?:(resources|materials|checkin|analytics|nav)|(resource|material)\s*:\s*(\d+))\s*\]\]/gi
export const ACTION_UI_BLOCK_REGEX = /```ui:action\s*\r?\n[\s\S]*?```/gi

/**
 * 提取正文中模型已显式声明的内联工具卡片插槽（含整组与单本资源/资料 ID），供底部兜底区排除重复渲染。
 */
export const extractInlineCardTargets = (text?: string | null): InlineCardTargets => {
  if (!text) return { keys: [], resourceIds: [], materialIds: [] }
  const keys = new Set<InlineToolCardKey>()
  const resourceIds = new Set<number>()
  const materialIds = new Set<number>()
  const regex = new RegExp(INLINE_CARD_MARKER_REGEX.source, 'gi')
  let match: RegExpExecArray | null
  while ((match = regex.exec(text)) !== null) {
    if (match[1]) {
      keys.add(match[1].toLowerCase() as InlineToolCardKey)
    } else if (match[2] && match[3]) {
      const id = Number(match[3])
      if (!Number.isSafeInteger(id) || id <= 0) continue
      if (match[2].toLowerCase() === 'resource') resourceIds.add(id)
      else materialIds.add(id)
    }
  }
  return {
    keys: Array.from(keys),
    resourceIds: Array.from(resourceIds),
    materialIds: Array.from(materialIds)
  }
}

/**
 * 提取正文中模型已显式声明的整组内联工具卡片插槽（去重保序）。
 */
export const extractInlineCardKeys = (text?: string | null): InlineToolCardKey[] =>
  extractInlineCardTargets(text).keys

/**
 * 清理纯文本中的内联卡片占位符与动作卡片代码块（用于复制纯文本或写入个人笔记时保持整洁）。
 */
export const stripInlineCardMarkers = (text?: string | null): string => {
  if (!text) return ''
  return text
    .replace(new RegExp(INLINE_CARD_MARKER_REGEX.source, 'gi'), '')
    .replace(new RegExp(ACTION_UI_BLOCK_REGEX.source, 'gi'), '')
    .replace(/\n{3,}/g, '\n\n')
    .trim()
}
