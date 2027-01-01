import { onUnmounted, ref, type Ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { useLoginPrompt } from '@/composables/useLoginPrompt'
import { getErrorMessage } from '@/utils/errorMessage'
import { importResourceApi, type ResourceVO } from '@/api/modules/resource'
import { resolveOpenBookPdfUrl, stringQuery } from './resourceHelpers'
import type { ResourceItems } from './useResourceItems'
import type { ResourceCatalog } from './useResourceCatalog'

export function useResourceStudy(
  items: ResourceItems,
  catalog: ResourceCatalog,
  sourceVisible: Ref<boolean>,
  detailTargetId: Ref<number | null>
) {
  const route = useRoute()
  const router = useRouter()
  const userStore = useUserStore()
  const { openLoginPrompt } = useLoginPrompt()
  const { syncMaterialId } = items
  const { knowledgePoint, keyword, subject, resourceKind, accessMode, activeTab, currentPage, adminStatus } = catalog
  const importingId = ref<number | null>(null)
  let disposed = false

  const isCurrentSource = (id: number) => !disposed && sourceVisible.value && detailTargetId.value === id
  const canImport = (item: ResourceVO) =>
    isCurrentSource(item.id) &&
    importingId.value === null &&
    item.resourceType === 'INTERNAL' &&
    item.status === 'PUBLISHED'

  const importAndSync = async (id: number) => {
    const response = await importResourceApi(id)
    const materialId = Number(response.data.data?.materialId)
    if (!Number.isSafeInteger(materialId) || materialId <= 0) throw new Error('invalid material')
    if (!disposed) syncMaterialId(id, materialId)
    return materialId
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
    if (!canImport(item)) return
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
      const materialId = await importAndSync(item.id)
      if (!isCurrentSource(item.id)) return
      await router.push({ path: '/materials', query: { ...returnContext, materialId: String(materialId) } })
    } catch (error) {
      if (isCurrentSource(item.id)) ElMessage.error(getErrorMessage(error, '暂时无法开始学习，请重试'))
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
    if (!canImport(item)) return
    importingId.value = item.id
    try {
      const isPdf = Boolean(resolveOpenBookPdfUrl(item.documentUrl))
      // PDF 可能在收藏后才完成 OCR，重新导入能补齐旧资料的页码分段。
      const materialId = !item.materialId || isPdf ? await importAndSync(item.id) : item.materialId
      if (!isCurrentSource(item.id)) return
      const query: Record<string, string> = {
        materialId: String(materialId),
        generate: '1',
        from: 'reader',
        readerId: String(item.id)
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
      if (isCurrentSource(item.id)) ElMessage.error(getErrorMessage(error, '自动导入资料失败，请稍后重试'))
    } finally {
      if (!disposed) importingId.value = null
    }
  }

  onUnmounted(() => {
    disposed = true
  })
  return { importingId, startLearning, quickStudyResource }
}
