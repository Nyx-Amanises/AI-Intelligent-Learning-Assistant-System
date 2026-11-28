<template>
  <el-dialog v-model="visible" title="新建记忆闪卡" width="min(580px, calc(100vw - 32px))" destroy-on-close>
    <el-form label-position="top">
      <el-form-item label="卡片正面（问题 / 概念提示）" required>
        <el-input
          v-model="form.frontText"
          type="textarea"
          :rows="3"
          maxlength="1000"
          show-word-limit
          placeholder="例如：SM-2 算法中的难易度系数 EF 如何根据记忆反馈动态调整？"
        />
      </el-form-item>
      <el-form-item label="卡片背面（答案 / 要点解析）" required>
        <el-input
          v-model="form.backText"
          type="textarea"
          :rows="5"
          maxlength="4000"
          show-word-limit
          placeholder="写下准确答案、推导步骤或记忆口诀"
        />
      </el-form-item>
      <div class="review-dialog-grid">
        <el-form-item label="关联资料（选填）">
          <el-select v-model="form.materialId" clearable filterable placeholder="选择资料" style="width: 100%">
            <el-option v-for="item in materials" :key="item.id" :label="item.title" :value="item.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="知识点标签（选填）">
          <el-input v-model="form.knowledgePoint" maxlength="120" placeholder="例如：动态规划 / 操作系统" />
        </el-form-item>
      </div>
      <el-form-item label="记忆提示（选填）">
        <el-input v-model="form.hintText" maxlength="500" placeholder="翻面前可见的一句线索或易错提醒" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button :disabled="submitting" @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">保存闪卡</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { MaterialPageItem } from '@/api/modules/material'
import { createReviewCardApi, type ReviewCardItem } from '@/api/modules/review'
import { getErrorMessage } from '@/utils/errorMessage'

const props = defineProps<{
  modelValue: boolean
  materials: MaterialPageItem[]
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  created: [card: ReviewCardItem]
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const submitting = ref(false)
const form = reactive({
  frontText: '',
  backText: '',
  hintText: '',
  materialId: undefined as number | undefined,
  knowledgePoint: ''
})

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      form.frontText = ''
      form.backText = ''
      form.hintText = ''
      form.materialId = undefined
      form.knowledgePoint = ''
    }
  }
)

const submit = async () => {
  if (!form.frontText.trim()) {
    ElMessage.warning('请填写卡片正面问题')
    return
  }
  if (!form.backText.trim()) {
    ElMessage.warning('请填写卡片背面答案')
    return
  }
  submitting.value = true
  try {
    const res = await createReviewCardApi({
      frontText: form.frontText.trim(),
      backText: form.backText.trim(),
      hintText: form.hintText.trim() || undefined,
      materialId: form.materialId,
      knowledgePoint: form.knowledgePoint.trim() || undefined
    })
    ElMessage.success('记忆闪卡已加入复习队列')
    visible.value = false
    emit('created', res.data.data)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '创建闪卡失败'))
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.review-dialog-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 12px;
}
@media (max-width: 640px) {
  .review-dialog-grid {
    grid-template-columns: 1fr;
  }
}
</style>
