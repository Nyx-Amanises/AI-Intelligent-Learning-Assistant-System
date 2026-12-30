<template>
  <section class="learning-page summary-view" aria-labelledby="summary-view-title">
    <header class="page-header">
      <div class="page-title-row">
        <PageBackButton />
        <div>
          <h1 id="summary-view-title" class="page-title">学习总结</h1>
          <p class="page-desc">把资料整理成总结、考试重点或提纲，阅读时可以随时对照原文。</p>
        </div>
      </div>
      <div class="toolbar toolbar--flush">
        <el-button type="primary" @click="openGenerateDialog"><AppIcon name="plus" :size="16" />生成总结</el-button>
      </div>
    </header>

    <div class="workspace-panel">
      <div class="workspace-toolbar workspace-toolbar--filter">
        <div
          id="summary-list-filters"
          class="filter-bar mobile-filter-bar"
          :class="{ 'is-expanded': mobileFiltersOpen }"
          role="search"
          aria-label="筛选总结"
        >
          <el-input
            v-model="keyword"
            clearable
            placeholder="搜索资料名称或总结内容"
            aria-label="搜索资料名称或总结内容"
          >
            <template #prefix><AppIcon name="search" :size="16" /></template>
          </el-input>
          <MobileFilterToggle v-model="mobileFiltersOpen" :count="mobileFilterCount" controls="summary-list-filters" />
          <el-select
            v-model="filterMaterialId"
            class="mobile-filter-detail"
            clearable
            filterable
            placeholder="全部资料"
            aria-label="按资料筛选"
            :loading="materialsLoading"
          >
            <el-option v-for="item in materials" :key="item.id" :label="item.title" :value="item.id" />
          </el-select>
          <el-select
            v-model="filterSummaryType"
            class="mobile-filter-detail"
            clearable
            placeholder="全部类型"
            aria-label="按类型筛选"
          >
            <el-option v-for="mode in summaryModes" :key="mode.value" :label="mode.title" :value="mode.value" />
          </el-select>
          <el-button v-if="hasActiveFilters" class="mobile-filter-detail" text @click="resetFilters"
            >清除筛选</el-button
          >
        </div>
        <el-button text :loading="historyLoading" aria-label="刷新总结列表" @click="loadSummaryHistory()">
          <AppIcon v-if="!historyLoading" name="refresh" :size="16" /><span class="workspace-toolbar__refresh-label"
            >刷新</span
          >
        </el-button>
      </div>

      <p v-if="taskStatusText" class="workspace-progress" role="status">
        <span class="workspace-progress__spinner" aria-hidden="true" />{{ taskStatusText }}
        <el-button
          v-if="currentTask && canCancelAiTask(currentTask)"
          size="small"
          :disabled="cancellingId !== null"
          :loading="cancellingId === currentTask.id"
          @click="cancelGeneration(currentTask.id, 'SUMMARY')"
        >取消任务</el-button>
      </p>
      <div v-if="historyLoading" class="record-list" role="status" aria-label="正在加载总结">
        <div v-for="i in 4" :key="i" class="list-row record-row record-row--loading" aria-hidden="true">
          <span class="skeleton record-row__sk-lead" />
          <div class="record-row__main">
            <span class="skeleton record-row__sk-title" />
            <span class="skeleton record-row__sk-meta" />
            <span class="skeleton summary-row__sk-excerpt" />
          </div>
          <span class="skeleton record-row__sk-actions" />
        </div>
      </div>
      <EmptyState v-else-if="loadError" variant="error" title="总结列表没有加载出来" :description="loadError">
        <el-button type="primary" @click="loadSummaryHistory()">重新加载</el-button>
      </EmptyState>
      <EmptyState
        v-else-if="!pagedSummaryHistory.length && filteredMaterialHasNoSummary"
        icon="summary"
        title="这份资料还没有总结"
        description="生成一份总结，把重点先理一遍。"
      >
        <el-button type="primary" @click="openGenerateDialog">生成总结</el-button>
        <el-button @click="resetFilters">查看全部总结</el-button>
      </EmptyState>
      <EmptyState
        v-else-if="!pagedSummaryHistory.length && summaryHistory.length"
        icon="search"
        title="没有找到匹配的总结"
        description="换个关键词，或者清除筛选条件再看看。"
      >
        <el-button @click="resetFilters">清除筛选</el-button>
      </EmptyState>
      <EmptyState
        v-else-if="!pagedSummaryHistory.length"
        icon="summary"
        title="还没有学习总结"
        :description="
          materials.length
            ? '选一份已解析的资料，生成总结、考试重点或提纲。'
            : '先在资料库上传一份资料，解析完成后就能生成总结。'
        "
      >
        <el-button v-if="materials.length" type="primary" @click="openGenerateDialog">生成总结</el-button>
        <el-button v-else type="primary" @click="router.push('/materials')">去资料库</el-button>
      </EmptyState>
      <ul v-else class="record-list">
        <li v-for="item in pagedSummaryHistory" :key="item.recordId" class="list-row record-row summary-row">
          <span
            class="summary-row__icon"
            :class="'summary-row__icon--' + summaryTypeIcon(item.summaryType).tone"
            aria-hidden="true"
          >
            <AppIcon :name="summaryTypeIcon(item.summaryType).icon" :size="18" />
          </span>
          <div class="record-row__main">
            <h2 class="record-row__title">
              <button v-if="isSummaryReady(item)" type="button" @click="openSummaryDialog(item)">
                {{ item.materialTitle || '未命名资料' }}
              </button>
              <span v-else>{{ item.materialTitle || '未命名资料' }}</span>
              <StatusPill
                v-if="!isSummaryReady(item)"
                :tone="statusTone(getSummaryStatus(item))"
                :label="formatSummaryStatus(getSummaryStatus(item))"
              />
              <GenerationModeBadge v-else-if="item.generationMode === 'MOCK'" :mode="item.generationMode" />
            </h2>
            <p class="summary-row__excerpt">{{ buildCardExcerpt(item) }}</p>
            <p class="record-row__meta">
              <span>{{ formatSummaryType(item.summaryType) }}</span>
              <time :datetime="item.createdAt" :title="formatDateTime(item.createdAt)">{{
                formatRelativeDay(item.createdAt)
              }}</time>
              <span v-if="isSummaryReady(item) && item.sourceSegments?.length"
                >引用 {{ item.sourceSegments.length }} 处原文</span
              >
            </p>
          </div>
          <div class="record-row__actions" role="group" :aria-label="`${item.materialTitle || '这份总结'}的操作`">
            <el-button v-if="isSummaryReady(item)" size="small" @click="openSummaryDialog(item)">阅读</el-button>
            <el-button v-else-if="getSummaryStatus(item) === 'FAILED'" size="small" @click="router.push('/ai-tasks')"
              >查看原因</el-button
            >
            <el-button
              v-if="getSummaryStatus(item) === 'GENERATING' && item.taskId && !(taskStatusText && item.taskId === currentTask?.id)"
              size="small"
              :disabled="cancellingId !== null"
              :loading="cancellingId === item.taskId"
              @click="cancelGeneration(item.taskId, 'SUMMARY')"
            >取消任务</el-button>
            <el-button size="small" text @click="previewMaterial(item)">原文</el-button>
            <el-button
              size="small"
              text
              :disabled="getSummaryStatus(item) === 'GENERATING'"
              @click="quickGenerateForMaterial(item.materialId)"
              >重新生成</el-button
            >
            <SummaryActions
              v-if="getSummaryStatus(item) !== 'GENERATING'"
              :title="item.materialTitle"
              :ready="isSummaryReady(item)"
              :disabled="summaryBusy || !item.recordId"
              @action="summaryAction(item, $event)"
            />
          </div>
        </li>
      </ul>

      <footer v-if="!historyLoading && !loadError && filteredSummaryHistory.length" class="workspace-pagination">
        <span class="workspace-pagination__meta">{{
          hasActiveFilters
            ? `找到 ${filteredSummaryHistory.length} 份总结`
            : `共 ${filteredSummaryHistory.length} 份总结`
        }}</span>
        <el-pagination
          v-model:current-page="pagination.current"
          v-model:page-size="pagination.size"
          :page-sizes="[10, 20, 50]"
          :pager-count="5"
          layout="sizes, prev, pager, next"
          :total="filteredSummaryHistory.length"
        />
      </footer>
    </div>

    <el-dialog
      v-model="generateDialogVisible"
      title="生成总结"
      width="min(680px, calc(100vw - 32px))"
      destroy-on-close
      class="summary-dialog"
    >
      <EmptyState
        v-if="!materialsLoading && !materialsError && !materials.length"
        variant="compact"
        icon="folder"
        title="还没有可用的资料"
        description="资料上传并解析完成后，才能生成总结。"
      >
        <el-button type="primary" @click="router.push('/materials')">去资料库</el-button>
      </EmptyState>
      <el-form v-else label-position="top">
        <p v-if="materialsError" class="summary-form-note summary-form-note--error" role="alert">
          资料列表没有加载出来：{{ materialsError }}
          <el-button link type="primary" :loading="materialsLoading" @click="loadMaterials">重试</el-button>
        </p>
        <el-form-item label="资料">
          <el-select
            v-model="materialId"
            filterable
            style="width: 100%"
            placeholder="选择一份已解析的资料"
            :loading="materialsLoading"
          >
            <el-option
              v-for="item in materials"
              :key="item.id"
              :label="item.title + ' · ' + formatCharacters(item.totalCharacters)"
              :value="item.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="类型">
          <el-radio-group v-model="summaryType" class="summary-mode-options">
            <el-radio v-for="mode in summaryModes" :key="mode.value" :value="mode.value" border>
              <strong>{{ mode.title }}</strong
              ><span>{{ mode.description }}</span>
            </el-radio>
          </el-radio-group>
        </el-form-item>
        <p class="summary-form-note">
          {{ generateStrategyHint }}
        </p>
      </el-form>
      <template #footer>
        <el-button @click="generateDialogVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="generating"
          :disabled="!materialId || !materials.length"
          @click="generateSummary"
          >开始生成</el-button
        >
      </template>
    </el-dialog>

    <el-dialog
      v-model="summaryDialogVisible"
      :before-close="beforeReaderClose"
      :title="activeSummary?.materialTitle || '学习总结'"
      :width="summaryFullscreen ? '100vw' : 'min(900px, calc(100vw - 32px))'"
      :fullscreen="summaryFullscreen"
      :top="summaryFullscreen ? '0' : '5vh'"
      :close-on-click-modal="false"
      :show-close="false"
      destroy-on-close
      class="summary-dialog summary-reader"
      :class="{ 'summary-reader--fullscreen': summaryFullscreen }"
      @closed="summaryFullscreen = false"
    >
      <template #header="{ titleId, titleClass }">
        <div class="summary-reader__header-bar">
          <div class="summary-reader__header-main">
            <p class="summary-reader__eyebrow">
              <span>{{ formatSummaryType(activeSummary?.summaryType) }}</span>
              <span>{{ formatDateTime(activeSummary?.createdAt) }}</span>
              <GenerationModeBadge :mode="activeSummary?.generationMode" />
            </p>
            <h2 :id="titleId" :class="[titleClass, 'dialog-title', 'summary-reader__title']">
              {{ activeSummary?.materialTitle || '学习总结' }}
            </h2>
          </div>
          <div class="summary-reader__window-actions">
            <button
              type="button"
              class="summary-reader__window-btn"
              :aria-label="summaryFullscreen ? '缩小窗口' : '放大窗口'"
              :title="summaryFullscreen ? '还原窗口' : '放大全屏阅读'"
              @click="summaryFullscreen = !summaryFullscreen"
            >
              <svg
                v-if="summaryFullscreen"
                width="17"
                height="17"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="1.9"
                stroke-linecap="round"
                stroke-linejoin="round"
                aria-hidden="true"
              >
                <path d="M8 3v3a2 2 0 0 1-2 2H3" />
                <path d="M21 8h-3a2 2 0 0 1-2-2V3" />
                <path d="M3 16h3a2 2 0 0 1 2 2v3" />
                <path d="M16 21v-3a2 2 0 0 1 2-2h3" />
              </svg>
              <svg
                v-else
                width="17"
                height="17"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="1.9"
                stroke-linecap="round"
                stroke-linejoin="round"
                aria-hidden="true"
              >
                <path d="M8 3H5a2 2 0 0 0-2 2v3" />
                <path d="M21 8V5a2 2 0 0 0-2-2h-3" />
                <path d="M3 16v3a2 2 0 0 0 2 2h3" />
                <path d="M16 21h3a2 2 0 0 0 2-2v-3" />
              </svg>
            </button>
            <button
              type="button"
              class="summary-reader__window-btn"
              aria-label="关闭总结阅读"
              title="关闭"
              :disabled="summaryBusy"
              @click="beforeReaderClose(() => summaryDialogVisible = false)"
            >
              <AppIcon name="close" :size="18" />
            </button>
          </div>
        </div>
      </template>
      <div v-if="editing" class="summary-editor">
        <p>编辑 Markdown 正文。已保存的笔记和任务历史会保留原内容。</p>
        <el-input
          v-model="summaryDraft"
          aria-label="总结正文"
          type="textarea"
          :rows="16"
          :disabled="summaryBusy"
          :maxlength="200000"
          show-word-limit
        />
      </div>
      <article
        v-else
        class="summary-reader__body"
        :data-ai-source-title="activeSummary?.materialTitle || '学习总结'"
        :data-ai-source-id="activeSummary?.materialId ? String(activeSummary.materialId) : undefined"
        data-ai-source-type="material"
      >
        <p v-if="activeSummary?.generationMode === 'MOCK'" class="summary-reader__mock">
          这份总结由演示模式生成，只用来体验流程，内容不一定准确。
        </p>
        <LearningNoteContent :text="activeSummary?.summaryText" />
      </article>
      <details v-if="!editing" class="summary-sources">
        <summary>
          引用的原文 <span>{{ activeSummary?.sourceSegments?.length || 0 }} 处</span>
        </summary>
        <SourceSegmentList :segments="activeSummary?.sourceSegments" empty-text="这份总结没有记录引用的原文。" />
      </details>
      <template #footer>
        <template v-if="editing">
          <el-button :disabled="summaryBusy" @click="cancelEditing">取消编辑</el-button>
          <el-button
            type="primary"
            :loading="summaryBusy"
            :disabled="!summaryDraft.trim() || !dirty"
            @click="saveSummary"
          >保存修改</el-button>
        </template>
        <div v-else class="summary-reader__footer">
          <SummaryActions
            v-if="activeSummary?.recordId"
            :title="activeSummary.materialTitle"
            :ready="true"
            :disabled="summaryBusy"
            @action="summaryAction(activeSummary, $event)"
          />
          <el-button @click="previewMaterial(activeSummary)">查看原文</el-button>
          <el-button type="primary" @click="goQuiz(activeSummary?.materialId)">根据这份资料出题</el-button>
        </div>
      </template>
    </el-dialog>

    <SummaryPrint ref="summaryPrint" />

    <el-dialog
      v-model="previewDialogVisible"
      title="原文"
      width="min(900px, calc(100vw - 32px))"
      top="5vh"
      destroy-on-close
      class="summary-dialog"
    >
      <template #header="{ titleId, titleClass }">
        <h2 :id="titleId" :class="[titleClass, 'dialog-title']">
          {{ selectedMaterialDetail?.title || previewTitle || '原文' }}
        </h2>
        <div v-if="selectedMaterialDetail" class="dialog-subtitle">
          原文 · {{ formatCharacters(selectedMaterialDetail.totalCharacters) }}
        </div>
      </template>
      <div v-if="detailLoading" class="state-block" role="status">正在打开原文…</div>
      <EmptyState v-else-if="detailError" variant="error" title="原文没有加载出来" :description="detailError">
        <el-button @click="loadMaterialDetail(previewMaterialId)">重试</el-button>
      </EmptyState>
      <template v-else-if="selectedMaterialDetail">
        <div v-if="selectedMaterialDetail.segments?.length">
          <article
            v-for="segment in selectedMaterialDetail.segments.slice(0, PREVIEW_SEGMENT_LIMIT)"
            :key="segment.id"
            class="summary-preview__segment"
          >
            <div class="summary-preview__meta">{{ formatSegmentMeta(segment) }}</div>
            <h3 v-if="segment.sectionTitle">{{ segment.sectionTitle }}</h3>
            <p>{{ segment.contentText }}</p>
          </article>
          <p v-if="selectedMaterialDetail.segments.length > PREVIEW_SEGMENT_LIMIT" class="summary-form-note">
            这里只显示前 {{ PREVIEW_SEGMENT_LIMIT }} 段，完整原文可以在资料库里阅读。
          </p>
        </div>
        <div v-else class="state-block empty">这份资料还没有可以阅读的原文。</div>
      </template>
      <template #footer>
        <el-button @click="previewDialogVisible = false">关闭</el-button>
        <el-button
          v-if="selectedMaterialDetail"
          type="primary"
          @click="router.push({ path: '/materials', query: { materialId: String(selectedMaterialDetail.id) } })"
          >在资料库中打开</el-button
        >
      </template>
    </el-dialog>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { confirmDanger } from '@/utils/confirm'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { deleteSummaryApi, updateSummaryApi } from '@/api/modules/summary'
import { downloadMarkdownFile } from '@/utils/exportMarkdown'
import SummaryActions from '@/components/summary/SummaryActions.vue'
import SummaryPrint from '@/components/summary/SummaryPrint.vue'
import { getAllSummaryHistoryApi, submitSummaryTaskApi, type AiTaskDetail } from '@/api/modules/ai'
import { getMaterialDetailApi, type MaterialPageItem } from '@/api/modules/material'
import { canCancelAiTask, isAiTaskSuccess, isAiTaskTerminal, parseAiTaskResult } from '@/utils/aiTask'
import { useGenerationCancellation } from '@/composables/useGenerationCancellation'
import { getErrorMessage } from '@/utils/errorMessage'
import {
  buildExcerpt,
  formatCharacters,
  formatDateTime,
  formatRelativeDay,
  formatSegmentMeta,
  type SourceSegmentLike
} from '@/utils/format'
import { formatSummaryStatus, formatSummaryType, statusTone } from '@/utils/labels'
import { useAssistantContext } from '@/composables/useAssistantContext'
import { useLatestRequest } from '@/composables/useLatestRequest'
import { useParsedMaterials } from '@/composables/useParsedMaterials'
import { usePolling } from '@/composables/usePolling'
import AppIcon from '@/components/AppIcon.vue'
import PageBackButton from '@/components/layout/PageBackButton.vue'
import MobileFilterToggle from '@/components/MobileFilterToggle.vue'
import EmptyState from '@/components/EmptyState.vue'
import GenerationModeBadge from '@/components/GenerationModeBadge.vue'
import LearningNoteContent from '@/components/LearningNoteContent.vue'
import SourceSegmentList from '@/components/SourceSegmentList.vue'
import StatusPill from '@/components/StatusPill.vue'
import type { GenerationMode } from '@/utils/generationMode'

/** 总结历史列表项（/ai/summary-history）。 */
interface SummaryHistoryItem {
  recordId: number
  taskId?: number
  materialId: number
  materialTitle?: string
  summaryType?: string
  generationMode?: GenerationMode
  summaryText?: string
  status?: string
  createdAt?: string
  sourceSegments?: SourceSegmentLike[]
}

/** 总结任务成功后 resultJson 里的内容，字段与历史项一致。 */
type SummaryTaskResult = Partial<SummaryHistoryItem>

interface MaterialSegment {
  id: number
  segmentNo?: number
  pageNo?: number
  sectionTitle?: string
  contentText?: string
}

interface MaterialDetail extends MaterialPageItem {
  segments?: MaterialSegment[]
}

const KEYWORD_DEBOUNCE_MS = 300
const PREVIEW_SEGMENT_LIMIT = 8

const route = useRoute()
const router = useRouter()
const assistantContext = useAssistantContext()
const { materials, loading: materialsLoading, error: materialsError, load: loadMaterials } = useParsedMaterials()

const summaryModes = [
  { value: 'STANDARD', title: '标准总结', description: '提炼核心概念和主要结论' },
  { value: 'EXAM', title: '考试重点', description: '整理复习重点和易错点' },
  { value: 'OUTLINE', title: '结构提纲', description: '按章节层级列出要点' }
]

/** 列表左侧的类型图标：标准总结、考试重点、结构提纲各用一种颜色。 */
const SUMMARY_TYPE_ICONS: Record<string, { icon: string; tone: string }> = {
  STANDARD: { icon: 'summary', tone: 'brand' },
  EXAM: { icon: 'target', tone: 'accent' },
  OUTLINE: { icon: 'list', tone: 'blue' }
}
const summaryTypeIcon = (type?: string) =>
  SUMMARY_TYPE_ICONS[String(type || '').toUpperCase()] || SUMMARY_TYPE_ICONS.STANDARD

const materialId = ref<number>()
const summaryType = ref('STANDARD')
const filterMaterialId = ref<number>()
const filterSummaryType = ref('')
const mobileFiltersOpen = ref(false)
const mobileFilterCount = computed(() => [filterMaterialId.value, filterSummaryType.value].filter(Boolean).length)
const keyword = ref('')
const debouncedKeyword = ref('')
const selectedMaterialDetail = ref<MaterialDetail | null>(null)
const summaryHistory = ref<SummaryHistoryItem[]>([])
const activeSummary = ref<SummaryHistoryItem | null>(null)
const summaryDialogVisible = ref(false)
const summaryPrint = ref<InstanceType<typeof SummaryPrint>>()
const editing = ref(false)
const summaryDraft = ref('')
const summaryBusy = ref(false)
const dirty = computed(() => editing.value && summaryDraft.value !== (activeSummary.value?.summaryText || ''))
const summaryFullscreen = ref(false)
const previewDialogVisible = ref(false)
const generateDialogVisible = ref(false)
const detailLoading = ref(false)
const detailError = ref('')
const previewMaterialId = ref(0)
const previewTitle = ref('')
const generating = ref(false)
const historyLoading = ref(false)
const loadError = ref('')
const currentTask = ref<AiTaskDetail | null>(null)
const { cancelGeneration, cancellingId, waitForGeneration } = useGenerationCancellation((task) => {
  if (task.taskType !== 'SUMMARY') return
  if (currentTask.value?.id === task.id) currentTask.value = task
  void loadSummaryHistory(true)
})
let viewDisposed = false
let keywordTimer: number | undefined
const pagination = reactive({
  current: 1,
  size: 10
})

const getSummaryStatus = (item?: SummaryHistoryItem | null) =>
  String(item?.status || (item?.summaryText ? 'SUCCESS' : '')).toUpperCase()
const isSummaryReady = (item?: SummaryHistoryItem | null) => getSummaryStatus(item) === 'SUCCESS'

const CARD_HINTS: Record<string, string> = {
  GENERATING: '正在生成，完成后就可以阅读。',
  FAILED: '这次没有生成成功，可以在任务中心查看原因，或者重新生成。',
  CANCELLED: '这次生成已取消，可以重新生成。'
}
const buildCardExcerpt = (item: SummaryHistoryItem) =>
  CARD_HINTS[getSummaryStatus(item)] || buildExcerpt(item.summaryText, 160)

const filteredSummaryHistory = computed(() => {
  const search = debouncedKeyword.value.trim().toLowerCase()
  return summaryHistory.value.filter((item) => {
    const matchesMaterial = !filterMaterialId.value || item.materialId === filterMaterialId.value
    const matchesType = !filterSummaryType.value || item.summaryType === filterSummaryType.value
    const matchesKeyword =
      !search || `${item.materialTitle || ''} ${item.summaryText || ''}`.toLowerCase().includes(search)
    return matchesMaterial && matchesType && matchesKeyword
  })
})

const hasActiveFilters = computed(() =>
  Boolean(keyword.value.trim() || filterMaterialId.value || filterSummaryType.value)
)

/** 只按资料筛选、且这份资料一份总结都没有（比如从资料库点“总结”进来）。 */
const filteredMaterialHasNoSummary = computed(
  () =>
    Boolean(filterMaterialId.value) &&
    !keyword.value.trim() &&
    !filterSummaryType.value &&
    !summaryHistory.value.some((item) => item.materialId === filterMaterialId.value)
)

const pagedSummaryHistory = computed(() => {
  const start = (pagination.current - 1) * pagination.size
  return filteredSummaryHistory.value.slice(start, start + pagination.size)
})
watch(() => filteredSummaryHistory.value.length, total => {
  pagination.current = Math.min(pagination.current, Math.max(1, Math.ceil(total / pagination.size)))
})

const hasGeneratingSummary = () => summaryHistory.value.some((item) => getSummaryStatus(item) === 'GENERATING')

/** 学习助手应关注的资料：优先正在查看的对话框，其次筛选条件、进行中的任务、列表首项。 */
const preferredAssistantMaterialId = computed(() => {
  if (summaryDialogVisible.value && activeSummary.value?.materialId) return activeSummary.value.materialId
  if (previewDialogVisible.value && selectedMaterialDetail.value?.id) return selectedMaterialDetail.value.id
  if (generateDialogVisible.value && materialId.value) return materialId.value
  if (filterMaterialId.value) return filterMaterialId.value
  if (currentTask.value?.bizId) return Number(currentTask.value.bizId)
  return (
    pagedSummaryHistory.value[0]?.materialId || filteredSummaryHistory.value[0]?.materialId || materials.value[0]?.id
  )
})

const selectedMaterialForGenerate = computed(() =>
  materials.value.find((item) => item.id === materialId.value)
)

const generateStrategyHint = computed(() => {
  const chars = Number(selectedMaterialForGenerate.value?.totalCharacters || 0)
  if (chars > 60000) {
    return `该资料篇幅较长（${formatCharacters(chars)}），系统将自动采用全书分部提炼 + 综合汇总模式覆盖各主要章节，预计需要 30～90 秒；离开页面也会在后台继续生成，进度可在任务中心查看。`
  }
  if (chars > 18000) {
    return `该资料篇幅中等（${formatCharacters(chars)}），系统将结合章节目录与全篇均匀采样生成总结，一般需要 20～45 秒；离开页面也会继续生成。`
  }
  if (chars > 0) {
    return `该资料篇幅适中（${formatCharacters(chars)}），系统将基于完整原文生成总结，一般需要 15～30 秒；留在这个页面生成好会自动打开。`
  }
  return '一般需要几十秒。留在这个页面，生成好会自动打开；离开页面也会继续生成，进度可以在任务中心查看。'
})

const taskStatusText = computed(() => {
  if (!generating.value || !currentTask.value || isAiTaskTerminal(currentTask.value.status)) return ''
  const materialLabel = materials.value.find((item) => item.id === currentTask.value?.bizId)?.title
  return `正在生成${materialLabel ? `“${materialLabel}”的` : ''}总结，完成后会自动打开。`
})

// 关键词做 300ms 防抖，避免每次击键都对所有总结正文做全文匹配。
watch(keyword, (value) => {
  window.clearTimeout(keywordTimer)
  keywordTimer = window.setTimeout(() => {
    debouncedKeyword.value = value
  }, KEYWORD_DEBOUNCE_MS)
})

watch([filterMaterialId, filterSummaryType, debouncedKeyword], () => {
  pagination.current = 1
})

// 只有真实存在的正整数 id 才会写入路由，数据尚未加载时会清掉过期的上下文。
watch(
  preferredAssistantMaterialId,
  (value) => {
    const id = Number(value)
    void assistantContext.sync({ materialId: Number.isInteger(id) && id > 0 ? id : undefined })
  },
  { immediate: true }
)

const historyRequest = useLatestRequest()

/** `silent` 为 true 时不显示骨架屏、不改动错误态，供轮询与后台刷新使用。 */
const loadSummaryHistory = async (silent = false) => {
  if (viewDisposed) return
  const requestId = historyRequest.begin()
  if (!silent) {
    historyLoading.value = true
    loadError.value = ''
  }
  try {
    const res = await getAllSummaryHistoryApi()
    if (viewDisposed || !historyRequest.isLatest(requestId)) return
    summaryHistory.value = res.data.data || []
    loadError.value = ''
    return true
  } catch (error) {
    if (!viewDisposed && historyRequest.isLatest(requestId) && !silent) {
      loadError.value = getErrorMessage(error, '请稍后重试。')
    }
  } finally {
    if (!viewDisposed && historyRequest.isLatest(requestId)) historyLoading.value = false
  }
}

usePolling(hasGeneratingSummary, async () => { await loadSummaryHistory(true) }, 3000)

const materialDetailRequest = useLatestRequest()

const loadMaterialDetail = async (id: number) => {
  if (!id) return
  const requestId = materialDetailRequest.begin()
  detailLoading.value = true
  detailError.value = ''
  selectedMaterialDetail.value = null
  try {
    const res = await getMaterialDetailApi(id)
    if (!materialDetailRequest.isLatest(requestId)) return
    selectedMaterialDetail.value = res.data.data
    if (!selectedMaterialDetail.value) detailError.value = '这份资料不存在或已经删除了。'
  } catch (error) {
    if (!materialDetailRequest.isLatest(requestId)) return
    detailError.value = getErrorMessage(error, '请稍后重试。')
  } finally {
    if (materialDetailRequest.isLatest(requestId)) detailLoading.value = false
  }
}

const resetFilters = () => {
  window.clearTimeout(keywordTimer)
  filterMaterialId.value = undefined
  filterSummaryType.value = ''
  keyword.value = ''
  debouncedKeyword.value = ''
  pagination.current = 1
}

const openGenerateDialog = () => {
  if (filterMaterialId.value && materials.value.some((item) => item.id === filterMaterialId.value)) {
    materialId.value = filterMaterialId.value
  } else if (!materialId.value && materials.value.length === 1) {
    materialId.value = materials.value[0].id
  }
  generateDialogVisible.value = true
}

const openSummaryDialog = (item: SummaryHistoryItem) => {
  if (!isSummaryReady(item) || editing.value || summaryBusy.value) return
  activeSummary.value = item
  summaryDialogVisible.value = true
}

const confirmDiscard = async () => {
  if (summaryBusy.value) return false
  if (!dirty.value) return true
  return confirmDanger('总结有未保存的修改，确定放弃吗？', {
    title: '放弃编辑', confirmText: '放弃修改', cancelText: '继续编辑'
  })
}

const cancelEditing = async () => {
  if (!(await confirmDiscard())) return false
  editing.value = false
  summaryDraft.value = ''
  return true
}

const beforeReaderClose = async (done: () => void) => {
  if (await cancelEditing()) done()
}
onBeforeRouteLeave(to => to.path === '/login' || confirmDiscard())

const protectSummaryDraft = (event: BeforeUnloadEvent) => {
  event.preventDefault()
  event.returnValue = true
}
watch(dirty, (changed, _, cleanup) => {
  if (!changed) return
  window.addEventListener('beforeunload', protectSummaryDraft)
  cleanup(() => window.removeEventListener('beforeunload', protectSummaryDraft))
})

const saveSummary = async () => {
  const current = activeSummary.value
  const text = summaryDraft.value
  if (!current?.recordId || !dirty.value || !text.trim() || summaryBusy.value) return
  summaryBusy.value = true
  try {
    await updateSummaryApi(current.recordId, current.summaryText || '', text)
    if (viewDisposed) return
    historyRequest.invalidate()
    historyLoading.value = false
    current.summaryText = text
    const row = summaryHistory.value.find(item => item.recordId === current.recordId)
    if (row) row.summaryText = text
    editing.value = false
    summaryDraft.value = ''
    ElMessage.success('总结已更新')
  } catch (error) {
    if (!viewDisposed) ElMessage.error(getErrorMessage(error, '保存失败，请重试'))
  } finally {
    summaryBusy.value = false
  }
}

const deleteSummary = async (item: SummaryHistoryItem) => {
  if (summaryBusy.value || !item.recordId || getSummaryStatus(item) === 'GENERATING') return
  summaryBusy.value = true
  try {
    const confirmed = await confirmDanger(
      `确定删除《${item.materialTitle || '未命名资料'}》的${formatSummaryType(item.summaryType)}吗？删除后无法恢复。原资料、笔记和任务历史会保留。`,
      { title: '删除总结', confirmText: '确认删除总结' }
    )
    if (!confirmed || viewDisposed) return
    await deleteSummaryApi(item.recordId)
    if (viewDisposed) return
    historyRequest.invalidate()
    historyLoading.value = false
    summaryHistory.value = summaryHistory.value.filter(row => row.recordId !== item.recordId)
    if (activeSummary.value?.recordId === item.recordId) {
      summaryDialogVisible.value = false
      activeSummary.value = null
    }
    ElMessage.success('已删除总结')
  } catch (error) {
    if (!viewDisposed) ElMessage.error(getErrorMessage(error, '删除失败，请重试'))
  } finally {
    summaryBusy.value = false
  }
}

const summaryAction = (item: SummaryHistoryItem | null, command: string) => {
  if (!item || summaryBusy.value || editing.value) return
  if (command === 'delete') return deleteSummary(item)
  if (!isSummaryReady(item)) return
  const title = `${item.materialTitle || '未命名资料'} - ${formatSummaryType(item.summaryType)}`
  const text = item.summaryText || ''
  if (command === 'edit') {
    openSummaryDialog(item)
    summaryDraft.value = text
    editing.value = true
  } else if (command === 'markdown') {
    const note = item.generationMode === 'MOCK' ? '> 演示模式生成，内容仅供体验。\n\n' : ''
    downloadMarkdownFile(title, `# ${title}\n\n${note}${text}\n`)
  } else if (command === 'print') {
    void summaryPrint.value?.print(title, text, item.generationMode === 'MOCK')
  }
}

/** 先打开对话框再加载，加载中和失败时都在对话框里显示状态。 */
const previewMaterial = (item?: SummaryHistoryItem | null) => {
  if (!item?.materialId) return
  previewMaterialId.value = item.materialId
  previewTitle.value = item.materialTitle || ''
  previewDialogVisible.value = true
  void loadMaterialDetail(item.materialId)
}

/** 读完总结直接去出题：题集页会选好这份资料并打开生成对话框。 */
const goQuiz = (id?: number) => {
  if (!id) return
  summaryDialogVisible.value = false
  void router.push({ path: '/quiz', query: { materialId: String(id), generate: '1' } })
}

const quickGenerateForMaterial = (id: number) => {
  materialId.value = id
  generateDialogVisible.value = true
}

const generateSummary = async () => {
  if (generating.value) return
  if (!materialId.value) {
    ElMessage.warning('请先选择资料')
    return
  }

  generating.value = true
  currentTask.value = null
  const generatingMaterialId = materialId.value
  try {
    const submitRes = await submitSummaryTaskApi(generatingMaterialId, {
      summaryType: summaryType.value,
      saveAsNote: true
    })
    const submittedTask = submitRes.data.data as AiTaskDetail
    if (viewDisposed) return
    currentTask.value = submittedTask
    generateDialogVisible.value = false
    ElMessage.success('已开始生成总结')
    // 后台刷新即可：保留用户当前的筛选条件，不闪骨架屏。
    await loadSummaryHistory(true)

    // 总结慢时持续等待，直到任务结束或用户离开本页；偶发网络错误会自动重试。
    if (viewDisposed || currentTask.value?.status === 'CANCELLED') return
    const finishedTask = await waitForGeneration(submittedTask.id, (task) => {
      currentTask.value = task
    })
    if (viewDisposed || !finishedTask || !isAiTaskTerminal(finishedTask.status)) return
    currentTask.value = finishedTask
    const refreshed = await loadSummaryHistory(true)
    if (viewDisposed) return
    if (finishedTask.status === 'CANCELLED') return
    if (!isAiTaskSuccess(finishedTask.status)) {
      throw new Error(finishedTask.errorMessage || '总结没有生成成功')
    }

    const taskResult = parseAiTaskResult<SummaryTaskResult>(finishedTask)
    // 另一页可能在任务完成后编辑或删除了这份总结，刷新成功时以当前列表为准。
    const created = taskResult?.recordId && refreshed
      ? summaryHistory.value.find(item => item.recordId === taskResult.recordId)
      : taskResult
    if (taskResult?.recordId && refreshed && !created) return
    if (created && !summaryDialogVisible.value && !summaryBusy.value) {
      openSummaryDialog({
        ...created,
        recordId: created.recordId ?? 0,
        materialId: created.materialId || generatingMaterialId,
        materialTitle: created.materialTitle || materials.value.find((item) => item.id === generatingMaterialId)?.title
      })
    }
    ElMessage.success(created?.generationMode === 'MOCK' ? '总结已生成（演示模式）' : '总结已生成')
  } catch (error) {
    if (!viewDisposed) {
      ElMessage.error(getErrorMessage(error, '总结没有生成成功，可以在任务中心查看原因。'))
      if (currentTask.value && !isAiTaskTerminal(currentTask.value.status)) await loadSummaryHistory(true)
    }
  } finally {
    generating.value = false
  }
}

onMounted(async () => {
  await Promise.all([loadMaterials(), loadSummaryHistory()])
  if (viewDisposed) return
  const queryId = Number(route.query.materialId)
  if (queryId) {
    filterMaterialId.value = queryId
    if (materials.value.some((item) => item.id === queryId)) {
      materialId.value = queryId
      if (route.query.generate === '1') generateDialogVisible.value = true
    }
  }
})

onUnmounted(() => {
  viewDisposed = true
  window.clearTimeout(keywordTimer)
})
</script>

<style scoped>
.summary-row__icon {
  display: grid;
  flex: 0 0 40px;
  place-items: center;
  height: 40px;
  border-radius: 11px;
  background: var(--brand-light);
  color: var(--brand);
}
.summary-row__icon--accent {
  background: var(--accent-soft);
  color: var(--accent);
}
.summary-row__icon--blue {
  background: var(--blue-soft);
  color: var(--blue);
}
.summary-row__excerpt {
  display: -webkit-box;
  margin: 2px 0 0;
  overflow: hidden;
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.75;
  overflow-wrap: anywhere;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
}
.summary-row__sk-excerpt {
  display: block;
  width: min(520px, 85%);
  height: 12px;
  margin-top: 10px;
}
.summary-mode-options {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  align-items: stretch;
  gap: 10px;
  width: 100%;
}
.summary-mode-options .el-radio.is-bordered {
  align-items: flex-start;
  height: auto;
  margin: 0;
  padding: 14px 12px;
  border-radius: var(--radius);
  white-space: normal;
}
.summary-mode-options .el-radio.is-bordered.is-checked {
  background: var(--brand-light);
}
.summary-mode-options :deep(.el-radio__input) {
  margin-top: 3px;
}
.summary-mode-options :deep(.el-radio__label) {
  min-width: 0;
  padding-left: 8px;
}
.summary-mode-options strong {
  display: block;
  color: var(--text);
  font-size: 14px;
  font-weight: 600;
}
.summary-mode-options span {
  display: block;
  margin-top: 4px;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.6;
}
.summary-form-note {
  margin: 4px 0 0;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.7;
}
.summary-form-note--error {
  margin: 0 0 16px;
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  background: var(--red-soft);
  color: var(--red);
}
.summary-reader__header-bar {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 14px;
}
.summary-reader__header-main {
  flex: 1;
  min-width: 0;
}
.summary-reader__window-actions {
  display: flex;
  flex: none;
  align-items: center;
  gap: 4px;
}
.summary-reader__window-btn {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  padding: 0;
  border: 0;
  border-radius: 9px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}
.summary-reader__window-btn:hover {
  background: var(--bg-secondary);
  color: var(--text);
}
.summary-reader__eyebrow {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 12px;
  margin: 0;
  color: var(--muted);
  font-size: 12px;
}
.summary-reader__eyebrow > span:first-child {
  color: var(--brand);
  font-weight: 600;
}
.summary-reader__title {
  margin-top: 6px;
  overflow-wrap: anywhere;
}
.summary-reader__body {
  padding: 4px 0 20px;
}
.summary-reader__footer {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 8px;
}
.summary-reader__footer > .el-dropdown {
  margin-right: auto;
}
.summary-reader__footer :deep(.el-button) {
  margin-left: 0;
}
.summary-editor p {
  margin: 0 0 12px;
  color: var(--muted);
}
.summary-editor :deep(textarea) {
  line-height: 1.7;
  font-size: 15px;
  padding: 12px 14px 28px;
}
:global(.summary-reader--fullscreen .el-dialog__body) {
  max-width: 900px;
  margin-inline: auto;
  width: 100%;
}
.summary-reader__mock {
  margin: 0 0 16px;
  padding: 10px 12px;
  border-radius: var(--radius-sm);
  background: var(--accent-soft);
  color: var(--text-secondary);
  font-size: 13px;
}
.summary-sources {
  padding-top: 16px;
  border-top: 1px solid var(--line);
}
.summary-sources summary {
  padding-bottom: 12px;
  color: var(--text);
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
}
.summary-sources summary span {
  margin-left: 4px;
  color: var(--muted);
  font-size: 12px;
  font-weight: 400;
}
.summary-preview__segment {
  padding: 16px 0;
  border-top: 1px solid var(--line);
}
.summary-preview__segment:first-child {
  padding-top: 0;
  border-top: 0;
}
.summary-preview__meta {
  color: var(--muted);
  font-size: 12px;
}
.summary-preview__segment h3 {
  margin: 4px 0 6px;
  color: var(--text);
  font-size: 15px;
  font-weight: 600;
}
.summary-preview__segment p {
  margin: 4px 0 0;
  color: var(--text-secondary);
  font-size: 14px;
  line-height: 1.9;
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}
@media (max-width: 760px) {
  .summary-mode-options {
    grid-template-columns: minmax(0, 1fr);
  }
  .summary-dialog .dialog-title {
    font-size: 24px;
    line-height: 1.5;
  }
  .summary-reader__title {
    margin-top: 12px;
  }
  .summary-reader__body {
    padding-block: 8px 24px;
  }
  .summary-reader__body :deep(.learning-note) {
    font-size: 16px;
    line-height: 1.85;
  }
  .summary-reader__body :deep(h2.learning-note__heading) {
    font-size: 23px;
  }
  .summary-reader__body :deep(h3.learning-note__heading) {
    font-size: 20px;
  }
  .summary-reader__body :deep(h4.learning-note__heading),
  .summary-reader__body :deep(h5.learning-note__heading),
  .summary-reader__body :deep(h6.learning-note__heading) {
    font-size: 18px;
  }
  .summary-reader__body :deep(.learning-note__quote) {
    padding: 8px 0 8px 16px;
    border-radius: 0;
    background: transparent;
  }
  .summary-sources summary {
    min-height: 48px;
    padding-block: 8px 16px;
    font-size: 20px;
  }
  .summary-sources :deep(.source-segment-list) {
    gap: 0;
  }
  .summary-sources :deep(.source-segment) {
    padding: 20px 0;
    border: 0;
    border-bottom: 1px solid var(--line);
    border-radius: 0;
    background: transparent;
  }
  .summary-sources :deep(.source-segment__title) {
    font-size: 18px;
  }
  .summary-sources :deep(.source-segment__body),
  .summary-preview__segment p {
    font-size: 16px;
    line-height: 1.85;
  }
  .summary-preview__segment {
    padding-block: 24px;
  }
  .summary-preview__segment h3 {
    margin-block: 8px 12px;
    font-size: 20px;
    line-height: 1.6;
  }
}
@media (min-width: 761px) {
  .summary-view {
    max-width: none;
  }
  .summary-view > .page-header .page-desc {
    display: none;
  }
  .summary-view > .workspace-panel {
    overflow: visible;
    border: 0;
    border-radius: 0;
    background: transparent;
  }
  .summary-view .workspace-toolbar {
    margin-bottom: 16px;
    padding: 12px 16px;
    border: 1px solid var(--line);
    border-radius: 16px;
    background: var(--panel);
  }
  .summary-view .record-list {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(420px, 1fr));
    gap: 16px;
  }
  .summary-view .record-row {
    --record-lead: 40px;
    display: grid;
    grid-template-columns: var(--record-lead) minmax(0, 1fr);
    grid-template-rows: minmax(0, 1fr) auto;
    gap: 14px;
    min-width: 0;
    padding: 18px;
    border: 1px solid var(--line);
    border-radius: 18px;
    background: var(--panel);
  }
  .summary-view .record-row:hover {
    border-color: var(--line-strong);
  }
  .summary-view .record-row__main {
    grid-column: 2;
  }
  .summary-view .record-row__title {
    align-items: flex-start;
    flex-wrap: wrap;
    gap: 6px;
    font-size: 16px;
  }
  .summary-view .record-row__title > :first-child {
    display: -webkit-box;
    flex: 1 1 100%;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: 2;
    white-space: normal;
    overflow-wrap: anywhere;
  }
  .summary-view .record-row__meta {
    margin-top: 8px;
    row-gap: 6px;
  }
  .summary-view .record-row__actions {
    grid-column: 1 / -1;
    align-self: end;
    justify-content: flex-start;
    flex-wrap: wrap;
    gap: 6px;
    min-width: 0;
    padding: 12px 0 0;
    border-top: 1px solid var(--line);
  }
  .summary-view .record-row__actions > .el-dropdown {
    margin-left: auto;
  }
  .summary-view .record-row__actions > .el-button,
  .summary-view .record-row__actions :deep(.icon-menu-button) {
    min-height: 44px;
    border-radius: 11px;
  }
  .summary-view .record-row__sk-actions {
    grid-column: 1 / -1;
    width: 160px;
    margin-top: 12px;
  }
  .summary-view .workspace-pagination {
    padding: 18px 0 0;
    border: 0;
  }
  .summary-view .workspace-progress {
    margin-bottom: 16px;
    border: 0;
    border-radius: 12px;
  }

  .summary-row__excerpt {
    margin-top: 8px;
    -webkit-line-clamp: 2;
    line-height: 1.7;
  }
}
@media (min-width: 761px) and (max-width: 980px) {
  .summary-view .record-list {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
