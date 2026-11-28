<template>
  <el-dialog v-model="visible" title="导入 CMRC2018 公开评测集" width="720px" destroy-on-close>
    <el-alert
      title="支持 CMRC2018 原始 JSON，以及包含 context/question/answers 字段的 JSON 或 JSONL。导入后会自动创建资料、分段、评测集和样本。"
      type="info"
      :closable="false"
      show-icon
      style="margin-bottom: 16px"
    />
    <el-form label-position="top">
      <el-form-item label="数据文件">
        <el-upload
          drag
          :auto-upload="false"
          :limit="1"
          :show-file-list="true"
          accept=".json,.jsonl,.txt"
          :on-change="handleFileChange"
          :on-remove="clearFile"
        >
          <div class="cmrc-upload-box">
            <strong>{{ cmrcFile?.name || '点击或拖拽 CMRC2018 JSON 文件到这里' }}</strong>
            <span>建议先用 dev/trial 小集，确认流程后再导入更大的 split。</span>
          </div>
        </el-upload>
      </el-form-item>
      <div class="workspace-form-grid workspace-form-grid--compact">
        <el-form-item label="Split 名称">
          <el-input v-model="form.splitName" placeholder="dev / trial / train" />
        </el-form-item>
        <el-form-item label="最大样本数">
          <el-input-number v-model="form.maxSamples" :min="1" :max="5000" style="width: 100%" />
        </el-form-item>
      </div>
      <el-form-item label="资料名称">
        <el-input v-model="form.materialTitle" maxlength="120" placeholder="留空则自动生成" />
      </el-form-item>
      <el-form-item label="评测集名称">
        <el-input v-model="form.datasetName" maxlength="120" placeholder="留空则自动生成" />
      </el-form-item>
      <el-form-item>
        <el-checkbox v-model="form.submitEmbeddingTask"> 导入后自动提交 Embedding 任务 </el-checkbox>
      </el-form-item>
    </el-form>
    <template #footer>
      <div class="toolbar" style="margin-bottom: 0; justify-content: flex-end">
        <el-button @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="importing" @click="submit">开始导入</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { UploadFile } from 'element-plus'
import { importCmrc2018Api, type CmrcImportResult } from '@/api/modules/ragEval'
import { getErrorMessage } from '@/utils/errorMessage'

const props = defineProps<{
  modelValue: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  imported: [result: CmrcImportResult]
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const cmrcFile = ref<File | null>(null)
const importing = ref(false)
const form = reactive({
  splitName: 'dev',
  maxSamples: 500,
  materialTitle: '',
  datasetName: '',
  submitEmbeddingTask: false
})

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      cmrcFile.value = null
      form.splitName = 'dev'
      form.maxSamples = 500
      form.materialTitle = ''
      form.datasetName = ''
      form.submitEmbeddingTask = false
    }
  }
)

const handleFileChange = (uploadFile: UploadFile) => {
  cmrcFile.value = uploadFile.raw || null
}

const clearFile = () => {
  cmrcFile.value = null
}

const submit = async () => {
  if (!cmrcFile.value) {
    ElMessage.warning('请先选择 CMRC2018 数据文件')
    return
  }
  importing.value = true
  try {
    const res = await importCmrc2018Api({
      file: cmrcFile.value,
      materialTitle: form.materialTitle.trim() || undefined,
      datasetName: form.datasetName.trim() || undefined,
      splitName: form.splitName.trim() || undefined,
      maxSamples: form.maxSamples,
      submitEmbeddingTask: form.submitEmbeddingTask
    })
    const result = res.data.data as CmrcImportResult
    ElMessage.success(
      `已导入 ${result.sampleCount} 条样本、${result.segmentCount} 个分段${result.embeddingTaskId ? `，Embedding 任务 #${result.embeddingTaskId}` : ''}`
    )
    visible.value = false
    emit('imported', result)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '导入 CMRC2018 失败'))
  } finally {
    importing.value = false
  }
}
</script>
