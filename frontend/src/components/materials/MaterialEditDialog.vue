<template>
  <el-dialog
    :model-value="modelValue"
    class="material-library-modal"
    title="编辑资料信息"
    width="min(620px, calc(100vw - 32px))"
    destroy-on-close
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-form label-position="top" class="material-library-form" @submit.prevent="saveMaterialInfo">
      <el-form-item label="标题" required :error="editTitleError">
        <el-input
          v-model="editForm.title"
          maxlength="200"
          show-word-limit
          placeholder="输入标题"
          @input="editTitleError = ''"
        />
      </el-form-item>
      <el-form-item label="标签">
        <el-input v-model="editForm.tags" maxlength="255" placeholder="用逗号或顿号分隔，例如：期末复习、第三章" />
      </el-form-item>
      <el-form-item label="难度">
        <el-slider
          v-model="editForm.difficultyLevel"
          :min="1"
          :max="5"
          show-stops
          :marks="DIFFICULTY_LABELS"
          :format-tooltip="formatDifficulty"
          :format-value-text="formatDifficulty"
          aria-label="资料难度"
        />
      </el-form-item>
      <el-form-item label="说明（选填）">
        <el-input
          v-model="editForm.description"
          type="textarea"
          :rows="3"
          maxlength="500"
          show-word-limit
          placeholder="例如来源、版本或用途"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <div class="material-library-dialog__footer">
        <el-button @click="emit('update:modelValue', false)">取消</el-button>
        <el-button type="primary" :loading="savingInfo" @click="saveMaterialInfo">保存</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { updateMaterialApi, type MaterialPageItem } from '@/api/modules/material'
import { getErrorMessage } from '@/utils/errorMessage'
import { DIFFICULTY_LABELS, formatDifficulty } from '@/utils/labels'
import { getTags } from './materialHelpers'

const props = defineProps<{
  modelValue: boolean
  material: MaterialPageItem | null
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  saved: [payload: { id: number; title: string; tags: string; difficultyLevel: number; description: string }]
}>()

const savingInfo = ref(false)
const editTitleError = ref('')
const editForm = reactive({
  title: '',
  tags: '',
  difficultyLevel: 3,
  description: ''
})

watch(
  [() => props.modelValue, () => props.material],
  ([visible, row]) => {
    if (!visible || !row) return
    editForm.title = row.title
    editForm.tags = getTags(row.tags).join('、')
    editForm.difficultyLevel = row.difficultyLevel || 3
    editForm.description = row.description || ''
    editTitleError.value = ''
  },
  { immediate: true }
)

const saveMaterialInfo = async () => {
  const id = props.material?.id
  if (!id || savingInfo.value) return
  const title = editForm.title.trim()
  if (!title) {
    editTitleError.value = '标题不能为空'
    return
  }
  const payload = {
    title,
    tags: editForm.tags.trim(),
    difficultyLevel: editForm.difficultyLevel,
    description: editForm.description.trim()
  }
  savingInfo.value = true
  try {
    await updateMaterialApi(id, payload)
    ElMessage.success('资料信息已更新')
    emit('update:modelValue', false)
    emit('saved', { id, ...payload })
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '没有保存成功，请稍后重试。'))
  } finally {
    savingInfo.value = false
  }
}
</script>

<style scoped>
.material-library-dialog__footer {
  display: flex;
  justify-content: flex-end;
  flex-wrap: wrap;
  gap: 10px;
}
.material-library-dialog__footer .el-button {
  margin: 0;
}
</style>
