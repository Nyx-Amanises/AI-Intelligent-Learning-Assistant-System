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

    <RecentReadingStrip v-if="activeTab === 'featured' && !hasSearchContext && currentPage === 1" @open="openRecent" />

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
            <el-option v-for="opt in RESOURCE_SORT_OPTIONS" :key="opt.value" :label="opt.label" :value="opt.value" />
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
import { onUnmounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { RouterLink, useRoute } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import PageBackButton from '@/components/layout/PageBackButton.vue'
import EmptyState from '@/components/EmptyState.vue'
import AdminResourceEditDialog from '@/components/resources/AdminResourceEditDialog.vue'
import AdminResourceUploadDialog from '@/components/resources/AdminResourceUploadDialog.vue'
import ResourceCard from '@/components/resources/ResourceCard.vue'
import RecentReadingStrip from '@/components/resources/RecentReadingStrip.vue'
import ResourceSourceDrawer from '@/components/resources/ResourceSourceDrawer.vue'
import {
  RESOURCE_BROWSE_KINDS,
  RESOURCE_PAGE_SIZE,
  RESOURCE_SORT_OPTIONS,
  RESOURCE_STATUS_OPTIONS
} from '@/components/resources/resourceHelpers'
import { useUserStore } from '@/stores/user'
import { useResourceItems } from '@/components/resources/useResourceItems'
import { useResourceCatalog } from '@/components/resources/useResourceCatalog'
import { useResourceReaderNavigation } from '@/components/resources/useResourceReaderNavigation'
import { useResourceOcr } from '@/components/resources/useResourceOcr'
import { useResourceStudy } from '@/components/resources/useResourceStudy'
import { useLoginPrompt } from '@/composables/useLoginPrompt'
import { confirmDanger } from '@/utils/confirm'
import {
  clearAdminResourceQuestionTemplatesApi,
  deleteAdminResourceApi,
  setResourceBookmarkApi,
  setResourceStatusApi,
  type ResourceStatus,
  type ResourceVO
} from '@/api/modules/resource'

const route = useRoute()
const userStore = useUserStore()
const { openLoginPrompt } = useLoginPrompt()

const sourceVisible = ref(false)
const items = useResourceItems()
const { resources, detail, updateBookmark, syncMaterialId } = items
const catalog = useResourceCatalog(items, sourceVisible)
const {
  keywordInput,
  searchInput,
  knowledgePoint,
  subject,
  resourceKind,
  sortBy,
  subjectsExpanded,
  displayedSubjects,
  hiddenSubjectCount,
  practiceTarget,
  activeTab,
  currentPage,
  adminStatus,
  showRecommendations,
  hasSearchContext,
  emptyTitle,
  knowledgePointHint,
  total,
  loading,
  refreshing,
  loadError,
  submitSearch,
  clearKeyword,
  changeTab,
  changeStatusFilter,
  changeKind,
  changeSubject,
  changeSortBy,
  changePage,
  clearKnowledgePoint,
  clearSearch,
  loadResources,
  handleAdminUploaded,
  handleAdminBatchUploaded,
  reloadAfterRemoval
} = catalog
const {
  resourceGrid,
  readerStartPage,
  detailTargetId,
  detailInitialInfo,
  detailLoading,
  detailError,
  loadDetail,
  openSource,
  openRecent,
  openInfo,
  onReaderPage,
  toggleReaderInfo,
  closeSource,
  dismissSource
} = useResourceReaderNavigation(items, catalog, sourceVisible)
const { ocrPending, triggerResourceOcr, stopOcrPolling } = useResourceOcr(items, sourceVisible, detailTargetId)
const { importingId, startLearning, quickStudyResource } = useResourceStudy(
  items,
  catalog,
  sourceVisible,
  detailTargetId
)

let disposed = false
const uploadDialogVisible = ref(false)
const editDialogVisible = ref(false)
const editingResource = ref<ResourceVO | null>(null)

const openAdminEdit = (item: ResourceVO) => {
  if (!userStore.isAdmin) return
  editingResource.value = item
  editDialogVisible.value = true
}

const handleAdminUpdated = (updated: ResourceVO) => {
  items.patchItem(updated.id, updated)
}
const bookmarkPending = reactive(new Set<number>())
const statusPending = reactive(new Set<number>())
const deletePending = reactive(new Set<number>())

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
  try {
    const response = await setResourceBookmarkApi(item.id, !previous)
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
    bookmarkPending.delete(item.id)
  }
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
    items.updateStatus(item.id, status)
    ElMessage.success(status === 'PUBLISHED' ? '已上架' : '已下架')
    if (activeTab.value === 'admin' && adminStatus.value !== status) await reloadAfterRemoval(item.id)
    else await loadResources()
  } catch {
    if (!disposed) ElMessage.error('操作未完成，请重试')
  } finally {
    statusPending.delete(item.id)
  }
}

onUnmounted(() => {
  disposed = true
})
</script>

<style scoped src="@/components/resources/resource-discovery.css"></style>
