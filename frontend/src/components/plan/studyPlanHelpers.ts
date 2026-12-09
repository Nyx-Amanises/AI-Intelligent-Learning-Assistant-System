import type { StudyPlanStatus, StudyPlanTaskType } from '@/api/modules/studyPlan'

export const TASK_TYPE_META: Record<StudyPlanTaskType, { label: string; actionLabel: string; tone: string }> = {
  READ_CHAPTER: { label: '章节精读', actionLabel: '去阅读', tone: 'blue' },
  WRONG_REVIEW: { label: '错题复盘', actionLabel: '去复盘', tone: 'danger' },
  FLASHCARD_REVIEW: { label: '错题巩固', actionLabel: '去错题本', tone: 'brand' },
  TOPIC_QUIZ: { label: '专项小测', actionLabel: '去做题', tone: 'warning' },
  SUMMARY_REVIEW: { label: '考前总结', actionLabel: '看总结', tone: 'brand' }
}

export const PLAN_STATUS_LABELS: Record<StudyPlanStatus, string> = {
  ACTIVE: '进行中',
  COMPLETED: '已完成',
  ARCHIVED: '已归档'
}

export const formatTaskTypeLabel = (type?: string) => TASK_TYPE_META[type as StudyPlanTaskType]?.label || '学习任务'

export const formatTaskActionLabel = (type?: string) =>
  TASK_TYPE_META[type as StudyPlanTaskType]?.actionLabel || '前往执行'

export const formatTaskTypeTone = (type?: string) => TASK_TYPE_META[type as StudyPlanTaskType]?.tone || 'blue'

export const formatPlanStatus = (status?: string) => PLAN_STATUS_LABELS[status as StudyPlanStatus] || '进行中'

export const localIsoDate = (offsetDays = 0): string => {
  const now = new Date()
  const local = new Date(now.getTime() - now.getTimezoneOffset() * 60000)
  local.setUTCDate(local.getUTCDate() + offsetDays)
  return local.toISOString().slice(0, 10)
}

export const formatShortMonthDay = (isoDate: string): string => {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(isoDate)) return isoDate
  return `${Number(isoDate.slice(5, 7))}月${Number(isoDate.slice(8, 10))}日`
}

export const formatWeekdayShort = (isoDate: string): string => {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(isoDate)) return ''
  const weekdays = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']
  return weekdays[new Date(`${isoDate}T00:00:00Z`).getUTCDay()] ?? ''
}

export const parseFocusKnowledgePoints = (raw: string): string[] =>
  Array.from(
    new Set(
      raw
        .split(/[,，、;；\n]+/)
        .map((item) => item.trim())
        .filter((item) => item.length > 0 && item.length <= 80)
    )
  ).slice(0, 8)
