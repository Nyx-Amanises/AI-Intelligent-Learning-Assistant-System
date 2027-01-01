import { computed, onUnmounted, ref, watch, type Ref } from 'vue'
import { useRoute, useRouter, type LocationQueryRaw } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { useLatestRequest } from '@/composables/useLatestRequest'
import type { ResourceItems } from './useResourceItems'
import { readingPage } from '@/utils/overlayHistory'
import { knowledgePointPracticeReason } from '@/utils/knowledgePractice'
import {
  RESOURCE_BROWSE_KINDS,
  RESOURCE_HOT_SUBJECT_COUNT,
  RESOURCE_PAGE_SIZE,
  RESOURCE_SORT_OPTIONS,
  RESOURCE_STATUS_OPTIONS,
  RESOURCE_SUBJECTS,
  stringQuery,
  type ResourceTab
} from './resourceHelpers'
import {
  getResourceAdminPageApi,
  getResourcePageApi,
  getResourceRecommendationsApi,
  type ResourceKind,
  type ResourceSortBy,
  type ResourceStatus,
  type ResourceVO
} from '@/api/modules/resource'

export function useResourceCatalog(items: ResourceItems, sourceVisible: Ref<boolean>) {
  const route = useRoute()
  const router = useRouter()
  const userStore = useUserStore()
  const { resources, hydrateResource } = items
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
      ? {
          path: '/quiz',
          query: { materialId: String(materialId), knowledgePoint: knowledgePoint.value, generate: '1' }
        }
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

  const linkedBookPage = computed(() => (linkedResourceId.value ? readingPage(route.query.page) : undefined))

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

  const total = ref(0)
  const loading = ref(true)
  const refreshing = ref(false)
  const loadError = ref(false)
  const listRequest = useLatestRequest()
  let searchTimer: ReturnType<typeof setTimeout> | undefined
  let disposed = false

  const cancelSearch = () => {
    if (searchTimer !== undefined) clearTimeout(searchTimer)
    searchTimer = undefined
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
    const requestVersion = items.version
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
          await updateQuery({
            [linkedResourceId.value ? 'listPage' : 'page']: lastPage > 1 ? String(lastPage) : undefined
          })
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

  onUnmounted(() => {
    disposed = true
    cancelSearch()
    listRequest.invalidate()
  })
  return {
    keyword,
    keywordInput,
    searchInput,
    knowledgePoint,
    subject,
    resourceKind,
    accessMode,
    sortBy,
    subjectsExpanded,
    displayedSubjects,
    hiddenSubjectCount,
    practiceTarget,
    activeTab,
    linkedResourceId,
    linkedBookPage,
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
    cancelSearch,
    updateQuery,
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
    reloadAfterRemoval,
    listKey
  }
}

export type ResourceCatalog = ReturnType<typeof useResourceCatalog>
