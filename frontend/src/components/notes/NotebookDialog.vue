<template>
  <el-dialog
    v-model="notebookDialogVisible"
    :title="editingNotebook ? '重命名知识库' : '新建知识库'"
    width="min(440px, calc(100vw - 32px))"
    class="notebook-dialog"
    :close-on-click-modal="!savingNotebook"
    :close-on-press-escape="!savingNotebook"
    :show-close="!savingNotebook"
    destroy-on-close
    @closed="notebookFormError = ''"
  >
    <el-form label-position="top" @submit.prevent="saveNotebook">
      <el-form-item label="名称" required :error="notebookFormError">
        <el-input
          v-model="notebookForm.name"
          maxlength="60"
          show-word-limit
          placeholder="例如：高数复习"
          :disabled="savingNotebook"
          @keyup.enter="saveNotebook"
        />
      </el-form-item>
      <el-form-item label="主题色">
        <div class="notebook-colors" role="group" aria-label="知识库颜色">
          <button
            v-for="color in NOTEBOOK_COLORS"
            :key="color.value"
            type="button"
            :style="{ '--notebook-color': color.hex }"
            :aria-label="color.label"
            :aria-pressed="notebookForm.color === color.value"
            :disabled="savingNotebook"
            @click="notebookForm.color = color.value"
          >
            <span /><AppIcon v-if="notebookForm.color === color.value" name="check" :size="16" />
          </button>
        </div>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button :disabled="savingNotebook" @click="notebookDialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="savingNotebook" @click="saveNotebook">保存</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { createNotebookApi, updateNotebookApi, type NoteNotebook } from '@/api/modules/note'
import AppIcon from '@/components/AppIcon.vue'
import { getErrorMessage } from '@/utils/errorMessage'
import { NOTEBOOK_COLORS, notebookColor } from './noteLibraryPresentation'

const props = defineProps<{ onSaved: () => Promise<void> }>()
const notebookDialogVisible = ref(false)
const editingNotebook = ref<NoteNotebook | null>(null)
const savingNotebook = ref(false)
const notebookFormError = ref('')
const notebookForm = reactive({ name: '', color: NOTEBOOK_COLORS[0]!.value })

function open(book?: NoteNotebook) {
  editingNotebook.value = book || null
  notebookForm.name = book?.name || ''
  notebookForm.color = notebookColor(book?.color).value
  notebookFormError.value = ''
  notebookDialogVisible.value = true
}

async function saveNotebook() {
  if (savingNotebook.value) return
  const name = notebookForm.name.trim()
  if (!name) {
    notebookFormError.value = '请输入知识库名称'
    return
  }
  if (name.length > 60) {
    notebookFormError.value = '知识库名称最多 60 个字符'
    return
  }
  savingNotebook.value = true
  notebookFormError.value = ''
  try {
    const payload = { name, color: notebookForm.color }
    if (editingNotebook.value) await updateNotebookApi(editingNotebook.value.id, payload)
    else await createNotebookApi(payload)
    notebookDialogVisible.value = false
    await props.onSaved()
  } catch (error) {
    notebookFormError.value = getErrorMessage(error, '知识库没有保存，请重试')
  } finally {
    savingNotebook.value = false
  }
}

defineExpose({ open })
</script>

<style scoped>
.notebook-colors {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.notebook-colors button {
  position: relative;
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  padding: 0;
  border: 1px solid transparent;
  border-radius: 50%;
  background: transparent;
  color: var(--text);
  cursor: pointer;
}

.notebook-colors button[aria-pressed='true'] {
  border-color: var(--notebook-color);
}

.notebook-colors button > span {
  position: absolute;
  inset: 5px;
  border-radius: 50%;
  background: color-mix(in srgb, var(--notebook-color) 24%, var(--panel));
}

.notebook-colors button :deep(.app-icon) {
  z-index: 1;
}
</style>
