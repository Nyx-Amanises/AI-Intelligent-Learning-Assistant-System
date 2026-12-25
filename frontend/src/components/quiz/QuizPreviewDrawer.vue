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
            <span>{{ formatQuestionType(question.questionType, '练习题') }}</span
            ><span>{{ question.score }} 分</span>
          </div>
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
import { computed } from 'vue'
import EmptyState from '@/components/EmptyState.vue'
import GenerationModeBadge from '@/components/GenerationModeBadge.vue'
import SourceSegmentList from '@/components/SourceSegmentList.vue'
import QuestionRichText from './QuestionRichText.vue'
import { formatAnswer, isMultiQuestion } from '@/components/practice/practiceHelpers'
import { formatQuestionSetStatus, formatQuestionType } from '@/utils/labels'
import { canPracticeQuestionSet, canPreviewQuestionSet, type QuestionSetDetail } from './quizHelpers'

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
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})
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
  color: var(--muted);
  font-size: 12px;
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
