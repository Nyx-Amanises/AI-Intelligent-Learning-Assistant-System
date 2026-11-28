<template>
  <el-dialog
    :model-value="modelValue"
    class="material-library-modal"
    title="粘贴文本"
    width="min(720px, calc(100vw - 32px))"
    top="6vh"
    destroy-on-close
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-form label-position="top" class="material-library-form">
      <el-form-item label="标题" required>
        <el-input v-model="form.title" maxlength="100" placeholder="例如：数据库系统原理 第三章事务管理" />
      </el-form-item>
      <div class="material-library-form__grid">
        <el-form-item label="格式">
          <el-select v-model="form.materialType" class="material-library-form__full">
            <el-option label="纯文本" value="TEXT" />
            <el-option label="Markdown" value="MARKDOWN" />
          </el-select>
        </el-form-item>
        <el-form-item label="标签">
          <el-input v-model="form.tags" placeholder="用逗号或顿号分隔，例如：数据库、期末复习" />
        </el-form-item>
      </div>
      <el-form-item label="难度">
        <el-slider
          v-model="form.difficultyLevel"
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
          v-model="form.description"
          type="textarea"
          :rows="2"
          maxlength="500"
          show-word-limit
          placeholder="例如来源、版本或用途"
        />
      </el-form-item>
      <el-form-item label="内容" required>
        <el-input
          v-model="form.contentText"
          type="textarea"
          :rows="8"
          maxlength="10000"
          show-word-limit
          placeholder="粘贴课堂笔记、知识点整理或教材摘录"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <div class="material-library-dialog__footer">
        <el-button @click="emit('update:modelValue', false)">取消</el-button>
        <el-button type="primary" :loading="creating" @click="createMaterial">保存</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { createTextMaterialApi } from '@/api/modules/material'
import { getErrorMessage } from '@/utils/errorMessage'
import { DIFFICULTY_LABELS, formatDifficulty } from '@/utils/labels'

defineProps<{
  modelValue: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  created: []
}>()

const creating = ref(false)
const form = reactive({
  title: '',
  materialType: 'TEXT',
  difficultyLevel: 3,
  tags: '',
  description: '',
  contentText: ''
})

const resetForm = () => {
  form.title = ''
  form.materialType = 'TEXT'
  form.difficultyLevel = 3
  form.tags = ''
  form.description = ''
  form.contentText = ''
}

const createMaterial = async () => {
  if (!form.title.trim() || !form.contentText.trim()) {
    ElMessage.warning('请填写标题和内容')
    return
  }
  creating.value = true
  try {
    await createTextMaterialApi({
      ...form,
      title: form.title.trim(),
      tags: form.tags.trim(),
      description: form.description.trim(),
      contentText: form.contentText.trim()
    })
    ElMessage.success('资料已保存')
    resetForm()
    emit('update:modelValue', false)
    emit('created')
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '资料没有保存成功，请稍后重试。'))
  } finally {
    creating.value = false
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
@media (max-width: 640px) {
  .material-library-form__grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
