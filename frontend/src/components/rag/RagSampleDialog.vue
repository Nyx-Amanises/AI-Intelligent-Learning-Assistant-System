<template>
  <el-dialog v-model="visible" :title="sample ? '编辑评测样本' : '新增评测样本'" width="760px" destroy-on-close>
    <el-form label-position="top">
      <el-form-item label="检索问题">
        <el-input
          v-model="form.queryText"
          type="textarea"
          :rows="3"
          maxlength="500"
          show-word-limit
          placeholder="例如：细胞膜的主要成分是什么？"
        />
      </el-form-item>
      <el-form-item label="样本类型">
        <el-switch
          v-model="form.answerable"
          active-text="有答案样本（计入 Hit@K / Recall@K / MRR）"
          inactive-text="无答案负样本（专用于依据不足拒答率测试）"
        />
      </el-form-item>
      <div v-if="form.answerable" class="workspace-form-grid workspace-form-grid--compact">
        <el-form-item label="标准相关段落 ID">
          <el-input v-model="form.expectedSegmentIdsText" placeholder="例如：12,13,18" />
        </el-form-item>
        <el-form-item label="标准相关页码">
          <el-input v-model="form.expectedPageNosText" placeholder="例如：18,19" />
        </el-form-item>
      </div>
      <el-alert
        v-else
        type="info"
        :closable="false"
        show-icon
        title="无答案负样本不需要填写段落或页码，运行时将单独统计“依据不足提示触发率”，不会拉低有答案样本的 Hit@K 与 MRR。"
        style="margin-bottom: 14px"
      />
      <div class="workspace-form-grid workspace-form-grid--compact">
        <el-form-item label="标签">
          <el-input v-model="form.tag" placeholder="例如：概念 / 实验 / 流程 / 区别" />
        </el-form-item>
        <el-form-item label="难度">
          <el-slider v-model="form.difficulty" :min="1" :max="5" show-stops />
        </el-form-item>
      </div>
      <el-form-item label="期望关键词">
        <el-input v-model="form.expectedKeywords" maxlength="500" placeholder="例如：磷脂双分子层、蛋白质、糖类" />
      </el-form-item>
      <el-form-item label="备注">
        <el-input
          v-model="form.note"
          type="textarea"
          :rows="2"
          maxlength="500"
          show-word-limit
          placeholder="可记录标注依据、容易混淆的位置等"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <div class="toolbar" style="margin-bottom: 0; justify-content: space-between">
        <el-button :disabled="!datasetId" @click="emit('open-segments')">查看分段 ID</el-button>
        <div>
          <el-button @click="visible = false">取消</el-button>
          <el-button type="primary" :loading="saving" @click="submit">保存样本</el-button>
        </div>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { addRagEvalSamplesApi, updateRagEvalSampleApi, type RagEvalSample } from '@/api/modules/ragEval'
import { getErrorMessage } from '@/utils/errorMessage'
import { buildSampleFormPayload, formatNumberList, type RagSampleDraft } from './ragEvalHelpers'

const props = defineProps<{
  modelValue: boolean
  datasetId: number | null
  sample: RagEvalSample | null
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  saved: []
  'open-segments': []
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const saving = ref(false)
const form = reactive<RagSampleDraft>({
  queryText: '',
  answerable: true,
  expectedSegmentIdsText: '',
  expectedPageNosText: '',
  expectedKeywords: '',
  tag: '',
  difficulty: 3,
  note: ''
})

const syncForm = () => {
  const sample = props.sample
  form.queryText = sample?.queryText || ''
  form.answerable = sample?.answerable !== false
  form.expectedSegmentIdsText = sample ? formatNumberList(sample.expectedSegmentIds) : ''
  form.expectedPageNosText = sample ? formatNumberList(sample.expectedPageNos) : ''
  form.expectedKeywords = sample?.expectedKeywords || ''
  form.tag = sample?.tag || ''
  form.difficulty = sample?.difficulty || 3
  form.note = sample?.note || ''
}

watch(
  () => [props.modelValue, props.sample] as const,
  ([open]) => {
    if (open) syncForm()
  },
  { immediate: true }
)

const submit = async () => {
  if (!props.datasetId) return
  const result = buildSampleFormPayload(form)
  if (!result.payload) {
    ElMessage.warning(result.error)
    return
  }

  saving.value = true
  try {
    if (props.sample) {
      await updateRagEvalSampleApi(props.datasetId, props.sample.id, result.payload)
      ElMessage.success('评测样本已更新')
    } else {
      await addRagEvalSamplesApi(props.datasetId, [result.payload])
      ElMessage.success('评测样本已添加')
    }
    visible.value = false
    emit('saved')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '保存评测样本失败'))
  } finally {
    saving.value = false
  }
}
</script>
