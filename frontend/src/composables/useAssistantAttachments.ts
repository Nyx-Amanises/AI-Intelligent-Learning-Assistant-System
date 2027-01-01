import { computed, onBeforeUnmount, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { getMaterialParseStatusApi, parseMaterialApi, uploadMaterialApi } from '@/api/modules/material'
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
  parseFailed?: boolean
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

  const releaseAttachments = (items: AssistantAttachment[]) => {
    for (const item of items) {
      requests.get(item.id)?.abort()
      requests.delete(item.id)
      if (item.previewUrl) URL.revokeObjectURL(item.previewUrl)
    }
  }

  const removeAttachment = (id: string) => {
    releaseAttachments(attachments.value.filter(item => item.id === id))
    attachments.value = attachments.value.filter(item => item.id !== id)
  }

  const clearAttachments = () => {
    releaseAttachments(attachments.value)
    attachments.value = []
  }

  // 上传已触发解析。仅当用户点击“重试解析”且首次复查仍失败时才允许重新提交一次。
  const watchParsing = async (
    item: AssistantAttachment,
    materialId: number,
    signal: AbortSignal,
    retryFailed: boolean
  ) => {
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
        item.progress = '暂时无法获取进度，正在重试…'
      } else {
        const status = result?.parseStatus
        if (status === 'SUCCESS') {
          item.status = 'ready'
          item.progress = undefined
          return
        }
        if (status === 'FAILED') {
          item.parseFailed = true
          if (retryFailed) {
            retryFailed = false
            item.progress = '正在重试解析…'
            await parseMaterialApi(materialId, undefined, signal)
            if (signal.aborted) return
            item.parseFailed = false
            continue
          }
          const reason = result?.parseErrorMessage?.trim()
          throw new Error(reason ? `解析失败，${reason}` : '解析失败，请到我的资料查看')
        }
        if (status !== 'PROCESSING' && status !== 'PENDING') {
          throw new Error('无法确认附件解析状态，请到我的资料查看')
        }
        retryFailed = false
        const progress = status === 'PENDING' ? '等待解析…' : result?.parseErrorMessage?.trim() || '解析中…'
        item.progress = progress
      }
      await waitForNextCheck(delay, signal)
      delay = Math.min(10000, delay * 2)
    }
  }

  const processAttachment = async (item: AssistantAttachment, file?: File) => {
    const { id, parseFailed } = item
    const request = new AbortController()
    requests.set(id, request)
    const { signal } = request
    const fail = (message: string) => {
      Object.assign(item, { status: 'error', error: message, progress: undefined })
      if (attachments.value.includes(item)) ElMessage.error(`${item.name}：${message}`)
    }
    let deadline: ReturnType<typeof setTimeout> | undefined
    try {
      if (file) {
        const uploadRes = await uploadMaterialApi(file, { signal })
        if (signal.aborted) return
        const materialId = Number(uploadRes.data?.data)
        if (!Number.isSafeInteger(materialId) || materialId <= 0) {
          throw new Error('上传成功但未返回有效资料编号')
        }
        item.materialId = materialId
      }
      if (!item.materialId) return
      item.status = 'parsing'
      item.error = undefined
      item.parseFailed = false
      item.progress = '查询解析状态…'
      deadline = setTimeout(() => {
        if (signal.aborted) return
        request.abort()
        fail('等待解析超时，后台可能仍在处理，请到我的资料查看')
      }, PARSE_TIMEOUT_MS)
      signal.onabort = () => clearTimeout(deadline)
      await watchParsing(item, item.materialId, signal, Boolean(parseFailed))
    } catch (error) {
      if (!signal.aborted) {
        fail(getErrorMessage(error, deadline !== undefined ? '解析失败，请到我的资料查看' : '上传失败，请重试'))
      }
    } finally {
      clearTimeout(deadline)
      signal.onabort = null
      if (requests.get(id) === request) requests.delete(id)
    }
  }

  const retryAttachment = (id: string) => {
    const item = attachments.value.find((file) => file.id === id)
    if (item?.status !== 'error' || !item.materialId || requests.has(id)) return
    return processAttachment(item)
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
      // 持有这次上传自己的条目，切换到其他会话后仍更新原草稿。
      const isImage = file.type.startsWith('image/') || IMAGE_EXT_RE.test(file.name)
      const item = reactive<AssistantAttachment>({
        id: `att-${Date.now()}-${++seq}`,
        name: file.name || (isImage ? '粘贴图片.png' : '未命名文件'),
        size: file.size,
        isImage,
        previewUrl: isImage ? URL.createObjectURL(file) : undefined,
        status: 'uploading'
      })
      attachments.value.push(item)
      void processAttachment(item, file)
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
    retryAttachment,
    releaseAttachments,
    clearAttachments
  }
}
