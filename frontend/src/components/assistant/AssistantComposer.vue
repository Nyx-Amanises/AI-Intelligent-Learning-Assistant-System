<template>
  <div class="assistant-composer" :class="`assistant-composer--${variant}`">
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
        <div ref="modeMenuRef" class="composer-mode">
          <button
            type="button"
            class="composer-mode__trigger"
            :class="{ 'is-open': modeMenuOpen }"
            aria-haspopup="menu"
            :aria-expanded="modeMenuOpen"
            :title="deepThinking ? '当前：深度思考（点击切换）' : '当前：快速回答（点击切换）'"
            @click="modeMenuOpen = !modeMenuOpen"
          >
            <span>{{ deepThinking ? '深度思考' : '快速' }}</span>
            <svg
              class="composer-mode__chevron"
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

          <Transition name="mode-pop">
            <div v-if="modeMenuOpen" class="composer-mode__menu" role="menu" aria-label="选择回答模式">
              <button
                type="button"
                role="menuitemradio"
                class="composer-mode__option"
                :class="{ 'is-selected': deepThinking }"
                :aria-checked="deepThinking"
                @click="selectMode(true)"
              >
                <span class="composer-mode__option-main">
                  <strong>深度思考</strong>
                  <small>先推理再作答，适合难题推导与深度拆解</small>
                </span>
                <span v-if="deepThinking" class="composer-mode__check" aria-hidden="true">✓</span>
              </button>
              <button
                type="button"
                role="menuitemradio"
                class="composer-mode__option"
                :class="{ 'is-selected': !deepThinking }"
                :aria-checked="!deepThinking"
                @click="selectMode(false)"
              >
                <span class="composer-mode__option-main">
                  <strong>快速</strong>
                  <small>秒回快答，适合查概念、找资料与日常问答</small>
                </span>
                <span v-if="!deepThinking" class="composer-mode__check" aria-hidden="true">✓</span>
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
            width="17"
            height="17"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="2.4"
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

const props = withDefaults(
  defineProps<{
    modelValue: string
    /** hero：欢迎页居中大输入框；dock：会话底部输入条。 */
    variant?: 'hero' | 'dock'
    sending?: boolean
    disabled?: boolean
    deepThinking?: boolean
    webSearch?: boolean
  }>(),
  {
    variant: 'dock',
    sending: false,
    disabled: false,
    deepThinking: true,
    webSearch: true
  }
)

const emit = defineEmits<{
  (event: 'update:modelValue', value: string): void
  (event: 'update:deepThinking', value: boolean): void
  (event: 'update:webSearch', value: boolean): void
  (event: 'send'): void
  (event: 'stop'): void
}>()

const textareaRef = ref<HTMLTextAreaElement | null>(null)
const modeMenuRef = ref<HTMLElement | null>(null)
const modeMenuOpen = ref(false)

const text = computed({
  get: () => props.modelValue,
  set: (value: string) => emit('update:modelValue', value)
})

const placeholderText = computed(() =>
  props.variant === 'hero' ? `问问 ${APP_NAME} AI` : `继续追问 ${APP_NAME} AI…`
)

const selectMode = (thinking: boolean) => {
  emit('update:deepThinking', thinking)
  modeMenuOpen.value = false
}

const handleDocumentPointerDown = (event: PointerEvent) => {
  if (!modeMenuOpen.value) return
  if (modeMenuRef.value?.contains(event.target as Node)) return
  modeMenuOpen.value = false
}

const handleDocumentKeydown = (event: KeyboardEvent) => {
  if (event.key === 'Escape' && modeMenuOpen.value) {
    modeMenuOpen.value = false
  }
}

const autoResize = () => {
  const el = textareaRef.value
  if (!el) return
  el.style.height = 'auto'
  const maxHeight = props.variant === 'hero' ? 180 : 148
  el.style.height = `${Math.min(el.scrollHeight, maxHeight)}px`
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
/* Google Gemini 风格 26px 悬浮白胶囊输入容器 */
.assistant-composer {
  width: min(740px, 100%);
  padding: 14px 16px 12px 18px;
  border: 1px solid var(--line);
  border-radius: 26px;
  background: var(--panel);
  box-shadow:
    0 2px 10px rgb(15 23 42 / 4%),
    0 8px 28px -14px rgb(15 23 42 / 10%);
  transition:
    border-color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease,
    background-color var(--duration-fast) ease;
}

.assistant-composer:focus-within {
  border-color: color-mix(in srgb, #1a73e8 42%, var(--line));
  box-shadow:
    0 4px 16px rgb(26 115 232 / 8%),
    0 12px 30px -16px rgb(15 23 42 / 12%);
}

.assistant-composer--dock {
  flex: 0 0 auto;
  width: min(780px, 100%);
  margin: 8px auto 0;
  padding: 12px 14px 10px 16px;
  border-radius: 24px;
}

.assistant-textarea {
  display: block;
  width: 100%;
  min-height: 44px;
  max-height: 180px;
  padding: 2px 2px;
  border: 0;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-size: 15.5px;
  line-height: 1.6;
  outline: none;
  resize: none;
}

.assistant-textarea--compact {
  min-height: 32px;
  max-height: 148px;
  font-size: 15px;
  line-height: 1.55;
}

.assistant-textarea::placeholder {
  color: var(--muted);
}

.assistant-composer__bottom {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 8px;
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

/* Gemini 风格轻量模式选择器（深度思考 / 快速） */
.composer-mode {
  position: relative;
}

.composer-mode__trigger {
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

.composer-mode__trigger:hover,
.composer-mode__trigger.is-open {
  background: var(--bg-secondary);
  color: var(--text);
}

.composer-mode__chevron {
  color: var(--muted);
  transition: transform 0.16s ease;
}

.composer-mode__trigger.is-open .composer-mode__chevron {
  transform: rotate(180deg);
}

.composer-mode__menu {
  position: absolute;
  right: 0;
  bottom: calc(100% + 10px);
  z-index: 30;
  width: 248px;
  padding: 6px;
  border: 1px solid var(--line);
  border-radius: 16px;
  background: var(--panel);
  box-shadow:
    0 12px 32px -8px rgb(15 23 42 / 16%),
    0 2px 8px rgb(15 23 42 / 6%);
}

.composer-mode__option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  width: 100%;
  padding: 10px 11px;
  border: 0;
  border-radius: 11px;
  background: transparent;
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
  transition: background-color var(--duration-fast) ease;
}

.composer-mode__option:hover {
  background: var(--bg-secondary);
}

.composer-mode__option.is-selected {
  background: color-mix(in srgb, #1a73e8 8%, var(--panel));
}

.composer-mode__option-main {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.composer-mode__option-main strong {
  color: var(--text);
  font-size: 13.5px;
  font-weight: 600;
}

.composer-mode__option-main small {
  color: var(--muted);
  font-size: 11.5px;
  line-height: 1.4;
}

.composer-mode__check {
  color: #1a73e8;
  font-size: 14px;
  font-weight: 700;
  flex-shrink: 0;
}

.mode-pop-enter-active,
.mode-pop-leave-active {
  transition:
    opacity 0.14s ease,
    transform 0.16s cubic-bezier(0.22, 1, 0.36, 1);
}

.mode-pop-enter-from,
.mode-pop-leave-to {
  opacity: 0;
  transform: translateY(6px) scale(0.97);
}

.assistant-circle-btn {
  display: inline-grid;
  place-items: center;
  width: 36px;
  height: 36px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    transform var(--duration-fast) ease,
    opacity var(--duration-fast) ease;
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
  background: var(--bg-secondary);
  color: var(--muted);
  cursor: default;
}

.assistant-circle-btn--stop {
  background: color-mix(in srgb, #1a73e8 14%, var(--panel));
  color: #1a73e8;
}

.assistant-circle-btn--stop:hover {
  background: color-mix(in srgb, #1a73e8 22%, var(--panel));
}

.assistant-circle-btn__stop-sq {
  width: 11px;
  height: 11px;
  border-radius: 3px;
  background: currentColor;
}

:global(html[data-theme='dark'] .assistant-composer) {
  background: #1e2024;
  border-color: rgb(255 255 255 / 10%);
  box-shadow: 0 4px 20px rgb(0 0 0 / 28%);
}

:global(html[data-theme='dark'] .assistant-composer:focus-within) {
  border-color: rgb(138 180 248 / 45%);
}

:global(html[data-theme='dark'] .composer-mode__menu) {
  background: #22252b;
  border-color: rgb(255 255 255 / 12%);
}

:global(html[data-theme='dark'] .composer-mode__option.is-selected) {
  background: rgb(138 180 248 / 12%);
}

:global(html[data-theme='dark'] .composer-mode__check) {
  color: #8ab4f8;
}

:global(html[data-theme='dark'] .assistant-circle-btn--send:not(:disabled)) {
  background: #8ab4f8;
  color: #0b1220;
}

@media (max-width: 760px) {
  .assistant-composer {
    padding: 12px 12px 10px 16px;
    border-radius: 26px;
  }

  .assistant-textarea {
    min-height: 30px;
    max-height: 120px;
    font-size: 16px;
    line-height: 1.5;
  }

  .assistant-composer__bottom {
    margin-top: 6px;
  }
}
</style>
