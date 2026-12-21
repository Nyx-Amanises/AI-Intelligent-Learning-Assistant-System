<template>
  <div
    class="assistant-composer"
    :class="[
      `assistant-composer--${variant}`,
      { 'assistant-composer--multiline': isMultiline }
    ]"
  >
    <textarea
      ref="textareaRef"
      v-model="text"
      class="assistant-textarea"
      :class="{ 'assistant-textarea--compact': variant === 'dock' }"
      maxlength="4000"
      rows="1"
      :aria-label="variant === 'hero' ? `向${ASSISTANT_NAME}提问` : `继续向${ASSISTANT_NAME}提问`"
      :placeholder="placeholderText"
      @input="autoResize"
      @keydown="handleKeydown"
    />

    <div class="assistant-composer__bottom">
      <div class="assistant-composer__left">
        <span v-if="modelValue.length > 3200" class="assistant-composer__count">{{ modelValue.length }}/4000</span>
      </div>

      <div class="assistant-composer__actions">
        <!-- 桌面端在输入框放向下箭头思考强度选择器；移动端已移至左上角菜单图标右边 -->
        <div ref="effortMenuRef" class="composer-effort">
          <button
            type="button"
            class="composer-effort__trigger"
            :class="{ 'is-open': effortMenuOpen }"
            aria-haspopup="menu"
            :aria-expanded="effortMenuOpen"
            :disabled="!deepThinking"
            :title="deepThinking ? '选择思考强度' : '已在学习偏好中关闭深度思考'"
            @click="deepThinking && (effortMenuOpen = !effortMenuOpen)"
          >
            <span>{{ effortTriggerLabel }}</span>
            <svg
              v-if="deepThinking"
              class="composer-effort__chevron"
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
            <div v-if="effortMenuOpen && deepThinking" class="composer-effort__menu" role="menu" aria-label="选择思考强度">
              <p class="composer-effort__heading">思考强度</p>
              <button
                v-for="opt in THINKING_EFFORT_OPTIONS"
                :key="opt.value"
                type="button"
                role="menuitemradio"
                class="composer-effort__option"
                :class="{ 'is-selected': thinkingEffort === opt.value }"
                :aria-checked="thinkingEffort === opt.value"
                @click="selectEffort(opt.value)"
              >
                <span class="composer-effort__option-main">
                  <strong>{{ opt.label }}</strong>
                  <small>{{ opt.description }}</small>
                </span>
                <span v-if="thinkingEffort === opt.value" class="composer-effort__check" aria-hidden="true">✓</span>
              </button>
            </div>
          </Transition>
        </div>

        <button
          v-if="sending"
          type="button"
          class="assistant-circle-btn assistant-circle-btn--stop"
          aria-label="停止生成"
          title="停止生成"
          @click="emit('stop')"
        >
          <span class="assistant-circle-btn__stop-sq" aria-hidden="true" />
        </button>
        <button
          v-else
          type="button"
          class="assistant-circle-btn assistant-circle-btn--send"
          :disabled="disabled || !modelValue.trim()"
          aria-label="发送消息"
          title="发送（Enter）"
          @click="emit('send')"
        >
          <svg
            width="18"
            height="18"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="2.3"
            stroke-linecap="round"
            stroke-linejoin="round"
            aria-hidden="true"
          >
            <path d="M12 19V5" />
            <path d="m6 11 6-6 6 6" />
          </svg>
        </button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { APP_NAME, ASSISTANT_NAME } from '@/config/brand'
import { THINKING_EFFORT_OPTIONS, type ThinkingEffort } from '@/composables/useAssistantLauncherPrefs'

const props = withDefaults(
  defineProps<{
    modelValue: string
    /** hero：欢迎页居中大输入框；dock：会话底部输入条。 */
    variant?: 'hero' | 'dock'
    sending?: boolean
    disabled?: boolean
    deepThinking?: boolean
    thinkingEffort?: ThinkingEffort
    webSearch?: boolean
  }>(),
  {
    variant: 'dock',
    sending: false,
    disabled: false,
    deepThinking: true,
    thinkingEffort: 'high',
    webSearch: true
  }
)

const emit = defineEmits<{
  (event: 'update:modelValue', value: string): void
  (event: 'update:deepThinking', value: boolean): void
  (event: 'update:thinkingEffort', value: ThinkingEffort): void
  (event: 'update:webSearch', value: boolean): void
  (event: 'send'): void
  (event: 'stop'): void
}>()

const textareaRef = ref<HTMLTextAreaElement | null>(null)
const effortMenuRef = ref<HTMLElement | null>(null)
const effortMenuOpen = ref(false)
const isMultiline = ref(false)

const text = computed({
  get: () => props.modelValue,
  set: (value: string) => emit('update:modelValue', value)
})

const placeholderText = computed(() =>
  props.variant === 'hero' ? `问问 ${APP_NAME} AI` : `继续追问 ${APP_NAME} AI…`
)

const effortTriggerLabel = computed(() => {
  if (!props.deepThinking) return '快速'
  const short = THINKING_EFFORT_OPTIONS.find((item) => item.value === props.thinkingEffort)?.shortLabel || '高'
  return `思考 · ${short}`
})

const selectEffort = (effort: ThinkingEffort) => {
  emit('update:thinkingEffort', effort)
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

const autoResize = () => {
  const el = textareaRef.value
  if (!el) return
  el.style.height = 'auto'
  const maxHeight = props.variant === 'hero' ? 180 : 148
  const nextHeight = Math.min(el.scrollHeight, maxHeight)
  el.style.height = `${nextHeight}px`
  isMultiline.value = nextHeight > 44 || props.modelValue.includes('\n')
}

watch(
  () => props.modelValue,
  () => {
    void nextTick(autoResize)
  }
)

/** 回车发送、Shift + 回车换行；输入法组合输入期间的回车不触发发送。 */
const handleKeydown = (event: KeyboardEvent) => {
  if (event.isComposing || event.keyCode === 229) return
  if (event.key === 'Enter' && !event.shiftKey) {
    event.preventDefault()
    if (props.disabled || props.sending || !props.modelValue.trim()) return
    emit('send')
  }
}

onMounted(() => {
  document.addEventListener('pointerdown', handleDocumentPointerDown)
  document.addEventListener('keydown', handleDocumentKeydown)
})

onBeforeUnmount(() => {
  document.removeEventListener('pointerdown', handleDocumentPointerDown)
  document.removeEventListener('keydown', handleDocumentKeydown)
})

defineExpose({
  focus: () => textareaRef.value?.focus()
})
</script>

<style scoped>
/* 对标 Gemini 悬浮纯白大胶囊：无生硬边框，柔和弥散投影浮在淡蓝光晕上 */
.assistant-composer {
  width: min(720px, 100%);
  padding: 14px 14px 12px 20px;
  border: 0;
  border-radius: 28px;
  background: #ffffff;
  box-shadow:
    0 6px 28px -8px rgb(37 99 235 / 15%),
    0 2px 8px -2px rgb(15 23 42 / 6%),
    0 0 0 1px rgb(15 23 42 / 5%);
  transition:
    box-shadow var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    border-radius 0.16s ease;
}

.assistant-composer:focus-within {
  box-shadow:
    0 8px 32px -8px rgb(37 99 235 / 22%),
    0 2px 10px -2px rgb(15 23 42 / 7%),
    0 0 0 1.5px rgb(26 115 232 / 32%);
}

.assistant-composer--dock {
  flex: 0 0 auto;
  width: min(760px, 100%);
  margin: 8px auto 0;
  padding: 12px 12px 10px 18px;
  border-radius: 26px;
}

.assistant-textarea {
  display: block;
  width: 100%;
  min-height: 40px;
  max-height: 180px;
  padding: 2px 2px;
  border: 0;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-size: 16px;
  line-height: 1.55;
  outline: none;
  resize: none;
}

.assistant-textarea--compact {
  min-height: 30px;
  max-height: 148px;
  font-size: 15.5px;
  line-height: 1.5;
}

.assistant-textarea::placeholder {
  color: var(--muted);
}

.assistant-composer__bottom {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 6px;
}

.assistant-composer__left {
  display: flex;
  align-items: center;
  min-width: 0;
}

.assistant-composer__actions {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  gap: 8px;
}

.assistant-composer__count {
  color: var(--muted);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

/* 桌面端输入框内向下箭头思考强度选择器 */
.composer-effort {
  position: relative;
}

.composer-effort__trigger {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 34px;
  padding: 0 11px;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 13px;
  font-weight: 550;
  white-space: nowrap;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.composer-effort__trigger:hover:not(:disabled),
.composer-effort__trigger.is-open {
  background: var(--bg-secondary);
  color: var(--text);
}

.composer-effort__trigger:disabled {
  opacity: 0.72;
  cursor: default;
}

.composer-effort__chevron {
  color: var(--muted);
  transition: transform 0.16s ease;
}

.composer-effort__trigger.is-open .composer-effort__chevron {
  transform: rotate(180deg);
}

.composer-effort__menu {
  position: absolute;
  right: 0;
  bottom: calc(100% + 10px);
  z-index: 30;
  width: 248px;
  padding: 8px 6px 6px;
  border: 1px solid var(--line);
  border-radius: 18px;
  background: var(--panel);
  box-shadow:
    0 14px 36px -10px rgb(15 23 42 / 18%),
    0 2px 8px rgb(15 23 42 / 6%);
}

.composer-effort__heading {
  margin: 0 0 6px;
  padding: 0 10px;
  color: var(--muted);
  font-size: 11.5px;
  font-weight: 600;
}

.composer-effort__option {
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

.composer-effort__option:hover {
  background: var(--bg-secondary);
}

.composer-effort__option.is-selected {
  background: color-mix(in srgb, #1a73e8 9%, var(--panel));
}

.composer-effort__option-main {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.composer-effort__option-main strong {
  color: var(--text);
  font-size: 13.5px;
  font-weight: 600;
}

.composer-effort__option-main small {
  color: var(--muted);
  font-size: 11.5px;
  line-height: 1.4;
}

.composer-effort__check {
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
  transform: translateY(6px) scale(0.97);
}

.assistant-circle-btn {
  display: inline-grid;
  place-items: center;
  width: 40px;
  height: 40px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease,
    transform var(--duration-fast) ease;
}

.assistant-circle-btn--send {
  background: #1a73e8;
  color: #ffffff;
}

.assistant-circle-btn--send:hover:not(:disabled) {
  background: #1557b0;
}

.assistant-circle-btn--send:active:not(:disabled) {
  transform: scale(0.94);
}

.assistant-circle-btn--send:disabled {
  background: #e6f0ff;
  color: #1e3a8a;
  opacity: 0.72;
  cursor: default;
}

.assistant-circle-btn--stop {
  background: #e6f0ff;
  color: #1a73e8;
}

.assistant-circle-btn__stop-sq {
  width: 11px;
  height: 11px;
  border-radius: 3px;
  background: currentColor;
}

:global(html[data-theme='dark'] .assistant-composer) {
  background: #1e222b;
  box-shadow:
    0 8px 28px rgb(0 0 0 / 38%),
    0 0 0 1px rgb(255 255 255 / 9%);
}

:global(html[data-theme='dark'] .assistant-composer:focus-within) {
  box-shadow:
    0 10px 32px rgb(0 0 0 / 45%),
    0 0 0 1.5px rgb(138 180 248 / 42%);
}

:global(html[data-theme='dark'] .composer-effort__menu) {
  background: #222630;
  border-color: rgb(255 255 255 / 12%);
}

:global(html[data-theme='dark'] .composer-effort__option.is-selected) {
  background: rgb(138 180 248 / 14%);
}

:global(html[data-theme='dark'] .composer-effort__check) {
  color: #8ab4f8;
}

:global(html[data-theme='dark'] .assistant-circle-btn--send:not(:disabled)) {
  background: #8ab4f8;
  color: #0b1220;
}

:global(html[data-theme='dark'] .assistant-circle-btn--send:disabled) {
  background: rgb(138 180 248 / 16%);
  color: #8ab4f8;
}

/* 移动端完美还原 Gemini 手机版纯白全圆角悬浮大胶囊：思考强度已移至左上角，底栏极简一行 */
@media (max-width: 900px) {
  .composer-effort {
    display: none;
  }
}

@media (max-width: 760px) {
  .assistant-composer {
    display: flex;
    flex-direction: row;
    align-items: center;
    gap: 8px;
    min-height: 58px;
    padding: 8px 10px 8px 20px;
    border-radius: 999px;
    box-shadow:
      0 8px 28px -6px rgb(37 99 235 / 18%),
      0 2px 8px -2px rgb(15 23 42 / 7%);
  }

  .assistant-composer--multiline {
    flex-direction: column;
    align-items: stretch;
    gap: 6px;
    padding: 12px 12px 10px 18px;
    border-radius: 26px;
  }

  .assistant-textarea {
    flex: 1 1 auto;
    min-height: 26px;
    max-height: 120px;
    padding: 4px 0;
    font-size: 16px;
    line-height: 1.45;
  }

  .assistant-composer__bottom {
    margin-top: 0;
    flex-shrink: 0;
  }

  .assistant-composer--multiline .assistant-composer__bottom {
    justify-content: flex-end;
  }
}
</style>
