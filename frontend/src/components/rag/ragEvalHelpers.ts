import type { MaterialPageItem } from '@/api/modules/material'
import type { RagEvalSampleForm } from '@/api/modules/ragEval'

export interface MaterialSegment {
  id: number
  segmentNo?: number
  pageNo?: number
  sectionTitle?: string
  contentText?: string
}

export interface MaterialDetail {
  id: number
  title: string
  segments?: MaterialSegment[]
}

export interface RagSampleDraft {
  queryText: string
  answerable?: boolean
  expectedSegmentIdsText: string
  expectedPageNosText: string
  expectedKeywords: string
  tag: string
  difficulty: number
  note: string
}

export const BATCH_SAMPLE_PLACEHOLDER = `[
  {
    "queryText": "细胞膜的主要成分是什么？",
    "expectedSegmentIds": [12, 13],
    "expectedPageNos": [18],
    "tag": "概念",
    "difficulty": 2,
    "expectedKeywords": "脂质,蛋白质"
  }
]`

export const formatMetric = (value?: number) => {
  if (typeof value !== 'number') {
    return '--'
  }
  return `${(value * 100).toFixed(1)}%`
}

export const formatMetricAtK = (value: number | undefined, k: number, retrievalLimit?: number) =>
  (retrievalLimit || 0) < k ? '—' : formatMetric(value)

export const formatLatency = (value?: number) => {
  if (typeof value !== 'number') {
    return '--'
  }
  return `${Math.round(value)} ms`
}

export const formatRunStatus = (value?: string) => {
  switch ((value || '').toUpperCase()) {
    case 'SUCCESS':
      return '成功'
    case 'PARTIAL_FAILED':
      return '部分失败'
    case 'FAILED':
      return '失败'
    case 'RUNNING':
      return '运行中'
    default:
      return value || '未知'
  }
}

export const formatNumberList = (values?: number[]) => {
  if (!values || !values.length) {
    return '--'
  }
  return values.join(', ')
}

export const formatEmbeddingProgress = (row: MaterialPageItem) => {
  const embedded = Number(row.embeddedSegmentCount || 0)
  const total = Number(row.totalSegmentCount || 0)
  if (total > 0) {
    return `Embedding ${embedded}/${total}`
  }
  return row.parseStatus || '未解析'
}

export const parseNumberList = (text: string) => {
  if (!text.trim()) {
    return []
  }
  const values = text
    .split(/[,，\s]+/)
    .map((item) => Number(item.trim()))
    .filter((item) => Number.isInteger(item) && item > 0)
  return Array.from(new Set(values))
}

export const buildSampleFormPayload = (
  form: RagSampleDraft
): { payload: RagEvalSampleForm; error?: undefined } | { payload?: undefined; error: string } => {
  const queryText = form.queryText.trim()
  const answerable = form.answerable !== false
  const expectedSegmentIds = answerable ? parseNumberList(form.expectedSegmentIdsText) : []
  const expectedPageNos = answerable ? parseNumberList(form.expectedPageNosText) : []
  if (!queryText) {
    return { error: '请填写检索问题' }
  }
  if (answerable && !expectedSegmentIds.length && !expectedPageNos.length) {
    return { error: '有答案样本请至少填写标准相关段落 ID 或标准相关页码' }
  }
  return {
    payload: {
      queryText,
      answerable,
      expectedSegmentIds,
      expectedPageNos,
      expectedKeywords: form.expectedKeywords.trim() || undefined,
      tag: form.tag.trim() || undefined,
      difficulty: form.difficulty,
      sourceType: 'HUMAN',
      note: form.note.trim() || undefined
    }
  }
}
