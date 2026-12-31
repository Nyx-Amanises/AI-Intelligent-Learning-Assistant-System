<template>
  <section class="learning-page task-view" aria-labelledby="task-view-title">
    <header class="page-header">
      <div class="page-title-row">
        <PageBackButton />
        <div>
          <h1 id="task-view-title" class="page-title">任务中心</h1>
          <p class="page-desc">查看总结、出题、评分和向量处理的进度。任务完成后，可以打开对应页面查看结果。</p>
        </div>
      </div>
    </header>

    <div class="workspace-panel">
      <div class="workspace-toolbar">
        <div class="filter-bar" role="search" aria-label="筛选任务">
          <el-select v-model="filters.taskType" clearable placeholder="任务类型" aria-label="按任务类型筛选">
            <el-option label="生成总结" value="SUMMARY" />
            <el-option label="生成题集" value="QUESTION_GENERATE" />
            <el-option label="简答题评分" value="PRACTICE_REVIEW" />
            <el-option label="生成向量" value="EMBEDDING" />
            <el-option label="PDF 本地 OCR" value="PDF_OCR" />
          </el-select>
          <el-select v-model="filters.status" clearable placeholder="全部状态" aria-label="按任务状态筛选">
            <el-option label="等待中" value="PENDING" />
            <el-option label="执行中" value="RUNNING" />
            <el-option label="已完成" value="SUCCESS" />
            <el-option label="失败" value="FAILED" />
            <el-option label="已取消" value="CANCELLED" />
          </el-select>
          <el-button v-if="hasFilters" text @click="resetFilters">清除筛选</el-button>
        </div>
        <el-button text :loading="loading" :disabled="taskActionBusy" @click="loadTasks()">
          <AppIcon v-if="!loading" name="refresh" :size="16" />刷新
        </el-button>
      </div>

      <p v-if="activeCount > 0 && !loadError" class="workspace-progress" role="status">
        <span class="workspace-progress__spinner" aria-hidden="true" />
        本页有 {{ activeCount }} 个任务正在处理，状态会自动更新。
      </p>
      <div class="task-view__body">
        <div v-if="loading" class="record-list" role="status" aria-label="正在加载任务">
          <div v-for="i in 4" :key="i" class="list-row record-row record-row--loading" aria-hidden="true">
            <span class="skeleton record-row__sk-lead" />
            <div class="record-row__main">
              <span class="skeleton record-row__sk-title" /><span class="skeleton record-row__sk-meta" />
            </div>
            <span class="skeleton record-row__sk-actions" />
          </div>
        </div>
        <EmptyState v-else-if="loadError" variant="error" title="任务列表没有加载出来" :description="loadError">
          <el-button type="primary" @click="loadTasks()">重新加载</el-button>
        </EmptyState>
        <EmptyState
          v-else-if="!tasks.length"
          icon="tasks"
          :title="hasFilters ? '没有找到匹配的任务' : '还没有任务记录'"
          :description="
            hasFilters
              ? '换个筛选条件，或者查看全部任务。'
              : '生成总结、题集、向量或提交简答题评分后，可以在这里查看进度。'
          "
        >
          <el-button v-if="hasFilters" @click="resetFilters">清除筛选</el-button>
          <el-button v-else type="primary" @click="router.push({ path: '/materials', query: { view: 'library' } })"
            >去我的资料</el-button
          >
        </EmptyState>
        <div v-else class="workspace-table">
          <div class="workspace-table__head workspace-table__head--task">
            <span>任务</span>
            <span>关联内容</span>
            <span>状态</span>
            <span>模型</span>
            <span>创建时间</span>
            <span>操作</span>
          </div>

          <div v-for="item in tasks" :key="item.id" class="workspace-table__row workspace-table__row--task">
            <div class="workspace-table__title">
              <strong>{{ formatTaskType(item.taskType) }}</strong>
              <GenerationModeBadge
                v-if="['SUMMARY', 'QUESTION_GENERATE'].includes(item.taskType) && item.status === 'SUCCESS'"
                :mode="item.generationMode"
              />
              <span
                >任务 #{{ item.id }}<template v-if="isAdmin"> · 优先级 {{ item.priority }}</template></span
              >
            </div>

            <div class="task-meta-stack" data-label="关联内容">
              <strong>{{ formatBizLabel(item) }}</strong>
              <span>{{ item.bizUnavailableReason || formatBizHint(item) }}</span>
            </div>

            <div class="task-status-cell" data-label="状态">
              <div class="task-status-pill" :class="`task-status-pill--${statusVisualClass(item.status)}`">
                <span class="task-status-pill__text">{{ formatStatus(item.status) }}</span>
                <span v-if="isAnimatedStatus(item.status)" class="task-status-pill__dots"> <i></i><i></i><i></i> </span>
              </div>
              <span class="task-status-cell__meta">
                {{ buildTaskStatusHint(item) }}
              </span>
            </div>

            <span data-label="模型">{{ formatAiTaskModel(item) }}</span>
            <span data-label="创建时间">{{ formatDateTime(item.createdAt) }}</span>

            <div class="workspace-action-row workspace-action-row--task" data-label="操作">
              <el-button link type="primary" @click="openTaskDetail(item.id)">查看详情</el-button>
              <el-button
                v-if="resolveAiTaskRoute(item)"
                link
                :loading="openingId === item.id"
                :disabled="taskActionBusy"
                @click="openResult(item)"
              >打开对应页面</el-button>
              <el-button
                v-if="canRecoverAiTask(item, 'PENDING')"
                link
                type="warning"
                :loading="dispatchingTaskId === item.id"
                :disabled="taskActionBusy"
                @click="dispatchTask(item.id)"
              >
                重新派发
              </el-button>
              <el-button
                v-if="canCancelAiTask(item)"
                link
                type="warning"
                :loading="cancellingTaskId === item.id"
                :disabled="taskActionBusy"
                @click="cancelTask(item.id, item.taskType)"
              >
                取消任务
              </el-button>
              <el-button
                v-if="canRecoverAiTask(item, 'FAILED')"
                link
                type="danger"
                :loading="retryingTaskId === item.id"
                :disabled="taskActionBusy"
                @click="retryTask(item.id)"
              >
                重试
              </el-button>
              <el-button
                v-if="canDeleteAiTask(item)"
                link
                type="danger"
                :loading="deletingTaskId === item.id"
                :disabled="taskActionBusy"
                @click="removeTask(item.id, false, item.status, item.taskType)"
              >
                删除记录
              </el-button>
            </div>
          </div>
        </div>

        <div v-if="!loadError && total" class="workspace-pagination">
          <div class="workspace-pagination__meta">
            共 {{ total }} 个任务<span v-if="failedCount"> · 本页失败 {{ failedCount }} 个</span>
          </div>
          <el-pagination
            v-model:current-page="page.current"
            v-model:page-size="page.size"
            :page-sizes="[10, 20, 50]"
            :pager-count="5"
            layout="sizes, prev, pager, next"
            :total="total"
            @current-change="loadTasks()"
            @size-change="loadTasks()"
          />
        </div>
      </div>
    </div>

    <el-drawer v-model="drawerVisible" title="任务详情" size="min(760px, 100vw)">
      <div v-if="detailLoading" class="state-block" role="status">正在加载任务详情…</div>
      <EmptyState v-else-if="detailError" variant="error" title="任务详情没有加载出来" :description="detailError">
        <el-button v-if="detailTaskId" type="primary" @click="openTaskDetail(detailTaskId)">重新加载</el-button>
      </EmptyState>
      <template v-else-if="taskDetail">
        <div class="detail-meta-grid">
          <div class="detail-meta-item">
            <span>任务类型</span>
            <strong>{{ formatTaskType(taskDetail.taskType) }}</strong>
          </div>
          <div class="detail-meta-item">
            <span>任务状态</span>
            <strong>{{ formatStatus(taskDetail.status) }}</strong>
          </div>
          <div
            v-if="['SUMMARY', 'QUESTION_GENERATE'].includes(taskDetail.taskType) && taskDetail.status === 'SUCCESS'"
            class="detail-meta-item"
          >
            <span>内容来源</span>
            <GenerationModeBadge :mode="taskDetail.generationMode" />
          </div>
          <div class="detail-meta-item">
            <span>关联内容</span>
            <strong>{{ formatBizLabel(taskDetail) }}</strong>
            <span v-if="taskDetail.bizUnavailableReason">{{ taskDetail.bizUnavailableReason }}</span>
          </div>
          <div class="detail-meta-item">
            <span>执行模型</span>
            <strong>{{ formatAiTaskModel(taskDetail) }}</strong>
          </div>
          <div class="detail-meta-item">
            <span>开始时间</span>
            <strong>{{ formatDateTime(taskDetail.startedAt) }}</strong>
          </div>
          <div class="detail-meta-item">
            <span>结束时间</span>
            <strong>{{ formatDateTime(taskDetail.finishedAt) }}</strong>
          </div>
          <div class="detail-meta-item">
            <span>创建时间</span>
            <strong>{{ formatDateTime(taskDetail.createdAt) }}</strong>
          </div>
          <div class="detail-meta-item">
            <span>更新时间</span>
            <strong>{{ formatDateTime(taskDetail.updatedAt) }}</strong>
          </div>
        </div>

        <el-alert
          :title="buildTaskStatusHint(taskDetail)"
          :type="taskDetail.status === 'FAILED' ? 'error' : 'info'"
          :closable="false"
          show-icon
          style="margin-bottom: 16px"
        />
        <div class="task-detail-actions">
          <el-button
            v-if="resolveAiTaskRoute(taskDetail)"
            :loading="openingId === taskDetail.id"
            :disabled="taskActionBusy"
            @click="openResult(taskDetail)"
          >打开对应页面</el-button>
          <el-button
            v-if="canRecoverAiTask(taskDetail, 'PENDING')"
            type="warning"
            plain
            :loading="dispatchingTaskId === taskDetail.id"
            :disabled="taskActionBusy"
            @click="dispatchTask(taskDetail.id)"
          >
            重新派发
          </el-button>
          <el-button
            v-if="canCancelAiTask(taskDetail)"
            type="warning"
            plain
            :loading="cancellingTaskId === taskDetail.id"
            :disabled="taskActionBusy"
            @click="cancelTask(taskDetail.id, taskDetail.taskType)"
          >
            取消任务
          </el-button>
          <el-button
            v-if="canRecoverAiTask(taskDetail, 'FAILED')"
            type="danger"
            plain
            :loading="retryingTaskId === taskDetail.id"
            :disabled="taskActionBusy"
            @click="retryTask(taskDetail.id)"
          >
            重试任务
          </el-button>
          <el-button
            v-if="canDeleteAiTask(taskDetail)"
            type="danger"
            plain
            :loading="deletingTaskId === taskDetail.id"
            :disabled="taskActionBusy"
            @click="removeTask(taskDetail.id, true, taskDetail.status, taskDetail.taskType)"
          >
            删除记录
          </el-button>
        </div>

        <div class="task-json-grid">
          <div v-if="isAdmin" class="task-json-card">
            <div class="task-json-card__title">请求载荷</div>
            <pre class="task-json-block">{{ formatJsonContent(taskDetail.payloadJson) }}</pre>
          </div>
          <div v-if="isAdmin" class="task-json-card">
            <div class="task-json-card__title">任务结果</div>
            <pre class="task-json-block">{{ formatJsonContent(taskDetail.resultJson) }}</pre>
          </div>
          <div v-if="taskDetail.errorMessage" class="task-json-card task-json-card--error">
            <div class="task-json-card__title">错误信息</div>
            <pre class="task-json-block">{{ taskDetail.errorMessage }}</pre>
          </div>
        </div>
      </template>
    </el-drawer>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import GenerationModeBadge from '@/components/GenerationModeBadge.vue'
import AppIcon from '@/components/AppIcon.vue'
import PageBackButton from '@/components/layout/PageBackButton.vue'
import EmptyState from '@/components/EmptyState.vue'
import { useRoute, useRouter } from 'vue-router'
import {
  cancelAiTaskApi,
  deleteAiTaskApi,
  dispatchAiTaskApi,
  getAiTaskDetailApi,
  getAiTaskPageApi,
  retryAiTaskApi,
  type AiTaskDetail,
  type AiTaskPageItem,
  type AiTaskPagePayload
} from '@/api/modules/ai'
import { useAutoListQuery } from '@/composables/useAutoListQuery'
import { usePolling } from '@/composables/usePolling'
import { useAiTaskNavigation } from '@/composables/useAiTaskNavigation'
import { useUserStore } from '@/stores/user'
import { canCancelAiTask, canDeleteAiTask, canRecoverAiTask, formatAiTaskModel, resolveAiTaskRoute } from '@/utils/aiTask'
import { getErrorMessage } from '@/utils/errorMessage'
import { useLatestRequest } from '@/composables/useLatestRequest'
import { formatDateTime } from '@/utils/format'
import { formatTaskStatus, formatTaskType } from '@/utils/labels'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const isAdmin = computed(() => userStore.isAdmin)
const loading = ref(false)
const loadError = ref('')
const detailError = ref('')
const detailLoading = ref(false)
const drawerVisible = ref(false)
const retryingTaskId = ref<number | null>(null)
const dispatchingTaskId = ref<number | null>(null)
const cancellingTaskId = ref<number | null>(null)
const deletingTaskId = ref<number | null>(null)
const taskActionBusy = computed(
  () =>
    retryingTaskId.value !== null ||
    dispatchingTaskId.value !== null ||
    cancellingTaskId.value !== null ||
    deletingTaskId.value !== null
)
const tasks = ref<AiTaskPageItem[]>([])
const total = ref(0)
const taskDetail = ref<AiTaskDetail | null>(null)
const detailTaskId = ref<number | null>(null)

const filters = reactive({
  taskType: '',
  status: ''
})
const hasFilters = computed(() => Boolean(filters.taskType || filters.status))

const page = reactive({
  current: 1,
  size: 10
})

const autoQuery = useAutoListQuery([() => filters.taskType, () => filters.status], () => {
  page.current = 1
  return loadTasks()
})

const activeCount = computed(
  () => tasks.value.filter((item) => ['PENDING', 'RUNNING'].includes(String(item.status).toUpperCase())).length
)
const failedCount = computed(() => tasks.value.filter((item) => String(item.status).toUpperCase() === 'FAILED').length)
const hasActiveTasks = computed(() =>
  tasks.value.some((item) => ['PENDING', 'RUNNING'].includes(String(item.status).toUpperCase()))
)

const formatStatus = (value?: string) => formatTaskStatus(value)

const statusVisualClass = (value?: string) => {
  switch ((value || '').toUpperCase()) {
    case 'SUCCESS':
      return 'success'
    case 'FAILED':
      return 'failed'
    case 'RUNNING':
      return 'running'
    case 'PENDING':
      return 'pending'
    default:
      return 'default'
  }
}

const isAnimatedStatus = (value?: string) => ['PENDING', 'RUNNING'].includes(String(value || '').toUpperCase())

const buildTaskStatusHint = (task: AiTaskPageItem) => {
  const status = String(task.status || '').toUpperCase()
  if (task.bizUnavailableReason) return '关联内容不可用，仅保留任务记录'
  if (status === 'PENDING') {
    return task.taskType === 'PDF_OCR'
      ? '已排入本地 OCR 队列，暂不支持取消'
      : '正在排队。等待较久仍未开始时，可以重新派发'
  }
  if (status === 'RUNNING') {
    const pct = typeof task.progressRate === 'number' && task.progressRate > 0 ? `（已完成 ${task.progressRate}%）` : ''
    if (!canCancelAiTask(task)) return `正在处理${pct}，执行中无法取消，结束后可删除记录`
    return `正在处理${pct}，完成后会自动更新`
  }
  if (status === 'SUCCESS') {
    return task.finishedAt ? `已完成 · ${formatDateTime(task.finishedAt)}` : '已完成'
  }
  if (status === 'FAILED') {
    return task.taskType === 'PDF_OCR'
      ? 'OCR 未完成，可点击「打开对应页面」查看原因并重新触发'
      : '处理失败，请查看详情中的原因后重试'
  }
  if (status === 'CANCELLED') return '任务已取消，可前往对应页面重新发起生成'
  return '状态未知'
}

const formatBizLabel = (task: Pick<AiTaskPageItem, 'bizType' | 'bizId' | 'bizTitle'>) => {
  const title = task.bizTitle?.trim()
  const idText = task.bizId ? ` #${task.bizId}` : ''
  if (title) {
    return `${title}${idText}`
  }

  const type = String(task.bizType || '').toUpperCase()
  if (type === 'MATERIAL') {
    return `资料 #${task.bizId || '--'}`
  }
  if (type === 'RESOURCE') {
    return `公共教材 #${task.bizId || '--'}`
  }
  if (type === 'PRACTICE_SESSION') {
    return `练习 #${task.bizId || '--'}`
  }
  if (type === 'QUESTION_SET') {
    return `题集 #${task.bizId || '--'}`
  }
  return task.bizId ? `${task.bizType || '业务'} #${task.bizId}` : task.bizType || '--'
}

const formatBizHint = (task: Pick<AiTaskPageItem, 'taskType' | 'bizType'>) => {
  const taskType = String(task.taskType || '').toUpperCase()
  const bizType = String(task.bizType || '').toUpperCase()
  if (taskType === 'SUMMARY' && bizType === 'MATERIAL') {
    return '完成后可在学习总结中阅读'
  }
  if (taskType === 'QUESTION_GENERATE' && bizType === 'MATERIAL') {
    return '完成后可在题集页开始练习'
  }
  if (taskType === 'PRACTICE_REVIEW' && bizType === 'PRACTICE_SESSION') {
    return '简答题评分完成后可在练习记录查看'
  }
  if (taskType === 'EMBEDDING') {
    return '将资料转换为可用于语义检索的向量'
  }
  if (taskType === 'PDF_OCR') {
    return bizType === 'RESOURCE'
      ? '后台生成双层可搜索 PDF，完成后解锁全文检索与 AI'
      : '后台生成双层可搜索 PDF 并自动触发总结与向量化'
  }
  return '可在任务详情中查看处理结果'
}

const formatJsonContent = (value?: string) => {
  if (!value) {
    return '暂无内容'
  }
  try {
    return JSON.stringify(JSON.parse(value), null, 2)
  } catch {
    return value
  }
}

const taskListRequest = useLatestRequest()
const taskDetailRequest = useLatestRequest()

const syncCheckedTask = (detail: AiTaskDetail) => {
  const row = tasks.value.find(item => item.id === detail.id)
  if (row) {
    row.bizUnavailableReason = detail.bizUnavailableReason
    row.modelName = detail.modelName
    row.modelNote = detail.modelNote
  }
}

const { openingId, cancelOpening, openResult } = useAiTaskNavigation({
  onChecked(detail) {
    syncCheckedTask(detail)
    if (drawerVisible.value && detailTaskId.value === detail.id) taskDetail.value = detail
  },
  onError(id, message) {
    if (drawerVisible.value && detailTaskId.value === id) {
      taskDetail.value = null
      detailError.value = message
    }
    void loadTasks(true)
  }
})

const loadTasks = async (silent = false) => {
  if (silent && loading.value) return
  const requestId = taskListRequest.begin()
  if (!silent) {
    cancelOpening()
    loading.value = true
    loadError.value = ''
  }
  try {
    const res = await getAiTaskPageApi({
      current: page.current,
      size: page.size,
      taskType: filters.taskType || undefined,
      status: filters.status || undefined
    })
    if (!taskListRequest.isLatest(requestId)) return
    const data = res.data.data as AiTaskPagePayload
    tasks.value = data.records || []
    total.value = data.total || 0
    loadError.value = ''
  } catch (error) {
    if (!taskListRequest.isLatest(requestId) || silent) return
    loadError.value = getErrorMessage(error, '暂时无法读取任务列表，请稍后重试。')
  } finally {
    if (taskListRequest.isLatest(requestId)) {
      loading.value = false
    }
  }
}

const resetFilters = () => {
  autoQuery.runAfterMutation(() => {
    filters.taskType = ''
    filters.status = ''
    page.current = 1
  })
}

const openTaskDetail = async (taskId: number, silent = false) => {
  if (!silent) cancelOpening()
  const requestId = taskDetailRequest.begin()
  detailTaskId.value = taskId
  drawerVisible.value = true
  if (!silent) {
    detailLoading.value = true
    taskDetail.value = null
    detailError.value = ''
  }
  try {
    const res = await getAiTaskDetailApi(taskId)
    if (!taskDetailRequest.isLatest(requestId)) return
    taskDetail.value = res.data.data as AiTaskDetail
    if (taskDetail.value) syncCheckedTask(taskDetail.value)
    detailError.value = taskDetail.value ? '' : '这条任务记录不存在或已被删除。'
  } catch (error) {
    if (!taskDetailRequest.isLatest(requestId) || silent) return
    taskDetail.value = null
    detailError.value = getErrorMessage(error, '暂时无法读取任务详情，请稍后重试。')
  } finally {
    if (taskDetailRequest.isLatest(requestId)) {
      detailLoading.value = false
    }
  }
}

const recoverTask = async (taskId: number, action: 'dispatch' | 'retry') => {
  if (taskActionBusy.value) return
  cancelOpening()
  const pendingId = action === 'dispatch' ? dispatchingTaskId : retryingTaskId
  pendingId.value = taskId
  if (detailTaskId.value === taskId) taskDetailRequest.invalidate()
  try {
    const res = await (action === 'dispatch' ? dispatchAiTaskApi(taskId) : retryAiTaskApi(taskId))
    if (drawerVisible.value && detailTaskId.value === taskId) {
      taskDetailRequest.invalidate()
      taskDetail.value = res.data.data as AiTaskDetail
      detailLoading.value = false
    }
    ElMessage.success(action === 'dispatch' ? '已请求重新派发原任务' : '已重试原任务')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, action === 'dispatch' ? '任务重新派发失败' : '任务重试失败'))
  } finally {
    // 成功和状态冲突都重读服务器，避免继续显示旧操作；晚回包不打开已关闭或其他任务的详情。
    await Promise.all([
      loadTasks(true),
      drawerVisible.value && detailTaskId.value === taskId ? openTaskDetail(taskId, true) : Promise.resolve()
    ])
    pendingId.value = null
  }
}
const retryTask = (taskId: number) => recoverTask(taskId, 'retry')
const dispatchTask = (taskId: number) => recoverTask(taskId, 'dispatch')

const cancelTask = async (taskId: number, taskType?: string) => {
  if (taskActionBusy.value) return
  cancelOpening()
  const generationLabel = taskType === 'QUESTION_GENERATE' ? '题集' : taskType === 'SUMMARY' ? '总结' : ''
  const message = generationLabel
    ? `取消后不再保存本次生成的${generationLabel}，已发出的模型请求可能仍会计费。确定取消吗？`
    : '取消后将停止排队，任务记录会保留。确定取消吗？'
  try {
    await ElMessageBox.confirm(message, '取消任务确认', {
      type: 'warning',
      confirmButtonText: '确认取消',
      cancelButtonText: '返回'
    })
  } catch {
    return
  }

  if (taskActionBusy.value) return
  cancellingTaskId.value = taskId
  if (detailTaskId.value === taskId) taskDetailRequest.invalidate()
  try {
    const res = await cancelAiTaskApi(taskId)
    if (drawerVisible.value && detailTaskId.value === taskId) {
      taskDetailRequest.invalidate()
      taskDetail.value = res.data.data as AiTaskDetail
      detailLoading.value = false
    }
    ElMessage.success('任务已取消')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '取消任务失败'))
  } finally {
    await Promise.all([
      loadTasks(true),
      drawerVisible.value && detailTaskId.value === taskId ? openTaskDetail(taskId, true) : Promise.resolve()
    ])
    cancellingTaskId.value = null
  }
}

const removeTask = async (taskId: number, closeDetail = false, status?: string, taskType?: string) => {
  if (taskActionBusy.value) return
  cancelOpening()
  const normalizedStatus = String(status || '').toUpperCase()
  const generationLabel = taskType === 'QUESTION_GENERATE' ? '题集' : taskType === 'SUMMARY' ? '总结' : ''
  const cancelsGeneration = generationLabel && ['PENDING', 'RUNNING'].includes(normalizedStatus)
  const confirmMessage = cancelsGeneration
    ? `删除这条任务记录后，仍在生成中的${generationLabel}将标记为“已取消”，后续返回的内容不再保存。确定继续吗？`
    : normalizedStatus === 'PENDING'
      ? '删除记录也会停止排队。确定删除吗？'
      : '删除这条任务记录？已生成的总结、题集和评分结果会保留。'
  try {
    await ElMessageBox.confirm(confirmMessage, '删除确认', {
      type: 'warning',
      confirmButtonText: '确认删除',
      cancelButtonText: '取消'
    })
  } catch {
    return
  }

  if (taskActionBusy.value) return
  deletingTaskId.value = taskId
  try {
    await deleteAiTaskApi(taskId)
    ElMessage.success('任务记录已删除')
    if (closeDetail || taskDetail.value?.id === taskId) {
      drawerVisible.value = false
      taskDetail.value = null
    }
    if (tasks.value.length === 1 && page.current > 1) {
      page.current -= 1
    }
    await loadTasks()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '删除任务记录失败'))
  } finally {
    deletingTaskId.value = null
  }
}

usePolling(
  hasActiveTasks,
  async () => {
    if (taskActionBusy.value || openingId.value !== null) return
    const jobs: Promise<unknown>[] = [loadTasks(true)]
    if (
      drawerVisible.value &&
      taskDetail.value &&
      ['PENDING', 'RUNNING'].includes(String(taskDetail.value.status).toUpperCase())
    ) {
      jobs.push(openTaskDetail(taskDetail.value.id, true))
    }
    await Promise.all(jobs)
  },
  3000
)

watch(
  () => route.query.taskId,
  (value) => {
    const taskId = Number(value)
    if (Number.isSafeInteger(taskId) && taskId > 0) void openTaskDetail(taskId)
  },
  { immediate: true }
)
watch(drawerVisible, (visible) => {
  if (!visible) {
    cancelOpening()
    taskDetailRequest.invalidate()
    detailTaskId.value = null
    detailLoading.value = false
  }
  if (visible || route.path !== '/ai-tasks' || !route.query.taskId) return
  const query = { ...route.query }
  delete query.taskId
  void router.replace({ path: route.path, query })
})

onMounted(() => loadTasks())
</script>

<style scoped>
.task-view__body {
  min-width: 0;
}
.workspace-table__head {
  padding: 12px 20px;
  background: var(--panel-hover);
}
.workspace-table__row {
  padding: 18px 20px;
}
.workspace-table__row > * {
  min-width: 0;
  overflow-wrap: anywhere;
}
.workspace-table__row > span {
  color: var(--muted);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}
.workspace-action-row {
  gap: 8px 12px;
}
.workspace-action-row .el-button {
  margin: 0;
}
@media (max-width: 760px) {
  .task-view .workspace-toolbar {
    flex-wrap: nowrap;
    align-items: flex-start;
    gap: 8px;
    padding: 0 0 18px;
    border: 0;
  }
  .task-view .workspace-toolbar > .el-button {
    flex: 0 0 auto;
    min-height: 48px;
    padding-inline: 8px;
    font-size: 13px;
  }
  .task-view .workspace-progress {
    padding: 12px 14px;
    border: 0;
    border-radius: 12px;
    background: var(--brand-light);
    font-size: 12px;
  }
  .workspace-table__row {
    padding: 24px 0;
    gap: 14px;
  }
  .workspace-table__title strong {
    font-size: 19px;
    line-height: 1.5;
  }
  .task-meta-stack strong {
    overflow: visible;
    white-space: normal;
    line-height: 1.7;
  }
  .workspace-table__row > span[data-label]::before {
    display: inline;
    margin: 0 10px 0 0;
    font-size: 12px;
  }
  .task-status-cell {
    gap: 6px;
  }
  .task-status-pill {
    padding: 4px 10px;
  }
  .workspace-action-row {
    gap: 4px 20px;
    padding-top: 0;
  }
  .workspace-action-row[data-label]::before {
    display: none;
  }
  .workspace-action-row .el-button {
    min-height: 44px;
    font-size: 14px;
  }
}
</style>
