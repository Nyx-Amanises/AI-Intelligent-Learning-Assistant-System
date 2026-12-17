<template>
  <div ref="rootRef" class="date-range-picker">
    <button
      type="button"
      class="date-range-picker__trigger"
      :class="{ 'is-open': open }"
      :aria-expanded="open"
      aria-haspopup="dialog"
      @click="toggleOpen"
    >
      <AppIcon name="calendar" :size="16" class="date-range-picker__icon" />
      <span class="date-range-picker__summary">{{ displayLabel }}</span>
    </button>

    <Transition name="date-range-pop">
      <div
        v-if="open"
        class="date-range-picker__panel"
        :class="{ 'is-align-right': align === 'right' }"
        role="dialog"
        aria-label="选择时间范围"
      >
        <div class="date-range-picker__fields">
          <label class="date-range-picker__field">
            <span>起始时间</span>
            <input
              v-model="draftStart"
              type="date"
              min="1000-01-01"
              :max="maxDate"
              @change="activePresetKey = ''"
            />
          </label>
          <span class="date-range-picker__tilde" aria-hidden="true">~</span>
          <label class="date-range-picker__field">
            <span>结束时间</span>
            <input
              v-model="draftEnd"
              type="date"
              min="1000-01-01"
              :max="maxDate"
              @change="activePresetKey = ''"
            />
          </label>
        </div>

        <div class="date-range-picker__presets" role="group" aria-label="快捷时间范围">
          <button
            v-for="preset in presets"
            :key="preset.key"
            type="button"
            class="date-range-picker__preset"
            :class="{ 'is-active': activePresetKey === preset.key }"
            @click="applyPreset(preset)"
          >
            {{ preset.label }}
          </button>
        </div>

        <p v-if="validationError" class="date-range-picker__error" role="alert">{{ validationError }}</p>

        <div class="date-range-picker__footer">
          <button
            v-if="allowAll"
            type="button"
            class="date-range-picker__reset"
            @click="selectAll"
          >
            全部时间
          </button>
          <button
            type="button"
            class="date-range-picker__confirm"
            :disabled="Boolean(validationError)"
            @click="confirmSelection"
          >
            确认
          </button>
        </div>
      </div>
    </Transition>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import AppIcon from '@/components/AppIcon.vue'

export interface DateRangeValue {
  /** 预设天数：1=今天/24h, 7=近7天, 30=近30天, 0=全部时间或自定义 */
  days: number
  startDate: string
  endDate: string
  presetKey?: string
}

const props = withDefaults(
  defineProps<{
    modelValue: DateRangeValue
    allowAll?: boolean
    align?: 'left' | 'right'
  }>(),
  {
    allowAll: false,
    align: 'left'
  }
)

const emit = defineEmits<{
  'update:modelValue': [value: DateRangeValue]
  change: [value: DateRangeValue]
}>()

interface PresetOption {
  key: string
  label: string
  days?: number
  resolveRange: (today: Date) => { startDate: string; endDate: string }
}

const pad2 = (n: number) => String(n).padStart(2, '0')
const formatDate = (date: Date) => `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())}`
const shiftDays = (base: Date, delta: number) => {
  const next = new Date(base.getFullYear(), base.getMonth(), base.getDate())
  next.setDate(next.getDate() + delta)
  return next
}

const presets: PresetOption[] = [
  {
    key: 'today',
    label: '今天',
    days: 1,
    resolveRange: (today) => ({ startDate: formatDate(today), endDate: formatDate(today) })
  },
  {
    key: '7d',
    label: '7 天',
    days: 7,
    resolveRange: (today) => ({ startDate: formatDate(shiftDays(today, -6)), endDate: formatDate(today) })
  },
  {
    key: 'this-week',
    label: '本周',
    resolveRange: (today) => {
      const weekday = today.getDay() === 0 ? 7 : today.getDay()
      return { startDate: formatDate(shiftDays(today, -(weekday - 1))), endDate: formatDate(today) }
    }
  },
  {
    key: '30d',
    label: '30 天',
    days: 30,
    resolveRange: (today) => ({ startDate: formatDate(shiftDays(today, -29)), endDate: formatDate(today) })
  },
  {
    key: 'this-month',
    label: '本月',
    resolveRange: (today) => ({
      startDate: formatDate(new Date(today.getFullYear(), today.getMonth(), 1)),
      endDate: formatDate(today)
    })
  }
]

const rootRef = ref<HTMLElement | null>(null)
const open = ref(false)
const draftStart = ref('')
const draftEnd = ref('')
const activePresetKey = ref('')
const maxDate = computed(() => formatDate(new Date()))

const resolveDisplayBounds = (value: DateRangeValue): { start: string; end: string; isAll: boolean } => {
  const today = new Date()
  if (value.startDate && value.endDate) {
    return { start: value.startDate, end: value.endDate, isAll: false }
  }
  if (value.days && value.days > 0) {
    return {
      start: formatDate(shiftDays(today, -(value.days - 1))),
      end: formatDate(today),
      isAll: false
    }
  }
  return { start: '', end: '', isAll: true }
}

const displayLabel = computed(() => {
  const bounds = resolveDisplayBounds(props.modelValue)
  if (bounds.isAll) return '全部时间'
  const todayStr = formatDate(new Date())
  const now = new Date()
  const nowTime = `${pad2(now.getHours())}:${pad2(now.getMinutes())}:${pad2(now.getSeconds())}`
  const endTime = bounds.end === todayStr ? nowTime : '23:59:59'
  return `${bounds.start} 00:00:00 ~ ${bounds.end} ${endTime}`
})

const validationError = computed(() => {
  if (!draftStart.value && !draftEnd.value && props.allowAll) return ''
  if (!draftStart.value || !draftEnd.value) return '请选择完整的起始与结束日期'
  if (draftStart.value > draftEnd.value) return '起始日期不能晚于结束日期'
  if (draftEnd.value > maxDate.value) return '结束日期不能晚于今天'
  return ''
})

function syncDraftFromModel() {
  const bounds = resolveDisplayBounds(props.modelValue)
  if (bounds.isAll) {
    const today = new Date()
    draftStart.value = formatDate(shiftDays(today, -6))
    draftEnd.value = formatDate(today)
    activePresetKey.value = ''
    return
  }
  draftStart.value = bounds.start
  draftEnd.value = bounds.end
  if (props.modelValue.presetKey) {
    activePresetKey.value = props.modelValue.presetKey
  } else if (props.modelValue.days === 1) {
    activePresetKey.value = 'today'
  } else if (props.modelValue.days === 7) {
    activePresetKey.value = '7d'
  } else if (props.modelValue.days === 30) {
    activePresetKey.value = '30d'
  } else {
    activePresetKey.value = ''
  }
}

function toggleOpen() {
  if (!open.value) {
    syncDraftFromModel()
    open.value = true
  } else {
    open.value = false
  }
}

function applyPreset(preset: PresetOption) {
  const range = preset.resolveRange(new Date())
  draftStart.value = range.startDate
  draftEnd.value = range.endDate
  activePresetKey.value = preset.key
}

function emitValue(next: DateRangeValue) {
  emit('update:modelValue', next)
  emit('change', next)
  open.value = false
}

function confirmSelection() {
  if (validationError.value) return
  const matchedPreset = presets.find((p) => p.key === activePresetKey.value)
  if (matchedPreset?.days) {
    emitValue({
      days: matchedPreset.days,
      startDate: '',
      endDate: '',
      presetKey: matchedPreset.key
    })
    return
  }
  emitValue({
    days: 0,
    startDate: draftStart.value,
    endDate: draftEnd.value,
    presetKey: activePresetKey.value || undefined
  })
}

function selectAll() {
  emitValue({
    days: 0,
    startDate: '',
    endDate: '',
    presetKey: 'all'
  })
}

function handleDocumentPointerDown(event: MouseEvent) {
  if (!open.value) return
  const root = rootRef.value
  if (root && !root.contains(event.target as Node)) {
    open.value = false
  }
}

function handleKeydown(event: KeyboardEvent) {
  if (open.value && event.key === 'Escape') {
    open.value = false
  }
}

onMounted(() => {
  document.addEventListener('mousedown', handleDocumentPointerDown)
  window.addEventListener('keydown', handleKeydown)
})

onBeforeUnmount(() => {
  document.removeEventListener('mousedown', handleDocumentPointerDown)
  window.removeEventListener('keydown', handleKeydown)
})
</script>

<style scoped>
.date-range-picker {
  position: relative;
  display: inline-flex;
  max-width: 100%;
}

.date-range-picker__trigger {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 36px;
  max-width: 100%;
  padding: 0 14px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--text);
  font: inherit;
  font-size: 13px;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
  cursor: pointer;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease;
}

.date-range-picker__trigger:hover,
.date-range-picker__trigger.is-open {
  border-color: color-mix(in srgb, var(--nav-active, #1677ff) 55%, var(--line));
  background: var(--panel);
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--nav-active, #1677ff) 12%, transparent);
}

.date-range-picker__icon {
  color: var(--muted);
  flex-shrink: 0;
}

.date-range-picker__summary {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.date-range-picker__panel {
  position: absolute;
  top: calc(100% + 8px);
  left: 0;
  z-index: 60;
  width: min(472px, calc(100vw - 24px));
  padding: 18px 18px 16px;
  border: 1px solid var(--line);
  border-radius: 18px;
  background: var(--panel);
  box-shadow: 0 18px 44px -14px rgb(15 23 42 / 20%), 0 2px 10px rgb(15 23 42 / 6%);
}

.date-range-picker__panel.is-align-right {
  left: auto;
  right: 0;
}

.date-range-picker__fields {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto minmax(0, 1fr);
  align-items: end;
  gap: 8px;
}

.date-range-picker__field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.date-range-picker__field > span {
  color: var(--muted);
  font-size: 12.5px;
  font-weight: 500;
}

.date-range-picker__field > input {
  height: 38px;
  width: 100%;
  padding: 0 12px;
  border: 1px solid var(--line-strong);
  border-radius: 999px;
  background: var(--panel);
  color: var(--text);
  font: inherit;
  font-size: 13px;
  font-variant-numeric: tabular-nums;
  outline: none;
  transition:
    border-color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease;
}

.date-range-picker__field > input:focus {
  border-color: var(--nav-active, #1677ff);
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--nav-active, #1677ff) 16%, transparent);
}

.date-range-picker__tilde {
  padding-bottom: 8px;
  color: var(--muted);
  font-size: 14px;
}

.date-range-picker__presets {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 8px;
  margin-top: 14px;
}

.date-range-picker__preset {
  height: 34px;
  padding: 0 8px;
  border: 0;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--nav-active, #1677ff);
  font: inherit;
  font-size: 13px;
  font-weight: 500;
  white-space: nowrap;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.date-range-picker__preset:hover {
  background: var(--nav-active-soft, #eef5ff);
}

.date-range-picker__preset.is-active {
  background: var(--nav-active, #1677ff);
  color: #ffffff;
  font-weight: 600;
}

.date-range-picker__error {
  margin: 10px 0 0;
  color: var(--red);
  font-size: 12px;
}

.date-range-picker__footer {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 16px;
}

.date-range-picker__reset {
  height: 34px;
  padding: 0 12px;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--muted);
  font: inherit;
  font-size: 13px;
  cursor: pointer;
}

.date-range-picker__reset:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.date-range-picker__confirm {
  height: 34px;
  padding: 0 18px;
  border: 0;
  border-radius: 999px;
  background: var(--nav-active, #1677ff);
  color: #ffffff;
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: opacity var(--duration-fast) ease;
}

.date-range-picker__confirm:hover:not(:disabled) {
  opacity: 0.9;
}

.date-range-picker__confirm:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.date-range-pop-enter-active,
.date-range-pop-leave-active {
  transition:
    opacity 0.14s var(--ease-out),
    transform 0.16s var(--ease-out);
}

.date-range-pop-enter-from,
.date-range-pop-leave-to {
  opacity: 0;
  transform: translateY(-6px) scale(0.985);
}

@media (max-width: 520px) {
  .date-range-picker__fields {
    grid-template-columns: minmax(0, 1fr);
  }
  .date-range-picker__tilde {
    display: none;
  }
  .date-range-picker__presets {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}
</style>
