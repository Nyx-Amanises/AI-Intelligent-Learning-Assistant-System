<template>
  <el-dialog
    v-model="visible"
    title="运行新方案"
    width="min(580px, calc(100vw - 32px))"
    :close-on-click-modal="!running"
    :close-on-press-escape="!running"
    :show-close="!running"
    destroy-on-close
  >
    <el-form label-position="top">
      <p class="page-desc">评测集：{{ dataset?.name }}</p>
      <el-form-item label="方案名称（选填）"
        ><el-input
          v-model="form.name"
          maxlength="80"
          show-word-limit
          :disabled="running"
          placeholder="例如：纯向量基线 / 调整分块后"
      /></el-form-item>
      <el-form-item label="检索策略"
        ><el-select v-model="form.strategy" :disabled="running" style="width: 100%"
          ><el-option v-for="(label, value) in RAG_STRATEGY_LABELS" :key="value" :label="label" :value="value"
        /></el-select>
      </el-form-item>
      <el-form-item label="检索返回条数 Top K">
        <el-input-number v-model="form.limit" :min="1" :max="20" :disabled="running" style="width: 100%" />
      </el-form-item>
    </el-form>
    <el-alert
      :title="
        form.strategy === 'TEXT'
          ? '文本检索直接匹配已解析资料，不需要向量服务。'
          : '向量方案需要可用的资料索引；实际降级和模拟向量情况会保存在运行记录中。'
      "
      type="info"
      :closable="false"
      show-icon
    />
    <p class="page-desc">分块使用资料当前已解析的版本。修改大小或重叠需先到资料库重新解析，历史运行会保留原参数。</p>
    <template #footer>
      <div class="toolbar" style="margin-bottom: 0; justify-content: flex-end">
        <el-button :disabled="running" @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="running" @click="submit">开始评测</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, onUnmounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  RAG_STRATEGY_LABELS,
  runRagEvalDatasetApi,
  type RagEvalDataset,
  type RagEvalRun,
  type RagRetrievalStrategy
} from '@/api/modules/ragEval'
import { getErrorMessage } from '@/utils/errorMessage'
import { formatRunStatus } from './ragEvalHelpers'

const props = defineProps<{
  modelValue: boolean
  dataset: RagEvalDataset | null
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  'running-change': [running: boolean]
  completed: [dataset: RagEvalDataset, run: RagEvalRun]
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const running = ref(false)
let disposed = false

const form = reactive({
  limit: 5,
  strategy: 'VECTOR_RERANK' as RagRetrievalStrategy,
  name: ''
})

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      form.limit = 5
      form.strategy = 'VECTOR_RERANK'
      form.name = ''
    }
  }
)

const submit = async () => {
  if (!props.dataset || running.value) return
  running.value = true
  emit('running-change', true)
  const dataset = props.dataset
  const data = { limit: form.limit, strategy: form.strategy, name: form.name.trim() || undefined }
  try {
    const res = await runRagEvalDatasetApi(dataset.id, data, { async: true })
    if (disposed) return
    const result = res.data.data as RagEvalRun
    visible.value = false
    if (result.status === 'RUNNING') {
      ElMessage.success('评测已在后台启动，正在实时刷新进度')
    } else {
      ElMessage.success(`评测运行已结束：${formatRunStatus(result.status)}`)
    }
    emit('completed', dataset, result)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '运行评测失败'))
  } finally {
    running.value = false
    emit('running-change', false)
  }
}

onUnmounted(() => {
  disposed = true
})
</script>
