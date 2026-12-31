<template>
  <section class="learning-page resource-view" aria-labelledby="resource-view-title">
    <header class="page-header">
      <div class="page-title-row">
        <PageBackButton v-if="route.query.from === 'mastery' || route.query.from === 'assistant'" />
        <h1 id="resource-view-title" class="page-title">找资料</h1>
      </div>
    </header>

    <form class="resource-search" role="search" @submit.prevent="submitSearch">
      <el-input
        ref="searchInput"
        v-model="keywordInput"
        maxlength="100"
        placeholder="搜索课程、书名、作者或 ISBN"
        aria-label="搜索课程、教材或复习资料"
        @keydown.esc="clearKeyword"
      >
        <template #prefix><AppIcon name="search" :size="18" /></template>
        <template #suffix>
          <button
            v-if="keywordInput"
            type="button"
            class="resource-search__clear"
            aria-label="清空搜索词"
            @mousedown.prevent
            @click="clearKeyword"
          >
            <AppIcon name="close" :size="15" />
          </button>
          <span v-if="!loading && !loadError" class="resource-search__count" role="status">{{ total }}条</span>
        </template>
      </el-input>
    </form>

    <RecentReadingStrip
      v-if="activeTab === 'featured' && !hasSearchContext && currentPage === 1"
      @open="openRecent"
    />

    <div class="resource-filters">
      <div class="resource-toolbar">
        <nav class="resource-tabs" aria-label="资源分类">
          <button type="button" :aria-pressed="activeTab === 'featured' && !resourceKind" @click="changeKind()">
            全部
          </button>
          <button
            v-for="kind in RESOURCE_BROWSE_KINDS"
            :key="kind.value"
            type="button"
            :aria-pressed="activeTab === 'featured' && resourceKind === kind.value"
            @click="changeKind(kind.value)"
          >
            {{ kind.label }}
          </button>
          <button
            v-if="userStore.isAdmin"
            type="button"
            :aria-pressed="activeTab === 'admin'"
            @click="changeTab('admin')"
          >
            管理
          </button>
        </nav>
        <div class="resource-toolbar__actions">
          <el-select
            v-if="activeTab !== 'admin' && !showRecommendations"
            :model-value="sortBy"
            class="resource-sort-select"
            size="default"
            aria-label="排序方式"
            @change="changeSortBy"
          >
            <el-option
              v-for="opt in RESOURCE_SORT_OPTIONS"
              :key="opt.value"
              :label="opt.label"
              :value="opt.value"
            />
          </el-select>
          <div class="resource-toolbar__right">
            <button
              v-if="userStore.isAdmin"
              class="resource-upload-btn"
              type="button"
              @click="uploadDialogVisible = true"
            >
              <AppIcon name="upload" :size="15" />
              <span>上传书籍</span>
            </button>
            <button
              class="resource-icon-button"
              type="button"
              :aria-label="refreshing ? '正在刷新资源' : '刷新资源'"
              :aria-busy="refreshing"
              :disabled="loading"
              @click="loadResources(true)"
            >
              <AppIcon name="refresh" :size="18" />
            </button>
          </div>
        </div>
      </div>

      <nav
        v-if="activeTab !== 'admin'"
        class="resource-subjects"
        :class="{ 'resource-subjects--expanded': subjectsExpanded }"
        aria-label="课程"
      >
        <button
          v-for="course in displayedSubjects"
          :key="course.value"
          type="button"
          :aria-pressed="subject === course.value"
          @click="changeSubject(course.value)"
        >
          {{ course.label }}
        </button>
        <button
          v-if="hiddenSubjectCount > 0"
          type="button"
          class="resource-subjects__toggle"
          :aria-expanded="subjectsExpanded"
          @click="subjectsExpanded = !subjectsExpanded"
        >
          {{ subjectsExpanded ? '收起' : `更多 (${hiddenSubjectCount})` }}
          <AppIcon :name="subjectsExpanded ? 'chevron-up' : 'chevron-down'" :size="14" />
        </button>
      </nav>
    </div>

    <section
      v-if="knowledgePoint && activeTab !== 'admin'"
      class="resource-context"
      role="status"
      aria-label="薄弱知识点补强推荐"
    >
      <div class="resource-context__main">
        <strong class="resource-context__title">薄弱知识点补强：{{ knowledgePoint }}</strong>
        <p class="resource-context__desc">{{ knowledgePointHint }}</p>
      </div>
      <div class="resource-context__actions">
        <RouterLink v-if="practiceTarget" :to="practiceTarget" class="resource-practice-link">专项出题练习</RouterLink>
        <button type="button" class="resource-context__clear" @click="clearKnowledgePoint">查看全部资料</button>
      </div>
    </section>
    <nav v-if="activeTab === 'admin' && userStore.isAdmin" class="resource-status-tabs" aria-label="资源上架状态">
      <button
        v-for="item in RESOURCE_STATUS_OPTIONS"
        :key="item.value"
        type="button"
        :aria-pressed="adminStatus === item.value"
        @click="changeStatusFilter(item.value)"
      >
        {{ item.label }}
      </button>
    </nav>

    <div v-if="loading" class="resource-grid" role="status" aria-label="正在加载资源">
      <div v-for="item in 6" :key="item" class="resource-card resource-card--loading" aria-hidden="true">
        <span class="skeleton resource-skeleton-cover" />
        <div class="resource-card__body">
          <span class="skeleton resource-skeleton-title" />
          <span class="skeleton resource-skeleton-line" />
        </div>
      </div>
    </div>
    <EmptyState v-else-if="loadError" class="resource-empty" variant="error" title="暂时无法加载">
      <el-button class="resource-soft-button" @click="loadResources()">重新加载</el-button>
    </EmptyState>
    <EmptyState v-else-if="!resources.length" class="resource-empty" icon="book-open" :title="emptyTitle">
      <el-button v-if="hasSearchContext" class="resource-soft-button" @click="clearSearch">清除搜索</el-button>
    </EmptyState>
    <ul v-else ref="resourceGrid" class="resource-grid" aria-label="资源列表">
      <ResourceCard
        v-for="item in resources"
        :key="item.id"
        :item="item"
        :is-admin-tab="activeTab === 'admin'"
        :is-admin="userStore.isAdmin"
        :bookmark-loading="bookmarkPending.has(item.id)"
        :status-loading="statusPending.has(item.id)"
        :delete-loading="deletePending.has(item.id)"
        @open="openSource"
        @info="openInfo"
        @toggle-bookmark="toggleBookmark"
        @change-status="changeResourceStatus"
        @edit="openAdminEdit"
        @delete="deleteResource"
      />
    </ul>

    <div
      v-if="!loading && !loadError && total > RESOURCE_PAGE_SIZE && !showRecommendations"
      class="resource-pagination"
    >
      <el-pagination
        :current-page="currentPage"
        :page-size="RESOURCE_PAGE_SIZE"
        :pager-count="5"
        layout="prev, pager, next"
        :total="total"
        @current-change="changePage"
      />
    </div>

    <ResourceSourceDrawer
      :model-value="sourceVisible"
      :start-page="readerStartPage"
      :reader-info="route.query.info === 'reader'"
      @update:model-value="!$event && dismissSource()"
      @update:start-page="onReaderPage"
      @update:reader-info="toggleReaderInfo"
      :detail="detail"
      :target-id="detailTargetId"
      :loading="detailLoading"
      :error="detailError"
      :initial-info="detailInitialInfo"
      :is-admin-tab="activeTab === 'admin'"
      :is-admin="userStore.isAdmin"
      :importing-id="importingId"
      :bookmark-loading="Boolean(detail && bookmarkPending.has(detail.id))"
      :status-loading="Boolean(detail && statusPending.has(detail.id))"
      :ocr-loading="Boolean(detail && ocrPending.has(detail.id))"
      :delete-loading="Boolean(detail && deletePending.has(detail.id))"
      @closed="closeSource"
      @reload="loadDetail"
      @start-learning="startLearning"
      @quick-study="quickStudyResource"
      @toggle-bookmark="toggleBookmark"
      @change-status="changeResourceStatus"
      @trigger-ocr="triggerResourceOcr"
      @edit="openAdminEdit"
      @delete="deleteResource"
      @clear-question-cache="clearResourceQuestionCache"
    />

    <AdminResourceUploadDialog
      v-if="userStore.isAdmin"
      v-model="uploadDialogVisible"
      @uploaded="handleAdminUploaded"
      @batch-uploaded="handleAdminBatchUploaded"
    />

    <AdminResourceEditDialog
      v-if="userStore.isAdmin"
      v-model="editDialogVisible"
      :resource="editingResource"
      @updated="handleAdminUpdated"
    />
  </section>
</template>

<script setup lang="ts">
import { computed, onUnmounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { RouterLink, useRoute, useRouter, type LocationQueryRaw } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import PageBackButton from '@/components/layout/PageBackButton.vue'
import EmptyState from '@/components/EmptyState.vue'
import AdminResourceEditDialog from '@/components/resources/AdminResourceEditDialog.vue'
import AdminResourceUploadDialog from '@/components/resources/AdminResourceUploadDialog.vue'
import ResourceCard from '@/components/resources/ResourceCard.vue'
import RecentReadingStrip from '@/components/resources/RecentReadingStrip.vue'
import ResourceSourceDrawer from '@/components/resources/ResourceSourceDrawer.vue'
import type { RecentReadingItem } from '@/composables/useRecentReading'
import {
  RESOURCE_BROWSE_KINDS,
  RESOURCE_HOT_SUBJECT_COUNT,
  RESOURCE_PAGE_SIZE,
  RESOURCE_SORT_OPTIONS,
  RESOURCE_STATUS_OPTIONS,
  RESOURCE_SUBJECTS,
  resolveOpenBookPdfUrl,
  resolveOpenBookTextUrl,
  stringQuery,
  type MutationOverride,
  type ResourceTab
} from '@/components/resources/resourceHelpers'
import { useUserStore } from '@/stores/user'
import { useAssistantReturn } from '@/composables/useAssistantReturn'
import { popLayer, previousWorkspace, pushLayer, readingPage, replacePage } from '@/utils/overlayHistory'
import { useLatestRequest } from '@/composables/useLatestRequest'
import { useLoginPrompt } from '@/composables/useLoginPrompt'
import { confirmDanger } from '@/utils/confirm'
import { getErrorMessage } from '@/utils/errorMessage'
import { knowledgePointPracticeReason } from '@/utils/knowledgePractice'
import {
  clearAdminResourceQuestionTemplatesApi,
  deleteAdminResourceApi,
  getResourceAdminDetailApi,
  getResourceAdminPageApi,
  getResourceDetailApi,
  getResourceMetadataApi,
  getResourcePageApi,
  getResourceRecommendationsApi,
  importResourceApi,
  setResourceBookmarkApi,
  setResourceStatusApi,
  triggerAdminResourceOcrApi,
  type ResourceKind,
  type ResourceSortBy,
  type ResourceStatus,
  type ResourceVO
} from '@/api/modules/resource'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const { openLoginPrompt } = useLoginPrompt()

const keyword = computed(() => stringQuery(route.query.keyword).trim().slice(0, 100))
const keywordInput = ref(keyword.value)
const searchInput = ref<{ focus: () => void }>()
const knowledgePoint = computed(() => stringQuery(route.query.knowledgePoint).trim())
const subject = computed(() => stringQuery(route.query.subject).trim())
const resourceKind = computed(
  () => RESOURCE_BROWSE_KINDS.find((kind) => kind.value === route.query.resourceKind)?.value
)
const accessMode = computed(() => {
  if (route.query.tab === 'admin') return undefined
  return route.query.accessMode === 'OPEN_RESOURCE' ? route.query.accessMode : undefined
})
const sortBy = computed<ResourceSortBy>(
  () => RESOURCE_SORT_OPTIONS.find((item) => item.value === route.query.sortBy)?.value || 'DEFAULT'
)
const subjectsExpanded = ref(false)
const displayedSubjects = computed(() => {
  if (subjectsExpanded.value) return RESOURCE_SUBJECTS
  const hot = RESOURCE_SUBJECTS.slice(0, RESOURCE_HOT_SUBJECT_COUNT)
  if (!subject.value || hot.some((item) => item.value === subject.value)) return hot
  const active = RESOURCE_SUBJECTS.find((item) => item.value === subject.value)
  return active ? [...hot, active] : hot
})
const hiddenSubjectCount = computed(() => Math.max(0, RESOURCE_SUBJECTS.length - RESOURCE_HOT_SUBJECT_COUNT))

const practiceTarget = computed(() => {
  const materialId = Number(route.query.practiceMaterialId)
  return !knowledgePointPracticeReason(knowledgePoint.value) && Number.isSafeInteger(materialId) && materialId > 0
    ? { path: '/quiz', query: { materialId: String(materialId), knowledgePoint: knowledgePoint.value, generate: '1' } }
    : undefined
})

const activeTab = computed<ResourceTab>(() => {
  if (route.query.tab === 'admin' && userStore.isAdmin) return 'admin'
  return 'featured'
})

const linkedResourceId = computed(() => {
  const value = stringQuery(route.query.resourceId)
  const id = Number(value)
  return /^[1-9]\d*$/.test(value) && Number.isSafeInteger(id) ? id : undefined
})

const linkedBookPage = computed(() => linkedResourceId.value ? readingPage(route.query.page) : undefined)

const currentPage = computed(() => {
  const page = Number(linkedResourceId.value ? route.query.listPage : route.query.page)
  return Number.isSafeInteger(page) && page > 0 ? page : 1
})

const adminStatus = computed<ResourceStatus>(
  () => RESOURCE_STATUS_OPTIONS.find((item) => item.value === route.query.status)?.value || 'DRAFT'
)

const showRecommendations = computed(
  () =>
    activeTab.value === 'featured' &&
    Boolean(knowledgePoint.value) &&
    !keyword.value &&
    !subject.value &&
    !resourceKind.value &&
    !accessMode.value
)

const hasSearchContext = computed(() =>
  Boolean(
    keyword.value ||
    resourceKind.value ||
    accessMode.value ||
    (activeTab.value !== 'admin' && (knowledgePoint.value || subject.value))
  )
)

const emptyTitle = computed(() => {
  if (hasSearchContext.value) return '没有找到相关资源'
  if (activeTab.value === 'admin') return '暂无这类资源'
  return '资源正在准备中'
})

const knowledgePointHint = computed(() => {
  if (!knowledgePoint.value) return ''
  if (loading.value) return '正在为你匹配相关学习资料…'
  if (!resources.value.length) return '公共资源库暂未收录该知识点的专章资料，可直接去专项出题练习或查看全部资料。'
  const hasDirectMatch = resources.value.some(
    (item) =>
      item.recommendationReason?.includes(knowledgePoint.value) ||
      `${item.title} ${item.summary || ''} ${(item.knowledgePoints || []).join(' ')}`
        .toLowerCase()
        .includes(knowledgePoint.value.toLowerCase())
  )
  return hasDirectMatch
    ? `已为你优先筛选出 ${resources.value.length} 份与「${knowledgePoint.value}」相关的补强资料。`
    : `资源库暂未收录该细粒度知识点的专章，已为你推荐 ${resources.value.length} 份相近核心教材供拓展复习。`
})

const resources = ref<ResourceVO[]>([])
const resourceGrid = ref<HTMLElement>()
const total = ref(0)
const loading = ref(true)
const refreshing = ref(false)
const loadError = ref(false)
const sourceVisible = ref(false)
const detail = ref<ResourceVO | null>(null)
const readerStartPage = ref<number>()
const detailTargetId = ref<number | null>(null)
const detailInitialInfo = ref(false)
const detailLoading = ref(false)
const detailError = ref(false)
const uploadDialogVisible = ref(false)
const editDialogVisible = ref(false)
const editingResource = ref<ResourceVO | null>(null)

const openAdminEdit = (item: ResourceVO) => {
  if (!userStore.isAdmin) return
  editingResource.value = item
  editDialogVisible.value = true
}

const handleAdminUpdated = (updated: ResourceVO) => {
  resources.value = resources.value.map((row) => (row.id === updated.id ? { ...row, ...updated } : row))
  if (detail.value?.id === updated.id) {
    detail.value = { ...detail.value, ...updated }
  }
}
const importingId = ref<number | null>(null)
const bookmarkPending = reactive(new Set<number>())
const inFlightBookmarkRequests = new Set<Promise<unknown>>()
const statusPending = reactive(new Set<number>())
const ocrPending = reactive(new Set<number>())
const deletePending = reactive(new Set<number>())
let ocrPollTimer: number | null = null
let ocrPollVersion = 0

const stopOcrPolling = () => {
  ocrPollVersion++
  if (ocrPollTimer !== null) {
    window.clearTimeout(ocrPollTimer)
    ocrPollTimer = null
  }
}
const bookmarkOverrides = new Map<number, MutationOverride<boolean>>()
const statusOverrides = new Map<number, MutationOverride<ResourceStatus>>()
let mutationVersion = 0
const listRequest = useLatestRequest()
const detailRequest = useLatestRequest()
let searchTimer: ReturnType<typeof setTimeout> | undefined
let disposed = false

const cancelSearch = () => {
  if (searchTimer !== undefined) clearTimeout(searchTimer)
  searchTimer = undefined
}

const hydrateResource = (item: ResourceVO, requestVersion: number): ResourceVO => {
  const bookmark = bookmarkOverrides.get(item.id)
  const status = statusOverrides.get(item.id)
  // 只保护在途写入或 GET 发起后发生的变更；写完后新发起的 GET 采用服务器数据。
  return {
    ...item,
    bookmarked: bookmark && (bookmark.pending || bookmark.version > requestVersion) ? bookmark.value : item.bookmarked,
    status: status && (status.pending || status.version > requestVersion) ? status.value : item.status
  }
}

const updateQuery = async (patch: LocationQueryRaw) => {
  cancelSearch()
  const query = { ...route.query, ...patch }
  if (router.resolve({ path: route.path, query }).fullPath === route.fullPath) {
    await loadResources()
  } else {
    await router.replace({ path: route.path, query })
  }
}

const submitSearch = () => updateQuery({ keyword: keywordInput.value.trim() || undefined, page: undefined })
const clearKeyword = () => {
  if (!keywordInput.value) return
  cancelSearch()
  keywordInput.value = ''
  searchInput.value?.focus()
  return submitSearch()
}
const changeTab = (tab: ResourceTab) => {
  if (tab === 'admin' && !userStore.isAdmin) return
  sourceVisible.value = false
  return updateQuery({
    tab: tab === 'featured' ? undefined : tab,
    resourceKind: undefined,
    subject: subject.value || undefined,
    knowledgePoint: knowledgePoint.value || undefined,
    practiceMaterialId: route.query.practiceMaterialId,
    accessMode: tab === 'admin' ? undefined : accessMode.value,
    keyword: keywordInput.value.trim() || undefined,
    page: undefined
  })
}
const changeStatusFilter = (status: ResourceStatus) => updateQuery({ status, page: undefined })
const changeKind = (kind?: ResourceKind) => {
  sourceVisible.value = false
  return updateQuery({
    tab: undefined,
    resourceKind: kind,
    keyword: keywordInput.value.trim() || undefined,
    page: undefined
  })
}
const changeSubject = (value: string) =>
  updateQuery({
    subject: value || undefined,
    keyword: keywordInput.value.trim() || undefined,
    knowledgePoint: undefined,
    practiceMaterialId: undefined,
    page: undefined
  })
const changeSortBy = (value: ResourceSortBy) =>
  updateQuery({
    sortBy: value && value !== 'DEFAULT' ? value : undefined,
    page: undefined
  })
const changePage = (page: number) => updateQuery({ page: page > 1 ? String(page) : undefined })
const clearKnowledgePoint = () =>
  updateQuery({ knowledgePoint: undefined, practiceMaterialId: undefined, page: undefined })
const clearSearch = () =>
  updateQuery({
    keyword: undefined,
    knowledgePoint: undefined,
    practiceMaterialId: undefined,
    subject: undefined,
    resourceKind: undefined,
    accessMode: undefined,
    page: undefined
  })

const loadResources = async (manualRefresh = false) => {
  if (disposed) return
  if (keywordInput.value.trim() !== keyword.value) {
    await submitSearch()
    return
  }
  const requestId = listRequest.begin()
  refreshing.value = manualRefresh
  loading.value = true
  loadError.value = false
  const requestVersion = mutationVersion
  try {
    if (showRecommendations.value) {
      const response = await getResourceRecommendationsApi({ knowledgePoint: knowledgePoint.value, limit: 3 })
      if (disposed || !listRequest.isLatest(requestId)) return
      resources.value = (response.data.data || []).map((item) => hydrateResource(item, requestVersion))
      total.value = resources.value.length
    } else {
      const response =
        activeTab.value === 'admin' && userStore.isAdmin
          ? await getResourceAdminPageApi({
              keyword: keyword.value || undefined,
              status: adminStatus.value,
              resourceKind: resourceKind.value,
              accessMode: accessMode.value,
              current: currentPage.value,
              size: RESOURCE_PAGE_SIZE
            })
          : await getResourcePageApi({
              keyword: keyword.value || knowledgePoint.value || undefined,
              subject: subject.value || undefined,
              resourceKind: resourceKind.value,
              accessMode: accessMode.value,
              sortBy: sortBy.value !== 'DEFAULT' ? sortBy.value : undefined,
              bookmarkedOnly: false,
              current: currentPage.value,
              size: RESOURCE_PAGE_SIZE
            })
      if (disposed || !listRequest.isLatest(requestId)) return
      const data = response.data.data
      total.value = data.total || 0
      const lastPage = Math.max(1, Math.ceil(total.value / RESOURCE_PAGE_SIZE))
      if (currentPage.value > lastPage) {
        // 深链中的 page 是书页。列表缩水时只校正列表分页，不更改阅读位置。
        await updateQuery({ [linkedResourceId.value ? 'listPage' : 'page']: lastPage > 1 ? String(lastPage) : undefined })
        return
      }
      resources.value = (data.records || []).map((item) => hydrateResource(item, requestVersion))
    }
    if (manualRefresh) ElMessage.success('资源已刷新')
  } catch {
    if (!disposed && listRequest.isLatest(requestId)) {
      loadError.value = true
      if (manualRefresh) ElMessage.error('刷新失败，请稍后重试')
    }
  } finally {
    if (!disposed && listRequest.isLatest(requestId)) {
      loading.value = false
      refreshing.value = false
    }
  }
}

const updateBookmark = (id: number, bookmarked: boolean, pending: boolean, countDelta = 0) => {
  bookmarkOverrides.set(id, { value: bookmarked, version: ++mutationVersion, pending })
  resources.value = resources.value.map((item) =>
    item.id === id
      ? {
          ...item,
          bookmarked,
          bookmarkCount: Math.max(0, (item.bookmarkCount ?? 0) + countDelta)
        }
      : item
  )
  if (detail.value?.id === id) {
    detail.value = {
      ...detail.value,
      bookmarked,
      bookmarkCount: Math.max(0, (detail.value.bookmarkCount ?? 0) + countDelta)
    }
  }
}

const syncItemMetrics = (updated: ResourceVO) => {
  resources.value = resources.value.map((item) =>
    item.id === updated.id
      ? {
          ...item,
          viewCount: updated.viewCount ?? item.viewCount,
          bookmarkCount: updated.bookmarkCount ?? item.bookmarkCount
        }
      : item
  )
}

const handleAdminUploaded = async (created: ResourceVO) => {
  if (created.status === 'DRAFT' && activeTab.value !== 'admin') {
    await updateQuery({ tab: 'admin', status: 'DRAFT', page: undefined })
    return
  }
  await loadResources()
}

const handleAdminBatchUploaded = async (createdList: ResourceVO[]) => {
  if (!createdList.length) return
  if (createdList.length === 1) {
    await handleAdminUploaded(createdList[0])
    return
  }
  const allDrafts = createdList.every((item) => item.status === 'DRAFT')
  if (allDrafts && activeTab.value !== 'admin') {
    await updateQuery({ tab: 'admin', status: 'DRAFT', page: undefined })
    return
  }
  await loadResources()
}

const reloadAfterRemoval = async (id: number) => {
  const remaining = resources.value.filter((item) => item.id !== id)
  if (remaining.length < resources.value.length) {
    resources.value = remaining
    total.value = Math.max(0, total.value - 1)
  }
  if (!remaining.length && currentPage.value > 1) await changePage(currentPage.value - 1)
  else await loadResources()
}

const syncMaterialId = (id: number, materialId: number) => {
  resources.value = resources.value.map((row) => (row.id === id ? { ...row, materialId } : row))
  if (detail.value?.id === id) detail.value = { ...detail.value, materialId }
}

const toggleBookmark = async (item: ResourceVO) => {
  if (!userStore.token) {
    openLoginPrompt({
      title: '登录后收藏学习资料',
      description: `登录后可将《${item.title}》加入个人收藏，随时继续阅读。`,
      redirect: route.fullPath
    })
    return
  }
  if (bookmarkPending.has(item.id) || disposed) return
  const previous = item.bookmarked
  const delta = previous ? -1 : 1
  bookmarkPending.add(item.id)
  updateBookmark(item.id, !previous, true, delta)
  const requestPromise = setResourceBookmarkApi(item.id, !previous)
  inFlightBookmarkRequests.add(requestPromise)
  try {
    const response = await requestPromise
    if (disposed) return
    updateBookmark(item.id, !previous, false, 0)
    const materialId = Number(response.data.data?.materialId)
    if (previous) {
      ElMessage.success(item.materialId ? '已取消收藏，已导入的资料仍会保留' : '已取消收藏')
    } else if (Number.isSafeInteger(materialId) && materialId > 0) {
      syncMaterialId(item.id, materialId)
      ElMessage.success('已收藏并加入「我的资料」')
    } else if (item.resourceType === 'EXTERNAL') {
      ElMessage.success('已收藏，可继续前往原站阅读')
    } else if (item.ocrStatus === 'FAILED') {
      ElMessage.success('已收藏，文字识别失败，暂未导入「我的资料」')
    } else if (item.ocrStatus === 'PENDING' || item.ocrStatus === 'PROCESSING') {
      ElMessage.success('已收藏，文字识别完成后将自动导入「我的资料」')
    } else {
      ElMessage.success('已收藏')
    }
  } catch {
    if (disposed) return
    updateBookmark(item.id, previous, false, -delta)
    ElMessage.error('收藏未保存，请重试')
  } finally {
    inFlightBookmarkRequests.delete(requestPromise)
    bookmarkPending.delete(item.id)
  }
}

const startLearning = async (item: ResourceVO) => {
  if (!userStore.token) {
    openLoginPrompt({
      title: '登录后导入资料开始学习',
      description: `登录账号后可将《${item.title}》导入个人资料库，开启 AI 总结、出题与错题复盘。`,
      redirect: route.fullPath
    })
    return
  }
  if (disposed || importingId.value !== null || item.resourceType !== 'INTERNAL' || item.status !== 'PUBLISHED') return
  importingId.value = item.id
  const practiceMaterialId = Number(route.query.practiceMaterialId)
  const returnContext = {
    from: 'resources',
    resourceId: String(item.id),
    knowledgePoint: knowledgePoint.value || undefined,
    resourceKeyword: keyword.value || undefined,
    resourceSubject: subject.value || undefined,
    resourceKind: resourceKind.value,
    resourceAccessMode: accessMode.value,
    resourceTab: activeTab.value === 'featured' ? undefined : activeTab.value,
    resourcePage: currentPage.value > 1 ? String(currentPage.value) : undefined,
    resourceStatus: activeTab.value === 'admin' ? adminStatus.value : undefined,
    practiceMaterialId:
      Number.isSafeInteger(practiceMaterialId) && practiceMaterialId > 0 ? String(practiceMaterialId) : undefined,
    resourceFrom: ['home', 'mastery'].includes(stringQuery(route.query.from))
      ? stringQuery(route.query.from)
      : undefined
  }
  try {
    const response = await importResourceApi(item.id)
    if (disposed) return
    const materialId = Number(response.data.data?.materialId)
    if (!Number.isSafeInteger(materialId) || materialId <= 0) throw new Error('invalid material')
    await router.push({ path: '/materials', query: { ...returnContext, materialId: String(materialId) } })
  } catch (error) {
    if (!disposed) ElMessage.error(getErrorMessage(error, '暂时无法开始学习，请重试'))
  } finally {
    if (!disposed) importingId.value = null
  }
}

const quickStudyResource = async (item: ResourceVO, target: 'summary' | 'quiz' | 'extract', currentPage?: number) => {
  if (!userStore.token) {
    const titleMap = {
      summary: '登录后生成学习总结',
      quiz: '登录后生成练习题集',
      extract: '登录后转为在线题集'
    }
    const descMap = {
      summary: `登录账号后将自动导入《${item.title}》到我的资料，并立即为你生成学习总结。`,
      quiz: `登录账号后将自动导入《${item.title}》到我的资料，并立即为你生成练习题集。`,
      extract: `登录账号后将自动导入《${item.title}》并提取原题为可在线作答的题集。`
    }
    openLoginPrompt({
      title: titleMap[target],
      description: descMap[target],
      redirect: route.fullPath
    })
    return
  }
  if (disposed || importingId.value !== null || item.resourceType !== 'INTERNAL' || item.status !== 'PUBLISHED') return
  importingId.value = item.id
  try {
    let materialId = item.materialId
    const isPdf = Boolean(resolveOpenBookPdfUrl(item.documentUrl))
    // PDF 可能在收藏后才完成 OCR，重新导入能补齐旧资料的页码分段。
    if (!materialId || isPdf) {
      const response = await importResourceApi(item.id)
      if (disposed) return
      materialId = Number(response.data.data?.materialId)
      if (!Number.isSafeInteger(materialId) || materialId <= 0) throw new Error('invalid material')
      syncMaterialId(item.id, materialId)
    }
    if (disposed || !sourceVisible.value || detailTargetId.value !== item.id) return
    const query: Record<string, string> = {
      materialId: String(materialId), generate: '1', from: 'reader', readerId: String(item.id)
    }
    if (isPdf && currentPage && Number.isSafeInteger(currentPage) && currentPage > 0) {
      query.readerPage = String(currentPage)
    }
    if (target === 'extract') {
      query.mode = 'extract'
      if (currentPage && Number.isSafeInteger(currentPage) && currentPage > 0) {
        query.startPage = String(currentPage)
        query.endPage = String(currentPage)
      } else if (isPdf) {
        query.scope = 'PAGE_RANGE'
      }
    }
    await router.push({
      path: target === 'summary' ? '/summary' : '/quiz',
      query
    })
  } catch (error) {
    if (!disposed) ElMessage.error(getErrorMessage(error, '自动导入资料失败，请稍后重试'))
  } finally {
    if (!disposed) importingId.value = null
  }
}

const loadDetail = async (id: number) => {
  if (disposed) return
  const requestId = detailRequest.begin()
  const requestVersion = mutationVersion
  const candidate = resources.value.find((item) => item.id === id)
  // 若列表项已包含完整直读信息（如 PDF 或独立全文），先用列表数据即时进入全屏阅读器，避免先闪现一个居中小弹窗再切全屏。
  const hasInstantStaticDoc = Boolean(
    candidate &&
      !detailInitialInfo.value &&
      (resolveOpenBookPdfUrl(candidate.documentUrl) || resolveOpenBookTextUrl(candidate.documentUrl))
  )
  detailLoading.value = !hasInstantStaticDoc
  detailError.value = false
  detail.value = hasInstantStaticDoc && candidate ? hydrateResource(candidate, requestVersion) : null
  try {
    if (activeTab.value === 'admin' && userStore.isAdmin) {
      const response = await getResourceAdminDetailApi(id)
      if (disposed || !sourceVisible.value || !detailRequest.isLatest(requestId)) return
      detail.value = hydrateResource(response.data.data, requestVersion)
      return
    }

    if (candidate) {
      // PDF 与独立托管完整文本文件直接按静态资源流式加载，只请求轻量元数据；其余站内教材拉取全文。
      const hasStaticDoc = Boolean(
        resolveOpenBookPdfUrl(candidate.documentUrl) || resolveOpenBookTextUrl(candidate.documentUrl)
      )
      const response = hasStaticDoc ? await getResourceMetadataApi(id) : await getResourceDetailApi(id)
      if (disposed || !sourceVisible.value || !detailRequest.isLatest(requestId)) return
      const hydrated = hydrateResource(response.data.data, requestVersion)
      detail.value = hydrated
      syncItemMetrics(hydrated)
      return
    }

    const metaResponse = await getResourceMetadataApi(id)
    if (disposed || !sourceVisible.value || !detailRequest.isLatest(requestId)) return
    const meta = hydrateResource(metaResponse.data.data, requestVersion)
    syncItemMetrics(meta)
    const metaHasStaticDoc = Boolean(resolveOpenBookPdfUrl(meta.documentUrl) || resolveOpenBookTextUrl(meta.documentUrl))
    if (!metaHasStaticDoc && meta.resourceType === 'INTERNAL') {
      const fullResponse = await getResourceDetailApi(id)
      if (disposed || !sourceVisible.value || !detailRequest.isLatest(requestId)) return
      const hydrated = hydrateResource(fullResponse.data.data, requestVersion)
      detail.value = hydrated
      syncItemMetrics(hydrated)
      return
    }
    detail.value = meta
  } catch {
    if (!disposed && detailRequest.isLatest(requestId)) detailError.value = true
  } finally {
    if (!disposed && detailRequest.isLatest(requestId)) detailLoading.value = false
  }
}

const openResource = (id: number, page?: number, info = false) => {
  cancelSearch()
  return pushLayer(router, 'reader', {
    resourceId: String(id),
    page: page && page > 0 ? String(page) : undefined,
    listPage: currentPage.value > 1 ? String(currentPage.value) : undefined,
    info: info ? '1' : undefined
  })
}

const openSource = (item: ResourceVO) => openResource(item.id)
const openRecent = (recent: RecentReadingItem) => openResource(recent.resourceId, recent.currentPage)
const openInfo = (item: ResourceVO) => openResource(item.id, undefined, true)

const onReaderPage = (page?: number) => {
  if (!sourceVisible.value || route.path !== '/resources' || linkedResourceId.value !== detailTargetId.value) return
  readerStartPage.value = page
  if (route.query.info !== 'reader') void replacePage(router, page)
}

const toggleReaderInfo = (open: boolean) => {
  if (!sourceVisible.value || route.path !== '/resources' || linkedResourceId.value !== detailTargetId.value) return
  if (open) {
    void pushLayer(router, 'readerInfo', { info: 'reader' })
  } else if (route.query.info === 'reader' && !popLayer(router, 'readerInfo')) {
    void router.replace({ path: route.path, hash: route.hash, query: { ...route.query, info: undefined } })
  }
}

const { requestReturnToAssistant } = useAssistantReturn()

// 首次阅读会在列表上方插入「最近阅读」，只恢复原 scrollY 会把用户正在浏览的卡片推下去。
let listPosition: { key: string; gridTop: number; scrollY: number } | undefined

// 浏览器后退同样会触发弹窗的 closed 事件。待弹窗退出后再校正位置，不额外导航。
const closeSource = () => {
  if (sourceVisible.value) return
  const position = listPosition
  listPosition = undefined
  if (position && route.path === '/resources' && position.key === listKey.value && resourceGrid.value) {
    const delta = resourceGrid.value.getBoundingClientRect().top - position.gridTop
    const top = position.scrollY === 0 ? 0 : Math.max(0, window.scrollY + delta)
    if (Math.abs(top - window.scrollY) >= 1) window.scrollTo({ top, behavior: 'auto' })
  }
  detailRequest.invalidate()
  detail.value = null
  detailTargetId.value = null
  detailInitialInfo.value = false
  detailLoading.value = false
  readerStartPage.value = undefined
}

const dismissSource = async (removed = false) => {
  if (!sourceVisible.value || route.path !== '/resources') return
  sourceVisible.value = false
  if (!removed && popLayer(router, 'reader')) return
  const cameFromAssistant = route.query.from === 'assistant'
  if (cameFromAssistant && previousWorkspace(router)) {
    router.back()
    return
  }
  const query = { ...route.query }
  delete query.resourceId
  query.page = query.listPage
  delete query.listPage
  delete query.info
  if (cameFromAssistant) delete query.from
  await router.replace({ path: '/resources', query, hash: route.hash, state: { openLayer: null } })
  if (cameFromAssistant) requestReturnToAssistant(true)
}

const triggerResourceOcr = async (item: ResourceVO) => {
  if (!userStore.isAdmin || disposed || ocrPending.has(item.id)) return
  ocrPending.add(item.id)
  try {
    const resp = await triggerAdminResourceOcrApi(item.id)
    if (disposed) return
    const updated = resp.data.data
    if (updated) {
      if (detail.value?.id === item.id) detail.value = updated
      resources.value = resources.value.map((row) =>
        row.id === item.id ? { ...row, ocrStatus: updated.ocrStatus, ocrMessage: updated.ocrMessage } : row
      )
    }
    ElMessage.success('已提交后台本地 OCR 任务，完成后将自动生成双层可搜索 PDF')
    scheduleOcrPoll(item.id)
  } catch (err: unknown) {
    if (disposed) return
    const e = err as { response?: { data?: { message?: string } }; message?: string }
    ElMessage.error(e?.response?.data?.message || e?.message || '触发 OCR 失败，请确认已启用 OCRmyPDF 引擎')
  } finally {
    ocrPending.delete(item.id)
  }
}

const scheduleOcrPoll = (id: number, failures = 0) => {
  if (disposed || !sourceVisible.value || detailTargetId.value !== id) return
  stopOcrPolling()
  const pollVersion = ocrPollVersion
  ocrPollTimer = window.setTimeout(async () => {
    ocrPollTimer = null
    if (disposed || !sourceVisible.value || detailTargetId.value !== id) return
    try {
      const resp = userStore.isAdmin
        ? await getResourceAdminDetailApi(id)
        : await getResourceMetadataApi(id, { recordView: false })
      if (pollVersion !== ocrPollVersion || disposed || !sourceVisible.value || detailTargetId.value !== id) return
      const latest = resp.data.data
      if (latest?.id === id) {
        detail.value = { ...(detail.value || latest), ...latest }
        resources.value = resources.value.map((row) =>
          row.id === id
            ? { ...row, ocrStatus: latest.ocrStatus, ocrMessage: latest.ocrMessage, contentLength: latest.contentLength,
                materialId: latest.materialId ?? row.materialId }
            : row
        )
        if (latest.ocrStatus === 'PENDING' || latest.ocrStatus === 'PROCESSING') {
          scheduleOcrPoll(id)
        } else if (latest.ocrStatus === 'COMPLETED') {
          ElMessage.success(`《${latest.title}》后台 OCR 已完成，已升级为双层可搜索 PDF`)
        }
      }
    } catch {
      if (pollVersion !== ocrPollVersion || disposed || !sourceVisible.value || detailTargetId.value !== id) return
      if (failures < 3) scheduleOcrPoll(id, failures + 1)
      else ElMessage.error('暂时无法更新文字识别进度，请稍后重新打开教材查看')
    }
  }, Math.min(30000, 5000 * 2 ** failures))
}

const deleteResource = async (item: ResourceVO) => {
  if (!userStore.isAdmin || disposed || deletePending.has(item.id)) return
  const confirmed = await confirmDanger(
    `确认永久删除《${item.title}》吗？将一并清理托管文件与收藏记录，但不会删除用户已导入个人资料库的副本。`,
    { title: '删除公共资源', confirmText: '确认删除' }
  )
  if (!confirmed || !userStore.isAdmin || disposed) return
  deletePending.add(item.id)
  try {
    await deleteAdminResourceApi(item.id)
    if (disposed) return
    if (detail.value?.id === item.id || detailTargetId.value === item.id) {
      stopOcrPolling()
      await dismissSource(true)
    }
    ElMessage.success(`已删除《${item.title}》`)
    await reloadAfterRemoval(item.id)
  } catch (err: unknown) {
    if (disposed) return
    const e = err as { response?: { data?: { message?: string } }; message?: string }
    ElMessage.error(e?.response?.data?.message || e?.message || '删除失败，请重试')
  } finally {
    deletePending.delete(item.id)
  }
}

const clearResourceQuestionCache = async (item: ResourceVO) => {
  if (!userStore.isAdmin || disposed) return
  const confirmed = await confirmDanger(
    `确认清除《${item.title}》的共享原题提取缓存吗？不影响用户已生成的个人题集，后续用户提取原题时将重新调用模型生成。`,
    { title: '清除共享原题缓存', confirmText: '确认清除' }
  )
  if (!confirmed || !userStore.isAdmin || disposed) return
  try {
    const resp = await clearAdminResourceQuestionTemplatesApi(item.id)
    if (disposed) return
    ElMessage.success(resp.data.message || '已清除共享原题缓存')
  } catch (err: unknown) {
    if (disposed) return
    const e = err as { response?: { data?: { message?: string } }; message?: string }
    ElMessage.error(e?.response?.data?.message || e?.message || '清除缓存失败，请重试')
  }
}

const changeResourceStatus = async (item: ResourceVO, status: ResourceStatus) => {
  if (!userStore.isAdmin || disposed || statusPending.has(item.id)) return
  statusPending.add(item.id)
  try {
    if (
      status === 'WITHDRAWN' &&
      !(await confirmDanger('下架后将不再推荐这份资源。', { title: '下架资源', confirmText: '确认下架' }))
    )
      return
    if (!userStore.isAdmin || disposed) return
    await setResourceStatusApi(item.id, { status })
    if (disposed) return
    statusOverrides.set(item.id, { value: status, version: ++mutationVersion, pending: false })
    if (detail.value?.id === item.id) detail.value = { ...detail.value, status }
    ElMessage.success(status === 'PUBLISHED' ? '已上架' : '已下架')
    if (activeTab.value === 'admin' && adminStatus.value !== status) await reloadAfterRemoval(item.id)
    else await loadResources()
  } catch {
    if (!disposed) ElMessage.error('操作未完成，请重试')
  } finally {
    statusPending.delete(item.id)
  }
}

const listKey = computed(() =>
  JSON.stringify({
    tab: activeTab.value,
    keyword: keyword.value,
    knowledgePoint: knowledgePoint.value,
    subject: subject.value,
    resourceKind: resourceKind.value,
    accessMode: accessMode.value,
    sortBy: sortBy.value,
    status: adminStatus.value,
    page: currentPage.value
  })
)

watch(
  keywordInput,
  (value) => {
    const hadPendingSearch = searchTimer !== undefined
    cancelSearch()
    if (value.trim() === keyword.value) {
      if (hadPendingSearch) void loadResources()
      return
    }
    listRequest.invalidate()
    refreshing.value = false
    loading.value = true
    searchTimer = setTimeout(() => {
      void submitSearch()
    }, 360)
  },
  { flush: 'sync' }
)

watch(
  listKey,
  () => {
    if (route.path !== '/resources') return
    cancelSearch()
    keywordInput.value = keyword.value
    void loadResources()
  },
  { immediate: true, flush: 'sync' }
)

// currentPage 只表示列表分页，打开阅读器、翻书或关闭资料详情都不回顶。
watch(currentPage, () => {
  if (route.path === '/resources' && !linkedResourceId.value) window.scrollTo({ top: 0, behavior: 'auto' })
})

watch(
  () => userStore.isAdmin,
  (isAdmin) => {
    if (!isAdmin && route.query.tab === 'admin') {
      sourceVisible.value = false
      closeSource()
      void updateQuery({
        tab: undefined, status: undefined, page: undefined, resourceId: undefined, listPage: undefined, info: undefined
      })
    }
  },
  { immediate: true }
)

watch(sourceVisible, (visible) => {
  if (!visible) {
    detailRequest.invalidate()
    stopOcrPolling()
  }
})

watch(
  () => [sourceVisible.value, detail.value?.id, detail.value?.ocrStatus] as const,
  ([visible, id, status]) => {
    if (visible && id && (status === 'PENDING' || status === 'PROCESSING')) {
      scheduleOcrPoll(id)
    } else if (!visible || (status !== 'PENDING' && status !== 'PROCESSING')) {
      stopOcrPolling()
    }
  }
)

watch(activeTab, () => {
  sourceVisible.value = false
  closeSource()
})

watch(
  [linkedResourceId, linkedBookPage, () => route.query.info, activeTab],
  ([id], [previousId]) => {
    if (route.path !== '/resources') return
    if (!id) {
      if (previousId) sourceVisible.value = false
      return
    }
    if (!previousId && resourceGrid.value) {
      listPosition = { key: listKey.value, gridTop: resourceGrid.value.getBoundingClientRect().top, scrollY: window.scrollY }
    }
    readerStartPage.value = linkedBookPage.value
    detailInitialInfo.value = route.query.info === '1'
    if (sourceVisible.value && detailTargetId.value === id) return
    detailTargetId.value = id
    sourceVisible.value = true
    void loadDetail(id)
  },
  { immediate: true }
)

onUnmounted(() => {
  disposed = true
  stopOcrPolling()
  cancelSearch()
  listRequest.invalidate()
  detailRequest.invalidate()
})
</script>

<style scoped>
.resource-view {
  max-width: none;
  margin-inline: auto;
}
.resource-search {
  margin-bottom: 12px;
}
.resource-search :deep(.el-input__wrapper) {
  min-height: 46px;
  border-radius: 12px;
}
.resource-filters {
  display: flex;
  flex-direction: column;
}
.resource-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 12px;
}
.resource-toolbar__right {
  display: flex;
  align-items: center;
  gap: 8px;
}
@media (max-width: 760px) {
  /* 移动端：分类 Tab(1) → 学科条(2) → 左排序/右上传与刷新(3)，层次清晰不割裂 */
  .resource-toolbar {
    display: contents;
  }
  .resource-tabs {
    order: 1;
    flex-wrap: nowrap;
    overflow-x: auto;
    scrollbar-width: none;
    margin-bottom: 4px;
  }
  .resource-tabs::-webkit-scrollbar {
    display: none;
  }
  .resource-tabs button {
    flex-shrink: 0;
    min-height: 36px;
    white-space: nowrap;
  }
  .resource-subjects {
    order: 2;
    margin: 0 0 8px;
  }
  .resource-subjects button {
    min-height: 34px;
  }
  .resource-toolbar__actions {
    order: 3;
    width: 100%;
    justify-content: space-between;
    margin-bottom: 12px;
    padding-top: 2px;
  }
  .resource-toolbar__right {
    margin-left: auto;
  }
  .resource-sort-select {
    width: 112px;
  }
  .resource-sort-select :deep(.el-select__wrapper) {
    min-height: 32px;
    font-size: 13px;
  }
  .resource-upload-btn {
    height: 32px;
    padding: 0 11px;
    font-size: 12.5px;
  }
  .resource-toolbar__actions .resource-icon-button {
    width: 32px;
    height: 32px;
    min-width: 32px;
    min-height: 32px;
  }
}
.resource-tabs,
.resource-status-tabs {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px;
}
.resource-toolbar__actions {
  display: flex;
  align-items: center;
  flex: 0 0 auto;
  gap: 8px;
}
.resource-sort-select {
  width: 118px;
}
.resource-sort-select :deep(.el-select__wrapper) {
  min-height: 36px;
  border-radius: 10px;
}
.resource-upload-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 36px;
  padding: 0 14px;
  border: 0;
  border-radius: 10px;
  background: var(--nav-active, #1677ff);
  color: #ffffff;
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
  transition:
    opacity var(--duration-fast) ease,
    transform var(--duration-fast) ease;
}
.resource-upload-btn:hover {
  opacity: 0.9;
}
.resource-upload-btn:active {
  transform: scale(0.96);
}
.resource-search__clear {
  display: inline-grid;
  place-items: center;
  width: 28px;
  height: 28px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  color: var(--muted);
  background: transparent;
  cursor: pointer;
}
.resource-search__clear:hover {
  background: var(--bg-secondary);
  color: var(--text);
}
.resource-search__count {
  flex-shrink: 0;
  padding-left: 4px;
  font-size: 12px;
  color: var(--muted);
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}
.resource-tabs button,
.resource-status-tabs button {
  min-height: 44px;
  padding: 0 12px;
  border: 0;
  border-radius: 12px;
  background: transparent;
  color: var(--muted);
  font: inherit;
  font-size: 14px;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease,
    transform var(--duration-fast) ease;
}
.resource-tabs button:hover,
.resource-status-tabs button:hover {
  background: var(--bg-secondary);
  color: var(--nav-active, #1677ff);
}
.resource-tabs button:active,
.resource-status-tabs button:active {
  transform: scale(0.96);
}
.resource-tabs button[aria-pressed='true'] {
  background: var(--nav-active-soft, #eef5ff);
  color: var(--nav-active, #1677ff);
  font-weight: 600;
}
.resource-tabs button {
  min-width: 44px;
  padding-inline: 10px;
}
.resource-status-tabs {
  margin: 0 0 14px;
}
.resource-status-tabs button {
  padding-inline: 14px;
  font-size: 13px;
}
.resource-status-tabs button[aria-pressed='true'] {
  color: var(--nav-active, #1677ff);
  background: var(--nav-active-soft, #eef5ff);
  font-weight: 600;
}
.resource-subjects {
  display: flex;
  flex-wrap: nowrap;
  overflow-x: auto;
  scrollbar-width: none;
  gap: 3px;
  margin: -4px 0 14px;
}
.resource-subjects--expanded {
  flex-wrap: wrap;
  overflow-x: visible;
}
.resource-subjects__toggle {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  color: var(--nav-active, #1677ff) !important;
  font-weight: 500;
}
.resource-subjects button {
  flex-shrink: 0;
  min-width: 44px;
  min-height: 44px;
  padding: 0 9px;
  border: 0;
  border-radius: 10px;
  background: transparent;
  color: var(--muted);
  font: inherit;
  font-size: 13px;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease,
    transform var(--duration-fast) ease;
}
.resource-subjects button:hover {
  background: var(--bg-secondary);
  color: var(--nav-active, #1677ff);
}
.resource-subjects button:active {
  transform: scale(0.96);
}
.resource-subjects button[aria-pressed='true'] {
  color: var(--nav-active, #1677ff);
  background: var(--nav-active-soft, #eef5ff);
  font-weight: 600;
}
.resource-practice-link {
  display: inline-flex;
  align-items: center;
  flex-shrink: 0;
  height: 32px;
  padding: 0 12px;
  border-radius: 999px;
  background: var(--nav-active, var(--brand));
  color: #fff;
  font-size: 12.5px;
  font-weight: 600;
  text-decoration: none;
}
.resource-practice-link:hover {
  opacity: 0.92;
}
.resource-icon-button {
  display: inline-flex;
  flex: 0 0 44px;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  padding: 0;
  border: 0;
  border-radius: 12px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
}
.resource-icon-button:hover:not(:disabled) {
  background: var(--bg-secondary);
}
.resource-icon-button:disabled {
  opacity: 0.45;
  cursor: default;
}
.resource-icon-button[aria-busy='true'] .app-icon {
  animation: zx-spin 0.9s linear infinite;
}
.resource-context {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px 14px;
  margin: 0 0 16px;
  padding: 12px 16px;
  border: 1px solid color-mix(in srgb, var(--nav-active, var(--brand)) 24%, var(--line));
  border-radius: 14px;
  background: color-mix(in srgb, var(--nav-active, var(--brand)) 7%, var(--panel));
  color: var(--text);
  font-size: 13px;
  line-height: 1.55;
}
.resource-context__main {
  min-width: 0;
  flex: 1 1 260px;
}
.resource-context__title {
  display: block;
  color: var(--nav-active, var(--brand));
  font-size: 14px;
  font-weight: 600;
}
.resource-context__desc {
  margin: 2px 0 0;
  color: var(--text-secondary);
  font-size: 12.5px;
}
.resource-context__actions {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}
.resource-context__clear {
  height: 32px;
  padding: 0 12px;
  border: 1px solid var(--line-strong);
  border-radius: 999px;
  background: var(--panel);
  color: var(--text-secondary);
  font: inherit;
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
}
.resource-context__clear:hover {
  border-color: var(--nav-active, var(--brand));
  color: var(--nav-active, var(--brand));
}
.resource-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
  margin: 0;
  padding: 0;
  list-style: none;
}
.resource-card--loading {
  display: flex;
  flex-direction: column;
  overflow: hidden;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--panel);
}
.resource-card--loading .resource-card__body {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px 11px 12px;
}
:root .el-button.resource-soft-button {
  --el-button-text-color: var(--blue);
  --el-button-bg-color: var(--blue-soft);
  --el-button-border-color: transparent;
  --el-button-hover-text-color: var(--blue);
  --el-button-hover-bg-color: color-mix(in srgb, var(--blue) 15%, var(--panel));
  --el-button-hover-border-color: transparent;
  --el-button-active-text-color: var(--blue);
  --el-button-active-bg-color: color-mix(in srgb, var(--blue) 20%, var(--panel));
  --el-button-active-border-color: transparent;
  height: 44px;
  min-height: 44px;
  margin: 0;
  padding-inline: 16px;
  border-radius: 10px;
  font-size: 13px;
  box-shadow: none;
}
.resource-view button:not(.resource-card__open):focus-visible {
  outline: 2px solid var(--blue);
  outline-offset: 2px;
}
.resource-skeleton-cover {
  display: block;
  width: 100%;
  aspect-ratio: 3 / 4;
  border-radius: 0;
}
.resource-skeleton-title {
  display: block;
  width: 82%;
  height: 16px;
}
.resource-skeleton-line {
  display: block;
  width: 56%;
  height: 12px;
}
.resource-empty :deep(.empty-state__icon) {
  background: var(--panel);
  color: var(--text-secondary);
  border: 1px solid var(--line);
  box-shadow: var(--shadow-sm);
}
.resource-empty :deep(.empty-state__title) {
  margin-bottom: 16px;
  color: var(--text-secondary);
  font-size: 15px;
  font-weight: 500;
}
.resource-pagination {
  display: flex;
  justify-content: center;
  padding-block: 24px;
}
@media (max-width: 760px) {
  .resource-view > .page-header {
    display: none;
  }
  .resource-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 10px;
  }
  .resource-search {
    margin-bottom: 10px;
  }
  .resource-tabs button {
    padding-inline: 10px;
  }
}
@media (min-width: 600px) {
  .resource-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}
@media (min-width: 761px) {
  .resource-view {
    display: grid;
    grid-template-columns: minmax(0, 1fr) minmax(300px, 520px);
    column-gap: 24px;
  }
  .resource-view > * {
    grid-column: 1 / -1;
  }
  .resource-view > .page-header {
    grid-column: 1;
    align-self: center;
    margin-bottom: 20px;
  }
  .resource-view > .resource-search {
    grid-column: 2;
    margin-bottom: 20px;
  }
  .resource-toolbar {
    padding: 5px 10px;
    border: 1px solid var(--line);
    border-radius: 16px;
    background: var(--panel);
  }
  .resource-tabs button[aria-pressed='true'] {
    background: var(--bg-secondary);
  }
  .resource-subjects {
    flex-wrap: wrap;
    gap: 4px;
    margin: 0 0 18px;
    overflow: visible;
  }
  .resource-grid {
    gap: 16px;
  }
}
@media (min-width: 900px) {
  .resource-grid {
    grid-template-columns: repeat(4, minmax(0, 1fr));
  }
}
@media (min-width: 1180px) {
  .resource-grid {
    grid-template-columns: repeat(5, minmax(0, 1fr));
  }
}
@media (min-width: 1420px) {
  .resource-grid {
    grid-template-columns: repeat(6, minmax(0, 1fr));
  }
}
</style>
