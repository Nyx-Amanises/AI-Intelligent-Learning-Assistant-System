<template>
  <el-dialog
    v-model="visible"
    title="上传书籍到学习资料库"
    :width="uploadMode === 'batch' ? 'min(780px, 95vw)' : 'min(620px, 94vw)'"
    align-center
    append-to-body
    :close-on-click-modal="!isBusy"
    :close-on-press-escape="!isBusy"
    class="admin-book-upload-dialog"
    @closed="resetAll"
  >
    <div class="upload-mode-switch" role="tablist" aria-label="上传模式">
      <button
        type="button"
        role="tab"
        :aria-selected="uploadMode === 'single'"
        :disabled="isBusy"
        :class="{ 'is-active': uploadMode === 'single' }"
        @click="uploadMode = 'single'"
      >
        单本上传
      </button>
      <button
        type="button"
        role="tab"
        :aria-selected="uploadMode === 'batch'"
        :disabled="isBusy"
        :class="{ 'is-active': uploadMode === 'batch' }"
        @click="uploadMode = 'batch'"
      >
        批量上传
      </button>
    </div>

    <AdminResourceBatchUploadPanel
      v-if="uploadMode === 'batch'"
      ref="batchPanelRef"
      @busy-change="batchBusy = $event"
      @batch-uploaded="handleBatchUploaded"
    />

    <form v-show="uploadMode === 'single'" class="upload-form" @submit.prevent="submitUpload">
      <div class="upload-form__files">
        <div class="upload-dropzone" :class="{ 'has-file': Boolean(bookFile) }" @click="triggerBookInput">
          <input
            ref="bookInputRef"
            type="file"
            accept=".pdf,.txt,.md,application/pdf,text/plain,text/markdown"
            class="upload-hidden-input"
            @change="onBookFileChange"
          />
          <template v-if="bookFile">
            <div class="upload-file-picked">
              <div class="upload-file-picked__meta">
                <strong :title="bookFile.name">{{ bookFile.name }}</strong>
                <span>{{ formatFileSize(bookFile.size) }}</span>
              </div>
              <button
                type="button"
                class="upload-clear-btn"
                aria-label="重新选择书籍文件"
                :disabled="submitting || autofilling"
                @click.stop="clearBookFile"
              >
                <AppIcon name="close" :size="15" />
              </button>
            </div>
          </template>
          <template v-else>
            <div class="upload-dropzone__placeholder">
              <AppIcon name="upload" :size="22" />
              <strong>点击选择书籍文件（必填）</strong>
              <span>支持 PDF、TXT、Markdown（.md），单文件最大 100MB</span>
            </div>
          </template>
        </div>

        <div class="upload-cover-box" @click="triggerCoverInput">
          <input
            ref="coverInputRef"
            type="file"
            accept=".jpg,.jpeg,.png,.webp,image/jpeg,image/png,image/webp"
            class="upload-hidden-input"
            @change="onCoverFileChange"
          />
          <img v-if="coverPreviewUrl" :src="coverPreviewUrl" alt="封面预览" class="upload-cover-box__img" />
          <div v-else class="upload-cover-box__empty">
            <AppIcon name="book-open" :size="20" />
            <span>自定义封面</span>
            <small>选填 · PDF 自动截首页</small>
          </div>
          <button
            v-if="coverFile"
            type="button"
            class="upload-cover-box__clear"
            aria-label="移除自定义封面"
            @click.stop="clearCoverFile"
          >
            <AppIcon name="close" :size="13" />
          </button>
        </div>
      </div>

      <div class="upload-ai-bar" :class="{ 'is-filled': hasAutofilled }">
        <div class="upload-ai-bar__info">
          <div class="upload-ai-bar__head">
            <AppIcon name="spark" :size="15" />
            <strong>AI 辅助填写资料信息</strong>
            <span v-if="aiModelLabel" class="upload-ai-bar__model">{{ aiModelLabel }}</span>
          </div>
          <p class="upload-ai-bar__desc">{{ aiStatusMessage }}</p>
        </div>
        <el-button
          size="small"
          type="primary"
          plain
          class="upload-ai-bar__btn"
          :loading="autofilling"
          :disabled="submitting || (!bookFile && !form.title.trim())"
          @click="runAiAutofill"
        >
          {{ autofilling ? 'AI 识别中…' : hasAutofilled ? '重新识别' : 'AI 智能填写' }}
        </el-button>
      </div>

      <div class="upload-grid">
        <label class="upload-field upload-field--full">
          <span>
            书名 <em>*</em>
            <i v-if="aiFilledFields.has('title')" class="upload-ai-pill">AI</i>
          </span>
          <el-input
            v-model="form.title"
            maxlength="200"
            placeholder="选择文件后自动填充，可修改"
            @input="markManualEdit('title')"
          />
        </label>

        <label class="upload-field">
          <span>
            所属学科 <em>*</em>
            <i v-if="aiFilledFields.has('subject')" class="upload-ai-pill">AI</i>
          </span>
          <el-select
            v-model="form.subject"
            filterable
            allow-create
            default-first-option
            placeholder="选择或输入学科"
            @change="markManualEdit('subject')"
          >
            <el-option
              v-for="item in subjectOptions"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </label>

        <label class="upload-field">
          <span>
            资源类别
            <i v-if="aiFilledFields.has('resourceKind')" class="upload-ai-pill">AI</i>
          </span>
          <el-select v-model="form.resourceKind" @change="markManualEdit('resourceKind')">
            <el-option
              v-for="kind in RESOURCE_BROWSE_KINDS"
              :key="kind.value"
              :label="kind.label"
              :value="kind.value"
            />
          </el-select>
        </label>

        <label class="upload-field">
          <span>
            作者
            <i v-if="aiFilledFields.has('author')" class="upload-ai-pill">AI</i>
          </span>
          <el-input
            v-model="form.author"
            maxlength="200"
            placeholder="例如：严蔚敏 / 吴伟民"
            @input="markManualEdit('author')"
          />
        </label>

        <label class="upload-field">
          <span>
            出版社 / 来源
            <i v-if="aiFilledFields.has('publisher')" class="upload-ai-pill">AI</i>
          </span>
          <el-input
            v-model="form.publisher"
            maxlength="200"
            placeholder="例如：高等教育出版社"
            @input="markManualEdit('publisher')"
          />
        </label>

        <label class="upload-field">
          <span>
            出版年份
            <i v-if="aiFilledFields.has('publicationYear')" class="upload-ai-pill">AI</i>
          </span>
          <el-input
            v-model="form.publicationYear"
            maxlength="4"
            placeholder="例如：2024（选填）"
            @input="markManualEdit('publicationYear')"
          />
        </label>

        <label class="upload-field">
          <span>
            ISBN（13位）
            <i v-if="aiFilledFields.has('isbn')" class="upload-ai-pill">AI</i>
          </span>
          <el-input
            v-model="form.isbn"
            maxlength="20"
            placeholder="选填，如 9787040511888"
            @input="markManualEdit('isbn')"
          />
        </label>

        <label class="upload-field upload-field--full">
          <span>
            核心知识点
            <i v-if="aiFilledFields.has('knowledgePoints')" class="upload-ai-pill">AI</i>
          </span>
          <el-input
            v-model="form.knowledgePoints"
            maxlength="500"
            placeholder="多个知识点用英文逗号分隔，留空默认使用学科名"
            @input="markManualEdit('knowledgePoints')"
          />
        </label>

        <label class="upload-field upload-field--full">
          <span>
            书籍简介
            <i v-if="aiFilledFields.has('summary')" class="upload-ai-pill">AI</i>
          </span>
          <el-input
            v-model="form.summary"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            placeholder="留空时系统将根据书名与正文自动生成简要介绍"
            @input="markManualEdit('summary')"
          />
        </label>
      </div>

      <div class="upload-footer-options">
        <div class="upload-difficulty">
          <span>
            难度
            <i v-if="aiFilledFields.has('difficultyLevel')" class="upload-ai-pill">AI</i>
          </span>
          <el-rate v-model="form.difficultyLevel" :max="5" @change="markManualEdit('difficultyLevel')" />
        </div>
        <label class="upload-publish-toggle">
          <el-switch v-model="form.publishNow" />
          <span>上传后立即上架展示</span>
        </label>
      </div>
      <div v-if="submitting" class="upload-progress-bar" role="status" aria-live="polite">
        <div class="upload-progress-bar__head">
          <span>{{ uploadStatusText }}</span>
          <strong>{{ uploadPercent }}%</strong>
        </div>
        <el-progress
          :percentage="uploadPercent"
          :indeterminate="uploadPhase === 'parsing'"
          :show-text="false"
          :stroke-width="6"
        />
      </div>
    </form>

    <template #footer>
      <div v-if="uploadMode === 'batch'" class="upload-dialog-actions">
        <el-button :disabled="batchBusy" @click="visible = false">{{
          batchPanelRef && !batchPanelRef.pendingCount && !batchPanelRef.failedCount && batchPanelRef.successCount > 0
            ? '完成'
            : '取消'
        }}</el-button>
        <el-button
          v-if="batchPanelRef && batchPanelRef.failedCount > 0 && !batchBusy"
          type="primary"
          plain
          @click="batchPanelRef?.startBatchUpload('failed')"
        >
          重试失败项（{{ batchPanelRef.failedCount }} 本）
        </el-button>
        <el-button
          type="primary"
          :loading="Boolean(batchPanelRef?.uploading)"
          :disabled="batchBusy || !batchPanelRef || batchPanelRef.pendingCount === 0"
          @click="batchPanelRef?.startBatchUpload('pending')"
        >
          {{ batchUploadButtonText }}
        </el-button>
      </div>
      <div v-else class="upload-dialog-actions">
        <el-button :disabled="submitting || autofilling" @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" :disabled="autofilling" @click="submitUpload">
          {{ submitButtonText }}
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, onUnmounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import AppIcon from '@/components/AppIcon.vue'
import {
  autofillAdminResourceApi,
  uploadAdminResourceApi,
  type AdminResourceAutofillVO,
  type ResourceKind,
  type ResourceVO
} from '@/api/modules/resource'
import { extractResourceSample, type ExtractedResourceSample } from '@/utils/resourceSampleExtractor'
import AdminResourceBatchUploadPanel from './AdminResourceBatchUploadPanel.vue'
import { RESOURCE_BROWSE_KINDS, RESOURCE_SUBJECTS } from './resourceHelpers'

type EditableFieldKey =
  | 'title'
  | 'subject'
  | 'resourceKind'
  | 'author'
  | 'publisher'
  | 'publicationYear'
  | 'isbn'
  | 'knowledgePoints'
  | 'summary'
  | 'difficultyLevel'

const props = defineProps<{
  modelValue: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  uploaded: [item: ResourceVO]
  'batch-uploaded': [items: ResourceVO[]]
}>()

const uploadMode = ref<'single' | 'batch'>('single')
const batchBusy = ref(false)
const batchPanelRef = ref<InstanceType<typeof AdminResourceBatchUploadPanel>>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const subjectOptions = computed(() => RESOURCE_SUBJECTS.filter((item) => Boolean(item.value)))

const bookInputRef = ref<HTMLInputElement>()
const coverInputRef = ref<HTMLInputElement>()
const bookFile = ref<File | null>(null)
const coverFile = ref<File | null>(null)
const coverPreviewUrl = ref('')
const submitting = ref(false)
const uploadPercent = ref(0)
const uploadPhase = ref<'idle' | 'uploading' | 'parsing'>('idle')
const autofilling = ref(false)
const autofillPhase = ref<'idle' | 'extracting' | 'calling'>('idle')
const hasAutofilled = ref(false)
const aiNote = ref('')
const aiModelLabel = ref('')
const aiFilledFields = ref<Set<EditableFieldKey>>(new Set())
const manualEditedFields = new Set<EditableFieldKey>()
let cachedSample: ExtractedResourceSample | null = null
let autofillSeq = 0

const form = reactive<{
  title: string
  subject: string
  resourceKind: ResourceKind
  author: string
  publisher: string
  publicationYear: string
  isbn: string
  knowledgePoints: string
  summary: string
  difficultyLevel: number
  publishNow: boolean
}>({
  title: '',
  subject: '计算机',
  resourceKind: 'TEXTBOOK',
  author: '',
  publisher: '',
  publicationYear: '',
  isbn: '',
  knowledgePoints: '',
  summary: '',
  difficultyLevel: 3,
  publishNow: true
})

const uploadStatusText = computed(() => {
  if (uploadPhase.value === 'parsing') {
    return '文件已传完，服务端正在生成封面并提取全文入库…'
  }
  return '正在上传书籍文件至服务器（请勿刷新或关闭当前标签页）…'
})

const isBusy = computed(() => submitting.value || autofilling.value || batchBusy.value)

const batchUploadButtonText = computed(() => {
  const panel = batchPanelRef.value
  if (panel?.uploading) {
    const done = (panel.successCount || 0) + (panel.failedCount || 0)
    return `上传中（${Math.min(done + 1, panel.totalCount || 1)}/${panel.totalCount || 1}）…`
  }
  const pending = panel?.pendingCount || 0
  return pending > 0 ? `开始批量上传（${pending} 本）` : '开始批量上传'
})

const handleBatchUploaded = (payload: { items: ResourceVO[]; allDone: boolean }) => {
  emit('batch-uploaded', payload.items)
  if (payload.allDone) {
    visible.value = false
  }
}

const resetAll = () => {
  resetForm()
  batchPanelRef.value?.reset()
  batchBusy.value = false
  uploadMode.value = 'single'
}

const submitButtonText = computed(() => {
  if (!submitting.value) return '确认上传'
  if (uploadPhase.value === 'parsing') return '服务端解析中…'
  return `正在上传 ${uploadPercent.value}%…`
})

const aiStatusMessage = computed(() => {
  if (autofillPhase.value === 'extracting') {
    return '正在本地读取文档前几页与内置属性，不会重复上传大文件…'
  }
  if (autofillPhase.value === 'calling') {
    return '正在调用已配置的 Chat AI 提取书名、作者、出版社、知识点与简介…'
  }
  if (aiNote.value) {
    return aiNote.value
  }
  if (bookFile.value) {
    return '点击右侧按钮调用已配置的 Chat AI 自动填写表单，识别后可任意修改再上传。'
  }
  return '选择书籍文件后，可调用系统已配置的 Chat AI 自动提取书名、作者、出版社、知识点与简介。'
})

const markManualEdit = (field: EditableFieldKey) => {
  manualEditedFields.add(field)
  if (aiFilledFields.value.has(field)) {
    const next = new Set(aiFilledFields.value)
    next.delete(field)
    aiFilledFields.value = next
  }
}

const resetAiState = () => {
  autofillSeq += 1
  autofilling.value = false
  autofillPhase.value = 'idle'
  hasAutofilled.value = false
  aiNote.value = ''
  aiModelLabel.value = ''
  aiFilledFields.value = new Set()
  cachedSample = null
}

const triggerBookInput = () => {
  if (!submitting.value && !autofilling.value) bookInputRef.value?.click()
}

const triggerCoverInput = () => {
  if (!submitting.value && !autofilling.value) coverInputRef.value?.click()
}

const revokeCoverPreview = () => {
  if (coverPreviewUrl.value) {
    URL.revokeObjectURL(coverPreviewUrl.value)
    coverPreviewUrl.value = ''
  }
}

const clearBookFile = () => {
  bookFile.value = null
  resetAiState()
  if (bookInputRef.value) bookInputRef.value.value = ''
}

const clearCoverFile = () => {
  coverFile.value = null
  revokeCoverPreview()
  if (coverInputRef.value) coverInputRef.value.value = ''
}

const onBookFileChange = (event: Event) => {
  const input = event.target as HTMLInputElement
  const picked = input.files?.[0]
  if (!picked) return
  if (picked.size > 100 * 1024 * 1024) {
    ElMessage.warning('书籍文件大小不能超过 100MB')
    input.value = ''
    return
  }
  if (!/\.(pdf|txt|md)$/i.test(picked.name)) {
    ElMessage.warning('仅支持 PDF、TXT 或 Markdown (.md) 文件')
    input.value = ''
    return
  }
  bookFile.value = picked
  resetAiState()
  if (!form.title.trim()) {
    form.title = picked.name.replace(/\.(pdf|txt|md)$/i, '').replace(/_/g, ' ').trim()
  }
}

const applyAiAutofillResult = (data: AdminResourceAutofillVO) => {
  const nextAiFields = new Set(aiFilledFields.value)
  const shouldApply = (field: EditableFieldKey, currentEmpty: boolean) =>
    !manualEditedFields.has(field) || currentEmpty

  let filledCount = 0

  if (data.title?.trim() && shouldApply('title', !form.title.trim())) {
    form.title = data.title.trim()
    nextAiFields.add('title')
    filledCount += 1
  }
  if (data.subject?.trim() && shouldApply('subject', !form.subject.trim())) {
    form.subject = data.subject.trim()
    nextAiFields.add('subject')
    filledCount += 1
  }
  if (
    data.resourceKind &&
    RESOURCE_BROWSE_KINDS.some((k) => k.value === data.resourceKind) &&
    shouldApply('resourceKind', false)
  ) {
    form.resourceKind = data.resourceKind
    nextAiFields.add('resourceKind')
    filledCount += 1
  }
  if (data.author?.trim() && shouldApply('author', !form.author.trim())) {
    form.author = data.author.trim()
    nextAiFields.add('author')
    filledCount += 1
  }
  if (data.publisher?.trim() && shouldApply('publisher', !form.publisher.trim())) {
    form.publisher = data.publisher.trim()
    nextAiFields.add('publisher')
    filledCount += 1
  }
  if (data.publicationYear && shouldApply('publicationYear', !form.publicationYear.trim())) {
    form.publicationYear = String(data.publicationYear)
    nextAiFields.add('publicationYear')
    filledCount += 1
  }
  if (data.isbn?.trim() && shouldApply('isbn', !form.isbn.trim())) {
    form.isbn = data.isbn.trim()
    nextAiFields.add('isbn')
    filledCount += 1
  }
  if (data.knowledgePoints?.trim() && shouldApply('knowledgePoints', !form.knowledgePoints.trim())) {
    form.knowledgePoints = data.knowledgePoints.trim()
    nextAiFields.add('knowledgePoints')
    filledCount += 1
  }
  if (data.summary?.trim() && shouldApply('summary', !form.summary.trim())) {
    form.summary = data.summary.trim()
    nextAiFields.add('summary')
    filledCount += 1
  }
  if (
    typeof data.difficultyLevel === 'number' &&
    data.difficultyLevel >= 1 &&
    data.difficultyLevel <= 5 &&
    shouldApply('difficultyLevel', false)
  ) {
    form.difficultyLevel = Math.round(data.difficultyLevel)
    nextAiFields.add('difficultyLevel')
    filledCount += 1
  }

  aiFilledFields.value = nextAiFields
  hasAutofilled.value = true
  aiModelLabel.value = data.modelName || ''
  aiNote.value =
    data.note ||
    `AI 已自动填充 ${filledCount} 项信息，请核对并按需修改后点击确认上传。`
  return filledCount
}

const runAiAutofill = async () => {
  if (autofilling.value || submitting.value) return
  if (!bookFile.value && !form.title.trim()) {
    ElMessage.warning('请先选择书籍文件或填写书名')
    return
  }

  const currentSeq = ++autofillSeq
  autofilling.value = true
  try {
    let sample = cachedSample
    if (bookFile.value && !sample) {
      autofillPhase.value = 'extracting'
      try {
        sample = await extractResourceSample(bookFile.value)
        if (currentSeq !== autofillSeq) return
        cachedSample = sample
      } catch {
        // 浏览器端提取 PDF 文本失败时，仍可降级仅使用文件名与已有书名让 Chat AI 推断。
        sample = {
          fileName: bookFile.value.name,
          fileType: bookFile.value.name.toLowerCase().endsWith('.pdf')
            ? 'PDF'
            : bookFile.value.name.toLowerCase().endsWith('.md')
              ? 'MD'
              : 'TXT',
          sampleText: ''
        }
      }
    }

    if (currentSeq !== autofillSeq) return
    autofillPhase.value = 'calling'

    const resp = await autofillAdminResourceApi({
      fileName: sample?.fileName || bookFile.value?.name,
      fileType: sample?.fileType,
      pageCount: sample?.pageCount,
      pdfTitle: sample?.pdfTitle,
      pdfAuthor: sample?.pdfAuthor,
      pdfSubject: sample?.pdfSubject,
      pdfKeywords: sample?.pdfKeywords,
      sampleText: sample?.sampleText,
      existingTitle: manualEditedFields.has('title') ? form.title.trim() || undefined : undefined
    })

    if (currentSeq !== autofillSeq) return
    const payload = resp.data.data
    if (!payload) {
      ElMessage.warning('AI 未返回可用的编目信息，请手动填写')
      return
    }
    const filledCount = applyAiAutofillResult(payload)
    if (sample?.isScannedPdf) {
      ElMessage.info(`已填充 ${filledCount} 项（该 PDF 未检测到文字层，请重点核对）`)
    } else if (payload.mockFallback) {
      ElMessage.info(`Mock 模式已规则补全 ${filledCount} 项，请核对修改`)
    } else {
      ElMessage.success(`AI 已智能填写 ${filledCount} 项信息，核对无误后即可确认上传`)
    }
  } catch (err: unknown) {
    if (currentSeq !== autofillSeq) return
    const e = err as { response?: { data?: { message?: string } }; message?: string }
    const msg = e?.response?.data?.message || e?.message || 'AI 智能填写失败，请检查 AI 配置或稍后重试'
    ElMessage.error(msg)
  } finally {
    if (currentSeq === autofillSeq) {
      autofilling.value = false
      autofillPhase.value = 'idle'
    }
  }
}

const onCoverFileChange = (event: Event) => {
  const input = event.target as HTMLInputElement
  const picked = input.files?.[0]
  if (!picked) return
  if (picked.size > 5 * 1024 * 1024) {
    ElMessage.warning('封面图片不能超过 5MB')
    input.value = ''
    return
  }
  if (!/\.(jpe?g|png|webp)$/i.test(picked.name)) {
    ElMessage.warning('封面图片仅支持 JPG、PNG 或 WebP 格式')
    input.value = ''
    return
  }
  revokeCoverPreview()
  coverFile.value = picked
  coverPreviewUrl.value = URL.createObjectURL(picked)
}

const formatFileSize = (bytes: number) => {
  if (bytes >= 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(2)} MB`
  if (bytes >= 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${bytes} B`
}

const resetForm = () => {
  clearBookFile()
  clearCoverFile()
  manualEditedFields.clear()
  form.title = ''
  form.subject = '计算机'
  form.resourceKind = 'TEXTBOOK'
  form.author = ''
  form.publisher = ''
  form.publicationYear = ''
  form.isbn = ''
  form.knowledgePoints = ''
  form.summary = ''
  form.difficultyLevel = 3
  form.publishNow = true
}

const submitUpload = async () => {
  if (submitting.value) return
  if (!bookFile.value) {
    ElMessage.warning('请先选择要上传的书籍文件')
    return
  }
  if (!form.title.trim()) {
    ElMessage.warning('请填写书名')
    return
  }
  if (!form.subject.trim()) {
    ElMessage.warning('请选择或填写所属学科')
    return
  }

  const yearText = form.publicationYear.trim()
  if (yearText && !/^\d{4}$/.test(yearText)) {
    ElMessage.warning('出版年份请输入 4 位数字，或留空')
    return
  }

  const fd = new FormData()
  fd.append('file', bookFile.value)
  if (coverFile.value) fd.append('coverFile', coverFile.value)
  fd.append('title', form.title.trim())
  fd.append('subject', form.subject.trim())
  fd.append('resourceKind', form.resourceKind)
  if (form.author.trim()) fd.append('author', form.author.trim())
  if (form.publisher.trim()) fd.append('publisher', form.publisher.trim())
  if (yearText) fd.append('publicationYear', yearText)
  if (form.isbn.trim()) fd.append('isbn', form.isbn.trim())
  if (form.knowledgePoints.trim()) fd.append('knowledgePoints', form.knowledgePoints.trim())
  if (form.summary.trim()) fd.append('summary', form.summary.trim())
  fd.append('difficultyLevel', String(form.difficultyLevel || 3))
  fd.append('publishNow', String(form.publishNow))

  submitting.value = true
  uploadPercent.value = 0
  uploadPhase.value = 'uploading'
  try {
    const resp = await uploadAdminResourceApi(fd, {
      onUploadProgress: (pct) => {
        uploadPercent.value = pct
        if (pct >= 100) {
          uploadPhase.value = 'parsing'
        }
      }
    })
    uploadPercent.value = 100
    const created = resp.data.data
    if (created.ocrStatus === 'PENDING' || created.ocrStatus === 'PROCESSING') {
      ElMessage.success('书籍已上传！检测到扫描版 PDF，后台正在自动执行本地 OCR 生成双层可搜索文本')
    } else if (created.ocrStatus === 'FAILED') {
      ElMessage.warning(created.ocrMessage || '书籍已上传，但为扫描版 PDF，当前环境未启用本地 OCR 引擎')
    } else {
      ElMessage.success(form.publishNow ? '书籍已上传并上架至学习资料库' : '书籍已保存至草稿箱')
    }
    visible.value = false
    emit('uploaded', created)
  } catch (err: unknown) {
    const e = err as { response?: { data?: { message?: string } }; message?: string }
    const msg = e?.response?.data?.message || e?.message || '上传失败，请检查文件后重试'
    ElMessage.error(msg)
  } finally {
    submitting.value = false
    uploadPhase.value = 'idle'
    uploadPercent.value = 0
  }
}

onUnmounted(() => {
  revokeCoverPreview()
})
</script>

<style scoped>
:global(:root .el-dialog.admin-book-upload-dialog) {
  display: flex;
  flex-direction: column;
  max-height: min(88dvh, 780px);
  overflow: hidden;
}
:global(:root .el-dialog.admin-book-upload-dialog .el-dialog__header),
:global(:root .el-dialog.admin-book-upload-dialog .el-dialog__footer) {
  flex: none;
}
:global(:root .el-dialog.admin-book-upload-dialog .el-dialog__body) {
  flex: 1 1 auto;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
}

.upload-mode-switch {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  margin-bottom: 14px;
  padding: 3px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--bg);
}
.upload-mode-switch button {
  padding: 6px 14px;
  border: 0;
  border-radius: 7px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}
.upload-mode-switch button.is-active {
  background: var(--panel);
  color: var(--brand, #2563eb);
  font-weight: 600;
  box-shadow: 0 1px 3px rgb(15 23 42 / 8%);
}
.upload-mode-switch button:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.upload-form {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.upload-hidden-input {
  display: none;
}

.upload-form__files {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 118px;
  gap: 12px;
  align-items: stretch;
}

.upload-dropzone {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 126px;
  padding: 16px;
  border: 1.5px dashed var(--line-strong);
  border-radius: 12px;
  background: var(--bg);
  cursor: pointer;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease;
}
.upload-dropzone:hover {
  border-color: var(--nav-active, #1677ff);
  background: color-mix(in srgb, var(--nav-active, #1677ff) 5%, var(--bg));
}
.upload-dropzone.has-file {
  border-style: solid;
  border-color: color-mix(in srgb, var(--nav-active, #1677ff) 45%, var(--line));
}

.upload-dropzone__placeholder {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  text-align: center;
  color: var(--text-secondary);
}
.upload-dropzone__placeholder strong {
  color: var(--text);
  font-size: 13.5px;
  font-weight: 600;
}
.upload-dropzone__placeholder span {
  color: var(--muted);
  font-size: 12px;
}

.upload-file-picked {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  width: 100%;
}
.upload-file-picked__meta {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}
.upload-file-picked__meta strong {
  overflow: hidden;
  color: var(--text);
  font-size: 13.5px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.upload-file-picked__meta span {
  color: var(--muted);
  font-size: 12px;
}

.upload-clear-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  flex-shrink: 0;
  padding: 0;
  border: 0;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  cursor: pointer;
}
.upload-clear-btn:hover {
  color: var(--text);
}

.upload-cover-box {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 118px;
  min-height: 126px;
  aspect-ratio: 3 / 4;
  overflow: hidden;
  border: 1.5px dashed var(--line-strong);
  border-radius: 12px;
  background: var(--bg);
  cursor: pointer;
  transition: border-color var(--duration-fast) ease;
}
.upload-cover-box:hover {
  border-color: var(--nav-active, #1677ff);
}
.upload-cover-box__img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.upload-cover-box__empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  padding: 10px 6px;
  text-align: center;
  color: var(--muted);
  font-size: 12px;
}
.upload-cover-box__empty span {
  color: var(--text-secondary);
  font-weight: 500;
}
.upload-cover-box__empty small {
  font-size: 10.5px;
  line-height: 1.3;
}
.upload-cover-box__clear {
  position: absolute;
  top: 5px;
  right: 5px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 22px;
  height: 22px;
  padding: 0;
  border: 0;
  border-radius: 999px;
  background: rgb(15 23 42 / 72%);
  color: #fff;
  cursor: pointer;
}

.upload-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.upload-ai-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 11px 14px;
  border: 1px solid color-mix(in srgb, var(--brand, #2563eb) 22%, var(--line));
  border-radius: 12px;
  background: color-mix(in srgb, var(--brand, #2563eb) 5%, var(--bg));
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease;
}
.upload-ai-bar.is-filled {
  border-color: color-mix(in srgb, var(--brand, #2563eb) 38%, var(--line));
  background: color-mix(in srgb, var(--brand, #2563eb) 7%, var(--bg));
}
.upload-ai-bar__info {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}
.upload-ai-bar__head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  color: var(--text);
  font-size: 13px;
}
.upload-ai-bar__head strong {
  font-weight: 600;
}
.upload-ai-bar__model {
  padding: 1px 7px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--brand, #2563eb) 12%, transparent);
  color: var(--brand, #2563eb);
  font-size: 11px;
  font-weight: 500;
}
.upload-ai-bar__desc {
  margin: 0;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.45;
}
.upload-ai-bar__btn {
  flex-shrink: 0;
}

.upload-ai-pill {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  margin-left: 5px;
  padding: 0 5px;
  border-radius: 4px;
  background: color-mix(in srgb, var(--brand, #2563eb) 14%, transparent);
  color: var(--brand, #2563eb);
  font-size: 10.5px;
  font-style: normal;
  font-weight: 600;
  line-height: 1.5;
  vertical-align: middle;
}

.upload-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.upload-field--full {
  grid-column: 1 / -1;
}
.upload-field > span {
  display: inline-flex;
  align-items: center;
  color: var(--text-secondary);
  font-size: 12.5px;
  font-weight: 500;
}
.upload-field > span em {
  margin-left: 2px;
  color: #ef4444;
  font-style: normal;
}

.upload-footer-options {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding-top: 4px;
}

.upload-difficulty {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: var(--text-secondary);
  font-size: 13px;
}

.upload-publish-toggle {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: var(--text);
  font-size: 13px;
  cursor: pointer;
}

.upload-dialog-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

.upload-progress-bar {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 10px 12px;
  border: 1px solid color-mix(in srgb, var(--brand, #2563eb) 28%, var(--line));
  border-radius: 10px;
  background: color-mix(in srgb, var(--brand, #2563eb) 5%, var(--bg));
}
.upload-progress-bar__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  color: var(--text-secondary);
  font-size: 12.5px;
}
.upload-progress-bar__head strong {
  color: var(--brand, #2563eb);
  font-variant-numeric: tabular-nums;
}

@media (max-width: 560px) {
  .upload-form__files {
    grid-template-columns: 1fr;
  }
  .upload-cover-box {
    width: 100%;
    aspect-ratio: auto;
    min-height: 76px;
  }
  .upload-ai-bar {
    flex-direction: column;
    align-items: stretch;
  }
  .upload-ai-bar__btn {
    align-self: flex-end;
  }
  .upload-grid {
    grid-template-columns: 1fr;
  }
}
</style>
