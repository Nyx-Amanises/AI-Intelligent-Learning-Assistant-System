import http from '@/api/http'
import type { GenerationMode } from '@/utils/generationMode'

export interface MaterialPageItem {
  id: number
  title: string
  materialType: string
  coverUrl?: string | null
  parseStatus: string
  parseErrorMessage?: string
  summaryStatus: string
  summaryGenerationMode?: GenerationMode
  chunkStrategy?: string
  chunkSize?: number
  chunkOverlap?: number
  contentHash?: string
  difficultyLevel: number
  tags?: string
  description?: string
  totalCharacters?: number
  embeddingStatus?: string
  embeddedSegmentCount?: number
  totalSegmentCount?: number
  lastStudyTime?: string
  createdAt?: string
}

export interface MaterialForm {
  title: string
  materialType: string
  difficultyLevel: number
  tags?: string
  description?: string
  contentText: string
}

/** 编辑资料信息：标签、说明传空串表示清空；不传难度则保持原值。 */
export interface MaterialUpdatePayload {
  title: string
  tags?: string
  difficultyLevel?: number
  description?: string
}

export interface MaterialUrlImportPayload {
  url: string
  title?: string
  tags?: string
  difficultyLevel?: number
  description?: string
}

export const createTextMaterialApi = (data: MaterialForm) => http.post('/material/text', data)

export const importUrlMaterialApi = (data: MaterialUrlImportPayload) =>
  http.post('/material/url', data, { timeout: 30000 })

export const updateMaterialApi = (id: number, data: MaterialUpdatePayload) => http.put(`/material/${id}`, data)

export const getMaterialPageApi = (params: Record<string, unknown>) => http.get('/material/page', { params })

export const getMaterialDetailApi = (id: number) => http.get(`/material/${id}`)

export const getMaterialParseStatusApi = (id: number, signal?: AbortSignal) =>
  http.get<{ data: Pick<MaterialPageItem, 'parseStatus' | 'parseErrorMessage'> }>(`/material/${id}/parse-status`, {
    signal,
    timeout: 15000
  })

export const getMaterialReaderApi = (id: number) => http.get(`/material/${id}/reader`)

export const getMaterialCoverApi = (id: number, signal?: AbortSignal) =>
  http.get<Blob>(`/material/${id}/cover`, { responseType: 'blob', signal })

interface MaterialCoverResponse {
  code: number
  data: { coverUrl: string | null }
}

export const uploadMaterialCoverApi = (id: number, file: File) => {
  const data = new FormData()
  data.append('file', file)
  return http.post<MaterialCoverResponse>(`/material/${id}/cover`, data)
}

export const resetMaterialCoverApi = (id: number) => http.delete<MaterialCoverResponse>(`/material/${id}/cover`)

export const parseMaterialApi = (id: number, data?: { chunkSize: number; chunkOverlap: number }, signal?: AbortSignal) =>
  http.post(`/material/${id}/parse`, data, { signal })

export const deleteMaterialApi = (id: number) => http.delete(`/material/${id}`)

export const uploadMaterialApi = (
  file: File,
  options?: { onUploadProgress?: (percent: number) => void; signal?: AbortSignal }
) => {
  const formData = new FormData()
  formData.append('file', file)
  return http.post('/material/upload', formData, {
    headers: {
      'Content-Type': 'multipart/form-data'
    },
    timeout: 300000,
    signal: options?.signal,
    onUploadProgress: (evt) => {
      if (!options?.onUploadProgress || !evt.total) return
      const pct = Math.min(100, Math.max(0, Math.round((evt.loaded * 100) / evt.total)))
      options.onUploadProgress(pct)
    }
  })
}
