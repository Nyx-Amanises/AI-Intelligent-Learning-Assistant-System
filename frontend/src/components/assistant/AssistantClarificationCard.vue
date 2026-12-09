<template>
  <section class="clarify-card" :class="{ 'is-locked': locked }" aria-label="AI 助教求证选项">
    <header class="clarify-card__head">
      <div class="clarify-card__title-row">
        <span class="clarify-card__badge">
          {{ isMultiple ? '多选求证' : '单选求证' }}
        </span>
        <h4>{{ spec.question }}</h4>
      </div>
      <p v-if="spec.description" class="clarify-card__desc">{{ spec.description }}</p>
    </header>

    <div
      class="clarify-card__options"
      :role="isMultiple ? 'group' : 'radiogroup'"
      :aria-label="spec.question"
    >
      <button
        v-for="opt in spec.options"
        :key="opt.id"
        type="button"
        class="clarify-option"
        :class="{ 'is-selected': selectedIds.includes(opt.id) }"
        :disabled="locked"
        :aria-pressed="isMultiple ? selectedIds.includes(opt.id) : undefined"
        :aria-checked="!isMultiple ? selectedIds.includes(opt.id) : undefined"
        :role="isMultiple ? 'checkbox' : 'radio'"
        @click="toggleOption(opt.id)"
      >
        <span class="clarify-option__check" :class="{ 'is-radio': !isMultiple }" aria-hidden="true">
          <AppIcon v-if="selectedIds.includes(opt.id)" name="check" :size="12" />
        </span>
        <span class="clarify-option__body">
          <span class="clarify-option__label-row">
            <strong>{{ opt.label }}</strong>
            <span v-if="opt.badge" class="clarify-option__badge">{{ opt.badge }}</span>
          </span>
          <small v-if="opt.description">{{ opt.description }}</small>
        </span>
      </button>
    </div>

    <div v-if="spec.allowCustomInput !== false && !locked" class="clarify-card__custom">
      <input
        v-model="customText"
        type="text"
        maxlength="200"
        placeholder="或输入你的补充要求（选填）…"
        aria-label="自定义补充要求"
        @keydown.enter.prevent="submit"
      />
    </div>

    <footer class="clarify-card__footer">
      <span v-if="locked" class="clarify-card__status">
        <AppIcon name="check" :size="13" />
        {{ submittedSummary || '已回复此求证' }}
      </span>
      <template v-else>
        <span class="clarify-card__hint">
          {{ selectedIds.length ? `已选 ${selectedIds.length} 项` : isMultiple ? '可勾选一项或多项' : '请选择一项' }}
        </span>
        <button type="button" class="clarify-card__submit" :disabled="!canSubmit" @click="submit">
          <span>{{ spec.confirmLabel || '确认并继续' }}</span>
          <AppIcon name="arrow-right" :size="14" />
        </button>
      </template>
    </footer>
  </section>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import AppIcon from '@/components/AppIcon.vue'

export interface ClarificationOption {
  id: string
  label: string
  description?: string | null
  badge?: string | null
}

export interface ClarificationSpec {
  question: string
  description?: string | null
  selectionMode?: 'single' | 'multiple' | string
  allowCustomInput?: boolean
  confirmLabel?: string | null
  options: ClarificationOption[]
}

const props = defineProps<{
  spec: ClarificationSpec
  answered?: boolean
  busy?: boolean
}>()

const emit = defineEmits<{
  submit: [answerText: string]
}>()

const selectedIds = ref<string[]>([])
const customText = ref('')
const localSubmitted = ref(false)
const submittedSummary = ref('')

const isMultiple = computed(() => String(props.spec.selectionMode || '').toLowerCase() === 'multiple')
const locked = computed(() => Boolean(props.answered || localSubmitted.value || props.busy))
const canSubmit = computed(() => !locked.value && (selectedIds.value.length > 0 || Boolean(customText.value.trim())))

const toggleOption = (id: string) => {
  if (locked.value) return
  if (isMultiple.value) {
    if (selectedIds.value.includes(id)) {
      selectedIds.value = selectedIds.value.filter((item) => item !== id)
    } else {
      selectedIds.value = [...selectedIds.value, id]
    }
  } else {
    selectedIds.value = [id]
  }
}

const submit = () => {
  if (!canSubmit.value) return
  const chosenLabels = props.spec.options
    .filter((opt) => selectedIds.value.includes(opt.id))
    .map((opt) => opt.label)
  const extra = customText.value.trim()
  const parts: string[] = []
  if (chosenLabels.length) {
    parts.push(`我选择：${chosenLabels.join('、')}`)
  }
  if (extra) {
    parts.push(chosenLabels.length ? `补充说明：${extra}` : extra)
  }
  const reply = parts.join('；')
  if (!reply) return
  localSubmitted.value = true
  submittedSummary.value = chosenLabels.length ? `已选：${chosenLabels.join('、')}` : '已提交补充说明'
  emit('submit', reply)
}
</script>

<style scoped>
.clarify-card {
  width: 100%;
  margin-top: 12px;
  padding: 16px 18px;
  border: 1px solid color-mix(in srgb, #4d6bfe 28%, var(--line));
  border-radius: 14px;
  background: var(--panel);
  box-shadow: var(--shadow-sm);
}

.clarify-card.is-locked {
  border-color: var(--line);
  opacity: 0.85;
}

.clarify-card__head {
  margin-bottom: 12px;
}

.clarify-card__title-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.clarify-card__badge {
  display: inline-flex;
  align-items: center;
  padding: 2px 8px;
  border-radius: 999px;
  background: color-mix(in srgb, #4d6bfe 12%, var(--panel));
  color: #365be0;
  font-size: 11.5px;
  font-weight: 600;
}

.clarify-card__head h4 {
  margin: 0;
  color: var(--text);
  font-size: 14.5px;
  font-weight: 600;
  line-height: 1.45;
}

.clarify-card__desc {
  margin: 5px 0 0;
  color: var(--muted);
  font-size: 12.5px;
  line-height: 1.5;
}

.clarify-card__options {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(210px, 1fr));
  gap: 8px;
}

.clarify-option {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: 11px;
  background: var(--bg);
  color: var(--text);
  font: inherit;
  text-align: left;
  cursor: pointer;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease;
}

.clarify-option:hover:not(:disabled) {
  border-color: color-mix(in srgb, #4d6bfe 46%, var(--line));
  background: var(--panel);
}

.clarify-option.is-selected {
  border-color: #4d6bfe;
  background: color-mix(in srgb, #4d6bfe 8%, var(--panel));
  box-shadow: 0 0 0 1px color-mix(in srgb, #4d6bfe 26%, transparent);
}

.clarify-option:disabled {
  cursor: default;
}

.clarify-option__check {
  display: grid;
  flex: none;
  place-items: center;
  width: 18px;
  height: 18px;
  margin-top: 2px;
  border: 1.5px solid var(--line-strong);
  border-radius: 5px;
  background: var(--panel);
  color: #fff;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease;
}

.clarify-option__check.is-radio {
  border-radius: 50%;
}

.clarify-option.is-selected .clarify-option__check {
  border-color: #4d6bfe;
  background: #4d6bfe;
}

.clarify-option__body {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.clarify-option__label-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.clarify-option__body strong {
  color: var(--text);
  font-size: 13.5px;
  font-weight: 600;
  line-height: 1.4;
}

.clarify-option__badge {
  padding: 1px 6px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 10.5px;
  font-weight: 500;
}

.clarify-option__body small {
  color: var(--muted);
  font-size: 12px;
  line-height: 1.45;
}

.clarify-card__custom {
  margin-top: 10px;
}

.clarify-card__custom input {
  width: 100%;
  height: 36px;
  padding: 0 12px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--bg);
  color: var(--text);
  font: inherit;
  font-size: 13px;
  outline: none;
}

.clarify-card__custom input:focus {
  border-color: #4d6bfe;
  background: var(--panel);
}

.clarify-card__footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 12px;
}

.clarify-card__hint {
  color: var(--muted);
  font-size: 12px;
}

.clarify-card__status {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: var(--brand);
  font-size: 12.5px;
  font-weight: 500;
}

.clarify-card__submit {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 34px;
  padding: 0 14px;
  border: 1px solid #4d6bfe;
  border-radius: 9px;
  background: #4d6bfe;
  color: #fff;
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: opacity var(--duration-fast) ease, background-color var(--duration-fast) ease;
}

.clarify-card__submit:hover:not(:disabled) {
  background: #3b58e8;
}

.clarify-card__submit:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}
</style>
