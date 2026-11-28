<template>
  <el-dialog
    v-model="visible"
    class="material-library-modal"
    title="导入网页链接"
    width="min(580px, calc(100vw - 32px))"
    :close-on-click-modal="!importing"
    :close-on-press-escape="!importing"
    :show-close="!importing"
    destroy-on-close
  >
    <el-form label-position="top" :disabled="importing">
      <el-form-item label="公开网页链接（支持课程博客、技术文档、Markdown 原文 URL）" required>
        <el-input v-model="form.url" placeholder="https://example.com/article" maxlength="1000" aria-label="网页链接" />
      </el-form-item>
      <el-form-item label="资料标题（选填，留空自动提取网页标题）">
        <el-input v-model="form.title" maxlength="200" show-word-limit placeholder="例如：操作系统虚拟内存精讲" />
      </el-form-item>
      <div class="url-import-grid">
        <el-form-item label="标签（选填）">
          <el-input v-model="form.tags" maxlength="255" placeholder="例如：操作系统, 复习" />
        </el-form-item>
        <el-form-item label="难度">
          <el-select v-model="form.difficultyLevel" style="width: 100%">
            <el-option v-for="level in 5" :key="level" :label="formatDifficulty(level)" :value="level" />
          </el-select>
        </el-form-item>
      </div>
      <p class="url-import-note">
        服务端会自动抓取正文、去除导航与脚本并完成智能分块，导入后可直接生成总结、闪卡与练习题。
      </p>
    </el-form>
    <template #footer>
      <div class="url-import-footer">
        <el-button :disabled="importing" @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="importing" @click="submit">抓取并导入</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { importUrlMaterialApi } from '@/api/modules/material'
import { getErrorMessage } from '@/utils/errorMessage'
import { formatDifficulty } from '@/utils/labels'

const props = defineProps<{
  modelValue: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  imported: [materialId: number]
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const importing = ref(false)
const form = reactive({
  url: '',
  title: '',
  tags: '',
  difficultyLevel: 3
})

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      form.url = ''
      form.title = ''
      form.tags = ''
      form.difficultyLevel = 3
    }
  }
)

const submit = async () => {
  const rawUrl = form.url.trim()
  if (!/^https?:\/\/\S+$/i.test(rawUrl)) {
    ElMessage.warning('请输入完整的 http:// 或 https:// 网页链接')
    return
  }
  importing.value = true
  try {
    const res = await importUrlMaterialApi({
      url: rawUrl,
      title: form.title.trim() || undefined,
      tags: form.tags.trim() || undefined,
      difficultyLevel: form.difficultyLevel
    })
    ElMessage.success('网页正文已抓取并导入资料库')
    visible.value = false
    emit('imported', Number(res.data.data))
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '网页导入失败，请确认链接可公开访问'))
  } finally {
    importing.value = false
  }
}
</script>

<style scoped>
.url-import-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.4fr) minmax(0, 0.8fr);
  gap: 0 12px;
}
.url-import-note {
  margin: 0;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--bg);
  color: var(--muted);
  font-size: 12px;
  line-height: 1.7;
}
.url-import-footer {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}
@media (max-width: 640px) {
  .url-import-grid {
    grid-template-columns: 1fr;
  }
}
</style>
