import MarkdownIt, { type Token } from 'markdown-it'
import type { JSONContent } from '@tiptap/core'
import type { PersonalNote } from '@/api/modules/note'
import { registerMathPlugin } from './markdownMath'
import { stripInlineCardMarkers } from './assistantInlineCards'
import { noteDisplayTitle, readableFormula } from './noteTitle'
import { readNoteDocument } from './noteDocument'

const md = new MarkdownIt({ html: false, linkify: false })
registerMathPlugin(md)

const text = (value: unknown) => typeof value === 'string' ? value.trim() : ''
const textNode = (value: string): JSONContent => ({ type: 'text', text: value })
const paragraph = (content: JSONContent[]): JSONContent => ({ type: 'paragraph', content })
const formula = (token: Token): JSONContent => ({
  type: 'formula', attrs: { tex: token.content, display: token.type === 'math_display' }
})

// 助手动作和交互状态不随笔记保存。只提取卡片中明确支持的文字，不能把原始 JSON 当成正文。
function cardLines(kind: string, source: string): string[] {
  if (kind === 'ui:action') return []
  let card
  try {
    card = JSON.parse(source)
  } catch {
    return []
  }
  if (!card || typeof card !== 'object') return []
  const lines = [text(card.title)]
  if (kind === 'ui:quiz') {
    lines.push(text(card.question))
    if (Array.isArray(card.options)) {
      const options = card.options.map(text)
      options.forEach((option: string, index: number) => {
        if (option) lines.push(/^[A-Z][.、）)]/.test(option) ? option : String.fromCharCode(65 + index) + '. ' + option)
      })
      const answer = Number(card.answerIndex)
      if (card.answerIndex != null && Number.isInteger(answer) && options[answer]) {
        lines.push('参考答案 ' + String.fromCharCode(65 + answer))
      }
    }
    lines.push(text(card.explanation))
  } else if (kind === 'ui:callout') {
    lines.push(text(card.content))
  } else {
    const items = kind === 'ui:steps' ? card.steps : card.items
    if (Array.isArray(items)) {
      for (const item of items) {
        if (!item || typeof item !== 'object') continue
        const progress = Number.isFinite(item.percent) ? item.percent + '%' : ''
        lines.push([text(item.title || item.label), text(item.detail), text(item.duration), progress].filter(Boolean).join(' · '))
      }
    }
  }
  return lines.filter(Boolean)
}

const markTypes: Record<string, string> = { strong: 'bold', em: 'italic', s: 'strike' }
function inlineNodes(tokens: Token[] | null) {
  const nodes: JSONContent[] = []
  const marks: string[] = []
  for (const token of tokens || []) {
    const mark = markTypes[token.type.split('_')[0]]
    if (mark) {
      if (token.nesting > 0) marks.push(mark)
      else marks.pop()
    } else if (token.type === 'hardbreak' || token.type === 'softbreak') {
      nodes.push({ type: 'hardBreak' })
    } else if (token.type === 'math_inline' || token.type === 'math_display') {
      nodes.push(formula(token))
    } else if (token.content) {
      const active = token.type === 'code_inline' ? ['code'] : [...new Set(marks)]
      const node = textNode(token.content)
      if (active.length) node.marks = active.map(type => ({ type }))
      nodes.push(node)
    }
  }
  return nodes
}

const containers: Record<string, string> = {
  paragraph: 'paragraph', heading: 'heading', bullet_list: 'bulletList', ordered_list: 'orderedList',
  list_item: 'listItem', blockquote: 'blockquote', tr: 'paragraph'
}

/** 直接映射到笔记允许的节点，不插入模型返回的 HTML、链接或远程图片。 */
function markdownDocument(source: string): JSONContent {
  const content: JSONContent[] = []
  const stack = [content]
  for (const token of md.parse(source, {})) {
    const parent = stack[stack.length - 1]
    const type = containers[token.type.replace(/_(open|close)$/, '')]
    if (type && token.nesting > 0) {
      const children: JSONContent[] = []
      const node: JSONContent = { type, content: children }
      if (type === 'heading') node.attrs = { level: Math.min(3, Number(token.tag.slice(1))) }
      if (type === 'orderedList') node.attrs = { start: Number(token.attrGet('start')) || 1 }
      parent.push(node)
      stack.push(children)
    } else if (type && token.nesting < 0) {
      if (type === 'listItem' && parent[0]?.type !== 'paragraph') parent.unshift(paragraph([]))
      if (!parent.length && type === 'blockquote') parent.push(paragraph([]))
      stack.pop()
    } else if (token.type === 'inline') {
      parent.push(...inlineNodes(token.children))
    } else if ((token.type === 'th_open' || token.type === 'td_open') && parent.length) {
      // 编辑器不支持表格节点，按行保留单元格，不写入 Markdown 分隔线。
      parent.push(textNode('  |  '))
    } else if (token.type === 'math_display') {
      parent.push(paragraph([formula(token)]))
    } else if (token.type === 'hr') {
      parent.push({ type: 'horizontalRule' })
    } else if (token.type === 'fence' || token.type === 'code_block') {
      const kind = token.info.trim().toLowerCase().split(/\s/)[0]
      if (kind.startsWith('ui:')) {
        for (const line of cardLines(kind, token.content)) {
          parent.push(paragraph(inlineNodes(md.parseInline(line, {})[0].children)))
        }
      } else if (kind === 'mermaid' && token.content.trim()) {
        parent.push({ type: 'diagram', attrs: { code: token.content.trim() } })
      } else if (token.content) {
        parent.push({ type: 'codeBlock', content: [textNode(token.content.trimEnd() || ' ')] })
      }
    }
  }
  return { type: 'doc', content }
}

function plainText(node: JSONContent): string {
  if (node.type === 'formula') return readableFormula(node.attrs?.tex)
  if (node.type === 'diagram') return '流程图'
  if (node.type === 'text') return node.text || ''
  if (node.type === 'hardBreak') return '\n'
  const separator = ['paragraph', 'heading', 'codeBlock'].includes(node.type || '') ? '' : '\n'
  return (node.content || []).map(plainText).join(separator)
}

export function assistantNoteFields(raw: string) {
  const doc = markdownDocument(stripInlineCardMarkers(raw))
  const contentText = plainText(doc).trim()
  if (!contentText) return null
  const first = (doc.content || []).filter(node => node.type !== 'codeBlock' && node.type !== 'diagram')
    .map(plainText).join('\n').split('\n').find(line => line.trim().length >= 4)
  const title = noteDisplayTitle(first) || 'AI 讲解笔记'
  const contentJson = JSON.stringify(doc)
  if (contentJson.length > 200000 || contentText.length > 100000) throw new Error('笔记内容过长，请分段保存')
  readNoteDocument(contentJson)
  return { title: title.length <= 48 ? title : title.slice(0, 48) + '…', contentJson, contentText }
}

// 旧版没有记录 AI 来源。仅转换与旧版标题和逐行序列化结果完全匹配的文档，保留用户手改过的富文本。
export function legacyAssistantNote(note: PersonalNote) {
  if (note.sourceType !== 'GENERAL' || !/```(?:ui:|mermaid)|\$.+?\$|\\\(|\\\[|\*\*/i.test(note.contentText)) return null
  const lines = note.contentText.split(/\r?\n/).map(line => line.trim()).filter(Boolean)
  const title = lines.map(line => line.replace(/^[#>*\-\d.\s]+/, '').trim()).find(line => line.length >= 4) || 'AI 讲解笔记'
  if (note.title !== (title.length <= 48 ? title : title.slice(0, 48) + '…')) return null
  const content = lines.map(line => {
    const match = /^(#{1,3}) (.*)/.exec(line)
    return match ? { type: 'heading', attrs: { level: match[1].length }, content: [textNode(match[2].trim())] }
      : paragraph([textNode(line)])
  })
  if (JSON.stringify({ type: 'doc', content }) !== note.contentJson) return null
  try {
    return assistantNoteFields(note.contentText)
  } catch {
    return null
  }
}
