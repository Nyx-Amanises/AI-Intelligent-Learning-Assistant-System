<template>
  <el-dialog
    :model-value="modelValue"
    class="material-library-modal"
    title="检索预览"
    width="min(860px, calc(100vw - 32px))"
    destroy-on-close
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div class="material-library-form">
      <div class="material-library-form__grid">
        <el-form-item label="检索范围">
          <el-select v-model="retrievalForm.scope" class="material-library-form__full">
            <el-option :label="`当前资料：${retrievalForm.materialTitle}`" value="SINGLE" />
            <el-option label="跨资料联合检索（全部已解析个人资料）" value="ALL" />
          </el-select>
        </el-form-item>
        <el-form-item label="检索策略">
          <el-select v-model="retrievalForm.strategy" class="material-library-form__full">
            <el-option v-for="(label, key) in RAG_STRATEGY_LABELS" :key="key" :label="label" :value="key" />
          </el-select>
        </el-form-item>
        <el-form-item label="返回几个片段">
          <el-input-number v-model="retrievalForm.limit" :min="1" :max="10" class="material-library-form__full" />
        </el-form-item>
      </div>
      <el-form-item label="问题">
        <el-input
          v-model="retrievalForm.queryText"
          type="textarea"
          :rows="3"
          placeholder="例如：事务的 ACID 特性是什么？"
        />
      </el-form-item>

      <div class="material-library-dialog__footer">
        <el-button :loading="retrievalLoading" type="primary" @click="runRetrievalPreview">开始检索</el-button>
      </div>

      <div v-if="retrievalLoading" class="state-block" role="status">正在查找相关片段…</div>
      <div v-else-if="retrievalError" class="material-retrieval__empty" role="alert">
        {{ retrievalError }}<el-button @click="runRetrievalPreview">重新检索</el-button>
      </div>
      <div v-else-if="retrievalResult" class="list-stack material-library-retrieval__result">
        <el-alert
          v-if="fallbackNotice"
          :type="fallbackNotice.warning ? 'warning' : 'info'"
          :closable="false"
          show-icon
          :title="fallbackNotice.title"
          :description="fallbackNotice.description"
        />
        <el-alert
          v-else-if="retrievalResult.mockEmbedding"
          type="info"
          :closable="false"
          show-icon
          title="当前是演示向量"
          description="演示向量由文字哈希生成，不代表语义相似度，排序主要取决于字面匹配。"
        />
        <div class="soft-text">
          {{ formatRetrievalMode(retrievalResult) }} · 找到 {{ retrievalResult.hitCount }} 个片段
        </div>
        <div v-for="segment in retrievalResult.segments" :key="segment.segmentId" class="section-card">
          <div class="summary-history-card__top">
            <div>
              <div class="section-card__title">
                <span v-if="segment.materialTitle && retrievalForm.scope === 'ALL'" class="workspace-chip" style="margin-right: 6px">{{
                  segment.materialTitle
                }}</span>
                {{ segment.sectionTitle || `第 ${segment.segmentNo || '--'} 段` }}
              </div>
              <div class="section-card__meta">
                {{ formatSegmentMeta(segment) }} · {{ formatSegmentScores(segment) }}
              </div>
            </div>
          </div>
          <div class="summary-block">{{ segment.contentText || '暂无内容' }}</div>
        </div>
        <div v-if="!retrievalResult.segments.length" class="state-block empty">
          没有找到相关片段，换个更具体的问法试试。
        </div>
      </div>
    </div>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  previewAcrossMaterialsRetrievalApi,
  previewMaterialRetrievalApi,
  type RetrievalPreviewPayload
} from '@/api/modules/ai'
import { RAG_STRATEGY_LABELS, type RagRetrievalStrategy } from '@/api/modules/ragEval'
import type { MaterialPageItem } from '@/api/modules/material'
import { getErrorMessage } from '@/utils/errorMessage'
import { formatSegmentMeta } from '@/utils/format'
import { retrievalNotice } from '@/utils/retrievalNotice'
import { formatRetrievalMode, formatSegmentScores } from './materialHelpers'

const props = defineProps<{
  modelValue: boolean
  material: MaterialPageItem | null
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
}>()

const retrievalLoading = ref(false)
const retrievalResult = ref<RetrievalPreviewPayload | null>(null)
const fallbackNotice = computed(() => retrievalNotice(retrievalResult.value))
const retrievalError = ref('')
const retrievalForm = reactive({
  materialId: 0,
  materialTitle: '',
  scope: 'SINGLE' as 'SINGLE' | 'ALL',
  strategy: 'HYBRID_RRF' as RagRetrievalStrategy,
  queryText: '',
  limit: 3
})

let previewRequest = 0
function clearPreview() {
  previewRequest++
  retrievalLoading.value = false
  retrievalResult.value = null
  retrievalError.value = ''
}

watch([() => retrievalForm.scope, () => retrievalForm.strategy], clearPreview)

watch(
  [() => props.modelValue, () => props.material],
  ([visible, row]) => {
    clearPreview()
    if (!visible || !row) return
    retrievalForm.materialId = row.id
    retrievalForm.materialTitle = row.title
    retrievalForm.scope = 'SINGLE'
    retrievalForm.strategy = 'HYBRID_RRF'
    retrievalForm.queryText = ''
    retrievalForm.limit = 3
  },
  { immediate: true }
)

const runRetrievalPreview = async () => {
  if (retrievalForm.scope === 'SINGLE' && !retrievalForm.materialId) {
    ElMessage.warning('请先选择资料')
    return
  }
  if (!retrievalForm.queryText.trim()) {
    ElMessage.warning('请输入问题')
    return
  }
  const request = ++previewRequest
  retrievalLoading.value = true
  retrievalError.value = ''
  try {
    const res =
      retrievalForm.scope === 'ALL'
        ? await previewAcrossMaterialsRetrievalApi({
            queryText: retrievalForm.queryText.trim(),
            limit: retrievalForm.limit,
            strategy: retrievalForm.strategy
          })
        : await previewMaterialRetrievalApi(retrievalForm.materialId, {
            queryText: retrievalForm.queryText.trim(),
            limit: retrievalForm.limit,
            strategy: retrievalForm.strategy
          })
    if (request !== previewRequest) return
    retrievalResult.value = res.data.data as RetrievalPreviewPayload
    if (!retrievalResult.value.segments.length) {
      ElMessage.info('没有找到相关片段，换个更具体的问法试试')
    }
  } catch (error) {
    if (request !== previewRequest) return
    retrievalResult.value = null
    retrievalError.value = getErrorMessage(error, '检索没有完成，请稍后重试。')
  } finally {
    if (request === previewRequest) retrievalLoading.value = false
  }
}
</script>

<style scoped>
.material-library-form__grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 16px;
}
.material-library-form__full {
  width: 100%;
}
.material-library-dialog__footer {
  display: flex;
  justify-content: flex-end;
  flex-wrap: wrap;
  gap: 10px;
}
.material-library-dialog__footer .el-button {
  margin: 0;
}
.material-library-retrieval__result {
  margin-top: 18px;
}
.material-retrieval__empty {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 20px;
  padding: 20px;
  border: 1px dashed var(--line-strong);
  border-radius: var(--radius);
  color: var(--muted);
  font-size: 14px;
}
@media (max-width: 640px) {
  .material-library-form__grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
@media (max-width: 760px) {
  .material-library-retrieval__result .summary-block {
    font-size: 16px;
    line-height: 1.85;
  }
  .material-library-retrieval__result {
    gap: 0;
  }
  .material-library-retrieval__result > .section-card {
    padding: 24px 0;
    border: 0;
    border-top: 1px solid var(--line);
    border-radius: 0;
    background: transparent;
  }
  .material-library-retrieval__result .section-card__title {
    font-size: 20px;
    line-height: 1.6;
  }
  .material-library-retrieval__result .summary-history-card__top {
    flex-wrap: wrap;
  }
}
</style>
