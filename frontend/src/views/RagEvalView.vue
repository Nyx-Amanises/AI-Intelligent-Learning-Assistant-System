<template>
  <section class="learning-page rag-eval-view" aria-labelledby="rag-eval-title">
    <header class="page-header">
      <div class="page-title-row">
        <PageBackButton />
        <div>
          <h1 id="rag-eval-title" class="page-title">检索评测</h1>
          <p class="page-desc">用标注好的问题比较文本、向量和重排方案，查看命中情况及每次运行的差异。</p>
        </div>
      </div>
      <div class="toolbar toolbar--flush">
        <el-button type="primary" @click="openDatasetDialog"><AppIcon name="plus" :size="16" />新建评测集</el-button>
        <el-button @click="cmrcDialogVisible = true">导入 CMRC2018</el-button>
      </div>
    </header>

    <div class="workspace-panel">
      <div class="workspace-toolbar">
        <div class="filter-bar" role="search" aria-label="筛选评测集">
          <el-input
            v-model="filters.keyword"
            clearable
            placeholder="搜索评测集名称或说明"
            aria-label="搜索评测集名称或说明"
            class="workspace-filter-bar__search"
            ><template #prefix><AppIcon name="search" :size="16" /></template
          ></el-input>
          <el-select
            v-model="filters.materialId"
            clearable
            filterable
            placeholder="全部资料"
            aria-label="按关联资料筛选"
            :loading="materialsLoading"
          >
            <el-option
              v-for="item in materials"
              :key="item.id"
              :label="`${item.title} · #${item.id}`"
              :value="item.id"
            />
          </el-select>
          <el-button v-if="hasFilters" text @click="resetFilters">清除筛选</el-button>
        </div>

        <el-button text :loading="datasetLoading" @click="loadDatasets"
          ><AppIcon v-if="!datasetLoading" name="refresh" :size="16" />刷新</el-button
        >
      </div>

      <div class="workspace-body rag-eval-layout">
        <div class="page-card workspace-card">
          <div class="workspace-card__header workspace-card__header--spaced">
            <div>
              <h2 class="rag-section-title">
                评测集 <span v-if="!datasetError">{{ datasetTotal }}</span>
              </h2>
              <p>选择一个评测集，管理样本或查看运行记录。</p>
            </div>
          </div>

          <div v-if="datasetLoading" class="record-list" role="status" aria-label="正在加载评测集">
            <div v-for="i in 3" :key="i" class="list-row record-row record-row--loading" aria-hidden="true">
              <div class="record-row__main">
                <span class="skeleton record-row__sk-title" /><span class="skeleton record-row__sk-meta" />
              </div>
              <span class="skeleton record-row__sk-actions" />
            </div>
          </div>
          <EmptyState v-else-if="datasetError" variant="error" title="评测集没有加载出来" :description="datasetError">
            <el-button type="primary" @click="loadDatasets">重新加载</el-button>
          </EmptyState>
          <EmptyState
            v-else-if="!datasets.length"
            icon="search"
            :title="hasFilters ? '没有找到匹配的评测集' : '还没有评测集'"
            :description="
              hasFilters
                ? '换个关键词，或者清除筛选条件再看看。'
                : '选择一份资料，新建评测集后添加问题和对应的原文片段。'
            "
          >
            <el-button v-if="hasFilters" @click="resetFilters">清除筛选</el-button>
            <el-button v-else type="primary" @click="openDatasetDialog">新建评测集</el-button>
          </EmptyState>
          <div v-else class="workspace-table">
            <div class="workspace-table__head workspace-table__head--rag-eval">
              <span>评测集</span>
              <span>资料</span>
              <span>样本</span>
              <span>最近运行</span>
              <span>操作</span>
            </div>

            <div
              v-for="item in datasets"
              :key="item.id"
              class="workspace-table__row workspace-table__row--rag-eval"
              :class="{ 'workspace-table__row--active': selectedDataset?.id === item.id }"
            >
              <div class="workspace-table__title">
                <strong>{{ item.name }}</strong>
                <span>#{{ item.id }} · {{ item.description || '暂无说明' }}</span>
              </div>
              <div class="task-meta-stack" data-label="资料">
                <strong>{{ item.materialTitle || `资料 #${item.materialId}` }}</strong>
                <span>资料 ID #{{ item.materialId }}</span>
              </div>
              <span data-label="样本">{{ item.sampleCount || 0 }} 条</span>
              <div class="task-meta-stack" data-label="最近运行">
                <strong>{{ item.lastRunId ? `#${item.lastRunId}` : '未运行' }}</strong>
                <span>{{ formatDateTime(item.lastRunAt) }}</span>
              </div>
              <div class="workspace-action-row workspace-action-row--fit" data-label="操作">
                <el-button link type="primary" @click="selectDataset(item)">管理样本</el-button>
                <el-button link :disabled="!item.sampleCount || runningEval" @click="runDataset(item)"
                  >运行评测</el-button
                >
                <el-button link @click="selectDataset(item)">运行历史</el-button>
                <el-button link type="danger" @click="removeDataset(item)">删除</el-button>
              </div>
            </div>
          </div>

          <div v-if="!datasetError && datasetTotal" class="workspace-pagination">
            <div class="workspace-pagination__meta">
              第 {{ datasetPage.current }} / {{ Math.max(1, Math.ceil(datasetTotal / datasetPage.size)) }} 页
            </div>
            <el-pagination
              v-model:current-page="datasetPage.current"
              v-model:page-size="datasetPage.size"
              :page-sizes="[10, 20, 50]"
              :pager-count="5"
              layout="sizes, prev, pager, next"
              :total="datasetTotal"
              @current-change="loadDatasets"
              @size-change="loadDatasets"
            />
          </div>
        </div>

        <RagSamplePanel
          :dataset="selectedDataset"
          :samples="samples"
          :loading="sampleLoading"
          :error="sampleError"
          @open-segments="openSegmentDrawer"
          @open-batch="batchDialogVisible = true"
          @add-sample="openSampleDialog()"
          @edit-sample="openSampleDialog"
          @remove-sample="removeSample"
          @reload="loadSamples"
        />
      </div>
    </div>

    <RagRunHistoryPanel
      v-if="selectedDataset"
      :dataset="selectedDataset"
      :runs="runHistory"
      :total="runHistoryTotal"
      :loading="runHistoryLoading"
      :error="runHistoryError"
      :current-page="runHistoryPage.current"
      :page-size="runHistoryPage.size"
      :selected-run-ids="selectedRunIds"
      :active-run-id="lastRun?.id ?? null"
      :run-loading="runLoading"
      :pending-run-id="pendingRunId"
      :running-eval="runningEval"
      :comparison="comparison"
      :comparison-loading="comparisonLoading"
      :comparison-error="comparisonError"
      @refresh="loadRunHistory"
      @run-new="runDataset(selectedDataset)"
      @toggle-select="toggleRunSelection"
      @compare="compareRuns"
      @clear-selection="clearComparisonSelection"
      @view-run="loadRun"
      @update:current-page="runHistoryPage.current = $event"
      @update:page-size="runHistoryPage.size = $event"
      @page-change="loadRunHistory"
      @size-change="resetRunHistoryPage"
    />

    <RagRunResultPanel
      :run="lastRun"
      :loading="runLoading"
      :error="runError"
      :pending-run-id="pendingRunId"
      @retry="loadRun"
      @generation-evaluated="handleGenerationEvaluated"
    />

    <RagDatasetDialog
      v-model="datasetDialogVisible"
      :materials="materials"
      :materials-loading="materialsLoading"
      @created="handleDatasetCreated"
    />

    <RagCmrcImportDialog v-model="cmrcDialogVisible" @imported="handleCmrcImported" />

    <RagSampleDialog
      v-model="sampleDialogVisible"
      :dataset-id="selectedDataset?.id ?? null"
      :sample="editingSample"
      @saved="handleSamplesMutated"
      @open-segments="openSegmentDrawer"
    />

    <RagBatchImportDialog
      v-model="batchDialogVisible"
      :dataset-id="selectedDataset?.id ?? null"
      @imported="handleSamplesMutated"
    />

    <RagRunDialog
      v-model="runDialogVisible"
      :dataset="pendingRunDataset"
      @running-change="runningEval = $event"
      @completed="handleRunCompleted"
    />

    <RagSegmentDrawer v-model="segmentDrawerVisible" :loading="segmentLoading" :material-detail="materialDetail" />
  </section>
</template>

<script setup lang="ts">
import { computed, onUnmounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getMaterialDetailApi, getMaterialPageApi, type MaterialPageItem } from '@/api/modules/material'
import {
  compareRagEvalRunsApi,
  deleteRagEvalDatasetApi,
  deleteRagEvalSampleApi,
  getRagEvalDatasetPageApi,
  getRagEvalRunApi,
  getRagEvalRunsApi,
  getRagEvalSamplesApi,
  type CmrcImportResult,
  type RagEvalComparison,
  type RagEvalDataset,
  type RagEvalDatasetPagePayload,
  type RagEvalRun,
  type RagEvalRunPagePayload,
  type RagEvalSample,
  type RagGenerationEval
} from '@/api/modules/ragEval'
import { useAutoListQuery } from '@/composables/useAutoListQuery'
import { useLatestRequest } from '@/composables/useLatestRequest'
import { getErrorMessage } from '@/utils/errorMessage'
import { formatDateTime } from '@/utils/format'
import { formatRunStatus } from '@/components/rag/ragEvalHelpers'
import AppIcon from '@/components/AppIcon.vue'
import PageBackButton from '@/components/layout/PageBackButton.vue'
import EmptyState from '@/components/EmptyState.vue'
import RagSamplePanel from '@/components/rag/RagSamplePanel.vue'
import RagRunHistoryPanel from '@/components/rag/RagRunHistoryPanel.vue'
import RagRunResultPanel from '@/components/rag/RagRunResultPanel.vue'
import RagDatasetDialog from '@/components/rag/RagDatasetDialog.vue'
import RagCmrcImportDialog from '@/components/rag/RagCmrcImportDialog.vue'
import RagSampleDialog from '@/components/rag/RagSampleDialog.vue'
import RagBatchImportDialog from '@/components/rag/RagBatchImportDialog.vue'
import RagRunDialog from '@/components/rag/RagRunDialog.vue'
import RagSegmentDrawer from '@/components/rag/RagSegmentDrawer.vue'
import type { MaterialDetail } from '@/components/rag/ragEvalHelpers'

const datasets = ref<RagEvalDataset[]>([])
const materials = ref<MaterialPageItem[]>([])
const samples = ref<RagEvalSample[]>([])
const selectedDataset = ref<RagEvalDataset | null>(null)
const lastRun = ref<RagEvalRun | null>(null)
const materialDetail = ref<MaterialDetail | null>(null)
const runHistory = ref<RagEvalRun[]>([])
const runHistoryTotal = ref(0)
const runHistoryLoading = ref(false)
const runHistoryError = ref('')
const runHistoryPage = reactive({ current: 1, size: 10 })
const selectedRunIds = ref<number[]>([])
const comparison = ref<RagEvalComparison | null>(null)
const comparisonLoading = ref(false)
const comparisonError = ref('')
const runLoading = ref(false)
const runError = ref('')
const pendingRunId = ref<number | null>(null)
let viewDisposed = false
let runPollTimer: ReturnType<typeof setTimeout> | null = null
let pollingRunId: number | null = null
const RUN_POLL_INTERVAL_MS = 1500

const datasetLoading = ref(false)
const datasetError = ref('')
const sampleError = ref('')
const materialsLoading = ref(false)
const sampleLoading = ref(false)
const segmentLoading = ref(false)
const runningEval = ref(false)
const datasetDialogVisible = ref(false)
const sampleDialogVisible = ref(false)
const batchDialogVisible = ref(false)
const runDialogVisible = ref(false)
const segmentDrawerVisible = ref(false)
const cmrcDialogVisible = ref(false)
const editingSample = ref<RagEvalSample | null>(null)
const pendingRunDataset = ref<RagEvalDataset | null>(null)
const datasetTotal = ref(0)

const filters = reactive({
  keyword: '',
  materialId: undefined as number | undefined
})
const hasFilters = computed(() => Boolean(filters.keyword || filters.materialId))
const datasetPage = reactive({ current: 1, size: 10 })

const autoQuery = useAutoListQuery([() => filters.keyword, () => filters.materialId], () => {
  datasetPage.current = 1
  return loadDatasets()
})

const datasetRequest = useLatestRequest()
const sampleRequest = useLatestRequest()
const runHistoryRequest = useLatestRequest()
const runRequest = useLatestRequest()
const comparisonRequest = useLatestRequest()
const segmentRequest = useLatestRequest()

const loadMaterials = async () => {
  materialsLoading.value = true
  try {
    const res = await getMaterialPageApi({ current: 1, size: 50, parseStatus: 'SUCCESS' })
    materials.value = res.data.data.records || []
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '加载资料列表失败'))
  } finally {
    materialsLoading.value = false
  }
}

const clearComparisonSelection = () => {
  selectedRunIds.value = []
  comparison.value = null
  comparisonError.value = ''
  comparisonLoading.value = false
  comparisonRequest.invalidate()
}

const stopRunPolling = () => {
  if (runPollTimer !== null) {
    clearTimeout(runPollTimer)
    runPollTimer = null
  }
  pollingRunId = null
}

const syncRunHistoryEntry = (updated: RagEvalRun) => {
  const index = runHistory.value.findIndex((item) => item.id === updated.id)
  if (index >= 0) {
    runHistory.value[index] = {
      ...runHistory.value[index],
      status: updated.status,
      evaluatedSamples: updated.evaluatedSamples,
      failedSamples: updated.failedSamples,
      mrr: updated.mrr,
      mockEmbedding: updated.mockEmbedding,
      degradedSamples: updated.degradedSamples,
      finishedAt: updated.finishedAt
    }
  }
}

const scheduleRunPoll = (datasetId: number, runId: number) => {
  stopRunPolling()
  pollingRunId = runId
  runPollTimer = setTimeout(() => {
    void pollRunStatus(datasetId, runId)
  }, RUN_POLL_INTERVAL_MS)
}

const pollRunStatus = async (datasetId: number, runId: number) => {
  if (viewDisposed || pollingRunId !== runId || selectedDataset.value?.id !== datasetId) return
  try {
    const res = await getRagEvalRunApi(runId)
    if (viewDisposed || pollingRunId !== runId || selectedDataset.value?.id !== datasetId) return
    const fresh = res.data.data as RagEvalRun
    if (fresh.datasetId !== datasetId) {
      stopRunPolling()
      return
    }
    lastRun.value = fresh
    syncRunHistoryEntry(fresh)
    if (fresh.status === 'RUNNING') {
      scheduleRunPoll(datasetId, runId)
      return
    }
    stopRunPolling()
    if (fresh.status === 'FAILED') {
      ElMessage.warning(`评测运行已结束：${formatRunStatus(fresh.status)}`)
    } else {
      ElMessage.success(`评测运行已完成：${formatRunStatus(fresh.status)}`)
    }
    await Promise.all([loadDatasets(), loadRunHistory()])
  } catch {
    if (!viewDisposed && pollingRunId === runId && selectedDataset.value?.id === datasetId) {
      scheduleRunPoll(datasetId, runId)
    }
  }
}

const resetSelectedDataset = (dataset: RagEvalDataset | null) => {
  stopRunPolling()
  selectedDataset.value = dataset
  samples.value = []
  sampleError.value = ''
  lastRun.value = null
  materialDetail.value = null
  segmentDrawerVisible.value = false
  runHistory.value = []
  runHistoryTotal.value = 0
  runHistoryPage.current = 1
  runHistoryError.value = ''
  runError.value = ''
  pendingRunId.value = null
  runLoading.value = false
  sampleLoading.value = false
  runHistoryLoading.value = false
  sampleRequest.invalidate()
  runHistoryRequest.invalidate()
  runRequest.invalidate()
  segmentRequest.invalidate()
  clearComparisonSelection()
}

const loadRunHistory = async () => {
  const datasetId = selectedDataset.value?.id
  if (!datasetId) return
  const requestId = runHistoryRequest.begin()
  runHistoryLoading.value = true
  runHistoryError.value = ''
  try {
    const res = await getRagEvalRunsApi(datasetId, { ...runHistoryPage })
    if (viewDisposed || !runHistoryRequest.isLatest(requestId) || selectedDataset.value?.id !== datasetId) return
    const data = res.data.data as RagEvalRunPagePayload
    runHistory.value = data.records || []
    runHistoryTotal.value = data.total || 0
  } catch (error) {
    if (!viewDisposed && runHistoryRequest.isLatest(requestId))
      runHistoryError.value = getErrorMessage(error, '加载运行历史失败')
  } finally {
    if (runHistoryRequest.isLatest(requestId)) runHistoryLoading.value = false
  }
}

const resetRunHistoryPage = () => {
  runHistoryPage.current = 1
  void loadRunHistory()
}

const toggleRunSelection = (runId: number, checked: boolean) => {
  if (checked && selectedRunIds.value.length < 3 && !selectedRunIds.value.includes(runId))
    selectedRunIds.value = [...selectedRunIds.value, runId]
  if (!checked) selectedRunIds.value = selectedRunIds.value.filter((id) => id !== runId)
  comparisonRequest.invalidate()
  comparison.value = null
  comparisonError.value = ''
  comparisonLoading.value = false
}

const compareRuns = async () => {
  const datasetId = selectedDataset.value?.id
  if (!datasetId || selectedRunIds.value.length < 2 || selectedRunIds.value.length > 3) return
  const requestId = comparisonRequest.begin()
  comparisonLoading.value = true
  comparisonError.value = ''
  comparison.value = null
  try {
    const res = await compareRagEvalRunsApi(datasetId, [...selectedRunIds.value])
    if (viewDisposed || !comparisonRequest.isLatest(requestId) || selectedDataset.value?.id !== datasetId) return
    comparison.value = res.data.data as RagEvalComparison
  } catch (error) {
    if (!viewDisposed && comparisonRequest.isLatest(requestId))
      comparisonError.value = getErrorMessage(error, '读取对比结果失败')
  } finally {
    if (comparisonRequest.isLatest(requestId)) comparisonLoading.value = false
  }
}

const loadDatasets = async () => {
  const requestId = datasetRequest.begin()
  datasetLoading.value = true
  datasetError.value = ''
  try {
    const res = await getRagEvalDatasetPageApi({
      current: datasetPage.current,
      size: datasetPage.size,
      keyword: filters.keyword || undefined,
      materialId: filters.materialId || undefined
    })
    if (!datasetRequest.isLatest(requestId)) return
    const data = res.data.data as RagEvalDatasetPagePayload
    datasets.value = data.records || []
    datasetTotal.value = data.total || 0
    if (selectedDataset.value) {
      const freshSelected = datasets.value.find((item) => item.id === selectedDataset.value?.id)
      if (freshSelected) selectedDataset.value = freshSelected
    }
  } catch (error) {
    if (!datasetRequest.isLatest(requestId)) return
    datasetError.value = getErrorMessage(error, '暂时无法读取评测集，请稍后重试。')
  } finally {
    if (datasetRequest.isLatest(requestId)) datasetLoading.value = false
  }
}

const resetFilters = () => {
  autoQuery.runAfterMutation(() => {
    filters.keyword = ''
    filters.materialId = undefined
    datasetPage.current = 1
  })
}

const openDatasetDialog = () => {
  datasetDialogVisible.value = true
  if (!materials.value.length) void loadMaterials()
}

const handleDatasetCreated = async (dataset: RagEvalDataset) => {
  resetSelectedDataset(dataset)
  await loadDatasets()
  await Promise.all([loadSamples(), loadRunHistory()])
}

const handleCmrcImported = async (result: CmrcImportResult) => {
  datasetPage.current = 1
  await loadMaterials()
  await loadDatasets()
  resetSelectedDataset({
    id: result.datasetId,
    materialId: result.materialId,
    materialTitle: result.materialTitle,
    name: result.datasetName,
    status: 'ACTIVE',
    sampleCount: result.sampleCount
  })
  await Promise.all([loadSamples(), loadRunHistory()])
}

const selectDataset = async (dataset: RagEvalDataset) => {
  if (selectedDataset.value?.id !== dataset.id) resetSelectedDataset(dataset)
  await Promise.all([loadSamples(), loadRunHistory()])
}

const removeDataset = async (dataset: RagEvalDataset) => {
  try {
    await ElMessageBox.confirm('删除后会同时删除该评测集的样本和历史运行记录，确定继续吗？', '删除确认', {
      type: 'warning',
      confirmButtonText: '确认删除',
      cancelButtonText: '取消'
    })
  } catch {
    return
  }

  try {
    await deleteRagEvalDatasetApi(dataset.id)
    ElMessage.success('评测集已删除')
    if (selectedDataset.value?.id === dataset.id) resetSelectedDataset(null)
    await loadDatasets()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '删除评测集失败'))
  }
}

const loadSamples = async () => {
  if (!selectedDataset.value) return
  const datasetId = selectedDataset.value.id
  const requestId = sampleRequest.begin()
  sampleLoading.value = true
  sampleError.value = ''
  try {
    const res = await getRagEvalSamplesApi(datasetId)
    if (!sampleRequest.isLatest(requestId) || selectedDataset.value?.id !== datasetId) return
    samples.value = res.data.data || []
  } catch (error) {
    if (!sampleRequest.isLatest(requestId)) return
    sampleError.value = getErrorMessage(error, '暂时无法读取评测样本，请稍后重试。')
  } finally {
    if (sampleRequest.isLatest(requestId)) sampleLoading.value = false
  }
}

const openSampleDialog = (sample?: RagEvalSample) => {
  if (!selectedDataset.value) return
  editingSample.value = sample || null
  sampleDialogVisible.value = true
}

const handleSamplesMutated = async () => {
  await loadSamples()
  await loadDatasets()
}

const removeSample = async (sample: RagEvalSample) => {
  if (!selectedDataset.value) return
  try {
    await ElMessageBox.confirm('删除后该样本不再参与新评测，已有运行结果和当时的标注会保留。确定删除吗？', '删除确认', {
      type: 'warning',
      confirmButtonText: '确认删除',
      cancelButtonText: '取消'
    })
  } catch {
    return
  }

  try {
    await deleteRagEvalSampleApi(selectedDataset.value.id, sample.id)
    ElMessage.success('评测样本已删除')
    await handleSamplesMutated()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '删除评测样本失败'))
  }
}

const runDataset = (dataset: RagEvalDataset) => {
  if (runningEval.value) return
  if (selectedDataset.value?.id !== dataset.id) void selectDataset(dataset)
  pendingRunDataset.value = dataset
  runDialogVisible.value = true
}

const handleRunCompleted = async (dataset: RagEvalDataset, result: RagEvalRun) => {
  await loadDatasets()
  if (selectedDataset.value?.id === dataset.id) {
    runRequest.invalidate()
    lastRun.value = result
    runLoading.value = false
    runError.value = ''
    pendingRunId.value = result.id
    runHistoryPage.current = 1
    await loadRunHistory()
    if (result.status === 'RUNNING') {
      scheduleRunPoll(dataset.id, result.id)
    } else {
      stopRunPolling()
    }
  }
}

const loadRun = async (runId: number) => {
  const datasetId = selectedDataset.value?.id
  if (!datasetId) return
  stopRunPolling()
  const requestId = runRequest.begin()
  pendingRunId.value = runId
  runLoading.value = true
  runError.value = ''
  lastRun.value = null
  try {
    const res = await getRagEvalRunApi(runId)
    if (viewDisposed || !runRequest.isLatest(requestId) || selectedDataset.value?.id !== datasetId) return
    const result = res.data.data as RagEvalRun
    if (result.datasetId !== datasetId) throw new Error('这次运行不属于当前评测集')
    lastRun.value = result
    if (result.status === 'RUNNING') {
      scheduleRunPoll(datasetId, result.id)
    }
  } catch (error) {
    if (!viewDisposed && runRequest.isLatest(requestId)) runError.value = getErrorMessage(error, '加载评测结果失败')
  } finally {
    if (runRequest.isLatest(requestId)) runLoading.value = false
  }
}

const handleGenerationEvaluated = (runId: number, evalResult: RagGenerationEval) => {
  if (lastRun.value?.id === runId) {
    lastRun.value = { ...lastRun.value, generationEval: evalResult }
  }
}

const openSegmentDrawer = async () => {
  if (!selectedDataset.value) return
  segmentDrawerVisible.value = true
  const datasetId = selectedDataset.value.id
  const materialId = selectedDataset.value.materialId
  const requestId = segmentRequest.begin()
  segmentLoading.value = true
  try {
    const res = await getMaterialDetailApi(materialId)
    if (viewDisposed || !segmentRequest.isLatest(requestId) || selectedDataset.value?.id !== datasetId) return
    materialDetail.value = res.data.data as MaterialDetail
  } catch (error) {
    if (!segmentRequest.isLatest(requestId)) return
    materialDetail.value = null
    ElMessage.error(getErrorMessage(error, '加载资料分段失败'))
  } finally {
    if (segmentRequest.isLatest(requestId)) segmentLoading.value = false
  }
}

void loadMaterials()
void loadDatasets()

onUnmounted(() => {
  viewDisposed = true
  stopRunPolling()
  datasetRequest.invalidate()
  sampleRequest.invalidate()
  runHistoryRequest.invalidate()
  runRequest.invalidate()
  comparisonRequest.invalidate()
  segmentRequest.invalidate()
})
</script>

<style scoped>
.rag-eval-layout {
  padding: 0;
  gap: 0;
}
.rag-eval-layout > .workspace-card {
  min-width: 0;
  padding: 20px;
  border: 0;
  border-radius: 0;
}
.rag-eval-layout > .workspace-card + .workspace-card {
  border-top: 1px solid var(--line);
}
.rag-section-title {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin: 0;
  color: var(--text);
  font-size: 17px;
  font-weight: 600;
}
.rag-section-title span {
  color: var(--muted);
  font-size: 13px;
  font-weight: 400;
  font-variant-numeric: tabular-nums;
}
.rag-eval-view .workspace-pagination {
  padding-inline: 0;
}
.rag-eval-view .workspace-table__row > *,
.rag-eval-view .workspace-table__title strong {
  min-width: 0;
  overflow-wrap: anywhere;
}
.rag-eval-view .workspace-action-row {
  gap: 8px 14px;
}
.rag-eval-view .workspace-action-row .el-button {
  margin: 0;
}
@media (max-width: 720px) {
  .rag-eval-layout > .workspace-card {
    padding: 16px;
  }
}
@media (max-width: 760px) {
  .rag-eval-view > .workspace-panel > .workspace-toolbar {
    padding: 0 0 20px;
    border: 0;
  }
  .rag-eval-view > .workspace-panel > .workspace-toolbar > .el-button {
    min-height: 44px;
    padding-inline: 8px;
    font-size: 13px;
  }
  .rag-eval-layout > .workspace-card {
    padding: 24px 0;
    background: transparent;
  }
  .rag-section-title {
    font-size: 20px;
    line-height: 1.5;
    letter-spacing: -0.02em;
  }
  .rag-eval-view .workspace-table__row {
    padding: 24px 0;
    gap: 14px;
  }
  .rag-eval-view .workspace-table__title strong {
    font-size: 18px;
    line-height: 1.6;
  }
  .rag-eval-view .workspace-action-row {
    gap: 4px 20px;
  }
  .rag-eval-view .workspace-action-row[data-label]::before {
    display: none;
  }
  .rag-eval-view .workspace-action-row .el-button {
    min-height: 44px;
    font-size: 14px;
  }
}
</style>
