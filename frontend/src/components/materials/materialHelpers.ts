import type { RetrievalPreviewPayload, RetrievalPreviewSegment } from '@/api/modules/ai'
import type { MaterialPageItem } from '@/api/modules/material'

export interface MaterialDetail extends MaterialPageItem {
  resourceId?: number | null
  documentUrl?: string | null
  contentText?: string | null
  segments?: { id: number; segmentNo?: number; pageNo?: number; sectionTitle?: string; contentText?: string }[]
}

export interface MaterialRow extends MaterialPageItem {
  tagList: string[]
}

export const MATERIAL_TYPES = [
  { value: 'PDF', label: 'PDF' },
  { value: 'PPTX', label: 'PPTX 课件' },
  { value: 'DOCX', label: 'Word' },
  { value: 'MARKDOWN', label: 'Markdown' },
  { value: 'WEB', label: '网页文章' },
  { value: 'IMAGE', label: '图片 OCR' },
  { value: 'TXT', label: 'TXT 文件' },
  { value: 'TEXT', label: '纯文本' },
  { value: 'FILE', label: '其他格式' }
] as const

export const getTags = (value?: string) =>
  Array.from(
    new Set(
      (value || '')
        .split(/[,，、;；|\n]+/)
        .map((tag) => tag.trim())
        .filter(Boolean)
    )
  )

export const formatSummaryStatus = (value?: string) =>
  ({
    SUCCESS: '已生成',
    PENDING: '还没有',
    PROCESSING: '生成中',
    RUNNING: '生成中',
    FAILED: '生成失败'
  })[String(value || '').toUpperCase()] || '还没有'

export const isProcessingMaterial = (row: MaterialPageItem) =>
  row.parseStatus === 'PROCESSING' || row.summaryStatus === 'RUNNING' || row.embeddingStatus === 'RUNNING'

export const getProcessingText = (row: MaterialPageItem) => {
  if (row.parseStatus === 'PROCESSING') return '解析中…'
  if (row.summaryStatus === 'RUNNING') return '总结生成中…'
  if (row.embeddingStatus === 'RUNNING') return '向量生成中…'
  return '处理中…'
}

export const formatScore = (value?: number | null) => (typeof value === 'number' ? value.toFixed(3) : '--')

export const formatRetrievalMode = (result: RetrievalPreviewPayload) =>
  result.degraded || result.retrievalMode === 'TEXT' ? '文本检索' : '向量检索 + 词面重排'

/** 文本检索没有向量分，只展示词面匹配度；向量检索同时展示综合、向量和词面三项得分。 */
export const formatSegmentScores = (segment: RetrievalPreviewSegment) =>
  segment.semanticScore === null || segment.semanticScore === undefined
    ? `文本匹配度 ${formatScore(segment.lexicalScore)}`
    : `综合 ${formatScore(segment.score)} · 向量 ${formatScore(segment.semanticScore)} · 词面 ${formatScore(segment.lexicalScore)}`

export const formatEmbeddingStatus = (value?: string) => {
  switch ((value || '').toUpperCase()) {
    case 'SUCCESS':
      return '已完成'
    case 'RUNNING':
      return '生成中'
    case 'PARTIAL':
      return '部分完成'
    case 'PARTIAL_FAILED':
      return '部分失败'
    case 'FAILED':
      return '失败'
    case 'PARSING':
      return '解析中'
    case 'PARSE_FAILED':
      return '解析失败'
    case 'PENDING':
      return '未生成'
    case 'NOT_READY':
    default:
      return '待解析'
  }
}

export const formatEmbeddingProgress = (row: MaterialPageItem) => {
  const embedded = Number(row.embeddedSegmentCount || 0)
  const total = Number(row.totalSegmentCount || 0)
  if (total > 0) return `${embedded} / ${total} 个片段`
  const parseStatus = String(row.parseStatus || '').toUpperCase()
  if (parseStatus === 'PROCESSING') return '解析完成后可以生成'
  if (parseStatus === 'FAILED') return '解析失败，无法生成'
  if (parseStatus === 'SUCCESS') return '没有片段'
  return '先解析资料'
}

export const shouldRegenerateEmbedding = (row: MaterialPageItem) =>
  Number(row.embeddedSegmentCount || 0) > 0 ||
  ['SUCCESS', 'PARTIAL', 'PARTIAL_FAILED', 'FAILED'].includes(String(row.embeddingStatus || '').toUpperCase())

export const getEmbeddingActionLabel = (row: MaterialPageItem) =>
  shouldRegenerateEmbedding(row) ? '重新生成向量' : '生成向量'

export const formatChunking = (material: MaterialPageItem) =>
  material.chunkStrategy === 'CHAR_WINDOW_V2'
    ? `每段 ${material.chunkSize} 字符，重叠 ${material.chunkOverlap} 字符`
    : material.chunkStrategy === 'ORIGINAL_CONTEXT'
      ? '按原文段落'
      : '未记录'
