<template>
  <div class="workspace-panel rag-run-panel">
    <div class="workspace-toolbar">
      <div>
        <h3 class="rag-run-title">运行历史 · {{ dataset.name }}</h3>
        <p class="page-desc">选择 2–3 次运行并列比较。记录保存当时的参数，切换当前配置不会改写历史。</p>
      </div>
      <div class="toolbar toolbar--flush">
        <el-button :loading="loading" @click="emit('refresh')">刷新历史</el-button>
        <el-button type="primary" :disabled="!dataset.sampleCount || runningEval" @click="emit('run-new')"
          >运行新方案</el-button
        >
      </div>
    </div>
    <div class="workspace-body">
      <div class="rag-history-actions">
        <span>已选择 {{ selectedRunIds.length }} / 3 次运行</span>
        <el-button
          type="primary"
          plain
          :disabled="selectedRunIds.length < 2"
          :loading="comparisonLoading"
          @click="emit('compare')"
          >对比所选运行</el-button
        >
        <el-button :disabled="!selectedRunIds.length" @click="emit('clear-selection')">清除选择</el-button>
      </div>
      <div v-if="loading" class="state-block" role="status">正在加载运行历史…</div>
      <div v-else-if="error" class="state-block" role="alert">
        {{ error }}<el-button @click="emit('refresh')">重试</el-button>
      </div>
      <div v-else-if="!runs.length" class="state-block empty">还没有运行记录。选择检索策略后开始第一次评测。</div>
      <div v-else class="rag-history-list">
        <article
          v-for="run in runs"
          :key="run.id"
          class="rag-history-row"
          :class="{ 'rag-history-row--selected': activeRunId === run.id }"
        >
          <input
            type="checkbox"
            :checked="selectedRunIds.includes(run.id)"
            :disabled="selectedRunIds.length >= 3 && !selectedRunIds.includes(run.id)"
            :aria-label="`选择 ${run.name || `运行 #${run.id}`} 参与对比`"
            @change="emit('toggle-select', run.id, ($event.target as HTMLInputElement).checked)"
          />
          <div class="rag-history-row__title">
            <strong>{{ run.name || `运行 #${run.id}` }}</strong
            ><span>#{{ run.id }} · {{ formatDateTime(run.startedAt) }}</span>
          </div>
          <div class="rag-history-row__meta">
            <span>{{ formatRagStrategy(run.strategy) }} · Top K {{ run.retrievalLimit }}</span
            ><small
              >{{ formatRunStatus(run.status) }} · {{ run.evaluatedSamples }}/{{ run.totalSamples }} 样本 · MRR
              {{ formatMetric(run.mrr) }}</small
            ><small v-if="!run.parameterSnapshot">参数未记录</small><small v-else-if="run.mockEmbedding">模拟向量</small
            ><small v-if="run.degradedSamples">{{ run.degradedSamples }} 条样本降级检索</small>
          </div>
          <el-button
            link
            type="primary"
            :loading="runLoading && pendingRunId === run.id"
            @click="emit('view-run', run.id)"
            >查看结果</el-button
          >
        </article>
      </div>
      <div v-if="total" class="workspace-pagination">
        <span>共 {{ total }} 次运行</span>
        <el-pagination
          :current-page="currentPage"
          :page-size="pageSize"
          :page-sizes="[10, 20, 50]"
          :total="total"
          :pager-count="5"
          layout="sizes, prev, pager, next"
          @update:current-page="emit('update:currentPage', $event)"
          @update:page-size="emit('update:pageSize', $event)"
          @current-change="emit('page-change')"
          @size-change="emit('size-change')"
        />
      </div>
    </div>
  </div>

  <div v-if="comparisonLoading || comparisonError || comparison" class="workspace-panel rag-run-panel">
    <div class="workspace-toolbar"><h3 class="rag-run-title">方案对比</h3></div>
    <div class="workspace-body">
      <div v-if="comparisonLoading" class="state-block" role="status">正在读取所选运行与参数…</div>
      <div v-else-if="comparisonError" class="state-block" role="alert">
        {{ comparisonError }}<el-button @click="emit('compare')">重试</el-button>
      </div>
      <RagRunComparison v-else-if="comparison" :comparison="comparison" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { formatRagStrategy, type RagEvalComparison, type RagEvalDataset, type RagEvalRun } from '@/api/modules/ragEval'
import { formatDateTime } from '@/utils/format'
import RagRunComparison from './RagRunComparison.vue'
import { formatMetric, formatRunStatus } from './ragEvalHelpers'

defineProps<{
  dataset: RagEvalDataset
  runs: RagEvalRun[]
  total: number
  loading: boolean
  error: string
  currentPage: number
  pageSize: number
  selectedRunIds: number[]
  activeRunId: number | null
  runLoading: boolean
  pendingRunId: number | null
  runningEval: boolean
  comparison: RagEvalComparison | null
  comparisonLoading: boolean
  comparisonError: string
}>()

const emit = defineEmits<{
  refresh: []
  'run-new': []
  'toggle-select': [runId: number, checked: boolean]
  compare: []
  'clear-selection': []
  'view-run': [runId: number]
  'update:currentPage': [page: number]
  'update:pageSize': [size: number]
  'page-change': []
  'size-change': []
}>()
</script>

<style scoped>
.workspace-pagination {
  padding-inline: 0;
}
.rag-history-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 18px;
}
.rag-history-actions > span {
  font-size: 13px;
  color: var(--muted);
}
.rag-history-row {
  display: grid;
  grid-template-columns: 22px minmax(180px, 1fr) minmax(220px, 1.4fr) auto;
  gap: 16px;
  align-items: center;
  padding: 18px 8px;
  border-bottom: 1px solid var(--line);
}
.rag-history-row--selected {
  background: var(--brand-light);
}
.rag-history-row input {
  width: 17px;
  height: 17px;
  accent-color: var(--brand);
  cursor: pointer;
}
.rag-history-row__title,
.rag-history-row__meta {
  display: grid;
  min-width: 0;
  gap: 5px;
  overflow-wrap: anywhere;
  font-size: 13px;
}
.rag-history-row__title > span,
.rag-history-row__meta small {
  color: var(--muted);
  font-size: 12px;
}
@media (max-width: 720px) {
  .rag-history-row {
    grid-template-columns: 22px minmax(0, 1fr) auto;
    gap: 10px;
  }
  .rag-history-row__meta {
    grid-column: 2 / -1;
    grid-row: 2;
  }
}
@media (max-width: 760px) {
  .rag-run-title {
    font-size: 20px;
    line-height: 1.5;
    letter-spacing: -0.02em;
  }
  .rag-run-panel {
    margin-top: 24px;
    padding-top: 24px;
    border-top: 1px solid var(--line);
  }
  .rag-run-panel > .workspace-body {
    padding: 0;
  }
  .rag-history-row {
    grid-template-columns: 22px minmax(0, 1fr) auto;
    gap: 10px;
    padding: 22px 0;
  }
  .rag-history-row__title {
    font-size: 15px;
  }
  .rag-history-row__meta {
    grid-column: 2 / -1;
    grid-row: 2;
  }
  .rag-history-row > .el-button {
    min-height: 44px;
  }
}
</style>
