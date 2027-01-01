<template>
  <el-dialog
    v-model="visible"
    :title="regenerationSourceId ? '重新生成题集' : '生成题集'"
    width="min(680px, calc(100vw - 32px))"
    destroy-on-close
    class="quiz-generate-dialog quiz-dialog"
    top="6vh"
    :close-on-click-modal="!generating"
    :close-on-press-escape="!generating"
    :show-close="!generating"
  >
    <p v-if="practiceEntryNotice" class="quiz-inline-note quiz-inline-note--error" role="alert">
      {{ practiceEntryNotice }}
    </p>
    <div v-if="regenerationLoading" class="state-block" aria-live="polite">正在读取上次的出题设置…</div>
    <EmptyState
      v-else-if="regenerationError"
      variant="error"
      title="没有读到上次的出题设置"
      :description="regenerationError"
    >
      <el-button @click="emit('switch-new')">改为生成新题集</el-button>
    </EmptyState>
    <EmptyState
      v-else-if="!regenerationSourceId && !materialsLoading && !materialsError && !materials.length"
      variant="compact"
      icon="folder"
      title="还没有可用的资料"
      description="资料上传并解析完成后，才能出题。"
    >
      <el-button type="primary" @click="router.push('/materials')">去资料库</el-button>
    </EmptyState>
    <el-form v-else label-position="top" :disabled="generating">
      <p v-if="regenerationSourceId" class="quiz-inline-note" role="note">
        会根据资料现在的内容出一套新题，原来的题集和练习记录都会保留。
        {{ regenerationConfig?.notice }}
      </p>
      <p
        v-if="regenerationSourceId && !materialsLoading && !materialsError && !hasSelectedMaterial"
        class="quiz-inline-note quiz-inline-note--error"
        role="alert"
      >
        原来的资料已经删除或还没解析完成，没法重新生成。
        <el-button link type="primary" @click="emit('switch-new')">换一份资料生成</el-button>
      </p>
      <p v-if="materialsError" class="quiz-inline-note quiz-inline-note--error" role="alert">
        资料列表没有加载出来：{{ materialsError }}
        <el-button link type="primary" :loading="materialsLoading" @click="emit('reload-materials')">重试</el-button>
      </p>
      <el-form-item label="资料">
        <el-select
          v-model="form.materialId"
          filterable
          style="width: 100%"
          placeholder="选择一份已解析的资料"
          aria-label="选择资料"
          :loading="materialsLoading"
          :disabled="Boolean(regenerationSourceId)"
        >
          <el-option v-for="item in materials" :key="item.id" :label="item.title" :value="item.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="出题范围">
        <el-radio-group v-model="form.scope" aria-label="出题范围">
          <el-radio-button value="MATERIAL">整份资料</el-radio-button>
          <el-radio-button value="CHAPTER">按章节</el-radio-button>
          <el-radio-button value="PAGE_RANGE" :disabled="!hasPageNumbers">按页码</el-radio-button>
          <el-radio-button value="KNOWLEDGE">指定知识点</el-radio-button>
        </el-radio-group>
      </el-form-item>
      <p v-if="pageCoverage && (hasPageNumbers || form.scope !== 'PAGE_RANGE')" class="quiz-scope-help" role="status">
        {{ pageCoverage }}
      </p>
      <p
        v-if="scopeMetaError && form.scope !== 'CHAPTER' && form.scope !== 'PAGE_RANGE'"
        class="quiz-scope-help quiz-inline-note--error"
        role="alert"
      >
        {{ scopeMetaError }}
        <el-button link type="primary" @click="loadScopeMetadata">重新加载</el-button>
      </p>
      <div v-if="form.scope === 'CHAPTER'" class="quiz-knowledge-scope">
        <el-form-item label="选择章节">
          <el-select
            v-model="form.chapterTitles"
            multiple
            filterable
            :reserve-keyword="false"
            :multiple-limit="MAX_CHAPTER_TITLES"
            :loading="scopeMetaLoading"
            :disabled="!form.materialId"
            placeholder="选择 1 到 5 个章节"
            aria-label="选择章节"
            style="width: 100%"
          >
            <el-option
              v-for="chapter in scopeMetadata?.chapters || []"
              :key="chapter.title"
              :label="formatChapterOption(chapter)"
              :value="chapter.title"
            />
          </el-select>
        </el-form-item>
        <p class="quiz-scope-help">
          最多选择 {{ MAX_CHAPTER_TITLES }} 个章节，适合几百页教材按章巩固复习。
        </p>
        <p v-if="scopeMetaError" class="quiz-scope-help quiz-inline-note--error" role="alert">
          {{ scopeMetaError }}
          <el-button link type="primary" :loading="scopeMetaLoading" @click="loadScopeMetadata">重新加载</el-button>
        </p>
        <p
          v-else-if="form.materialId && !scopeMetaLoading && !(scopeMetadata?.chapters?.length)"
          class="quiz-scope-help"
        >
          该资料暂未识别出章节目录，可切换为{{ hasPageNumbers ? '「按页码」或' : '' }}「整份资料」出题。
        </p>
        <p v-if="knowledgeScopeError" class="quiz-scope-help quiz-inline-note--error" role="alert">
          {{ knowledgeScopeError }}
        </p>
      </div>
      <div v-if="form.scope === 'PAGE_RANGE'" class="quiz-knowledge-scope">
        <div class="quiz-page-range-row">
          <el-form-item label="起始页">
            <el-input-number
              v-model="form.startPage"
              :min="1"
              :disabled="!form.materialId || !hasPageNumbers"
              placeholder="如 1"
              aria-label="起始页码"
            />
          </el-form-item>
          <span class="quiz-page-range-sep">至</span>
          <el-form-item label="结束页">
            <el-input-number
              v-model="form.endPage"
              :min="1"
              :disabled="!form.materialId || !hasPageNumbers"
              placeholder="如 30"
              aria-label="结束页码"
            />
          </el-form-item>
        </div>
        <p v-if="scopeMetaLoading" class="quiz-scope-help" role="status">正在读取资料页码…</p>
        <p v-else-if="knowledgeScopeError" class="quiz-scope-help quiz-inline-note--error" role="alert">
          {{ knowledgeScopeError }}
          <el-button v-if="scopeMetaError" link type="primary" @click="loadScopeMetadata">重新加载</el-button>
        </p>
      </div>
      <div v-if="form.scope === 'KNOWLEDGE'" class="quiz-knowledge-scope">
        <el-form-item label="知识点">
          <el-select
            :model-value="form.knowledgePoints"
            multiple
            filterable
            allow-create
            default-first-option
            :reserve-keyword="false"
            :multiple-limit="MAX_KNOWLEDGE_POINTS"
            :loading="knowledgePointsLoading"
            :disabled="!form.materialId"
            placeholder="选择知识点，也可以输入名称后按 Enter 添加"
            aria-label="知识点"
            style="width: 100%"
            @update:model-value="updateKnowledgePoints"
          >
            <el-option v-for="point in knowledgePointOptions" :key="point" :label="point" :value="point" />
          </el-select>
        </el-form-item>
        <p class="quiz-scope-help">
          用资料里出现过的名称，每个知识点至少出一道题。最多 {{ MAX_KNOWLEDGE_POINTS }} 个，每个不超过
          {{ MAX_KNOWLEDGE_POINT_LENGTH }} 字。
        </p>
        <p v-if="knowledgePointsError" class="quiz-scope-help quiz-inline-note--error" role="alert">
          {{ knowledgePointsError }}，也可以直接输入。
          <el-button link type="primary" :loading="knowledgePointsLoading" @click="loadKnowledgePoints"
            >重新加载</el-button
          >
        </p>
        <p
          v-else-if="form.materialId && !knowledgePointsLoading && !knowledgePointOptions.length"
          class="quiz-scope-help"
        >
          没有推荐的知识点，可以输入资料里的概念或章节名称，按 Enter 添加。
        </p>
        <p v-if="knowledgeScopeError" class="quiz-scope-help quiz-inline-note--error" role="alert">
          {{ knowledgeScopeError }}
        </p>
      </div>
      <el-form-item label="题集名称">
        <el-input v-model="form.questionSetTitle" maxlength="200" show-word-limit placeholder="给这次练习起个名字" />
      </el-form-item>
      <div class="quiz-form-heading">
        <strong>题型和题量</strong><span>共 {{ totalQuestionCount }} 道，最多 {{ MAX_QUESTION_COUNT }} 道</span>
      </div>
      <div class="quiz-count-grid">
        <el-form-item label="单选题">
          <el-input-number v-model="form.singleCount" :min="0" :max="MAX_QUESTION_COUNT" aria-label="单选题数量" />
        </el-form-item>
        <el-form-item label="多选题">
          <el-input-number v-model="form.multipleCount" :min="0" :max="MAX_QUESTION_COUNT" aria-label="多选题数量" />
        </el-form-item>
        <el-form-item label="判断题">
          <el-input-number v-model="form.judgeCount" :min="0" :max="MAX_QUESTION_COUNT" aria-label="判断题数量" />
        </el-form-item>
        <el-form-item label="简答题">
          <el-input-number v-model="form.shortAnswerCount" :min="0" :max="MAX_QUESTION_COUNT" aria-label="简答题数量" />
        </el-form-item>
      </div>
      <p v-if="form.multipleCount" class="quiz-scope-help">多选题全部选对才得分，少选、多选或选错都不得分。</p>
      <el-alert
        v-if="!isQuestionCountValid"
        :title="`题目数量要在 1 到 ${MAX_QUESTION_COUNT} 道之间。`"
        type="warning"
        :closable="false"
        show-icon
        class="quiz-notice"
      />
      <el-form-item label="难度" class="quiz-difficulty-field">
        <el-slider
          v-model="form.difficultyLevel"
          :min="1"
          :max="5"
          :marks="DIFFICULTY_LABELS"
          :format-tooltip="formatDifficulty"
          :format-value-text="formatDifficulty"
          aria-label="难度"
          show-stops
        />
      </el-form-item>
      <details class="quiz-advanced">
        <summary>更多设置</summary>
        <el-form-item label="模型（选填）">
          <el-input
            v-model="form.modelName"
            :placeholder="aiConfig.defaultModel ? '不填就用默认模型 ' + aiConfig.defaultModel : '不填就用默认模型'"
          />
        </el-form-item>
        <el-button v-if="userStore.isAdmin" link type="primary" @click="router.push('/ai-config')">
          去 AI 配置
        </el-button>
      </details>
      <el-checkbox
        v-if="regenerationConfig?.parameterMode === 'LEGACY_REVIEW'"
        v-model="regenerationReviewed"
        class="quiz-regeneration-confirm"
      >
        我已核对出题范围和模型
      </el-checkbox>
      <p v-if="regenerationConfig?.parameterMode === 'LEGACY_REVIEW'" class="quiz-scope-help">
        这套题集生成得比较早，没有保存出题范围和模型。现在默认用整份资料和默认模型，核对或修改后请勾选确认。
      </p>
      <p v-if="aiConfigError" class="quiz-inline-note quiz-inline-note--error">
        AI 配置没有读取到：{{ aiConfigError }}
        <el-button link type="primary" :loading="aiConfigLoading" @click="emit('reload-ai-config')">重试</el-button>
      </p>
      <p v-else-if="aiConfig.mockMode" class="quiz-inline-note">
        现在是演示模式，题目只用来体验流程。<el-button
          v-if="userStore.isAdmin"
          link
          type="primary"
          @click="router.push('/ai-config')"
          >去配置模型</el-button
        ><span v-else>如需切换真实模型，请联系管理员配置。</span>
      </p>
      <el-alert
        v-else-if="!aiConfig.enabled"
        :title="
          userStore.isAdmin ? 'AI 功能已关闭，在 AI 配置里打开后才能出题。' : 'AI 功能当前已关闭，请联系管理员开启。'
        "
        type="warning"
        :closable="false"
        show-icon
      />
    </el-form>
    <template #footer>
      <el-button :disabled="generating" @click="visible = false">取消</el-button>
      <el-button
        class="quiz-generate-button"
        type="primary"
        :loading="generating"
        :disabled="
          !hasSelectedMaterial ||
          !isQuestionCountValid ||
          Boolean(knowledgeScopeError) ||
          regenerationLoading ||
          Boolean(regenerationError) ||
          !regenerationCanSubmit
        "
        @click="handleSubmit"
      >
        生成 {{ totalQuestionCount }} 道题
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'
import { getQuestionKnowledgePointsApi, type AiConfigResponse } from '@/api/modules/ai'
import type { QuestionRegenerationConfig } from '@/api/modules/question'
import type { MaterialPageItem } from '@/api/modules/material'
import EmptyState from '@/components/EmptyState.vue'
import { useUserStore } from '@/stores/user'
import { getErrorMessage } from '@/utils/errorMessage'
import { knowledgePointPracticeReason, knowledgePracticeUnavailableReason } from '@/utils/knowledgePractice'
import { DIFFICULTY_LABELS, formatDifficulty } from '@/utils/labels'
import {
  buildDefaultQuestionSetTitle,
  calculateTotalQuestionCount,
  MAX_CHAPTER_TITLES,
  MAX_KNOWLEDGE_POINT_LENGTH,
  MAX_KNOWLEDGE_POINTS,
  MAX_QUESTION_COUNT,
  normalizeKnowledgePoints,
  validateKnowledgeScope,
  type QuizGenerateFormState,
  type QuizGenerateSubmission
} from './quizHelpers'
import { useQuizScopeMetadata } from './useQuizScopeMetadata'

const props = defineProps<{
  modelValue: boolean
  generating: boolean
  materials: MaterialPageItem[]
  materialsLoading: boolean
  materialsLoaded: boolean
  materialsError: string
  aiConfig: Pick<AiConfigResponse, 'enabled' | 'mockMode' | 'defaultModel'>
  aiConfigLoading: boolean
  aiConfigError: string
  regenerationSourceId: number | null
  regenerationConfig: QuestionRegenerationConfig | null
  regenerationLoading: boolean
  regenerationError: string
  practiceEntryActive: boolean
  initialGenerateRequest: {
    materialId: number
    knowledgePoint: string
    open: boolean
  }
}>()

const form = defineModel<QuizGenerateFormState>('form', { required: true })

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  'switch-new': []
  'reload-materials': []
  'reload-ai-config': []
  submit: [payload: QuizGenerateSubmission]
}>()

const router = useRouter()
const userStore = useUserStore()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const regenerationReviewed = ref(false)
const lastAutoQuestionSetTitle = ref('')
const knowledgePointOptions = ref<string[]>([])
const knowledgePointsLoading = ref(false)
const knowledgePointsError = ref('')
let knowledgePointsRequestId = 0
let disposed = false

const {
  scopeMetadata,
  scopeMetaLoading,
  scopeMetaError,
  hasPageNumbers,
  pageCoverage,
  loadScopeMetadata,
  formatChapterOption
} = useQuizScopeMetadata(() => form.value.materialId)

const totalQuestionCount = computed(() => calculateTotalQuestionCount(form.value))
const isQuestionCountValid = computed(
  () => totalQuestionCount.value >= 1 && totalQuestionCount.value <= MAX_QUESTION_COUNT
)
const hasSelectedMaterial = computed(() => props.materials.some((item) => item.id === form.value.materialId))
const regenerationCanSubmit = computed(
  () => !props.regenerationSourceId || props.regenerationConfig?.parameterMode === 'SAVED' || regenerationReviewed.value
)

const practiceEntryNotice = computed(() => {
  if (!props.practiceEntryActive || props.regenerationSourceId) return ''
  if (!hasSelectedMaterial.value) {
    return (
      knowledgePracticeUnavailableReason(
        {
          ...props.initialGenerateRequest,
          knowledgePoint: props.initialGenerateRequest.knowledgePoint || '资料练习'
        },
        {
          materials: props.materials,
          loaded: props.materialsLoaded,
          loading: props.materialsLoading,
          error: props.materialsError
        }
      ) || '请先选一份可用的资料，再设置知识点。'
    )
  }
  if (
    form.value.scope === 'KNOWLEDGE' &&
    !form.value.knowledgePoints.length &&
    props.initialGenerateRequest.knowledgePoint
  ) {
    const reason = knowledgePointPracticeReason(props.initialGenerateRequest.knowledgePoint)
    if (reason) return `${reason} 请在下面手动设置知识点。`
  }
  return ''
})

const knowledgeScopeError = computed(() => {
  if (form.value.scope === 'PAGE_RANGE') {
    if (!form.value.materialId) return '请先选择一份资料。'
    if (scopeMetaLoading.value) return '正在读取资料页码…'
    if (scopeMetaError.value) return scopeMetaError.value
  }
  return validateKnowledgeScope(form.value.scope, form.value.knowledgePoints, totalQuestionCount.value, {
    chapterTitles: form.value.chapterTitles,
    startPage: form.value.startPage,
    endPage: form.value.endPage,
    extractMode: false,
    hasPageNumbers: hasPageNumbers.value,
    minPageNo: scopeMetadata.value?.minPageNo,
    maxPageNo: scopeMetadata.value?.maxPageNo,
    availablePageNumbers: scopeMetadata.value?.availablePageNumbers
  })
})

const syncDefaultQuestionSetTitle = () => {
  if (props.regenerationSourceId) return
  const material = form.value.materialId ? props.materials.find((item) => item.id === form.value.materialId) : undefined
  const nextAutoTitle = buildDefaultQuestionSetTitle(material?.title, form.value.scope, form.value.knowledgePoints, {
    chapterTitles: form.value.chapterTitles,
    startPage: form.value.startPage,
    endPage: form.value.endPage,
    extractMode: false
  })
  if (!form.value.questionSetTitle.trim() || form.value.questionSetTitle === lastAutoQuestionSetTitle.value) {
    form.value.questionSetTitle = nextAutoTitle
  }
  lastAutoQuestionSetTitle.value = nextAutoTitle
}

const updateKnowledgePoints = (points: string[]) => {
  form.value.knowledgePoints = normalizeKnowledgePoints(points)
}

const loadKnowledgePoints = async () => {
  const materialId = form.value.materialId
  const requestId = ++knowledgePointsRequestId
  knowledgePointOptions.value = []
  knowledgePointsError.value = ''
  knowledgePointsLoading.value = Boolean(materialId)
  if (!materialId) return
  try {
    const response = await getQuestionKnowledgePointsApi(materialId)
    if (disposed || requestId !== knowledgePointsRequestId) return
    const points: unknown = response.data.data
    knowledgePointOptions.value = Array.isArray(points)
      ? [
          ...new Set(
            points
              .filter((point): point is string => typeof point === 'string')
              .map((point) => point.trim())
              .filter((point) => point && point.length <= MAX_KNOWLEDGE_POINT_LENGTH)
          )
        ]
      : []
  } catch (error) {
    if (!disposed && requestId === knowledgePointsRequestId) {
      knowledgePointsError.value = getErrorMessage(error, '推荐的知识点没有加载出来')
    }
  } finally {
    if (!disposed && requestId === knowledgePointsRequestId) knowledgePointsLoading.value = false
  }
}

watch(
  () => form.value.materialId,
  (id, previousId) => {
    if (previousId !== undefined) {
      form.value.knowledgePoints = []
      form.value.chapterTitles = []
      form.value.startPage = undefined
      form.value.endPage = undefined
    }
    void loadKnowledgePoints()
    if (id || previousId) syncDefaultQuestionSetTitle()
  },
  { immediate: true }
)

watch(
  [
    () => form.value.scope,
    () => form.value.knowledgePoints.join('\u0000'),
    () => form.value.chapterTitles.join('\u0000'),
    () => form.value.startPage,
    () => form.value.endPage
  ],
  () => syncDefaultQuestionSetTitle()
)

watch(
  () => [props.regenerationSourceId, props.regenerationConfig] as const,
  () => {
    regenerationReviewed.value = false
  }
)

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      syncDefaultQuestionSetTitle()
      if (props.aiConfigError && !props.aiConfigLoading) emit('reload-ai-config')
    }
  }
)

const handleSubmit = () => {
  if (props.generating || props.regenerationLoading || props.regenerationError || !regenerationCanSubmit.value) return
  if (!form.value.materialId || !hasSelectedMaterial.value) {
    ElMessage.warning('请先选择资料')
    return
  }
  if (knowledgeScopeError.value) {
    ElMessage.warning(knowledgeScopeError.value)
    return
  }
  if (totalQuestionCount.value <= 0) {
    ElMessage.warning('至少设置一种题型的数量')
    return
  }
  if (totalQuestionCount.value > MAX_QUESTION_COUNT) {
    ElMessage.warning(`一次最多出 ${MAX_QUESTION_COUNT} 道题`)
    return
  }
  emit('submit', {
    materialId: form.value.materialId,
    sourceQuestionSetId: props.regenerationSourceId,
    title: form.value.questionSetTitle.trim() || undefined,
    modelName: form.value.modelName.trim() || undefined,
    rawModelName: form.value.modelName.trim(),
    questionCount: totalQuestionCount.value,
    singleCount: form.value.singleCount,
    multipleCount: form.value.multipleCount,
    judgeCount: form.value.judgeCount,
    shortAnswerCount: form.value.shortAnswerCount,
    difficultyLevel: form.value.difficultyLevel,
    scope: form.value.scope,
    knowledgePoints: [...form.value.knowledgePoints],
    chapterTitles: [...form.value.chapterTitles],
    startPage: form.value.startPage,
    endPage: form.value.endPage,
    configurationReviewed: props.regenerationConfig?.parameterMode === 'SAVED' || regenerationReviewed.value
  })
}

defineExpose({
  syncDefaultQuestionSetTitle
})

onUnmounted(() => {
  disposed = true
  knowledgePointsRequestId++
})
</script>

<style scoped src="./quiz-dialog.css"></style>
<style scoped>
.quiz-form-heading {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 4px 12px;
  margin: 4px 0 10px;
}
.quiz-form-heading strong {
  color: var(--text);
  font-size: 14px;
  font-weight: 500;
}
.quiz-form-heading span {
  color: var(--muted);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}
.quiz-count-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 0 12px;
}
.quiz-count-grid .el-form-item {
  margin-bottom: 8px;
}
.quiz-count-grid .el-input-number {
  width: 100%;
}
.quiz-count-grid + .quiz-scope-help {
  margin: 0 0 12px;
}
.quiz-difficulty-field {
  margin-top: 8px;
}
.quiz-regeneration-confirm {
  height: auto;
  margin-top: 4px;
}
.quiz-regeneration-confirm :deep(.el-checkbox__label) {
  white-space: normal;
}
@media (max-width: 640px) {
  .quiz-count-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
