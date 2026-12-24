<template>
  <el-dialog
    v-model="visible"
    title="编辑公共资料信息"
    width="min(620px, 94vw)"
    align-center
    append-to-body
    :close-on-click-modal="!saving && !autofilling"
    :close-on-press-escape="!saving && !autofilling"
    class="admin-book-edit-dialog"
  >
    <form class="edit-form" @submit.prevent="submitEdit">
      <div class="edit-ai-bar" :class="{ 'is-filled': hasAutofilled }">
        <div class="edit-ai-bar__info">
          <div class="edit-ai-bar__head">
            <AppIcon name="spark" :size="15" />
            <strong>AI 辅助补全资料信息</strong>
            <span v-if="aiModelLabel" class="edit-ai-bar__model">{{ aiModelLabel }}</span>
          </div>
          <p class="edit-ai-bar__desc">{{ aiStatusMessage }}</p>
        </div>
        <el-button
          size="small"
          type="primary"
          plain
          class="edit-ai-bar__btn"
          :loading="autofilling"
          :disabled="saving || !resource"
          @click="runAiAutofill"
        >
          {{ autofilling ? 'AI 识别中…' : hasAutofilled ? '重新识别' : 'AI 智能填写' }}
        </el-button>
      </div>

      <div class="edit-grid">
        <label class="edit-field edit-field--full">
          <span>
            书名 <em>*</em>
            <i v-if="aiFilledFields.has('title')" class="edit-ai-pill">AI</i>
          </span>
          <el-input
            v-model="form.title"
            maxlength="200"
            placeholder="请输入书名"
            @input="markManualEdit('title')"
          />
        </label>

        <label class="edit-field">
          <span>
            所属学科 <em>*</em>
            <i v-if="aiFilledFields.has('subject')" class="edit-ai-pill">AI</i>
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

        <label class="edit-field">
          <span>
            资源类别
            <i v-if="aiFilledFields.has('resourceKind')" class="edit-ai-pill">AI</i>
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

        <label class="edit-field">
          <span>
            作者
            <i v-if="aiFilledFields.has('author')" class="edit-ai-pill">AI</i>
          </span>
          <el-input
            v-model="form.author"
            maxlength="200"
            placeholder="例如：严蔚敏 / 吴伟民"
            @input="markManualEdit('author')"
          />
        </label>

        <label class="edit-field">
          <span>
            出版社 / 来源
            <i v-if="aiFilledFields.has('publisher')" class="edit-ai-pill">AI</i>
          </span>
          <el-input
            v-model="form.publisher"
            maxlength="200"
            placeholder="例如：电子工业出版社"
            @input="markManualEdit('publisher')"
          />
        </label>

        <label class="edit-field">
          <span>
            出版年份
            <i v-if="aiFilledFields.has('publicationYear')" class="edit-ai-pill">AI</i>
          </span>
          <el-input
            v-model="form.publicationYear"
            maxlength="4"
            placeholder="例如：2025（选填）"
            @input="markManualEdit('publicationYear')"
          />
        </label>

        <label class="edit-field">
          <span>
            ISBN（13位）
            <i v-if="aiFilledFields.has('isbn')" class="edit-ai-pill">AI</i>
          </span>
          <el-input
            v-model="form.isbn"
            maxlength="20"
            placeholder="选填，如 9787121493652"
            @input="markManualEdit('isbn')"
          />
        </label>

        <label class="edit-field edit-field--full">
          <span>
            核心知识点
            <i v-if="aiFilledFields.has('knowledgePoints')" class="edit-ai-pill">AI</i>
          </span>
          <el-input
            v-model="form.knowledgePoints"
            maxlength="500"
            placeholder="多个知识点用英文逗号分隔"
            @input="markManualEdit('knowledgePoints')"
          />
        </label>

        <label class="edit-field edit-field--full">
          <span>
            书籍简介
            <i v-if="aiFilledFields.has('summary')" class="edit-ai-pill">AI</i>
          </span>
          <el-input
            v-model="form.summary"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            placeholder="请输入书籍或资料简介"
            @input="markManualEdit('summary')"
          />
        </label>
      </div>

      <div class="edit-footer-options">
        <div class="edit-difficulty">
          <span>
            难度
            <i v-if="aiFilledFields.has('difficultyLevel')" class="edit-ai-pill">AI</i>
          </span>
          <el-rate v-model="form.difficultyLevel" :max="5" @change="markManualEdit('difficultyLevel')" />
        </div>
      </div>
    </form>

    <template #footer>
      <div class="edit-dialog-actions">
        <el-button :disabled="saving || autofilling" @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="autofilling" @click="submitEdit">
          {{ saving ? '保存中…' : '保存修改' }}
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import AppIcon from '@/components/AppIcon.vue'
import {
  autofillAdminResourceByIdApi,
  updateAdminResourceApi,
  type AdminResourceAutofillVO,
  type ResourceKind,
  type ResourceVO
} from '@/api/modules/resource'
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
  resource: ResourceVO | null
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  updated: [item: ResourceVO]
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const subjectOptions = computed(() => RESOURCE_SUBJECTS.filter((item) => Boolean(item.value)))
const saving = ref(false)
const autofilling = ref(false)
const hasAutofilled = ref(false)
const aiNote = ref('')
const aiModelLabel = ref('')
const aiFilledFields = ref<Set<EditableFieldKey>>(new Set())
const manualEditedFields = new Set<EditableFieldKey>()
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
  difficultyLevel: 3
})

const aiStatusMessage = computed(() => {
  if (autofilling.value) {
    return '正在读取已上传书籍内容与文档属性，调用 Chat AI 识别书名、作者、出版社、知识点与简介…'
  }
  if (aiNote.value) {
    return aiNote.value
  }
  return '上传时忘记用 AI 填写？点击右侧按钮即可基于已上传文件自动补全信息，核对修改后再保存。'
})

const resetAiState = () => {
  autofillSeq += 1
  autofilling.value = false
  hasAutofilled.value = false
  aiNote.value = ''
  aiModelLabel.value = ''
  aiFilledFields.value = new Set()
}

const markManualEdit = (field: EditableFieldKey) => {
  manualEditedFields.add(field)
  if (aiFilledFields.value.has(field)) {
    const next = new Set(aiFilledFields.value)
    next.delete(field)
    aiFilledFields.value = next
  }
}

watch(
  () => [props.modelValue, props.resource] as const,
  ([open, item]) => {
    resetAiState()
    manualEditedFields.clear()
    if (!open || !item) return
    form.title = item.title || ''
    form.subject = item.subject || '计算机'
    form.resourceKind = RESOURCE_BROWSE_KINDS.some((k) => k.value === item.resourceKind)
      ? item.resourceKind
      : 'TEXTBOOK'
    form.author = item.author || ''
    form.publisher = item.publisher || item.sourceName || ''
    form.publicationYear = item.publicationYear ? String(item.publicationYear) : ''
    form.isbn = item.isbn || ''
    form.knowledgePoints = Array.isArray(item.knowledgePoints) ? item.knowledgePoints.join(', ') : ''
    form.summary = item.summary || ''
    form.difficultyLevel = item.difficultyLevel || 3
  },
  { immediate: true }
)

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
    `AI 已自动补全 ${filledCount} 项信息，请核对并按需修改后点击保存修改。`
  return filledCount
}

const runAiAutofill = async () => {
  if (autofilling.value || saving.value || !props.resource) return
  const currentSeq = ++autofillSeq
  autofilling.value = true
  try {
    const resp = await autofillAdminResourceByIdApi(props.resource.id, {
      existingTitle: manualEditedFields.has('title') ? form.title.trim() || undefined : undefined
    })
    if (currentSeq !== autofillSeq) return
    const payload = resp.data.data
    if (!payload) {
      ElMessage.warning('AI 未返回可用的编目信息，请手动填写')
      return
    }
    const filledCount = applyAiAutofillResult(payload)
    if (payload.note?.includes('未提取到足够文字层')) {
      ElMessage.info(`已填充 ${filledCount} 项（文档暂无足够文字层，请重点核对）`)
    } else if (payload.mockFallback) {
      ElMessage.info(`Mock 模式已规则补全 ${filledCount} 项，请核对修改`)
    } else {
      ElMessage.success(`AI 已智能填写 ${filledCount} 项信息，核对无误后即可保存修改`)
    }
  } catch (err: unknown) {
    if (currentSeq !== autofillSeq) return
    const e = err as { response?: { data?: { message?: string } }; message?: string }
    ElMessage.error(e?.response?.data?.message || e?.message || 'AI 智能填写失败，请检查 AI 配置或稍后重试')
  } finally {
    if (currentSeq === autofillSeq) {
      autofilling.value = false
    }
  }
}

const submitEdit = async () => {
  if (saving.value || autofilling.value || !props.resource) return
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

  saving.value = true
  try {
    const resp = await updateAdminResourceApi(props.resource.id, {
      title: form.title.trim(),
      subject: form.subject.trim(),
      resourceKind: form.resourceKind,
      author: form.author.trim() || undefined,
      publisher: form.publisher.trim() || undefined,
      sourceName: form.publisher.trim() || undefined,
      publicationYear: yearText ? Number(yearText) : null,
      isbn: form.isbn.trim() || undefined,
      knowledgePoints: form.knowledgePoints.trim() || undefined,
      summary: form.summary.trim() || undefined,
      difficultyLevel: form.difficultyLevel || 3
    })
    const updated = resp.data.data
    ElMessage.success('资料信息已保存')
    visible.value = false
    if (updated) {
      emit('updated', updated)
    }
  } catch (err: unknown) {
    const e = err as { response?: { data?: { message?: string } }; message?: string }
    ElMessage.error(e?.response?.data?.message || e?.message || '保存失败，请重试')
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
:global(:root .el-dialog.admin-book-edit-dialog) {
  display: flex;
  flex-direction: column;
  max-height: min(88dvh, 760px);
  overflow: hidden;
}
:global(:root .el-dialog.admin-book-edit-dialog .el-dialog__body) {
  flex: 1 1 auto;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
}
.edit-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.edit-ai-bar {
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
.edit-ai-bar.is-filled {
  border-color: color-mix(in srgb, var(--brand, #2563eb) 38%, var(--line));
  background: color-mix(in srgb, var(--brand, #2563eb) 7%, var(--bg));
}
.edit-ai-bar__info {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}
.edit-ai-bar__head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  color: var(--text);
  font-size: 13px;
}
.edit-ai-bar__head strong {
  font-weight: 600;
}
.edit-ai-bar__model {
  padding: 1px 7px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--brand, #2563eb) 12%, transparent);
  color: var(--brand, #2563eb);
  font-size: 11px;
  font-weight: 500;
}
.edit-ai-bar__desc {
  margin: 0;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.45;
}
.edit-ai-bar__btn {
  flex-shrink: 0;
}
.edit-ai-pill {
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
.edit-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}
.edit-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.edit-field--full {
  grid-column: 1 / -1;
}
.edit-field > span {
  display: inline-flex;
  align-items: center;
  color: var(--text-secondary);
  font-size: 12.5px;
  font-weight: 500;
}
.edit-field > span em {
  margin-left: 2px;
  color: #ef4444;
  font-style: normal;
}
.edit-footer-options {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-top: 2px;
}
.edit-difficulty {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: var(--text-secondary);
  font-size: 13px;
}
.edit-dialog-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
@media (max-width: 560px) {
  .edit-ai-bar {
    flex-direction: column;
    align-items: stretch;
  }
  .edit-ai-bar__btn {
    align-self: flex-end;
  }
  .edit-grid {
    grid-template-columns: 1fr;
  }
}
</style>
