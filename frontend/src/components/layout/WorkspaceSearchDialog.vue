<template>
  <el-dialog
    :model-value="modelValue"
    class="search-palette"
    modal-class="workspace-search-overlay"
    width="min(560px, calc(100vw - 24px))"
    top="12vh"
    :show-close="false"
    append-to-body
    @update:model-value="emit('update:modelValue', $event)"
    @open="prepare"
    @opened="inputRef?.focus()"
    @close="cleanupPending"
  >
    <template #header="{ titleId }">
      <h2 :id="titleId" class="visually-hidden">搜索资料</h2>
    </template>
    <form class="search-palette__field" role="search" @submit.prevent="runActive">
      <AppIcon name="search" :size="20" />
      <input
        ref="inputRef"
        v-model="keyword"
        type="text"
        enterkeyhint="search"
        autocomplete="off"
        spellcheck="false"
        placeholder="搜索我的资料或学习资源…"
        aria-label="搜索资料"
        aria-controls="search-palette-results"
        :aria-activedescendant="results[activeIndex] ? 'search-result-' + activeIndex : undefined"
        @keydown.down.prevent="move(1)"
        @keydown.up.prevent="move(-1)"
      />
      <button type="button" class="search-palette__cancel" @click="emit('update:modelValue', false)">取消</button>
    </form>
    <div class="search-palette__group-row">
      <p class="search-palette__group">{{ keyword.trim() ? '资料搜索结果' : '常用资料' }}</p>
      <span v-if="loading" class="search-palette__status">正在检索…</span>
    </div>
    <ul
      v-if="results.length"
      id="search-palette-results"
      class="search-palette__results"
      role="listbox"
      aria-label="资料搜索结果"
    >
      <li
        v-for="(item, index) in results"
        :id="'search-result-' + index"
        :key="item.id"
        role="option"
        :aria-selected="index === activeIndex"
        class="search-palette__item"
        :class="{ 'is-active': index === activeIndex }"
        @mousemove="activeIndex = index"
        @click="run(item)"
      >
        <span v-if="item.kind === 'search'" class="search-palette__icon">
          <AppIcon name="search" :size="18" />
        </span>
        <MaterialTypeBadge v-else :type="item.fileType" :filename="item.filename" :size="34" />
        <span class="search-palette__text">
          <strong>{{ item.label }}</strong>
          <small>{{ item.hint }}</small>
        </span>
        <AppIcon class="search-palette__go" name="arrow-right" :size="16" />
      </li>
    </ul>
    <div v-else-if="loading" class="search-palette__empty" role="status">正在加载常用资料…</div>
    <div v-else class="search-palette__empty">
      <span>暂无可展示的资料，</span>
      <button type="button" class="search-palette__empty-link" @click="openResources">去「找资料」看看</button>
    </div>
    <p class="search-palette__help">
      <span><kbd>↑</kbd><kbd>↓</kbd>选择</span><span><kbd>Enter</kbd>打开</span>
    </p>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getMaterialPageApi, type MaterialPageItem } from '@/api/modules/material'
import { getResourcePageApi, type ResourceVO } from '@/api/modules/resource'
import AppIcon from '@/components/AppIcon.vue'
import MaterialTypeBadge from '@/components/MaterialTypeBadge.vue'
import { formatRelativeDay } from '@/utils/format'
import { formatMaterialType } from '@/utils/labels'

interface SearchResult {
  id: string
  kind: 'material' | 'resource' | 'search'
  label: string
  hint: string
  fileType?: string | null
  filename?: string | null
  to: { path: string; query?: Record<string, string> }
}

/** Ctrl K 打开的资料搜索面板：仅搜索资料，默认展示常用资料列表。 */
defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean] }>()

const router = useRouter()
const route = useRoute()
const inputRef = ref<HTMLInputElement | null>(null)
const keyword = ref('')
const activeIndex = ref(0)
const loading = ref(false)
const defaultItems = ref<SearchResult[]>([])
const matchedItems = ref<SearchResult[]>([])

let requestSeq = 0
let debounceTimer: number | undefined

const inferResourceFileType = (item: ResourceVO): string => {
  const url = (item.documentUrl || item.downloadUrl || item.sourceUrl || '').toLowerCase()
  if (/\.pdf(\?|$)/.test(url)) return 'PDF'
  if (/\.docx?(\?|$)/.test(url)) return 'WORD'
  if (/\.pptx?(\?|$)/.test(url)) return 'PPTX'
  if (/\.(txt|md|markdown)(\?|$)/.test(url)) return 'TXT'
  if (/\.png(\?|$)/.test(url)) return 'PNG'
  if (/\.jpe?g(\?|$)/.test(url)) return 'JPEG'
  if (item.documentUrl) return 'PDF'
  return item.sourceUrl ? 'HTML' : 'PDF'
}

const mapMaterialItem = (item: MaterialPageItem): SearchResult => ({
  id: `material-${item.id}`,
  kind: 'material',
  label: item.title,
  hint: [
    '我的资料',
    formatMaterialType(item.materialType, '文档'),
    item.createdAt ? `${formatRelativeDay(item.createdAt)}添加` : ''
  ]
    .filter(Boolean)
    .join(' · '),
  fileType: item.materialType,
  filename: item.title,
  to: { path: '/materials', query: { view: 'library', materialId: String(item.id) } }
})

const mapResourceItem = (item: ResourceVO): SearchResult => ({
  id: `resource-${item.id}`,
  kind: 'resource',
  label: item.title,
  hint: ['找资料', item.subject, item.author || item.publisher || item.sourceName].filter(Boolean).join(' · '),
  fileType: inferResourceFileType(item),
  filename: item.documentUrl || item.title,
  to: { path: '/resources', query: { resourceId: String(item.id) } }
})

const fetchMaterialsAndResources = async (queryText: string) => {
  const seq = ++requestSeq
  loading.value = true
  const trimmed = queryText.trim()
  try {
    const [materialRes, resourceRes] = await Promise.allSettled([
      getMaterialPageApi({ current: 1, size: trimmed ? 4 : 5, keyword: trimmed || undefined }),
      getResourcePageApi({ current: 1, size: trimmed ? 4 : 6, keyword: trimmed || undefined })
    ])
    if (seq !== requestSeq) return

    const myMaterials: MaterialPageItem[] =
      materialRes.status === 'fulfilled' && Array.isArray(materialRes.value.data?.data?.records)
        ? materialRes.value.data.data.records
        : []
    const openResources: ResourceVO[] =
      resourceRes.status === 'fulfilled' && Array.isArray(resourceRes.value.data?.data?.records)
        ? resourceRes.value.data.data.records
        : []

    const materialResults = myMaterials.map(mapMaterialItem)
    const seenTitles = new Set(myMaterials.map((item) => item.title.trim().toLowerCase()))
    const resourceResults = openResources
      .filter((item) => !seenTitles.has(item.title.trim().toLowerCase()))
      .map(mapResourceItem)

    if (!trimmed) {
      const pickedMine = materialResults.slice(0, 4)
      const remaining = Math.max(0, 6 - pickedMine.length)
      defaultItems.value = [...pickedMine, ...resourceResults.slice(0, remaining)]
    } else {
      matchedItems.value = [...materialResults.slice(0, 4), ...resourceResults.slice(0, 4)].slice(0, 6)
    }
  } finally {
    if (seq === requestSeq) {
      loading.value = false
    }
  }
}

const results = computed<SearchResult[]>(() => {
  const text = keyword.value.trim()
  if (!text) {
    return defaultItems.value
  }
  return [
    ...matchedItems.value,
    {
      id: 'materials-search',
      kind: 'search',
      label: `在我的资料中搜索“${text}”`,
      hint: '前往我的资料查看全部匹配资料',
      to: { path: '/materials', query: { view: 'library', keyword: text } }
    },
    {
      id: 'resources-search',
      kind: 'search',
      label: `在「找资料」查找“${text}”`,
      hint: '搜索公开教材、课程讲义与复习资料',
      to: { path: '/resources', query: { keyword: text } }
    }
  ]
})

watch(keyword, (nextValue) => {
  activeIndex.value = 0
  window.clearTimeout(debounceTimer)
  const trimmed = nextValue.trim()
  if (!trimmed) {
    matchedItems.value = []
    if (!defaultItems.value.length) {
      void fetchMaterialsAndResources('')
    }
    return
  }
  debounceTimer = window.setTimeout(() => {
    void fetchMaterialsAndResources(trimmed)
  }, 200)
})

const cleanupPending = () => {
  window.clearTimeout(debounceTimer)
  requestSeq++
  loading.value = false
}

const prepare = () => {
  keyword.value = ''
  matchedItems.value = []
  activeIndex.value = 0
  void fetchMaterialsAndResources('')
}

const move = (step: number) => {
  const count = results.value.length
  if (count) activeIndex.value = (activeIndex.value + step + count) % count
}

const run = (item: SearchResult) => {
  emit('update:modelValue', false)
  const origin = route.path === '/dashboard' ? 'home' : route.path === '/mastery' ? 'mastery' : route.query.from
  const target =
    item.to.path === '/resources' && (origin === 'home' || origin === 'mastery')
      ? { ...item.to, query: { ...item.to.query, from: origin } }
      : item.to
  void router.push(target)
}

const runActive = () => {
  const item = results.value[activeIndex.value]
  if (item) run(item)
}

const openResources = () => {
  emit('update:modelValue', false)
  void router.push('/resources')
}

onBeforeUnmount(cleanupPending)
</script>
<style scoped>
:global(:root .el-dialog.search-palette) {
  --el-dialog-padding-primary: 0;
  overflow: hidden;
}
:global(:root .el-dialog.search-palette .el-dialog__header) {
  padding: 0;
}
.search-palette__field {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 0 18px;
  border-bottom: 1px solid var(--line);
  color: var(--muted);
}
.search-palette__field input {
  flex: 1;
  min-width: 0;
  height: 58px;
  border: 0;
  outline: 0;
  background: transparent;
  color: var(--text);
  font-size: 16px;
}
.search-palette__field input::placeholder {
  color: var(--muted);
}
.search-palette__cancel {
  flex: 0 0 44px;
  height: 44px;
  padding: 0;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 14px;
  cursor: pointer;
}
.search-palette__cancel:hover {
  background: var(--bg-secondary);
}
.search-palette__cancel:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 2px;
}
.search-palette kbd {
  padding: 1px 6px;
  border: 1px solid var(--line-strong);
  border-radius: var(--radius-xs);
  background: var(--panel-hover);
  color: var(--muted);
  font: inherit;
  font-size: 12px;
  line-height: 18px;
}
.search-palette__group-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin: 12px 18px 4px;
}
.search-palette__group {
  margin: 0;
  color: var(--muted);
  font-size: 12px;
  font-weight: 500;
}
.search-palette__status {
  color: var(--muted);
  font-size: 12px;
}
.search-palette__results {
  display: grid;
  gap: 2px;
  max-height: min(420px, 56vh);
  margin: 0;
  padding: 4px 8px 8px;
  overflow-y: auto;
  list-style: none;
}
.search-palette__item {
  display: flex;
  align-items: center;
  gap: 12px;
  min-height: 54px;
  padding: 8px 10px;
  border-radius: var(--radius-sm);
  cursor: pointer;
}
.search-palette__item.is-active {
  background: var(--bg-secondary);
}
.search-palette__icon {
  display: grid;
  place-items: center;
  flex: 0 0 34px;
  height: 34px;
  border-radius: var(--radius-sm);
  background: var(--brand-light);
  color: var(--brand);
}
.search-palette__text {
  display: grid;
  flex: 1;
  min-width: 0;
  gap: 2px;
}
.search-palette__text strong {
  overflow: hidden;
  color: var(--text);
  font-size: 14px;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.search-palette__text small {
  overflow: hidden;
  color: var(--muted);
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.search-palette__go {
  flex-shrink: 0;
  color: var(--muted);
  opacity: 0;
  transform: translateX(-4px);
  transition:
    opacity var(--duration-fast) ease,
    transform var(--duration) var(--ease-out);
}
.search-palette__item.is-active .search-palette__go {
  opacity: 1;
  transform: none;
}
.search-palette__empty {
  padding: 28px 18px 30px;
  color: var(--muted);
  font-size: 13px;
  text-align: center;
}
.search-palette__empty-link {
  padding: 0 2px;
  border: 0;
  background: transparent;
  color: var(--brand);
  font: inherit;
  font-weight: 500;
  cursor: pointer;
}
.search-palette__empty-link:hover {
  text-decoration: underline;
}
.search-palette__help {
  display: flex;
  align-items: center;
  gap: 16px;
  margin: 0;
  padding: 10px 18px;
  border-top: 1px solid var(--line);
  background: var(--panel-hover);
  color: var(--muted);
  font-size: 12px;
}
.search-palette__help span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
@media (max-width: 760px) {
  :global(:root .el-dialog.search-palette) {
    display: flex;
    flex-direction: column;
    max-height: calc(100dvh - 24px - env(safe-area-inset-top) - env(safe-area-inset-bottom));
    margin-top: max(12px, env(safe-area-inset-top));
    margin-bottom: 12px;
  }
  :global(:root .el-dialog.search-palette .el-dialog__body) {
    display: flex;
    flex-direction: column;
    min-height: 0;
    overflow: hidden;
  }
  .search-palette__field {
    flex-shrink: 0;
    gap: 8px;
    padding: 0 12px;
  }
  .search-palette__group-row {
    flex-shrink: 0;
  }
  .search-palette__results {
    min-height: 0;
    max-height: none;
    overflow-y: auto;
    overscroll-behavior: contain;
  }
  .search-palette__help {
    display: none;
  }
}
@media (pointer: coarse) {
  .search-palette__help {
    display: none;
  }
}
</style>
