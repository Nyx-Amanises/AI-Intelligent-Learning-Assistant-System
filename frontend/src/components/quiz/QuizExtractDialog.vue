<template>
  <el-dialog
    v-model="visible"
    title="提取习题集为在线题集"
    width="min(680px, calc(100vw - 32px))"
    destroy-on-close
    class="quiz-extract-dialog quiz-dialog"
    top="6vh"
    :close-on-click-modal="!generating"
    :close-on-press-escape="!generating"
    :show-close="!generating"
  >
    <EmptyState
      v-if="!materialsLoading && !materialsError && !materials.length"
      variant="compact"
      icon="folder"
      title="还没有可用的资料"
      description="资料上传并解析完成后，才能提取原题。"
    >
      <el-button type="primary" @click="router.push('/materials')">去资料库</el-button>
    </EmptyState>
    <el-form v-else label-position="top" :disabled="generating">
      <p class="quiz-inline-note" role="note">
        忠实提取习题集中的原题题干、选项与答案；若原卷未附答案则由 AI 补全解析，提取后可直接在线作答并自动归入错题本。
      </p>
      <p v-if="materialsError" class="quiz-inline-note quiz-inline-note--error" role="alert">
        资料列表没有加载出来：{{ materialsError }}
        <el-button link type="primary" :loading="materialsLoading" @click="emit('reload-materials')">重试</el-button>
      </p>
      <el-form-item label="资料">
        <el-select
          v-model="form.materialId"
          filterable
          style="width: 100%"
          placeholder="选择一份已解析的习题集资料"
          aria-label="选择习题集资料"
          :loading="materialsLoading"
        >
          <el-option v-for="item in materials" :key="item.id" :label="item.title" :value="item.id" />
        </el-select>
      </el-form-item>
      <el-form-item label="提取范围">
        <el-radio-group v-model="form.scope" aria-label="提取范围">
          <el-radio-button value="MATERIAL">整份资料</el-radio-button>
          <el-radio-button value="CHAPTER">按章节</el-radio-button>
          <el-radio-button value="PAGE_RANGE" :disabled="!hasPageNumbers">按页码</el-radio-button>
        </el-radio-group>
      </el-form-item>
      <p v-if="pageCoverage && (hasPageNumbers || form.scope !== 'PAGE_RANGE')" class="quiz-scope-help" role="status">
        {{ pageCoverage }}
      </p>
      <p
        v-if="scopeMetaError && form.scope !== 'CHAPTER' && form.scope !== 'PAGE_RANGE'"
        class="quiz-scope-help quiz-inline-note--error"
        role="alert"
      >
        {{ scopeMetaError }}
        <el-button link type="primary" @click="loadScopeMetadata">重新加载</el-button>
      </p>
      <div v-if="form.scope === 'CHAPTER'" class="quiz-knowledge-scope">
        <el-form-item label="选择章节">
          <el-select
            v-model="form.chapterTitles"
            multiple
            filterable
            :reserve-keyword="false"
            :multiple-limit="MAX_CHAPTER_TITLES"
            :loading="scopeMetaLoading"
            :disabled="!form.materialId"
            placeholder="选择 1 到 5 个章节"
            aria-label="选择章节"
            style="width: 100%"
          >
            <el-option
              v-for="chapter in scopeMetadata?.chapters || []"
              :key="chapter.title"
              :label="formatChapterOption(chapter)"
              :value="chapter.title"
            />
          </el-select>
        </el-form-item>
        <p class="quiz-scope-help">
          最多选择 {{ MAX_CHAPTER_TITLES }} 个章节，适合按章节提取原题。
        </p>
        <p v-if="scopeMetaError" class="quiz-scope-help quiz-inline-note--error" role="alert">
          {{ scopeMetaError }}
          <el-button link type="primary" :loading="scopeMetaLoading" @click="loadScopeMetadata">重新加载</el-button>
        </p>
        <p
          v-else-if="form.materialId && !scopeMetaLoading && !(scopeMetadata?.chapters?.length)"
          class="quiz-scope-help"
        >
          该资料暂未识别出章节目录，可切换为{{ hasPageNumbers ? '「按页码」或' : '' }}「整份资料」提取。
        </p>
        <p v-if="scopeError" class="quiz-scope-help quiz-inline-note--error" role="alert">
          {{ scopeError }}
        </p>
      </div>
      <div v-if="form.scope === 'PAGE_RANGE'" class="quiz-knowledge-scope">
        <div class="quiz-page-range-row">
          <el-form-item label="起始页">
            <el-input-number
              v-model="form.startPage"
              :min="1"
              :disabled="!form.materialId || !hasPageNumbers"
              placeholder="如 1"
              aria-label="起始页码"
            />
          </el-form-item>
          <span class="quiz-page-range-sep">至</span>
          <el-form-item label="结束页">
            <el-input-number
              v-model="form.endPage"
              :min="1"
              :disabled="!form.materialId || !hasPageNumbers"
              placeholder="如 30"
              aria-label="结束页码"
            />
          </el-form-item>
        </div>
        <p v-if="scopeMetaLoading" class="quiz-scope-help" role="status">正在读取资料页码…</p>
        <p v-else-if="scopeError" class="quiz-scope-help quiz-inline-note--error" role="alert">
          {{ scopeError }}
          <el-button v-if="scopeMetaError" link type="primary" @click="loadScopeMetadata">重新加载</el-button>
        </p>
      </div>
      <el-form-item label="题集名称">
        <el-input v-model="form.questionSetTitle" maxlength="200" show-word-limit placeholder="给这次练习起个名字" />
      </el-form-item>
      <el-form-item label="最多提取题数">
        <el-input-number
          v-model="form.extractQuestionCount"
          :min="1"
          :max="MAX_QUESTION_COUNT"
          aria-label="最多提取题数"
        />
      </el-form-item>
      <p class="quiz-scope-help quiz-extract-count-help">
        将自动识别原卷中的单选、多选、判断、填空与简答题，最多提取 {{ form.extractQuestionCount }} 道（上限 {{ MAX_QUESTION_COUNT }} 道）。公共习题集首次提取后会自动共享模板，后续导入秒级完成。
      </p>
      <el-alert
        v-if="!isQuestionCountValid"
        :title="`题目数量要在 1 到 ${MAX_QUESTION_COUNT} 道之间。`"
        type="warning"
        :closable="false"
        show-icon
        class="quiz-notice"
      />
      <el-form-item label="单独参考答案资料（选填）" style="margin-top: 12px">
        <el-select
          v-model="form.answerMaterialId"
          clearable
          filterable
          style="width: 100%"
          placeholder="若试题与答案分在两个文件，可在此选择对应的答案资料自动配对"
          aria-label="单独参考答案资料"
        >
          <el-option
            v-for="item in answerMaterialOptions"
            :key="item.id"
            :label="item.title"
            :value="item.id"
          />
        </el-select>
        <p class="quiz-scope-help">
          不选时会自动检测习题集文末的“参考答案 / 答案解析”区域并逐题配对；无答案时由 AI 求解补全。
        </p>
      </el-form-item>
      <el-checkbox v-model="form.forceReextract" style="margin-bottom: 10px">
        跳过共享模板缓存，强制重新提取
      </el-checkbox>
      <details class="quiz-advanced">
        <summary>更多设置</summary>
        <el-form-item label="模型（选填）">
          <el-input
            v-model="form.modelName"
            :placeholder="aiConfig.defaultModel ? '不填就用默认模型 ' + aiConfig.defaultModel : '不填就用默认模型'"
          />
        </el-form-item>
        <el-button v-if="userStore.isAdmin" link type="primary" @click="router.push('/ai-config')">
          去 AI 配置
        </el-button>
      </details>
      <p v-if="aiConfigError" class="quiz-inline-note quiz-inline-note--error">
        AI 配置没有读取到：{{ aiConfigError }}
        <el-button link type="primary" :loading="aiConfigLoading" @click="emit('reload-ai-config')">重试</el-button>
      </p>
      <p v-else-if="aiConfig.mockMode" class="quiz-inline-note">
        现在是演示模式，提取结果只用来体验流程。<el-button
          v-if="userStore.isAdmin"
          link
          type="primary"
          @click="router.push('/ai-config')"
          >去配置模型</el-button
        ><span v-else>如需切换真实模型，请联系管理员配置。</span>
      </p>
      <el-alert
        v-else-if="!aiConfig.enabled"
        :title="
          userStore.isAdmin ? 'AI 功能已关闭，在 AI 配置里打开后才能提取原题。' : 'AI 功能当前已关闭，请联系管理员开启。'
        "
        type="warning"
        :closable="false"
        show-icon
      />
    </el-form>
    <template #footer>
      <el-button :disabled="generating" @click="visible = false">取消</el-button>
      <el-button
        class="quiz-generate-button"
        type="primary"
        :loading="generating"
        :disabled="!hasSelectedMaterial || !isQuestionCountValid || Boolean(scopeError)"
        @click="handleSubmit"
      >
        提取最多 {{ totalQuestionCount }} 道原题
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'
import type { AiConfigResponse } from '@/api/modules/ai'
import type { MaterialPageItem } from '@/api/modules/material'
import EmptyState from '@/components/EmptyState.vue'
import { useUserStore } from '@/stores/user'
import {
  buildDefaultQuestionSetTitle,
  MAX_CHAPTER_TITLES,
  MAX_QUESTION_COUNT,
  validateKnowledgeScope,
  type QuizExtractFormState,
  type QuizExtractSubmission
} from './quizHelpers'
import { useQuizScopeMetadata } from './useQuizScopeMetadata'

const props = defineProps<{
  modelValue: boolean
  generating: boolean
  materials: MaterialPageItem[]
  materialsLoading: boolean
  materialsError: string
  aiConfig: Pick<AiConfigResponse, 'enabled' | 'mockMode' | 'defaultModel'>
  aiConfigLoading: boolean
  aiConfigError: string
}>()

const form = defineModel<QuizExtractFormState>('form', { required: true })

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  'reload-materials': []
  'reload-ai-config': []
  submit: [payload: QuizExtractSubmission]
}>()

const router = useRouter()
const userStore = useUserStore()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const lastAutoQuestionSetTitle = ref('')

const {
  scopeMetadata,
  scopeMetaLoading,
  scopeMetaError,
  hasPageNumbers,
  pageCoverage,
  loadScopeMetadata,
  formatChapterOption
} = useQuizScopeMetadata(() => form.value.materialId)

const totalQuestionCount = computed(() => Number(form.value.extractQuestionCount || 0))
const isQuestionCountValid = computed(
  () => totalQuestionCount.value >= 1 && totalQuestionCount.value <= MAX_QUESTION_COUNT
)
const hasSelectedMaterial = computed(() => props.materials.some((item) => item.id === form.value.materialId))
const answerMaterialOptions = computed(() =>
  props.materials.filter((item) => item.id !== form.value.materialId)
)

const scopeError = computed(() => {
  if (form.value.scope === 'PAGE_RANGE') {
    if (!form.value.materialId) return '请先选择一份资料。'
    if (scopeMetaLoading.value) return '正在读取资料页码…'
    if (scopeMetaError.value) return scopeMetaError.value
  }
  return validateKnowledgeScope(form.value.scope, [], totalQuestionCount.value, {
    chapterTitles: form.value.chapterTitles,
    startPage: form.value.startPage,
    endPage: form.value.endPage,
    extractMode: true,
    hasPageNumbers: hasPageNumbers.value,
    minPageNo: scopeMetadata.value?.minPageNo,
    maxPageNo: scopeMetadata.value?.maxPageNo,
    availablePageNumbers: scopeMetadata.value?.availablePageNumbers
  })
})

const syncDefaultQuestionSetTitle = () => {
  const material = form.value.materialId ? props.materials.find((item) => item.id === form.value.materialId) : undefined
  const nextAutoTitle = buildDefaultQuestionSetTitle(material?.title, form.value.scope, [], {
    chapterTitles: form.value.chapterTitles,
    startPage: form.value.startPage,
    endPage: form.value.endPage,
    extractMode: true
  })
  if (!form.value.questionSetTitle.trim() || form.value.questionSetTitle === lastAutoQuestionSetTitle.value) {
    form.value.questionSetTitle = nextAutoTitle
  }
  lastAutoQuestionSetTitle.value = nextAutoTitle
}

watch(
  () => form.value.materialId,
  (id, previousId) => {
    if (previousId !== undefined) {
      form.value.chapterTitles = []
      form.value.startPage = undefined
      form.value.endPage = undefined
      if (form.value.answerMaterialId === id) {
        form.value.answerMaterialId = undefined
      }
    }
    if (id || previousId) syncDefaultQuestionSetTitle()
  },
  { immediate: true }
)

watch(
  [
    () => form.value.scope,
    () => form.value.chapterTitles.join('\u0000'),
    () => form.value.startPage,
    () => form.value.endPage
  ],
  () => syncDefaultQuestionSetTitle()
)

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      syncDefaultQuestionSetTitle()
      if (props.aiConfigError && !props.aiConfigLoading) emit('reload-ai-config')
    }
  }
)

const handleSubmit = () => {
  if (props.generating) return
  if (!form.value.materialId || !hasSelectedMaterial.value) {
    ElMessage.warning('请先选择资料')
    return
  }
  if (scopeError.value) {
    ElMessage.warning(scopeError.value)
    return
  }
  if (totalQuestionCount.value <= 0) {
    ElMessage.warning('请设置要提取的最大题数')
    return
  }
  if (totalQuestionCount.value > MAX_QUESTION_COUNT) {
    ElMessage.warning(`一次最多提取 ${MAX_QUESTION_COUNT} 道题`)
    return
  }
  emit('submit', {
    materialId: form.value.materialId,
    title: form.value.questionSetTitle.trim() || undefined,
    modelName: form.value.modelName.trim() || undefined,
    questionCount: totalQuestionCount.value,
    scope: form.value.scope,
    chapterTitles: [...form.value.chapterTitles],
    startPage: form.value.startPage,
    endPage: form.value.endPage,
    answerMaterialId: form.value.answerMaterialId,
    forceReextract: form.value.forceReextract ? true : undefined
  })
}

defineExpose({
  syncDefaultQuestionSetTitle
})
</script>

<style scoped src="./quiz-dialog.css"></style>
<style scoped>
.quiz-extract-count-help {
  margin: -8px 0 12px;
}
</style>
