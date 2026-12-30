<template>
  <section
    class="learning-page material-library"
    :aria-labelledby="showContentHub && isMobileViewport ? undefined : 'material-library-title'"
    :aria-label="showContentHub && isMobileViewport ? '我的内容' : undefined"
  >
    <header v-show="!showContentHub || !isMobileViewport" class="page-header">
      <div class="page-title-row">
        <PageBackButton v-if="!showContentHub && (isMobileViewport || Boolean(route.query.from))" />
        <div>
          <h1 id="material-library-title" class="page-title">{{ showContentHub ? '我的内容' : '我的资料' }}</h1>
          <p class="page-desc">上传讲义、教材或笔记，解析完成后可以阅读原文、生成总结和练习题。</p>
        </div>
      </div>
      <div class="toolbar toolbar--flush">
        <el-button @click="urlDialogVisible = true"><AppIcon name="arrow-up-right" :size="16" />导入网页</el-button>
        <el-button @click="textDialogVisible = true"><AppIcon name="summary" :size="16" />粘贴文本</el-button>
        <el-button type="primary" @click="uploadDialogVisible = true"
          ><AppIcon name="upload" :size="16" />上传资料</el-button
        >
      </div>
    </header>
    <MobileContentHub v-if="showContentHub" />

    <nav v-if="!showContentHub" class="material-library__collections" aria-label="资料库分类">
      <button type="button" :aria-pressed="!showBookmarks" @click="changeCollection(false)">学习资料</button>
      <button type="button" :aria-pressed="showBookmarks" @click="changeCollection(true)">收藏资料</button>
    </nav>
    <BookmarkedResourcesPanel v-if="!showContentHub && showBookmarks" />

    <div v-show="!showContentHub && !showBookmarks" class="workspace-panel material-library__panel">
      <div class="workspace-toolbar workspace-toolbar--filter">
        <div
          id="material-list-filters"
          class="filter-bar mobile-filter-bar"
          :class="{ 'is-expanded': mobileFiltersOpen }"
          role="search"
          aria-label="筛选资料"
        >
          <el-input
            v-model="searchKeyword"
            clearable
            aria-label="按标题、标签或说明搜索"
            placeholder="搜索标题、标签或说明"
            @keyup.enter="autoQuery.runNow"
          >
            <template #prefix><AppIcon name="search" :size="16" /></template>
          </el-input>
          <MobileFilterToggle v-model="mobileFiltersOpen" :count="mobileFilterCount" controls="material-list-filters" />
          <el-select
            v-model="filters.materialType"
            class="mobile-filter-detail"
            clearable
            aria-label="资料类型"
            placeholder="全部类型"
          >
            <el-option v-for="item in MATERIAL_TYPES" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
          <el-select
            v-model="filters.parseStatus"
            class="mobile-filter-detail"
            clearable
            aria-label="解析状态"
            placeholder="全部状态"
          >
            <el-option label="待解析" value="PENDING" />
            <el-option label="解析中" value="PROCESSING" />
            <el-option label="已解析" value="SUCCESS" />
            <el-option label="解析失败" value="FAILED" />
          </el-select>
          <el-button v-if="hasActiveFilters" class="mobile-filter-detail" text @click="resetFilters"
            >清除筛选</el-button
          >
        </div>
        <el-button text :loading="tableLoading" aria-label="刷新资料列表" @click="loadMaterials">
          <AppIcon v-if="!tableLoading" name="refresh" :size="16" /><span class="workspace-toolbar__refresh-label"
            >刷新</span
          >
        </el-button>
      </div>

      <div v-if="tableLoading" class="record-list" role="status" aria-label="正在加载资料">
        <div v-for="i in 6" :key="i" class="list-row record-row record-row--loading" aria-hidden="true">
          <span class="skeleton record-row__sk-lead" />
          <div class="record-row__main">
            <span class="skeleton record-row__sk-title" />
            <span class="skeleton record-row__sk-meta" />
          </div>
          <span class="skeleton record-row__sk-actions" />
        </div>
      </div>
      <EmptyState v-else-if="loadError" variant="error" title="资料列表没有加载出来" :description="loadError">
        <el-button type="primary" @click="loadMaterials">重新加载</el-button>
      </EmptyState>
      <EmptyState
        v-else-if="!materialRows.length && hasActiveFilters"
        icon="search"
        title="没有找到匹配的资料"
        description="换个关键词，或者清除筛选条件再看看。"
      >
        <el-button @click="resetFilters">清除筛选</el-button>
      </EmptyState>
      <EmptyState
        v-else-if="!materialRows.length"
        icon="book-open"
        title="还没有资料"
        description="上传讲义或教材，也可以直接粘贴一段文字。解析完成后就能生成总结和练习题。"
      >
        <el-button @click="router.push('/resources')"><AppIcon name="search" :size="16" />找学习资料</el-button>
        <el-button type="primary" @click="uploadDialogVisible = true"
          ><AppIcon name="upload" :size="16" />上传资料</el-button
        >
        <el-button @click="textDialogVisible = true">粘贴文本</el-button>
      </EmptyState>
      <ul v-else class="record-list">
        <li v-for="row in materialRows" :key="row.id" class="list-row record-row">
          <button
            type="button"
            class="material-row__cover"
            :aria-label="`打开${row.title}`"
            @click="viewDetail(row.id)"
          >
            <MaterialCover :material-id="row.id" :title="row.title" :cover-url="row.coverUrl" />
          </button>
          <div class="record-row__main">
            <h2 class="record-row__title">
              <button type="button" :title="row.title" @click="viewDetail(row.id)">{{ row.title }}</button>
              <el-popover
                trigger="click"
                placement="bottom-start"
                :width="320"
                popper-class="material-info-popover"
              >
                <template #reference>
                  <button
                    type="button"
                    class="material-row__info-btn"
                    :aria-label="`查看${row.title}的详情信息`"
                    title="点击查看资料详情信息"
                  >
                    <AppIcon name="info" :size="15" />
                  </button>
                </template>
                <div class="material-info-card">
                  <div class="material-info-card__row">
                    <span class="material-info-card__label">添加时间</span>
                    <time :datetime="row.createdAt" :title="formatDateTime(row.createdAt)">
                      {{ formatRelativeDay(row.createdAt) }}添加（{{ formatDateTime(row.createdAt) }}）
                    </time>
                  </div>
                  <div v-if="row.summaryStatus === 'SUCCESS'" class="material-info-card__row">
                    <span class="material-info-card__label">学习总结</span>
                    <span class="material-row__summary">
                      有总结<GenerationModeBadge v-if="row.summaryGenerationMode === 'MOCK'" :mode="row.summaryGenerationMode" />
                    </span>
                  </div>
                  <div v-if="row.tagList.length" class="material-info-card__section">
                    <span class="material-info-card__label">知识点标签（{{ row.tagList.length }}）</span>
                    <div class="material-info-card__tags">
                      <span v-for="tag in row.tagList" :key="tag" class="record-row__chip" :title="tag">{{ tag }}</span>
                    </div>
                  </div>
                </div>
              </el-popover>
              <StatusPill v-if="isProcessingMaterial(row)" tone="processing" :label="getProcessingText(row)" />
              <StatusPill v-else-if="row.parseStatus === 'FAILED'" tone="failed" label="解析失败" />
              <StatusPill v-else-if="row.parseStatus === 'PENDING'" tone="muted" label="待解析" />
              <StatusPill
                v-else-if="row.embeddingStatus === 'FAILED' || row.embeddingStatus === 'PARTIAL_FAILED'"
                tone="failed"
                label="语义索引失败"
              />
            </h2>
            <p v-if="row.parseStatus === 'FAILED'" class="material-row__error">
              {{ row.parseErrorMessage || '没有记录失败原因，重新解析一次可以看到详情。' }}
            </p>
            <p v-else-if="row.parseStatus === 'PROCESSING' && row.parseErrorMessage" class="material-row__hint">
              {{ row.parseErrorMessage }}
            </p>
            <p
              v-else-if="
                row.parseStatus === 'SUCCESS' &&
                (row.embeddingStatus === 'FAILED' || row.embeddingStatus === 'PARTIAL_FAILED')
              "
              class="material-row__error material-row__embedding-alert"
            >
              <span>语义索引未能生成（问答将暂用关键词检索）。</span>
              <button
                type="button"
                class="material-row__inline-action"
                :disabled="actionLoadingId === row.id"
                @click="generateEmbedding(row)"
              >
                重试生成
              </button>
              <RouterLink class="material-row__inline-action" to="/ai-tasks">查看任务详情</RouterLink>
            </p>
            <p class="record-row__meta">
              <span class="material-row__type">
                <MaterialTypeBadge :type="row.materialType" :filename="row.title" :size="18" />
                {{ formatMaterialType(row.materialType) }}
              </span>
            </p>
          </div>
          <div class="record-row__actions" role="group" :aria-label="`${row.title}的操作`">
            <el-button size="small" @click="viewDetail(row.id)">打开</el-button>
            <el-button
              size="small"
              text
              :disabled="row.parseStatus !== 'SUCCESS' || row.summaryStatus === 'RUNNING'"
              @click="goSummary(row.id)"
              >总结</el-button
            >
            <el-button size="small" text :disabled="row.parseStatus !== 'SUCCESS'" @click="goQuiz(row.id)"
              >出题</el-button
            >
            <el-dropdown
              trigger="click"
              :disabled="actionLoadingId === row.id"
              @command="(command: string) => handleMaterialCommand(command, row)"
            >
              <IconMenuButton :label="`${row.title}的更多操作`" :loading="actionLoadingId === row.id" />
              <template #dropdown>
                <el-dropdown-menu class="material-library-menu">
                  <el-dropdown-item command="retrieval" :disabled="row.parseStatus !== 'SUCCESS'"
                    >检索预览</el-dropdown-item
                  >
                  <el-dropdown-item
                    command="embedding"
                    :disabled="row.parseStatus !== 'SUCCESS' || row.embeddingStatus === 'RUNNING'"
                    >{{ getEmbeddingActionLabel(row) }}</el-dropdown-item
                  >
                  <el-dropdown-item command="edit" divided>编辑信息</el-dropdown-item>
                  <el-dropdown-item command="cover">更换封面</el-dropdown-item>
                  <el-dropdown-item command="parse">{{
                    row.parseStatus === 'SUCCESS' ? '重新解析' : '解析资料'
                  }}</el-dropdown-item>
                  <el-dropdown-item command="delete" divided class="menu-item--danger">删除资料</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>
        </li>
      </ul>

      <footer v-if="!tableLoading && !loadError && total > 0" class="workspace-pagination">
        <span class="workspace-pagination__meta">{{
          hasActiveFilters ? `找到 ${total} 份资料` : `共 ${total} 份资料`
        }}</span>
        <el-pagination
          v-model:current-page="page.current"
          v-model:page-size="page.size"
          :page-sizes="[10, 20, 50]"
          :pager-count="5"
          layout="sizes, prev, pager, next"
          :total="total"
          @current-change="loadMaterials"
          @size-change="loadMaterials"
        />
      </footer>
    </div>

    <MaterialUploadDialog
      v-model="uploadDialogVisible"
      :is-mobile-viewport="isMobileViewport"
      :return-to-home="returnToHome"
      @uploaded="handleUploaded"
      @batch-uploaded="handleBatchUploaded"
      @closed-by-user="returnToOriginAfterClose"
    />

    <MaterialTextDialog v-model="textDialogVisible" @created="loadMaterials" />

    <MaterialUrlDialog v-model="urlDialogVisible" @imported="handleUploaded" />

    <MaterialEditDialog v-model="editDialogVisible" :material="editTarget" @saved="handleMaterialInfoSaved" />

    <MaterialDetailDrawer
      v-model="drawerVisible"
      :detail="detail"
      :detail-id="detailId"
      :start-page="readingPage(route.query.page)"
      :loading="detailLoading"
      :error="detailError"
      :is-mobile-viewport="isMobileViewport"
      :return-to-home="returnToHome"
      :return-to-resources="returnToResources"
      :action-loading-id="actionLoadingId"
      @close-request="returnToOriginAfterClose"
      @page-change="onReaderPage"
      @retry="viewDetail"
      @open-cover="openCoverEditor"
      @parse="openParseDialog"
      @summary="goSummary"
      @quiz="goQuiz"
      @edit="openEditDialog"
      @embedding="generateEmbedding"
      @retrieval="openRetrievalPreview"
    />

    <MaterialCoverEditor v-model="coverEditorVisible" :material="coverTarget" @updated="updateCover" />

    <MaterialParseDialog
      v-model="parseDialogVisible"
      :target="parseTarget"
      @finished="handleParseFinished"
      @busy-change="actionLoadingId = $event"
    />

    <MaterialRetrievalDialog v-model="retrievalDialogVisible" :material="retrievalTarget" />
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import PageBackButton from '@/components/layout/PageBackButton.vue'
import MobileFilterToggle from '@/components/MobileFilterToggle.vue'
import MobileContentHub from '@/components/mobile/MobileContentHub.vue'
import EmptyState from '@/components/EmptyState.vue'
import IconMenuButton from '@/components/IconMenuButton.vue'
import MaterialTypeBadge from '@/components/MaterialTypeBadge.vue'
import MaterialCover from '@/components/resources/MaterialCover.vue'
import MaterialCoverEditor from '@/components/resources/MaterialCoverEditor.vue'
import BookmarkedResourcesPanel from '@/components/resources/BookmarkedResourcesPanel.vue'
import StatusPill from '@/components/StatusPill.vue'
import GenerationModeBadge from '@/components/GenerationModeBadge.vue'
import MaterialUploadDialog from '@/components/materials/MaterialUploadDialog.vue'
import MaterialTextDialog from '@/components/materials/MaterialTextDialog.vue'
import MaterialUrlDialog from '@/components/materials/MaterialUrlDialog.vue'
import MaterialEditDialog from '@/components/materials/MaterialEditDialog.vue'
import MaterialParseDialog from '@/components/materials/MaterialParseDialog.vue'
import MaterialRetrievalDialog from '@/components/materials/MaterialRetrievalDialog.vue'
import MaterialDetailDrawer from '@/components/materials/MaterialDetailDrawer.vue'
import {
  getEmbeddingActionLabel,
  getProcessingText,
  getTags,
  isProcessingMaterial,
  MATERIAL_TYPES,
  shouldRegenerateEmbedding,
  type MaterialDetail
} from '@/components/materials/materialHelpers'
import { resourceReturnPath } from '@/utils/resourceNavigation'
import { knowledgePointPracticeReason } from '@/utils/knowledgePractice'
import { useAutoListQuery } from '@/composables/useAutoListQuery'
import { useAssistantReturn } from '@/composables/useAssistantReturn'
import { popLayer, previousWorkspace, pushLayer, readingPage, replacePage } from '@/utils/overlayHistory'
import { usePolling } from '@/composables/usePolling'
import { confirmDanger } from '@/utils/confirm'
import { getErrorMessage } from '@/utils/errorMessage'
import { formatDateTime, formatRelativeDay } from '@/utils/format'
import { formatMaterialType } from '@/utils/labels'
import { submitEmbeddingTaskApi } from '@/api/modules/ai'
import {
  deleteMaterialApi,
  getMaterialReaderApi,
  getMaterialPageApi,
  type MaterialPageItem
} from '@/api/modules/material'

const router = useRouter()
const route = useRoute()
const { requestReturnToAssistant } = useAssistantReturn()
const readQueryText = (value: unknown) => (typeof value === 'string' ? value : '')

const returnToHome = computed(() => route.query.from === 'home')
const returnToResources = computed(() => route.query.from === 'resources')
const returnToAssistant = computed(() => route.query.from === 'assistant')
const mobileViewport = window.matchMedia('(max-width: 760px)')
const isMobileViewport = ref(mobileViewport.matches)
const updateMobileViewport = (event: MediaQueryListEvent) => {
  isMobileViewport.value = event.matches
}
const showContentHub = computed(
  () =>
    isMobileViewport.value &&
    route.query.view !== 'library' &&
    !route.query.keyword &&
    !route.query.materialId &&
    route.query.action !== 'upload'
)
const showBookmarks = computed(() => route.query.collection === 'bookmarks')
const changeCollection = (bookmarks: boolean) =>
  router.replace({
    path: '/materials',
    query: { view: 'library', collection: bookmarks ? 'bookmarks' : undefined }
  })

const materials = ref<MaterialPageItem[]>([])
const total = ref(0)
const tableLoading = ref(false)
const loadError = ref('')
const actionLoadingId = ref<number | null>(null)

const detail = ref<MaterialDetail | null>(null)
const detailId = ref(0)
const detailLoading = ref(false)
const detailError = ref('')
const drawerVisible = ref(false)

const uploadDialogVisible = ref(false)
const urlDialogVisible = ref(false)
const textDialogVisible = ref(false)
const editDialogVisible = ref(false)
const editTarget = ref<MaterialPageItem | null>(null)
const coverEditorVisible = ref(false)
const coverTarget = ref<MaterialPageItem | null>(null)
const parseDialogVisible = ref(false)
const parseTarget = ref<MaterialPageItem | null>(null)
const retrievalDialogVisible = ref(false)
const retrievalTarget = ref<MaterialPageItem | null>(null)

let listRequestVersion = 0
let detailRequestVersion = 0

const filters = reactive({
  keyword: readQueryText(route.query.keyword),
  materialType: '',
  parseStatus: ''
})

const searchKeyword = computed({
  get: () => filters.keyword,
  set: (keyword: string) => {
    filters.keyword = keyword
    if (route.path !== '/materials') return
    const query = { ...route.query }
    query.view = 'library'
    if (keyword) query.keyword = keyword
    else delete query.keyword
    void router.replace({ path: route.path, query, hash: route.hash })
  }
})

const page = reactive({ current: 1, size: 10 })
const hasActiveFilters = computed(() => Boolean(filters.keyword.trim() || filters.materialType || filters.parseStatus))
const mobileFiltersOpen = ref(false)
const mobileFilterCount = computed(() => [filters.materialType, filters.parseStatus].filter(Boolean).length)

const autoQuery = useAutoListQuery(
  [() => filters.keyword, () => filters.materialType, () => filters.parseStatus],
  () => {
    page.current = 1
    return loadMaterials()
  }
)

/** 每行只解析一次标签，模板里直接用 row.tagList。 */
const materialRows = computed(() => materials.value.map((row) => ({ ...row, tagList: getTags(row.tags) })))

const resetFilters = () => {
  autoQuery.runAfterMutation(() => {
    searchKeyword.value = ''
    filters.materialType = ''
    filters.parseStatus = ''
    page.current = 1
  })
}

const loadMaterials = async (silentOrEvent?: boolean | unknown) => {
  const silent = silentOrEvent === true
  const requestVersion = ++listRequestVersion
  if (!silent) tableLoading.value = true
  loadError.value = ''
  try {
    const res = await getMaterialPageApi({
      current: page.current,
      size: page.size,
      keyword: filters.keyword.trim() || undefined,
      materialType: filters.materialType || undefined,
      parseStatus: filters.parseStatus || undefined
    })
    if (requestVersion !== listRequestVersion) return
    materials.value = res.data.data.records || []
    total.value = res.data.data.total || 0
    const lastPage = Math.max(1, Math.ceil(total.value / page.size))
    if (page.current > lastPage) {
      page.current = lastPage
      await loadMaterials()
    }
  } catch (error) {
    if (requestVersion === listRequestVersion && !silent) loadError.value = getErrorMessage(error, '请稍后再试。')
  } finally {
    if (requestVersion === listRequestVersion && !silent) tableLoading.value = false
  }
}

// 有资料在解析、生成总结或生成向量时，每 3 秒静默刷新一次列表，全部完成后自动停止。
const hasProcessingMaterials = computed(() => materials.value.some((item) => isProcessingMaterial(item)))
usePolling(hasProcessingMaterials, () => loadMaterials(true), 3000)

const viewDetail = async (id: number) => {
  if (!Number.isSafeInteger(id) || id <= 0) return
  if (route.path !== '/materials') return
  if (Number(route.query.materialId) !== id) {
    await pushLayer(router, 'reader', { materialId: String(id), page: undefined })
    return
  }
  const requestVersion = ++detailRequestVersion
  detailId.value = id
  drawerVisible.value = true
  detail.value = null
  detailError.value = ''
  detailLoading.value = true
  try {
    const res = await getMaterialReaderApi(id)
    if (requestVersion !== detailRequestVersion) return
    detail.value = res.data.data
    if (!detail.value) detailError.value = '这份资料不存在或已经删除了。'
  } catch (error) {
    if (requestVersion !== detailRequestVersion) return
    detail.value = null
    detailError.value = getErrorMessage(error, '资料详情没有加载出来，请重试。')
  } finally {
    if (requestVersion === detailRequestVersion) detailLoading.value = false
  }
}

const openParseDialog = (id: number) => {
  parseTarget.value = materials.value.find((item) => item.id === id) || (detail.value?.id === id ? detail.value : null)
  if (!parseTarget.value) return
  parseDialogVisible.value = true
}

const handleParseFinished = async (id: number) => {
  await loadMaterials()
  if (drawerVisible.value && detailId.value === id) await viewDetail(id)
}

const generateEmbedding = async (row: MaterialPageItem) => {
  if (actionLoadingId.value === row.id) return
  if (row.parseStatus !== 'SUCCESS') {
    ElMessage.warning('请先解析资料，再生成向量')
    return
  }
  if (row.embeddingStatus === 'RUNNING') {
    ElMessage.info('向量正在生成，可以在任务中心查看进度')
    return
  }
  const forceRegenerate = shouldRegenerateEmbedding(row)
  if (forceRegenerate) {
    const confirmed = await confirmDanger(
      `会用当前配置的向量模型重新生成“${row.title}”的全部向量，原有向量会被替换。`,
      { title: '重新生成向量', confirmText: '重新生成' }
    )
    if (!confirmed) return
  }

  actionLoadingId.value = row.id
  try {
    await submitEmbeddingTaskApi(row.id, { forceRegenerate })
    ElMessage.success('已开始生成向量，可以在任务中心查看进度')
    await loadMaterials()
    if (drawerVisible.value && detailId.value === row.id) await viewDetail(row.id)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '向量没有开始生成，请稍后重试。'))
  } finally {
    actionLoadingId.value = null
  }
}

const removeMaterial = async (id: number) => {
  if (!(await confirmDanger('删除后，资料和解析出的片段都无法恢复。确定删除吗？'))) return
  actionLoadingId.value = id
  try {
    await deleteMaterialApi(id)
    ElMessage.success('资料已删除')
    await loadMaterials()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '没有删除成功，请稍后重试。'))
  } finally {
    actionLoadingId.value = null
  }
}

const openEditDialog = (row: MaterialPageItem) => {
  editTarget.value = row
  editDialogVisible.value = true
}

const handleMaterialInfoSaved = async (payload: {
  id: number
  title: string
  tags: string
  difficultyLevel: number
  description: string
}) => {
  if (detail.value?.id === payload.id) {
    detail.value = { ...detail.value, ...payload, tags: getTags(payload.tags).join(',') }
  }
  await loadMaterials()
}

const openRetrievalPreview = (row: MaterialPageItem) => {
  retrievalTarget.value = row
  retrievalDialogVisible.value = true
}

const handleUploaded = async (uploadedId: number) => {
  await loadMaterials()
  const uploaded = materialRows.value.find((row) => row.id === uploadedId)
  if (uploaded?.parseStatus === 'FAILED') {
    ElMessage.warning(uploaded.parseErrorMessage || '文件已上传，但解析没有成功，打开详情可以看到原因。')
  } else if (uploaded?.parseStatus === 'PROCESSING') {
    ElMessage.info(
      uploaded.parseErrorMessage || '检测到扫描版 PDF，正在后台自动执行本地 OCR 识别文字层，完成后将自动生成摘要与向量索引。'
    )
  } else {
    ElMessage.success('上传完成')
  }
}

const handleBatchUploaded = async (uploadedIds: number[]) => {
  if (uploadedIds.length === 1) {
    await handleUploaded(uploadedIds[0])
    return
  }
  await loadMaterials()
  const uploadedRows = materialRows.value.filter((row) => uploadedIds.includes(row.id))
  const failedCount = uploadedRows.filter((row) => row.parseStatus === 'FAILED').length
  const processingCount = uploadedRows.filter((row) => row.parseStatus === 'PROCESSING').length
  if (failedCount > 0) {
    ElMessage.warning(`已上传 ${uploadedIds.length} 份资料，其中 ${failedCount} 份解析失败，打开详情可查看原因`)
  } else if (processingCount > 0) {
    ElMessage.info(`已上传 ${uploadedIds.length} 份资料，其中 ${processingCount} 份正在后台解析或执行 OCR`)
  } else {
    ElMessage.success(`已成功上传 ${uploadedIds.length} 份资料`)
  }
}

const openCoverEditor = (material: MaterialPageItem) => {
  coverTarget.value = material
  coverEditorVisible.value = true
}

const updateCover = ({ id, coverUrl }: { id: number; coverUrl: string | null }) => {
  materials.value = materials.value.map((item) => (item.id === id ? { ...item, coverUrl } : item))
  if (detail.value?.id === id) detail.value.coverUrl = coverUrl
  if (coverTarget.value?.id === id) coverTarget.value = { ...coverTarget.value, coverUrl }
  // 新请求使保存前的轮询响应失效，避免旧封面覆盖刚保存的结果。
  void loadMaterials(!tableLoading.value)
  if (detailLoading.value && detailId.value === id) void viewDetail(id)
}

const handleMaterialCommand = (command: string, row: MaterialPageItem) => {
  switch (command) {
    case 'cover':
      openCoverEditor(row)
      break
    case 'edit':
      openEditDialog(row)
      break
    case 'parse':
      openParseDialog(row.id)
      break
    case 'embedding':
      void generateEmbedding(row)
      break
    case 'retrieval':
      openRetrievalPreview(row)
      break
    case 'delete':
      void removeMaterial(row.id)
      break
  }
}

const onReaderPage = (page: number) => {
  if (drawerVisible.value && route.path === '/materials' && Number(route.query.materialId) === detailId.value) {
    void replacePage(router, page)
  }
}

const returnToOriginAfterClose = async () => {
  if (route.path !== '/materials') return
  if (popLayer(router, 'reader')) return
  if (returnToAssistant.value) {
    if (previousWorkspace(router)) return router.back()
    const query = { ...route.query }
    delete query.materialId
    delete query.page
    delete query.from
    await router.replace({ path: '/materials', query })
    requestReturnToAssistant(true)
    return
  }
  if (returnToHome.value) return router.replace('/dashboard')
  if (returnToResources.value) {
    const back = router.options.history.state.back
    if (typeof back === 'string' && back.startsWith('/resources?') &&
        router.resolve(back).query.resourceId === route.query.resourceId) return router.back()
    return router.replace(resourceReturnPath(route.query))
  }
  const query = { ...route.query }
  query.view = 'library'
  delete query.materialId
  delete query.page
  void router.replace({ path: route.path, query })
}

const goSummary = (id: number) => {
  router.push({ path: '/summary', query: { materialId: String(id) } })
}

const goQuiz = (id: number) => {
  const originalMaterialId = Number(route.query.practiceMaterialId)
  const knowledgePoint = returnToResources.value ? readQueryText(route.query.knowledgePoint).trim() : ''
  const hasValidKnowledgePoint = !knowledgePointPracticeReason(knowledgePoint)
  const useOriginal = hasValidKnowledgePoint && Number.isSafeInteger(originalMaterialId) && originalMaterialId > 0
  router.push({
    path: '/quiz',
    query: {
      materialId: String(useOriginal ? originalMaterialId : id),
      generate: '1',
      ...(hasValidKnowledgePoint ? { knowledgePoint } : {})
    }
  })
}

watch(
  () => route.query.keyword,
  (value) => {
    if (route.path !== '/materials') return
    const keyword = readQueryText(value)
    if (keyword !== filters.keyword) {
      autoQuery.runAfterMutation(() => {
        filters.keyword = keyword
        page.current = 1
      })
    }
  }
)

watch(
  () => route.query.materialId,
  (value) => {
    if (route.path !== '/materials') return
    const rawId = readQueryText(value)
    if (!rawId) {
      ++detailRequestVersion
      drawerVisible.value = false
      detailLoading.value = false
      return
    }
    const id = Number(rawId)
    if (!/^[1-9]\d*$/.test(rawId) || !Number.isSafeInteger(id)) {
      ElMessage.warning('这个资料链接无效，请从资料库重新打开')
      return
    }
    void viewDetail(id)
  },
  { immediate: true }
)

watch(
  () => route.query.action,
  (value) => {
    if (route.path !== '/materials' || value !== 'upload') return
    uploadDialogVisible.value = true
    const query = { ...route.query }
    query.view = 'library'
    delete query.action
    void router.replace({ path: route.path, query })
  },
  { immediate: true }
)

onMounted(() => {
  mobileViewport.addEventListener('change', updateMobileViewport)
})

onUnmounted(() => {
  mobileViewport.removeEventListener('change', updateMobileViewport)
  listRequestVersion += 1
  detailRequestVersion += 1
})

void loadMaterials()
</script>

<style scoped>
.material-library__collections {
  display: flex;
  gap: 8px;
  margin-bottom: 16px;
}
.material-library__collections button {
  min-height: 40px;
  padding: 8px 18px;
  border: 0;
  border-radius: 10px;
  background: transparent;
  color: var(--muted);
  font: inherit;
  cursor: pointer;
}
.material-library__collections button[aria-pressed='true'] {
  background: var(--blue-soft);
  color: var(--blue);
}
.material-library__collections button:focus-visible {
  outline: 2px solid var(--blue);
  outline-offset: 2px;
}
.material-row__type {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: var(--text-secondary);
  font-weight: 500;
}
.material-row__info-btn {
  display: inline-grid;
  flex: none;
  place-items: center;
  width: 24px;
  height: 24px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
  transition:
    color var(--duration-fast) ease,
    background-color var(--duration-fast) ease;
}
.material-row__info-btn:hover,
.material-row__info-btn:focus-visible {
  background: var(--bg-secondary);
  color: var(--text);
}
.material-info-card {
  display: flex;
  flex-direction: column;
  gap: 10px;
  color: var(--text);
  font-size: 12.5px;
  line-height: 1.6;
}
.material-info-card__section {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.material-info-card__row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}
.material-info-card__label {
  flex: none;
  color: var(--muted);
  font-size: 12px;
  font-weight: 500;
}
.material-info-card__desc {
  margin: 0;
  color: var(--text-secondary);
  word-break: break-word;
}
.material-info-card__tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
:global(.material-info-popover.el-popover) {
  padding: 14px 16px;
  border-radius: 14px;
}
.material-row__error {
  margin: 4px 0 0;
  color: var(--red);
  font-size: 13px;
  overflow-wrap: anywhere;
}
.material-row__embedding-alert {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.material-row__inline-action {
  padding: 0;
  border: 0;
  background: none;
  color: var(--brand);
  font: inherit;
  font-size: 12.5px;
  font-weight: 500;
  text-decoration: underline;
  text-underline-offset: 2px;
  cursor: pointer;
}
.material-row__inline-action:disabled {
  opacity: 0.5;
  cursor: wait;
}
.material-row__hint {
  margin: 4px 0 0;
  color: var(--brand);
  font-size: 12.5px;
  overflow-wrap: anywhere;
}
.material-row__summary :deep(.generation-mode-badge) {
  margin-left: 6px;
  padding: 0 7px;
  font-size: 11px;
}
.material-library .record-row {
  --record-lead: 68px;
}
.material-row__cover {
  --resource-cover-width: 68px;
  flex: 0 0 auto;
  display: block;
  padding: 0;
  border: 0;
  border-radius: 5px;
  background: none;
  cursor: pointer;
}
.material-row__cover:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 4px;
}
@media (max-width: 760px) {
  .material-library .record-row:not(.record-row--loading) {
    display: grid;
    grid-template-columns: 64px minmax(0, 1fr);
    gap: 6px 12px;
  }
  .material-library .material-row__cover {
    --resource-cover-width: 64px;
    grid-row: 1 / span 2;
  }
  .material-library .record-row__actions {
    grid-column: 2;
    min-width: 0;
    padding-left: 0;
    flex-wrap: wrap;
  }
}
@media (min-width: 761px) {
  .material-library {
    max-width: none;
  }
  .material-library > .page-header .page-desc {
    display: none;
  }
  .material-library > .workspace-panel {
    overflow: visible;
    border: 0;
    border-radius: 0;
    background: transparent;
  }
  .material-library .workspace-toolbar {
    margin-bottom: 16px;
    padding: 12px 16px;
    border: 1px solid var(--line);
    border-radius: 16px;
    background: var(--panel);
  }
  .material-library .record-list {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(340px, 1fr));
    gap: 14px;
  }
  .material-library .record-row {
    --record-lead: 72px;
    display: grid;
    grid-template-columns: var(--record-lead) minmax(0, 1fr);
    grid-template-rows: minmax(0, 1fr) auto;
    gap: 12px;
    min-width: 0;
    padding: 14px;
    border: 1px solid var(--line);
    border-radius: 14px;
    background: var(--panel);
  }
  .material-library .material-row__cover {
    --resource-cover-width: 72px;
  }
  .material-library .record-row:hover {
    border-color: var(--line-strong);
  }
  .material-library .record-row__main {
    grid-column: 2;
    min-width: 0;
  }
  .material-library .record-row__title {
    display: flex;
    align-items: flex-start;
    flex-wrap: wrap;
    gap: 4px 6px;
    font-size: 15px;
    line-height: 1.45;
  }
  .material-library .record-row__title > button:first-child {
    display: -webkit-box;
    flex: 1 1 calc(100% - 32px);
    min-width: 0;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: 2;
    white-space: normal;
    overflow-wrap: anywhere;
  }
  .material-library .record-row__meta {
    margin-top: 8px;
    row-gap: 6px;
  }
  .material-library .record-row__actions {
    grid-column: 1 / -1;
    align-self: end;
    justify-content: flex-start;
    flex-wrap: nowrap;
    gap: 4px;
    min-width: 0;
    padding: 10px 0 0;
    border-top: 1px solid var(--line);
  }
  .material-library .record-row__actions > .el-dropdown {
    margin-left: auto;
  }
  .material-library .record-row__actions > .el-button {
    min-height: 32px;
    height: 32px;
    padding: 0 10px;
    border-radius: 9px;
  }
  .material-library .record-row__actions :deep(.icon-menu-button) {
    width: 32px;
    height: 32px;
    min-height: 32px;
    border-radius: 9px;
  }
  .material-library .record-row__sk-actions {
    grid-column: 1 / -1;
    width: 160px;
    margin-top: 10px;
  }
  .material-library .workspace-pagination {
    padding: 18px 0 0;
    border: 0;
  }
}
@media (min-width: 761px) and (max-width: 1040px) {
  .material-library .record-list {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
