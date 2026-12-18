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
        <el-button
          v-if="run.status !== 'RUNNING'"
          size="small"
          type="primary"
          plain
          :loading="genEvalLoading"
          @click="runGenerationAudit"
        >
          {{ run.generationEval ? '重新生成端抽检' : '生成端质量抽检' }}
        </el-button>
        <el-button v-if="run.status !== 'RUNNING'" size="small" @click="exportSingleRunMarkdown">导出 Markdown</el-button>
      </div>
    </div>

    <div class="workspace-body">
      <div v-if="run.status === 'RUNNING'" class="rag-run-progress" role="status" aria-live="polite">
        <div class="rag-run-progress__header">
          <span>后台评测进行中，结果将自动刷新</span>
          <strong>{{ completedCount }} / {{ run.totalSamples }} 条样本</strong>
        </div>
        <el-progress :percentage="progressPercent" :stroke-width="8" :show-text="false" />
      </div>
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
        <div v-if="run.unanswerableSamples" class="summary-overview-card">
          <span>无答案依据不足提示率（{{ run.unanswerableSamples }} 条）</span>
          <strong>{{ formatMetric(run.insufficientEvidenceRate ?? undefined) }}</strong>
        </div>
      </div>

      <section v-if="run.generationEval" class="rag-gen-eval" aria-label="生成端质量抽检（类 RAGAs）">
        <div class="rag-gen-eval__head">
          <div>
            <h4>生成端质量抽检（类 RAGAs）</h4>
            <p class="page-desc">
              抽检 {{ run.generationEval.evaluatedCount }} 条样本（含 {{ run.generationEval.unanswerableCount }} 条无答案样本）·
              评审器 {{ run.generationEval.judgeModel || '默认模型' }}
              <span v-if="run.generationEval.mockMode"> · Mock 演示模式（仅供流程校验）</span>
            </p>
          </div>
        </div>
        <div class="rag-metric-grid">
          <div class="summary-overview-card">
            <span>忠实度 Faithfulness</span>
            <strong>{{ formatMetric(run.generationEval.avgFaithfulness ?? undefined) }}</strong>
          </div>
          <div class="summary-overview-card">
            <span>回答相关性 Relevance</span>
            <strong>{{ formatMetric(run.generationEval.avgAnswerRelevance ?? undefined) }}</strong>
          </div>
          <div class="summary-overview-card">
            <span>引用支持度 Citation</span>
            <strong>{{ formatMetric(run.generationEval.avgCitationSupport ?? undefined) }}</strong>
          </div>
          <div v-if="run.generationEval.unanswerableCount > 0" class="summary-overview-card">
            <span>无答案正确拒答率</span>
            <strong>{{ formatMetric(run.generationEval.unanswerableAbstentionRate ?? undefined) }}</strong>
          </div>
        </div>
        <details class="rag-gen-eval__details">
          <summary>查看 {{ run.generationEval.items.length }} 条抽检回答与评分明细</summary>
          <div class="rag-gen-eval__list">
            <article v-for="g in run.generationEval.items" :key="g.sampleId" class="rag-gen-eval__item">
              <div class="rag-gen-eval__item-head">
                <strong>#{{ g.sampleId }} {{ g.queryText }}</strong>
                <span class="workspace-chip">
                  {{ g.answerable ? '有答案' : '无答案负样本' }} · 忠实 {{ formatMetric(g.faithfulness ?? undefined) }} ·
                  相关 {{ formatMetric(g.answerRelevance ?? undefined) }} · 引用
                  {{ formatMetric(g.citationSupport ?? undefined) }}
                </span>
              </div>
              <p class="rag-gen-eval__answer">{{ g.generatedAnswer }}</p>
              <small v-if="g.rationale" class="page-desc">评语：{{ g.rationale }}</small>
            </article>
          </div>
        </details>
      </section>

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
            <span
              >样本 #{{ item.sampleId }} · {{ item.answerable === false ? '无答案负样本' : '有答案' }} ·
              {{ item.latencyMs || 0 }}ms</span
            >
          </div>
          <div class="task-meta-stack" data-label="标准">
            <template v-if="item.answerable === false">
              <span>期望触发依据不足提示</span>
            </template>
            <template v-else>
              <span>段落 {{ formatNumberList(item.expectedSegmentIds) }}</span>
              <span>页码 {{ formatNumberList(item.expectedPageNos) }}</span>
            </template>
          </div>
          <div class="task-meta-stack" data-label="实际召回">
            <span>段落 {{ formatNumberList(item.retrievedSegmentIds) }}</span>
            <span>页码 {{ formatNumberList(item.retrievedPageNos) }}</span>
            <RagRunEvidence :item="item" />
          </div>
          <strong
            v-if="item.answerable === false"
            data-label="依据判定"
            :class="item.sufficientEvidence === false ? 'rag-hit-rank--hit' : 'rag-hit-rank--miss'"
          >
            {{ item.sufficientEvidence === false ? '正确拒答' : '误判充分' }}
          </strong>
          <strong v-else data-label="命中排名" :class="item.hitRank ? 'rag-hit-rank--hit' : 'rag-hit-rank--miss'">
            {{ item.hitRank ? `第 ${item.hitRank} 名` : '未命中' }}
          </strong>
          <div class="task-meta-stack" data-label="指标">
            <template v-if="item.answerable === false">
              <span>Top-1 得分 {{ typeof item.topScore === 'number' ? item.topScore.toFixed(3) : '--' }}</span>
              <span>不计入 Hit@K / MRR</span>
            </template>
            <template v-else>
              <span>R@1 {{ formatMetric(item.recallAt1) }}</span>
              <span
                >R@3 {{ formatMetricAtK(item.recallAt3, 3, run.retrievalLimit) }} · R@5
                {{ formatMetricAtK(item.recallAt5, 5, run.retrievalLimit) }}</span
              >
            </template>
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
import { ElMessage } from 'element-plus'
import {
  evaluateRagRunGenerationApi,
  formatRagStrategy,
  type RagEvalRun,
  type RagGenerationEval
} from '@/api/modules/ragEval'
import { getErrorMessage } from '@/utils/errorMessage'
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
  'generation-evaluated': [runId: number, evalResult: RagGenerationEval]
}>()

const runVisibleCount = ref(RUN_VISIBLE_STEP)
const genEvalLoading = ref(false)

const visibleRunItems = computed(() => (props.run?.items || []).slice(0, runVisibleCount.value))

const completedCount = computed(() => {
  if (!props.run) return 0
  return Math.min(props.run.totalSamples || 0, (props.run.evaluatedSamples || 0) + (props.run.failedSamples || 0))
})

const progressPercent = computed(() => {
  const total = props.run?.totalSamples || 0
  if (total <= 0) return 0
  return Math.min(100, Math.round((completedCount.value / total) * 100))
})

const runGenerationAudit = async () => {
  if (!props.run || genEvalLoading.value) return
  genEvalLoading.value = true
  try {
    const res = await evaluateRagRunGenerationApi(props.run.id, { sampleLimit: 10 })
    const result = res.data.data as RagGenerationEval
    ElMessage.success(`生成端抽检完成（共 ${result.evaluatedCount} 条样本）`)
    emit('generation-evaluated', props.run.id, result)
  } catch (err) {
    ElMessage.error(getErrorMessage(err, '执行生成端抽检失败'))
  } finally {
    genEvalLoading.value = false
  }
}

const exportSingleRunMarkdown = () => {
  if (!props.run) return
  const r = props.run
  const lines = [
    `# RAG 检索评测报告：${r.name || `运行 #${r.id}`}`,
    '',
    `- 检索策略：${formatRagStrategy(r.strategy)}`,
    `- Top K：${r.retrievalLimit}`,
    `- 样本数：${r.evaluatedSamples}/${r.totalSamples}（无答案负样本 ${r.unanswerableSamples || 0} 条）`,
    '',
    '| 指标 | 数值 |',
    '| --- | --- |',
    `| Hit@1 | ${formatMetric(r.hitAt1)} |`,
    `| Hit@3 | ${formatMetricAtK(r.hitAt3, 3, r.retrievalLimit)} |`,
    `| Hit@5 | ${formatMetricAtK(r.hitAt5, 5, r.retrievalLimit)} |`,
    `| Recall@1 | ${formatMetric(r.recallAt1)} |`,
    `| Recall@3 | ${formatMetricAtK(r.recallAt3, 3, r.retrievalLimit)} |`,
    `| Recall@5 | ${formatMetricAtK(r.recallAt5, 5, r.retrievalLimit)} |`,
    `| MRR | ${formatMetric(r.mrr)} |`,
    `| 平均耗时 | ${formatLatency(r.avgLatencyMs)} |`
  ]
  if (r.unanswerableSamples) {
    lines.push(`| 无答案依据不足提示率 | ${formatMetric(r.insufficientEvidenceRate ?? undefined)} |`)
  }
  if (r.generationEval) {
    const g = r.generationEval
    lines.push(
      '',
      '## 生成端质量抽检（类 RAGAs）',
      '',
      '| 维度 | 数值 |',
      '| --- | --- |',
      `| 忠实度 Faithfulness | ${formatMetric(g.avgFaithfulness ?? undefined)} |`,
      `| 回答相关性 Relevance | ${formatMetric(g.avgAnswerRelevance ?? undefined)} |`,
      `| 引用支持度 Citation | ${formatMetric(g.avgCitationSupport ?? undefined)} |`
    )
    if (g.unanswerableCount > 0) {
      lines.push(`| 无答案正确拒答率 | ${formatMetric(g.unanswerableAbstentionRate ?? undefined)} |`)
    }
  }
  const blob = new Blob([lines.join('\n')], { type: 'text/markdown;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `rag-eval-run-${r.id}.md`
  link.click()
  URL.revokeObjectURL(url)
}

watch(
  () => props.run?.id,
  () => {
    runVisibleCount.value = RUN_VISIBLE_STEP
  }
)
</script>

<style scoped>
.rag-run-progress {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 12px 14px;
  margin-bottom: 14px;
  border-radius: 10px;
  border: 1px solid var(--line);
  background: var(--surface-subtle, rgba(15, 23, 42, 0.03));
}
.rag-run-progress__header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  font-size: 13px;
  color: var(--text-muted);
}
.rag-run-progress__header strong {
  color: var(--text);
  font-weight: 600;
}
.rag-gen-eval {
  margin: 16px 0;
  padding: 16px;
  border-radius: 12px;
  border: 1px solid var(--line);
  background: var(--bg);
}
.rag-gen-eval__head h4 {
  margin: 0 0 4px;
  font-size: 15px;
  color: var(--text);
}
.rag-gen-eval__details {
  margin-top: 12px;
  font-size: 13px;
}
.rag-gen-eval__details summary {
  cursor: pointer;
  color: var(--brand);
  font-weight: 500;
}
.rag-gen-eval__list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-top: 10px;
}
.rag-gen-eval__item {
  padding: 10px 12px;
  border-radius: 10px;
  border: 1px solid var(--line);
  background: var(--panel);
}
.rag-gen-eval__item-head {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}
.rag-gen-eval__answer {
  margin: 6px 0 4px;
  color: var(--text-secondary);
  line-height: 1.55;
  white-space: pre-wrap;
}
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
