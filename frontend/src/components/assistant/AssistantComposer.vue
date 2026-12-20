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
      <div class="assistant-composer__pills">
        <button
          type="button"
          class="composer-pill"
          :class="{ 'is-active': deepThinking }"
          :aria-pressed="deepThinking"
          title="请求模型深度思考；模型返回推理内容时可展开查看"
          @click="emit('update:deepThinking', !deepThinking)"
        >
          <svg
            class="composer-pill__icon"
            width="16"
            height="16"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="1.85"
            aria-hidden="true"
          >
            <ellipse cx="12" cy="12" rx="9" ry="5" transform="rotate(45 12 12)" />
            <ellipse cx="12" cy="12" rx="9" ry="5" transform="rotate(-45 12 12)" />
            <circle cx="12" cy="12" r="2.2" fill="currentColor" stroke="none" />
          </svg>
          <span>深度思考</span>
        </button>

        <button
          type="button"
          class="composer-pill"
          :class="{ 'is-active': webSearch }"
          :aria-pressed="webSearch"
          title="允许助手按问题需要联网，查询实时信息并提供来源"
          @click="emit('update:webSearch', !webSearch)"
        >
          <svg
            class="composer-pill__icon"
            width="16"
            height="16"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="1.8"
            aria-hidden="true"
          >
            <circle cx="12" cy="12" r="8.8" />
            <path d="M3.6 9.5h16.8M3.6 14.5h16.8M12 3.2a13.2 13.2 0 0 1 0 17.6M12 3.2a13.2 13.2 0 0 0 0 17.6" />
          </svg>
          <span>联网搜索</span>
        </button>
      </div>

      <div class="assistant-composer__actions">
        <span v-if="modelValue.length > 3200" class="assistant-composer__count">{{ modelValue.length }}/4000</span>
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
import { computed, nextTick, ref, watch } from 'vue'
import { ASSISTANT_NAME } from '@/config/brand'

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
    webSearch: false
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

const text = computed({
  get: () => props.modelValue,
  set: (value: string) => emit('update:modelValue', value)
})

const placeholderText = computed(() =>
  props.variant === 'hero' ? `给 ${ASSISTANT_NAME} 发送消息` : `继续给 ${ASSISTANT_NAME} 发送消息…`
)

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

defineExpose({
  focus: () => textareaRef.value?.focus()
})
</script>

<style scoped>
.assistant-composer {
  width: min(740px, 100%);
  padding: 14px 16px 12px;
  border: 1px solid var(--line-strong);
  border-radius: 24px;
  background: var(--panel);
  box-shadow:
    0 2px 10px rgb(24 34 31 / 4%),
    0 8px 24px -12px rgb(24 34 31 / 8%);
  transition:
    border-color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease;
}

.assistant-composer:focus-within {
  border-color: color-mix(in srgb, #4d6bfe 52%, var(--line-strong));
  box-shadow:
    0 4px 16px rgb(77 107 254 / 8%),
    0 0 0 3px color-mix(in srgb, #4d6bfe 10%, transparent);
}

.assistant-composer--dock {
  flex: 0 0 auto;
  width: min(780px, 100%);
  margin: 8px auto 0;
  padding: 12px 14px 10px;
  border-radius: 22px;
}

.assistant-textarea {
  display: block;
  width: 100%;
  min-height: 54px;
  max-height: 180px;
  padding: 2px 4px;
  border: 0;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-size: 15.5px;
  line-height: 1.65;
  outline: none;
  resize: none;
}

.assistant-textarea--compact {
  min-height: 36px;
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
  margin-top: 10px;
}

.assistant-composer__pills {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.composer-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 32px;
  padding: 0 12px;
  border: 1px solid var(--line-strong);
  border-radius: 999px;
  background: var(--panel);
  color: var(--text-secondary);
  font: inherit;
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.composer-pill:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.composer-pill.is-active {
  border-color: color-mix(in srgb, #4d6bfe 36%, var(--line));
  background: color-mix(in srgb, #4d6bfe 11%, var(--panel));
  color: #3b63e8;
}

.composer-pill--context {
  max-width: 210px;
  cursor: default;
}

.composer-pill__text {
  overflow: hidden;
  text-overflow: ellipsis;
}

@media (max-width: 760px) {
  .assistant-composer {
    padding: 12px 13px 10px;
    border-radius: 22px;
    background: var(--bg-secondary);
    border-color: var(--line);
    box-shadow: 0 2px 12px rgb(15 23 42 / 5%);
  }

  .assistant-composer:focus-within {
    background: var(--panel);
  }

  .assistant-textarea {
    min-height: 34px;
    max-height: 128px;
    font-size: 16px;
    line-height: 1.5;
  }

  .assistant-composer__bottom {
    margin-top: 8px;
  }

  .composer-pill {
    height: 30px;
    padding: 0 10px;
    font-size: 12.5px;
  }
}

.composer-pill__icon {
  flex-shrink: 0;
}

.assistant-composer__actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}

.assistant-composer__count {
  color: var(--muted);
  font-size: 11.5px;
  font-variant-numeric: tabular-nums;
}

.assistant-circle-btn {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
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
  background: #4d6bfe;
  color: #ffffff;
}

.assistant-circle-btn--send:hover:not(:disabled) {
  background: #3b58ea;
  transform: translateY(-1px);
}

.assistant-circle-btn--send:disabled {
  background: color-mix(in srgb, #4d6bfe 38%, var(--panel));
  color: rgb(255 255 255 / 92%);
  cursor: not-allowed;
}

.assistant-circle-btn--stop {
  border: 1px solid color-mix(in srgb, #4d6bfe 36%, var(--line-strong));
  background: color-mix(in srgb, #4d6bfe 10%, var(--panel));
  color: #3b63e8;
}

.assistant-circle-btn--stop:hover {
  border-color: var(--red);
  background: var(--red-soft);
  color: var(--red);
}

.assistant-circle-btn__stop-sq {
  width: 11px;
  height: 11px;
  border-radius: 2.5px;
  background: currentColor;
}

:global([data-theme='dark'] .composer-pill.is-active) {
  border-color: rgb(118 148 255 / 42%);
  background: rgb(77 107 254 / 20%);
  color: #9bb4ff;
}

@media (max-width: 760px) {
  .assistant-composer {
    padding: 12px 14px 10px;
    border-radius: 20px;
  }

  .assistant-textarea {
    min-height: 48px;
    font-size: 16px;
  }

  .composer-pill {
    height: 32px;
    padding: 0 10px;
    font-size: 12.5px;
  }

  .assistant-circle-btn {
    width: 36px;
    height: 36px;
  }
}
</style>
