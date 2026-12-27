import { computed, onBeforeUnmount, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { getMaterialParseStatusApi, uploadMaterialApi } from '@/api/modules/material'
import { getErrorMessage } from '@/utils/errorMessage'

export const ASSISTANT_ATTACHMENT_ACCEPT = '.pdf,.pptx,.docx,.md,.markdown,.txt,.png,.jpg,.jpeg,.webp'
const ALLOWED_EXT_RE = /\.(pdf|pptx|docx|md|markdown|txt|png|jpe?g|webp)$/i
const IMAGE_EXT_RE = /\.(png|jpe?g|webp)$/i
const MAX_FILE_SIZE_BYTES = 50 * 1024 * 1024
const MAX_ATTACHMENTS = 5
const PARSE_TIMEOUT_MS = 35 * 60 * 1000
const MAX_STATUS_FAILURES = 3

const waitForNextCheck = (delay: number, signal: AbortSignal) =>
  new Promise<void>((resolve) => {
    if (signal.aborted) return resolve()
    const finish = () => {
      clearTimeout(timer)
      signal.removeEventListener('abort', finish)
      resolve()
    }
    const timer = setTimeout(finish, delay)
    signal.addEventListener('abort', finish, { once: true })
  })

export interface AssistantAttachment {
  id: string
  name: string
  size: number
  isImage: boolean
  previewUrl?: string
  status: 'uploading' | 'parsing' | 'ready' | 'error'
  materialId?: number
  error?: string
  progress?: string
}

export const useAssistantAttachments = () => {
  const attachments = ref<AssistantAttachment[]>([])
  const requests = new Map<string, AbortController>()
  let seq = 0

  const hasPendingAttachments = computed(() =>
    attachments.value.some((item) => item.status === 'uploading' || item.status === 'parsing')
  )
  const readyAttachments = computed(() =>
    attachments.value.filter((item) => item.status === 'ready' && typeof item.materialId === 'number')
  )

  const updateItem = (id: string, patch: Partial<AssistantAttachment>) => {
    attachments.value = attachments.value.map((item) => (item.id === id ? { ...item, ...patch } : item))
  }

  const removeAttachment = (id: string) => {
    requests.get(id)?.abort()
    requests.delete(id)
    const target = attachments.value.find((item) => item.id === id)
    if (target?.previewUrl) {
      URL.revokeObjectURL(target.previewUrl)
    }
    attachments.value = attachments.value.filter((item) => item.id !== id)
  }

  const clearAttachments = () => {
    for (const request of requests.values()) request.abort()
    requests.clear()
    for (const item of attachments.value) {
      if (item.previewUrl) URL.revokeObjectURL(item.previewUrl)
    }
    attachments.value = []
  }

  // 上传接口已经触发了解析。这里只读取状态，避免重建分段和重复派发 AI 任务。
  const watchParsing = async (id: string, materialId: number, signal: AbortSignal) => {
    let delay = 2000
    let failures = 0
    while (!signal.aborted) {
      let result
      try {
        const response = await getMaterialParseStatusApi(materialId, signal)
        if (signal.aborted) return
        result = response.data?.data
        failures = 0
      } catch (error) {
        if (signal.aborted) return
        if (++failures >= MAX_STATUS_FAILURES) {
          throw new Error(getErrorMessage(error, '无法获取解析进度，请到我的资料查看'))
        }
      }

      if (failures) {
        updateItem(id, { progress: '暂时无法获取进度，正在重试…' })
      } else {
        const status = result?.parseStatus
        if (status === 'SUCCESS') {
          updateItem(id, { status: 'ready', progress: undefined })
          return
        }
        if (status === 'FAILED') {
          const reason = result?.parseErrorMessage?.trim()
          throw new Error(reason ? `解析失败，${reason}` : '解析失败，请到我的资料查看')
        }
        if (status !== 'PROCESSING' && status !== 'PENDING') {
          throw new Error('无法确认附件解析状态，请到我的资料查看')
        }
        const progress = status === 'PENDING' ? '等待解析…' : result?.parseErrorMessage?.trim() || '解析中…'
        updateItem(id, { progress })
      }
      await waitForNextCheck(delay, signal)
      delay = Math.min(10000, delay * 2)
    }
  }

  const processSingleFile = async (file: File) => {
    const isImage = file.type.startsWith('image/') || IMAGE_EXT_RE.test(file.name)
    const id = `att-${Date.now()}-${++seq}`
    const previewUrl = isImage ? URL.createObjectURL(file) : undefined
    const request = new AbortController()
    requests.set(id, request)
    const { signal } = request

    attachments.value = [
      ...attachments.value,
      {
        id,
        name: file.name || (isImage ? '粘贴图片.png' : '未命名文件'),
        size: file.size,
        isImage,
        previewUrl,
        status: 'uploading'
      }
    ]

    const fail = (message: string) => {
      updateItem(id, { status: 'error', error: message, progress: undefined })
      ElMessage.error(`${file.name}：${message}`)
    }
    let deadline: ReturnType<typeof setTimeout> | undefined
    try {
      const uploadRes = await uploadMaterialApi(file, { signal })
      if (signal.aborted) return
      const materialId = Number(uploadRes.data?.data)
      if (!Number.isSafeInteger(materialId) || materialId <= 0) {
        throw new Error('上传成功但未返回有效资料编号')
      }
      updateItem(id, { status: 'parsing', materialId })
      deadline = setTimeout(() => {
        if (signal.aborted) return
        request.abort()
        fail('等待解析超时，后台可能仍在处理，请到我的资料查看')
      }, PARSE_TIMEOUT_MS)
      signal.onabort = () => clearTimeout(deadline)
      await watchParsing(id, materialId, signal)
    } catch (error) {
      if (!signal.aborted) {
        fail(getErrorMessage(error, deadline !== undefined ? '解析失败，请到我的资料查看' : '上传失败，请重试'))
      }
    } finally {
      clearTimeout(deadline)
      signal.onabort = null
      requests.delete(id)
    }
  }

  const addFiles = (input: FileList | File[]) => {
    const list = Array.from(input || [])
    if (!list.length) return
    const remainingSlots = MAX_ATTACHMENTS - attachments.value.length
    if (list.length > remainingSlots) {
      ElMessage.warning(`单次最多添加 ${MAX_ATTACHMENTS} 个附件`)
    }
    for (const file of list) {
      if (attachments.value.length >= MAX_ATTACHMENTS) break
      const isSupported =
        ALLOWED_EXT_RE.test(file.name) ||
        ['image/png', 'image/jpeg', 'image/webp', 'application/pdf', 'text/plain', 'text/markdown'].includes(file.type)
      if (!isSupported) {
        ElMessage.warning(`暂不支持「${file.name}」，支持 PDF、Word、PPT、TXT、Markdown 与常见图片`)
        continue
      }
      if (file.size > MAX_FILE_SIZE_BYTES) {
        ElMessage.warning(`「${file.name}」超过 50 MB 大小限制`)
        continue
      }
      void processSingleFile(file)
    }
  }

  onBeforeUnmount(() => {
    clearAttachments()
  })

  return {
    attachments,
    hasPendingAttachments,
    readyAttachments,
    addFiles,
    removeAttachment,
    clearAttachments
  }
}
