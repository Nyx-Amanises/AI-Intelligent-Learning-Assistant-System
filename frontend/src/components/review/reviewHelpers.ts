import type { ReviewCardItem, ReviewRating, ReviewSourceType } from '@/api/modules/review'

export interface RatingOption {
  quality: ReviewRating
  label: string
  shortcut: string
  tone: 'danger' | 'warning' | 'brand' | 'success'
  hint: string
}

export const SOURCE_TYPE_LABELS: Record<ReviewSourceType, string> = {
  WRONG_QUESTION: '错题巩固',
  KNOWLEDGE_POINT: '薄弱知识点',
  SUMMARY: '总结闪卡',
  NOTE: '笔记闪卡',
  MANUAL: '自定义闪卡'
}

export const REVIEW_STATUS_LABELS: Record<string, string> = {
  ACTIVE: '复习中',
  MASTERED: '已掌握',
  SUSPENDED: '已暂停'
}

export const formatReviewSourceType = (sourceType?: string) =>
  SOURCE_TYPE_LABELS[sourceType as ReviewSourceType] || '记忆卡片'

export const formatReviewStatus = (status?: string) => REVIEW_STATUS_LABELS[status || ''] || '复习中'

/**
 * 估算选择 1-4 档评分后的下次复习间隔文案（与后端 Sm2Scheduler 对齐，用于按钮下方即时预览）。
 */
export const previewNextIntervalLabel = (
  card: Pick<ReviewCardItem, 'intervalDays' | 'repetitions' | 'easeFactor'>,
  quality: ReviewRating
): string => {
  const prevInterval = Math.max(0, Number(card.intervalDays || 0))
  const prevReps = Math.max(0, Number(card.repetitions || 0))
  const currentEf = Math.max(1.3, Math.min(3.2, Number(card.easeFactor || 2.5)))
  const sm2Quality = quality === 1 ? 1 : quality === 2 ? 3 : quality === 3 ? 4 : 5
  const nextEf = Math.max(1.3, Math.min(3.2, currentEf + (0.1 - (5 - sm2Quality) * (0.08 + (5 - sm2Quality) * 0.02))))

  if (quality === 1) return '10 分钟后'
  if (quality === 2) {
    const days = prevInterval <= 0 ? 1 : Math.min(180, Math.max(1, Math.round(prevInterval * 1.2)))
    return formatIntervalDays(days)
  }
  if (quality === 3) {
    const nextReps = prevReps + 1
    const days =
      nextReps === 1
        ? 1
        : nextReps === 2
          ? 6
          : Math.min(180, Math.max(Math.max(1, prevInterval) + 1, Math.round(Math.max(1, prevInterval) * nextEf)))
    return formatIntervalDays(days)
  }
  const nextReps = prevReps + 1
  const days =
    nextReps === 1
      ? 4
      : nextReps === 2
        ? 10
        : Math.min(180, Math.max(Math.max(2, prevInterval) + 2, Math.round(Math.max(2, prevInterval) * nextEf * 1.3)))
  return formatIntervalDays(days)
}

export const formatIntervalDays = (days?: number | null): string => {
  const value = Number(days || 0)
  if (value <= 0) return '当天'
  if (value === 1) return '1 天后'
  if (value < 30) return `${value} 天后`
  const months = (value / 30).toFixed(value % 30 === 0 ? 0 : 1)
  return `${months} 个月后`
}

export const formatNextReviewBadge = (card: Pick<ReviewCardItem, 'dueNow' | 'nextReviewAt' | 'status'>): string => {
  if (card.status === 'SUSPENDED') return '已暂停'
  if (card.status === 'MASTERED') return '长期掌握'
  if (card.dueNow) return '现在复习'
  const diffMs = new Date(card.nextReviewAt).getTime() - Date.now()
  if (!Number.isFinite(diffMs) || diffMs <= 0) return '现在复习'
  const hours = Math.ceil(diffMs / 3600000)
  if (hours < 24) return `${hours} 小时后`
  const days = Math.ceil(hours / 24)
  return `${days} 天后`
}

export const buildRatingOptions = (
  card: Pick<ReviewCardItem, 'intervalDays' | 'repetitions' | 'easeFactor'>
): RatingOption[] => [
  { quality: 1, label: '重来', shortcut: '1', tone: 'danger', hint: previewNextIntervalLabel(card, 1) },
  { quality: 2, label: '困难', shortcut: '2', tone: 'warning', hint: previewNextIntervalLabel(card, 2) },
  { quality: 3, label: '一般', shortcut: '3', tone: 'brand', hint: previewNextIntervalLabel(card, 3) },
  { quality: 4, label: '简单', shortcut: '4', tone: 'success', hint: previewNextIntervalLabel(card, 4) }
]
