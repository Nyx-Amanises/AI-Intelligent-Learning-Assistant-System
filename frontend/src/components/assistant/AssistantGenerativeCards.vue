<template>
  <div v-if="hasAnyCard" class="gen-cards" :class="{ 'gen-cards--inline': inline }">
    <!-- 1. 「找资料」公共学习资源卡片（带书封与一键导入） -->
    <section v-if="showResources" class="gen-shelf" aria-label="找资料公共资源推荐">
      <header v-if="!resourceId" class="gen-shelf__head">
        <span class="gen-shelf__title">
          <AppIcon name="book-open" :size="15" />
          <span>找资料 · 公共资源</span>
          <span class="gen-shelf__count">{{ publicResources.length }}</span>
        </span>
        <RouterLink :to="assistantLink('/resources')" class="gen-shelf__more" @click="emit('navigate')">
          前往找资料 →
        </RouterLink>
      </header>
      <div class="gen-book-grid" :class="{ 'is-single': publicResources.length === 1 }">
        <article v-for="item in publicResources" :key="item.id" class="gen-book-card">
          <ResourceCover
            class="gen-book-card__cover"
            :title="item.title"
            :subject="item.subject || item.title"
            :resource-kind="item.resourceKind"
            :cover-url="item.coverUrl"
          />
          <div class="gen-book-card__body">
            <h5 :title="item.title">{{ item.title }}</h5>
            <p class="gen-book-card__meta">
              <span v-if="item.subject" class="gen-book-card__tag">{{ item.subject }}</span>
              <span v-if="item.author">{{ item.author }}</span>
              <span v-if="item.pageCount">{{ item.pageCount }} 页</span>
            </p>
            <p v-if="item.summary" class="gen-book-card__desc">{{ item.summary }}</p>
            <div class="gen-book-card__actions">
              <button
                v-if="!importedMap[item.id] && !item.materialId"
                type="button"
                class="gen-btn gen-btn--primary"
                :disabled="importingId === item.id"
                @click="handleImportResource(item)"
              >
                <AppIcon name="plus" :size="13" />
                <span>{{ importingId === item.id ? '导入中…' : '导入资料库' }}</span>
              </button>
              <RouterLink
                v-else
                :to="assistantLink('/materials', { view: 'library', materialId: String(importedMap[item.id] || item.materialId) })"
                class="gen-btn gen-btn--done"
                @click="emit('navigate')"
              >
                <AppIcon name="check" :size="13" />
                <span>已在资料库 · 去阅读</span>
              </RouterLink>
              <RouterLink
                :to="assistantLink('/resources', { resourceId: String(item.id) })"
                class="gen-btn"
                @click="emit('navigate')"
              >
                查看详情
              </RouterLink>
            </div>
          </div>
        </article>
      </div>
    </section>

    <!-- 2. 个人资料库匹配卡片（带书封缩略图） -->
    <section v-if="showMaterials" class="gen-shelf" aria-label="个人资料库匹配结果">
      <header v-if="!materialId" class="gen-shelf__head">
        <span class="gen-shelf__title">
          <AppIcon name="folder" :size="15" />
          <span>我的资料库</span>
          <span class="gen-shelf__count">{{ personalMaterials.length }}</span>
        </span>
        <RouterLink :to="assistantLink('/materials', { view: 'library' })" class="gen-shelf__more" @click="emit('navigate')">
          全部资料 →
        </RouterLink>
      </header>
      <div class="gen-book-grid" :class="{ 'is-single': personalMaterials.length === 1 }">
        <article v-for="mat in personalMaterials" :key="mat.id" class="gen-book-card">
          <MaterialCover
            class="gen-book-card__cover"
            :material-id="mat.id"
            :title="mat.title"
            :subject="mat.tags || mat.title"
            :cover-url="mat.coverUrl"
          />
          <div class="gen-book-card__body">
            <h5 :title="mat.title">{{ mat.title }}</h5>
            <p class="gen-book-card__meta">
              <span class="gen-book-card__tag">{{ formatMaterialType(mat.materialType) }}</span>
              <span v-if="mat.totalPages">{{ mat.totalPages }} 页</span>
              <span v-else-if="mat.tags">{{ mat.tags.replace(/[,，、]+/g, ' · ') }}</span>
            </p>
            <p v-if="mat.description" class="gen-book-card__desc">{{ mat.description }}</p>
            <div class="gen-book-card__actions">
              <RouterLink
                :to="assistantLink('/materials', { view: 'library', materialId: String(mat.id) })"
                class="gen-btn gen-btn--primary"
                @click="emit('navigate')"
              >
                去阅读
              </RouterLink>
              <RouterLink
                :to="assistantLink('/summary', { materialId: String(mat.id) })"
                class="gen-btn"
                @click="emit('navigate')"
              >
                看总结
              </RouterLink>
            </div>
          </div>
        </article>
      </div>
    </section>

    <!-- 3. 每日学习打卡卡片 -->
    <section v-if="showCheckin" class="gen-card gen-checkin" aria-label="每日学习打卡状态">
      <div class="gen-checkin__info">
        <span class="gen-checkin__icon" :class="{ 'is-done': checkinState.checkedInToday }">
          <AppIcon :name="checkinState.checkedInToday ? 'check' : 'flame'" :size="17" />
        </span>
        <div>
          <strong>{{ checkinState.checkedInToday ? '今日已完成学习打卡' : '今日尚未打卡' }}</strong>
          <small>
            连续 {{ checkinState.currentStreak }} 天 · 最长 {{ checkinState.longestStreak }} 天 · 累计
            {{ checkinState.totalDays }} 天
          </small>
        </div>
      </div>
      <button
        v-if="!checkinState.checkedInToday"
        type="button"
        class="gen-btn gen-btn--primary"
        :disabled="checkinSubmitting"
        @click="handleInlineCheckin"
      >
        {{ checkinSubmitting ? '打卡中…' : '立即打卡' }}
      </button>
      <RouterLink v-else :to="assistantLink('/analytics', { view: 'calendar' })" class="gen-btn gen-btn--done" @click="emit('navigate')">
        查看日历 →
      </RouterLink>
    </section>

    <!-- 4. 学习统计与薄弱知识点诊断卡片 -->
    <section v-if="showAnalytics && analyticsCard" class="gen-card" aria-label="学习统计诊断">
      <header class="gen-card__head">
        <span class="gen-card__title">
          <AppIcon name="analytics" :size="15" />
          <span>近 {{ analyticsCard.days }} 天学习统计与掌握度</span>
        </span>
        <RouterLink :to="assistantLink('/mastery')" class="gen-card__more" @click="emit('navigate')">去强化薄弱点 →</RouterLink>
      </header>
      <div class="gen-kpi-row">
        <div class="gen-kpi">
          <small>完成练习</small>
          <strong>{{ analyticsCard.totalPracticeCount }} 次</strong>
        </div>
        <div class="gen-kpi">
          <small>有效学习</small>
          <strong>{{ analyticsCard.studyMinutes }} 分钟</strong>
        </div>
        <div class="gen-kpi">
          <small>平均正确率</small>
          <strong>{{ analyticsCard.averageAccuracyRate.toFixed(1) }}%</strong>
        </div>
      </div>
      <div v-if="analyticsCard.weakKnowledgePoints.length" class="gen-weak-list">
        <div v-for="kp in analyticsCard.weakKnowledgePoints" :key="kp.knowledgePoint" class="gen-weak-row">
          <div class="gen-weak-row__top">
            <span>{{ kp.knowledgePoint }}</span>
            <strong>{{ kp.masteryPercent }}%</strong>
          </div>
          <div class="gen-weak-row__bar">
            <i :style="{ width: `${Math.max(4, Math.min(100, kp.masteryPercent))}%` }" :class="{ 'is-warn': kp.masteryPercent < 60 }" />
          </div>
        </div>
      </div>
    </section>

    <!-- 5. 安全页面跳转卡片 -->
    <template v-if="showNav">
      <section v-for="nav in navigateCards" :key="nav.key" class="gen-card gen-nav-card" aria-label="快捷页面导航">
        <div class="gen-nav-card__body">
          <strong>{{ nav.label }}</strong>
          <small v-if="nav.description">{{ nav.description }}</small>
        </div>
        <RouterLink :to="assistantLink(nav.path, nav.query)" class="gen-btn gen-btn--primary" @click="emit('navigate')">
          <span>立即前往</span>
          <AppIcon name="arrow-right" :size="13" />
        </RouterLink>
      </section>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { RouterLink } from 'vue-router'
import type { AssistantToolCall } from '@/api/modules/assistant'
import { submitDailyCheckinApi } from '@/api/modules/checkin'
import { importResourceApi } from '@/api/modules/resource'
import AppIcon from '@/components/AppIcon.vue'
import MaterialCover from '@/components/resources/MaterialCover.vue'
import ResourceCover from '@/components/resources/ResourceCover.vue'
import type { InlineToolCardKey } from '@/utils/assistantInlineCards'
import { getErrorMessage } from '@/utils/errorMessage'

const props = defineProps<{
  tools: AssistantToolCall[]
  /** 仅渲染指定的某类卡片（用于正文内联插槽）。 */
  only?: InlineToolCardKey
  /** 仅渲染单本公共资源卡片（用于 [[card:resource:ID]] 原位推荐）。 */
  resourceId?: number
  /** 仅渲染单份个人资料卡片（用于 [[card:material:ID]] 原位推荐）。 */
  materialId?: number
  /** 排除已在正文内联单独展示过的公共资源 ID。 */
  excludeResourceIds?: number[]
  /** 排除已在正文内联单独展示过的个人资料 ID。 */
  excludeMaterialIds?: number[]
  /** 排除已在正文中渲染过的卡片类型（用于底部兜底防重复）。 */
  exclude?: InlineToolCardKey[]
  /** 是否处于正文内联排版模式。 */
  inline?: boolean
}>()

const emit = defineEmits<{
  navigate: []
}>()

const assistantLink = (path: string, query?: Record<string, string>) => ({
  path,
  query: { ...(query || {}), from: 'assistant' }
})

const isCardAllowed = (key: InlineToolCardKey) => {
  if (props.only) return props.only === key
  if (props.exclude?.length) return !props.exclude.includes(key)
  return true
}

const parseJson = (raw?: string): Record<string, unknown> => {
  if (!raw || raw.length > 200000) return {}
  try {
    const parsed: unknown = JSON.parse(raw)
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? (parsed as Record<string, unknown>) : {}
  } catch {
    return {}
  }
}

interface PublicResourceItem {
  id: number
  title: string
  subject?: string
  author?: string
  summary?: string
  resourceKind?: string
  coverUrl?: string | null
  pageCount?: number | null
  materialId?: number | null
}

const publicResources = computed<PublicResourceItem[]>(() => {
  const map = new Map<number, PublicResourceItem>()
  for (const tool of props.tools) {
    if (String(tool.status || '').toUpperCase() !== 'SUCCESS') continue
    if (tool.toolName !== 'study_resource.recommend' && tool.toolName !== 'study_resource.action') continue
    const data = parseJson(tool.toolResultJson)
    if (Array.isArray(data.resources)) {
      for (const raw of data.resources.slice(0, 6)) {
        if (!raw || typeof raw !== 'object') continue
        const r = raw as Record<string, unknown>
        const id = Number(r.id)
        if (!Number.isSafeInteger(id) || id <= 0) continue
        map.set(id, {
          id,
          title: String(r.title || `资源 #${id}`),
          subject: r.subject ? String(r.subject) : undefined,
          author: r.author ? String(r.author) : undefined,
          summary: r.summary ? String(r.summary) : undefined,
          resourceKind: r.resourceKind ? String(r.resourceKind) : undefined,
          coverUrl: r.coverUrl ? String(r.coverUrl) : null,
          pageCount: Number.isFinite(Number(r.pageCount)) ? Number(r.pageCount) : null,
          materialId: Number.isSafeInteger(Number(r.materialId)) && Number(r.materialId) > 0 ? Number(r.materialId) : null
        })
      }
    } else if (tool.toolName === 'study_resource.action' && Number.isSafeInteger(Number(data.resourceId))) {
      const id = Number(data.resourceId)
      map.set(id, {
        id,
        title: String(data.title || `资源 #${id}`),
        subject: data.subject ? String(data.subject) : undefined,
        resourceKind: data.resourceKind ? String(data.resourceKind) : undefined,
        coverUrl: data.coverUrl ? String(data.coverUrl) : null,
        materialId: Number.isSafeInteger(Number(data.materialId)) && Number(data.materialId) > 0 ? Number(data.materialId) : null
      })
    }
  }
  const all = [...map.values()]
  if (props.resourceId) {
    return all.filter((item) => item.id === props.resourceId)
  }
  if (props.excludeResourceIds?.length) {
    const excluded = new Set(props.excludeResourceIds)
    return all.filter((item) => !excluded.has(item.id))
  }
  return all
})

interface PersonalMaterialItem {
  id: number
  title: string
  materialType?: string
  coverUrl?: string | null
  tags?: string
  description?: string
  totalPages?: number
}

const MATERIAL_TYPE_LABELS: Record<string, string> = {
  PDF: 'PDF 教材',
  DOCX: 'Word 文档',
  PPTX: 'PPT 课件',
  MARKDOWN: 'Markdown 笔记',
  MD: 'Markdown 笔记',
  TEXT: '文本资料',
  TXT: '文本资料',
  IMAGE: '图片资料'
}

const formatMaterialType = (type?: string) => {
  const key = String(type || '').trim().toUpperCase()
  return MATERIAL_TYPE_LABELS[key] || '学习资料'
}

const personalMaterials = computed<PersonalMaterialItem[]>(() => {
  const map = new Map<number, PersonalMaterialItem>()
  for (const tool of props.tools) {
    if (String(tool.status || '').toUpperCase() !== 'SUCCESS') continue
    if (tool.toolName !== 'material.list' && tool.toolName !== 'material.search') continue
    const data = parseJson(tool.toolResultJson)
    const list = Array.isArray(data.records) ? data.records : Array.isArray(data.candidates) ? data.candidates : []
    for (const raw of list.slice(0, 5)) {
      if (!raw || typeof raw !== 'object') continue
      const r = raw as Record<string, unknown>
      const id = Number(r.id || r.materialId)
      if (!Number.isSafeInteger(id) || id <= 0) continue
      map.set(id, {
        id,
        title: String(r.title || `资料 #${id}`),
        materialType: r.materialType ? String(r.materialType) : undefined,
        coverUrl: r.coverUrl ? String(r.coverUrl) : null,
        tags: r.tags ? String(r.tags) : undefined,
        description: r.description ? String(r.description) : undefined,
        totalPages: Number.isFinite(Number(r.totalPages)) && Number(r.totalPages) > 0 ? Number(r.totalPages) : undefined
      })
    }
  }
  const all = [...map.values()]
  if (props.materialId) {
    return all.filter((item) => item.id === props.materialId)
  }
  if (props.excludeMaterialIds?.length) {
    const excluded = new Set(props.excludeMaterialIds)
    return all.filter((item) => !excluded.has(item.id))
  }
  return all
})

const checkinCard = computed(() => {
  const tool = props.tools.find(
    (item) => item.toolName === 'study_checkin.manage' && String(item.status || '').toUpperCase() === 'SUCCESS'
  )
  if (!tool) return null
  const data = parseJson(tool.toolResultJson)
  return {
    checkedInToday: Boolean(data.checkedInToday),
    currentStreak: Number(data.currentStreak) || 0,
    longestStreak: Number(data.longestStreak) || 0,
    totalDays: Number(data.totalDays) || 0
  }
})

const checkinState = reactive({
  checkedInToday: false,
  currentStreak: 0,
  longestStreak: 0,
  totalDays: 0
})

watch(
  checkinCard,
  (next) => {
    if (!next) return
    checkinState.checkedInToday = next.checkedInToday
    checkinState.currentStreak = next.currentStreak
    checkinState.longestStreak = next.longestStreak
    checkinState.totalDays = next.totalDays
  },
  { immediate: true }
)

const analyticsCard = computed(() => {
  const tool = props.tools.find(
    (item) => item.toolName === 'learning_analytics.overview' && String(item.status || '').toUpperCase() === 'SUCCESS'
  )
  if (!tool) return null
  const data = parseJson(tool.toolResultJson)
  const weakList = Array.isArray(data.weakKnowledgePoints)
    ? data.weakKnowledgePoints
        .filter((k): k is Record<string, unknown> => Boolean(k && typeof k === 'object'))
        .map((k) => ({
          knowledgePoint: String(k.knowledgePoint || ''),
          masteryPercent: Number(k.masteryPercent) || 0
        }))
        .filter((k) => Boolean(k.knowledgePoint))
    : []
  return {
    days: Number(data.days) || 7,
    studyMinutes: Number(data.studyMinutes) || 0,
    totalPracticeCount: Number(data.totalPracticeCount) || 0,
    averageAccuracyRate: Number(data.averageAccuracyRate) || 0,
    weakKnowledgePoints: weakList
  }
})

const navigateCards = computed(() => {
  const cards: { key: string; path: string; query: Record<string, string>; label: string; description: string }[] = []
  for (const tool of props.tools) {
    if (tool.toolName !== 'app.navigate' || String(tool.status || '').toUpperCase() !== 'SUCCESS') continue
    const data = parseJson(tool.toolResultJson)
    const path = typeof data.path === 'string' && data.path.startsWith('/') ? data.path : ''
    if (!path) continue
    const rawQuery = data.query && typeof data.query === 'object' ? (data.query as Record<string, unknown>) : {}
    const query: Record<string, string> = {}
    for (const [k, v] of Object.entries(rawQuery)) {
      if (typeof v === 'string' && v.trim()) query[k] = v.trim()
    }
    cards.push({
      key: `${tool.id}-${path}`,
      path,
      query,
      label: String(data.label || '前往页面'),
      description: String(data.description || '')
    })
  }
  return cards
})

const showResources = computed(() => isCardAllowed('resources') && publicResources.value.length > 0)
const showMaterials = computed(() => isCardAllowed('materials') && personalMaterials.value.length > 0)
const showCheckin = computed(() => isCardAllowed('checkin') && Boolean(checkinCard.value))
const showAnalytics = computed(() => isCardAllowed('analytics') && Boolean(analyticsCard.value))
const showNav = computed(() => isCardAllowed('nav') && navigateCards.value.length > 0)

const hasAnyCard = computed(
  () =>
    showResources.value ||
    showMaterials.value ||
    showCheckin.value ||
    showAnalytics.value ||
    showNav.value
)

// ---- 行内交互状态 ----
const importingId = ref<number | null>(null)
const importedMap = reactive<Record<number, number>>({})

const handleImportResource = async (item: PublicResourceItem) => {
  if (importingId.value !== null) return
  importingId.value = item.id
  try {
    const res = await importResourceApi(item.id)
    const matId = Number(res.data?.data?.materialId)
    if (matId > 0) importedMap[item.id] = matId
    ElMessage.success(`已将《${item.title}》导入你的个人资料库`)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '导入资料失败'))
  } finally {
    importingId.value = null
  }
}

const checkinSubmitting = ref(false)
const handleInlineCheckin = async () => {
  if (checkinSubmitting.value || checkinState.checkedInToday) return
  checkinSubmitting.value = true
  try {
    const res = await submitDailyCheckinApi({ moodTag: '专注' })
    const next = res.data?.data
    if (next) {
      checkinState.checkedInToday = next.checkedInToday
      checkinState.currentStreak = next.currentStreak
      checkinState.longestStreak = next.longestStreak
      checkinState.totalDays = next.totalDays
    }
    ElMessage.success(`打卡成功！已连续学习 ${checkinState.currentStreak} 天`)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '打卡失败，请稍后重试'))
  } finally {
    checkinSubmitting.value = false
  }
}
</script>

<style scoped>
.gen-cards {
  display: flex;
  flex-direction: column;
  gap: 14px;
  width: 100%;
  margin-top: 14px;
}

.gen-cards--inline {
  margin: 14px 0 16px;
}

/* 书籍 / 资料轻盈书架分区（去掉双层套框，突出书封本身） */
.gen-shelf {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.gen-shelf__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 0 2px;
}

.gen-shelf__title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 600;
}

.gen-shelf__count {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--muted);
  font-size: 11px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.gen-shelf__more {
  color: #1a73e8;
  font-size: 12.5px;
  font-weight: 500;
  text-decoration: none;
  transition: opacity var(--duration-fast) ease;
}

.gen-shelf__more:hover {
  text-decoration: underline;
}

.gen-book-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(290px, 1fr));
  gap: 10px;
}

.gen-book-grid.is-single {
  grid-template-columns: minmax(0, 1fr);
}

.gen-book-card {
  display: flex;
  align-items: stretch;
  gap: 14px;
  padding: 13px 14px;
  border: 1px solid var(--line);
  border-radius: 16px;
  background: var(--panel);
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease;
}

.gen-book-card:hover {
  border-color: color-mix(in srgb, #1a73e8 28%, var(--line));
  box-shadow: 0 6px 20px -12px rgb(15 23 42 / 14%);
}

.gen-book-card__cover {
  --resource-cover-width: 60px;
  flex: none;
  align-self: flex-start;
  border-radius: 8px;
  box-shadow:
    0 4px 12px -4px rgb(15 23 42 / 18%),
    0 0 0 1px rgb(15 23 42 / 6%);
}

.gen-book-card__body {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 5px;
  min-width: 0;
}

.gen-book-card__body h5 {
  margin: 0;
  color: var(--text);
  font-size: 14.5px;
  font-weight: 600;
  line-height: 1.4;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.gen-book-card__meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin: 0;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.4;
}

.gen-book-card__tag {
  display: inline-flex;
  align-items: center;
  padding: 1px 8px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 11.5px;
  font-weight: 500;
}

.gen-book-card__desc {
  margin: 1px 0 0;
  color: var(--text-secondary);
  font-size: 12.5px;
  line-height: 1.5;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.gen-book-card__actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-top: auto;
  padding-top: 6px;
}

.gen-card {
  padding: 14px 16px;
  border: 1px solid var(--line);
  border-radius: 16px;
  background: var(--panel);
}

.gen-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;
}

.gen-card__title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--text);
  font-size: 13px;
  font-weight: 600;
}

.gen-card__more {
  color: #1a73e8;
  font-size: 12.5px;
  font-weight: 500;
  text-decoration: none;
}

.gen-card__more:hover {
  text-decoration: underline;
}

.gen-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  height: 30px;
  padding: 0 13px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 12.5px;
  font-weight: 500;
  text-decoration: none;
  white-space: nowrap;
  cursor: pointer;
  transition:
    border-color var(--duration-fast) ease,
    color var(--duration-fast) ease,
    background-color var(--duration-fast) ease;
}

.gen-btn:hover:not(:disabled) {
  border-color: color-mix(in srgb, #1a73e8 35%, var(--line));
  background: var(--bg-secondary);
  color: var(--text);
}

.gen-btn--primary {
  border-color: transparent;
  background: color-mix(in srgb, #1a73e8 10%, var(--panel));
  color: #1a73e8;
  font-weight: 550;
}

.gen-btn--primary:hover:not(:disabled) {
  border-color: transparent;
  background: #1a73e8;
  color: #ffffff;
}

.gen-btn--done {
  border-color: transparent;
  background: color-mix(in srgb, #16a34a 11%, var(--panel));
  color: #15803d;
  font-weight: 550;
}

.gen-btn--done:hover {
  background: color-mix(in srgb, #16a34a 18%, var(--panel));
  color: #15803d;
}

:global(html[data-theme='dark'] .gen-shelf__more),
:global(html[data-theme='dark'] .gen-card__more) {
  color: #8ab4f8;
}

:global(html[data-theme='dark'] .gen-btn--primary) {
  background: rgb(138 180 248 / 15%);
  color: #8ab4f8;
}

:global(html[data-theme='dark'] .gen-btn--primary:hover:not(:disabled)) {
  background: #8ab4f8;
  color: #0b1220;
}

:global(html[data-theme='dark'] .gen-btn--done) {
  background: rgb(74 222 128 / 15%);
  color: #86efac;
}

.gen-checkin,
.gen-nav-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}

.gen-checkin__info {
  display: flex;
  align-items: center;
  gap: 10px;
}

.gen-checkin__icon {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  border-radius: 10px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
}

.gen-checkin__icon.is-done {
  background: var(--brand-light);
  color: var(--brand);
}

.gen-checkin__info strong,
.gen-nav-card__body strong {
  display: block;
  color: var(--text);
  font-size: 13.5px;
  font-weight: 600;
}

.gen-checkin__info small,
.gen-nav-card__body small {
  display: block;
  color: var(--muted);
  font-size: 12px;
}

.gen-plan-list {
  display: flex;
  flex-direction: column;
  gap: 7px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.gen-plan-row {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 7px 10px;
  border-radius: 9px;
  background: var(--bg);
}

.gen-plan-check {
  display: grid;
  flex: none;
  place-items: center;
  width: 18px;
  height: 18px;
  padding: 0;
  border: 1.5px solid var(--line-strong);
  border-radius: 5px;
  background: var(--panel);
  color: #fff;
  cursor: pointer;
}

.gen-plan-check.is-done {
  border-color: var(--brand);
  background: var(--brand);
}

.gen-plan-row__title {
  flex: 1;
  min-width: 0;
  color: var(--text);
  font-size: 13px;
}

.gen-plan-row__title.is-done {
  color: var(--muted);
  text-decoration: line-through;
}

.gen-plan-row__mins {
  color: var(--muted);
  font-size: 11.5px;
  white-space: nowrap;
}

.gen-kpi-row {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  margin-bottom: 10px;
}

.gen-kpi {
  padding: 8px 10px;
  border-radius: 9px;
  background: var(--bg);
}

.gen-kpi small {
  display: block;
  color: var(--muted);
  font-size: 11.5px;
}

.gen-kpi strong {
  color: var(--text);
  font-size: 16px;
  font-weight: 650;
  font-variant-numeric: tabular-nums;
}

.gen-weak-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.gen-weak-row__top {
  display: flex;
  justify-content: space-between;
  font-size: 12.5px;
  color: var(--text-secondary);
  margin-bottom: 3px;
}

.gen-weak-row__bar {
  height: 5px;
  border-radius: 999px;
  background: var(--bg-secondary);
  overflow: hidden;
}

.gen-weak-row__bar i {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: var(--brand);
}

.gen-weak-row__bar i.is-warn {
  background: var(--red);
}
</style>
