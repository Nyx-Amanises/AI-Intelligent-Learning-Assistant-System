<template>
  <section class="saved-resources workspace-panel" aria-label="收藏资料">
    <div class="saved-resources__toolbar">
      <form role="search" @submit.prevent="search">
        <el-input v-model="keyword" clearable placeholder="搜索收藏资料" aria-label="搜索收藏资料" @clear="search" />
      </form>
      <el-button text :loading="loading" @click="load">刷新</el-button>
    </div>
    <p class="saved-resources__hint">从“找资料”收藏的教材与课程都在这里。点击标题继续阅读。</p>
    <p v-if="loading" role="status">正在加载收藏资料…</p>
    <EmptyState v-else-if="error" variant="error" title="收藏资料没有加载出来">
      <el-button @click="load">重新加载</el-button>
    </EmptyState>
    <EmptyState
      v-else-if="!items.length"
      icon="book-open"
      :title="keyword.trim() ? '没有找到匹配的收藏资料' : '还没有收藏资料'"
    >
      <el-button @click="router.push('/resources')">去找资料</el-button>
    </EmptyState>
    <ul v-else class="saved-resources__grid">
      <ResourceCard
        v-for="item in items"
        :key="item.id"
        :item="item"
        :is-admin="false"
        :is-admin-tab="false"
        :bookmark-loading="pending.has(item.id)"
        :status-loading="false"
        @open="open"
        @info="openInfo"
        @toggle-bookmark="remove"
      />
    </ul>
    <footer v-if="!loading && !error && total" class="workspace-pagination">
      <span>共 {{ total }} 份收藏资料</span>
      <el-pagination
        :current-page="page"
        :page-size="12"
        :total="total"
        layout="prev, pager, next"
        @current-change="changePage"
      />
    </footer>
  </section>
</template>

<script setup lang="ts">
import { onMounted, onUnmounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getResourcePageApi, setResourceBookmarkApi, type ResourceVO } from '@/api/modules/resource'
import EmptyState from '@/components/EmptyState.vue'
import ResourceCard from './ResourceCard.vue'

const router = useRouter()
const items = ref<ResourceVO[]>([])
const keyword = ref('')
const page = ref(1)
const total = ref(0)
const loading = ref(false)
const error = ref(false)
const pending = reactive(new Set<number>())
let request = 0
let disposed = false

const load = async () => {
  const current = ++request
  loading.value = true
  error.value = false
  try {
    const response = await getResourcePageApi({
      bookmarkedOnly: true,
      current: page.value,
      size: 12,
      keyword: keyword.value.trim() || undefined
    })
    if (disposed || current !== request) return
    total.value = response.data.data.total || 0
    const lastPage = Math.max(1, Math.ceil(total.value / 12))
    if (page.value > lastPage) {
      page.value = lastPage
      await load()
      return
    }
    items.value = response.data.data.records || []
  } catch {
    if (!disposed && current === request) error.value = true
  } finally {
    if (!disposed && current === request) loading.value = false
  }
}
const search = () => {
  page.value = 1
  return load()
}
const changePage = (next: number) => {
  page.value = next
  return load()
}
const open = (item: ResourceVO) =>
  item.materialId
    ? router.push({
        path: '/materials',
        query: { view: 'library', collection: 'bookmarks', materialId: String(item.materialId) }
      })
    : router.push({ path: '/resources', query: { tab: 'bookmarks', resourceId: String(item.id) } })
const openInfo = (item: ResourceVO) =>
  router.push({ path: '/resources', query: { tab: 'bookmarks', resourceId: String(item.id), info: '1' } })

const remove = async (item: ResourceVO) => {
  if (pending.has(item.id) || disposed) return
  pending.add(item.id)
  try {
    await setResourceBookmarkApi(item.id, false)
    if (disposed) return
    ElMessage.success(item.materialId ? '已取消收藏，学习资料仍会保留' : '已从收藏资料中移除')
    await load()
  } catch {
    if (!disposed) ElMessage.error('取消收藏失败，请重试')
  } finally {
    pending.delete(item.id)
  }
}

onMounted(load)
onUnmounted(() => {
  disposed = true
  request++
})
</script>

<style scoped>
.saved-resources {
  padding: 20px;
}
.saved-resources__toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.saved-resources__toolbar form {
  flex: 1;
  max-width: 420px;
}
.saved-resources__hint {
  margin: 14px 0 20px;
  color: var(--muted);
  font-size: 13px;
}
.saved-resources__grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(188px, 1fr));
  gap: 14px;
  margin: 0;
  padding: 0;
  list-style: none;
}
@media (max-width: 760px) {
  .saved-resources {
    padding: 12px;
  }
  .saved-resources__grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 10px;
  }
}
</style>
