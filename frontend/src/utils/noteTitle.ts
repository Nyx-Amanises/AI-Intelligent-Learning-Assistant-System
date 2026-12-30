/** 标题、目录和搜索结果保持纯文本；无需为列表加载 KaTeX 或 Markdown 渲染器。 */
export function readableFormula(value: string) {
  return value
    .replace(/\\frac\s*\{([^{}]+)\}\s*\{([^{}]+)\}/g, '($1)/($2)')
    .replace(/\\sqrt\s*\{([^{}]+)\}/g, '√($1)')
    .replace(/\\(?:left|right|displaystyle)\b/g, '')
    .replace(/\\(?:mathrm|mathbf|mathit|text|operatorname)\{([^{}]*)\}/g, '$1')
    .replace(/\\(?:cdot|times)\b/g, '×')
    .replace(/\\(?:leq?|geq?|neq|to|infty|Theta|Omega|theta|pi|sum)\b/g, match => ({
      le: '≤', leq: '≤', ge: '≥', geq: '≥', neq: '≠', to: '→', infty: '∞',
      Theta: 'Θ', Omega: 'Ω', theta: 'θ', pi: 'π', sum: '∑'
    })[match.slice(1)] || match)
    .replace(/\\[,;:! ]/g, ' ')
    .replace(/([a-zA-Z0-9)])\\(log|ln|sin|cos|tan|exp)\b/g, '$1 $2')
    .replace(/\\([a-zA-Z]+)/g, '$1')
    .replace(/([_^])\{([^{}]+)\}/g, '$1($2)')
    .replace(/\s+/g, ' ')
    .trim()
}

export function noteDisplayTitle(title?: string | null) {
  return (title || '')
    .replace(/\$\$([^$]+)\$\$|\\\((.+?)\\\)|\\\[(.+?)\\\]|\$(?!\s)([^$\n]*?\S)\$/g,
      (raw, block, inline, display, single) =>
        single && /^\d/.test(single) && /\s/.test(single) && !/[\\=+^*/]/.test(single)
          ? raw : readableFormula(block || inline || display || single))
    .replace(/\*\*([^*]+)\*\*|`([^`]+)`|~~([^~]+)~~/g, (_, bold, code, strike) => bold || code || strike)
    .trim()
}
