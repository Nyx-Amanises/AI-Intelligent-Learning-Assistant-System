export interface SelectedReadingText {
  text: string
  title: string
  page?: number
  sourceId?: string
  sourceType?: string
}

export function selectionQuestionPrompt(selection: SelectedReadingText): string {
  const title = selection.title.trim().slice(0, 200) || '当前页面'
  const page = selection.page ? `，第 ${selection.page} 页` : ''
  const id = /^\d+$/.test(selection.sourceId || '') ? selection.sourceId : undefined
  const source = id && selection.sourceType === 'material' ? `（资料 ID：${id}）` : ''
  const excerpt = selection.text.trim().slice(0, 3000)
  const truncated = selection.text.trim().length > 3000 ? '\n（选文较长，此处引用前 3000 字。）' : ''
  return `请解释下面选文的含义和关键概念，必要时举例说明。\n来源：《${title}》${page}${source}\n\n引用原文：\n${excerpt}${truncated}`
}
