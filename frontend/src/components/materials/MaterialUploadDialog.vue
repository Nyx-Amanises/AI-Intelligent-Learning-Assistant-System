<template>
  <el-dialog
    :model-value="modelValue"
    class="material-library-modal"
    title="上传资料"
    width="min(560px, calc(100vw - 32px))"
    :close-on-click-modal="!uploading"
    :close-on-press-escape="!uploading"
    :show-close="!uploading"
    :before-close="closeDialog"
    destroy-on-close
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div class="material-library-upload">
      <el-upload
        drag
        :show-file-list="false"
        :http-request="uploadMaterial"
        :before-upload="beforeUpload"
        :disabled="uploading"
        accept=".pdf,.docx,.txt"
      >
        <span class="material-library-upload__icon"><AppIcon name="upload" :size="24" /></span>
        <strong>{{
          uploading ? '正在上传…' : isMobileViewport ? '选择学习资料' : '把文件拖到这里，或点击选择'
        }}</strong>
        <span>支持 PDF、Word（.docx）和 TXT</span>
        <span v-if="uploading" class="material-upload-spinner" role="status" aria-label="上传中"></span>
      </el-upload>
      <p class="material-library-upload__note">扫描版 PDF 里没有可以复制的文字，需要先做 OCR 识别再上传。</p>
    </div>
    <template #footer>
      <div class="material-library-dialog__footer">
        <el-button :disabled="uploading" @click="closeDialog()">{{
          uploading ? '正在上传…' : returnToHome ? '返回首页' : '取消'
        }}</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { UploadRequestOptions } from 'element-plus'
import AppIcon from '@/components/AppIcon.vue'
import { uploadMaterialApi } from '@/api/modules/material'
import { getErrorMessage } from '@/utils/errorMessage'

defineProps<{
  modelValue: boolean
  isMobileViewport: boolean
  returnToHome: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  uploaded: [materialId: number]
  'closed-by-user': []
}>()

const uploading = ref(false)

const beforeUpload = (file: File) => {
  if (uploading.value) return false
  if (!/\.(pdf|docx|txt)$/i.test(file.name)) {
    ElMessage.warning('请选择 PDF、Word（.docx）或 TXT 文件')
    return false
  }
  return true
}

const uploadMaterial = async (options: UploadRequestOptions) => {
  uploading.value = true
  try {
    const response = await uploadMaterialApi(options.file as File)
    emit('update:modelValue', false)
    options.onSuccess?.({})
    emit('uploaded', Number(response.data.data))
  } catch (error) {
    options.onError?.(error as Parameters<UploadRequestOptions['onError']>[0])
    ElMessage.error(getErrorMessage(error, '上传失败，请稍后重试。'))
  } finally {
    uploading.value = false
  }
}

const closeDialog = (done?: () => void) => {
  if (uploading.value) return
  if (done) done()
  else emit('update:modelValue', false)
  emit('closed-by-user')
}
</script>

<style scoped>
.material-upload-spinner {
  display: inline-block;
  flex: 0 0 auto;
  width: 18px;
  height: 18px;
  margin-top: 16px;
  border: 2px solid var(--line);
  border-top-color: var(--brand);
  border-radius: 50%;
  animation: zx-spin 0.8s linear infinite;
}
.material-library-upload :deep(.el-upload),
.material-library-upload :deep(.el-upload-dragger) {
  display: block;
  width: 100%;
}
.material-library-upload :deep(.el-upload-dragger) {
  padding: 36px 20px 32px;
  border: 1px dashed color-mix(in srgb, var(--brand) 35%, var(--line-strong));
  border-radius: var(--radius-lg);
  background: color-mix(in srgb, var(--brand) 3%, var(--panel));
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease;
}
.material-library-upload :deep(.el-upload-dragger:hover),
.material-library-upload :deep(.el-upload-dragger.is-dragover) {
  border-color: var(--brand);
  background: var(--brand-light);
}
.material-library-upload__icon {
  display: grid;
  place-items: center;
  width: 48px;
  height: 48px;
  margin: 0 auto 14px;
  border-radius: 14px;
  background: var(--brand-soft);
  color: var(--brand);
}
.material-library-upload strong {
  display: block;
  color: var(--text);
  font-size: 15px;
  font-weight: 600;
}
.material-library-upload strong + span {
  display: block;
  margin-top: 6px;
  color: var(--muted);
  font-size: 13px;
}
.material-library-upload__note {
  margin: 12px 2px 0;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.7;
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
@media (max-width: 760px) {
  .material-library-upload__note {
    display: none;
  }
}
</style>
