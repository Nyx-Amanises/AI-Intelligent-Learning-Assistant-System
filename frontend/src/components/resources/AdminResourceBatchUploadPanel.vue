<template>
  <div class="batch-panel">
    <div
      class="batch-dropzone"
      :class="{
        'is-dragover': isDragging,
        'is-compact': items.length > 0,
        'is-disabled': uploading
      }"
      role="button"
      tabindex="0"
      :aria-disabled="uploading"
      aria-label="选择或拖入多本书籍文件（支持 PDF、TXT、MD）"
      @click="triggerBookPicker"
      @keydown.enter.prevent="triggerBookPicker"
      @keydown.space.prevent="triggerBookPicker"
      @dragenter.prevent="onDragEnter"
      @dragover.prevent="onDragOver"
      @dragleave.prevent="onDragLeave"
      @drop.prevent="onDrop"
    >
      <input
        ref="bookInputRef"
        type="file"
        multiple
        accept=".pdf,.txt,.md,application/pdf,text/plain,text/markdown"
        class="batch-hidden-input"
        @change="onBookInputChange"
      />
      <span class="batch-dropzone__icon">
        <AppIcon name="upload" :size="items.length > 0 ? 18 : 22" />
      </span>
      <div class="batch-dropzone__copy">
        <strong>{{ items.length > 0 ? '点击或拖入更多书籍继续添加' : '点击多选或拖入多本书籍文件' }}</strong>
        <span>支持 PDF、TXT、Markdown（.md），单文件最大 100MB，单批最多 {{ MAX_BATCH_COUNT }} 本</span>
      </div>
    </div>

    <section class="batch-defaults" aria-label="批量上传默认设置">
      <div class="batch-defaults__row">
        <label class="batch-defaults__field">
          <span>默认学科</span>
          <el-select
            v-model="defaults.subject"
            filterable
            allow-create
            default-first-option
            size="small"
            :disabled="uploading"
            @change="syncDefaultsToUntouchedItems"
          >
            <el-option
              v-for="item in subjectOptions"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </label>

        <label class="batch-defaults__field">
          <span>默认类别</span>
          <el-select
            v-model="defaults.resourceKind"
            size="small"
            :disabled="uploading"
            @change="syncDefaultsToUntouchedItems"
          >
            <el-option
              v-for="kind in RESOURCE_BROWSE_KINDS"
              :key="kind.value"
              :label="kind.label"
              :value="kind.value"
            />
          </el-select>
        </label>

        <label class="batch-defaults__switch">
          <el-switch
            v-model="defaults.publishNow"
            size="small"
            :disabled="uploading"
            @change="syncDefaultsToUntouchedItems"
          />
          <span>{{ defaults.publishNow ? '上传后立即上架' : '存为草稿箱' }}</span>
        </label>
      </div>

      <div class="batch-defaults__ai-row">
        <el-checkbox v-model="autoAiFill" :disabled="uploading" @change="onAutoAiToggle">
          添加后逐本自动调用 AI 填写信息（学科、作者、出版社、知识点与简介）
        </el-checkbox>
        <div class="batch-defaults__ai-actions">
          <el-button
            v-if="aiLoopRunning"
            size="small"
            type="warning"
            plain
            @click="stopAiQueue"
          >
            停止识别
          </el-button>
          <el-button
            v-else-if="unfilledCount > 0"
            size="small"
            type="primary"
            plain
            class="batch-ai-all-btn"
            :disabled="uploading || isAnyAiRunning"
            @click="runAiForAllPending"
          >
            <AppIcon name="spark" :size="13" />
            <span>AI 识别全部（{{ unfilledCount }} 本）</span>
          </el-button>
        </div>
      </div>
    </section>

    <section v-if="items.length > 0" class="batch-queue" aria-label="待上传书籍队列">
      <header class="batch-queue__head">
        <span>{{ summaryText }}</span>
        <button v-if="!busy" type="button" class="batch-queue__clear" @click="reset">清空列表</button>
      </header>

      <ul class="batch-queue__list">
        <li
          v-for="item in items"
          :key="item.uid"
          class="batch-item"
          :class="[`is-${item.uploadStatus}`, { 'is-expanded': item.expanded }]"
        >
          <div class="batch-item__row">
            <div class="batch-item__info">
              <div class="batch-item__title-line">
                <strong class="batch-item__title" :title="item.form.title || item.file.name">
                  {{ item.form.title || item.file.name }}
                </strong>
                <span class="batch-item__size">{{ formatFileSize(item.file.size) }}</span>
              </div>
              <div class="batch-item__meta">
                <span class="batch-chip">{{ item.form.subject }}</span>
                <span class="batch-chip">{{ kindLabel(item.form.resourceKind) }}</span>
                <span v-if="item.form.author" class="batch-chip batch-chip--muted">{{ item.form.author }}</span>
                <span class="batch-chip" :class="item.form.publishNow ? 'batch-chip--ok' : 'batch-chip--muted'">
                  {{ item.form.publishNow ? '立即上架' : '草稿' }}
                </span>
                <span v-if="item.aiStatus === 'done'" class="batch-chip batch-chip--ai">AI 已填</span>
                <span v-else-if="item.aiStatus === 'extracting' || item.aiStatus === 'calling'" class="batch-chip batch-chip--ai">
                  {{ item.aiStatus === 'extracting' ? '读取样本中…' : 'AI 识别中…' }}
                </span>
                <span v-else-if="item.aiStatus === 'error'" class="batch-chip batch-chip--err">AI 失败</span>
                <span class="batch-item__status" :class="`is-${item.uploadStatus}`">
                  {{ uploadStatusLabel(item) }}
                </span>
              </div>
              <p v-if="item.uploadStatus === 'error' && item.uploadError" class="batch-item__error">
                {{ item.uploadError }}
              </p>
              <p v-else-if="item.aiStatus === 'error' && item.aiError" class="batch-item__warn">
                AI 提示：{{ item.aiError }}
              </p>
              <el-progress
                v-if="item.uploadStatus === 'uploading' || item.uploadStatus === 'parsing'"
                :percentage="item.uploadPercent"
                :indeterminate="item.uploadStatus === 'parsing'"
                :show-text="false"
                :stroke-width="4"
                class="batch-item__progress"
              />
            </div>

            <div class="batch-item__actions">
              <button
                v-if="item.uploadStatus !== 'success' && !uploading"
                type="button"
                class="batch-item__btn"
                :disabled="item.aiStatus === 'extracting' || item.aiStatus === 'calling' || isAnyAiRunning"
                @click="runAiForItem(item)"
              >
                {{ item.aiStatus === 'done' ? '重识' : 'AI 填写' }}
              </button>
              <button
                v-if="item.uploadStatus !== 'success'"
                type="button"
                class="batch-item__btn batch-item__btn--toggle"
                :disabled="uploading"
                @click="item.expanded = !item.expanded"
              >
                {{ item.expanded ? '收起' : '预览/编辑' }}
              </button>
              <button
                v-if="!uploading && item.uploadStatus === 'error'"
                type="button"
                class="batch-item__icon-btn"
                aria-label="重试上传该书籍"
                title="重试"
                @click="retrySingle(item)"
              >
                <AppIcon name="refresh" :size="14" />
              </button>
              <button
                v-if="!uploading && item.uploadStatus !== 'success'"
                type="button"
                class="batch-item__icon-btn"
                aria-label="从队列移除"
                title="移除"
                @click="removeItem(item.uid)"
              >
                <AppIcon name="close" :size="14" />
              </button>
            </div>
          </div>

          <div v-if="item.expanded && item.uploadStatus !== 'success'" class="batch-item__editor">
            <p class="batch-item__file-ref">
              <span>原文件：{{ item.file.name }}</span>
              <span v-if="item.aiModelLabel" class="batch-item__ai-model">{{ item.aiModelLabel }}</span>
              <span v-if="item.aiNote" class="batch-item__ai-note">{{ item.aiNote }}</span>
            </p>
            <div class="batch-editor-grid">
              <label class="batch-field batch-field--full">
                <span>
                  书名 <em>*</em>
                  <i v-if="item.aiFilledFields.has('title')" class="batch-ai-pill">AI</i>
                </span>
                <el-input
                  v-model="item.form.title"
                  maxlength="200"
                  placeholder="书名"
                  @input="markEdited(item, 'title')"
                />
              </label>

              <label class="batch-field">
                <span>
                  所属学科 <em>*</em>
                  <i v-if="item.aiFilledFields.has('subject')" class="batch-ai-pill">AI</i>
                </span>
                <el-select
                  v-model="item.form.subject"
                  filterable
                  allow-create
                  default-first-option
                  @change="markEdited(item, 'subject')"
                >
                  <el-option
                    v-for="opt in subjectOptions"
                    :key="opt.value"
                    :label="opt.label"
                    :value="opt.value"
                  />
                </el-select>
              </label>

              <label class="batch-field">
                <span>
                  资源类别
                  <i v-if="item.aiFilledFields.has('resourceKind')" class="batch-ai-pill">AI</i>
                </span>
                <el-select v-model="item.form.resourceKind" @change="markEdited(item, 'resourceKind')">
                  <el-option
                    v-for="kind in RESOURCE_BROWSE_KINDS"
                    :key="kind.value"
                    :label="kind.label"
                    :value="kind.value"
                  />
                </el-select>
              </label>

              <label class="batch-field">
                <span>
                  作者
                  <i v-if="item.aiFilledFields.has('author')" class="batch-ai-pill">AI</i>
                </span>
                <el-input
                  v-model="item.form.author"
                  maxlength="200"
                  placeholder="例如：严蔚敏 / 吴伟民"
                  @input="markEdited(item, 'author')"
                />
              </label>

              <label class="batch-field">
                <span>
                  出版社 / 来源
                  <i v-if="item.aiFilledFields.has('publisher')" class="batch-ai-pill">AI</i>
                </span>
                <el-input
                  v-model="item.form.publisher"
                  maxlength="200"
                  placeholder="例如：高等教育出版社"
                  @input="markEdited(item, 'publisher')"
                />
              </label>

              <label class="batch-field">
                <span>
                  出版年份
                  <i v-if="item.aiFilledFields.has('publicationYear')" class="batch-ai-pill">AI</i>
                </span>
                <el-input
                  v-model="item.form.publicationYear"
                  maxlength="4"
                  placeholder="4位年份（选填）"
                  @input="markEdited(item, 'publicationYear')"
                />
              </label>

              <label class="batch-field">
                <span>
                  ISBN（13位）
                  <i v-if="item.aiFilledFields.has('isbn')" class="batch-ai-pill">AI</i>
                </span>
                <el-input
                  v-model="item.form.isbn"
                  maxlength="20"
                  placeholder="选填"
                  @input="markEdited(item, 'isbn')"
                />
              </label>

              <label class="batch-field batch-field--full">
                <span>
                  核心知识点
                  <i v-if="item.aiFilledFields.has('knowledgePoints')" class="batch-ai-pill">AI</i>
                </span>
                <el-input
                  v-model="item.form.knowledgePoints"
                  maxlength="500"
                  placeholder="英文逗号分隔，留空默认使用学科名"
                  @input="markEdited(item, 'knowledgePoints')"
                />
              </label>

              <label class="batch-field batch-field--full">
                <span>
                  书籍简介
                  <i v-if="item.aiFilledFields.has('summary')" class="batch-ai-pill">AI</i>
                </span>
                <el-input
                  v-model="item.form.summary"
                  type="textarea"
                  :rows="2"
                  maxlength="500"
                  show-word-limit
                  placeholder="留空时系统将根据书名与正文自动生成简要介绍"
                  @input="markEdited(item, 'summary')"
                />
              </label>
            </div>

            <div class="batch-editor-foot">
              <div class="batch-editor-difficulty">
                <span>
                  难度
                  <i v-if="item.aiFilledFields.has('difficultyLevel')" class="batch-ai-pill">AI</i>
                </span>
                <el-rate v-model="item.form.difficultyLevel" :max="5" @change="markEdited(item, 'difficultyLevel')" />
              </div>

              <label class="batch-editor-publish">
                <el-switch v-model="item.form.publishNow" size="small" @change="markEdited(item, 'publishNow')" />
                <span>{{ item.form.publishNow ? '立即上架' : '存为草稿' }}</span>
              </label>

              <div class="batch-editor-cover">
                <input
                  :ref="(el) => setCoverInputRef(item.uid, el)"
                  type="file"
                  accept=".jpg,.jpeg,.png,.webp,image/jpeg,image/png,image/webp"
                  class="batch-hidden-input"
                  @change="(e) => onItemCoverChange(item, e)"
                />
                <template v-if="item.coverPreviewUrl">
                  <img :src="item.coverPreviewUrl" alt="封面预览" class="batch-editor-cover__thumb" />
                  <button type="button" class="batch-item__btn" @click="clearItemCover(item)">移除封面</button>
                </template>
                <button v-else type="button" class="batch-item__btn" @click="triggerItemCover(item.uid)">
                  自定义封面
                </button>
              </div>
            </div>
          </div>
        </li>
      </ul>
    </section>

    <div v-else class="batch-empty-hint">
      添加多本书籍后，可逐本预览调整元数据或一键调用 AI 识别，确认无误后再按顺序批量上传入库。
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onUnmounted, reactive, ref, watch } from 'vue'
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
  | 'publishNow'

interface BatchBookItem {
  uid: string
  file: File
  coverFile: File | null
  coverPreviewUrl: string
  uploadStatus: 'pending' | 'uploading' | 'parsing' | 'success' | 'error'
  uploadPercent: number
  uploadError?: string
  uploadedResource?: ResourceVO
  aiStatus: 'idle' | 'extracting' | 'calling' | 'done' | 'error'
  aiModelLabel: string
  aiNote: string
  aiError?: string
  aiFilledFields: Set<EditableFieldKey>
  manualEditedFields: Set<EditableFieldKey>
  cachedSample: ExtractedResourceSample | null
  expanded: boolean
  form: {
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
  }
}

const ACCEPTED_BOOK_RE = /\.(pdf|txt|md)$/i
const MAX_BOOK_BYTES = 100 * 1024 * 1024
const MAX_COVER_BYTES = 5 * 1024 * 1024
const MAX_BATCH_COUNT = 30

const emit = defineEmits<{
  'busy-change': [busy: boolean]
  'batch-uploaded': [payload: { items: ResourceVO[]; allDone: boolean }]
}>()

const subjectOptions = computed(() => RESOURCE_SUBJECTS.filter((item) => Boolean(item.value)))

const bookInputRef = ref<HTMLInputElement>()
const coverInputMap = new Map<string, HTMLInputElement>()
const items = ref<BatchBookItem[]>([])
const autoAiFill = ref(false)
const uploading = ref(false)
const aiLoopRunning = ref(false)
const singleAiRunning = ref(false)
const isDragging = ref(false)
let dragDepth = 0
let uidSeq = 0
let aiRunToken = 0
let stopAiFlag = false

const defaults = reactive<{
  subject: string
  resourceKind: ResourceKind
  publishNow: boolean
}>({
  subject: '计算机',
  resourceKind: 'TEXTBOOK',
  publishNow: true
})

const pendingCount = computed(() => items.value.filter((i) => i.uploadStatus === 'pending').length)
const successCount = computed(() => items.value.filter((i) => i.uploadStatus === 'success').length)
const failedCount = computed(() => items.value.filter((i) => i.uploadStatus === 'error').length)
const aiDoneCount = computed(() => items.value.filter((i) => i.aiStatus === 'done').length)
const unfilledCount = computed(
  () => items.value.filter((i) => i.uploadStatus !== 'success' && i.aiStatus !== 'done').length
)
const isAnyAiRunning = computed(() => aiLoopRunning.value || singleAiRunning.value)
const busy = computed(() => uploading.value || isAnyAiRunning.value)

watch(busy, (val) => emit('busy-change', val))

const summaryText = computed(() => {
  const parts = [`共 ${items.value.length} 本`]
  if (aiDoneCount.value > 0) parts.push(`AI 已填 ${aiDoneCount.value}`)
  if (successCount.value > 0) parts.push(`已上传 ${successCount.value}`)
  if (failedCount.value > 0) parts.push(`失败 ${failedCount.value}`)
  if (pendingCount.value > 0) parts.push(`待上传 ${pendingCount.value}`)
  return parts.join(' · ')
})

const kindLabel = (kind: ResourceKind) => RESOURCE_BROWSE_KINDS.find((k) => k.value === kind)?.label || '教材'

const formatFileSize = (bytes: number) => {
  if (bytes >= 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(2)} MB`
  if (bytes >= 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${bytes} B`
}

const uploadStatusLabel = (item: BatchBookItem) => {
  switch (item.uploadStatus) {
    case 'uploading':
      return `上传中 ${item.uploadPercent}%`
    case 'parsing':
      return '服务端解析中…'
    case 'success':
      return item.uploadedResource?.ocrStatus === 'PENDING' || item.uploadedResource?.ocrStatus === 'PROCESSING'
        ? '已上传（OCR 队列中）'
        : '已上传入库'
    case 'error':
      return '上传失败'
    default:
      return '待上传'
  }
}

const fileSignature = (file: File) => `${file.name}::${file.size}::${file.lastModified}`

const inferTitleFromName = (name: string) =>
  name.replace(/\.(pdf|txt|md)$/i, '').replace(/_/g, ' ').trim()

const setCoverInputRef = (uid: string, el: unknown) => {
  if (el instanceof HTMLInputElement) coverInputMap.set(uid, el)
  else coverInputMap.delete(uid)
}

const triggerBookPicker = () => {
  if (!uploading.value) bookInputRef.value?.click()
}

const triggerItemCover = (uid: string) => {
  coverInputMap.get(uid)?.click()
}

const revokeItemCover = (item: BatchBookItem) => {
  if (item.coverPreviewUrl) {
    URL.revokeObjectURL(item.coverPreviewUrl)
    item.coverPreviewUrl = ''
  }
}

const clearItemCover = (item: BatchBookItem) => {
  item.coverFile = null
  revokeItemCover(item)
  const input = coverInputMap.get(item.uid)
  if (input) input.value = ''
}

const onItemCoverChange = (item: BatchBookItem, event: Event) => {
  const input = event.target as HTMLInputElement
  const picked = input.files?.[0]
  if (!picked) return
  if (picked.size > MAX_COVER_BYTES) {
    ElMessage.warning('封面图片不能超过 5MB')
    input.value = ''
    return
  }
  if (!/\.(jpe?g|png|webp)$/i.test(picked.name)) {
    ElMessage.warning('封面图片仅支持 JPG、PNG 或 WebP 格式')
    input.value = ''
    return
  }
  revokeItemCover(item)
  item.coverFile = picked
  item.coverPreviewUrl = URL.createObjectURL(picked)
}

const markEdited = (item: BatchBookItem, field: EditableFieldKey) => {
  item.manualEditedFields.add(field)
  if (item.aiFilledFields.has(field)) {
    const next = new Set(item.aiFilledFields)
    next.delete(field)
    item.aiFilledFields = next
  }
}

const syncDefaultsToUntouchedItems = () => {
  for (const item of items.value) {
    if (item.uploadStatus === 'success') continue
    if (!item.manualEditedFields.has('subject') && !item.aiFilledFields.has('subject')) {
      item.form.subject = defaults.subject
    }
    if (!item.manualEditedFields.has('resourceKind') && !item.aiFilledFields.has('resourceKind')) {
      item.form.resourceKind = defaults.resourceKind
    }
    if (!item.manualEditedFields.has('publishNow')) {
      item.form.publishNow = defaults.publishNow
    }
  }
}

const addFiles = (incoming: FileList | File[]) => {
  if (uploading.value) return
  const files = Array.from(incoming)
  if (!files.length) return

  const existing = new Set(items.value.map((i) => fileSignature(i.file)))
  const added: BatchBookItem[] = []
  let unsupported = 0
  let oversized = 0
  let duplicated = 0
  let overflowed = 0

  for (const file of files) {
    if (!ACCEPTED_BOOK_RE.test(file.name)) {
      unsupported += 1
      continue
    }
    if (file.size > MAX_BOOK_BYTES) {
      oversized += 1
      continue
    }
    const sig = fileSignature(file)
    if (existing.has(sig)) {
      duplicated += 1
      continue
    }
    if (items.value.length + added.length >= MAX_BATCH_COUNT) {
      overflowed += 1
      continue
    }
    existing.add(sig)
    added.push({
      uid: `book-${++uidSeq}`,
      file,
      coverFile: null,
      coverPreviewUrl: '',
      uploadStatus: 'pending',
      uploadPercent: 0,
      aiStatus: 'idle',
      aiModelLabel: '',
      aiNote: '',
      aiFilledFields: new Set(),
      manualEditedFields: new Set(),
      cachedSample: null,
      expanded: false,
      form: {
        title: inferTitleFromName(file.name),
        subject: defaults.subject,
        resourceKind: defaults.resourceKind,
        author: '',
        publisher: '',
        publicationYear: '',
        isbn: '',
        knowledgePoints: '',
        summary: '',
        difficultyLevel: 3,
        publishNow: defaults.publishNow
      }
    })
  }

  const warnings: string[] = []
  if (unsupported > 0) warnings.push(`${unsupported} 个文件格式不支持（仅 PDF/TXT/MD）`)
  if (oversized > 0) warnings.push(`${oversized} 个文件超过 100MB`)
  if (duplicated > 0) warnings.push(`${duplicated} 个重复文件已跳过`)
  if (overflowed > 0) warnings.push(`单批最多支持 ${MAX_BATCH_COUNT} 本，已跳过 ${overflowed} 个`)
  if (warnings.length) ElMessage.warning(warnings.join('；'))

  if (added.length) {
    items.value.push(...added)
    if (autoAiFill.value && !aiLoopRunning.value && !singleAiRunning.value) {
      void runAiLoop(added.map((i) => i.uid))
    }
  }
}

const onBookInputChange = (event: Event) => {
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
  if (event.dataTransfer?.files?.length) addFiles(event.dataTransfer.files)
}

const removeItem = (uid: string) => {
  if (uploading.value) return
  const target = items.value.find((i) => i.uid === uid)
  if (target) revokeItemCover(target)
  coverInputMap.delete(uid)
  items.value = items.value.filter((i) => i.uid !== uid)
}

const applyAiResultToItem = (item: BatchBookItem, data: AdminResourceAutofillVO) => {
  const nextAiFields = new Set(item.aiFilledFields)
  const shouldApply = (field: EditableFieldKey, currentEmpty: boolean) =>
    !item.manualEditedFields.has(field) || currentEmpty

  if (data.title?.trim() && shouldApply('title', !item.form.title.trim())) {
    item.form.title = data.title.trim()
    nextAiFields.add('title')
  }
  if (data.subject?.trim() && shouldApply('subject', !item.form.subject.trim())) {
    item.form.subject = data.subject.trim()
    nextAiFields.add('subject')
  }
  if (
    data.resourceKind &&
    RESOURCE_BROWSE_KINDS.some((k) => k.value === data.resourceKind) &&
    shouldApply('resourceKind', false)
  ) {
    item.form.resourceKind = data.resourceKind
    nextAiFields.add('resourceKind')
  }
  if (data.author?.trim() && shouldApply('author', !item.form.author.trim())) {
    item.form.author = data.author.trim()
    nextAiFields.add('author')
  }
  if (data.publisher?.trim() && shouldApply('publisher', !item.form.publisher.trim())) {
    item.form.publisher = data.publisher.trim()
    nextAiFields.add('publisher')
  }
  if (data.publicationYear && shouldApply('publicationYear', !item.form.publicationYear.trim())) {
    item.form.publicationYear = String(data.publicationYear)
    nextAiFields.add('publicationYear')
  }
  if (data.isbn?.trim() && shouldApply('isbn', !item.form.isbn.trim())) {
    item.form.isbn = data.isbn.trim()
    nextAiFields.add('isbn')
  }
  if (data.knowledgePoints?.trim() && shouldApply('knowledgePoints', !item.form.knowledgePoints.trim())) {
    item.form.knowledgePoints = data.knowledgePoints.trim()
    nextAiFields.add('knowledgePoints')
  }
  if (data.summary?.trim() && shouldApply('summary', !item.form.summary.trim())) {
    item.form.summary = data.summary.trim()
    nextAiFields.add('summary')
  }
  if (
    typeof data.difficultyLevel === 'number' &&
    data.difficultyLevel >= 1 &&
    data.difficultyLevel <= 5 &&
    shouldApply('difficultyLevel', false)
  ) {
    item.form.difficultyLevel = Math.round(data.difficultyLevel)
    nextAiFields.add('difficultyLevel')
  }

  item.aiFilledFields = nextAiFields
  item.aiModelLabel = data.modelName || ''
  item.aiNote = data.note || ''
  item.aiError = undefined
  item.aiStatus = 'done'
}

const executeAiAutofill = async (item: BatchBookItem, token: number) => {
  item.aiError = undefined
  let sample = item.cachedSample
  if (!sample) {
    item.aiStatus = 'extracting'
    try {
      sample = await extractResourceSample(item.file)
      if (token !== aiRunToken) return
      item.cachedSample = sample
    } catch {
      sample = {
        fileName: item.file.name,
        fileType: item.file.name.toLowerCase().endsWith('.pdf')
          ? 'PDF'
          : item.file.name.toLowerCase().endsWith('.md')
            ? 'MD'
            : 'TXT',
        sampleText: ''
      }
    }
  }

  if (token !== aiRunToken) return
  item.aiStatus = 'calling'
  try {
    const resp = await autofillAdminResourceApi({
      fileName: sample.fileName || item.file.name,
      fileType: sample.fileType,
      pageCount: sample.pageCount,
      pdfTitle: sample.pdfTitle,
      pdfAuthor: sample.pdfAuthor,
      pdfSubject: sample.pdfSubject,
      pdfKeywords: sample.pdfKeywords,
      sampleText: sample.sampleText,
      existingTitle: item.manualEditedFields.has('title') ? item.form.title.trim() || undefined : undefined
    })
    if (token !== aiRunToken) return
    const payload = resp.data.data
    if (!payload) {
      item.aiStatus = 'error'
      item.aiError = 'AI 未返回可用信息'
      return
    }
    applyAiResultToItem(item, payload)
  } catch (err: unknown) {
    if (token !== aiRunToken) return
    const e = err as { response?: { data?: { message?: string } }; message?: string }
    item.aiStatus = 'error'
    item.aiError = e?.response?.data?.message || e?.message || 'AI 识别失败，请检查配置或重试'
  }
}

const runAiLoop = async (targetUids: string[]) => {
  if (uploading.value || aiLoopRunning.value || singleAiRunning.value) return
  const token = ++aiRunToken
  stopAiFlag = false
  aiLoopRunning.value = true
  try {
    for (const uid of targetUids) {
      if (stopAiFlag || token !== aiRunToken) break
      const item = items.value.find((i) => i.uid === uid)
      if (!item || item.uploadStatus === 'success') continue
      await executeAiAutofill(item, token)
    }
  } finally {
    if (token === aiRunToken) {
      aiLoopRunning.value = false
      stopAiFlag = false
    }
  }
}

const runAiForItem = async (item: BatchBookItem) => {
  if (uploading.value || isAnyAiRunning.value || item.uploadStatus === 'success') return
  const token = ++aiRunToken
  singleAiRunning.value = true
  try {
    await executeAiAutofill(item, token)
  } finally {
    if (token === aiRunToken) {
      singleAiRunning.value = false
    }
  }
}

const runAiForAllPending = () => {
  const targetUids = items.value
    .filter((i) => i.uploadStatus !== 'success' && i.aiStatus !== 'done')
    .map((i) => i.uid)
  if (!targetUids.length) return
  void runAiLoop(targetUids)
}

const stopAiQueue = () => {
  stopAiFlag = true
}

const onAutoAiToggle = (checked: unknown) => {
  if (checked === true) {
    const idleUids = items.value
      .filter((i) => i.uploadStatus !== 'success' && i.aiStatus === 'idle')
      .map((i) => i.uid)
    if (idleUids.length && !isAnyAiRunning.value && !uploading.value) {
      void runAiLoop(idleUids)
    }
  } else {
    stopAiFlag = true
  }
}

const buildFormData = (item: BatchBookItem): FormData | string => {
  const title = item.form.title.trim()
  if (!title) return '请填写书名'
  const subject = item.form.subject.trim()
  if (!subject) return '请选择或填写所属学科'
  const yearText = item.form.publicationYear.trim()
  if (yearText && !/^\d{4}$/.test(yearText)) return '出版年份请输入 4 位数字，或留空'

  const fd = new FormData()
  fd.append('file', item.file)
  if (item.coverFile) fd.append('coverFile', item.coverFile)
  fd.append('title', title)
  fd.append('subject', subject)
  fd.append('resourceKind', item.form.resourceKind)
  if (item.form.author.trim()) fd.append('author', item.form.author.trim())
  if (item.form.publisher.trim()) fd.append('publisher', item.form.publisher.trim())
  if (yearText) fd.append('publicationYear', yearText)
  if (item.form.isbn.trim()) fd.append('isbn', item.form.isbn.trim())
  if (item.form.knowledgePoints.trim()) fd.append('knowledgePoints', item.form.knowledgePoints.trim())
  if (item.form.summary.trim()) fd.append('summary', item.form.summary.trim())
  fd.append('difficultyLevel', String(item.form.difficultyLevel || 3))
  fd.append('publishNow', String(item.form.publishNow))
  return fd
}

const uploadOne = async (item: BatchBookItem): Promise<ResourceVO | null> => {
  const built = buildFormData(item)
  if (typeof built === 'string') {
    item.uploadStatus = 'error'
    item.uploadError = built
    item.expanded = true
    return null
  }
  item.uploadStatus = 'uploading'
  item.uploadPercent = 0
  item.uploadError = undefined
  try {
    const resp = await uploadAdminResourceApi(built, {
      onUploadProgress: (pct) => {
        item.uploadPercent = pct
        if (pct >= 100) item.uploadStatus = 'parsing'
      }
    })
    const created = resp.data.data
    item.uploadPercent = 100
    item.uploadStatus = 'success'
    item.uploadedResource = created
    item.expanded = false
    return created
  } catch (err: unknown) {
    const e = err as { response?: { data?: { message?: string } }; message?: string }
    item.uploadStatus = 'error'
    item.uploadError = e?.response?.data?.message || e?.message || '上传失败，请检查文件后重试'
    return null
  }
}

const finalizeUpload = (createdItems: ResourceVO[]) => {
  const anyFailed = items.value.some((i) => i.uploadStatus === 'error')
  const anyPending = items.value.some((i) => i.uploadStatus === 'pending')
  const allDone = !anyFailed && !anyPending && createdItems.length > 0

  if (createdItems.length > 0) {
    emit('batch-uploaded', { items: createdItems, allDone })
  }

  if (allDone) {
    const ocrCount = createdItems.filter((c) => c.ocrStatus === 'PENDING' || c.ocrStatus === 'PROCESSING').length
    const draftCount = createdItems.filter((c) => c.status === 'DRAFT').length
    if (ocrCount > 0) {
      ElMessage.success(`已批量上传 ${createdItems.length} 本书籍，其中 ${ocrCount} 本扫描版正在后台执行 OCR`)
    } else if (draftCount === createdItems.length) {
      ElMessage.success(`已将 ${createdItems.length} 本书籍保存至草稿箱`)
    } else {
      ElMessage.success(`已成功批量上传 ${createdItems.length} 本书籍`)
    }
  } else if (anyFailed && createdItems.length > 0) {
    ElMessage.warning(`本批成功 ${createdItems.length} 本，失败 ${failedCount.value} 本，可调整后重试`)
  } else if (anyFailed) {
    ElMessage.error(`有 ${failedCount.value} 本书籍上传失败，请查看原因并调整后重试`)
  }
}

const startBatchUpload = async (mode: 'pending' | 'failed') => {
  if (uploading.value || isAnyAiRunning.value) return
  const targets = items.value.filter((i) =>
    mode === 'failed' ? i.uploadStatus === 'error' : i.uploadStatus === 'pending'
  )
  if (!targets.length) return

  uploading.value = true
  const createdItems: ResourceVO[] = []
  try {
    for (const item of targets) {
      const created = await uploadOne(item)
      if (created) createdItems.push(created)
    }
    finalizeUpload(createdItems)
  } finally {
    uploading.value = false
  }
}

const retrySingle = async (item: BatchBookItem) => {
  if (uploading.value || isAnyAiRunning.value || item.uploadStatus !== 'error') return
  uploading.value = true
  try {
    const created = await uploadOne(item)
    finalizeUpload(created ? [created] : [])
  } finally {
    uploading.value = false
  }
}

const reset = () => {
  aiRunToken += 1
  stopAiFlag = true
  aiLoopRunning.value = false
  singleAiRunning.value = false
  uploading.value = false
  for (const item of items.value) revokeItemCover(item)
  coverInputMap.clear()
  items.value = []
  dragDepth = 0
  isDragging.value = false
  if (bookInputRef.value) bookInputRef.value.value = ''
}

onUnmounted(() => {
  aiRunToken += 1
  stopAiFlag = true
  for (const item of items.value) revokeItemCover(item)
  coverInputMap.clear()
})

defineExpose({
  busy,
  uploading,
  isAnyAiRunning,
  aiLoopRunning,
  pendingCount,
  failedCount,
  successCount,
  totalCount: computed(() => items.value.length),
  startBatchUpload,
  reset
})
</script>

<style scoped>
.batch-panel {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.batch-hidden-input {
  display: none;
}

.batch-dropzone {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 24px 18px;
  border: 1.5px dashed var(--line-strong);
  border-radius: 12px;
  background: var(--bg);
  text-align: center;
  cursor: pointer;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease;
}
.batch-dropzone:hover:not(.is-disabled),
.batch-dropzone.is-dragover {
  border-color: var(--nav-active, #1677ff);
  background: color-mix(in srgb, var(--nav-active, #1677ff) 5%, var(--bg));
}
.batch-dropzone.is-disabled {
  opacity: 0.7;
  cursor: not-allowed;
}
.batch-dropzone.is-compact {
  flex-direction: row;
  justify-content: flex-start;
  padding: 12px 14px;
  text-align: left;
}
.batch-dropzone__icon {
  display: grid;
  flex: none;
  place-items: center;
  width: 42px;
  height: 42px;
  border-radius: 12px;
  background: color-mix(in srgb, var(--brand, #2563eb) 10%, transparent);
  color: var(--brand, #2563eb);
}
.batch-dropzone.is-compact .batch-dropzone__icon {
  width: 34px;
  height: 34px;
  border-radius: 9px;
}
.batch-dropzone__copy strong {
  display: block;
  color: var(--text);
  font-size: 13.5px;
  font-weight: 600;
}
.batch-dropzone__copy span {
  display: block;
  margin-top: 3px;
  color: var(--muted);
  font-size: 12px;
}

.batch-defaults {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 11px 13px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: color-mix(in srgb, var(--brand, #2563eb) 3%, var(--bg));
}
.batch-defaults__row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px 14px;
}
.batch-defaults__field {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--text-secondary);
  font-size: 12.5px;
}
.batch-defaults__field :deep(.el-select) {
  width: 126px;
}
.batch-defaults__switch {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  margin-left: auto;
  color: var(--text);
  font-size: 12.5px;
  cursor: pointer;
}
.batch-defaults__ai-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding-top: 8px;
  border-top: 1px solid color-mix(in srgb, var(--line) 75%, transparent);
}
.batch-defaults__ai-row :deep(.el-checkbox__label) {
  font-size: 12.5px;
  color: var(--text);
}
.batch-ai-all-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.batch-queue {
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--bg);
  overflow: hidden;
}
.batch-queue__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 8px 12px;
  border-bottom: 1px solid var(--line);
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}
.batch-queue__clear {
  padding: 2px 7px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--muted);
  font: inherit;
  cursor: pointer;
}
.batch-queue__clear:hover {
  background: var(--bg-secondary);
  color: var(--text);
}
.batch-queue__list {
  display: flex;
  flex-direction: column;
  max-height: 360px;
  margin: 0;
  padding: 6px;
  gap: 6px;
  list-style: none;
  overflow-y: auto;
  overscroll-behavior: contain;
}

.batch-item {
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--panel);
  overflow: hidden;
}
.batch-item.is-success {
  border-color: color-mix(in srgb, #16a34a 35%, var(--line));
}
.batch-item.is-error {
  border-color: color-mix(in srgb, #dc2626 35%, var(--line));
}
.batch-item__row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  padding: 10px 11px;
}
.batch-item__info {
  display: flex;
  flex: 1 1 auto;
  flex-direction: column;
  gap: 5px;
  min-width: 0;
}
.batch-item__title-line {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
}
.batch-item__title {
  min-width: 0;
  overflow: hidden;
  color: var(--text);
  font-size: 13px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.batch-item__size {
  flex: none;
  color: var(--muted);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}
.batch-item__meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 5px;
}
.batch-chip {
  padding: 1px 6px;
  border-radius: 4px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 11px;
  line-height: 1.45;
}
.batch-chip--muted {
  color: var(--muted);
}
.batch-chip--ai {
  background: color-mix(in srgb, var(--brand, #2563eb) 14%, transparent);
  color: var(--brand, #2563eb);
  font-weight: 600;
}
.batch-chip--ok {
  background: color-mix(in srgb, #16a34a 12%, transparent);
  color: #15803d;
}
.batch-chip--err {
  background: color-mix(in srgb, #dc2626 12%, transparent);
  color: #dc2626;
}
.batch-item__status {
  margin-left: 2px;
  color: var(--muted);
  font-size: 11.5px;
}
.batch-item__status.is-uploading,
.batch-item__status.is-parsing {
  color: var(--brand, #2563eb);
  font-weight: 500;
}
.batch-item__status.is-success {
  color: #16a34a;
  font-weight: 500;
}
.batch-item__status.is-error {
  color: #dc2626;
  font-weight: 500;
}
.batch-item__error {
  margin: 0;
  color: #dc2626;
  font-size: 11.5px;
  line-height: 1.4;
}
.batch-item__warn {
  margin: 0;
  color: #d97706;
  font-size: 11.5px;
  line-height: 1.4;
}
.batch-item__progress {
  margin-top: 2px;
}

.batch-item__actions {
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: 5px;
}
.batch-item__btn {
  padding: 4px 8px;
  border: 1px solid var(--line);
  border-radius: 6px;
  background: var(--bg);
  color: var(--text-secondary);
  font: inherit;
  font-size: 11.5px;
  cursor: pointer;
  white-space: nowrap;
}
.batch-item__btn:hover:not(:disabled) {
  border-color: var(--nav-active, #1677ff);
  color: var(--nav-active, #1677ff);
}
.batch-item__btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
.batch-item__btn--toggle {
  border-color: transparent;
  background: var(--bg-secondary);
}
.batch-item__icon-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  padding: 0;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
}
.batch-item__icon-btn:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.batch-item__editor {
  padding: 11px 12px 12px;
  border-top: 1px solid var(--line);
  background: var(--bg);
}
.batch-item__file-ref {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 10px;
  margin: 0 0 10px;
  color: var(--muted);
  font-size: 11.5px;
}
.batch-item__ai-model {
  padding: 1px 6px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--brand, #2563eb) 12%, transparent);
  color: var(--brand, #2563eb);
  font-weight: 500;
}
.batch-item__ai-note {
  color: var(--text-secondary);
}
.batch-editor-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}
.batch-field {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.batch-field--full {
  grid-column: 1 / -1;
}
.batch-field > span {
  display: inline-flex;
  align-items: center;
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 500;
}
.batch-field > span em {
  margin-left: 2px;
  color: #ef4444;
  font-style: normal;
}
.batch-ai-pill {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  margin-left: 5px;
  padding: 0 4px;
  border-radius: 4px;
  background: color-mix(in srgb, var(--brand, #2563eb) 14%, transparent);
  color: var(--brand, #2563eb);
  font-size: 10px;
  font-style: normal;
  font-weight: 600;
  line-height: 1.45;
}
.batch-editor-foot {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px 14px;
  margin-top: 10px;
  padding-top: 8px;
  border-top: 1px solid color-mix(in srgb, var(--line) 75%, transparent);
}
.batch-editor-difficulty,
.batch-editor-publish,
.batch-editor-cover {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  color: var(--text-secondary);
  font-size: 12px;
}
.batch-editor-cover__thumb {
  width: 28px;
  height: 36px;
  border-radius: 4px;
  object-fit: cover;
  border: 1px solid var(--line);
}
.batch-empty-hint {
  padding: 12px 14px;
  border-radius: 10px;
  background: var(--bg);
  color: var(--muted);
  font-size: 12.5px;
  line-height: 1.5;
  text-align: center;
}

@media (max-width: 620px) {
  .batch-defaults__switch {
    margin-left: 0;
  }
  .batch-item__row {
    flex-direction: column;
  }
  .batch-item__actions {
    align-self: flex-end;
  }
  .batch-editor-grid {
    grid-template-columns: 1fr;
  }
}
</style>
