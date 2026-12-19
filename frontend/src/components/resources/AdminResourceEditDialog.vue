<template>
  <el-dialog
    v-model="visible"
    title="编辑公共资料信息"
    width="min(620px, 94vw)"
    align-center
    append-to-body
    :close-on-click-modal="!saving"
    :close-on-press-escape="!saving"
    class="admin-book-edit-dialog"
  >
    <form class="edit-form" @submit.prevent="submitEdit">
      <div class="edit-grid">
        <label class="edit-field edit-field--full">
          <span>书名 <em>*</em></span>
          <el-input v-model="form.title" maxlength="200" placeholder="请输入书名" />
        </label>

        <label class="edit-field">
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

        <label class="edit-field">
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

        <label class="edit-field">
          <span>作者</span>
          <el-input v-model="form.author" maxlength="200" placeholder="例如：严蔚敏 / 吴伟民" />
        </label>

        <label class="edit-field">
          <span>出版社 / 来源</span>
          <el-input v-model="form.publisher" maxlength="200" placeholder="例如：电子工业出版社" />
        </label>

        <label class="edit-field">
          <span>出版年份</span>
          <el-input v-model="form.publicationYear" maxlength="4" placeholder="例如：2025（选填）" />
        </label>

        <label class="edit-field">
          <span>ISBN（13位）</span>
          <el-input v-model="form.isbn" maxlength="20" placeholder="选填，如 9787121493652" />
        </label>

        <label class="edit-field edit-field--full">
          <span>核心知识点</span>
          <el-input
            v-model="form.knowledgePoints"
            maxlength="500"
            placeholder="多个知识点用英文逗号分隔"
          />
        </label>

        <label class="edit-field edit-field--full">
          <span>书籍简介</span>
          <el-input
            v-model="form.summary"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            placeholder="请输入书籍或资料简介"
          />
        </label>
      </div>

      <div class="edit-footer-options">
        <div class="edit-difficulty">
          <span>难度</span>
          <el-rate v-model="form.difficultyLevel" :max="5" />
        </div>
      </div>
    </form>

    <template #footer>
      <div class="edit-dialog-actions">
        <el-button :disabled="saving" @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitEdit">
          {{ saving ? '保存中…' : '保存修改' }}
        </el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { updateAdminResourceApi, type ResourceKind, type ResourceVO } from '@/api/modules/resource'
import { RESOURCE_BROWSE_KINDS, RESOURCE_SUBJECTS } from './resourceHelpers'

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

watch(
  () => [props.modelValue, props.resource] as const,
  ([open, item]) => {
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

const submitEdit = async () => {
  if (saving.value || !props.resource) return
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
  .edit-grid {
    grid-template-columns: 1fr;
  }
}
</style>
