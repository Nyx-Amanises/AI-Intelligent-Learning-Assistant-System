import http from '@/api/http'

export interface DailyCheckinDay {
  date: string
  checkedIn: boolean
  today: boolean
  moodTag?: string | null
  studyNote?: string | null
}

export interface DailyCheckinOverview {
  today: string
  checkedInToday: boolean
  todayCheckinTime?: string | null
  todayMoodTag?: string | null
  todayStudyNote?: string | null
  currentStreak: number
  longestStreak: number
  totalDays: number
  milestoneLabel: string
  recentDays: DailyCheckinDay[]
  checkinDays?: DailyCheckinDay[]
}

export interface DailyCheckinPayload {
  moodTag?: string
  studyNote?: string
}

interface ApiEnvelope<T> {
  code: number
  message: string
  data: T
}

export const getDailyCheckinOverviewApi = () => http.get<ApiEnvelope<DailyCheckinOverview>>('/checkin/overview')

export const submitDailyCheckinApi = (data?: DailyCheckinPayload) =>
  http.post<ApiEnvelope<DailyCheckinOverview>>('/checkin/today', data || {})
