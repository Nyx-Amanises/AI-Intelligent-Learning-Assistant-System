<template>
  <el-dialog
    v-model="visible"
    title="上传书籍到学习资料库"
    width="min(620px, 94vw)"
    align-center
    append-to-body
    :close-on-click-modal="!submitting"
    :close-on-press-escape="!submitting"
    class="admin-book-upload-dialog"
    @closed="resetForm"
  >
    <form class="upload-form" @submit.prevent="submitUpload">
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

      <div class="upload-grid">
        <label class="upload-field upload-field--full">
          <span>书名 <em>*</em></span>
          <el-input v-model="form.title" maxlength="200" placeholder="选择文件后自动填充，可修改" />
        </label>

        <label class="upload-field">
          <span>所属学科 <em>*</em></span>
          <el-select
            v-model="form.subject"
            filterable
            allow-create
            default-first-option
            placeholder="选择或输入学科"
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
          <span>资源类别</span>
          <el-select v-model="form.resourceKind">
            <el-option
              v-for="kind in RESOURCE_BROWSE_KINDS"
              :key="kind.value"
              :label="kind.label"
              :value="kind.value"
            />
          </el-select>
        </label>

        <label class="upload-field">
          <span>作者</span>
          <el-input v-model="form.author" maxlength="200" placeholder="例如：严蔚敏 / 吴伟民" />
        </label>

        <label class="upload-field">
          <span>出版社 / 来源</span>
          <el-input v-model="form.publisher" maxlength="200" placeholder="例如：高等教育出版社" />
        </label>

        <label class="upload-field">
          <span>出版年份</span>
          <el-input v-model="form.publicationYear" maxlength="4" placeholder="例如：2024（选填）" />
        </label>

        <label class="upload-field">
          <span>ISBN（13位）</span>
          <el-input v-model="form.isbn" maxlength="20" placeholder="选填，如 9787040511888" />
        </label>

        <label class="upload-field upload-field--full">
          <span>核心知识点</span>
          <el-input
            v-model="form.knowledgePoints"
            maxlength="500"
            placeholder="多个知识点用英文逗号分隔，留空默认使用学科名"
          />
        </label>

        <label class="upload-field upload-field--full">
          <span>书籍简介</span>
          <el-input
            v-model="form.summary"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            placeholder="留空时系统将根据书名与正文自动生成简要介绍"
          />
        </label>
      </div>

      <div class="upload-footer-options">
        <div class="upload-difficulty">
          <span>难度</span>
          <el-rate v-model="form.difficultyLevel" :max="5" />
        </div>
        <label class="upload-publish-toggle">
          <el-switch v-model="form.publishNow" />
          <span>上传后立即上架展示</span>
        </label>
      </div>
    </form>

    <template #footer>
      <div class="upload-dialog-actions">
        <el-button :disabled="submitting" @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitUpload">
          {{ submitting ? '正在解析并上传…' : '确认上传' }}
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, onUnmounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import AppIcon from '@/components/AppIcon.vue'
import { uploadAdminResourceApi, type ResourceKind, type ResourceVO } from '@/api/modules/resource'
import { RESOURCE_BROWSE_KINDS, RESOURCE_SUBJECTS } from './resourceHelpers'

const props = defineProps<{
  modelValue: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  uploaded: [item: ResourceVO]
}>()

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

const triggerBookInput = () => {
  if (!submitting.value) bookInputRef.value?.click()
}

const triggerCoverInput = () => {
  if (!submitting.value) coverInputRef.value?.click()
}

const revokeCoverPreview = () => {
  if (coverPreviewUrl.value) {
    URL.revokeObjectURL(coverPreviewUrl.value)
    coverPreviewUrl.value = ''
  }
}

const clearBookFile = () => {
  bookFile.value = null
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
  if (!form.title.trim()) {
    form.title = picked.name.replace(/\.(pdf|txt|md)$/i, '').replace(/_/g, ' ').trim()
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
  try {
    const resp = await uploadAdminResourceApi(fd)
    const created = resp.data.data
    ElMessage.success(form.publishNow ? '书籍已上传并上架至学习资料库' : '书籍已保存至草稿箱')
    visible.value = false
    emit('uploaded', created)
  } catch (err: unknown) {
    const e = err as { response?: { data?: { message?: string } }; message?: string }
    const msg = e?.response?.data?.message || e?.message || '上传失败，请检查文件后重试'
    ElMessage.error(msg)
  } finally {
    submitting.value = false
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

.upload-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.upload-field--full {
  grid-column: 1 / -1;
}
.upload-field > span {
  color: var(--text-secondary);
  font-size: 12.5px;
  font-weight: 500;
}
.upload-field > span em {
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

@media (max-width: 560px) {
  .upload-form__files {
    grid-template-columns: 1fr;
  }
  .upload-cover-box {
    width: 100%;
    aspect-ratio: auto;
    min-height: 76px;
  }
  .upload-grid {
    grid-template-columns: 1fr;
  }
}
</style>
