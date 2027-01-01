<template>
  <aside
    ref="rootRef"
    class="assistant-sidebar"
    :class="{
      'assistant-sidebar--mobile-open': mobileOpen,
      'assistant-sidebar--collapsed': collapsed
    }"
    :inert="sidebarInert"
    :aria-label="`${ASSISTANT_NAME}会话`"
  >
    <div class="assistant-sidebar__top">
      <div class="assistant-sidebar__brand">
        <AssistantMark :size="24" />
        <h2>{{ ASSISTANT_NAME }}</h2>
      </div>
      <div class="assistant-sidebar__top-actions">
        <button
          type="button"
          class="assistant-icon-btn"
          :class="{ 'is-active': searchOpen }"
          :aria-label="searchLabel"
          :title="searchLabel"
          @click="toggleSearch"
        >
          <AppIcon name="search" :size="17" />
        </button>
        <button
          type="button"
          class="assistant-icon-btn"
          aria-label="收起侧边栏"
          title="收起侧边栏"
          @click="handleCollapseClick"
        >
          <svg
            width="17"
            height="17"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="1.8"
            stroke-linecap="round"
            stroke-linejoin="round"
            aria-hidden="true"
          >
            <rect x="3" y="4" width="18" height="16" rx="3" />
            <path d="M9 4v16" />
          </svg>
        </button>
      </div>
    </div>

    <button
      type="button"
      class="assistant-new-chat-btn"
      :disabled="creating || deleting"
      @click="emit('create')"
    >
      <svg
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
        <circle cx="12" cy="12" r="9" />
        <path d="M12 8v8M8 12h8" />
      </svg>
      <span>{{ creating ? '正在创建…' : '开启新对话' }}</span>
    </button>

    <div v-if="searchOpen" class="assistant-sidebar__search">
      <AppIcon name="search" :size="15" />
      <input
        ref="searchInputRef"
        v-model="searchKeyword"
        type="text"
        :placeholder="searchLabel + '…'"
        :aria-label="searchLabel"
      />
      <button
        v-if="searchKeyword"
        type="button"
        class="assistant-sidebar__search-clear"
        aria-label="清空搜索"
        @click="searchKeyword = ''"
      >
        <AppIcon name="close" :size="13" />
      </button>
    </div>

    <div class="assistant-session-scroll">
      <div v-if="loading && !sessions.length" class="assistant-sidebar__empty" role="status">正在加载对话…</div>
      <div v-else-if="!groupedSessions.length" class="assistant-sidebar__empty" role="status">
        {{ emptyMessage }}
      </div>
      <div v-else class="assistant-session-groups">
        <section v-for="(group, groupIndex) in groupedSessions" :key="group.label" class="assistant-session-group">
          <div class="assistant-session-group__head">
            <h3 class="assistant-session-group__title">{{ group.label }}</h3>
            <button
              v-if="groupIndex === 0 && !selectionMode"
              type="button"
              class="assistant-group-multiselect-btn"
              aria-label="多选管理对话"
              title="多选"
              :disabled="deleting"
              @click="emit('toggle-selection-mode', true)"
            >
              <AppIcon name="multi-select" :size="15" />
            </button>
          </div>
          <div class="assistant-session-list">
            <article
              v-for="item in group.items"
              :key="item.id"
              class="assistant-session-card"
              :class="{
                'assistant-session-card--active': !selectionMode && activeSessionId === item.id,
                'assistant-session-card--selected': selectionMode && isSelected(item.id),
                'assistant-session-card--pinned': isSessionPinned(item),
                'assistant-session-card--menu-open': openMenuSessionId === item.id
              }"
            >
              <button
                type="button"
                class="assistant-session-card__select"
                :aria-current="!selectionMode && activeSessionId === item.id ? 'true' : undefined"
                :aria-pressed="selectionMode ? isSelected(item.id) : undefined"
                :title="item.title || '新对话'"
                @click="handleItemClick(item.id)"
              >
                <span
                  v-if="selectionMode"
                  class="assistant-session-checkbox"
                  :class="{ 'is-checked': isSelected(item.id) }"
                  aria-hidden="true"
                >
                  <AppIcon v-if="isSelected(item.id)" name="check" :size="12" />
                </span>
                <span class="assistant-session-card__title">{{ item.title || '新对话' }}</span>
              </button>
              <el-dropdown
                v-if="!selectionMode"
                trigger="click"
                placement="bottom-start"
                popper-class="assistant-session-menu"
                :disabled="busySessionIds.includes(item.id) || deleting"
                @visible-change="(open: boolean) => handleMenuVisibleChange(item.id, open)"
                @command="handleCommand(item, $event)"
              >
                <button
                  type="button"
                  class="assistant-session-card__menu-button"
                  :class="{ 'is-pinned': isSessionPinned(item) }"
                  :disabled="busySessionIds.includes(item.id) || deleting"
                  :aria-label="`${item.title || '新对话'}的更多操作`"
                  @click.stop
                >
                  <svg
                    v-if="isSessionPinned(item)"
                    class="session-icon-pin"
                    width="15"
                    height="15"
                    viewBox="0 0 24 24"
                    fill="none"
                    stroke="currentColor"
                    stroke-width="1.8"
                    stroke-linecap="round"
                    stroke-linejoin="round"
                    aria-hidden="true"
                  >
                    <path d="M8 4h8" />
                    <path d="M9.5 4v5.2L7 12.5V14h10v-1.5L14.5 9.2V4" />
                    <path d="M12 14v6" />
                  </svg>
                  <svg
                    class="session-icon-more"
                    width="16"
                    height="16"
                    viewBox="0 0 24 24"
                    fill="currentColor"
                    aria-hidden="true"
                  >
                    <circle cx="12" cy="5.5" r="1.75" />
                    <circle cx="12" cy="12" r="1.75" />
                    <circle cx="12" cy="18.5" r="1.75" />
                  </svg>
                </button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item :command="isSessionPinned(item) ? 'unpin' : 'pin'">
                      <svg
                        width="15"
                        height="15"
                        viewBox="0 0 24 24"
                        fill="none"
                        stroke="currentColor"
                        stroke-width="1.8"
                        stroke-linecap="round"
                        stroke-linejoin="round"
                        aria-hidden="true"
                      >
                        <path d="M8 4h8" />
                        <path d="M9.5 4v5.2L7 12.5V14h10v-1.5L14.5 9.2V4" />
                        <path d="M12 14v6" />
                      </svg>
                      <span>{{ isSessionPinned(item) ? '取消置顶' : '置顶' }}</span>
                    </el-dropdown-item>
                    <el-dropdown-item command="rename">
                      <AppIcon name="pencil-line" :size="16" />
                      <span>重命名</span>
                    </el-dropdown-item>
                    <el-dropdown-item command="multi-select">
                      <AppIcon name="multi-select" :size="16" />
                      <span>多选</span>
                    </el-dropdown-item>
                    <el-dropdown-item command="delete" divided class="assistant-session-menu__danger">
                      <AppIcon name="trash" :size="16" />
                      <span>删除</span>
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </article>
          </div>
        </section>
      </div>
      <button
        v-if="hasMore"
        type="button"
        class="assistant-session-more"
        :disabled="loading || deleting"
        @click="emit('load-more')"
      >
        {{ loading ? '正在加载…' : searchKeyword.trim() ? '加载更多并继续搜索' : '加载更多对话' }}
        <span>（{{ sessions.length }}/{{ total }}）</span>
      </button>
    </div>

    <!-- 多选批量删除操作栏 -->
    <div v-if="selectionMode" class="assistant-batch-bar" role="region" aria-label="批量管理对话">
      <div class="assistant-batch-bar__top">
        <button
          type="button"
          class="assistant-batch-select-all"
          :disabled="deleting || !visibleSessionIds.length"
          @click="toggleSelectAll"
        >
          <span
            class="assistant-session-checkbox"
            :class="{ 'is-checked': allVisibleSelected }"
            aria-hidden="true"
          >
            <AppIcon v-if="allVisibleSelected" name="check" :size="12" />
          </span>
          <span>{{ selectAllLabel }}</span>
        </button>
        <span class="assistant-batch-bar__count">已选 {{ selectedIds.length }} 条</span>
      </div>
      <div class="assistant-batch-bar__actions">
        <button
          type="button"
          class="assistant-batch-btn assistant-batch-btn--cancel"
          :disabled="deleting"
          @click="emit('toggle-selection-mode', false)"
        >
          取消
        </button>
        <button
          type="button"
          class="assistant-batch-btn assistant-batch-btn--delete"
          :disabled="deleting || !selectedIds.length"
          @click="emit('batch-delete')"
        >
          删除{{ selectedIds.length ? ` (${selectedIds.length})` : '' }}
        </button>
      </div>
    </div>

    <footer v-else class="assistant-sidebar__footer">
      <div class="assistant-sidebar__user">
        <img
          v-if="avatarSrc && !avatarLoadFailed"
          :src="avatarSrc"
          alt=""
          class="assistant-sidebar__avatar"
          @error="avatarLoadFailed = true"
        />
        <span v-else class="assistant-sidebar__avatar">{{ avatarText }}</span>
        <div class="assistant-sidebar__user-meta">
          <strong :title="displayName">{{ displayName }}</strong>
        </div>
      </div>
      <button
        type="button"
        class="assistant-icon-btn"
        :disabled="loading || deleting"
        aria-label="刷新对话列表"
        title="刷新列表"
        @click="emit('refresh')"
      >
        <AppIcon name="refresh" :size="15" :class="{ 'is-loading': loading }" />
      </button>
    </footer>
  </aside>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import type { AssistantSessionPageItem } from '@/api/modules/assistant'
import type { AssistantSessionCommand } from '@/composables/useAssistantSessions'
import AppIcon from '@/components/AppIcon.vue'
import AssistantMark from '@/components/assistant/AssistantMark.vue'
import { ASSISTANT_NAME } from '@/config/brand'
import { useUserStore } from '@/stores/user'
import { isSessionPinned, toTimeValue } from '@/utils/assistantFormat'
import { resolveAvatarUrl } from '@/utils/avatar'

const props = withDefaults(
  defineProps<{
    sessions: AssistantSessionPageItem[]
    total: number
    hasMore: boolean
    activeSessionId: number | null
    loading: boolean
    creating: boolean
    deleting?: boolean
    selectionMode?: boolean
    selectedIds?: number[]
    /** 正在重命名 / 置顶 / 删除中的会话 id，对应菜单会被禁用。 */
    busySessionIds: number[]
    bindingLabel: string
    bindingHelperText: string
    /** 桌面端是否折叠侧栏。 */
    collapsed?: boolean
    /** 移动端离屏侧栏是否展开。 */
    mobileOpen: boolean
    /** 紧凑布局下侧栏收起时整块置为 inert，避免被 Tab 到。 */
    sidebarInert: boolean
  }>(),
  {
    deleting: false,
    selectionMode: false,
    selectedIds: () => [],
    collapsed: false
  }
)

const emit = defineEmits<{
  (event: 'create'): void
  (event: 'refresh'): void
  (event: 'load-more'): void
  (event: 'select', sessionId: number): void
  (event: 'command', item: AssistantSessionPageItem, command: AssistantSessionCommand): void
  (event: 'toggle-selection-mode', enabled: boolean): void
  (event: 'update-selection', ids: number[]): void
  (event: 'batch-delete'): void
  (event: 'toggle-collapse'): void
  (event: 'close-mobile'): void
}>()

const userStore = useUserStore()
const rootRef = ref<HTMLElement | null>(null)
const searchInputRef = ref<HTMLInputElement | null>(null)
const searchOpen = ref(false)
const searchKeyword = ref('')
const searchLabel = computed(() => props.hasMore ? '搜索已加载的对话标题' : '搜索对话标题')
const emptyMessage = computed(() => {
  if (!searchKeyword.value.trim()) return '还没有对话，发送消息即可开始。'
  return props.hasMore ? '已加载的对话中没有匹配项' : '未找到匹配的历史对话'
})
const avatarLoadFailed = ref(false)

const displayName = computed(() => userStore.profile?.nickname || userStore.profile?.username || '学习者')
const avatarText = computed(() => Array.from(displayName.value)[0]?.toUpperCase() || '学')
const avatarSrc = computed(() => resolveAvatarUrl(userStore.profile?.avatarUrl))

watch(avatarSrc, () => {
  avatarLoadFailed.value = false
})

const startOfDay = (date: Date) => new Date(date.getFullYear(), date.getMonth(), date.getDate()).getTime()

const filteredSessions = computed(() => {
  const kw = searchKeyword.value.trim().toLowerCase()
  return kw
    ? props.sessions.filter((item) => (item.title || '新对话').toLowerCase().includes(kw))
    : props.sessions
})

const visibleSessionIds = computed(() => filteredSessions.value.map((item) => item.id))

const selectedSet = computed(() => new Set(props.selectedIds))
const isSelected = (id: number) => selectedSet.value.has(id)

const allVisibleSelected = computed(
  () => visibleSessionIds.value.length > 0 && visibleSessionIds.value.every((id) => selectedSet.value.has(id))
)
const selectAllLabel = computed(() => {
  if (allVisibleSelected.value) return '取消全选'
  if (searchKeyword.value.trim()) return '全选搜索结果'
  return props.hasMore ? '全选已加载' : '全选'
})

const groupedSessions = computed(() => {
  const now = new Date()
  const todayStart = startOfDay(now)
  const yesterdayStart = todayStart - 24 * 60 * 60 * 1000
  const sevenDaysStart = todayStart - 7 * 24 * 60 * 60 * 1000

  const buckets: Record<string, AssistantSessionPageItem[]> = {
    置顶: [],
    今天: [],
    昨天: [],
    '7 天内': [],
    更早: []
  }

  for (const item of filteredSessions.value) {
    if (isSessionPinned(item)) {
      buckets['置顶'].push(item)
      continue
    }
    const ts = toTimeValue(item.lastMessageAt || item.createdAt)
    if (!ts || ts >= todayStart) {
      buckets['今天'].push(item)
    } else if (ts >= yesterdayStart) {
      buckets['昨天'].push(item)
    } else if (ts >= sevenDaysStart) {
      buckets['7 天内'].push(item)
    } else {
      buckets['更早'].push(item)
    }
  }

  return Object.entries(buckets)
    .filter(([, items]) => items.length > 0)
    .map(([label, items]) => ({ label, items }))
})

const openMenuSessionId = ref<number | null>(null)

watch(() => userStore.token, () => {
  searchOpen.value = false
  searchKeyword.value = ''
  openMenuSessionId.value = null
})

const handleMenuVisibleChange = (sessionId: number, open: boolean) => {
  if (open) {
    openMenuSessionId.value = sessionId
  } else if (openMenuSessionId.value === sessionId) {
    openMenuSessionId.value = null
  }
}

const handleItemClick = (sessionId: number) => {
  if (!props.selectionMode) {
    emit('select', sessionId)
    return
  }
  const next = new Set(props.selectedIds)
  if (next.has(sessionId)) {
    next.delete(sessionId)
  } else {
    next.add(sessionId)
  }
  emit('update-selection', [...next])
}

const toggleSelectAll = () => {
  if (allVisibleSelected.value) {
    const visible = new Set(visibleSessionIds.value)
    emit(
      'update-selection',
      props.selectedIds.filter((id) => !visible.has(id))
    )
    return
  }
  const merged = new Set([...props.selectedIds, ...visibleSessionIds.value])
  emit('update-selection', [...merged])
}

const toggleSearch = async () => {
  searchOpen.value = !searchOpen.value
  if (searchOpen.value) {
    await nextTick()
    searchInputRef.value?.focus()
  } else {
    searchKeyword.value = ''
  }
}

const focusSearch = async () => {
  searchOpen.value = true
  await nextTick()
  searchInputRef.value?.focus()
}

const handleCollapseClick = () => {
  if (props.mobileOpen) {
    emit('close-mobile')
  } else {
    emit('toggle-collapse')
  }
}

const handleCommand = (item: AssistantSessionPageItem, command: unknown) => {
  const cmd = String(command)
  if (cmd === 'multi-select') {
    emit('toggle-selection-mode', true)
    emit('update-selection', [item.id])
    return
  }
  emit('command', item, cmd as AssistantSessionCommand)
}

defineExpose({ rootRef, focusSearch })
</script>

<style scoped>
.assistant-sidebar {
  display: flex;
  flex-direction: column;
  gap: 12px;
  height: 100%;
  min-height: 0;
  padding: 16px 12px 12px;
  border-right: 1px solid var(--line);
  background: var(--bg);
  overflow: hidden;
}

.assistant-sidebar--collapsed {
  display: none;
}

.assistant-sidebar__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 0 4px;
}

.assistant-sidebar__brand {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.assistant-sidebar__brand h2 {
  margin: 0;
  color: #1296db;
  font-size: 16.5px;
  font-weight: 700;
  letter-spacing: -0.01em;
  white-space: nowrap;
}

.assistant-sidebar__top-actions {
  display: flex;
  align-items: center;
  gap: 2px;
}

.assistant-icon-btn {
  display: grid;
  place-items: center;
  width: 32px;
  height: 32px;
  padding: 0;
  border: 0;
  border-radius: 9px;
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.assistant-icon-btn:hover:not(:disabled),
.assistant-icon-btn.is-active {
  background: var(--bg-secondary);
  color: var(--text);
}

.assistant-icon-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.assistant-icon-btn .is-loading {
  animation: zx-spin 0.8s linear infinite;
}

.assistant-new-chat-btn {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  width: 100%;
  height: 40px;
  padding: 0 14px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: var(--panel);
  color: var(--text);
  font: inherit;
  font-size: 14px;
  font-weight: 500;
  box-shadow: var(--shadow-sm);
  cursor: pointer;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease;
}

.assistant-new-chat-btn:hover:not(:disabled) {
  border-color: var(--line-strong);
  background: var(--panel-hover);
  box-shadow: var(--shadow);
}

.assistant-new-chat-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.assistant-sidebar__search {
  display: flex;
  align-items: center;
  gap: 7px;
  height: 36px;
  padding: 0 10px;
  border: 1px solid var(--line-strong);
  border-radius: 10px;
  background: var(--panel);
  color: var(--muted);
}

.assistant-sidebar__search input {
  flex: 1;
  min-width: 0;
  border: 0;
  outline: 0;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-size: 13px;
}

.assistant-sidebar__search-clear {
  display: grid;
  place-items: center;
  width: 20px;
  height: 20px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
}

.assistant-sidebar__search-clear:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.assistant-session-scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding-right: 2px;
  scrollbar-width: thin;
}

.assistant-session-groups {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.assistant-session-more {
  width: 100%;
  margin-top: 8px;
  padding: 9px 4px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--muted);
  font-size: 12px;
  cursor: pointer;
}

.assistant-session-more:hover:not(:disabled) {
  color: var(--text);
  background: var(--bg-secondary);
}

.assistant-session-more:disabled {
  cursor: default;
  opacity: 0.65;
}

.assistant-session-group__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  padding: 0 6px 0 10px;
  margin-bottom: 4px;
}

.assistant-session-group__title {
  margin: 0;
  color: var(--muted);
  font-size: 11.5px;
  font-weight: 500;
}

.assistant-group-multiselect-btn {
  display: grid;
  place-items: center;
  width: 24px;
  height: 24px;
  padding: 0;
  border: 0;
  border-radius: 7px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.assistant-group-multiselect-btn:hover:not(:disabled) {
  background: var(--bg-secondary);
  color: var(--text);
}

.assistant-session-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.assistant-sidebar__empty {
  padding: 20px 10px;
  color: var(--muted);
  font-size: 12.5px;
  line-height: 1.7;
  text-align: center;
}

.assistant-session-card {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 2px 4px 2px 4px;
  border-radius: 999px;
  background: transparent;
  transition: background-color var(--duration-fast) ease;
}

.assistant-session-card:hover,
.assistant-session-card--menu-open {
  background: var(--bg-secondary);
}

.assistant-session-card--active,
.assistant-session-card--selected {
  background: color-mix(in srgb, #1a73e8 11%, var(--panel));
}

.assistant-session-card__select {
  display: flex;
  flex: 1;
  align-items: center;
  gap: 8px;
  min-width: 0;
  height: 36px;
  padding: 0 10px;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-size: 13.5px;
  text-align: left;
  cursor: pointer;
}

.assistant-session-card:hover .assistant-session-card__select {
  color: var(--text);
}

.assistant-session-card--active .assistant-session-card__select,
.assistant-session-card--selected .assistant-session-card__select {
  color: #3b63e8;
  font-weight: 550;
}

:global([data-theme='dark'] .assistant-session-card--active .assistant-session-card__select),
:global([data-theme='dark'] .assistant-session-card--selected .assistant-session-card__select) {
  color: #9bb4ff;
}

.assistant-session-checkbox {
  display: inline-grid;
  flex: none;
  place-items: center;
  width: 17px;
  height: 17px;
  border: 1.5px solid var(--line-strong);
  border-radius: 50%;
  background: var(--panel);
  color: #ffffff;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease;
}

.assistant-session-checkbox.is-checked {
  border-color: #4d6bfe;
  background: #4d6bfe;
}

.assistant-session-card__title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.assistant-session-card__menu-button {
  display: grid;
  flex: none;
  place-items: center;
  width: 30px;
  height: 30px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--text);
  opacity: 0;
  cursor: pointer;
  transition:
    opacity var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

/* 置顶会话默认常驻清晰图钉；悬停/展开菜单时切换为清晰竖排三点 ⋮ */
.assistant-session-card__menu-button.is-pinned {
  opacity: 1;
}

.assistant-session-card__menu-button.is-pinned .session-icon-more {
  display: none;
}

.assistant-session-card:hover .assistant-session-card__menu-button.is-pinned .session-icon-pin,
.assistant-session-card--menu-open .assistant-session-card__menu-button.is-pinned .session-icon-pin,
.assistant-session-card__menu-button.is-pinned:focus-visible .session-icon-pin {
  display: none;
}

.assistant-session-card:hover .assistant-session-card__menu-button.is-pinned .session-icon-more,
.assistant-session-card--menu-open .assistant-session-card__menu-button.is-pinned .session-icon-more,
.assistant-session-card__menu-button.is-pinned:focus-visible .session-icon-more {
  display: block;
}

.assistant-session-card:hover .assistant-session-card__menu-button,
.assistant-session-card--active .assistant-session-card__menu-button,
.assistant-session-card--menu-open .assistant-session-card__menu-button,
.assistant-session-card__menu-button:focus-visible {
  opacity: 1;
}

.assistant-session-card:hover .assistant-session-card__menu-button,
.assistant-session-card--menu-open .assistant-session-card__menu-button {
  background: rgb(15 23 42 / 7%);
}

.assistant-session-card__menu-button:hover:not(:disabled) {
  background: rgb(15 23 42 / 12%);
  color: var(--text);
}

:global(html[data-theme='dark'] .assistant-session-card:hover .assistant-session-card__menu-button),
:global(html[data-theme='dark'] .assistant-session-card--menu-open .assistant-session-card__menu-button) {
  background: rgb(255 255 255 / 10%);
}

:global(html[data-theme='dark'] .assistant-session-card__menu-button:hover:not(:disabled)) {
  background: rgb(255 255 255 / 16%);
}

@media (hover: none) {
  .assistant-session-card__menu-button {
    opacity: 0.9;
  }
}

/* 底部批量操作栏 */
.assistant-batch-bar {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px 4px 0;
  border-top: 1px solid var(--line);
}

.assistant-batch-bar__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.assistant-batch-select-all {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 2px 4px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
}

.assistant-batch-select-all:hover:not(:disabled) {
  background: var(--bg-secondary);
}

.assistant-batch-bar__count {
  color: var(--muted);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.assistant-batch-bar__actions {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}

.assistant-batch-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  height: 34px;
  padding: 0 12px;
  border-radius: 999px;
  font: inherit;
  font-size: 13px;
  font-weight: 550;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease,
    opacity var(--duration-fast) ease;
}

.assistant-batch-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.assistant-batch-btn--cancel {
  border: 1px solid var(--line-strong);
  background: var(--panel);
  color: var(--text);
}

.assistant-batch-btn--cancel:hover:not(:disabled) {
  background: var(--bg-secondary);
}

.assistant-batch-btn--delete {
  border: 1px solid #e51919;
  background: #e51919;
  color: #ffffff;
}

.assistant-batch-btn--delete:hover:not(:disabled) {
  border-color: #cc1414;
  background: #cc1414;
}

.assistant-sidebar__footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 8px 4px 0;
  border-top: 1px solid var(--line);
}

.assistant-sidebar__user {
  display: flex;
  align-items: center;
  gap: 9px;
  min-width: 0;
}

.assistant-sidebar__avatar {
  display: grid;
  flex: none;
  place-items: center;
  width: 30px;
  height: 30px;
  border-radius: 50%;
  object-fit: cover;
  background: color-mix(in srgb, #4d6bfe 14%, var(--panel));
  color: #3b63e8;
  font-size: 13px;
  font-weight: 600;
}

.assistant-sidebar__user-meta {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.assistant-sidebar__user-meta strong {
  overflow: hidden;
  color: var(--text);
  font-size: 13px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

:global(.assistant-session-menu .el-dropdown-menu) {
  min-width: 148px;
  padding: 6px;
  border-radius: 14px;
}

:global(.assistant-session-menu .el-dropdown-menu__item) {
  gap: 8px;
  border-radius: 9px;
  padding: 8px 12px;
  font-size: 13px;
}

:global(.assistant-session-menu .assistant-session-menu__danger) {
  color: var(--red);
}

@media (max-width: 900px) {
  .assistant-sidebar,
  .assistant-sidebar--collapsed {
    position: absolute;
    inset: 0 auto 0 0;
    z-index: 4;
    display: flex;
    width: min(84vw, 300px);
    box-shadow: var(--shadow-xl);
    transform: translateX(-102%);
    transition: transform var(--duration) var(--ease-out);
  }

  .assistant-sidebar--mobile-open {
    transform: translateX(0);
  }

  .assistant-session-card__menu-button {
    opacity: 1;
  }
}

@media (prefers-reduced-motion: reduce) {
  .assistant-sidebar {
    transition: none;
  }
}
</style>
