<template>
  <div
    class="assistant-composer"
    :class="[
      `assistant-composer--${variant}`,
      {
        'assistant-composer--expanded': isExpanded,
        'assistant-composer--dragging': localDragging
      }
    ]"
    @dragenter.prevent="handleLocalDragEnter"
    @dragover.prevent
    @dragleave.prevent="handleLocalDragLeave"
    @drop.prevent="handleLocalDrop"
  >
    <!-- 已添加的文件 / 图片附件预览条 -->
    <div v-if="attachments.length" class="composer-attachments" aria-label="已添加附件">
      <div v-for="item in attachments" :key="item.id" class="composer-attachment" :class="`is-${item.status}`">
        <img
          v-if="item.isImage && item.previewUrl"
          :src="item.previewUrl"
          :alt="item.name"
          class="composer-attachment__thumb"
        />
        <span v-else class="composer-attachment__file-icon" aria-hidden="true">
          <AppIcon name="summary" :size="15" />
        </span>
        <span class="composer-attachment__meta">
          <strong :title="item.name">{{ item.name }}</strong>
          <small v-if="item.status === 'uploading'">上传中…</small>
          <small v-else-if="item.status === 'parsing'" :title="item.progress" role="status">
            {{ item.progress || '解析中…' }}
          </small>
          <small v-else-if="item.status === 'error'" :title="item.error" role="alert">
            {{ item.error || '附件处理失败' }}
          </small>
          <small v-else>已就绪</small>
        </span>
        <button
          v-if="item.status === 'error' && item.materialId"
          type="button"
          class="composer-attachment__retry"
          :disabled="disabled"
          :aria-label="`${item.parseFailed ? '重试解析' : '重新查询解析状态'} ${item.name}`"
          @click="emit('retry-attachment', item.id)"
        >
          {{ item.parseFailed ? '重试解析' : '重新查询' }}
        </button>
        <button
          type="button"
          class="composer-attachment__remove"
          :disabled="disabled"
          :aria-label="`移除 ${item.name}`"
          @click="emit('remove-attachment', item.id)"
        >
          <AppIcon name="close" :size="13" />
        </button>
      </div>
    </div>

    <!-- 单行悬浮大胶囊主行：[ + ]  问问 星阅 AI  [ 高 ▾ ]  [ ↑ ] -->
    <div class="assistant-composer__row">
      <button
        type="button"
        class="composer-plus-btn"
        aria-label="上传文件或图片"
        title="上传文件或图片（支持 PDF、Word、PPT、TXT、图片，可直接拖拽或粘贴）"
        :disabled="disabled"
        @click="triggerFilePicker"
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
          <path d="M12 5v14M5 12h14" />
        </svg>
      </button>

      <input
        ref="fileInputRef"
        :disabled="disabled"
        type="file"
        multiple
        :accept="ASSISTANT_ATTACHMENT_ACCEPT"
        class="visually-hidden"
        tabindex="-1"
        aria-hidden="true"
        @change="handleFileChange"
      />

      <textarea
        ref="textareaRef"
        v-model="text"
        :disabled="disabled"
        class="assistant-textarea"
        :class="{ 'assistant-textarea--compact': variant === 'dock' }"
        maxlength="4000"
        rows="1"
        :aria-label="variant === 'hero' ? `向${ASSISTANT_NAME}提问` : `继续向${ASSISTANT_NAME}提问`"
        :placeholder="placeholderText"
        @input="autoResize"
        @keydown="handleKeydown"
        @paste="handlePaste"
      />

      <div class="assistant-composer__actions">
        <span v-if="modelValue.length > 3200" class="assistant-composer__count">{{ modelValue.length }}/4000</span>

        <!-- 桌面端在输入框放简洁向下箭头思考强度选择器（仅显示 低 / 中 / 高） -->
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
            <div
              v-if="effortMenuOpen && deepThinking"
              class="composer-effort__menu"
              role="menu"
              aria-label="选择思考强度"
            >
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
          v-if="speechSupported"
          type="button"
          class="composer-mic-btn"
          :class="{ 'is-listening': isListening }"
          :disabled="disabled"
          :aria-label="isListening ? '停止语音输入' : '语音输入'"
          :aria-pressed="isListening"
          :title="isListening ? '正在聆听，点击结束' : '语音输入'"
          @click="toggleVoiceInput"
        >
          <svg
            width="18"
            height="18"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="2"
            stroke-linecap="round"
            stroke-linejoin="round"
            aria-hidden="true"
          >
            <path d="M12 2a3 3 0 0 0-3 3v7a3 3 0 0 0 6 0V5a3 3 0 0 0-3-3Z" />
            <path d="M19 10v2a7 7 0 0 1-14 0v-2" />
            <line x1="12" x2="12" y1="19" y2="22" />
          </svg>
        </button>

        <template v-if="sending">
          <button
            v-if="canSend"
            type="button"
            class="assistant-circle-btn assistant-circle-btn--steer"
            aria-label="发送新引导"
            title="立即切换并发送新引导（Enter）"
            @click="triggerSteer"
          >
            <svg
              width="17"
              height="17"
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
          <button
            type="button"
            class="assistant-circle-btn assistant-circle-btn--stop"
            aria-label="停止生成"
            title="停止生成"
            @click="emit('stop')"
          >
            <span class="assistant-circle-btn__stop-sq" aria-hidden="true" />
          </button>
        </template>
        <button
          v-else
          type="button"
          class="assistant-circle-btn assistant-circle-btn--send"
          :disabled="!canSend"
          aria-label="发送消息"
          :title="sendHint"
          @click="triggerSend"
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
import { ElMessage } from 'element-plus'
import AppIcon from '@/components/AppIcon.vue'
import { APP_NAME, ASSISTANT_NAME } from '@/config/brand'
import { ASSISTANT_ATTACHMENT_ACCEPT, type AssistantAttachment } from '@/composables/useAssistantAttachments'
import { THINKING_EFFORT_OPTIONS, type ThinkingEffort } from '@/composables/useAssistantLauncherPrefs'

interface SpeechRecognitionResultLike {
  readonly length: number
  readonly [index: number]: { readonly transcript: string } | undefined
}

interface SpeechRecognitionEventLike {
  readonly results: {
    readonly length: number
    readonly [index: number]: SpeechRecognitionResultLike | undefined
  }
}

interface SpeechRecognitionErrorEventLike {
  readonly error?: string
}

interface SpeechRecognitionInstance {
  lang: string
  interimResults: boolean
  continuous: boolean
  onresult: ((event: SpeechRecognitionEventLike) => void) | null
  onerror: ((event: SpeechRecognitionErrorEventLike) => void) | null
  onend: (() => void) | null
  start: () => void
  stop: () => void
}

type SpeechRecognitionCtor = new () => SpeechRecognitionInstance

const resolveSpeechRecognitionCtor = (): SpeechRecognitionCtor | null => {
  if (typeof window === 'undefined') return null
  const host = window as Window & {
    SpeechRecognition?: SpeechRecognitionCtor
    webkitSpeechRecognition?: SpeechRecognitionCtor
  }
  return host.SpeechRecognition || host.webkitSpeechRecognition || null
}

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
    attachments?: AssistantAttachment[]
    hasPendingAttachments?: boolean
  }>(),
  {
    variant: 'dock',
    sending: false,
    disabled: false,
    deepThinking: true,
    thinkingEffort: 'high',
    webSearch: true,
    attachments: () => [],
    hasPendingAttachments: false
  }
)

const emit = defineEmits<{
  (event: 'update:modelValue', value: string): void
  (event: 'update:deepThinking', value: boolean): void
  (event: 'update:thinkingEffort', value: ThinkingEffort): void
  (event: 'update:webSearch', value: boolean): void
  (event: 'add-files', files: FileList | File[]): void
  (event: 'remove-attachment', id: string): void
  (event: 'retry-attachment', id: string): void
  (event: 'send'): void
  (event: 'steer'): void
  (event: 'stop'): void
}>()

const textareaRef = ref<HTMLTextAreaElement | null>(null)
const fileInputRef = ref<HTMLInputElement | null>(null)
const effortMenuRef = ref<HTMLElement | null>(null)
const effortMenuOpen = ref(false)
const isMultiline = ref(false)
const localDragging = ref(false)
const speechSupported = ref(false)
const isListening = ref(false)
let localDragDepth = 0
let recognition: SpeechRecognitionInstance | null = null
let voiceBaseText = ''

const text = computed({
  get: () => props.modelValue,
  set: (value: string) => emit('update:modelValue', value)
})

const placeholderText = computed(() => {
  if (props.sending && props.variant === 'dock') return '输入新要求以立即切换引导…'
  return props.variant === 'hero' ? `问问 ${APP_NAME} AI` : `继续追问 ${APP_NAME} AI…`
})

const effortTriggerLabel = computed(() => {
  if (!props.deepThinking) return '快速'
  return THINKING_EFFORT_OPTIONS.find((item) => item.value === props.thinkingEffort)?.shortLabel || '高'
})

const attachmentBlockReason = computed(() => {
  if (props.attachments.some((item) => item.status === 'error')) return '请先重试或移除失败的附件'
  if (props.hasPendingAttachments || props.attachments.some((item) => item.status !== 'ready')) {
    return '请等待附件解析完成'
  }
  return ''
})
const sendHint = computed(() => attachmentBlockReason.value || '发送（Enter）')
const canSend = computed(
  () =>
    !props.disabled && !attachmentBlockReason.value && (Boolean(props.modelValue.trim()) || props.attachments.length > 0)
)
const isExpanded = computed(() => isMultiline.value || props.attachments.length > 0)

const stopVoiceInput = () => {
  if (!recognition) {
    isListening.value = false
    return
  }
  const active = recognition
  recognition = null
  isListening.value = false
  try {
    active.stop()
  } catch {
    // 部分浏览器在已停止状态再次 stop 会抛出异常，忽略即可。
  }
}

const toggleVoiceInput = () => {
  if (props.disabled) return
  if (isListening.value) {
    stopVoiceInput()
    return
  }
  const SpeechCtor = resolveSpeechRecognitionCtor()
  if (!SpeechCtor) {
    ElMessage.warning('当前浏览器暂不支持语音输入，请改用文字输入')
    return
  }
  const current = props.modelValue
  voiceBaseText = current && !/[\s，。！？、,.!?]$/.test(current) ? `${current} ` : current
  try {
    const instance = new SpeechCtor()
    instance.lang = 'zh-CN'
    instance.interimResults = true
    instance.continuous = false
    instance.onresult = (event) => {
      let transcript = ''
      for (let i = 0; i < event.results.length; i++) {
        transcript += event.results[i]?.[0]?.transcript || ''
      }
      const combined = `${voiceBaseText}${transcript}`.slice(0, 4000)
      emit('update:modelValue', combined)
    }
    instance.onerror = (event) => {
      const code = event?.error || ''
      if (code === 'not-allowed' || code === 'service-not-allowed') {
        ElMessage.warning('未授予麦克风权限，请在浏览器设置中允许语音输入')
      } else if (code !== 'no-speech' && code !== 'aborted') {
        ElMessage.warning('语音识别暂时不可用，请改用文字输入')
      }
      recognition = null
      isListening.value = false
    }
    instance.onend = () => {
      recognition = null
      isListening.value = false
    }
    recognition = instance
    isListening.value = true
    instance.start()
  } catch {
    recognition = null
    isListening.value = false
    ElMessage.warning('语音输入启动失败，请改用文字输入')
  }
}

const triggerSend = () => {
  if (!canSend.value || props.sending) return
  stopVoiceInput()
  emit('send')
}

const triggerSteer = () => {
  if (!canSend.value || !props.sending) return
  stopVoiceInput()
  emit('steer')
}

watch(
  () => props.disabled,
  (disabled) => {
    if (disabled) stopVoiceInput()
  }
)

const triggerFilePicker = () => {
  if (props.disabled) return
  fileInputRef.value?.click()
}

const handleFileChange = (event: Event) => {
  const input = event.target as HTMLInputElement
  if (input.files?.length) {
    emit('add-files', input.files)
  }
  input.value = ''
}

const handlePaste = (event: ClipboardEvent) => {
  const files = event.clipboardData?.files
  if (files && files.length > 0) {
    event.preventDefault()
    emit('add-files', files)
  }
}

const handleLocalDragEnter = (event: DragEvent) => {
  if (!event.dataTransfer?.types?.includes('Files')) return
  localDragDepth++
  localDragging.value = true
}

const handleLocalDragLeave = () => {
  localDragDepth = Math.max(0, localDragDepth - 1)
  if (localDragDepth === 0) localDragging.value = false
}

const handleLocalDrop = (event: DragEvent) => {
  localDragDepth = 0
  localDragging.value = false
  const files = event.dataTransfer?.files
  if (files && files.length > 0) {
    event.stopPropagation()
    emit('add-files', files)
  }
}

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
  const maxHeight = props.variant === 'hero' ? 168 : 140
  const nextHeight = Math.min(el.scrollHeight, maxHeight)
  el.style.height = `${nextHeight}px`
  isMultiline.value = nextHeight > 40 || props.modelValue.includes('\n')
}

watch(
  () => props.modelValue,
  () => {
    void nextTick(autoResize)
  }
)

/** 回车发送/流式插话引导、Shift + 回车换行；输入法组合输入期间的回车不触发发送。 */
const handleKeydown = (event: KeyboardEvent) => {
  if (event.isComposing || event.keyCode === 229) return
  if (event.key === 'Enter' && !event.shiftKey) {
    event.preventDefault()
    if (!canSend.value) return
    if (props.sending) {
      triggerSteer()
    } else {
      triggerSend()
    }
  }
}

onMounted(() => {
  speechSupported.value = Boolean(resolveSpeechRecognitionCtor())
  document.addEventListener('pointerdown', handleDocumentPointerDown)
  document.addEventListener('keydown', handleDocumentKeydown)
})

onBeforeUnmount(() => {
  stopVoiceInput()
  document.removeEventListener('pointerdown', handleDocumentPointerDown)
  document.removeEventListener('keydown', handleDocumentKeydown)
})

defineExpose({
  focus: () => textareaRef.value?.focus()
})
</script>

<style scoped>
/* 桌面端 & 移动端统一单行悬浮纯白全圆角胶囊（多行或有附件时平滑展开） */
.assistant-composer {
  display: flex;
  flex-direction: column;
  width: min(720px, 100%);
  padding: 8px 10px 8px 10px;
  border: 0;
  border-radius: 999px;
  background: #ffffff;
  box-shadow:
    0 6px 28px -8px rgb(37 99 235 / 16%),
    0 2px 8px -2px rgb(15 23 42 / 6%),
    0 0 0 1px rgb(15 23 42 / 5%);
  transition:
    box-shadow var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    border-radius 0.16s ease;
}

.assistant-composer--expanded {
  border-radius: 26px;
  padding: 10px 12px 10px 12px;
}

.assistant-composer--dragging {
  box-shadow:
    0 8px 32px -6px rgb(26 115 232 / 26%),
    0 0 0 2px #1a73e8;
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
  margin: 0 auto;
}

/* 附件预览胶囊条 */
.composer-attachments {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  padding: 2px 4px 10px;
}

.composer-attachment {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  max-width: 220px;
  padding: 5px 8px 5px 6px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--bg-secondary);
}

.composer-attachment.is-error {
  max-width: min(310px, 100%);
  border-color: color-mix(in srgb, var(--red, #ef4444) 45%, var(--line));
}

.composer-attachment__thumb {
  width: 30px;
  height: 30px;
  border-radius: 7px;
  object-fit: cover;
  flex-shrink: 0;
}

.composer-attachment__file-icon {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  border-radius: 7px;
  background: color-mix(in srgb, #1a73e8 12%, var(--panel));
  color: #1a73e8;
  flex-shrink: 0;
}

.composer-attachment__meta {
  display: flex;
  flex-direction: column;
  min-width: 0;
  flex: 1;
}

.composer-attachment__meta strong {
  overflow: hidden;
  color: var(--text);
  font-size: 12px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.composer-attachment__meta small {
  overflow-wrap: anywhere;
  max-height: 4.5em;
  overflow-y: auto;
  color: var(--muted);
  font-size: 11px;
}

.composer-attachment.is-error .composer-attachment__meta small {
  color: var(--red, #ef4444);
}

.composer-attachment__retry {
  flex-shrink: 0;
  min-height: 28px;
  padding: 0 4px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--brand);
  font-size: 12px;
  cursor: pointer;
}

.composer-attachment__retry:hover {
  background: var(--panel);
}

.composer-attachment__remove {
  display: grid;
  place-items: center;
  width: 22px;
  height: 22px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
  flex-shrink: 0;
}

.composer-attachment__remove:hover {
  background: var(--panel);
  color: var(--text);
}

/* 单行主输入条 */
.assistant-composer__row {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 40px;
}

.assistant-composer--expanded .assistant-composer__row {
  align-items: flex-end;
}

.composer-plus-btn {
  display: inline-grid;
  place-items: center;
  width: 38px;
  height: 38px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--text-secondary);
  flex-shrink: 0;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.composer-plus-btn:hover:not(:disabled) {
  background: var(--bg-secondary);
  color: var(--text);
}

.composer-plus-btn:disabled {
  opacity: 0.45;
  cursor: default;
}

.assistant-textarea {
  display: block;
  flex: 1 1 auto;
  min-width: 0;
  min-height: 26px;
  max-height: 168px;
  padding: 5px 2px;
  border: 0;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-size: 15.5px;
  line-height: 1.5;
  outline: none;
  resize: none;
}

.assistant-textarea--compact {
  max-height: 140px;
}

.assistant-textarea::placeholder {
  color: var(--muted);
}

.assistant-composer__actions {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  gap: 6px;
}

.assistant-composer__count {
  color: var(--muted);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

/* 桌面端输入框内向下箭头思考强度选择器（仅显示 低 / 中 / 高） */
.composer-effort {
  position: relative;
}

.composer-effort__trigger {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  height: 34px;
  padding: 0 10px;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 13.5px;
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
  bottom: calc(100% + 12px);
  z-index: 30;
  width: 212px;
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
  font-size: 14px;
  font-weight: 600;
}

.composer-effort__option-main small {
  color: var(--muted);
  font-size: 12px;
  line-height: 1.35;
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

.composer-mic-btn {
  display: inline-grid;
  place-items: center;
  width: 36px;
  height: 36px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
  flex-shrink: 0;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease;
}

.composer-mic-btn:hover:not(:disabled) {
  background: var(--bg-secondary);
  color: var(--text);
}

.composer-mic-btn.is-listening {
  background: color-mix(in srgb, #ef4444 12%, var(--panel));
  color: #dc2626;
  animation: composer-mic-pulse 1.2s ease-in-out infinite;
}

.composer-mic-btn:disabled {
  opacity: 0.45;
  cursor: default;
}

@keyframes composer-mic-pulse {
  0%,
  100% {
    box-shadow: 0 0 0 0 rgb(239 68 68 / 28%);
  }
  50% {
    box-shadow: 0 0 0 6px rgb(239 68 68 / 0%);
  }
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

.assistant-circle-btn--send,
.assistant-circle-btn--steer {
  background: #1a73e8;
  color: #ffffff;
}

.assistant-circle-btn--send:hover:not(:disabled),
.assistant-circle-btn--steer:hover:not(:disabled) {
  background: #1557b0;
}

.assistant-circle-btn--send:active:not(:disabled),
.assistant-circle-btn--steer:active:not(:disabled) {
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

:global(html[data-theme='dark'] .assistant-circle-btn--send:not(:disabled)),
:global(html[data-theme='dark'] .assistant-circle-btn--steer) {
  background: #8ab4f8;
  color: #0b1220;
}

:global(html[data-theme='dark'] .assistant-circle-btn--send:disabled) {
  background: rgb(138 180 248 / 16%);
  color: #8ab4f8;
}

:global(html[data-theme='dark'] .composer-mic-btn.is-listening) {
  background: rgb(239 68 68 / 20%);
  color: #f87171;
}

@media (prefers-reduced-motion: reduce) {
  .composer-mic-btn.is-listening {
    animation: none;
  }
}

@media (max-width: 900px) {
  .composer-effort {
    display: none;
  }
}

@media (max-width: 760px) {
  .assistant-composer {
    min-height: 56px;
    padding: 8px 10px;
    box-shadow:
      0 8px 28px -6px rgb(37 99 235 / 18%),
      0 2px 8px -2px rgb(15 23 42 / 7%);
  }

  .assistant-composer__actions {
    gap: 4px;
  }

  .composer-mic-btn,
  .assistant-circle-btn {
    width: 36px;
    height: 36px;
  }

  .assistant-textarea {
    font-size: 16px;
    line-height: 1.45;
  }
}
</style>
