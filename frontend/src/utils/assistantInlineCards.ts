export type InlineToolCardKey = 'resources' | 'materials' | 'checkin' | 'analytics' | 'nav'

export const INLINE_TOOL_CARD_KEYS: readonly InlineToolCardKey[] = [
  'resources',
  'materials',
  'checkin',
  'analytics',
  'nav'
]

export const INLINE_CARD_MARKER_REGEX = /\[\[\s*card\s*:\s*(resources|materials|checkin|analytics|nav)\s*\]\]/gi
export const ACTION_UI_BLOCK_REGEX = /```ui:action\s*\r?\n[\s\S]*?```/gi

/**
 * 提取正文中模型已显式声明的内联工具卡片插槽（去重保序），供底部兜底区排除重复渲染。
 */
export const extractInlineCardKeys = (text?: string | null): InlineToolCardKey[] => {
  if (!text) return []
  const seen = new Set<InlineToolCardKey>()
  const regex = new RegExp(INLINE_CARD_MARKER_REGEX.source, 'gi')
  let match: RegExpExecArray | null
  while ((match = regex.exec(text)) !== null) {
    const key = match[1].toLowerCase() as InlineToolCardKey
    seen.add(key)
  }
  return Array.from(seen)
}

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
