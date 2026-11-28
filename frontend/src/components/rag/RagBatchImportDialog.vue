<template>
  <el-dialog v-model="visible" title="批量导入评测样本" width="820px" destroy-on-close>
    <el-alert
      title="粘贴 JSON 数组即可批量导入。至少填写 queryText，并填写 expectedSegmentIds 或 expectedPageNos 其中一个。"
      type="info"
      :closable="false"
      show-icon
      style="margin-bottom: 14px"
    />
    <el-input v-model="batchJsonText" type="textarea" :rows="14" :placeholder="BATCH_SAMPLE_PLACEHOLDER" />
    <template #footer>
      <div class="toolbar" style="margin-bottom: 0; justify-content: flex-end">
        <el-button @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">导入样本</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { addRagEvalSamplesApi, type RagEvalSampleForm } from '@/api/modules/ragEval'
import { getErrorMessage } from '@/utils/errorMessage'
import { BATCH_SAMPLE_PLACEHOLDER } from './ragEvalHelpers'

const props = defineProps<{
  modelValue: boolean
  datasetId: number | null
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  imported: []
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const batchJsonText = ref(BATCH_SAMPLE_PLACEHOLDER)
const saving = ref(false)

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      batchJsonText.value = BATCH_SAMPLE_PLACEHOLDER
    }
  }
)

const submit = async () => {
  if (!props.datasetId) return
  let parsed: unknown
  try {
    parsed = JSON.parse(batchJsonText.value)
  } catch {
    ElMessage.error('JSON 格式不正确')
    return
  }
  if (!Array.isArray(parsed)) {
    ElMessage.error('请粘贴 JSON 数组')
    return
  }
  const samplesToImport = parsed.map((item) => item as RagEvalSampleForm)
  if (!samplesToImport.length) {
    ElMessage.warning('没有可导入的样本')
    return
  }

  saving.value = true
  try {
    await addRagEvalSamplesApi(props.datasetId, samplesToImport)
    ElMessage.success(`已导入 ${samplesToImport.length} 条样本`)
    visible.value = false
    emit('imported')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '批量导入失败'))
  } finally {
    saving.value = false
  }
}
</script>
