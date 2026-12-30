import http from '@/api/http'

export const updateSummaryApi = (recordId: number, originalText: string, summaryText: string) =>
  http.put(`/ai/summaries/${recordId}`, { originalText, summaryText })

export const deleteSummaryApi = (recordId: number) => http.delete(`/ai/summaries/${recordId}`)
