import type { MarkdownIt } from 'markdown-it'

/**
 * 为 markdown-it 注册 LaTeX 数学公式解析规则（行内 `$...$` / `\(...\)`，块级 `$$...$$` / `\[...\]`）。
 * 解析阶段只输出带 `data-math` 的安全占位标签，随后由前端按需懒加载 KaTeX 渲染到 DOM，
 * 避免增大首屏体积或直接注入未校验 HTML。
 */
const isValidInlineDollarSpan = (src: string, start: number, end: number): boolean => {
  if (end <= start + 1) return false
  const inner = src.slice(start + 1, end)
  if (!inner.trim()) return false
  // 开头或结尾为空格时更可能是普通货币符号，而非公式。
  if (/^\s|\s$/.test(inner)) return false
  // 纯数字金额（如 "$5" 或 "$100"）不作为公式。
  if (/^\d+(?:[.,]\d+)?$/.test(inner)) return false
  return true
}

export const registerMathPlugin = (md: MarkdownIt) => {
  // 必须注册在 escape 之前，否则 markdown-it 的 escape 规则会先剥掉 `\(` / `\)` / `\[` / `\]` 中的反斜杠。
  md.inline.ruler.before('escape', 'math_inline', (state, silent) => {
    const src = state.src
    const pos = state.pos
    if (pos >= state.posMax) return false

    // \( ... \)
    if (src.startsWith('\\(', pos)) {
      const end = src.indexOf('\\)', pos + 2)
      if (end < 0) return false
      const content = src.slice(pos + 2, end).trim()
      if (!content) return false
      if (!silent) {
        const token = state.push('math_inline', 'span', 0)
        token.content = content
      }
      state.pos = end + 2
      return true
    }

    // \[ ... \] inline
    if (src.startsWith('\\[', pos)) {
      const end = src.indexOf('\\]', pos + 2)
      if (end < 0) return false
      const content = src.slice(pos + 2, end).trim()
      if (!content) return false
      if (!silent) {
        const token = state.push('math_display', 'div', 0)
        token.content = content
      }
      state.pos = end + 2
      return true
    }

    // $$ ... $$ inline
    if (src.startsWith('$$', pos)) {
      const end = src.indexOf('$$', pos + 2)
      if (end < 0) return false
      const content = src.slice(pos + 2, end).trim()
      if (!content) return false
      if (!silent) {
        const token = state.push('math_display', 'div', 0)
        token.content = content
      }
      state.pos = end + 2
      return true
    }

    // $ ... $ inline
    if (src.charCodeAt(pos) === 0x24 /* $ */) {
      if (pos > 0 && src.charCodeAt(pos - 1) === 0x5c /* \ */) return false
      if (src.charCodeAt(pos + 1) === 0x24) return false
      let end = pos + 1
      while (end < state.posMax) {
        if (src.charCodeAt(end) === 0x5c /* \ */) {
          end += 2
          continue
        }
        if (src.charCodeAt(end) === 0x0a /* \n */) return false
        if (src.charCodeAt(end) === 0x24 /* $ */) {
          // 跳过紧邻双 $$，不误吞块级公式。
          if (src.charCodeAt(end + 1) === 0x24) return false
          // 如果结束符紧跟着数字（如 "$5 和 $10"），更可能是价格文本。
          const nextChar = src.charAt(end + 1)
          if (/\d/.test(nextChar)) return false
          if (!isValidInlineDollarSpan(src, pos, end)) return false
          const content = src.slice(pos + 1, end).trim()
          if (!silent) {
            const token = state.push('math_inline', 'span', 0)
            token.content = content
          }
          state.pos = end + 1
          return true
        }
        end++
      }
    }

    return false
  })

  md.block.ruler.after('fence', 'math_block', (state, startLine, endLine, silent) => {
    const startPos = state.bMarks[startLine] + state.tShift[startLine]
    const maxPos = state.eMarks[startLine]
    const lineText = state.src.slice(startPos, maxPos)

    const isDollar = lineText.trimStart().startsWith('$$')
    const isBracket = lineText.trimStart().startsWith('\\[')
    if (!isDollar && !isBracket) return false

    const openMarker = isDollar ? '$$' : '\\['
    const closeMarker = isDollar ? '$$' : '\\]'
    const trimmed = lineText.trim()

    // 单行块级公式：$$a^2 + b^2 = c^2$$
    if (trimmed.length > openMarker.length + closeMarker.length && trimmed.endsWith(closeMarker)) {
      const content = trimmed.slice(openMarker.length, trimmed.length - closeMarker.length).trim()
      if (!content) return false
      if (!silent) {
        const token = state.push('math_display', 'div', 0)
        token.block = true
        token.content = content
        token.map = [startLine, startLine + 1]
      }
      state.line = startLine + 1
      return true
    }

    let nextLine = startLine + 1
    let found = false
    while (nextLine < endLine) {
      const nextStart = state.bMarks[nextLine] + state.tShift[nextLine]
      const nextMax = state.eMarks[nextLine]
      const nextTrimmed = state.src.slice(nextStart, nextMax).trim()
      if (nextTrimmed.endsWith(closeMarker)) {
        found = true
        break
      }
      nextLine++
    }
    if (!found) return false

    if (!silent) {
      const firstRest = lineText.trim().slice(openMarker.length)
      const lines: string[] = []
      if (firstRest.trim()) lines.push(firstRest)
      for (let i = startLine + 1; i < nextLine; i++) {
        lines.push(state.src.slice(state.bMarks[i], state.eMarks[i]))
      }
      const lastLine = state.src.slice(state.bMarks[nextLine] + state.tShift[nextLine], state.eMarks[nextLine]).trim()
      const lastBefore = lastLine.slice(0, lastLine.length - closeMarker.length)
      if (lastBefore.trim()) lines.push(lastBefore)

      const token = state.push('math_display', 'div', 0)
      token.block = true
      token.content = lines.join('\n').trim()
      token.map = [startLine, nextLine + 1]
    }
    state.line = nextLine + 1
    return true
  })

  md.renderer.rules.math_inline = (tokens, idx) => {
    const tex = tokens[idx].content
    const escaped = md.utils.escapeHtml(tex)
    return `<span class="learning-note__math learning-note__math--inline" data-math="${escaped}" data-display="0">$${escaped}$</span>`
  }

  md.renderer.rules.math_display = (tokens, idx) => {
    const tex = tokens[idx].content
    const escaped = md.utils.escapeHtml(tex)
    return `<div class="learning-note__math learning-note__math--block" data-math="${escaped}" data-display="1">$$${escaped}$$</div>`
  }
}

let katexLoader: Promise<typeof import('katex').default> | null = null

const loadKatex = async () => {
  if (!katexLoader) {
    katexLoader = Promise.all([import('katex'), import('katex/dist/katex.min.css')]).then(([mod]) => mod.default)
  }
  return katexLoader
}

/**
 * 仅在容器内存在 `.learning-note__math` 占位节点时按需懒加载 KaTeX 并原地渲染。
 */
export const renderMathInContainer = async (container: HTMLElement | null) => {
  if (!container) return
  const nodes = Array.from(container.querySelectorAll<HTMLElement>('.learning-note__math[data-math]'))
  if (!nodes.length) return
  try {
    const katex = await loadKatex()
    for (const node of nodes) {
      const tex = node.dataset.math
      if (!tex || node.dataset.mathRendered === tex) continue
      const displayMode = node.dataset.display === '1'
      katex.render(tex, node, {
        displayMode,
        throwOnError: false,
        trust: false,
        strict: 'ignore'
      })
      node.dataset.mathRendered = tex
    }
  } catch {
    // 保持原始 LaTeX 文本兜底，不阻断正文阅读。
  }
}
