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
        <svg
          width="20"
          height="20"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="2"
          stroke-linecap="round"
          aria-hidden="true"
        >
          <path d="M4 9h16M4 15h16" />
        </svg>
      </button>

      <!-- 移动端对标 Gemini：左上角菜单图标右边放置思考强度下拉栏 -->
      <div ref="effortMenuRef" class="assistant-mobile-effort">
        <button
          type="button"
          class="assistant-mobile-effort__trigger"
          :class="{ 'is-open': effortMenuOpen }"
          aria-haspopup="menu"
          :aria-expanded="effortMenuOpen"
          :disabled="!deepThinking"
          :title="deepThinking ? '切换思考强度' : '已在学习偏好中关闭深度思考'"
          @click="deepThinking && (effortMenuOpen = !effortMenuOpen)"
        >
          <strong class="assistant-mobile-effort__brand">{{ APP_NAME }}</strong>
          <span class="assistant-mobile-effort__level">{{ effortShortLabel }}</span>
          <svg
            v-if="deepThinking"
            class="assistant-mobile-effort__chevron"
            width="14"
            height="14"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="2"
            stroke-linecap="round"
            stroke-linejoin="round"
            aria-hidden="true"
          >
            <path d="m6 9 6 6 6-6" />
          </svg>
        </button>

        <Transition name="effort-pop">
          <div v-if="effortMenuOpen && deepThinking" class="assistant-mobile-effort__menu" role="menu" aria-label="选择思考强度">
            <p class="assistant-mobile-effort__heading">思考强度</p>
            <button
              v-for="opt in THINKING_EFFORT_OPTIONS"
              :key="opt.value"
              type="button"
              role="menuitemradio"
              class="assistant-mobile-effort__option"
              :class="{ 'is-selected': thinkingEffort === opt.value }"
              :aria-checked="thinkingEffort === opt.value"
              @click="pickEffort(opt.value)"
            >
              <span class="assistant-mobile-effort__option-main">
                <strong>{{ opt.label }}</strong>
                <small>{{ opt.description }}</small>
              </span>
              <span v-if="thinkingEffort === opt.value" class="assistant-mobile-effort__check" aria-hidden="true">✓</span>
            </button>
          </div>
        </Transition>
      </div>

      <!-- 桌面端侧边栏收起时的左上角胶囊工具条 -->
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
          width="19"
          height="19"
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
        v-if="!workspaceMode"
        type="button"
        class="assistant-top-button assistant-top-button--close"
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
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { APP_NAME, ASSISTANT_NAME } from '@/config/brand'
import AppIcon from '@/components/AppIcon.vue'
import AssistantMark from '@/components/assistant/AssistantMark.vue'
import { THINKING_EFFORT_OPTIONS, type ThinkingEffort } from '@/composables/useAssistantLauncherPrefs'

const props = withDefaults(
  defineProps<{
    title: string
    showTitle?: boolean
    loading: boolean
    sidebarCollapsed?: boolean
    mobileSidebarOpen: boolean
    draggable?: boolean
    maximized?: boolean
    workspaceMode?: boolean
    deepThinking?: boolean
    thinkingEffort?: ThinkingEffort
  }>(),
  {
    deepThinking: true,
    thinkingEffort: 'high'
  }
)

const emit = defineEmits<{
  (event: 'open-menu'): void
  (event: 'expand-sidebar'): void
  (event: 'search-sessions'): void
  (event: 'create-session'): void
  (event: 'refresh'): void
  (event: 'close'): void
  (event: 'toggle-maximize'): void
  (event: 'update:thinkingEffort', value: ThinkingEffort): void
  (event: 'drag-start', pointerEvent: PointerEvent): void
}>()

const effortMenuRef = ref<HTMLElement | null>(null)
const effortMenuOpen = ref(false)

const effortShortLabel = computed(() => {
  if (!props.deepThinking) return '快速'
  return THINKING_EFFORT_OPTIONS.find((item) => item.value === props.thinkingEffort)?.shortLabel || '高'
})

const pickEffort = (value: ThinkingEffort) => {
  emit('update:thinkingEffort', value)
  effortMenuOpen.value = false
}

const handleDocumentPointerDown = (event: PointerEvent) => {
  if (!effortMenuOpen.value) return
  if (effortMenuRef.value?.contains(event.target as Node)) return
  effortMenuOpen.value = false
}

const handleDocumentKeydown = (event: KeyboardEvent) => {
  if (event.key === 'Escape' && effortMenuOpen.value) {
    effortMenuOpen.value = false
  }
}

const handlePointerDown = (event: PointerEvent) => {
  if (!props.draggable) return
  if ((event.target as HTMLElement | null)?.closest('button, a, input, select, textarea')) return
  emit('drag-start', event)
}

onMounted(() => {
  document.addEventListener('pointerdown', handleDocumentPointerDown)
  document.addEventListener('keydown', handleDocumentKeydown)
})

onBeforeUnmount(() => {
  document.removeEventListener('pointerdown', handleDocumentPointerDown)
  document.removeEventListener('keydown', handleDocumentKeydown)
})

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
.assistant-mobile-effort,
.assistant-top-button--mobile-new {
  display: none;
}

@media (max-width: 900px) {
  .assistant-topbar {
    grid-template-columns: auto minmax(0, 1fr) auto;
    min-height: 50px;
    margin-bottom: 0;
    padding: 6px 0 4px;
    border-bottom: 0;
  }

  .assistant-topbar__left {
    gap: 6px;
  }

  .assistant-collapsed-dock,
  .assistant-top-button--desktop-only,
  .assistant-top-button--back {
    display: none;
  }

  .assistant-topbar__title-block {
    max-width: none;
    padding: 0 6px;
  }

  .assistant-topbar h1 {
    font-size: 14px;
    font-weight: 500;
    color: var(--muted);
  }

  .assistant-topbar__menu-button {
    display: grid;
    place-items: center;
    width: 38px;
    height: 38px;
    padding: 0;
    border: 0;
    border-radius: 50%;
    background: transparent;
    color: var(--text);
    cursor: pointer;
  }

  .assistant-topbar__menu-button:active {
    background: var(--bg-secondary);
  }

  .assistant-mobile-effort {
    position: relative;
    display: inline-flex;
    align-items: center;
  }

  .assistant-mobile-effort__trigger {
    display: inline-flex;
    align-items: center;
    gap: 5px;
    height: 36px;
    padding: 0 10px 0 6px;
    border: 0;
    border-radius: 999px;
    background: transparent;
    font: inherit;
    cursor: pointer;
    transition: background-color var(--duration-fast) ease;
  }

  .assistant-mobile-effort__trigger:hover:not(:disabled),
  .assistant-mobile-effort__trigger.is-open {
    background: rgb(15 23 42 / 5%);
  }

  .assistant-mobile-effort__trigger:disabled {
    cursor: default;
  }

  .assistant-mobile-effort__brand {
    color: var(--text);
    font-size: 17px;
    font-weight: 600;
    letter-spacing: -0.01em;
  }

  .assistant-mobile-effort__level {
    color: var(--muted);
    font-size: 15.5px;
    font-weight: 500;
  }

  .assistant-mobile-effort__chevron {
    color: var(--muted);
    transition: transform 0.16s ease;
  }

  .assistant-mobile-effort__trigger.is-open .assistant-mobile-effort__chevron {
    transform: rotate(180deg);
  }

  .assistant-mobile-effort__menu {
    position: absolute;
    top: calc(100% + 6px);
    left: 0;
    z-index: 40;
    width: 244px;
    padding: 8px 6px 6px;
    border: 1px solid var(--line);
    border-radius: 18px;
    background: var(--panel);
    box-shadow:
      0 14px 36px -10px rgb(15 23 42 / 18%),
      0 2px 8px rgb(15 23 42 / 6%);
  }

  .assistant-mobile-effort__heading {
    margin: 0 0 6px;
    padding: 0 10px;
    color: var(--muted);
    font-size: 11.5px;
    font-weight: 600;
  }

  .assistant-mobile-effort__option {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
    width: 100%;
    padding: 9px 10px;
    border: 0;
    border-radius: 12px;
    background: transparent;
    color: inherit;
    font: inherit;
    text-align: left;
    cursor: pointer;
    transition: background-color var(--duration-fast) ease;
  }

  .assistant-mobile-effort__option:hover {
    background: var(--bg-secondary);
  }

  .assistant-mobile-effort__option.is-selected {
    background: color-mix(in srgb, #1a73e8 9%, var(--panel));
  }

  .assistant-mobile-effort__option-main {
    display: flex;
    flex-direction: column;
    gap: 2px;
    min-width: 0;
  }

  .assistant-mobile-effort__option-main strong {
    color: var(--text);
    font-size: 13.5px;
    font-weight: 600;
  }

  .assistant-mobile-effort__option-main small {
    color: var(--muted);
    font-size: 11.5px;
    line-height: 1.4;
  }

  .assistant-mobile-effort__check {
    color: #1a73e8;
    font-size: 14px;
    font-weight: 700;
    flex-shrink: 0;
  }

  .effort-pop-enter-active,
  .effort-pop-leave-active {
    transition:
      opacity 0.14s ease,
      transform 0.16s cubic-bezier(0.22, 1, 0.36, 1);
  }

  .effort-pop-enter-from,
  .effort-pop-leave-to {
    opacity: 0;
    transform: translateY(-6px) scale(0.97);
  }

  .assistant-top-button--mobile-new {
    display: grid;
  }

  .assistant-topbar__actions {
    gap: 2px;
  }

  .assistant-top-button {
    width: 38px;
    height: 38px;
    border-radius: 50%;
    color: var(--text);
  }

  :global(html[data-theme='dark']) .assistant-mobile-effort__trigger:hover:not(:disabled),
  :global(html[data-theme='dark']) .assistant-mobile-effort__trigger.is-open {
    background: rgb(255 255 255 / 8%);
  }

  :global(html[data-theme='dark']) .assistant-mobile-effort__menu {
    background: #1f232b;
    border-color: rgb(255 255 255 / 12%);
  }

  :global(html[data-theme='dark']) .assistant-mobile-effort__option.is-selected {
    background: rgb(138 180 248 / 14%);
  }

  :global(html[data-theme='dark']) .assistant-mobile-effort__check {
    color: #8ab4f8;
  }
}
</style>
