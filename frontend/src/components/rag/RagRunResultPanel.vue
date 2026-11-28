<template>
  <div v-if="loading || error" class="workspace-panel rag-run-panel">
    <div class="workspace-body state-block" :role="error ? 'alert' : 'status'">
      {{ loading ? '正在加载评测结果…' : error
      }}<el-button v-if="error && pendingRunId" @click="emit('retry', pendingRunId)">重新加载</el-button>
    </div>
  </div>
  <div v-else-if="run" class="workspace-panel rag-run-panel">
    <div class="workspace-toolbar">
      <div>
        <h3 class="rag-run-title">{{ run.name || '评测结果' }} #{{ run.id }}</h3>
        <p class="page-desc">
          状态 {{ formatRunStatus(run.status) }} · 样本 {{ run.evaluatedSamples }}/{{ run.totalSamples }} · 失败
          {{ run.failedSamples }}
        </p>
      </div>
      <div class="workspace-toolbar__meta">
        <span class="workspace-chip">Limit {{ run.retrievalLimit }}</span>
        <span class="workspace-chip workspace-chip--brand">MRR {{ formatMetric(run.mrr) }}</span>
      </div>
    </div>

    <div class="workspace-body">
      <RagRunParameters :run="run" />
      <el-alert
        v-if="run.errorMessage"
        class="rag-run-notice"
        type="warning"
        :closable="false"
        show-icon
        title="本次运行需要注意"
        :description="run.errorMessage"
      />
      <div class="rag-metric-grid">
        <div class="summary-overview-card">
          <span>Hit@1 / 3 / 5</span>
          <strong
            >{{ formatMetric(run.hitAt1) }} / {{ formatMetricAtK(run.hitAt3, 3, run.retrievalLimit) }} /
            {{ formatMetricAtK(run.hitAt5, 5, run.retrievalLimit) }}</strong
          >
        </div>
        <div class="summary-overview-card">
          <span>Recall@1 / 3 / 5</span>
          <strong
            >{{ formatMetric(run.recallAt1) }} / {{ formatMetricAtK(run.recallAt3, 3, run.retrievalLimit) }} /
            {{ formatMetricAtK(run.recallAt5, 5, run.retrievalLimit) }}</strong
          >
        </div>
        <div class="summary-overview-card">
          <span>平均耗时</span>
          <strong>{{ formatLatency(run.avgLatencyMs) }}</strong>
        </div>
      </div>

      <p v-if="run.retrievalLimit < 5" class="page-desc">
        — 表示本次 Top K 未覆盖该指标，不能视为已完成该 K 值的评测。
      </p>

      <div class="workspace-table rag-run-table">
        <div class="workspace-table__head workspace-table__head--rag-run">
          <span>问题</span>
          <span>标准</span>
          <span>实际召回</span>
          <span>命中排名</span>
          <span>指标</span>
        </div>
        <div v-for="item in visibleRunItems" :key="item.id" class="workspace-table__row workspace-table__row--rag-run">
          <div class="workspace-table__title">
            <strong>{{ item.queryText }}</strong>
            <span>样本 #{{ item.sampleId }} · {{ item.latencyMs || 0 }}ms</span>
          </div>
          <div class="task-meta-stack" data-label="标准">
            <span>段落 {{ formatNumberList(item.expectedSegmentIds) }}</span>
            <span>页码 {{ formatNumberList(item.expectedPageNos) }}</span>
          </div>
          <div class="task-meta-stack" data-label="实际召回">
            <span>段落 {{ formatNumberList(item.retrievedSegmentIds) }}</span>
            <span>页码 {{ formatNumberList(item.retrievedPageNos) }}</span>
            <RagRunEvidence :item="item" />
          </div>
          <strong data-label="命中排名" :class="item.hitRank ? 'rag-hit-rank--hit' : 'rag-hit-rank--miss'">
            {{ item.hitRank ? `第 ${item.hitRank} 名` : '未命中' }}
          </strong>
          <div class="task-meta-stack" data-label="指标">
            <span>R@1 {{ formatMetric(item.recallAt1) }}</span>
            <span
              >R@3 {{ formatMetricAtK(item.recallAt3, 3, run.retrievalLimit) }} · R@5
              {{ formatMetricAtK(item.recallAt5, 5, run.retrievalLimit) }}</span
            >
            <span v-if="item.errorMessage" class="rag-error-text">{{ item.errorMessage }}</span>
          </div>
        </div>
        <div v-if="run.items.length > visibleRunItems.length" class="rag-run-more">
          <span>已显示 {{ visibleRunItems.length }} / {{ run.items.length }} 条</span>
          <el-button @click="runVisibleCount += RUN_VISIBLE_STEP">显示更多</el-button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { RagEvalRun } from '@/api/modules/ragEval'
import RagRunParameters from './RagRunParameters.vue'
import RagRunEvidence from './RagRunEvidence.vue'
import { formatLatency, formatMetric, formatMetricAtK, formatNumberList, formatRunStatus } from './ragEvalHelpers'

const RUN_VISIBLE_STEP = 50

const props = defineProps<{
  run: RagEvalRun | null
  loading: boolean
  error: string
  pendingRunId: number | null
}>()

const emit = defineEmits<{
  retry: [runId: number]
}>()

const runVisibleCount = ref(RUN_VISIBLE_STEP)

const visibleRunItems = computed(() => (props.run?.items || []).slice(0, runVisibleCount.value))

watch(
  () => props.run?.id,
  () => {
    runVisibleCount.value = RUN_VISIBLE_STEP
  }
)
</script>

<style scoped>
.workspace-table__row > *,
.workspace-table__title strong {
  min-width: 0;
  overflow-wrap: anywhere;
}
@media (max-width: 760px) {
  .rag-run-title {
    font-size: 20px;
    line-height: 1.5;
    letter-spacing: -0.02em;
  }
  .workspace-table__row {
    padding: 24px 0;
    gap: 14px;
  }
  .workspace-table__title strong {
    font-size: 18px;
    line-height: 1.6;
  }
  .rag-run-panel {
    margin-top: 24px;
    padding-top: 24px;
    border-top: 1px solid var(--line);
  }
  .rag-run-panel > .workspace-body {
    padding: 0;
  }
  .rag-metric-grid {
    gap: 0;
    padding: 8px 0 24px;
    border-bottom: 1px solid var(--line);
  }
  .summary-overview-card {
    padding: 18px 0;
    border: 0;
    border-radius: 0;
    background: transparent;
  }
  .summary-overview-card strong {
    font-size: 36px;
    font-weight: 500;
  }
}
</style>
