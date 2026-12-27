import http from '@/api/http'

export type ResourceType = 'INTERNAL' | 'EXTERNAL'
export type ResourceStatus = 'DRAFT' | 'PUBLISHED' | 'WITHDRAWN'
export type ResourceKind = 'TEXTBOOK' | 'COURSE_PACK' | 'REVIEW_PACK' | 'EXERCISE_SET' | 'KNOWLEDGE_CARD'
export type ResourceAccessMode = 'OPEN_RESOURCE' | 'CATALOG_ONLY'
export type ResourceSortBy = 'DEFAULT' | 'VIEWS' | 'BOOKMARKS' | 'LATEST'
export type ResourceOcrStatus = 'NOT_NEEDED' | 'PENDING' | 'PROCESSING' | 'COMPLETED' | 'FAILED'

export interface ResourceVO {
  id: number
  title: string
  summary: string
  subject: string
  knowledgePoints: string[]
  difficultyLevel: number
  estimatedMinutes: number
  resourceType: ResourceType
  resourceKind: ResourceKind
  accessMode?: ResourceAccessMode
  isbn?: string | null
  publisher?: string | null
  educationLevel?: string | null
  publicationYear?: number | null
  languageCode?: string
  coverageNote?: string
  downloadUrl?: string
  coverUrl?: string | null
  documentUrl?: string | null
  pageCount?: number | null
  contentLength?: number | null
  ocrStatus?: ResourceOcrStatus | null
  ocrMessage?: string | null
  sourceName: string
  sourceUrl?: string
  author: string
  licenseCode: string
  licenseUrl?: string
  licenseNote: string
  status: ResourceStatus
  contentText?: string
  bookmarked: boolean
  viewCount?: number
  bookmarkCount?: number
  materialId?: number
  recommendationReason?: string
}

export interface ResourcePagePayload {
  current: number
  size: number
  total: number
  pages: number
  records: ResourceVO[]
}

export interface ResourcePageParams {
  keyword?: string
  subject?: string
  resourceKind?: ResourceKind
  accessMode?: ResourceAccessMode
  sortBy?: ResourceSortBy
  bookmarkedOnly?: boolean
  current: number
  size: number
}

export interface ResourceAdminPageParams {
  keyword?: string
  status?: ResourceStatus
  resourceKind?: ResourceKind
  accessMode?: ResourceAccessMode
  current: number
  size: number
}

interface ResourceResponse<T> {
  code: number
  message: string
  data: T
}

export const getResourcePageApi = (params: ResourcePageParams) =>
  http.get<ResourceResponse<ResourcePagePayload>>('/resources/page', { params })

export const getResourceDetailApi = (id: number) => http.get<ResourceResponse<ResourceVO>>(`/resources/${id}`)

export const getResourceMetadataApi = (id: number, params?: { recordView?: boolean }) =>
  http.get<ResourceResponse<ResourceVO>>(`/resources/${id}/metadata`, { params })

export const setResourceBookmarkApi = (id: number, bookmarked: boolean) =>
  http.put<ResourceResponse<{ materialId: number | null }>>(`/resources/${id}/bookmark`, { bookmarked })

export const importResourceApi = (id: number) =>
  http.post<ResourceResponse<{ materialId: number }>>(`/resources/${id}/import`)

export const getResourceRecommendationsApi = (params: { knowledgePoint: string; limit?: number }) =>
  http.get<ResourceResponse<ResourceVO[]>>('/resources/recommendations', { params })

export const getResourceAdminPageApi = (params: ResourceAdminPageParams) =>
  http.get<ResourceResponse<ResourcePagePayload>>('/resources/admin/page', { params })

export const getResourceAdminDetailApi = (id: number) =>
  http.get<ResourceResponse<ResourceVO>>(`/resources/admin/${id}`)

export const setResourceStatusApi = (id: number, data: { status: ResourceStatus; reviewNote?: string }) =>
  http.put(`/resources/admin/${id}/status`, data)

export const triggerAdminResourceOcrApi = (id: number) =>
  http.post<ResourceResponse<ResourceVO>>(`/resources/admin/${id}/ocr`)

export interface AdminResourceUpdatePayload {
  title: string
  subject: string
  resourceKind?: ResourceKind
  author?: string
  publisher?: string
  publicationYear?: number | null
  isbn?: string
  knowledgePoints?: string
  summary?: string
  difficultyLevel?: number
  educationLevel?: string
  languageCode?: string
  coverageNote?: string
  sourceName?: string
  estimatedMinutes?: number
}

export const updateAdminResourceApi = (id: number, data: AdminResourceUpdatePayload) =>
  http.put<ResourceResponse<ResourceVO>>(`/resources/admin/${id}`, data)

export const deleteAdminResourceApi = (id: number) =>
  http.delete<ResourceResponse<null>>(`/resources/admin/${id}`)

export const clearAdminResourceQuestionTemplatesApi = (id: number) =>
  http.delete<ResourceResponse<{ cleared: number }>>(`/resources/admin/${id}/question-templates`)

export interface AdminResourceAutofillRequest {
  fileName?: string
  fileType?: 'PDF' | 'TXT' | 'MD'
  pageCount?: number
  pdfTitle?: string
  pdfAuthor?: string
  pdfSubject?: string
  pdfKeywords?: string
  sampleText?: string
  existingTitle?: string
}

export interface AdminResourceAutofillVO {
  title?: string | null
  subject?: string | null
  resourceKind?: ResourceKind | null
  author?: string | null
  publisher?: string | null
  publicationYear?: number | null
  isbn?: string | null
  knowledgePoints?: string | null
  summary?: string | null
  difficultyLevel?: number | null
  modelName?: string | null
  mockFallback?: boolean | null
  note?: string | null
}

export const autofillAdminResourceApi = (data: AdminResourceAutofillRequest) =>
  http.post<ResourceResponse<AdminResourceAutofillVO>>('/resources/admin/ai-autofill', data, {
    timeout: 90000
  })

export const autofillAdminResourceByIdApi = (id: number, data?: { existingTitle?: string }) =>
  http.post<ResourceResponse<AdminResourceAutofillVO>>(`/resources/admin/${id}/ai-autofill`, data ?? {}, {
    timeout: 90000
  })

export const uploadAdminResourceApi = (
  data: FormData,
  options?: { onUploadProgress?: (percent: number) => void }
) =>
  http.post<ResourceResponse<ResourceVO>>('/resources/admin/upload', data, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 300000,
    onUploadProgress: (evt) => {
      if (!options?.onUploadProgress || !evt.total) return
      const pct = Math.min(100, Math.max(0, Math.round((evt.loaded * 100) / evt.total)))
      options.onUploadProgress(pct)
    }
  })
