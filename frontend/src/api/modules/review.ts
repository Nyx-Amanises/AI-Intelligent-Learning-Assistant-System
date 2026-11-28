import http from '@/api/http'

export type ReviewSourceType = 'WRONG_QUESTION' | 'KNOWLEDGE_POINT' | 'SUMMARY' | 'NOTE' | 'MANUAL'
export type ReviewCardStatus = 'ACTIVE' | 'SUSPENDED' | 'MASTERED'
export type ReviewRating = 1 | 2 | 3 | 4

export interface ReviewCardItem {
  id: number
  sourceType: ReviewSourceType
  sourceId?: number | null
  materialId?: number | null
  materialTitle?: string | null
  knowledgePoint?: string | null
  frontText: string
  backText: string
  hintText?: string | null
  easeFactor: number
  intervalDays: number
  repetitions: number
  lapses: number
  lastQuality?: number | null
  lastReviewedAt?: string | null
  nextReviewAt: string
  status: ReviewCardStatus
  dueNow: boolean
  retentionPercent: number
  createdAt?: string
}

export interface ReviewForecastDay {
  date: string
  count: number
}

export interface ReviewTodayOverview {
  dueCount: number
  dueWrongQuestionCount: number
  dueKnowledgePointCount: number
  dueFlashcardCount: number
  reviewedTodayCount: number
  totalActiveCards: number
  masteredCards: number
  streakDays: number
  forecastDays: ReviewForecastDay[]
  dueCards: ReviewCardItem[]
}

export interface ReviewCardPageQuery {
  current?: number
  size?: number
  sourceType?: ReviewSourceType | ''
  status?: 'DUE' | 'ACTIVE' | 'MASTERED' | 'SUSPENDED' | 'ALL'
  keyword?: string
}

export interface ReviewCardPagePayload {
  current: number
  size: number
  total: number
  pages: number
  records: ReviewCardItem[]
}

export interface ReviewCardCreatePayload {
  frontText: string
  backText: string
  hintText?: string
  materialId?: number
  knowledgePoint?: string
}

export interface FlashcardGenerateResult {
  sourceType: ReviewSourceType
  sourceId: number
  generationMode: string
  createdCount: number
  cards: ReviewCardItem[]
}

interface ReviewApiResponse<T> {
  code: number
  message: string
  data: T
}

export const getReviewTodayApi = (limit = 20) =>
  http.get<ReviewApiResponse<ReviewTodayOverview>>('/review/today', { params: { limit } })

export const getReviewCardPageApi = (params: ReviewCardPageQuery = {}) =>
  http.get<ReviewApiResponse<ReviewCardPagePayload>>('/review/cards/page', { params })

export const createReviewCardApi = (data: ReviewCardCreatePayload) =>
  http.post<ReviewApiResponse<ReviewCardItem>>('/review/cards', data)

export const rateReviewCardApi = (cardId: number, quality: ReviewRating) =>
  http.post<ReviewApiResponse<ReviewCardItem>>(`/review/cards/${cardId}/rate`, { quality })

export const updateReviewCardStatusApi = (cardId: number, status: ReviewCardStatus) =>
  http.put<ReviewApiResponse<ReviewCardItem>>(`/review/cards/${cardId}/status`, null, { params: { status } })

export const deleteReviewCardApi = (cardId: number) => http.delete(`/review/cards/${cardId}`)

export const syncReviewCardsApi = () => http.post<ReviewApiResponse<{ syncedCount: number }>>('/review/sync')

export const generateFlashcardsFromSummaryApi = (summaryRecordId: number, maxCards = 6) =>
  http.post<ReviewApiResponse<FlashcardGenerateResult>>(
    `/review/flashcards/from-summary/${summaryRecordId}`,
    { maxCards },
    { timeout: 60000 }
  )

export const generateFlashcardsFromNoteApi = (noteId: number, maxCards = 6) =>
  http.post<ReviewApiResponse<FlashcardGenerateResult>>(
    `/review/flashcards/from-note/${noteId}`,
    { maxCards },
    { timeout: 60000 }
  )
