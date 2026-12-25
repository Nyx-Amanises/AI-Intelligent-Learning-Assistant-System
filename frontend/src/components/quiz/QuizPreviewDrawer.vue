<template>
  <el-dialog
    v-model="visible"
    title="题集预览"
    width="min(840px, calc(100vw - 32px))"
    align-center
    :close-on-click-modal="false"
    class="quiz-preview-dialog"
  >
    <div v-if="loading" class="state-block" role="status">正在打开题集…</div>
    <EmptyState v-else-if="error" variant="error" title="题集没有打开" :description="error">
      <el-button @click="emit('retry')">重试</el-button>
    </EmptyState>
    <template v-else-if="detail">
      <div class="quiz-preview-heading">
        <h2>{{ detail.title }}</h2>
        <p>
          <span>{{ detail.questionCount }} 道题</span><span>满分 {{ detail.totalScore }} 分</span
          ><span>{{ formatQuestionSetStatus(detail.status) }}</span>
          <GenerationModeBadge :mode="detail.generationMode" />
        </p>
      </div>
      <p v-if="detail.generationMode === 'MOCK'" class="quiz-inline-note">
        这套题由演示模式生成，只用来体验作答和复盘，题目和答案不一定准确。
      </p>
      <div class="quiz-preview-questions">
        <article v-for="(question, index) in detail.questions" :key="question.id" class="quiz-preview-question">
          <div class="quiz-preview-question__meta">
            <span>{{ formatQuestionType(question.questionType, '练习题') }}</span>
            <div class="quiz-preview-question__meta-right">
              <span>{{ question.score }} 分</span>
              <el-button
                v-if="editingQuestionId !== question.id"
                link
                type="primary"
                size="small"
                @click="startEditQuestion(question)"
                >编辑微调</el-button
              >
            </div>
          </div>
          <div v-if="editingQuestionId === question.id" class="quiz-edit-panel">
            <el-form label-position="top" size="small">
              <el-form-item label="题干（支持 Markdown 图片与 LaTeX 公式）">
                <el-input v-model="editForm.stemText" type="textarea" :rows="3" maxlength="5000" />
              </el-form-item>
              <template v-if="isChoiceEditable(question.questionType)">
                <div class="quiz-edit-options">
                  <el-form-item label="选项 A"><el-input v-model="editForm.optionA" maxlength="1000" /></el-form-item>
                  <el-form-item label="选项 B"><el-input v-model="editForm.optionB" maxlength="1000" /></el-form-item>
                  <el-form-item label="选项 C"><el-input v-model="editForm.optionC" maxlength="1000" /></el-form-item>
                  <el-form-item label="选项 D"><el-input v-model="editForm.optionD" maxlength="1000" /></el-form-item>
                </div>
              </template>
              <div class="quiz-edit-row">
                <el-form-item label="参考答案" style="flex: 2">
                  <el-input
                    v-model="editForm.correctAnswer"
                    :placeholder="
                      question.questionType === 'SINGLE'
                        ? 'A / B / C / D'
                        : question.questionType === 'MULTIPLE'
                          ? '如 A,C'
                          : question.questionType === 'JUDGE'
                            ? '正确 或 错误'
                            : '填写参考答案'
                    "
                  />
                </el-form-item>
                <el-form-item label="知识点" style="flex: 2">
                  <el-input v-model="editForm.knowledgePoint" maxlength="120" />
                </el-form-item>
                <el-form-item label="分值" style="width: 110px">
                  <el-input-number v-model="editForm.score" :min="1" :max="100" style="width: 100%" />
                </el-form-item>
              </div>
              <el-form-item label="答案解析">
                <el-input v-model="editForm.answerAnalysis" type="textarea" :rows="3" maxlength="4000" />
              </el-form-item>
              <div class="quiz-edit-actions">
                <el-button size="small" :disabled="savingQuestion" @click="cancelEditQuestion">取消</el-button>
                <el-button size="small" type="primary" :loading="savingQuestion" @click="saveEditQuestion(question)"
                  >保存修改</el-button
                >
              </div>
            </el-form>
          </div>
          <template v-else>
            <div class="quiz-preview-question__stem">
              <QuestionRichText :prefix="`${question.sortNo || index + 1}. `" :text="question.stemText" />
            </div>
            <p v-if="isMultiQuestion(question)" class="quiz-preview-question__note">多选题，全部选对才得分。</p>
            <div v-if="question.optionA" class="option-list">
              <div>A. {{ question.optionA }}</div>
              <div v-if="question.optionB">B. {{ question.optionB }}</div>
              <div v-if="question.optionC">C. {{ question.optionC }}</div>
              <div v-if="question.optionD">D. {{ question.optionD }}</div>
            </div>
            <details class="quiz-answer">
              <summary>答案和解析</summary>
              <div class="analysis-box">
                <p>
                  <strong>参考答案</strong
                  >{{ question.correctAnswer ? formatAnswer(question, question.correctAnswer) : '没有记录参考答案' }}
                </p>
                <div class="analysis-box__rich">
                  <strong>解析</strong>
                  <QuestionRichText :text="question.answerAnalysis || '没有解析'" />
                </div>
                <p v-if="question.knowledgePoint"><strong>知识点</strong>{{ question.knowledgePoint }}</p>
              </div>
            </details>
          </template>
        </article>
      </div>
      <details
        v-if="detail.sourceMode === 'GENERATION_SNAPSHOT' && detail.sourceSegments?.length"
        class="quiz-answer quiz-references"
      >
        <summary>出题依据</summary>
        <p>这些是出题时保存下来的原文片段，题目就是根据它们出的。</p>
        <SourceSegmentList :segments="detail.sourceSegments" compact />
      </details>
      <p v-else class="quiz-inline-note quiz-references" role="note">
        {{
          detail.sourceMode === 'GENERATION_SNAPSHOT'
            ? '这套题集没有记录出题依据。'
            : '这套题集生成得比较早，没有保存出题时用到的原文。'
        }}
      </p>
    </template>
    <template #footer>
      <el-button @click="visible = false">关闭</el-button>
      <el-button v-if="detail && detail.questions?.length" @click="exportQuestionSetMarkdown">导出 Markdown</el-button>
      <el-button
        v-if="detail && canPreviewQuestionSet(detail.status)"
        :disabled="generating"
        @click="emit('regenerate', detail)"
        >重新生成</el-button
      >
      <el-button
        v-if="detail"
        type="primary"
        :loading="startingQuestionSetId === detail.id"
        :disabled="!canPracticeQuestionSet(detail.status)"
        @click="emit('start-practice', detail.id)"
        >开始练习</el-button
      >
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { updateQuestionItemApi } from '@/api/modules/question'
import EmptyState from '@/components/EmptyState.vue'
import GenerationModeBadge from '@/components/GenerationModeBadge.vue'
import SourceSegmentList from '@/components/SourceSegmentList.vue'
import QuestionRichText from './QuestionRichText.vue'
import { formatAnswer, isMultiQuestion } from '@/components/practice/practiceHelpers'
import { downloadMarkdownFile } from '@/utils/exportMarkdown'
import { getErrorMessage } from '@/utils/errorMessage'
import { formatQuestionSetStatus, formatQuestionType } from '@/utils/labels'
import {
  canPracticeQuestionSet,
  canPreviewQuestionSet,
  type QuestionSetDetail,
  type QuestionSetQuestion
} from './quizHelpers'

const props = defineProps<{
  modelValue: boolean
  detail: QuestionSetDetail | null
  loading: boolean
  error: string
  generating: boolean
  startingQuestionSetId: number | null
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  retry: []
  regenerate: [detail: QuestionSetDetail]
  'start-practice': [questionSetId: number]
  'question-updated': [question: QuestionSetQuestion]
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const editingQuestionId = ref<number | null>(null)
const savingQuestion = ref(false)
const editForm = reactive({
  stemText: '',
  optionA: '',
  optionB: '',
  optionC: '',
  optionD: '',
  correctAnswer: '',
  answerAnalysis: '',
  knowledgePoint: '',
  score: 5
})

const isChoiceEditable = (type?: string) => {
  const upper = (type || '').toUpperCase()
  return upper === 'SINGLE' || upper === 'MULTIPLE' || upper === 'MULTI'
}

const startEditQuestion = (q: QuestionSetQuestion) => {
  editingQuestionId.value = q.id
  editForm.stemText = q.stemText || ''
  editForm.optionA = q.optionA || ''
  editForm.optionB = q.optionB || ''
  editForm.optionC = q.optionC || ''
  editForm.optionD = q.optionD || ''
  editForm.correctAnswer = q.correctAnswer || ''
  editForm.answerAnalysis = q.answerAnalysis || ''
  editForm.knowledgePoint = q.knowledgePoint || ''
  editForm.score = q.score || 5
}

const cancelEditQuestion = () => {
  editingQuestionId.value = null
}

const saveEditQuestion = async (q: QuestionSetQuestion) => {
  if (!props.detail?.id || savingQuestion.value) return
  if (!editForm.stemText.trim()) {
    ElMessage.warning('题干不能为空')
    return
  }
  if (!editForm.correctAnswer.trim()) {
    ElMessage.warning('参考答案不能为空')
    return
  }
  savingQuestion.value = true
  try {
    const res = await updateQuestionItemApi(props.detail.id, q.id, {
      stemText: editForm.stemText.trim(),
      optionA: editForm.optionA.trim() || undefined,
      optionB: editForm.optionB.trim() || undefined,
      optionC: editForm.optionC.trim() || undefined,
      optionD: editForm.optionD.trim() || undefined,
      correctAnswer: editForm.correctAnswer.trim(),
      answerAnalysis: editForm.answerAnalysis.trim() || undefined,
      knowledgePoint: editForm.knowledgePoint.trim() || undefined,
      score: editForm.score
    })
    const updated = res.data.data as QuestionSetQuestion
    emit('question-updated', updated)
    editingQuestionId.value = null
    ElMessage.success('题目已更新')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存修改失败，请检查格式后重试'))
  } finally {
    savingQuestion.value = false
  }
}

const exportQuestionSetMarkdown = () => {
  const current = props.detail
  if (!current?.questions?.length) return
  const lines: string[] = [
    `# ${current.title || '题集'}`,
    '',
    `> 共 ${current.questionCount} 道题 · 满分 ${current.totalScore} 分`,
    ''
  ]
  current.questions.forEach((q, idx) => {
    const no = q.sortNo || idx + 1
    lines.push(`## ${no}. [${formatQuestionType(q.questionType, '练习题')} · ${q.score}分]`)
    lines.push('')
    lines.push(q.stemText || '')
    lines.push('')
    if (q.optionA) lines.push(`- A. ${q.optionA}`)
    if (q.optionB) lines.push(`- B. ${q.optionB}`)
    if (q.optionC) lines.push(`- C. ${q.optionC}`)
    if (q.optionD) lines.push(`- D. ${q.optionD}`)
    if (q.optionA || q.optionB) lines.push('')
    lines.push(`**参考答案**：${q.correctAnswer ? formatAnswer(q, q.correctAnswer) : '未记录'}`)
    if (q.knowledgePoint) lines.push(`**知识点**：${q.knowledgePoint}`)
    if (q.answerAnalysis) {
      lines.push('')
      lines.push(`**答案解析**：${q.answerAnalysis}`)
    }
    lines.push('')
    lines.push('---')
    lines.push('')
  })
  downloadMarkdownFile(current.title || `question-set-${current.id}`, lines.join('\n'))
  ElMessage.success('已导出题集 Markdown')
}

watch(
  () => props.modelValue,
  (open) => {
    if (!open) editingQuestionId.value = null
  }
)
</script>

<style scoped>
.quiz-inline-note {
  margin: 0 0 16px;
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  background: var(--bg);
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.7;
}
.quiz-preview-heading {
  padding-bottom: 16px;
  border-bottom: 1px solid var(--line);
}
.quiz-preview-heading h2 {
  margin: 0;
  color: var(--text);
  font-size: 20px;
  font-weight: 600;
  line-height: 1.45;
  overflow-wrap: anywhere;
}
.quiz-preview-heading p {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 14px;
  margin: 8px 0 0;
  color: var(--muted);
  font-size: 13px;
}
.quiz-preview-heading + .quiz-inline-note {
  margin: 16px 0 0;
}
.quiz-preview-question {
  padding: 20px 0;
  border-bottom: 1px solid var(--line);
}
.quiz-preview-question__meta {
  display: flex;
  justify-content: space-between;
  align-items: center;
  color: var(--muted);
  font-size: 12px;
}
.quiz-preview-question__meta-right {
  display: inline-flex;
  align-items: center;
  gap: 10px;
}
.quiz-edit-panel {
  margin-top: 10px;
  padding: 14px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--bg);
}
.quiz-edit-options {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 12px;
}
.quiz-edit-row {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
}
.quiz-edit-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
.quiz-preview-question__meta > span:first-child {
  color: var(--brand);
  font-weight: 500;
}
.quiz-preview-question h3 {
  margin: 6px 0 0;
  color: var(--text);
  font-size: 15px;
  font-weight: 600;
  line-height: 1.75;
  overflow-wrap: anywhere;
}
.quiz-preview-question__note {
  margin: 4px 0 0;
  color: var(--muted);
  font-size: 12px;
}
.quiz-preview-question .option-list {
  margin-top: 8px;
  color: var(--text-secondary);
  font-size: 14px;
  line-height: 1.75;
}
.quiz-answer {
  margin-top: 12px;
  font-size: 13px;
}
.quiz-answer summary {
  width: fit-content;
  color: var(--brand);
  font-weight: 500;
  cursor: pointer;
}
.quiz-answer .analysis-box {
  margin-top: 8px;
}
.quiz-answer p {
  margin: 6px 0;
  color: var(--text-secondary);
  line-height: 1.75;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.quiz-answer p strong {
  display: block;
  color: var(--text);
  font-weight: 600;
}
details.quiz-references {
  margin-top: 20px;
  padding-top: 16px;
  border-top: 1px solid var(--line);
}
details.quiz-references > p {
  margin: 8px 0 12px;
  color: var(--muted);
}
p.quiz-references {
  margin-top: 20px;
}
:global(.quiz-preview-dialog .el-dialog__body) {
  max-height: min(72vh, 720px);
  overflow-y: auto;
  padding-top: 8px;
}
@media (max-width: 760px) {
  .quiz-preview-heading {
    padding-bottom: 24px;
  }
  .quiz-preview-heading h2 {
    font-size: 24px;
    line-height: 1.5;
  }
  .quiz-preview-question {
    padding-block: 28px;
  }
  .quiz-preview-question h3 {
    margin-top: 12px;
    font-size: 20px;
    line-height: 1.75;
  }
  .quiz-preview-question__note {
    margin-top: 10px;
    font-size: 13px;
    line-height: 1.8;
  }
  .quiz-preview-question .option-list {
    gap: 10px;
    margin-top: 18px;
    font-size: 16px;
    line-height: 1.85;
    overflow-wrap: anywhere;
  }
  .quiz-answer {
    margin-top: 20px;
    font-size: 16px;
  }
  .quiz-answer summary {
    min-height: 48px;
    padding-block: 10px;
    font-size: 16px;
  }
  .quiz-answer .analysis-box {
    margin-top: 0;
    padding: 12px 0 0;
    border-top: 1px solid var(--line);
    border-radius: 0;
    background: transparent;
  }
  .quiz-answer p {
    margin-block: 8px 20px;
    font-size: 16px;
    line-height: 1.85;
  }
  .quiz-answer p strong {
    margin-bottom: 6px;
    font-size: 18px;
    line-height: 1.6;
  }
  .quiz-references :deep(.source-segment-list) {
    gap: 0;
  }
  .quiz-references :deep(.source-segment) {
    padding: 20px 0;
    border: 0;
    border-bottom: 1px solid var(--line);
    border-radius: 0;
    background: transparent;
  }
  .quiz-references :deep(.source-segment__title) {
    font-size: 18px;
  }
  .quiz-references :deep(.source-segment__body) {
    font-size: 16px;
    line-height: 1.85;
  }
  :global(.quiz-preview-dialog .el-dialog__body) {
    max-height: calc(100dvh - 180px);
    padding: 12px 16px;
  }
}
</style>
