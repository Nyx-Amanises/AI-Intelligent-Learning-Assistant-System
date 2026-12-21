import { computed, onBeforeUnmount, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { parseMaterialApi, uploadMaterialApi } from '@/api/modules/material'
import { getErrorMessage } from '@/utils/errorMessage'

export const ASSISTANT_ATTACHMENT_ACCEPT = '.pdf,.pptx,.docx,.md,.markdown,.txt,.png,.jpg,.jpeg,.webp'
const ALLOWED_EXT_RE = /\.(pdf|pptx|docx|md|markdown|txt|png|jpe?g|webp)$/i
const IMAGE_EXT_RE = /\.(png|jpe?g|webp)$/i
const MAX_FILE_SIZE_BYTES = 50 * 1024 * 1024
const MAX_ATTACHMENTS = 5

export interface AssistantAttachment {
  id: string
  name: string
  size: number
  isImage: boolean
  previewUrl?: string
  status: 'uploading' | 'parsing' | 'ready' | 'error'
  materialId?: number
  error?: string
}

export const useAssistantAttachments = () => {
  const attachments = ref<AssistantAttachment[]>([])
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
    const target = attachments.value.find((item) => item.id === id)
    if (target?.previewUrl) {
      URL.revokeObjectURL(target.previewUrl)
    }
    attachments.value = attachments.value.filter((item) => item.id !== id)
  }

  const clearAttachments = () => {
    for (const item of attachments.value) {
      if (item.previewUrl) URL.revokeObjectURL(item.previewUrl)
    }
    attachments.value = []
  }

  const processSingleFile = async (file: File) => {
    const isImage = file.type.startsWith('image/') || IMAGE_EXT_RE.test(file.name)
    const id = `att-${Date.now()}-${++seq}`
    const previewUrl = isImage ? URL.createObjectURL(file) : undefined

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

    try {
      const uploadRes = await uploadMaterialApi(file)
      const materialId = Number(uploadRes.data?.data)
      if (!Number.isSafeInteger(materialId) || materialId <= 0) {
        throw new Error('上传成功但未返回有效资料编号')
      }
      if (!attachments.value.some((item) => item.id === id)) return
      updateItem(id, { status: 'parsing', materialId })

      try {
        await parseMaterialApi(materialId)
      } catch {
        // 部分图片或大文件解析可能异步进行，仍允许继续关联资料提问
      }
      if (!attachments.value.some((item) => item.id === id)) return
      updateItem(id, { status: 'ready', materialId })
    } catch (error) {
      if (!attachments.value.some((item) => item.id === id)) return
      const message = getErrorMessage(error, '上传失败，请重试')
      updateItem(id, { status: 'error', error: message })
      ElMessage.error(`${file.name}：${message}`)
    }
  }

  const addFiles = (input: FileList | File[]) => {
    const list = Array.from(input || [])
    if (!list.length) return
    const remainingSlots = MAX_ATTACHMENTS - attachments.value.length
    if (remainingSlots <= 0) {
      ElMessage.warning(`单次最多添加 ${MAX_ATTACHMENTS} 个附件`)
      return
    }
    for (const file of list.slice(0, remainingSlots)) {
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
