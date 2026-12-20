<template>
  <header
    class="assistant-topbar"
    :class="{ 'assistant-topbar--draggable': draggable }"
    @pointerdown="handlePointerDown"
  >
    <div class="assistant-topbar__left">
      <button
        v-if="workspaceMode"
        type="button"
        class="assistant-top-button assistant-top-button--back"
        aria-label="返回"
        title="返回"
        @click="emit('close')"
      >
        <AppIcon name="arrow-left" :size="22" />
      </button>
      <button
        ref="menuButtonRef"
        type="button"
        class="assistant-topbar__menu-button"
        aria-label="打开会话菜单"
        :aria-expanded="mobileSidebarOpen"
        @click="emit('open-menu')"
      >
        <AppIcon name="menu" :size="19" />
      </button>

      <!-- DeepSeek 风格：桌面端侧边栏收起时的左上角胶囊工具条 -->
      <div v-if="sidebarCollapsed" class="assistant-collapsed-dock">
        <AssistantMark :size="24" class="assistant-collapsed-dock__logo" />
        <div class="assistant-collapsed-dock__pill" role="toolbar" aria-label="对话快捷操作">
          <button
            type="button"
            class="assistant-dock-btn"
            aria-label="展开侧边栏"
            title="展开侧边栏"
            @click="emit('expand-sidebar')"
          >
            <svg
              width="16"
              height="16"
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
          <button
            type="button"
            class="assistant-dock-btn"
            aria-label="搜索历史对话"
            title="搜索对话"
            @click="emit('search-sessions')"
          >
            <AppIcon name="search" :size="16" />
          </button>
          <button
            type="button"
            class="assistant-dock-btn"
            aria-label="开启新对话"
            title="开启新对话"
            @click="emit('create-session')"
          >
            <svg
              width="16"
              height="16"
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
          </button>
        </div>
      </div>
    </div>

    <div class="assistant-topbar__title-block">
      <h1 v-if="showTitle" :title="draggable ? `${title}（按住此处可拖动窗口）` : title">{{ title }}</h1>
      <span v-else class="assistant-topbar__mobile-brand">
        <AssistantMark :size="18" />
        <span>{{ ASSISTANT_NAME }}</span>
      </span>
    </div>

    <div class="assistant-topbar__actions">
      <button
        type="button"
        class="assistant-top-button assistant-top-button--mobile-new"
        aria-label="开启新对话"
        title="新对话"
        @click="emit('create-session')"
      >
        <svg
          width="18"
          height="18"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="1.85"
          stroke-linecap="round"
          stroke-linejoin="round"
          aria-hidden="true"
        >
          <path d="M12 20h9" />
          <path d="M16.5 3.5a2.12 2.12 0 1 1 3 3L7 19l-4 1 1-4Z" />
        </svg>
      </button>
      <button
        v-if="!workspaceMode"
        type="button"
        class="assistant-top-button assistant-top-button--desktop-only"
        :aria-label="maximized ? '缩小 AI 助手窗口' : '放大 AI 助手窗口'"
        :title="maximized ? '还原窗口' : '放大窗口'"
        :aria-pressed="maximized"
        @click="emit('toggle-maximize')"
      >
        <svg
          width="18"
          height="18"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="1.8"
          stroke-linecap="round"
          stroke-linejoin="round"
          aria-hidden="true"
        >
          <path v-if="maximized" d="M9 3v6H3m18 0h-6V3M3 15h6v6m6 0v-6h6" />
          <path v-else d="M8 3H3v5m13-5h5v5M3 16v5h5m13-5v5h-5" />
        </svg>
      </button>
      <button
        type="button"
        class="assistant-top-button assistant-top-button--close"
        :class="{ 'assistant-top-button--mobile-only': workspaceMode }"
        :aria-label="`关闭${ASSISTANT_NAME}`"
        title="关闭"
        @click="emit('close')"
      >
        <AppIcon name="close" :size="18" />
      </button>
    </div>
  </header>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { ASSISTANT_NAME } from '@/config/brand'
import AppIcon from '@/components/AppIcon.vue'
import AssistantMark from '@/components/assistant/AssistantMark.vue'

const props = defineProps<{
  title: string
  showTitle?: boolean
  loading: boolean
  sidebarCollapsed?: boolean
  mobileSidebarOpen: boolean
  draggable?: boolean
  maximized?: boolean
  workspaceMode?: boolean
}>()

const emit = defineEmits<{
  (event: 'open-menu'): void
  (event: 'expand-sidebar'): void
  (event: 'search-sessions'): void
  (event: 'create-session'): void
  (event: 'refresh'): void
  (event: 'close'): void
  (event: 'toggle-maximize'): void
  (event: 'drag-start', pointerEvent: PointerEvent): void
}>()

const handlePointerDown = (event: PointerEvent) => {
  if (!props.draggable) return
  if ((event.target as HTMLElement | null)?.closest('button, a, input, select, textarea')) return
  emit('drag-start', event)
}

/** 移动端菜单按钮，收起侧栏后焦点回到这里。 */
const menuButtonRef = ref<HTMLButtonElement | null>(null)

defineExpose({ menuButtonRef })
</script>

<style scoped>
.assistant-topbar {
  display: grid;
  grid-template-columns: 1fr auto 1fr;
  flex: 0 0 auto;
  align-items: center;
  gap: 12px;
  min-height: 46px;
  margin-bottom: 6px;
}

.assistant-topbar--draggable {
  cursor: grab;
  user-select: none;
  touch-action: none;
}

.assistant-topbar--draggable:active {
  cursor: grabbing;
}

.assistant-topbar__left {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.assistant-collapsed-dock {
  display: inline-flex;
  align-items: center;
  gap: 12px;
}

.assistant-collapsed-dock__logo {
  flex-shrink: 0;
}

.assistant-collapsed-dock__pill {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 4px 6px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: var(--panel);
  box-shadow: var(--shadow-sm);
}

.assistant-dock-btn {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.assistant-dock-btn:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.assistant-topbar__title-block {
  min-width: 0;
  max-width: 360px;
  text-align: center;
}

.assistant-topbar h1 {
  margin: 0;
  color: var(--text);
  font-size: 15px;
  font-weight: 600;
  line-height: 1.4;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.assistant-topbar__actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 6px;
}

.assistant-top-button {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  padding: 0;
  border: 0;
  border-radius: 9px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
  transition:
    background var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.assistant-top-button:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.assistant-top-button--back {
  border-radius: 50%;
  color: var(--text-secondary);
}

.assistant-topbar__menu-button,
.assistant-topbar__mobile-brand,
.assistant-top-button--mobile-new,
.assistant-top-button--mobile-only {
  display: none;
}

@media (max-width: 900px) {
  .assistant-topbar {
    grid-template-columns: 76px minmax(0, 1fr) 76px;
    min-height: 50px;
    margin-bottom: 0;
    padding: 4px 0;
    border-bottom: 1px solid var(--line-subtle, var(--line));
  }

  .assistant-collapsed-dock,
  .assistant-top-button--desktop-only,
  .assistant-top-button--back {
    display: none;
  }

  .assistant-topbar__title-block {
    display: flex;
    align-items: center;
    justify-content: center;
    max-width: none;
  }

  .assistant-topbar__mobile-brand {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    color: var(--text);
    font-size: 15.5px;
    font-weight: 650;
    letter-spacing: 0.01em;
  }

  .assistant-topbar__menu-button {
    display: grid;
    place-items: center;
    width: 38px;
    height: 38px;
    padding: 0;
    border: 0;
    border-radius: 10px;
    background: transparent;
    color: var(--text-secondary);
    cursor: pointer;
  }

  .assistant-topbar__menu-button:hover {
    background: var(--bg-secondary);
    color: var(--text);
  }

  .assistant-top-button--mobile-new,
  .assistant-top-button--mobile-only {
    display: grid;
  }

  .assistant-topbar__actions {
    gap: 2px;
  }

  .assistant-top-button {
    width: 36px;
    height: 36px;
    color: var(--text-secondary);
  }
}
</style>
