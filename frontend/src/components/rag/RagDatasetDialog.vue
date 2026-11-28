<template>
  <el-dialog v-model="visible" title="新建 RAG 评测集" width="640px" destroy-on-close>
    <el-form label-position="top">
      <el-form-item label="关联资料">
        <el-select
          v-model="form.materialId"
          filterable
          style="width: 100%"
          placeholder="请选择已完成 Embedding 的资料"
          :loading="materialsLoading"
        >
          <el-option
            v-for="item in materials"
            :key="item.id"
            :label="`${item.title} · ${formatEmbeddingProgress(item)} · #${item.id}`"
            :value="item.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="评测集名称">
        <el-input v-model="form.name" maxlength="120" show-word-limit placeholder="例如：计算机网络 · 第一轮检索评测" />
      </el-form-item>
      <el-form-item label="说明">
        <el-input
          v-model="form.description"
          type="textarea"
          :rows="3"
          maxlength="500"
          show-word-limit
          placeholder="说明评测范围、标注原则或版本"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <div class="toolbar" style="margin-bottom: 0; justify-content: flex-end">
        <el-button @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="submit">创建</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { MaterialPageItem } from '@/api/modules/material'
import { createRagEvalDatasetApi, type RagEvalDataset } from '@/api/modules/ragEval'
import { getErrorMessage } from '@/utils/errorMessage'
import { formatEmbeddingProgress } from './ragEvalHelpers'

const props = defineProps<{
  modelValue: boolean
  materials: MaterialPageItem[]
  materialsLoading: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  created: [dataset: RagEvalDataset]
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const creating = ref(false)
const form = reactive({
  materialId: undefined as number | undefined,
  name: '',
  description: ''
})

const selectedMaterial = computed(() => props.materials.find((item) => item.id === form.materialId))

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      form.materialId = undefined
      form.name = ''
      form.description = ''
    }
  }
)

const submit = async () => {
  if (!form.materialId) {
    ElMessage.warning('请选择关联资料')
    return
  }
  if (!form.name.trim()) {
    ElMessage.warning('请填写评测集名称')
    return
  }

  creating.value = true
  try {
    const res = await createRagEvalDatasetApi({
      materialId: form.materialId,
      name: form.name.trim(),
      description: form.description.trim() || undefined
    })
    const dataset = res.data.data as RagEvalDataset
    ElMessage.success('评测集已创建')
    visible.value = false
    emit('created', {
      ...dataset,
      materialTitle: dataset.materialTitle || selectedMaterial.value?.title
    })
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '创建评测集失败'))
  } finally {
    creating.value = false
  }
}
</script>
