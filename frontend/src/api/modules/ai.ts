import http from '@/api/http'
import type { GenerationMode } from '@/utils/generationMode'

export interface SummaryPayload {
  modelName?: string
  summaryType?: string
  saveAsNote?: boolean
  temperature?: number
}

export interface QuestionGeneratePayload {
  modelName?: string
  title?: string
  questionCount?: number
  singleCount?: number
  multipleCount?: number
  judgeCount?: number
  shortAnswerCount?: number
  difficultyLevel?: number
  knowledgePoints?: string[]
  startPage?: number
  endPage?: number
  chapterTitles?: string[]
  extractMode?: boolean
  answerMaterialId?: number
  forceReextract?: boolean
}

export interface QuestionChapterScope {
  title: string
  startPage?: number | null
  endPage?: number | null
  segmentCount: number
}

export interface QuestionScopeMetadata {
  materialId: number
  totalPages?: number | null
  minPageNo?: number | null
  maxPageNo?: number | null
  totalSegments: number
  chapters: QuestionChapterScope[]
}

export type AiConfigUpdateScope = 'ALL' | 'GENERAL' | 'CHAT' | 'EMBEDDING'

export interface AiConfigPayload {
  updateScope?: AiConfigUpdateScope
  enabled?: boolean
  mockMode?: boolean
  autoSummary?: boolean
  autoEmbedding?: boolean
  chatProviderType?: string
  baseUrl?: string
  chatPath?: string
  apiKey?: string
  defaultModel?: string
  embeddingProviderType?: string
  embeddingBaseUrl?: string
  embeddingPath?: string
  embeddingApiKey?: string
  defaultEmbeddingModel?: string
}

export interface AiConfigResponse extends AiConfigPayload {
  configSource?: 'USER' | 'GLOBAL' | 'LEGACY' | 'ENV'
  canManageGlobal?: boolean
  personalConfigured?: boolean
  globalConfigured?: boolean
  apiKeyConfigured?: boolean
  apiKeyPreview?: string
  embeddingApiKeyConfigured?: boolean
  embeddingApiKeyPreview?: string
}

export interface AiTaskDetail {
  id: number
  userId: number
  taskType: string
  bizType?: string
  bizId?: number
  bizTitle?: string
  status: string
  progressRate: number
  retryCount: number
  priority: number
  modelName?: string
  generationMode?: GenerationMode
  payloadJson?: string
  resultJson?: string
  errorMessage?: string
  startedAt?: string
  finishedAt?: string
  createdAt?: string
  updatedAt?: string
}

export interface AiTaskPageItem {
  id: number
  taskType: string
  bizType?: string
  bizId?: number
  bizTitle?: string
  status: string
  progressRate: number
  retryCount: number
  priority: number
  modelName?: string
  generationMode?: GenerationMode
  errorMessage?: string
  startedAt?: string
  finishedAt?: string
  createdAt?: string
}

export interface AiTaskPagePayload {
  current: number
  size: number
  total: number
  pages: number
  records: AiTaskPageItem[]
}

export interface EmbeddingTaskPayload {
  modelName?: string
  forceRegenerate?: boolean
}

export interface RetrievalPreviewSegment {
  segmentId: number
  materialId?: number
  materialTitle?: string
  segmentNo?: number
  pageNo?: number
  sectionTitle?: string
  contentText?: string
  keywords?: string
  /** 综合得分（向量相似度与词面匹配加权 / RRF 融合分）。 */
  score?: number
  /** 向量相似度；文本检索时为空。 */
  semanticScore?: number | null
  /** 词面覆盖/BM25 分。 */
  lexicalScore?: number
}

/** VECTOR：向量召回 + 词面重排；TEXT：数据库文本检索（向量不可用时的降级方案）。 */
export type RetrievalMode = 'VECTOR' | 'TEXT'

export interface RetrievalPreviewPayload {
  materialId: number
  materialTitle?: string
  queryText: string
  limit: number
  hitCount: number
  retrievalMode?: RetrievalMode
  degraded?: boolean
  degradeReason?: string | null
  mockEmbedding?: boolean
  segments: RetrievalPreviewSegment[]
}

export const generateSummaryApi = (id: number, data: SummaryPayload) => http.post(`/ai/material/${id}/summary`, data)

export const getLatestSummaryApi = (id: number) => http.get(`/ai/material/${id}/latest-summary`)

export const getSummaryHistoryApi = (id: number) => http.get(`/ai/material/${id}/summary-history`)

export const getAllSummaryHistoryApi = () => http.get('/ai/summary-history')

export const generateQuestionSetApi = (id: number, data: QuestionGeneratePayload) =>
  http.post(`/ai/material/${id}/question-set`, data)

export const getQuestionKnowledgePointsApi = (id: number) => http.get(`/ai/material/${id}/knowledge-points`)

export const getQuestionScopeMetadataApi = (id: number) =>
  http.get<{ code: number; data: QuestionScopeMetadata }>(`/ai/material/${id}/question-scope`)

const notifyTaskSubmitted = <T>(promise: Promise<T>): Promise<T> =>
  promise.then((res) => {
    if (typeof window !== 'undefined') {
      window.dispatchEvent(new CustomEvent('xingyue:task-submitted'))
    }
    return res
  })

export const submitSummaryTaskApi = (id: number, data: SummaryPayload) =>
  notifyTaskSubmitted(http.post(`/ai/tasks/material/${id}/summary`, data))

export const submitQuestionGenerateTaskApi = (id: number, data: QuestionGeneratePayload) =>
  notifyTaskSubmitted(http.post(`/ai/tasks/material/${id}/question-set`, data))

export const submitPracticeReviewTaskApi = (sessionId: number) =>
  notifyTaskSubmitted(http.post(`/ai/tasks/practice/${sessionId}/review`))

export const submitEmbeddingTaskApi = (materialId: number, data: EmbeddingTaskPayload = {}) =>
  notifyTaskSubmitted(http.post(`/ai/tasks/material/${materialId}/embedding`, data))

export const previewMaterialRetrievalApi = (materialId: number, params: Record<string, unknown>) =>
  http.get(`/rag/material/${materialId}/retrieve-preview`, { params })

export const previewAcrossMaterialsRetrievalApi = (params: {
  materialIds?: number[]
  queryText: string
  limit?: number
  strategy?: string
}) =>
  http.get('/rag/retrieve-preview', {
    params: {
      materialIds: params.materialIds?.length ? params.materialIds.join(',') : undefined,
      queryText: params.queryText,
      limit: params.limit,
      strategy: params.strategy
    }
  })

export const getAiTaskPageApi = (params: Record<string, unknown>) => http.get('/ai/tasks/page', { params })

export const getAiTaskDetailApi = (taskId: number) => http.get(`/ai/tasks/${taskId}`)

export const waitAiTaskApi = (taskId: number, timeoutMs = 20000, signal?: AbortSignal) =>
  http.get(`/ai/tasks/${taskId}/wait`, {
    signal,
    params: { timeoutMs }
  })

export const dispatchAiTaskApi = (taskId: number) => http.post(`/ai/tasks/${taskId}/dispatch`)

export const retryAiTaskApi = (taskId: number) => http.post(`/ai/tasks/${taskId}/retry`)

export const cancelAiTaskApi = (taskId: number) => http.post(`/ai/tasks/${taskId}/cancel`)

export const deleteAiTaskApi = (taskId: number) => http.delete(`/ai/tasks/${taskId}`)

export const getAiConfigApi = () => http.get('/ai/config')

export const updateAiConfigApi = (data: AiConfigPayload) => http.put('/ai/config', data)

export const clearAiConfigApi = () => http.delete('/ai/config')

export interface ChatConnectionTestResult {
  endpoint: string
  model: string
  latencyMs: number
  replyPreview?: string
}

export const getGlobalAiConfigApi = () => http.get('/ai/config/global')

export const updateGlobalAiConfigApi = (data: AiConfigPayload) => http.put('/ai/config/global', data)

export const testGlobalChatConnectionApi = () =>
  http.post<{ code: number; message: string; data: ChatConnectionTestResult }>('/ai/config/test-chat')

/* ---------- 管理员多套 API Key 档案与全站真实 AI 用量分析 ---------- */

export type AiProfileType = 'CHAT' | 'EMBEDDING'

export interface AiModelProfileItem {
  id: number
  name: string
  profileType: AiProfileType
  providerType: string
  baseUrl: string
  apiPath: string
  modelName: string
  apiKeyPreview: string
  enabled: boolean
  active: boolean
  inputPricePerMillion: number
  outputPricePerMillion: number
  remark?: string | null
  createdAt?: string
  updatedAt?: string
}

export interface AiModelProfilePayload {
  name: string
  profileType: AiProfileType
  providerType: string
  baseUrl: string
  apiPath?: string
  modelName: string
  apiKey?: string
  enabled?: boolean
  setActive?: boolean
  inputPricePerMillion?: number
  outputPricePerMillion?: number
  remark?: string
}

export interface AiProfileTestResult {
  profileId: number
  profileName: string
  profileType: AiProfileType
  endpoint: string
  model: string
  latencyMs: number
  replyPreview?: string
}

export interface AiUsageTrendBucket {
  bucketKey: string
  label: string
  calls: number
  successCalls: number
  failedCalls: number
  totalTokens: number
  inputTokens: number
  outputTokens: number
  estimatedCost: number
  avgLatencyMs: number
}

export interface AiUsageModelBreakdown {
  modelName: string
  callType: string
  calls: number
  totalTokens: number
  inputTokens: number
  outputTokens: number
  estimatedCost: number
  avgLatencyMs: number
  successRate: number
}

export interface AiUsageSceneBreakdown {
  bizScene: string
  sceneLabel: string
  calls: number
  totalTokens: number
  estimatedCost: number
  avgLatencyMs: number
  successRate: number
}

export interface AiUsageOverviewPayload {
  totalCalls: number
  successCalls: number
  failedCalls: number
  successRate: number
  totalTokens: number
  inputTokens: number
  outputTokens: number
  cachedTokens: number
  estimatedCost: number
  avgLatencyMs: number
  avgRpm: number
  avgTpm: number
  granularity: 'HOUR' | 'DAY'
  buckets: AiUsageTrendBucket[]
  byModel: AiUsageModelBreakdown[]
  byScene: AiUsageSceneBreakdown[]
  availableModels: string[]
}

export interface AiUsageLogItem {
  id: number
  userId?: number | null
  username?: string | null
  nickname?: string | null
  profileId?: number | null
  profileName?: string | null
  callType: string
  bizScene: string
  sceneLabel: string
  providerType?: string | null
  modelName: string
  status: 'SUCCESS' | 'FAILED' | string
  inputTokens: number
  outputTokens: number
  cachedTokens: number
  totalTokens: number
  estimatedCost: number
  latencyMs: number
  httpStatus?: number | null
  errorMessage?: string | null
  createdAt: string
}

export interface AiUsageLogPagePayload {
  current: number
  size: number
  total: number
  pages: number
  records: AiUsageLogItem[]
}

export interface AiUserUsageItem {
  userId?: number | null
  username: string
  nickname?: string | null
  email?: string | null
  avatarUrl?: string | null
  roleCode?: string | null
  status?: number | null
  calls: number
  successCalls: number
  failedCalls: number
  successRate: number
  inputTokens: number
  outputTokens: number
  cachedTokens: number
  totalTokens: number
  estimatedCost: number
  avgLatencyMs: number
  topModel?: string | null
  topScene?: string | null
  topSceneLabel?: string | null
  lastCallAt?: string | null
}

export interface AiUserUsagePagePayload {
  current: number
  size: number
  total: number
  pages: number
  records: AiUserUsageItem[]
}

export const listAiProfilesApi = (profileType?: AiProfileType) =>
  http.get<{ code: number; data: AiModelProfileItem[] }>('/ai/admin/profiles', {
    params: profileType ? { profileType } : undefined
  })

export const createAiProfileApi = (data: AiModelProfilePayload) =>
  http.post<{ code: number; data: AiModelProfileItem }>('/ai/admin/profiles', data)

export const updateAiProfileApi = (id: number, data: AiModelProfilePayload) =>
  http.put<{ code: number; data: AiModelProfileItem }>(`/ai/admin/profiles/${id}`, data)

export const toggleAiProfileApi = (id: number, enabled: boolean) =>
  http.put<{ code: number; data: AiModelProfileItem }>(`/ai/admin/profiles/${id}/toggle`, { enabled })

export const activateAiProfileApi = (id: number) =>
  http.post<{ code: number; data: AiModelProfileItem }>(`/ai/admin/profiles/${id}/activate`)

export const deleteAiProfileApi = (id: number) => http.delete(`/ai/admin/profiles/${id}`)

export const testAiProfileApi = (id: number) =>
  http.post<{ code: number; data: AiProfileTestResult }>(`/ai/admin/profiles/${id}/test`)

export const getAiUsageOverviewApi = (params?: {
  days?: number
  startDate?: string
  endDate?: string
  modelName?: string
  bizScene?: string
  callType?: string
  status?: string
}) => http.get<{ code: number; data: AiUsageOverviewPayload }>('/ai/admin/usage/overview', { params })

export const getAiUsageLogsApi = (params?: {
  current?: number
  size?: number
  days?: number
  startDate?: string
  endDate?: string
  modelName?: string
  bizScene?: string
  callType?: string
  status?: string
  keyword?: string
  userId?: number
}) => http.get<{ code: number; data: AiUsageLogPagePayload }>('/ai/admin/usage/logs', { params })

export const getAiUserUsagePageApi = (params?: {
  current?: number
  size?: number
  days?: number
  startDate?: string
  endDate?: string
  modelName?: string
  bizScene?: string
  callType?: string
  status?: string
  keyword?: string
  sortBy?: 'tokens' | 'cost' | 'calls' | 'lastCall'
}) => http.get<{ code: number; data: AiUserUsagePagePayload }>('/ai/admin/usage/users', { params })
