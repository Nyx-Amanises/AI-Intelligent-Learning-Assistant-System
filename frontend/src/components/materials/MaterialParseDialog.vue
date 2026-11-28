<template>
  <el-dialog
    :model-value="modelValue"
    :title="target?.parseStatus === 'SUCCESS' ? '重新解析' : '解析资料'"
    width="min(540px, calc(100vw - 32px))"
    :close-on-click-modal="!parsing"
    :close-on-press-escape="!parsing"
    :show-close="!parsing"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <p class="material-parse__target">{{ target?.title || '当前资料' }}</p>
    <p class="material-parse__desc">按下面的参数把原文切成片段。调整参数后，可以在检索评测里比较效果。</p>
    <el-form label-position="top">
      <el-form-item label="每段最多字符数（200–4000）">
        <el-input-number v-model="parseForm.chunkSize" :min="200" :max="4000" :step="100" :disabled="parsing" />
      </el-form-item>
      <el-form-item label="相邻两段重叠的字符数（最多 500，且小于每段字符数）">
        <el-input-number
          v-model="parseForm.chunkOverlap"
          :min="0"
          :max="Math.min(500, parseForm.chunkSize - 1)"
          :step="20"
          :disabled="parsing"
        />
      </el-form-item>
    </el-form>
    <p v-if="target?.parseStatus === 'SUCCESS'" class="material-parse__warning">
      重新解析会替换原有片段并清除向量，之后需要重新生成向量。检索评测里按片段编号标注的样本需要重新核对，已有的评测记录不受影响。
    </p>
    <template #footer>
      <el-button :disabled="parsing" @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="parsing" @click="confirmParse">开始解析</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { parseMaterialApi, type MaterialPageItem } from '@/api/modules/material'
import { getErrorMessage } from '@/utils/errorMessage'

const props = defineProps<{
  modelValue: boolean
  target: MaterialPageItem | null
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  finished: [id: number]
  'busy-change': [id: number | null]
}>()

const parsing = ref(false)
const parseForm = reactive({ chunkSize: 900, chunkOverlap: 140 })

watch(
  [() => props.modelValue, () => props.target],
  ([visible, row]) => {
    if (!visible || !row) return
    parseForm.chunkSize = row.chunkSize || 900
    parseForm.chunkOverlap = row.chunkOverlap ?? 140
  },
  { immediate: true }
)

const confirmParse = async () => {
  if (!props.target || parsing.value) return
  if (
    !Number.isInteger(parseForm.chunkSize) ||
    !Number.isInteger(parseForm.chunkOverlap) ||
    parseForm.chunkSize < 200 ||
    parseForm.chunkSize > 4000 ||
    parseForm.chunkOverlap < 0 ||
    parseForm.chunkOverlap > 500 ||
    parseForm.chunkOverlap >= parseForm.chunkSize
  ) {
    ElMessage.warning('请检查分段参数：重叠字符数要小于每段字符数')
    return
  }
  const id = props.target.id
  parsing.value = true
  emit('busy-change', id)
  try {
    await parseMaterialApi(id, { ...parseForm })
    ElMessage.success('解析完成')
    emit('update:modelValue', false)
    emit('finished', id)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '解析没有完成，请稍后重试。'))
    emit('finished', id)
  } finally {
    parsing.value = false
    emit('busy-change', null)
  }
}
</script>

<style scoped>
.material-parse__target {
  margin: 0;
  color: var(--text);
  font-size: 15px;
  font-weight: 600;
  overflow-wrap: anywhere;
}
.material-parse__desc {
  margin: 4px 0 18px;
  color: var(--muted);
  font-size: 13px;
}
.material-parse__warning {
  margin: 4px 0 0;
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  background: var(--accent-soft);
  color: var(--text-secondary);
  font-size: 13px;
}
</style>
