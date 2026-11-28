<template>
  <el-dialog
    v-model="visible"
    title="生成 AI 个性化学习计划"
    width="min(620px, calc(100vw - 32px))"
    destroy-on-close
    :close-on-click-modal="!generating"
    :close-on-press-escape="!generating"
    :show-close="!generating"
  >
    <el-form label-position="top" :disabled="generating">
      <el-form-item label="目标课程 / 学习资料">
        <el-select
          v-model="form.materialId"
          clearable
          filterable
          placeholder="选择一份已解析资料（自动提取章节大纲与薄弱知识点）"
          style="width: 100%"
        >
          <el-option v-for="item in materials" :key="item.id" :label="item.title" :value="item.id" />
        </el-select>
      </el-form-item>

      <div class="plan-dialog-grid">
        <el-form-item label="目标考试 / 截止日期" required>
          <el-input v-model="form.targetExamDate" type="date" :min="todayDate" aria-label="目标考试日期" />
        </el-form-item>
        <el-form-item label="每日目标时长（分钟）" required>
          <el-input-number v-model="form.dailyMinutes" :min="20" :max="360" :step="10" style="width: 100%" />
        </el-form-item>
      </div>

      <el-form-item label="计划名称（选填）">
        <el-input v-model="form.title" maxlength="160" show-word-limit placeholder="留空则根据资料与考试日期自动命名" />
      </el-form-item>

      <el-form-item label="个人备考目标（选填）">
        <el-input
          v-model="form.goalDescription"
          type="textarea"
          :rows="2"
          maxlength="500"
          show-word-limit
          placeholder="例如：期末考试目标 85 分以上，重点巩固树与图算法"
        />
      </el-form-item>

      <el-form-item label="额外重点攻克知识点（选填，逗号分隔）">
        <el-input
          v-model="form.focusPointsText"
          maxlength="300"
          placeholder="留空时系统也会自动结合知识掌握度中的薄弱知识点排期"
        />
      </el-form-item>

      <p class="plan-dialog-hint">
        系统会自动整合所选资料的章节大纲、薄弱知识点、历史错题与近 30 天正确率，拆解成按周/按天任务（读章节 →
        复盘错题/闪卡 → 专项小测），并与首页学习日历联动打卡。
      </p>
    </el-form>

    <template #footer>
      <el-button :disabled="generating" @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="generating" @click="submit">生成学习计划</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { MaterialPageItem } from '@/api/modules/material'
import { generateStudyPlanApi, type StudyPlanDetail } from '@/api/modules/studyPlan'
import { getErrorMessage } from '@/utils/errorMessage'
import { localIsoDate, parseFocusKnowledgePoints } from './studyPlanHelpers'

const props = defineProps<{
  modelValue: boolean
  materials: MaterialPageItem[]
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  generated: [detail: StudyPlanDetail]
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const todayDate = computed(() => localIsoDate(0))
const generating = ref(false)
const form = reactive({
  materialId: undefined as number | undefined,
  targetExamDate: localIsoDate(13),
  dailyMinutes: 60,
  title: '',
  goalDescription: '',
  focusPointsText: ''
})

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      form.targetExamDate = localIsoDate(13)
      form.dailyMinutes = 60
      form.title = ''
      form.goalDescription = ''
      form.focusPointsText = ''
      if (!form.materialId && props.materials.length === 1) {
        form.materialId = props.materials[0].id
      }
    }
  }
)

const submit = async () => {
  if (!form.targetExamDate) {
    ElMessage.warning('请选择目标考试或截止日期')
    return
  }
  if (form.targetExamDate < todayDate.value) {
    ElMessage.warning('目标考试日期不能早于今天')
    return
  }
  generating.value = true
  try {
    const focusKnowledgePoints = parseFocusKnowledgePoints(form.focusPointsText)
    const res = await generateStudyPlanApi({
      materialId: form.materialId,
      targetExamDate: form.targetExamDate,
      dailyMinutes: form.dailyMinutes,
      title: form.title.trim() || undefined,
      goalDescription: form.goalDescription.trim() || undefined,
      focusKnowledgePoints: focusKnowledgePoints.length ? focusKnowledgePoints : undefined
    })
    ElMessage.success('个性化学习计划已生成，可立即开始今日打卡')
    visible.value = false
    emit('generated', res.data.data)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '生成学习计划失败，请稍后重试'))
  } finally {
    generating.value = false
  }
}
</script>

<style scoped>
.plan-dialog-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 12px;
}
.plan-dialog-hint {
  margin: 0;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--bg);
  color: var(--muted);
  font-size: 12px;
  line-height: 1.7;
}
@media (max-width: 640px) {
  .plan-dialog-grid {
    grid-template-columns: 1fr;
  }
}
</style>
