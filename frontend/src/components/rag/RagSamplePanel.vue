<template>
  <div class="page-card workspace-card rag-eval-side">
    <div class="workspace-card__header workspace-card__header--spaced">
      <div>
        <h2 class="rag-section-title">样本标注</h2>
        <p v-if="dataset">
          当前评测集：{{ dataset.name }}，基于 {{ dataset.materialTitle || `资料 #${dataset.materialId}` }}。
        </p>
        <p v-else>选择上方的评测集后，在这里添加问题和相关片段。</p>
      </div>
      <div class="toolbar toolbar--flush">
        <el-button :disabled="!dataset" @click="emit('open-segments')">资料分段参考</el-button>
        <el-button :disabled="!dataset" @click="emit('open-batch')">批量导入</el-button>
        <el-button type="primary" :disabled="!dataset" @click="emit('add-sample')">新增样本</el-button>
      </div>
    </div>

    <EmptyState
      v-if="!dataset"
      icon="quiz"
      title="先选择一个评测集"
      description="点击上方评测集的“管理样本”，即可查看和编辑标注。"
    />
    <div v-else-if="loading" class="state-block" role="status">正在加载评测样本…</div>
    <EmptyState v-else-if="error" variant="error" title="样本没有加载出来" :description="error">
      <el-button type="primary" @click="emit('reload')">重新加载</el-button>
    </EmptyState>
    <EmptyState
      v-else-if="!samples.length"
      icon="quiz"
      title="这个评测集还没有样本"
      description="对照“资料分段参考”添加问题，并标出能回答问题的原文片段。"
    >
      <el-button type="primary" @click="emit('add-sample')">新增样本</el-button>
    </EmptyState>
    <div v-else>
      <div class="rag-sample-list">
        <article v-for="sample in visibleSamples" :key="sample.id" class="rag-sample-card">
          <div class="rag-sample-card__head">
            <div>
              <strong>{{ sample.queryText }}</strong>
              <span
                >#{{ sample.id }} · {{ sample.answerable === false ? '无答案负样本' : '有答案样本' }} ·
                {{ sample.tag || '未分类' }} · 难度 {{ sample.difficulty || 3 }}</span
              >
            </div>
            <div class="workspace-action-row workspace-action-row--fit">
              <el-button link type="primary" @click="emit('edit-sample', sample)">编辑</el-button>
              <el-button link type="danger" @click="emit('remove-sample', sample)">删除</el-button>
            </div>
          </div>
          <div class="rag-sample-card__meta">
            <template v-if="sample.answerable === false">
              <span>期望行为：触发依据不足拒答提示（不计入 Hit@K / MRR）</span>
            </template>
            <template v-else>
              <span>标准段落：{{ formatNumberList(sample.expectedSegmentIds) }}</span>
              <span>标准页码：{{ formatNumberList(sample.expectedPageNos) }}</span>
            </template>
            <span>关键词：{{ sample.expectedKeywords || '未填写' }}</span>
          </div>
          <p v-if="sample.note" class="rag-sample-card__note">{{ sample.note }}</p>
        </article>
      </div>

      <div v-if="samples.length > INITIAL_SAMPLE_VISIBLE_COUNT" class="rag-sample-more">
        <span>已显示 {{ visibleSamples.length }} / {{ samples.length }} 条样本</span>
        <div class="rag-sample-more__actions">
          <el-button v-if="hasMoreSamples" type="primary" plain @click="expandSamples">
            再展开 {{ nextSampleExpandCount }} 条
          </el-button>
          <el-button v-if="sampleVisibleCount > INITIAL_SAMPLE_VISIBLE_COUNT" @click="collapseSamples">
            收起
          </el-button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { RagEvalDataset, RagEvalSample } from '@/api/modules/ragEval'
import EmptyState from '@/components/EmptyState.vue'
import { formatNumberList } from './ragEvalHelpers'

const INITIAL_SAMPLE_VISIBLE_COUNT = 6
const SAMPLE_VISIBLE_STEP = 6

const props = defineProps<{
  dataset: RagEvalDataset | null
  samples: RagEvalSample[]
  loading: boolean
  error: string
}>()

const emit = defineEmits<{
  'open-segments': []
  'open-batch': []
  'add-sample': []
  'edit-sample': [sample: RagEvalSample]
  'remove-sample': [sample: RagEvalSample]
  reload: []
}>()

const sampleVisibleCount = ref(INITIAL_SAMPLE_VISIBLE_COUNT)

watch(
  () => [props.dataset?.id, props.samples] as const,
  () => {
    sampleVisibleCount.value = INITIAL_SAMPLE_VISIBLE_COUNT
  }
)

const visibleSamples = computed(() => props.samples.slice(0, sampleVisibleCount.value))
const hasMoreSamples = computed(() => sampleVisibleCount.value < props.samples.length)
const nextSampleExpandCount = computed(() =>
  Math.min(SAMPLE_VISIBLE_STEP, Math.max(0, props.samples.length - sampleVisibleCount.value))
)

const expandSamples = () => {
  sampleVisibleCount.value = Math.min(props.samples.length, sampleVisibleCount.value + SAMPLE_VISIBLE_STEP)
}

const collapseSamples = () => {
  sampleVisibleCount.value = INITIAL_SAMPLE_VISIBLE_COUNT
}
</script>

<style scoped>
.rag-section-title {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin: 0;
  color: var(--text);
  font-size: 17px;
  font-weight: 600;
}
.workspace-action-row {
  gap: 8px 14px;
}
.workspace-action-row .el-button {
  margin: 0;
}
.rag-sample-card:hover {
  box-shadow: none;
  background: var(--panel-hover);
}
@media (max-width: 720px) {
  .rag-eval-side .toolbar {
    width: 100%;
  }
  .rag-eval-side .toolbar .el-button {
    flex: 1 1 auto;
  }
}
@media (max-width: 760px) {
  .rag-section-title {
    font-size: 20px;
    line-height: 1.5;
    letter-spacing: -0.02em;
  }
  .workspace-action-row {
    gap: 4px 20px;
  }
  .workspace-action-row .el-button {
    min-height: 44px;
    font-size: 14px;
  }
  .rag-eval-side .toolbar {
    width: 100%;
    gap: 8px;
  }
  .rag-eval-side .toolbar .el-button {
    flex: 1 1 auto;
    margin: 0;
  }
  .rag-sample-list {
    gap: 0;
  }
  .rag-sample-card {
    padding: 24px 0;
    border: 0;
    border-bottom: 1px solid var(--line);
    border-radius: 0;
    background: transparent;
  }
  .rag-sample-card:last-child {
    border-bottom: 0;
  }
  .rag-sample-card__head strong {
    font-size: 17px;
  }
}
</style>
