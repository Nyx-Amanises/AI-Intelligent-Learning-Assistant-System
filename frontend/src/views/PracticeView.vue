<template>
  <section
    class="learning-page practice-view"
    :class="{ 'practice-view--current': activeTab === 'current' && practiceDetail }"
    aria-labelledby="practice-view-title"
  >
    <nav
      v-if="activeTab === 'current' && practiceDetail?.questionIds?.length"
      class="practice-navigation"
      aria-label="练习导航"
    >
      <RouterLink to="/wrong-questions" class="practice-back-link" @click="savePracticeDraft">返回错题本</RouterLink>
    </nav>
    <header class="page-header">
      <div class="page-title-row">
        <PageBackButton
          v-if="activeTab === 'current' && (practiceDetail || detailSessionId)"
          :to="practiceBack.path"
          :label="practiceBack.label"
          @click="savePracticeDraft"
        />
        <PageBackButton v-else />
        <div>
          <h1 id="practice-view-title" class="page-title">练习记录</h1>
          <p class="page-desc">继续未完成的练习，或回顾交卷后的成绩、答案和解析。</p>
        </div>
      </div>
      <div
        v-if="
          (assistantPracticeContext && isSubmitted) ||
          !(activeTab === 'current' && (practiceDetail || detailSessionId))
        "
        class="toolbar toolbar--flush"
      >
        <el-button v-if="assistantPracticeContext && isSubmitted" type="primary" @click="analyzePractice"
          ><AppIcon name="assistant" :size="16" />分析这次练习</el-button
        >
        <el-button v-else type="primary" @click="router.push('/quiz')"
          ><AppIcon name="plus" :size="16" />选择题集</el-button
        >
      </div>
    </header>

    <div class="workspace-panel">
      <div class="workspace-toolbar">
        <div class="workspace-tabs" aria-label="练习视图">
          <button
            type="button"
            class="workspace-tab"
            :class="{ 'workspace-tab--active': activeTab === 'current' }"
            :aria-pressed="activeTab === 'current'"
            @click="activeTab = 'current'"
          >
            当前练习
          </button>
          <button
            type="button"
            class="workspace-tab"
            :class="{ 'workspace-tab--active': activeTab === 'history' }"
            :aria-pressed="activeTab === 'history'"
            @click="showHistory"
          >
            历史记录 <span class="practice-tab-count">{{ total }}</span>
          </button>
          <button
            v-if="drafts.length || draftError || draftLoading || activeTab === 'drafts'"
            type="button"
            class="workspace-tab"
            :class="{ 'workspace-tab--active': activeTab === 'drafts' }"
            :aria-pressed="activeTab === 'drafts'"
            @click="showDrafts"
          >
            草稿 <span class="practice-tab-count">{{ drafts.length }}</span>
          </button>
        </div>
        <StatusPill
          v-if="practiceDetail && activeTab === 'current'"
          class="practice-current-status"
          :tone="hasPendingAiReview ? (reviewError ? 'failed' : 'processing') : statusTone(practiceDetail.sessionStatus)"
          :label="hasPendingAiReview ? (reviewError ? '评分未完成' : '待评分') : formatPracticeStatus(practiceDetail.sessionStatus)"
        />
        <el-button
          v-if="activeTab === 'history'"
          text
          :loading="historyLoading"
          aria-label="刷新练习记录"
          @click="loadHistory"
        >
          <AppIcon v-if="!historyLoading" name="refresh" :size="16" /><span class="workspace-toolbar__refresh-label"
            >刷新</span
          >
        </el-button>
      </div>

      <div v-if="activeTab === 'drafts'" class="practice-history">
        <p class="draft-note">草稿保存在当前浏览器，交卷后移入历史记录。</p>
        <p v-if="draftLoading" role="status" class="draft-note">正在核对草稿…</p>
        <EmptyState v-else-if="draftError" variant="error" title="草稿暂时无法加载" :description="draftError">
          <el-button @click="loadDrafts">重新加载</el-button>
        </EmptyState>
        <ul v-if="drafts.length" class="record-list">
          <li v-for="draft in drafts" :key="draft.sessionId" class="list-row record-row practice-draft">
            <AppIcon name="practice" :size="22" />
            <div class="record-row__main">
              <h2 class="record-row__title">
                <button type="button" @click="openPracticeFromHistory(draft.sessionId)">{{ draft.sessionName }}</button>
              </h2>
              <p class="record-row__meta">
                <span>已答 {{ draft.answeredCount }} / {{ draft.totalQuestions }} 题</span>
                <span v-if="draft.updatedAt">{{ formatDateTime(draft.updatedAt) }} 保存</span>
              </p>
            </div>
            <div class="record-row__actions">
              <el-button type="primary" plain @click="openPracticeFromHistory(draft.sessionId)">继续练习</el-button>
            </div>
          </li>
        </ul>
        <EmptyState v-else-if="!draftLoading && !draftError" icon="practice" title="暂无草稿" description="作答后会自动保存草稿。" />
      </div>
      <div v-else-if="activeTab === 'history'">
        <PracticeHistoryList
          v-model:current="page.current"
          v-model:size="page.size"
          :records="historyRecords"
          :total="total"
          :loading="historyLoading"
          :error="historyError"
          :action-loading-id="actionLoadingId"
          @open="openPracticeFromHistory"
          @reload="loadHistory"
          @page-change="loadHistory"
          @rename="openRenameDialog({ id: $event.id, sessionName: $event.sessionName })"
          @restart="restartPractice($event.questionSetId, $event.questionIds)"
          @delete="removePractice($event.id)"
        />
      </div>

      <div v-else class="workspace-body">
        <div v-if="detailLoading" class="practice-loading" aria-live="polite">
          <el-skeleton :rows="6" animated /><span>{{
            submitting ? '正在提交并批改试卷…' : isSubmitted ? '正在加载练习结果…' : '正在准备练习…'
          }}</span>
        </div>
        <div v-else-if="practiceDetail" class="practice-paper-layout">
          <PracticePaper
            :answer-form="answerForm"
            @update:answer-form="updateDraft"
            :practice-detail="practiceDetail"
            :sections="groupedSections"
            :submitted="isSubmitted"
            :has-pending-ai-review="hasPendingAiReview"
            :pending-review-text="pendingReviewText"
            :review-error="reviewError"
            :answered-count="answeredCount"
            :unanswered-count="unansweredCount"
            :completion-percentage="completionPercentage"
            :submitting="submitting"
            :restarting="restarting"
            :back-label="practiceBack.label"
            @submit="submitPractice"
            @retry-review="ensurePracticeReviewTask(practiceDetail.sessionId, true)"
            @back="leavePractice"
            @restart="restartPractice(practiceDetail.questionSetId, practiceDetail.questionIds)"
            @rename="openRenameDialog({ id: practiceDetail.sessionId, sessionName: practiceDetail.sessionName })"
          />
          <PracticeAnswerSheet
            :sections="groupedSections"
            :answer-form="answerForm"
            :submitted="isSubmitted"
            :active-question-id="activeQuestionId"
            :answered-count="answeredCount"
            :total-questions="practiceDetail.totalQuestions || 0"
            @select="scrollToQuestion"
          />
        </div>
        <EmptyState
          v-else-if="detailError && detailSessionId"
          variant="error"
          icon="refresh"
          title="这次练习没有加载出来"
          :description="detailError"
        >
          <el-button @click="activeTab = 'history'">查看历史记录</el-button>
          <el-button type="primary" @click="loadPracticeDetail(detailSessionId)">重新加载</el-button>
        </EmptyState>
        <EmptyState
          v-else
          icon="practice"
          title="还没有打开练习"
          :description="
            total
              ? '从历史记录中查看成绩和解析，或选一套题集开始新的练习。'
              : '选择一套题集开始作答，提交后可查看成绩与解析。'
          "
        >
          <el-button v-if="total" @click="activeTab = 'history'">查看历史记录</el-button>
          <el-button type="primary" @click="router.push('/quiz')">选择题集</el-button>
        </EmptyState>
      </div>
    </div>

    <RenameDialog
      v-model="renameDialogVisible"
      title="修改练习名称"
      label="练习名称"
      placeholder="输入便于日后查找的名称"
      :initial-value="renameTarget?.sessionName || ''"
      :loading="renaming"
      @save="renamePracticeSession"
    />
  </section>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { submitPracticeReviewTaskApi } from '@/api/modules/ai'
import AppIcon from '@/components/AppIcon.vue'
import PageBackButton from '@/components/layout/PageBackButton.vue'
import {
  deletePracticeApi,
  getPracticeDetailApi,
  getPracticePageApi,
  renamePracticeApi,
  startPracticeApi,
  submitPracticeApi
} from '@/api/modules/practice'
import EmptyState from '@/components/EmptyState.vue'
import RenameDialog from '@/components/RenameDialog.vue'
import StatusPill from '@/components/StatusPill.vue'
import PracticeAnswerSheet from '@/components/practice/PracticeAnswerSheet.vue'
import PracticeHistoryList from '@/components/practice/PracticeHistoryList.vue'
import PracticePaper from '@/components/practice/PracticePaper.vue'
import {
  countAnswered,
  groupAnswers,
  isPendingReview,
  isSubmittedStatus,
  practiceReviewLabel,
  MAX_PRACTICE_ANSWER_LENGTH,
  type AnswerForm,
  type PracticeDetail,
  type PracticeHistoryItem
} from '@/components/practice/practiceHelpers'
import { useLatestRequest } from '@/composables/useLatestRequest'
import { useAssistantContext } from '@/composables/useAssistantContext'
import { isAiTaskSuccess, isAiTaskTerminal, waitForAiTaskUntilTerminal } from '@/utils/aiTask'
import { confirmDanger } from '@/utils/confirm'
import { getErrorMessage } from '@/utils/errorMessage'
import { formatDateTime } from '@/utils/format'
import { formatPracticeStatus, statusTone } from '@/utils/labels'
import { useUserStore } from '@/stores/user'
import {
  listPracticeDrafts,
  PRACTICE_DRAFT_KEY_PREFIX,
  readPracticeDraft,
  removePracticeDraft,
  writePracticeDraft,
  type PracticeDraft
} from '@/utils/practiceDraft'

const DRAFT_SAVE_INTERVAL = 800

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const owner = computed(() => userStore.profile?.id ?? 0)
const practiceBack = computed(() =>
  route.query.from === 'home' ? { path: '/dashboard', label: '返回首页' } : { path: '/quiz', label: '返回题集' }
)
const initialSessionId = Number(route.query.sessionId)
const assistantContext = useAssistantContext()
const emit = defineEmits<{ openAssistant: [request: { practiceSessionId: number }] }>()
const historyRecords = ref<PracticeHistoryItem[]>([])
const total = ref(0)
const practiceDetail = ref<PracticeDetail | null>(null)
const answerForm = ref<AnswerForm>({})
const historyLoading = ref(false)
const historyError = ref('')
const detailLoading = ref(false)
const detailError = ref('')
const detailSessionId = ref<number | null>(null)
const submitting = ref(false)
const restarting = ref(false)
const renaming = ref(false)
const activeTab = ref<'current' | 'history' | 'drafts'>(initialSessionId ? 'current' : 'history')
const actionLoadingId = ref<number | null>(null)
const activeQuestionId = ref<number | null>(null)
const reviewError = ref('')
const reviewTaskWaiting = ref(false)
const renameDialogVisible = ref(false)
const renameTarget = ref<{ id: number; sessionName: string } | null>(null)
let reviewGeneration = 0
let isViewActive = true
const page = reactive({ current: 1, size: 10 })
const positiveId = (value?: number) => (Number.isSafeInteger(value) && Number(value) > 0 ? value : undefined)
const assistantPracticeContext = computed(() => {
  const detail = practiceDetail.value
  if (
    activeTab.value !== 'current' ||
    detailLoading.value ||
    detailError.value ||
    !detail ||
    detail.sessionId !== detailSessionId.value ||
    detail.sessionId !== positiveId(Number(route.query.sessionId))
  )
    return null
  const practiceSessionId = positiveId(detail.sessionId)
  return practiceSessionId
    ? { practiceSessionId, questionSetId: positiveId(detail.questionSetId), materialId: positiveId(detail.materialId) }
    : null
})
watch(
  assistantPracticeContext,
  (context) => {
    void assistantContext.sync(context || {})
  },
  { immediate: true }
)
const analyzePractice = async () => {
  const context = assistantPracticeContext.value
  if (!context) return
  await assistantContext.sync(context)
  if (assistantPracticeContext.value?.practiceSessionId === context.practiceSessionId)
    emit('openAssistant', { practiceSessionId: context.practiceSessionId })
}

const isSubmitted = computed(() => isSubmittedStatus(practiceDetail.value?.sessionStatus))
const hasPendingAiReview = computed(() =>
  Boolean(isSubmitted.value && practiceDetail.value?.answers?.some((item) => isPendingReview(item)))
)
const pendingReviewText = computed(() => {
  if (!hasPendingAiReview.value) return ''
  return reviewTaskWaiting.value
    ? '客观题已批改，简答题正在评分，完成后会自动更新。'
    : '客观题已批改，简答题正在等待评分。结果会自动更新。'
})
const groupedSections = computed(() => groupAnswers(practiceDetail.value?.answers))
const answeredCount = computed(() => countAnswered(practiceDetail.value?.answers, answerForm.value))
const unansweredCount = computed(() => Math.max(0, (practiceDetail.value?.answers?.length || 0) - answeredCount.value))
const completionPercentage = computed(() => {
  const count = practiceDetail.value?.answers?.length || 0
  return count ? Math.round((answeredCount.value / count) * 100) : 0
})

// ---------- 草稿：本地保存未提交的答案 ----------

const drafts = ref<PracticeDraft[]>([])
const draftLoading = ref(false)
const draftError = ref('')
const draftRequest = useLatestRequest()
let draftSaveTimer: number | undefined
let draftDirty = false
let saveWarningShown = false

const loadDrafts = async () => {
  const request = draftRequest.begin()
  const account = owner.value
  const stale = () => !isViewActive || account !== owner.value || !draftRequest.isLatest(request)
  draftLoading.value = true
  draftError.value = ''
  try {
    const result = await listPracticeDrafts(account, stale)
    if (!stale()) drafts.value = result
  } catch (error) {
    if (!stale()) draftError.value = getErrorMessage(error, '暂时无法核对草稿，请稍后重试。')
  } finally {
    if (!stale()) draftLoading.value = false
  }
}

const clearPracticeDraft = (sessionId: number, account = owner.value) => {
  removePracticeDraft(account, sessionId)
  if (account !== owner.value) return
  if (practiceDetail.value?.sessionId === sessionId) draftDirty = false
  drafts.value = drafts.value.filter((draft) => draft.sessionId !== sessionId)
}

// 仅在用户修改后写入。切换练习、离开页面或另一标签页提交时，不能用旧表单回填草稿。
const savePracticeDraft = (account: number | Event = owner.value) => {
  window.clearTimeout(draftSaveTimer)
  draftSaveTimer = undefined
  const detail = practiceDetail.value
  if (!draftDirty || !detail || isSubmitted.value) return
  const ownerId = typeof account === 'number' ? account : owner.value
  const answered = countAnswered(detail.answers, answerForm.value)
  if (!answered) {
    clearPracticeDraft(detail.sessionId, ownerId)
    return
  }
  if (!writePracticeDraft(ownerId, detail.sessionId, answerForm.value)) {
    if (!saveWarningShown) ElMessage.warning('草稿未能保存，请检查浏览器的本地存储空间。')
    saveWarningShown = true
    return
  }
  draftDirty = false
  saveWarningShown = false
  if (ownerId === owner.value) {
    const { sessionId, sessionName, materialId } = detail
    const entry = { sessionId, sessionName, materialId, answeredCount: answered,
      totalQuestions: detail.totalQuestions ?? detail.answers?.length ?? 0, updatedAt: Date.now() }
    drafts.value = [entry, ...drafts.value.filter((draft) => draft.sessionId !== sessionId)]
  }
}

const updateDraft = (answers: AnswerForm) => {
  answerForm.value = answers
  draftDirty = true
  if (draftSaveTimer === undefined) draftSaveTimer = window.setTimeout(savePracticeDraft, DRAFT_SAVE_INTERVAL)
}

const showDrafts = () => {
  savePracticeDraft()
  activeTab.value = 'drafts'
  void loadDrafts()
}

const showHistory = () => {
  savePracticeDraft()
  activeTab.value = 'history'
  if (historyRecords.value.some((item) => item.pendingReviewCount)) void loadHistory()
}

const saveDraftWhenHidden = () => {
  if (document.visibilityState === 'hidden') savePracticeDraft()
}

const syncDraftsFromOtherTabs = (event: StorageEvent) => {
  if (event.key?.startsWith(PRACTICE_DRAFT_KEY_PREFIX)) void loadDrafts()
}

const restorePracticeDraft = () => {
  const detail = practiceDetail.value
  if (!detail || isSubmitted.value || !detail.answers?.length) return
  const saved = readPracticeDraft(owner.value, detail.sessionId)
  if (!saved) return
  for (const { questionId } of detail.answers) {
    if (saved.answers[questionId] != null) answerForm.value[questionId] = saved.answers[questionId]
  }
}

const syncAnswerForm = () => {
  draftDirty = false
  const form: AnswerForm = {}
  ;(practiceDetail.value?.answers || []).forEach((item) => {
    form[item.questionId] = item.userAnswer || ''
  })
  answerForm.value = form
}

const leavePractice = () => {
  savePracticeDraft()
  void router.push(practiceBack.value.path)
}

// 顶栏或浏览器返回也先保存，让首页挂载时就能读到最后一次作答。
onBeforeRouteLeave(() => {
  savePracticeDraft()
})

// ---------- 简答题 AI 评分等待 ----------

const resetReviewTaskWaiting = () => {
  reviewGeneration++
  reviewError.value = ''
  reviewTaskWaiting.value = false
}

const ensurePracticeReviewTask = async (sessionId: number, retry = false) => {
  if (reviewTaskWaiting.value || practiceDetail.value?.sessionId !== sessionId || !hasPendingAiReview.value) return
  const generation = ++reviewGeneration
  const stale = () =>
    !isViewActive || generation !== reviewGeneration || detailSessionId.value !== sessionId
  reviewTaskWaiting.value = true
  reviewError.value = ''
  try {
    let taskId = practiceDetail.value.reviewTaskId
    // 新交卷由服务端派单。只在旧记录缺少任务或用户主动重试时请求补单。
    if (!taskId || retry) {
      const submitRes = await submitPracticeReviewTaskApi(sessionId)
      if (stale()) return
      taskId = submitRes.data.data.id
      if (practiceDetail.value) {
        practiceDetail.value.reviewTaskId = taskId
        practiceDetail.value.reviewRetryable = false
      }
      void loadHistory()
    }
    if (!taskId) throw new Error('暂时无法获取简答题评分任务')
    const finishedTask = await waitForAiTaskUntilTerminal(taskId, { shouldStop: stale })
    if (stale() || !finishedTask || !isAiTaskTerminal(finishedTask.status)) return
    if (!isAiTaskSuccess(finishedTask.status)) {
      throw new Error(finishedTask.errorMessage || '简答题评分任务执行失败')
    }

    await Promise.all([loadPracticeDetail(sessionId, true), loadHistory()])
    if (!stale() && practiceDetail.value && !hasPendingAiReview.value) ElMessage.success('简答题评分已完成')
  } catch (error) {
    if (stale()) return
    // 另一端可能已经完成评分，先同步结果，确实仍待评分时才显示重试。
    await Promise.all([loadPracticeDetail(sessionId, true), loadHistory()])
    if (!stale() && hasPendingAiReview.value) reviewError.value = getErrorMessage(error, '简答题评分任务失败')
  } finally {
    if (!stale()) reviewTaskWaiting.value = false
  }
}

// ---------- 加载 ----------

const scrollToQuestion = (questionId: number) => {
  activeQuestionId.value = questionId
  const target = document.getElementById(`question-${questionId}`)
  target?.scrollIntoView({
    behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth',
    block: 'start'
  })
}
let focusedQuestionLink = ''
const focusLinkedQuestion = async () => {
  const hash = route.hash
  const match = /^#question-([1-9]\d*)$/.exec(hash)
  if (!match) {
    focusedQuestionLink = ''
    return
  }
  const questionId = match ? positiveId(Number(match[1])) : undefined
  const sessionId = positiveId(Number(route.query.sessionId))
  const link = `${sessionId}:${hash}`
  if (
    !questionId ||
    focusedQuestionLink === link ||
    detailLoading.value ||
    !sessionId ||
    practiceDetail.value?.sessionId !== sessionId ||
    !practiceDetail.value.answers?.some((answer) => answer.questionId === questionId)
  )
    return
  activeTab.value = 'current'
  await nextTick()
  if (isViewActive && route.hash === hash && practiceDetail.value?.sessionId === sessionId) {
    focusedQuestionLink = link
    scrollToQuestion(questionId)
  }
}
watch(
  [() => route.hash, () => practiceDetail.value?.sessionId, detailLoading],
  () => {
    void focusLinkedQuestion()
  },
  { flush: 'post' }
)

const historyRequest = useLatestRequest()

const loadHistory = () => refreshHistory(false)
let refreshingHistory = false
const refreshHistory = async (background: boolean) => {
  if (background && refreshingHistory) return
  refreshingHistory = true
  const requestId = historyRequest.begin()
  historyLoading.value = !background
  historyError.value = ''
  try {
    const res = await getPracticePageApi({ current: page.current, size: page.size })
    if (!historyRequest.isLatest(requestId)) return
    historyRecords.value = res.data.data.records || []
    total.value = res.data.data.total || 0
  } catch (error) {
    if (!historyRequest.isLatest(requestId)) return
    if (!background) historyError.value = getErrorMessage(error, '练习记录暂时无法加载，请稍后重试。')
  } finally {
    if (historyRequest.isLatest(requestId)) {
      refreshingHistory = false
      historyLoading.value = false
    }
  }
}

// 仅在用户停留的历史页仍有活跃任务时，按页更新进度。
watch([activeTab, historyRecords, historyLoading, historyError], (_, __, onCleanup) => {
  if (activeTab.value !== 'history' || historyLoading.value || historyError.value ||
      !historyRecords.value.some((item) => item.pendingReviewCount && !item.reviewRetryable)) return
  const timer = window.setInterval(() => {
    if (document.visibilityState === 'visible') void refreshHistory(true)
  }, 15000)
  onCleanup(() => window.clearInterval(timer))
})

const practiceDetailRequest = useLatestRequest()

/** 只负责拉取并展示练习详情；地址栏的 sessionId 由调用方通过 syncSessionQuery 同步。 */
const loadPracticeDetail = async (sessionId: number, silent = false) => {
  if (!isViewActive) return
  savePracticeDraft()
  const requestId = practiceDetailRequest.begin()
  detailLoading.value = true
  detailError.value = ''
  detailSessionId.value = sessionId
  try {
    const res = await getPracticeDetailApi(sessionId)
    if (!isViewActive || !practiceDetailRequest.isLatest(requestId)) return
    practiceDetail.value = res.data.data as PracticeDetail
    if (practiceDetail.value.sessionId !== sessionId) throw new Error('练习记录已变化，请刷新后重试。')
    syncAnswerForm()
    if (isSubmitted.value) clearPracticeDraft(sessionId)
    else restorePracticeDraft()
    activeQuestionId.value = practiceDetail.value?.answers?.[0]?.questionId || null
    if (hasPendingAiReview.value && !silent) {
      if (practiceDetail.value.reviewRetryable) {
        reviewError.value = practiceReviewLabel(practiceDetail.value.reviewTaskStatus, true) + '，可重新申请评分。'
      } else {
        void ensurePracticeReviewTask(sessionId)
      }
    }
  } catch (error) {
    if (!isViewActive || !practiceDetailRequest.isLatest(requestId)) return
    practiceDetail.value = null
    detailError.value = getErrorMessage(error, '这次练习暂时无法打开，请稍后重试。')
  } finally {
    if (practiceDetailRequest.isLatest(requestId)) detailLoading.value = false
  }
}

const syncSessionQuery = (sessionId?: number | null) => {
  if (route.path !== '/practice') return
  const current = typeof route.query.sessionId === 'string' ? route.query.sessionId : ''
  const next = sessionId ? String(sessionId) : ''
  if (current === next) return
  const query = { ...route.query }
  if (next) query.sessionId = next
  else delete query.sessionId
  void router.replace({ path: '/practice', query })
}

const openPracticeFromHistory = async (sessionId: number) => {
  resetReviewTaskWaiting()
  activeTab.value = 'current'
  syncSessionQuery(sessionId)
  await loadPracticeDetail(sessionId)
}

watch(
  () => route.query.sessionId,
  (value) => {
    const sessionId = positiveId(Number(value))
    if (!isViewActive || !sessionId || detailSessionId.value === sessionId) return
    resetReviewTaskWaiting()
    void loadPracticeDetail(sessionId)
    activeTab.value = 'current'
  }
)

// ---------- 操作 ----------

const openRenameDialog = (item: { id: number; sessionName: string }) => {
  renameTarget.value = item
  renameDialogVisible.value = true
}

const renamePracticeSession = async (sessionName: string) => {
  const target = renameTarget.value
  if (!target) return
  renaming.value = true
  try {
    await renamePracticeApi(target.id, sessionName)
    ElMessage.success('练习名称已更新')
    renameDialogVisible.value = false
    if (practiceDetail.value?.sessionId === target.id) {
      practiceDetail.value = { ...practiceDetail.value, sessionName }
    }
    const draft = drafts.value.find((item) => item.sessionId === target.id)
    if (draft) draft.sessionName = sessionName
    await loadHistory()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '修改练习名称失败'))
  } finally {
    renaming.value = false
  }
}

const restartPractice = async (questionSetId?: number, questionIds?: number[] | null) => {
  if (restarting.value) return
  if (!questionSetId) {
    ElMessage.warning('这条记录缺少题集信息，无法重新练习')
    return
  }
  restarting.value = true
  try {
    const res = await startPracticeApi(questionSetId, questionIds)
    ElMessage.success('新的练习已开始')
    page.current = 1
    resetReviewTaskWaiting()
    await loadHistory()
    const sessionId = Number(res.data.data.sessionId)
    syncSessionQuery(sessionId)
    await loadPracticeDetail(sessionId)
    activeTab.value = 'current'
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '重新开始练习失败'))
  } finally {
    restarting.value = false
  }
}

const removePractice = async (sessionId: number) => {
  const account = owner.value
  if (!(await confirmDanger('删除后这次练习记录和答案将不可恢复，确定继续吗？'))) return
  if (account !== owner.value) return
  const clearCurrent = practiceDetail.value?.sessionId === sessionId
  actionLoadingId.value = sessionId
  try {
    await deletePracticeApi(sessionId)
    ElMessage.success('练习记录已删除')
    clearPracticeDraft(sessionId, account)
    if (account !== owner.value) return
    if (clearCurrent) {
      resetReviewTaskWaiting()
      practiceDetail.value = null
      detailSessionId.value = null
      syncSessionQuery(null)
      activeTab.value = 'history'
    } else if (historyRecords.value.length === 1 && page.current > 1) {
      page.current -= 1
    }
    await loadHistory()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '删除练习失败'))
  } finally {
    actionLoadingId.value = null
  }
}

const canSubmitPractice = (sessionId: number) =>
  isViewActive &&
  !detailLoading.value &&
  !submitting.value &&
  !isSubmitted.value &&
  practiceDetail.value?.sessionId === sessionId &&
  detailSessionId.value === sessionId &&
  positiveId(Number(route.query.sessionId)) === sessionId

const submitPractice = async () => {
  const account = owner.value
  const submittingSessionId = practiceDetail.value?.sessionId
  if (!submittingSessionId || !canSubmitPractice(submittingSessionId)) return
  const overlongAnswer = groupedSections.value
    .flatMap((section) => section.items)
    .find((item) => (answerForm.value[item.questionId] || '').length > MAX_PRACTICE_ANSWER_LENGTH)
  if (overlongAnswer) {
    savePracticeDraft()
    scrollToQuestion(overlongAnswer.questionId)
    document.querySelector<HTMLTextAreaElement>(`#question-${overlongAnswer.questionId} textarea`)?.focus({
      preventScroll: true
    })
    ElMessage.warning(`第 ${overlongAnswer.globalIndex} 题答案超过 ${MAX_PRACTICE_ANSWER_LENGTH} 字符，请精简后提交`)
    return
  }
  if (unansweredCount.value > 0) {
    const confirmed = await confirmDanger(
      `还有 ${unansweredCount.value} 道题未作答。提交后将不能修改答案，确定提交吗？`,
      { title: '检查你的练习', confirmText: '仍然提交', cancelText: '继续作答' }
    )
    if (!confirmed) return
  }

  if (!canSubmitPractice(submittingSessionId) || account !== owner.value) return

  submitting.value = true
  try {
    const sessionId = submittingSessionId
    const answers = (practiceDetail.value?.answers || []).map((item) => ({
      questionId: item.questionId,
      userAnswer: answerForm.value[item.questionId] || ''
    }))
    const res = await submitPracticeApi(sessionId, answers)
    clearPracticeDraft(sessionId, account)
    if (!isViewActive || account !== owner.value || detailSessionId.value !== sessionId) return
    practiceDetail.value = res.data.data as PracticeDetail
    syncAnswerForm()
    void loadHistory()
    if (hasPendingAiReview.value) {
      ElMessage.success('练习已提交，简答题正在等待 AI 评分')
      void ensurePracticeReviewTask(sessionId)
      return
    }
    ElMessage.success('练习提交成功')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '提交练习失败'))
  } finally {
    submitting.value = false
  }
}

const initializePractice = async (requested?: number) => {
  const account = owner.value
  void loadHistory()
  const loadingDrafts = loadDrafts()
  if (requested) {
    await loadPracticeDetail(requested)
    return
  }
  await loadingDrafts
  if (!isViewActive || owner.value !== account || detailSessionId.value || activeTab.value === 'drafts') return
  const sessionId = drafts.value[0]?.sessionId
  if (!sessionId) return
  activeTab.value = 'current'
  syncSessionQuery(sessionId)
  await loadPracticeDetail(sessionId)
}

watch(owner, (current, previous) => {
  savePracticeDraft(previous)
  resetReviewTaskWaiting()
  historyRequest.invalidate()
  practiceDetailRequest.invalidate()
  draftRequest.invalidate()
  historyRecords.value = []
  drafts.value = []
  total.value = 0
  practiceDetail.value = null
  detailSessionId.value = null
  detailLoading.value = false
  draftLoading.value = false
  draftError.value = ''
  answerForm.value = {}
  activeTab.value = 'history'
  if (current) void initializePractice(previous ? undefined : positiveId(Number(route.query.sessionId)))
}, { flush: 'sync' })

onMounted(() => {
  // 刷新和页面冻结不会触发组件卸载；同步补存尚未到节流时间的答案。
  // pagehide 后保留监听，浏览器从 bfcache 恢复时可继续保存。
  window.addEventListener('pagehide', savePracticeDraft)
  window.addEventListener('storage', syncDraftsFromOtherTabs)
  document.addEventListener('visibilitychange', saveDraftWhenHidden)
  void initializePractice(positiveId(initialSessionId))
})

onUnmounted(() => {
  window.removeEventListener('pagehide', savePracticeDraft)
  window.removeEventListener('storage', syncDraftsFromOtherTabs)
  document.removeEventListener('visibilitychange', saveDraftWhenHidden)
  isViewActive = false
  historyRequest.invalidate()
  practiceDetailRequest.invalidate()
  draftRequest.invalidate()
  savePracticeDraft()
  resetReviewTaskWaiting()
})
</script>

<style scoped>
.practice-navigation {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 24px;
  margin-bottom: 18px;
}
.practice-back-link {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  min-height: 40px;
  color: var(--muted);
  font-size: 14px;
  line-height: 1.5;
  text-decoration: none;
}
.practice-back-link svg {
  width: 18px;
  height: 18px;
  flex: none;
}
.practice-back-link:hover {
  color: var(--brand);
}
.practice-back-link:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 4px;
  border-radius: 4px;
}
.practice-tab-count {
  margin-left: 6px;
  opacity: 0.7;
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}
.draft-note {
  color: var(--muted);
  font-size: 14px;
  margin: 0 0 15px;
}
.practice-draft {
  flex-wrap: wrap;
  gap: 12px;
  border-radius: 16px;
  background: var(--panel);
}
.practice-draft .record-row__title button {
  overflow-wrap: anywhere;
}
.practice-draft .record-row__actions {
  margin-left: auto;
}
.practice-loading {
  display: grid;
  gap: 24px;
  padding: 24px;
  color: var(--muted);
  font-size: 13px;
}
.practice-paper-layout {
  grid-template-columns: minmax(0, 1fr) 240px;
  gap: 22px;
}
@media (max-width: 1150px) {
  .practice-paper-layout {
    grid-template-columns: minmax(0, 1fr);
  }
  .practice-paper-layout > .practice-paper-sidebar {
    grid-row: 1;
  }
}
@media (max-width: 600px) {
  .practice-navigation {
    margin-bottom: 12px;
  }
  .practice-back-link {
    min-height: 44px;
  }
}
@media (max-width: 760px) {
  .practice-view .workspace-tabs:has(> :nth-child(3)) {
    gap: 4px;
    flex-wrap: wrap;
  }
  .practice-view .workspace-tabs:has(> :nth-child(3)) .workspace-tab {
    font-size: 14px;
    padding-inline: 8px;
  }
  .practice-view > .workspace-panel {
    overflow: visible;
    border: 0;
    border-radius: 0;
    background: transparent;
  }
  .practice-view > .workspace-panel > .workspace-toolbar {
    padding: 0 0 18px;
    border: 0;
    gap: 12px;
  }
  .practice-view > .workspace-panel > .workspace-body {
    padding: 0;
  }
  .workspace-tabs {
    gap: 8px;
    padding: 0;
    background: transparent;
  }
  .workspace-tab {
    min-height: 48px;
    padding: 10px 14px;
    border-radius: 14px;
    font-size: 16px;
  }
  .workspace-tab--active {
    background: var(--panel);
    color: var(--text);
    font-weight: 650;
    box-shadow: none;
  }
  .practice-navigation {
    margin-bottom: 8px;
  }
  .practice-view--current > .practice-navigation,
  .practice-view--current > .page-header,
  .practice-view--current .practice-current-status {
    display: none;
  }
  .practice-view--current > .workspace-panel > .workspace-toolbar {
    gap: 8px;
    padding-bottom: 10px;
  }
  .practice-view--current .workspace-tab {
    min-height: 44px;
    padding: 8px 12px;
    border-radius: 12px;
    font-size: 14px;
  }
  .practice-paper-layout {
    gap: 16px;
  }
  .practice-paper-layout > .practice-paper-sidebar {
    grid-row: 2;
  }
  .practice-loading {
    padding: 24px 0;
  }
}
@media (min-width: 761px) {
  .practice-view {
    max-width: none;
  }
  .practice-view > .page-header .page-desc {
    display: none;
  }
  .practice-view > .workspace-panel {
    overflow: visible;
    border: 0;
    border-radius: 0;
    background: transparent;
  }
  .practice-view > .workspace-panel > .workspace-toolbar {
    gap: 12px;
    margin-bottom: 18px;
    padding: 10px 16px;
    border: 1px solid var(--line);
    border-radius: 16px;
    background: var(--panel);
  }
  .practice-view > .workspace-panel > .workspace-body {
    padding: 0;
  }
  .practice-view .workspace-tabs {
    gap: 6px;
    padding: 0;
    background: transparent;
  }
  .practice-view .workspace-tab {
    min-height: 44px;
    padding: 10px 16px;
    border-radius: 12px;
  }
  .practice-view .workspace-tab--active {
    background: var(--bg-secondary);
    color: var(--text);
    box-shadow: none;
  }
  .practice-view :deep(.practice-history .record-list) {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(420px, 1fr));
    gap: 16px;
  }
  .practice-view :deep(.practice-history .record-row) {
    display: grid;
    grid-template-columns: 40px minmax(0, 1fr);
    grid-template-rows: minmax(0, 1fr) auto;
    gap: 14px;
    min-width: 0;
    padding: 18px;
    border: 1px solid var(--line);
    border-radius: 18px;
    background: var(--panel);
  }
  .practice-view :deep(.practice-history .record-row:hover) {
    border-color: var(--line-strong);
  }
  .practice-view :deep(.practice-history .record-row__title) {
    align-items: flex-start;
    flex-wrap: wrap;
    gap: 6px;
    font-size: 16px;
  }
  .practice-view :deep(.practice-history .record-row__title > :first-child) {
    display: -webkit-box;
    flex: 1 1 100%;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: 2;
    white-space: normal;
    overflow-wrap: anywhere;
  }
  .practice-view :deep(.practice-history .practice-record__result) {
    gap: 6px 14px;
    margin-top: 12px;
  }
  .practice-view :deep(.practice-history .record-row__actions) {
    grid-column: 1 / -1;
    align-self: end;
    justify-content: space-between;
    min-width: 0;
    padding: 12px 0 0;
    border-top: 1px solid var(--line);
  }
  .practice-view :deep(.practice-history .record-row__actions > .el-button),
  .practice-view :deep(.practice-history .icon-menu-button) {
    min-height: 44px;
    border-radius: 11px;
  }
  .practice-view :deep(.practice-history .record-row__sk-actions) {
    grid-column: 1 / -1;
    width: 160px;
    margin-top: 12px;
  }
  .practice-view :deep(.practice-history .workspace-pagination) {
    padding: 18px 0 0;
    border: 0;
  }
}
@media (min-width: 761px) and (max-width: 980px) {
  .practice-view :deep(.practice-history .record-list) {
    grid-template-columns: minmax(0, 1fr);
  }
}
@media (min-width: 1100px) {
  :global(body.note-split-open .practice-paper-layout) {
    grid-template-columns: minmax(0, 1fr);
  }
  :global(body.note-split-open .practice-paper-layout > .practice-paper-sidebar) {
    grid-row: 1;
    position: static;
    max-height: none;
  }
  :global(body.note-split-open .practice-paper-layout .practice-paper-sidebar__groups) {
    display: flex;
    flex-wrap: wrap;
    gap: 16px 22px;
  }
  :global(body.note-split-open .practice-paper-layout .practice-paper-sidebar__group) {
    min-width: 0;
    margin: 0;
  }
  :global(body.note-split-open .practice-paper-layout .practice-paper-sidebar__grid) {
    display: flex;
    flex-wrap: wrap;
  }
  :global(body.note-split-open .practice-paper-layout .practice-paper-sidebar__item) {
    width: 44px;
  }
}
</style>
