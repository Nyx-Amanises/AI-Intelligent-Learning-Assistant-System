/**
 * 浏览器端安全导出 Markdown 文件（自动清理文件名与 ObjectURL）。
 */
export const downloadMarkdownFile = (filename: string, content: string) => {
  const safeName = (filename || 'export')
    .replace(/[\\/:*?"<>|\r\n]+/g, '_')
    .trim()
    .slice(0, 80)
  const finalName = safeName.toLowerCase().endsWith('.md') ? safeName : `${safeName || 'export'}.md`
  const blob = new Blob([content], { type: 'text/markdown;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  try {
    const link = document.createElement('a')
    link.href = url
    link.download = finalName
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
  } finally {
    window.setTimeout(() => URL.revokeObjectURL(url), 1000)
  }
}
