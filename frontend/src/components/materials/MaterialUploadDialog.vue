<template>
  <el-dialog
    :model-value="modelValue"
    class="material-library-modal material-batch-upload-dialog"
    title="上传资料"
    width="min(600px, calc(100vw - 32px))"
    align-center
    :close-on-click-modal="!uploading"
    :close-on-press-escape="!uploading"
    :show-close="!uploading"
    :before-close="closeDialog"
    destroy-on-close
    @closed="resetQueue"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div class="material-library-upload">
      <div
        class="material-dropzone"
        :class="{
          'is-dragover': isDragging,
          'is-compact': queue.length > 0,
          'is-disabled': uploading
        }"
        role="button"
        tabindex="0"
        :aria-disabled="uploading"
        aria-label="选择或拖入学习资料文件（支持多选批量上传）"
        @click="triggerFilePicker"
        @keydown.enter.prevent="triggerFilePicker"
        @keydown.space.prevent="triggerFilePicker"
        @dragenter.prevent="onDragEnter"
        @dragover.prevent="onDragOver"
        @dragleave.prevent="onDragLeave"
        @drop.prevent="onDrop"
      >
        <input
          ref="fileInputRef"
          type="file"
          multiple
          class="material-dropzone__input"
          accept=".pdf,.pptx,.docx,.md,.markdown,.txt,.png,.jpg,.jpeg,.webp"
          @change="onFileInputChange"
        />
        <span class="material-library-upload__icon">
          <AppIcon name="upload" :size="queue.length > 0 ? 18 : 24" />
        </span>
        <div class="material-dropzone__copy">
          <strong>{{ dropzoneTitle }}</strong>
          <span>支持 PDF、PPTX 课件、Word（.docx）、Markdown（.md）、TXT 与图片，可一次多选批量上传</span>
        </div>
        <div v-if="!queue.length" class="material-library-upload__formats" aria-hidden="true">
          <MaterialTypeBadge type="PDF" :size="26" />
          <MaterialTypeBadge type="WORD" :size="26" />
          <MaterialTypeBadge type="PPTX" :size="26" />
          <MaterialTypeBadge type="TXT" :size="26" />
          <MaterialTypeBadge type="PNG" :size="26" />
          <MaterialTypeBadge type="JPEG" :size="26" />
        </div>
      </div>

      <section v-if="queue.length > 0" class="material-queue" aria-label="待上传资料队列">
        <header class="material-queue__head">
          <span>{{ queueSummaryText }}</span>
          <button
            v-if="!uploading && queue.length > 0"
            type="button"
            class="material-queue__clear"
            @click="clearQueue"
          >
            清空列表
          </button>
        </header>

        <ul class="material-queue__list">
          <li
            v-for="item in queue"
            :key="item.uid"
            class="material-queue__item"
            :class="`is-${item.status}`"
          >
            <MaterialTypeBadge :type="inferBadgeType(item.file.name)" :filename="item.file.name" :size="28" />
            <div class="material-queue__main">
              <div class="material-queue__top">
                <strong class="material-queue__name" :title="item.file.name">{{ item.file.name }}</strong>
                <span class="material-queue__size">{{ formatFileSize(item.file.size) }}</span>
              </div>
              <div class="material-queue__status-row">
                <span class="material-queue__status" :class="`is-${item.status}`">{{ getItemStatusText(item) }}</span>
                <span v-if="item.status === 'uploading'" class="material-queue__pct">{{ item.progress }}%</span>
              </div>
              <el-progress
                v-if="item.status === 'uploading'"
                :percentage="item.progress"
                :indeterminate="item.progress >= 100"
                :show-text="false"
                :stroke-width="4"
              />
              <p v-if="item.status === 'error' && item.errorMessage" class="material-queue__error">
                {{ item.errorMessage }}
              </p>
            </div>
            <div class="material-queue__actions">
              <button
                v-if="!uploading && item.status === 'error'"
                type="button"
                class="material-queue__action-btn"
                :aria-label="`重试上传 ${item.file.name}`"
                title="重试"
                @click="retrySingleItem(item.uid)"
              >
                <AppIcon name="refresh" :size="14" />
              </button>
              <button
                v-if="!uploading && item.status !== 'success'"
                type="button"
                class="material-queue__action-btn"
                :aria-label="`移除 ${item.file.name}`"
                title="移除"
                @click="removeItem(item.uid)"
              >
                <AppIcon name="close" :size="14" />
              </button>
            </div>
          </li>
        </ul>
      </section>

      <p class="material-library-upload__note">
        PPTX 课件会自动按页提取正文、表格与讲师备注；扫描版 PDF 或拍照题目在配置多模态视觉模型或本地 OCR
        后会自动识别文字。单文件最大 100MB，批量上传将按顺序逐份处理以确保稳定。
      </p>
    </div>

    <template #footer>
      <div class="material-library-dialog__footer">
        <el-button :disabled="uploading" @click="closeDialog()">{{
          uploading ? '正在上传…' : returnToHome && !queue.length ? '返回首页' : hasAnySuccess && !pendingCount && !failedCount ? '完成' : '取消'
        }}</el-button>
        <el-button
          v-if="failedCount > 0 && !uploading"
          type="primary"
          plain
          class="material-upload-retry-btn"
          @click="startUpload('failed')"
        >
          重试失败项（{{ failedCount }} 份）
        </el-button>
        <el-button
          v-if="pendingCount > 0 || uploading"
          type="primary"
          :loading="uploading"
          :disabled="uploading || pendingCount === 0"
          @click="startUpload('pending')"
        >
          {{ uploadButtonText }}
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import AppIcon from '@/components/AppIcon.vue'
import MaterialTypeBadge from '@/components/MaterialTypeBadge.vue'
import { uploadMaterialApi } from '@/api/modules/material'
import { getErrorMessage } from '@/utils/errorMessage'

type QueueItemStatus = 'pending' | 'uploading' | 'success' | 'error'

interface UploadQueueItem {
  uid: string
  file: File
  status: QueueItemStatus
  progress: number
  materialId?: number
  errorMessage?: string
}

const ACCEPTED_FILE_RE = /\.(pdf|pptx|docx|md|markdown|txt|png|jpe?g|webp)$/i
const MAX_FILE_BYTES = 100 * 1024 * 1024
const MAX_BATCH_COUNT = 50

const props = defineProps<{
  modelValue: boolean
  isMobileViewport: boolean
  returnToHome: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  uploaded: [materialId: number]
  'batch-uploaded': [materialIds: number[]]
  'closed-by-user': []
}>()

const fileInputRef = ref<HTMLInputElement>()
const queue = ref<UploadQueueItem[]>([])
const uploading = ref(false)
const isDragging = ref(false)
let dragDepth = 0
let uidSeq = 0

const pendingCount = computed(() => queue.value.filter((item) => item.status === 'pending').length)
const successCount = computed(() => queue.value.filter((item) => item.status === 'success').length)
const failedCount = computed(() => queue.value.filter((item) => item.status === 'error').length)
const hasAnySuccess = computed(() => successCount.value > 0)

const dropzoneTitle = computed(() => {
  if (uploading.value) return '正在按顺序上传并解析…'
  if (queue.value.length > 0) return '点击或拖入更多文件继续添加'
  return props.isMobileViewport ? '选择学习资料（支持多选）' : '把文件拖到这里，或点击多选添加'
})

const queueSummaryText = computed(() => {
  const parts = [`共 ${queue.value.length} 份`]
  if (successCount.value > 0) parts.push(`已成功 ${successCount.value}`)
  if (failedCount.value > 0) parts.push(`失败 ${failedCount.value}`)
  if (pendingCount.value > 0) parts.push(`待上传 ${pendingCount.value}`)
  return parts.join(' · ')
})

const uploadButtonText = computed(() => {
  if (uploading.value) {
    const done = successCount.value + failedCount.value
    return `上传中（${Math.min(done + 1, queue.value.length)}/${queue.value.length}）…`
  }
  return pendingCount.value === 1 ? '开始上传（1 份）' : `开始批量上传（${pendingCount.value} 份）`
})

const inferBadgeType = (name: string) => {
  const lower = name.toLowerCase()
  if (lower.endsWith('.pdf')) return 'PDF'
  if (lower.endsWith('.pptx')) return 'PPTX'
  if (lower.endsWith('.docx')) return 'WORD'
  if (lower.endsWith('.png')) return 'PNG'
  if (lower.endsWith('.jpg') || lower.endsWith('.jpeg')) return 'JPEG'
  if (lower.endsWith('.webp')) return 'WEBP'
  return 'TXT'
}

const formatFileSize = (bytes: number) => {
  if (bytes >= 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(2)} MB`
  if (bytes >= 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${bytes} B`
}

const getItemStatusText = (item: UploadQueueItem) => {
  if (item.status === 'pending') return '待上传'
  if (item.status === 'uploading') return item.progress >= 100 ? '服务端解析中…' : '正在上传…'
  if (item.status === 'success') return '已上传入库'
  return '上传失败'
}

const fileSignature = (file: File) => `${file.name}::${file.size}::${file.lastModified}`

const addFiles = (incoming: FileList | File[]) => {
  if (uploading.value) return
  const files = Array.from(incoming)
  if (!files.length) return

  const existing = new Set(queue.value.map((item) => fileSignature(item.file)))
  let unsupported = 0
  let oversized = 0
  let duplicated = 0
  let overflowed = 0

  for (const file of files) {
    if (!ACCEPTED_FILE_RE.test(file.name)) {
      unsupported += 1
      continue
    }
    if (file.size > MAX_FILE_BYTES) {
      oversized += 1
      continue
    }
    const sig = fileSignature(file)
    if (existing.has(sig)) {
      duplicated += 1
      continue
    }
    if (queue.value.length >= MAX_BATCH_COUNT) {
      overflowed += 1
      continue
    }
    existing.add(sig)
    queue.value.push({
      uid: `mat-${++uidSeq}`,
      file,
      status: 'pending',
      progress: 0
    })
  }

  const warnings: string[] = []
  if (unsupported > 0) warnings.push(`${unsupported} 个文件格式不支持`)
  if (oversized > 0) warnings.push(`${oversized} 个文件超过 100MB`)
  if (duplicated > 0) warnings.push(`${duplicated} 个重复文件已跳过`)
  if (overflowed > 0) warnings.push(`单批最多支持 ${MAX_BATCH_COUNT} 份，已跳过 ${overflowed} 个`)
  if (warnings.length) {
    ElMessage.warning(warnings.join('；'))
  }
}

const triggerFilePicker = () => {
  if (!uploading.value) fileInputRef.value?.click()
}

const onFileInputChange = (event: Event) => {
  const input = event.target as HTMLInputElement
  if (input.files?.length) addFiles(input.files)
  input.value = ''
}

const onDragEnter = () => {
  if (uploading.value) return
  dragDepth += 1
  isDragging.value = true
}

const onDragOver = () => {
  if (!uploading.value) isDragging.value = true
}

const onDragLeave = () => {
  dragDepth = Math.max(0, dragDepth - 1)
  if (dragDepth === 0) isDragging.value = false
}

const onDrop = (event: DragEvent) => {
  dragDepth = 0
  isDragging.value = false
  if (uploading.value) return
  if (event.dataTransfer?.files?.length) {
    addFiles(event.dataTransfer.files)
  }
}

const removeItem = (uid: string) => {
  if (uploading.value) return
  queue.value = queue.value.filter((item) => item.uid !== uid)
}

const clearQueue = () => {
  if (uploading.value) return
  queue.value = []
}

const uploadOne = async (item: UploadQueueItem): Promise<number | null> => {
  item.status = 'uploading'
  item.progress = 0
  item.errorMessage = undefined
  try {
    const response = await uploadMaterialApi(item.file, {
      onUploadProgress: (pct) => {
        item.progress = pct
      }
    })
    const materialId = Number(response.data.data)
    item.progress = 100
    item.status = 'success'
    item.materialId = materialId
    return Number.isSafeInteger(materialId) && materialId > 0 ? materialId : null
  } catch (error) {
    item.status = 'error'
    item.errorMessage = getErrorMessage(error, '上传失败，请稍后重试。')
    return null
  }
}

const finalizeBatchRun = (newSuccessIds: number[]) => {
  const totalInQueue = queue.value.length
  const anyFailed = queue.value.some((item) => item.status === 'error')
  const anyPending = queue.value.some((item) => item.status === 'pending')

  if (totalInQueue === 1 && newSuccessIds.length === 1 && !anyFailed) {
    emit('update:modelValue', false)
    emit('uploaded', newSuccessIds[0])
    return
  }

  if (newSuccessIds.length > 0) {
    emit('batch-uploaded', newSuccessIds)
  }

  if (!anyFailed && !anyPending && successCount.value > 0) {
    emit('update:modelValue', false)
  } else if (anyFailed && newSuccessIds.length > 0) {
    ElMessage.warning(`本批成功 ${newSuccessIds.length} 份，失败 ${failedCount.value} 份，可点击重试`)
  } else if (anyFailed) {
    ElMessage.error(`有 ${failedCount.value} 份资料上传失败，请查看原因后重试`)
  }
}

const startUpload = async (mode: 'pending' | 'failed') => {
  if (uploading.value) return
  const targets = queue.value.filter((item) =>
    mode === 'failed' ? item.status === 'error' : item.status === 'pending'
  )
  if (!targets.length) return

  uploading.value = true
  const newSuccessIds: number[] = []
  try {
    for (const item of targets) {
      const id = await uploadOne(item)
      if (id !== null) newSuccessIds.push(id)
    }
    finalizeBatchRun(newSuccessIds)
  } finally {
    uploading.value = false
  }
}

const retrySingleItem = async (uid: string) => {
  if (uploading.value) return
  const target = queue.value.find((item) => item.uid === uid && item.status === 'error')
  if (!target) return
  uploading.value = true
  try {
    const id = await uploadOne(target)
    finalizeBatchRun(id !== null ? [id] : [])
  } finally {
    uploading.value = false
  }
}

const resetQueue = () => {
  if (uploading.value) return
  queue.value = []
  dragDepth = 0
  isDragging.value = false
  if (fileInputRef.value) fileInputRef.value.value = ''
}

const closeDialog = (done?: () => void) => {
  if (uploading.value) return
  if (done) done()
  else emit('update:modelValue', false)
  emit('closed-by-user')
}
</script>

<style scoped>
:global(:root .el-dialog.material-batch-upload-dialog) {
  display: flex;
  flex-direction: column;
  max-height: min(88dvh, 760px);
  overflow: hidden;
}
:global(:root .el-dialog.material-batch-upload-dialog .el-dialog__header),
:global(:root .el-dialog.material-batch-upload-dialog .el-dialog__footer) {
  flex: none;
}
:global(:root .el-dialog.material-batch-upload-dialog .el-dialog__body) {
  flex: 1 1 auto;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
}

.material-dropzone {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 32px 20px 28px;
  border: 1.5px dashed color-mix(in srgb, var(--brand) 35%, var(--line-strong));
  border-radius: var(--radius-lg);
  background: color-mix(in srgb, var(--brand) 3%, var(--panel));
  text-align: center;
  cursor: pointer;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease;
}
.material-dropzone:hover:not(.is-disabled),
.material-dropzone.is-dragover {
  border-color: var(--brand);
  background: var(--brand-light);
}
.material-dropzone:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 2px;
}
.material-dropzone.is-disabled {
  cursor: not-allowed;
  opacity: 0.72;
}
.material-dropzone.is-compact {
  flex-direction: row;
  justify-content: flex-start;
  gap: 12px;
  padding: 14px 16px;
  text-align: left;
}
.material-dropzone__input {
  display: none;
}
.material-library-upload__icon {
  display: grid;
  flex: none;
  place-items: center;
  width: 48px;
  height: 48px;
  border-radius: 14px;
  background: var(--brand-soft);
  color: var(--brand);
}
.material-dropzone.is-compact .material-library-upload__icon {
  width: 36px;
  height: 36px;
  border-radius: 10px;
}
.material-dropzone__copy {
  min-width: 0;
}
.material-dropzone__copy strong {
  display: block;
  color: var(--text);
  font-size: 14.5px;
  font-weight: 600;
}
.material-dropzone.is-compact .material-dropzone__copy strong {
  font-size: 13.5px;
}
.material-dropzone__copy span {
  display: block;
  margin-top: 4px;
  color: var(--muted);
  font-size: 12.5px;
  line-height: 1.45;
}
.material-library-upload__formats {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  margin-top: 8px;
}

.material-queue {
  margin-top: 14px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--bg);
  overflow: hidden;
}
.material-queue__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 9px 12px;
  border-bottom: 1px solid var(--line);
  color: var(--text-secondary);
  font-size: 12.5px;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}
.material-queue__clear {
  padding: 2px 6px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--muted);
  font: inherit;
  font-size: 12px;
  cursor: pointer;
}
.material-queue__clear:hover {
  background: var(--bg-secondary);
  color: var(--text);
}
.material-queue__list {
  display: flex;
  flex-direction: column;
  max-height: 280px;
  margin: 0;
  padding: 4px;
  list-style: none;
  overflow-y: auto;
  overscroll-behavior: contain;
}
.material-queue__item {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 9px 10px;
  border-radius: 9px;
}
.material-queue__item + .material-queue__item {
  border-top: 1px solid color-mix(in srgb, var(--line) 65%, transparent);
}
.material-queue__main {
  display: flex;
  flex: 1 1 auto;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}
.material-queue__top {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
}
.material-queue__name {
  min-width: 0;
  overflow: hidden;
  color: var(--text);
  font-size: 13px;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.material-queue__size {
  flex: none;
  color: var(--muted);
  font-size: 11.5px;
  font-variant-numeric: tabular-nums;
}
.material-queue__status-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 11.5px;
}
.material-queue__status {
  color: var(--muted);
}
.material-queue__status.is-uploading {
  color: var(--brand);
  font-weight: 500;
}
.material-queue__status.is-success {
  color: #16a34a;
  font-weight: 500;
}
.material-queue__status.is-error {
  color: #dc2626;
  font-weight: 500;
}
.material-queue__pct {
  color: var(--brand);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}
.material-queue__error {
  margin: 0;
  color: #dc2626;
  font-size: 11.5px;
  line-height: 1.4;
  overflow-wrap: anywhere;
}
.material-queue__actions {
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: 4px;
}
.material-queue__action-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  padding: 0;
  border: 0;
  border-radius: 7px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
}
.material-queue__action-btn:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.material-library-upload__note {
  margin: 12px 2px 0;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.65;
}
.material-library-dialog__footer {
  display: flex;
  justify-content: flex-end;
  flex-wrap: wrap;
  gap: 10px;
}
.material-library-dialog__footer .el-button {
  margin: 0;
}
@media (max-width: 760px) {
  .material-library-upload__note {
    display: none;
  }
}
</style>
