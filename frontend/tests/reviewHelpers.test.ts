import { describe, expect, it } from 'vitest'
import {
  buildRatingOptions,
  formatIntervalDays,
  formatNextReviewBadge,
  formatReviewSourceType,
  previewNextIntervalLabel
} from '@/components/review/reviewHelpers'

describe('reviewHelpers', () => {
  it('previews SM-2 interval labels across all 4 rating levels', () => {
    const newCard = { intervalDays: 0, repetitions: 0, easeFactor: 2.5 }
    expect(previewNextIntervalLabel(newCard, 1)).toBe('10 分钟后')
    expect(previewNextIntervalLabel(newCard, 2)).toBe('1 天后')
    expect(previewNextIntervalLabel(newCard, 3)).toBe('1 天后')
    expect(previewNextIntervalLabel(newCard, 4)).toBe('4 天后')

    const secondReviewCard = { intervalDays: 6, repetitions: 2, easeFactor: 2.5 }
    expect(previewNextIntervalLabel(secondReviewCard, 3)).toBe('15 天后')
    expect(previewNextIntervalLabel(secondReviewCard, 4)).toBe('20 天后')

    const options = buildRatingOptions(newCard)
    expect(options).toHaveLength(4)
    expect(options.map((o) => o.label)).toEqual(['重来', '困难', '一般', '简单'])
  })

  it('formats source types, interval lengths, and due badges', () => {
    expect(formatReviewSourceType('WRONG_QUESTION')).toBe('错题巩固')
    expect(formatReviewSourceType('SUMMARY')).toBe('总结闪卡')
    expect(formatReviewSourceType('NOTE')).toBe('笔记闪卡')
    expect(formatIntervalDays(0)).toBe('当天')
    expect(formatIntervalDays(30)).toBe('1 个月后')
    expect(formatNextReviewBadge({ dueNow: true, nextReviewAt: new Date().toISOString(), status: 'ACTIVE' })).toBe(
      '现在复习'
    )
    expect(formatNextReviewBadge({ dueNow: false, nextReviewAt: new Date().toISOString(), status: 'MASTERED' })).toBe(
      '长期掌握'
    )
  })
})
