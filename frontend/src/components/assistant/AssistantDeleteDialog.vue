<template>
  <Teleport to="body">
    <transition name="assistant-delete-fade">
      <div
        v-if="open"
        class="assistant-delete-overlay"
        :style="zIndex ? { zIndex } : undefined"
        @click.self="handleCancel"
      >
        <ElFocusTrap
          :trapped="open"
          loop
          :focus-trap-el="dialogRef || undefined"
          :focus-start-el="cancelButtonRef || 'container'"
          @release-requested="handleCancel"
        >
          <div
            ref="dialogRef"
            class="assistant-delete-card"
            role="alertdialog"
            aria-modal="true"
            aria-labelledby="assistant-delete-title"
            aria-describedby="assistant-delete-desc"
            tabindex="-1"
            @keydown.esc.stop.prevent="handleCancel"
          >
            <h3 id="assistant-delete-title" class="assistant-delete-card__title">{{ titleText }}</h3>
            <p id="assistant-delete-desc" class="assistant-delete-card__desc">确定继续吗？</p>
            <p v-if="error" class="assistant-delete-card__error" role="alert">{{ error }}</p>

            <div class="assistant-delete-card__actions">
              <button
                ref="cancelButtonRef"
                type="button"
                class="assistant-delete-btn assistant-delete-btn--cancel"
                :disabled="deleting"
                @click="handleCancel"
              >
                取消
              </button>
              <button
                type="button"
                class="assistant-delete-btn assistant-delete-btn--confirm"
                :disabled="deleting"
                @click="emit('confirm')"
              >
                {{ confirmLabel }}
              </button>
            </div>
          </div>
        </ElFocusTrap>
      </div>
    </transition>
  </Teleport>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import ElFocusTrap from 'element-plus/es/components/focus-trap/index.mjs'

const props = withDefaults(
  defineProps<{
    open: boolean
    count: number
    deleting?: boolean
    error?: string
    zIndex?: number
  }>(),
  {
    deleting: false,
    error: '',
    zIndex: 3200
  }
)

const emit = defineEmits<{
  (event: 'cancel'): void
  (event: 'confirm'): void
}>()

const dialogRef = ref<HTMLElement | null>(null)
const cancelButtonRef = ref<HTMLButtonElement | null>(null)

const titleText = computed(() =>
  props.count > 1 ? `删除后，这 ${props.count} 条对话将不可恢复` : '删除后，该对话将不可恢复'
)

const confirmLabel = computed(() => {
  if (props.deleting) return '正在删除…'
  return props.count > 1 ? `删除 ${props.count} 条对话` : '删除该对话'
})

const handleCancel = () => {
  if (props.deleting) return
  emit('cancel')
}
</script>

<style scoped>
.assistant-delete-overlay {
  position: fixed;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
  background: rgb(15 23 20 / 34%);
  backdrop-filter: blur(2px);
}

.assistant-delete-card {
  width: min(440px, 100%);
  padding: 24px 26px 22px;
  border-radius: 24px;
  background: var(--panel);
  color: var(--text);
  box-shadow:
    0 12px 36px rgb(15 23 20 / 18%),
    0 2px 8px rgb(15 23 20 / 8%);
  outline: none;
}

.assistant-delete-card__title {
  margin: 0;
  color: var(--text);
  font-size: 19px;
  font-weight: 650;
  line-height: 1.4;
  letter-spacing: -0.01em;
}

.assistant-delete-card__desc {
  margin: 12px 0 0;
  color: var(--text-secondary);
  font-size: 14.5px;
  line-height: 1.6;
}

.assistant-delete-card__error {
  margin: 12px 0 0;
  padding: 8px 12px;
  border-radius: 10px;
  background: var(--red-soft);
  color: var(--red);
  font-size: 12.5px;
  line-height: 1.55;
}

.assistant-delete-card__actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 26px;
}

.assistant-delete-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 82px;
  height: 40px;
  padding: 0 22px;
  border-radius: 999px;
  font: inherit;
  font-size: 14.5px;
  font-weight: 550;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease,
    opacity var(--duration-fast) ease;
}

.assistant-delete-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.assistant-delete-btn--cancel {
  border: 1px solid var(--line-strong);
  background: var(--panel);
  color: var(--text);
}

.assistant-delete-btn--cancel:hover:not(:disabled) {
  background: var(--bg-secondary);
}

.assistant-delete-btn--confirm {
  border: 1px solid #e51919;
  background: #e51919;
  color: #ffffff;
}

.assistant-delete-btn--confirm:hover:not(:disabled) {
  border-color: #cc1414;
  background: #cc1414;
}

.assistant-delete-fade-enter-active,
.assistant-delete-fade-leave-active {
  transition: opacity 0.16s ease;
}

.assistant-delete-fade-enter-from,
.assistant-delete-fade-leave-to {
  opacity: 0;
}

.assistant-delete-fade-enter-active .assistant-delete-card,
.assistant-delete-fade-leave-active .assistant-delete-card {
  transition: transform 0.18s var(--ease-out);
}

.assistant-delete-fade-enter-from .assistant-delete-card,
.assistant-delete-fade-leave-to .assistant-delete-card {
  transform: scale(0.96);
}
</style>
