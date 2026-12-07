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
          aria-label="搜索历史对话"
          title="搜索对话"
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
      :disabled="creating"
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
        placeholder="搜索对话标题…"
        aria-label="搜索历史对话"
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
      <div v-else-if="!groupedSessions.length" class="assistant-sidebar__empty">
        {{ searchKeyword.trim() ? '未找到匹配的历史对话' : '还没有对话，发送消息即可开始。' }}
      </div>
      <div v-else class="assistant-session-groups">
        <section v-for="group in groupedSessions" :key="group.label" class="assistant-session-group">
          <h3 class="assistant-session-group__title">{{ group.label }}</h3>
          <div class="assistant-session-list">
            <article
              v-for="item in group.items"
              :key="item.id"
              class="assistant-session-card"
              :class="{
                'assistant-session-card--active': activeSessionId === item.id,
                'assistant-session-card--pinned': isSessionPinned(item)
              }"
            >
              <button
                type="button"
                class="assistant-session-card__select"
                :aria-current="activeSessionId === item.id ? 'true' : undefined"
                :title="item.title || '新对话'"
                @click="emit('select', item.id)"
              >
                <span class="assistant-session-card__title">{{ item.title || '新对话' }}</span>
              </button>
              <el-dropdown
                trigger="click"
                placement="bottom-start"
                popper-class="assistant-session-menu"
                :disabled="busySessionIds.includes(item.id)"
                @command="handleCommand(item, $event)"
              >
                <button
                  type="button"
                  class="assistant-session-card__menu-button"
                  :disabled="busySessionIds.includes(item.id)"
                  :aria-label="`${item.title || '新对话'}的更多操作`"
                  @click.stop
                >
                  <AppIcon name="more-horizontal" :size="15" />
                </button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item command="rename">
                      <AppIcon name="edit" :size="15" />
                      <span>重命名</span>
                    </el-dropdown-item>
                    <el-dropdown-item :command="isSessionPinned(item) ? 'unpin' : 'pin'">
                      <AppIcon name="pin" :size="15" />
                      <span>{{ isSessionPinned(item) ? '取消置顶' : '置顶' }}</span>
                    </el-dropdown-item>
                    <el-dropdown-item command="delete" divided class="assistant-session-menu__danger">
                      <AppIcon name="close" :size="15" />
                      <span>删除</span>
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </article>
          </div>
        </section>
      </div>
    </div>

    <footer class="assistant-sidebar__footer">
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
          <small :title="bindingHelperText">{{ bindingLabel }}</small>
        </div>
      </div>
      <button
        type="button"
        class="assistant-icon-btn"
        :disabled="loading"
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

const props = defineProps<{
  sessions: AssistantSessionPageItem[]
  total: number
  activeSessionId: number | null
  loading: boolean
  creating: boolean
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
}>()

const emit = defineEmits<{
  (event: 'create'): void
  (event: 'refresh'): void
  (event: 'select', sessionId: number): void
  (event: 'command', item: AssistantSessionPageItem, command: AssistantSessionCommand): void
  (event: 'toggle-collapse'): void
  (event: 'close-mobile'): void
}>()

const userStore = useUserStore()
const rootRef = ref<HTMLElement | null>(null)
const searchInputRef = ref<HTMLInputElement | null>(null)
const searchOpen = ref(false)
const searchKeyword = ref('')
const avatarLoadFailed = ref(false)

const displayName = computed(() => userStore.profile?.nickname || userStore.profile?.username || '学习者')
const avatarText = computed(() => Array.from(displayName.value)[0]?.toUpperCase() || '学')
const avatarSrc = computed(() => resolveAvatarUrl(userStore.profile?.avatarUrl))

watch(avatarSrc, () => {
  avatarLoadFailed.value = false
})

const startOfDay = (date: Date) => new Date(date.getFullYear(), date.getMonth(), date.getDate()).getTime()

const groupedSessions = computed(() => {
  const kw = searchKeyword.value.trim().toLowerCase()
  const filtered = kw
    ? props.sessions.filter((item) => (item.title || '新对话').toLowerCase().includes(kw))
    : props.sessions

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

  for (const item of filtered) {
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
  emit('command', item, String(command) as AssistantSessionCommand)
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

.assistant-session-group__title {
  margin: 0 0 4px;
  padding: 0 10px;
  color: var(--muted);
  font-size: 11.5px;
  font-weight: 500;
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
  padding: 2px 4px 2px 2px;
  border-radius: 11px;
  background: transparent;
  transition: background-color var(--duration-fast) ease;
}

.assistant-session-card:hover {
  background: var(--bg-secondary);
}

.assistant-session-card--active {
  background: color-mix(in srgb, #4d6bfe 10%, var(--bg-secondary));
}

.assistant-session-card__select {
  display: flex;
  flex: 1;
  align-items: center;
  min-width: 0;
  height: 36px;
  padding: 0 8px;
  border: 0;
  border-radius: 9px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 13.5px;
  text-align: left;
  cursor: pointer;
}

.assistant-session-card:hover .assistant-session-card__select,
.assistant-session-card--active .assistant-session-card__select {
  color: var(--text);
}

.assistant-session-card--active .assistant-session-card__select {
  font-weight: 550;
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
  width: 28px;
  height: 28px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--muted);
  opacity: 0;
  cursor: pointer;
  transition:
    opacity var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.assistant-session-card:hover .assistant-session-card__menu-button,
.assistant-session-card--active .assistant-session-card__menu-button,
.assistant-session-card__menu-button:focus-visible {
  opacity: 1;
}

.assistant-session-card__menu-button:hover:not(:disabled) {
  background: var(--panel);
  color: var(--text);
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

.assistant-sidebar__user-meta small {
  overflow: hidden;
  color: var(--muted);
  font-size: 11px;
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
