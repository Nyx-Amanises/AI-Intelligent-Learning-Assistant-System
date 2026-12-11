<template>
  <div class="calendar-grid" :class="{ 'calendar-grid--compact': compact, 'calendar-grid--month': density === 'month' }">
    <div class="calendar-grid__weekdays" aria-hidden="true">
      <span v-for="day in weekdays" :key="day">{{ day }}</span>
    </div>
    <div class="calendar-grid__dates">
      <template v-for="(cell, index) in cells" :key="cell.date || `empty-${index}`">
        <span v-if="!cell.date" class="calendar-grid__blank" />
        <button
          v-else
          type="button"
          :class="{
            'is-today': cell.date === today,
            'is-future': cell.date > today,
            'is-selected': selectedDate === cell.date,
            'is-marked': cell.marked
          }"
          :aria-label="cell.label"
          :aria-current="cell.date === today ? 'date' : undefined"
          :aria-pressed="selectedDate === undefined ? undefined : cell.date === selectedDate"
          :title="cell.label"
          :disabled="cell.date > today || disabled"
          @click="$emit('select', cell.date)"
        >
          <span>{{ cell.date === today ? '今' : Number(cell.date.slice(-2)) }}</span>
          <i v-if="cell.marked" aria-hidden="true" />
        </button>
      </template>
    </div>
  </div>
</template>

<script setup lang="ts">
defineProps<{
  today: string
  cells: { date: string; label: string; marked: boolean }[]
  compact?: boolean
  density?: 'default' | 'month'
  selectedDate?: string
  disabled?: boolean
}>()
defineEmits<{ select: [date: string] }>()
const weekdays = ['一', '二', '三', '四', '五', '六', '日']
</script>

<style scoped>
.calendar-grid {
  --cal-accent: var(--calendar-accent, #ff791f);
  --cal-accent-soft: var(--calendar-accent-soft, color-mix(in srgb, var(--cal-accent) 12%, var(--panel)));
  --cal-accent-ring: var(--calendar-accent-ring, color-mix(in srgb, var(--cal-accent) 45%, var(--line)));
}
.calendar-grid__weekdays,
.calendar-grid__dates {
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
}
.calendar-grid__weekdays {
  margin-top: 16px;
  color: var(--muted);
  font-size: 11px;
  font-weight: 500;
  text-align: center;
}
.calendar-grid__dates {
  grid-auto-rows: 54px;
  margin-top: 8px;
}
.calendar-grid__dates button {
  position: relative;
  display: grid;
  place-items: center;
  width: 100%;
  height: 100%;
  padding: 0;
  border: 0;
  border-radius: 10px;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-size: 14px;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
  cursor: pointer;
  transition: background-color var(--duration-fast) ease;
}
.calendar-grid__dates button:hover:not(:disabled):not(.is-today) > span {
  background: var(--bg-secondary);
}
.calendar-grid__dates button:disabled {
  cursor: default;
}
.calendar-grid__dates button > span {
  display: grid;
  place-items: center;
  width: 32px;
  height: 32px;
  border: 1.5px solid transparent;
  border-radius: 50%;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}
.calendar-grid__dates button.is-marked:not(.is-today) > span {
  background: var(--cal-accent-soft);
  color: var(--cal-accent);
  font-weight: 600;
}
.calendar-grid__dates button.is-selected:not(.is-today) > span {
  border-color: var(--cal-accent-ring);
  background: var(--cal-accent-soft);
  color: var(--cal-accent);
}
.calendar-grid__dates button.is-today > span {
  background: var(--cal-accent);
  color: #fff;
  font-weight: 600;
}
.calendar-grid__dates button.is-future {
  color: var(--line-strong);
}
.calendar-grid__dates button i {
  position: absolute;
  bottom: 5px;
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: var(--cal-accent);
}
.calendar-grid__dates button.is-today i {
  background: var(--cal-accent);
}
.calendar-grid__dates button:focus-visible {
  outline: 2px solid var(--cal-accent);
  outline-offset: -2px;
}

.calendar-grid--month .calendar-grid__weekdays {
  margin-top: 12px;
  font-size: 12px;
}
.calendar-grid--month .calendar-grid__dates {
  grid-auto-rows: 42px;
  margin-top: 6px;
  row-gap: 2px;
}
.calendar-grid--month .calendar-grid__dates button {
  font-size: 13.5px;
}
.calendar-grid--month .calendar-grid__dates button > span {
  width: 30px;
  height: 30px;
}
.calendar-grid--month .calendar-grid__dates button i {
  bottom: 1px;
}

.calendar-grid--compact .calendar-grid__weekdays {
  margin-top: 15px;
}
.calendar-grid--compact .calendar-grid__dates {
  grid-auto-rows: 44px;
  margin-top: 4px;
}
.calendar-grid--compact .calendar-grid__dates button {
  font-size: 12px;
}
.calendar-grid--compact .calendar-grid__dates button > span {
  width: 26px;
  height: 26px;
}
.calendar-grid--compact .calendar-grid__dates button i {
  bottom: 1px;
}
@media (min-width: 761px) {
  .calendar-grid__weekdays {
    font-size: 12px;
  }
  .calendar-grid__dates {
    grid-auto-rows: 62px;
  }
  .calendar-grid__dates button > span {
    width: 36px;
    height: 36px;
  }
  .calendar-grid--month .calendar-grid__dates {
    grid-auto-rows: 42px;
  }
  .calendar-grid--month .calendar-grid__dates button {
    font-size: 13.5px;
  }
  .calendar-grid--month .calendar-grid__dates button > span {
    width: 31px;
    height: 31px;
  }
  .calendar-grid--compact .calendar-grid__dates {
    grid-auto-rows: 52px;
  }
  .calendar-grid--compact .calendar-grid__dates button {
    font-size: 14px;
  }
  .calendar-grid--compact .calendar-grid__dates button > span {
    width: 32px;
    height: 32px;
  }
}
</style>
