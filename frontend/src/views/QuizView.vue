<template>
  <section class="learning-page quiz-view" aria-labelledby="quiz-view-title">
    <header class="page-header">
      <div class="page-title-row">
        <PageBackButton />
        <div>
          <h1 id="quiz-view-title" class="page-title">题集</h1>
          <p class="page-desc">根据资料出题，可以按知识点、题型和难度来出。交卷后自动批改，答错的题会进错题本。</p>
        </div>
      </div>
      <div class="toolbar toolbar--flush">
        <el-button class="quiz-generate-button" type="primary" :disabled="generating" @click="openNewGeneration"
          ><AppIcon name="plus" :size="16" />生成题集</el-button
        >
      </div>
    </header>

    <div class="workspace-panel">
      <div class="workspace-toolbar workspace-toolbar--filter">
        <div
          id="quiz-list-filters"
          class="filter-bar mobile-filter-bar"
          :class="{ 'is-expanded': mobileFiltersOpen }"
          role="search"
          aria-label="筛选题集"
        >
          <el-input
            v-model="filters.keyword"
            clearable
            placeholder="搜索题集名称"
            aria-label="搜索题集名称"
            @keyup.enter="autoQuery.runNow"
          >
            <template #prefix><AppIcon name="search" :size="16" /></template>
          </el-input>
          <MobileFilterToggle v-model="mobileFiltersOpen" :count="mobileFilterCount" controls="quiz-list-filters" />
          <el-select
            v-model="filters.status"
            class="mobile-filter-detail"
            clearable
            placeholder="全部状态"
            aria-label="按状态筛选"
          >
            <el-option
              v-for="status in FILTERABLE_STATUSES"
              :key="status"
              :label="formatQuestionSetStatus(status)"
              :value="status"
            />
          </el-select>
          <el-select
            v-model="filters.difficultyLevel"
            class="mobile-filter-detail"
            clearable
            placeholder="全部难度"
            aria-label="按难度筛选"
          >
            <el-option v-for="level in 5" :key="level" :label="formatDifficulty(level)" :value="level" />
          </el-select>
          <el-button v-if="hasFilters" class="mobile-filter-detail" text @click="resetFilters">清除筛选</el-button>
        </div>
        <el-button text :loading="questionSetLoading" aria-label="刷新题集列表" @click="loadQuestionSets()">
          <AppIcon v-if="!questionSetLoading" name="refresh" :size="16" /><span class="workspace-toolbar__refresh-label"
            >刷新</span
          >
        </el-button>
      </div>

      <p v-if="taskStatusText" class="workspace-progress" role="status">
        <span class="workspace-progress__spinner" aria-hidden="true" />{{ taskStatusText }}
        <el-button
          v-if="currentTask && canCancelAiTask(currentTask)"
          size="small"
          :disabled="cancellingId !== null"
          :loading="cancellingId === currentTask.id"
          @click="cancelGeneration(currentTask.id, 'QUESTION_GENERATE')"
        >取消任务</el-button>
      </p>
      <div v-if="questionSetLoading" class="record-list" role="status" aria-label="正在加载题集">
        <div v-for="i in 4" :key="i" class="list-row record-row record-row--loading" aria-hidden="true">
          <span class="skeleton record-row__sk-lead" />
          <div class="record-row__main">
            <span class="skeleton record-row__sk-title" />
            <span class="skeleton record-row__sk-meta" />
          </div>
          <span class="skeleton record-row__sk-actions" />
        </div>
      </div>
      <EmptyState
        v-else-if="loadError"
        class="quiz-list-error"
        variant="error"
        aria-label="题集暂时无法加载，可重新加载"
      >
        <el-button class="quiz-retry-button" type="primary" plain @click="loadQuestionSets()">重新加载</el-button>
      </EmptyState>
      <EmptyState
        v-else-if="!questionSets.length && hasFilters"
        icon="search"
        title="没有找到匹配的题集"
        description="换个关键词，或者清除筛选条件再看看。"
      >
        <el-button @click="resetFilters">清除筛选</el-button>
      </EmptyState>
      <EmptyState
        v-else-if="!questionSets.length"
        icon="quiz"
        title="还没有题集"
        :description="
          materials.length
            ? '选一份资料，设置题型、题量和难度，就能生成一套题。'
            : '先在资料库上传一份资料，解析完成后就能出题。'
        "
      >
        <el-button
          v-if="materials.length"
          class="quiz-generate-button"
          type="primary"
          :disabled="generating"
          @click="openNewGeneration"
          >生成题集</el-button
        >
        <el-button v-else type="primary" @click="router.push('/materials')">去资料库</el-button>
      </EmptyState>
      <ul v-else class="record-list">
        <li
          v-for="item in questionSets"
          :key="item.id"
          class="list-row record-row quiz-row"
          :class="{
            'quiz-row--generating': item.status === 'GENERATING',
            'quiz-row--failed': item.status === 'FAILED'
          }"
        >
          <div class="quiz-row__head">
            <span
              class="quiz-row__count"
              :class="{
                'is-generating': item.status === 'GENERATING',
                'is-failed': item.status === 'FAILED',
                'is-muted':
                  !canPreviewQuestionSet(item.status) && item.status !== 'GENERATING' && item.status !== 'FAILED'
              }"
              :title="
                canPreviewQuestionSet(item.status) ? `${item.questionCount} 道题` : `计划 ${item.questionCount} 道题`
              "
            >
              <b>{{ item.questionCount ?? '–' }}</b>
              <small>题</small>
            </span>
            <div class="quiz-row__heading">
              <div class="quiz-row__title-bar">
                <h2 class="record-row__title quiz-row__title">
                  <button v-if="canPreviewQuestionSet(item.status)" type="button" @click="viewQuestionSet(item)">
                    {{ item.title }}
                  </button>
                  <span v-else>{{ item.title }}</span>
                </h2>
                <StatusPill
                  v-if="item.status !== 'PUBLISHED'"
                  class="quiz-row__status"
                  :tone="statusTone(item.status)"
                  :label="formatQuestionSetStatus(item.status)"
                />
                <StatusPill
                  v-else-if="item.sourceType === 'RESOURCE_EXTRACT'"
                  class="quiz-row__status"
                  tone="brand"
                  label="原题提取"
                />
                <GenerationModeBadge
                  v-else-if="item.generationMode === 'MOCK'"
                  class="quiz-row__status"
                  :mode="item.generationMode"
                />
              </div>
              <p v-if="CARD_HINTS[item.status || '']" class="record-row__desc quiz-row__hint">
                {{ CARD_HINTS[item.status || ''] }}
              </p>
              <p class="record-row__meta quiz-row__meta">
                <span v-if="canPreviewQuestionSet(item.status)" class="record-row__chip quiz-row__meta-pill"
                  >满分 {{ item.totalScore }} 分</span
                >
                <span class="record-row__chip quiz-row__meta-pill">{{ formatDifficulty(item.difficultyLevel) }}</span>
                <time :datetime="item.createdAt" :title="formatDateTime(item.createdAt)">{{
                  formatRelativeDay(item.createdAt)
                }}</time>
              </p>
            </div>
          </div>
          <div class="record-row__actions quiz-row__actions" role="group" :aria-label="`${item.title}的操作`">
            <el-button
              v-if="canPracticeQuestionSet(item.status)"
              size="small"
              type="primary"
              plain
              :loading="startingQuestionSetId === item.id"
              :disabled="startingQuestionSetId !== null && startingQuestionSetId !== item.id"
              @click="startPractice(item.id)"
              >开始练习</el-button
            >
            <el-button
              v-else-if="item.status === 'GENERATING'"
              size="small"
              type="primary"
              plain
              @click="router.push('/ai-tasks')"
              >查看进度</el-button
            >
            <el-button v-else-if="item.status === 'FAILED'" size="small" @click="router.push('/ai-tasks')"
              >查看原因</el-button
            >
            <el-button
              v-if="item.status === 'GENERATING' && item.taskId && !(taskStatusText && item.taskId === currentTask?.id)"
              size="small"
              :disabled="cancellingId !== null"
              :loading="cancellingId === item.taskId"
              @click="cancelGeneration(item.taskId, 'QUESTION_GENERATE')"
            >取消任务</el-button>
            <el-button v-if="canPreviewQuestionSet(item.status)" size="small" text @click="viewQuestionSet(item)"
              >预览</el-button
            >
            <el-button
              v-if="canPreviewQuestionSet(item.status)"
              size="small"
              text
              :disabled="generating"
              @click="openRegeneration(item)"
              >重新生成</el-button
            >
            <el-dropdown
              trigger="click"
              :disabled="item.status === 'GENERATING' || actionLoadingId !== null"
              @command="(command: string) => command === 'delete' && removeQuestionSet(item)"
            >
              <IconMenuButton
                :label="`${item.title}的更多操作`"
                :loading="actionLoadingId === item.id"
                :disabled="item.status === 'GENERATING'"
              />
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="delete" class="menu-item--danger">删除题集</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>
        </li>
      </ul>

      <footer v-if="!questionSetLoading && !loadError && total > 0" class="workspace-pagination">
        <span class="workspace-pagination__meta">{{ hasFilters ? `找到 ${total} 套题集` : `共 ${total} 套题集` }}</span>
        <el-pagination
          v-model:current-page="page.current"
          v-model:page-size="page.size"
          :page-sizes="[10, 20, 50]"
          :pager-count="5"
          layout="sizes, prev, pager, next"
          :total="total"
          @current-change="loadQuestionSets()"
          @size-change="loadQuestionSets()"
        />
      </footer>
    </div>

    <QuizGenerateDialog
      ref="generateDialogRef"
      v-model="generateDialogVisible"
      :form="form"
      @update:form="Object.assign(form, $event)"
      :generating="generating"
      :materials="materials"
      :materials-loading="materialsLoading"
      :materials-loaded="materialsLoaded"
      :materials-error="materialsError"
      :ai-config="aiConfig"
      :ai-config-loading="aiConfigLoading"
      :ai-config-error="aiConfigError"
      :regeneration-source-id="regenerationSourceId"
      :regeneration-config="regenerationConfig"
      :regeneration-loading="regenerationLoading"
      :regeneration-error="regenerationError"
      :practice-entry-active="practiceEntryActive"
      :initial-generate-request="initialGenerateRequest"
      @switch-new="openNewGeneration"
      @reload-materials="loadMaterials"
      @reload-ai-config="loadAiConfig"
      @submit="generateQuestionSet"
    />

    <QuizExtractDialog
      ref="extractDialogRef"
      v-model="extractDialogVisible"
      :form="extractForm"
      @update:form="Object.assign(extractForm, $event)"
      :generating="generating"
      :materials="materials"
      :materials-loading="materialsLoading"
      :materials-error="materialsError"
      :ai-config="aiConfig"
      :ai-config-loading="aiConfigLoading"
      :ai-config-error="aiConfigError"
      @reload-materials="loadMaterials"
      @reload-ai-config="loadAiConfig"
      @submit="extractQuestionSet"
    />

    <QuizPreviewDrawer
      v-model="drawerVisible"
      :detail="questionSetDetail"
      :loading="detailLoading"
      :error="detailError"
      :generating="generating"
      :starting-question-set-id="startingQuestionSetId"
      @retry="previewTarget && viewQuestionSet(previewTarget)"
      @regenerate="openRegeneration"
      @start-practice="startPractice"
      @question-updated="handleQuestionUpdated"
    />
  </section>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useRoute, useRouter } from 'vue-router'
import {
  getAiConfigApi,
  submitQuestionGenerateTaskApi,
  type AiConfigResponse,
  type AiTaskDetail
} from '@/api/modules/ai'
import { startPracticeApi } from '@/api/modules/practice'
import {
  deleteQuestionSetApi,
  getQuestionRegenerationConfigApi,
  getQuestionSetDetailApi,
  getQuestionSetPageApi,
  regenerateQuestionSetApi,
  type QuestionRegenerationConfig
} from '@/api/modules/question'
import { canCancelAiTask, isAiTaskSuccess, isAiTaskTerminal, parseAiTaskResult } from '@/utils/aiTask'
import { useGenerationCancellation } from '@/composables/useGenerationCancellation'
import { confirmDanger } from '@/utils/confirm'
import { getErrorMessage } from '@/utils/errorMessage'
import { formatDateTime, formatRelativeDay } from '@/utils/format'
import { knowledgePointPracticeReason } from '@/utils/knowledgePractice'
import { formatDifficulty, formatQuestionSetStatus, statusTone } from '@/utils/labels'
import { useAssistantContext } from '@/composables/useAssistantContext'
import { useAutoListQuery } from '@/composables/useAutoListQuery'
import { useLatestRequest } from '@/composables/useLatestRequest'
import { useParsedMaterials } from '@/composables/useParsedMaterials'
import { usePolling } from '@/composables/usePolling'
import AppIcon from '@/components/AppIcon.vue'
import PageBackButton from '@/components/layout/PageBackButton.vue'
import MobileFilterToggle from '@/components/MobileFilterToggle.vue'
import EmptyState from '@/components/EmptyState.vue'
import GenerationModeBadge from '@/components/GenerationModeBadge.vue'
import IconMenuButton from '@/components/IconMenuButton.vue'
import StatusPill from '@/components/StatusPill.vue'
import QuizExtractDialog from '@/components/quiz/QuizExtractDialog.vue'
import QuizGenerateDialog from '@/components/quiz/QuizGenerateDialog.vue'
import QuizPreviewDrawer from '@/components/quiz/QuizPreviewDrawer.vue'
import {
  CARD_HINTS,
  FILTERABLE_STATUSES,
  canPracticeQuestionSet,
  canPreviewQuestionSet,
  createDefaultQuizExtractForm,
  createDefaultQuizForm,
  normalizeKnowledgePoints,
  type AssistantQuestionContext,
  type QuestionSetDetail,
  type QuestionSetItem,
  type QuestionSetQuestion,
  type QuizExtractSubmission,
  type QuizGenerateSubmission
} from '@/components/quiz/quizHelpers'

const route = useRoute()
const parsePage = (value: unknown) =>
  typeof value === 'string' && /^[1-9]\d*$/.test(value) && Number.isSafeInteger(Number(value)) ? Number(value) : undefined

// 保存入口参数，异步加载期间助手上下文的路由更新不影响专项练习预填。
const initialGenerateRequest = {
  materialId: Number(route.query.materialId),
  knowledgePoint: typeof route.query.knowledgePoint === 'string' ? route.query.knowledgePoint.trim() : '',
  open: route.query.generate === '1',
  extractMode: route.query.mode === 'extract',
  pageRange: route.query.scope === 'PAGE_RANGE' || 'startPage' in route.query || 'endPage' in route.query,
  startPage: parsePage(route.query.startPage),
  // 旧版阅读器只传当前页，按单页提取，显式传入的非法结束页则留空待填写。
  endPage: parsePage('endPage' in route.query ? route.query.endPage : route.query.startPage)
}
const router = useRouter()
const assistantContext = useAssistantContext()
const {
  materials,
  loading: materialsLoading,
  loaded: materialsLoaded,
  error: materialsError,
  load: loadMaterials
} = useParsedMaterials()
const practiceEntryActive = ref(initialGenerateRequest.open && !initialGenerateRequest.extractMode)

const generateDialogRef = ref<InstanceType<typeof QuizGenerateDialog> | null>(null)
const extractDialogRef = ref<InstanceType<typeof QuizExtractDialog> | null>(null)
const questionSets = ref<QuestionSetItem[]>([])
const total = ref(0)
const questionSetDetail = ref<QuestionSetDetail | null>(null)
const questionSetLoading = ref(false)
const loadError = ref('')
const generating = ref(false)
const activeTaskVerb = ref<'出题' | '提取原题'>('出题')
const detailLoading = ref(false)
const detailError = ref('')
const previewTarget = ref<QuestionSetItem | null>(null)
const drawerVisible = ref(false)
const generateDialogVisible = ref(false)
const extractDialogVisible = ref(false)
const regenerationSourceId = ref<number | null>(null)
const regenerationConfig = ref<QuestionRegenerationConfig | null>(null)
const regenerationLoading = ref(false)
const regenerationError = ref('')
let regenerationRequestId = 0
const actionLoadingId = ref<number | null>(null)
const startingQuestionSetId = ref<number | null>(null)
const currentTask = ref<AiTaskDetail | null>(null)
const { cancelGeneration, cancellingId, waitForGeneration } = useGenerationCancellation((task) => {
  if (task.taskType !== 'QUESTION_GENERATE') return
  if (currentTask.value?.id === task.id) currentTask.value = task
  void loadQuestionSets(true)
})
const pendingQuestionContext = ref<AssistantQuestionContext | null>(null)
let viewDisposed = false

const aiConfig = ref<Pick<AiConfigResponse, 'enabled' | 'mockMode' | 'defaultModel'>>({
  enabled: true,
  mockMode: true,
  defaultModel: ''
})
const aiConfigLoading = ref(false)
const aiConfigError = ref('')

const form = reactive(createDefaultQuizForm())
const extractForm = reactive(createDefaultQuizExtractForm())

const filters = reactive({
  keyword: '',
  status: '',
  difficultyLevel: undefined as number | undefined
})
const hasFilters = computed(() => Boolean(filters.keyword || filters.status || filters.difficultyLevel))
const mobileFiltersOpen = ref(false)
const mobileFilterCount = computed(() => [filters.status, filters.difficultyLevel].filter(Boolean).length)

const page = reactive({ current: 1, size: 10 })

const autoQuery = useAutoListQuery([() => filters.keyword, () => filters.status, () => filters.difficultyLevel], () => {
  page.current = 1
  return loadQuestionSets()
})

/** 学习助手优先关注当前打开的预览、提取或生成表单，再回退至题集列表。 */
const preferredAssistantQuestionContext = computed<AssistantQuestionContext>(() => {
  if (drawerVisible.value && questionSetDetail.value?.id) {
    return { questionSetId: questionSetDetail.value.id, materialId: questionSetDetail.value.materialId }
  }
  if (drawerVisible.value && pendingQuestionContext.value?.questionSetId) {
    return pendingQuestionContext.value
  }
  if (extractDialogVisible.value && extractForm.materialId) {
    return { materialId: extractForm.materialId }
  }
  if (generateDialogVisible.value && form.materialId) {
    return { materialId: form.materialId }
  }
  if (questionSets.value[0]?.id) {
    return { questionSetId: questionSets.value[0].id, materialId: questionSets.value[0].materialId }
  }
  if (currentTask.value?.bizId) {
    return { materialId: Number(currentTask.value.bizId) }
  }
  return {}
})

const taskStatusText = computed(() => {
  if (!generating.value || !currentTask.value || isAiTaskTerminal(currentTask.value.status)) return ''
  const materialLabel = materials.value.find((item) => item.id === currentTask.value?.bizId)?.title
  return `正在根据${materialLabel ? `“${materialLabel}”` : '资料'}${activeTaskVerb.value}，完成后会自动打开预览。`
})

watch(drawerVisible, (visible) => {
  if (!visible) pendingQuestionContext.value = null
})

watch(generateDialogVisible, (visible) => {
  if (!visible) {
    regenerationRequestId++
    regenerationLoading.value = false
  }
})

// 只有真实存在的正整数 id 才会写入路由，数据尚未加载时会清掉过期的上下文。
const toPositiveId = (value?: number) => (Number.isInteger(value) && Number(value) > 0 ? Number(value) : undefined)
watch(
  () => [preferredAssistantQuestionContext.value.questionSetId, preferredAssistantQuestionContext.value.materialId],
  ([questionSetId, materialId]) => {
    void assistantContext.sync({ questionSetId: toPositiveId(questionSetId), materialId: toPositiveId(materialId) })
  },
  { immediate: true }
)

const openNewGeneration = async () => {
  if (generating.value) return
  practiceEntryActive.value = false
  regenerationRequestId++
  const wasRegeneration = Boolean(regenerationSourceId.value)
  regenerationSourceId.value = null
  regenerationConfig.value = null
  regenerationLoading.value = false
  regenerationError.value = ''
  drawerVisible.value = false
  extractDialogVisible.value = false
  if (wasRegeneration) {
    Object.assign(form, createDefaultQuizForm())
    await nextTick()
  }
  generateDialogRef.value?.syncDefaultQuestionSetTitle()
  generateDialogVisible.value = true
}

const openRegeneration = async (item: QuestionSetItem) => {
  if (generating.value || !canPreviewQuestionSet(item.status)) return
  const requestId = ++regenerationRequestId
  regenerationSourceId.value = item.id
  regenerationConfig.value = null
  regenerationLoading.value = true
  regenerationError.value = ''
  drawerVisible.value = false
  extractDialogVisible.value = false
  generateDialogVisible.value = true
  try {
    const response = await getQuestionRegenerationConfigApi(item.id)
    if (viewDisposed || requestId !== regenerationRequestId || !generateDialogVisible.value) return
    const config = response.data.data as QuestionRegenerationConfig
    if (
      !config?.request ||
      config.sourceQuestionSetId !== item.id ||
      !['SAVED', 'LEGACY_REVIEW'].includes(config.parameterMode)
    )
      throw new Error('上次的出题设置不完整，请稍后重试。')
    form.materialId = config.materialId
    await nextTick()
    if (viewDisposed || requestId !== regenerationRequestId || !generateDialogVisible.value) return
    const request = config.request
    const resolvedScope = request.knowledgePoints?.length
      ? 'KNOWLEDGE'
      : request.chapterTitles?.length
        ? 'CHAPTER'
        : request.startPage || request.endPage
          ? 'PAGE_RANGE'
          : 'MATERIAL'
    Object.assign(form, {
      questionSetTitle: `${config.title || item.title} - 重新生成`.slice(0, 200),
      modelName: request.modelName || '',
      singleCount: request.singleCount ?? 0,
      multipleCount: request.multipleCount ?? 0,
      judgeCount: request.judgeCount ?? 0,
      shortAnswerCount: request.shortAnswerCount ?? 0,
      difficultyLevel: request.difficultyLevel ?? 3,
      scope: resolvedScope,
      knowledgePoints: [...(request.knowledgePoints || [])],
      chapterTitles: [...(request.chapterTitles || [])],
      startPage: request.startPage,
      endPage: request.endPage
    })
    regenerationConfig.value = config
  } catch (error) {
    if (!viewDisposed && requestId === regenerationRequestId)
      regenerationError.value = getErrorMessage(error, '请稍后重试，或者改为生成新题集。')
  } finally {
    if (!viewDisposed && requestId === regenerationRequestId) regenerationLoading.value = false
  }
}

const resetFilters = () => {
  autoQuery.runAfterMutation(() => {
    filters.keyword = ''
    filters.status = ''
    filters.difficultyLevel = undefined
    page.current = 1
  })
}

/** AI 配置只影响生成对话框里的提示，读取失败不弹 toast，改为在对话框内提示。 */
const loadAiConfig = async () => {
  aiConfigLoading.value = true
  try {
    const res = await getAiConfigApi()
    aiConfig.value = res.data.data
    aiConfigError.value = ''
  } catch (error) {
    aiConfigError.value = getErrorMessage(error, '请稍后重试')
  } finally {
    aiConfigLoading.value = false
  }
}

const questionSetRequest = useLatestRequest()

/** `silent` 为 true 时不显示骨架屏、不改动错误态，供轮询与后台刷新使用。 */
const loadQuestionSets = async (silent = false) => {
  if (viewDisposed) return
  if (silent && questionSetLoading.value) return
  const requestId = questionSetRequest.begin()
  if (!silent) {
    questionSetLoading.value = true
    loadError.value = ''
  }
  try {
    const res = await getQuestionSetPageApi({
      current: page.current,
      size: page.size,
      keyword: filters.keyword || undefined,
      status: filters.status || undefined,
      difficultyLevel: filters.difficultyLevel
    })
    if (viewDisposed || !questionSetRequest.isLatest(requestId)) return
    questionSets.value = res.data.data.records || []
    total.value = res.data.data.total || 0
    loadError.value = ''
  } catch (error) {
    if (!viewDisposed && questionSetRequest.isLatest(requestId) && !silent) {
      loadError.value = getErrorMessage(error, '请稍后重试。')
    }
  } finally {
    if (!viewDisposed && questionSetRequest.isLatest(requestId)) questionSetLoading.value = false
  }
}

usePolling(
  () => questionSets.value.some((item) => item.status === 'GENERATING'),
  () => loadQuestionSets(true),
  3000
)

const runQuestionTask = async (
  fallbackMaterialId: number,
  options: { isExtract: boolean },
  submit: () => Promise<AiTaskDetail>
) => {
  if (generating.value) return
  generating.value = true
  activeTaskVerb.value = options.isExtract ? '提取原题' : '出题'
  currentTask.value = null
  try {
    const submittedTask = await submit()
    if (viewDisposed) return
    currentTask.value = submittedTask
    if (options.isExtract) {
      extractDialogVisible.value = false
      ElMessage.success('已开始提取原题')
    } else {
      generateDialogVisible.value = false
      ElMessage.success('已开始出题')
    }
    // 后台刷新即可：保留用户当前的筛选与页码，不闪骨架屏。
    await loadQuestionSets(true)

    // 出题或提取慢时持续等待，直到任务结束或用户离开本页；偶发网络错误会自动重试。
    if (viewDisposed || currentTask.value?.status === 'CANCELLED') return
    const finishedTask = await waitForGeneration(submittedTask.id, (task) => {
      currentTask.value = task
    })
    if (viewDisposed || !finishedTask || !isAiTaskTerminal(finishedTask.status)) return
    currentTask.value = finishedTask
    await loadQuestionSets(true)
    if (viewDisposed) return
    if (finishedTask.status === 'CANCELLED') return
    if (!isAiTaskSuccess(finishedTask.status)) {
      throw new Error(finishedTask.errorMessage || (options.isExtract ? '原题没有提取成功' : '题集没有生成成功'))
    }

    const taskResult = parseAiTaskResult<QuestionSetDetail>(finishedTask)
    if (taskResult) {
      questionSetDetail.value = taskResult
      detailError.value = ''
      pendingQuestionContext.value = {
        questionSetId: taskResult.id,
        materialId: taskResult.materialId || fallbackMaterialId
      }
      drawerVisible.value = true
    }
    if (taskResult?.generationMode === 'MOCK') {
      ElMessage.success(options.isExtract ? '题集已提取（演示模式）' : '题集已生成（演示模式）')
    } else {
      ElMessage.success(options.isExtract ? '原题已提取为题集' : '题集已生成')
    }
  } catch (error) {
    if (!viewDisposed) {
      const fallbackError = options.isExtract
        ? '原题没有提取成功，可以在任务中心查看原因。'
        : '题集没有生成成功，可以在任务中心查看原因。'
      ElMessage.error(getErrorMessage(error, fallbackError))
      if (currentTask.value && !isAiTaskTerminal(currentTask.value.status)) await loadQuestionSets(true)
    }
  } finally {
    generating.value = false
  }
}

const generateQuestionSet = async (submission: QuizGenerateSubmission) => {
  await runQuestionTask(submission.materialId, { isExtract: false }, async () => {
    const payload = {
      modelName: submission.modelName,
      title: submission.title,
      questionCount: submission.questionCount,
      singleCount: submission.singleCount,
      multipleCount: submission.multipleCount,
      judgeCount: submission.judgeCount,
      shortAnswerCount: submission.shortAnswerCount,
      difficultyLevel: submission.difficultyLevel,
      knowledgePoints: submission.scope === 'KNOWLEDGE' ? submission.knowledgePoints : undefined,
      chapterTitles: submission.scope === 'CHAPTER' ? submission.chapterTitles : undefined,
      startPage: submission.scope === 'PAGE_RANGE' ? submission.startPage : undefined,
      endPage: submission.scope === 'PAGE_RANGE' ? submission.endPage : undefined
    }
    const submitRes = submission.sourceQuestionSetId
      ? await regenerateQuestionSetApi(submission.sourceQuestionSetId, {
          ...payload,
          modelName: submission.rawModelName,
          knowledgePoints: submission.scope === 'KNOWLEDGE' ? submission.knowledgePoints : [],
          configurationReviewed: submission.configurationReviewed
        })
      : await submitQuestionGenerateTaskApi(submission.materialId, payload)
    return submitRes.data.data as AiTaskDetail
  })
}

const extractQuestionSet = async (submission: QuizExtractSubmission) => {
  await runQuestionTask(submission.materialId, { isExtract: true }, async () => {
    const payload = {
      modelName: submission.modelName,
      title: submission.title,
      questionCount: submission.questionCount,
      chapterTitles: submission.scope === 'CHAPTER' ? submission.chapterTitles : undefined,
      startPage: submission.scope === 'PAGE_RANGE' ? submission.startPage : undefined,
      endPage: submission.scope === 'PAGE_RANGE' ? submission.endPage : undefined,
      extractMode: true,
      answerMaterialId: submission.answerMaterialId,
      forceReextract: submission.forceReextract ? true : undefined
    }
    const submitRes = await submitQuestionGenerateTaskApi(submission.materialId, payload)
    return submitRes.data.data as AiTaskDetail
  })
}

const questionSetDetailRequest = useLatestRequest()

const viewQuestionSet = async (item: QuestionSetItem) => {
  if (!canPreviewQuestionSet(item.status)) return
  const requestId = questionSetDetailRequest.begin()
  previewTarget.value = item
  detailError.value = ''
  drawerVisible.value = true
  detailLoading.value = true
  questionSetDetail.value = null
  pendingQuestionContext.value = { questionSetId: item.id, materialId: item.materialId }
  try {
    const res = await getQuestionSetDetailApi(item.id)
    if (viewDisposed || !questionSetDetailRequest.isLatest(requestId)) return
    questionSetDetail.value = res.data.data
  } catch (error) {
    if (viewDisposed || !questionSetDetailRequest.isLatest(requestId)) return
    questionSetDetail.value = null
    pendingQuestionContext.value = null
    detailError.value = getErrorMessage(error, '请稍后重试。')
  } finally {
    if (questionSetDetailRequest.isLatest(requestId)) detailLoading.value = false
  }
}

const handleQuestionUpdated = (updated: QuestionSetQuestion) => {
  if (!questionSetDetail.value?.questions) return
  questionSetDetail.value = {
    ...questionSetDetail.value,
    questions: questionSetDetail.value.questions.map((item) => (item.id === updated.id ? { ...item, ...updated } : item)),
    totalScore: questionSetDetail.value.questions.reduce(
      (sum, item) => sum + Number((item.id === updated.id ? updated.score : item.score) || 0),
      0
    )
  }
  void loadQuestionSets(true)
}

const startPractice = async (questionSetId: number) => {
  if (startingQuestionSetId.value !== null) return
  startingQuestionSetId.value = questionSetId
  try {
    const res = await startPracticeApi(questionSetId)
    router.push({ path: '/practice', query: { sessionId: String(res.data.data.sessionId) } })
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '练习没有开始，请稍后重试。'))
  } finally {
    startingQuestionSetId.value = null
  }
}

const removeQuestionSet = async ({ id, title, status }: QuestionSetItem) => {
  if (actionLoadingId.value !== null || status === 'GENERATING') return
  actionLoadingId.value = id
  try {
    const confirmed = await confirmDanger(
      `删除「${title}」将同时删除全部题目、关联的练习记录和答题内容，删除后无法恢复。`,
      { title: '删除题集', confirmText: '确认删除题集' }
    )
    if (!confirmed || viewDisposed) return
    await deleteQuestionSetApi(id)
    ElMessage.success('题集已删除')
    if (questionSetDetail.value?.id === id) {
      drawerVisible.value = false
      questionSetDetail.value = null
      pendingQuestionContext.value = null
    }
    await loadQuestionSets()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '没有删除成功，请稍后重试。'))
  } finally {
    actionLoadingId.value = null
  }
}

onMounted(async () => {
  await Promise.all([loadAiConfig(), loadMaterials(), loadQuestionSets()])
  if (viewDisposed) return
  const queryId = initialGenerateRequest.materialId
  const matchedMaterial = queryId && materials.value.some((item) => item.id === queryId)
  if (initialGenerateRequest.extractMode) {
    if (matchedMaterial) extractForm.materialId = queryId
    await nextTick()
    if (initialGenerateRequest.pageRange) {
      extractForm.scope = 'PAGE_RANGE'
      extractForm.startPage = initialGenerateRequest.startPage
      extractForm.endPage = initialGenerateRequest.endPage
    }
    if (initialGenerateRequest.open) {
      extractDialogVisible.value = true
    }
    extractDialogRef.value?.syncDefaultQuestionSetTitle()
    return
  }
  if (matchedMaterial) form.materialId = queryId
  await nextTick()
  if (initialGenerateRequest.knowledgePoint) {
    form.scope = 'KNOWLEDGE'
    if (
      materials.value.some((item) => item.id === form.materialId) &&
      !knowledgePointPracticeReason(initialGenerateRequest.knowledgePoint)
    ) {
      form.knowledgePoints = normalizeKnowledgePoints([initialGenerateRequest.knowledgePoint])
    }
  }
  if (initialGenerateRequest.open) {
    generateDialogVisible.value = true
  }
  generateDialogRef.value?.syncDefaultQuestionSetTitle()
})

onUnmounted(() => {
  viewDisposed = true
  regenerationRequestId++
})
</script>

<style scoped>
.quiz-list-error :deep(.empty-state__icon) {
  color: var(--blue);
  background: var(--blue-soft);
  box-shadow: none;
}
:root .el-button.quiz-retry-button {
  --el-button-text-color: var(--blue);
  --el-button-bg-color: var(--blue-soft);
  --el-button-border-color: transparent;
  --el-button-hover-text-color: var(--blue);
  --el-button-hover-bg-color: color-mix(in srgb, var(--blue) 15%, var(--panel));
  --el-button-hover-border-color: transparent;
  --el-button-active-text-color: var(--blue);
  --el-button-active-bg-color: color-mix(in srgb, var(--blue) 20%, var(--panel));
  --el-button-active-border-color: transparent;
  box-shadow: none;
}
.quiz-row .record-row__actions {
  flex-wrap: wrap;
}
.quiz-row__head {
  display: flex;
  align-items: flex-start;
  gap: 14px;
  min-width: 0;
}
.quiz-row__heading {
  flex: 1 1 0;
  min-width: 0;
}
.quiz-row__title-bar {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  min-width: 0;
}
.quiz-row__title {
  flex: 1 1 auto;
  min-width: 0;
  margin: 0;
  font-size: 15.5px;
  font-weight: 600;
  line-height: 1.45;
}
.quiz-row__title > :first-child {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  overflow: hidden;
  white-space: normal;
  overflow-wrap: anywhere;
}
.quiz-row__status {
  flex: 0 0 auto;
  margin-top: 1px;
}
.quiz-row__count {
  display: inline-flex;
  flex: 0 0 54px;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 2px;
  width: 54px;
  height: 54px;
  border: 1px solid color-mix(in srgb, var(--brand) 16%, transparent);
  border-radius: 14px;
  background: var(--brand-light);
  color: var(--brand-ink);
  line-height: 1;
  white-space: nowrap;
  text-align: center;
}
.quiz-row__count b {
  font-size: 19px;
  font-weight: 700;
  line-height: 1.05;
  font-variant-numeric: tabular-nums;
}
.quiz-row__count small {
  font-size: 11px;
  font-weight: 500;
  line-height: 1;
  opacity: 0.78;
}
.quiz-row__count.is-generating {
  border-color: color-mix(in srgb, var(--brand) 28%, transparent);
  background: var(--brand-soft);
  color: var(--brand);
}
.quiz-row__count.is-failed {
  border-color: color-mix(in srgb, var(--red) 24%, transparent);
  background: var(--red-soft);
  color: var(--red);
}
.quiz-row__count.is-muted {
  border-color: var(--line);
  background: var(--bg-secondary);
  color: var(--muted);
}
.quiz-row__hint {
  margin: 6px 0 0;
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.5;
}
.quiz-row__meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 8px;
  margin-top: 10px;
}
.quiz-row__meta-pill {
  padding: 2px 8px;
  border-radius: 6px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 500;
  line-height: 1.45;
}
.quiz-row__meta > time {
  color: var(--muted);
  font-size: 12px;
}
.quiz-row__meta > time::before {
  content: none;
}
.quiz-view .workspace-progress {
  gap: 10px;
  padding: 11px 16px;
  border: 1px solid color-mix(in srgb, var(--brand) 18%, var(--line));
  border-radius: 12px;
  background: var(--brand-light);
  color: var(--brand-ink);
  font-size: 13px;
  font-weight: 500;
}
.quiz-view .workspace-progress__spinner {
  border-color: color-mix(in srgb, var(--brand) 24%, transparent);
  border-top-color: var(--brand);
}
.quiz-row--generating {
  position: relative;
  overflow: hidden;
  border-color: color-mix(in srgb, var(--brand) 28%, var(--line));
  background: linear-gradient(180deg, color-mix(in srgb, var(--brand-light) 72%, var(--panel)) 0%, var(--panel) 56%);
}
.quiz-row--generating::before {
  content: '';
  position: absolute;
  inset: 0 0 auto;
  height: 3px;
  background: linear-gradient(
    90deg,
    transparent 0%,
    color-mix(in srgb, var(--brand) 30%, transparent) 22%,
    var(--brand) 50%,
    color-mix(in srgb, var(--brand) 30%, transparent) 78%,
    transparent 100%
  );
  background-size: 200% 100%;
  animation: quiz-progress-sweep 2s var(--ease-in-out) infinite;
}
@keyframes quiz-progress-sweep {
  0% {
    background-position: 100% 0;
  }
  100% {
    background-position: -100% 0;
  }
}
@media (prefers-reduced-motion: reduce) {
  .quiz-row--generating::before {
    animation: none;
    background: var(--brand);
    opacity: 0.45;
  }
}
@media (max-width: 760px) {
  .quiz-view .quiz-row {
    display: flex;
    flex-direction: column;
    gap: 12px;
    padding: 16px;
  }
  .quiz-row__actions {
    width: 100%;
    padding-top: 10px;
    border-top: 1px solid var(--line-subtle);
  }
  .quiz-row__actions > .el-dropdown {
    margin-left: auto;
  }
  :root .el-button.quiz-generate-button {
    --el-button-text-color: var(--nav-active, #1677ff);
    --el-button-bg-color: var(--panel);
    --el-button-border-color: color-mix(in srgb, var(--nav-active, #1677ff) 38%, var(--line-strong));
    --el-button-hover-text-color: var(--nav-active, #1677ff);
    --el-button-hover-bg-color: var(--nav-active-soft, #eef5ff);
    --el-button-hover-border-color: var(--nav-active, #1677ff);
    --el-button-active-text-color: var(--nav-active, #1677ff);
    --el-button-active-bg-color: color-mix(in srgb, var(--nav-active, #1677ff) 14%, var(--panel));
    --el-button-active-border-color: var(--nav-active, #1677ff);
    --el-button-disabled-text-color: var(--muted);
    --el-button-disabled-bg-color: var(--bg-secondary);
    --el-button-disabled-border-color: var(--line);
    box-shadow: var(--shadow-sm);
  }
  :root .el-button.quiz-generate-button,
  :root .quiz-view > .page-header .el-button.quiz-generate-button {
    min-width: 44px;
    height: 44px;
    min-height: 44px;
    padding: 0 14px;
    border-radius: 12px;
    font-size: 13px;
  }
  :root .el-button.quiz-retry-button {
    height: 44px;
    min-height: 44px;
    padding-inline: 16px;
    border-radius: 10px;
    font-size: 13px;
  }
}
@media (min-width: 761px) {
  :root .el-button.quiz-generate-button {
    --el-button-text-color: var(--nav-active, #1677ff);
    --el-button-bg-color: var(--panel);
    --el-button-border-color: color-mix(in srgb, var(--nav-active, #1677ff) 38%, var(--line-strong));
    --el-button-hover-text-color: var(--nav-active, #1677ff);
    --el-button-hover-bg-color: var(--nav-active-soft, #eef5ff);
    --el-button-hover-border-color: var(--nav-active, #1677ff);
    --el-button-active-text-color: var(--nav-active, #1677ff);
    --el-button-active-bg-color: color-mix(in srgb, var(--nav-active, #1677ff) 14%, var(--panel));
    --el-button-active-border-color: var(--nav-active, #1677ff);
    --el-button-disabled-text-color: var(--muted);
    --el-button-disabled-bg-color: var(--bg-secondary);
    --el-button-disabled-border-color: var(--line);
    height: 40px;
    min-height: 40px;
    padding-inline: 18px;
    border-radius: 10px;
    font-size: 14px;
    box-shadow: var(--shadow-sm);
  }
  .quiz-view {
    max-width: none;
  }
  .quiz-view > .page-header .page-desc {
    display: none;
  }
  .quiz-view > .workspace-panel {
    overflow: visible;
    border: 0;
    border-radius: 0;
    background: transparent;
  }
  .quiz-view .workspace-toolbar {
    margin-bottom: 16px;
    padding: 12px 16px;
    border: 1px solid var(--line);
    border-radius: 16px;
    background: var(--panel);
  }
  .quiz-view .record-list {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(380px, 1fr));
    gap: 16px;
  }
  .quiz-view .record-row {
    display: flex;
    flex-direction: column;
    justify-content: space-between;
    gap: 0;
    min-width: 0;
    padding: 0;
    border: 1px solid var(--line);
    border-radius: 16px;
    background: var(--panel);
    box-shadow: var(--shadow-sm);
    overflow: hidden;
    transition:
      border-color var(--duration-fast) ease,
      box-shadow var(--duration-fast) ease,
      transform var(--duration-fast) ease;
  }
  .quiz-view .record-row:hover {
    border-color: var(--line-strong);
    box-shadow: var(--shadow);
  }
  .quiz-view .quiz-row--generating {
    border-color: color-mix(in srgb, var(--brand) 30%, var(--line));
    background: linear-gradient(180deg, color-mix(in srgb, var(--brand-light) 72%, var(--panel)) 0%, var(--panel) 58%);
  }
  .quiz-view .quiz-row--generating:hover {
    border-color: color-mix(in srgb, var(--brand) 44%, var(--line));
  }
  .quiz-view .quiz-row--failed {
    border-color: color-mix(in srgb, var(--red) 24%, var(--line));
  }
  .quiz-view .quiz-row__head {
    flex: 1 1 auto;
    padding: 18px 18px 16px;
  }
  .quiz-view .record-row__actions {
    display: flex;
    align-items: center;
    justify-content: flex-start;
    flex-wrap: wrap;
    gap: 6px;
    min-width: 0;
    padding: 10px 14px 10px 18px;
    border-top: 1px solid var(--line-subtle);
    background: color-mix(in srgb, var(--bg) 42%, var(--panel));
  }
  .quiz-view .record-row__actions > .el-dropdown {
    margin-left: auto;
  }
  .quiz-view .record-row__actions > .el-button,
  .quiz-view .record-row__actions :deep(.icon-menu-button) {
    min-height: 36px;
    border-radius: 10px;
  }
  .quiz-view .record-row__sk-actions {
    width: 160px;
    margin: 12px 18px 14px;
  }
  .quiz-view .workspace-pagination {
    padding: 18px 0 0;
    border: 0;
  }
  .quiz-view .workspace-progress {
    margin-bottom: 16px;
  }
}
@media (min-width: 761px) and (max-width: 980px) {
  .quiz-view .record-list {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
