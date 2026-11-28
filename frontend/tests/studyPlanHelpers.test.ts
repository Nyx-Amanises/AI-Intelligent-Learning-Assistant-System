import { describe, expect, it } from 'vitest'
import {
  formatPlanStatus,
  formatShortMonthDay,
  formatTaskActionLabel,
  formatTaskTypeLabel,
  formatTaskTypeTone,
  formatWeekdayShort,
  parseFocusKnowledgePoints
} from '@/components/plan/studyPlanHelpers'

describe('studyPlanHelpers', () => {
  it('formats task types, action labels, tones, and plan status', () => {
    expect(formatTaskTypeLabel('READ_CHAPTER')).toBe('章节精读')
    expect(formatTaskActionLabel('WRONG_REVIEW')).toBe('去复盘')
    expect(formatTaskTypeTone('TOPIC_QUIZ')).toBe('warning')
    expect(formatPlanStatus('ACTIVE')).toBe('进行中')
    expect(formatPlanStatus('COMPLETED')).toBe('已完成')
  })

  it('formats dates and parses deduplicated focus knowledge points', () => {
    expect(formatShortMonthDay('2026-11-28')).toBe('11月28日')
    expect(formatWeekdayShort('2026-11-28')).toBe('周六')
    expect(parseFocusKnowledgePoints(' 树，图、树; 动态规划 \n 贪心 ')).toEqual(['树', '图', '动态规划', '贪心'])
  })
})
