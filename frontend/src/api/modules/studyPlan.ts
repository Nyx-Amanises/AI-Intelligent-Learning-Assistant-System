import http from '@/api/http'

export type StudyPlanTaskType = 'READ_CHAPTER' | 'WRONG_REVIEW' | 'FLASHCARD_REVIEW' | 'TOPIC_QUIZ' | 'SUMMARY_REVIEW'

export type StudyPlanTaskStatus = 'PENDING' | 'COMPLETED' | 'SKIPPED'
export type StudyPlanStatus = 'ACTIVE' | 'COMPLETED' | 'ARCHIVED'

export interface StudyPlanTaskItem {
  id: number
  planId: number
  weekNo: number
  planDate: string
  sortOrder: number
  taskType: StudyPlanTaskType
  title: string
  detail?: string | null
  estimatedMinutes: number
  materialId?: number | null
  knowledgePoint?: string | null
  targetRoute?: string | null
  status: StudyPlanTaskStatus
  completedAt?: string | null
}

export interface StudyPlanDayItem {
  date: string
  weekNo: number
  totalTasks: number
  completedTasks: number
  totalMinutes: number
  checkedIn: boolean
  tasks: StudyPlanTaskItem[]
}

export interface StudyPlanWeekItem {
  weekNo: number
  theme: string
  startDate: string
  endDate: string
  totalTasks: number
  completedTasks: number
  days: StudyPlanDayItem[]
}

export interface StudyPlanSummary {
  id: number
  title: string
  goalDescription?: string | null
  materialId?: number | null
  materialTitle?: string | null
  startDate: string
  targetExamDate: string
  daysRemaining: number
  dailyMinutes: number
  generationMode: 'LIVE' | 'MOCK' | 'UNKNOWN'
  strategySummary?: string | null
  status: StudyPlanStatus
  totalTasks: number
  completedTasks: number
  progressPercent: number
  createdAt?: string
}

export interface StudyPlanDetail {
  plan: StudyPlanSummary
  todayTasks: StudyPlanTaskItem[]
  weeks: StudyPlanWeekItem[]
}

export interface StudyPlanCalendarDay {
  date: string
  plannedCount: number
  completedCount: number
  checkedIn: boolean
}

export interface StudyPlanTodayOverview {
  activePlan: StudyPlanSummary | null
  todayTotalTasks: number
  todayCompletedTasks: number
  todayEstimatedMinutes: number
  streakDays: number
  todayTasks: StudyPlanTaskItem[]
  calendarDays: StudyPlanCalendarDay[]
}

export interface StudyPlanGeneratePayload {
  title?: string
  materialId?: number
  targetExamDate: string
  dailyMinutes?: number
  goalDescription?: string
  focusKnowledgePoints?: string[]
}

interface StudyPlanResponse<T> {
  code: number
  message: string
  data: T
}

export const generateStudyPlanApi = (data: StudyPlanGeneratePayload) =>
  http.post<StudyPlanResponse<StudyPlanDetail>>('/study-plan/generate', data, { timeout: 60000 })

export const listStudyPlansApi = () => http.get<StudyPlanResponse<StudyPlanSummary[]>>('/study-plan/list')

export const getStudyPlanDetailApi = (planId: number) =>
  http.get<StudyPlanResponse<StudyPlanDetail>>(`/study-plan/${planId}`)

export const getStudyPlanTodayApi = (params?: { startDate?: string; endDate?: string }) =>
  http.get<StudyPlanResponse<StudyPlanTodayOverview>>('/study-plan/today', { params })

export const updateStudyPlanTaskStatusApi = (taskId: number, status: StudyPlanTaskStatus) =>
  http.put<StudyPlanResponse<StudyPlanTaskItem>>(`/study-plan/tasks/${taskId}/status`, { status })

export const deleteStudyPlanApi = (planId: number) => http.delete(`/study-plan/${planId}`)
