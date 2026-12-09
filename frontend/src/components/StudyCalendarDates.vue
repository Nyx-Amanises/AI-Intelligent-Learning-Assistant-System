<template>
  <div class="calendar-grid" :class="{ 'calendar-grid--compact': compact }">
    <div class="calendar-grid__weekdays" aria-hidden="true">
      <span v-for="day in weekdays" :key="day">{{ day }}</span>
    </div>
    <div class="calendar-grid__dates">
      <template v-for="(cell, index) in cells" :key="cell.date || `empty-${index}`">
        <span v-if="!cell.date" />
        <button
          v-else
          type="button"
          :class="{
            'is-today': cell.date === today,
            'is-future': cell.date > today,
            'is-selected': selectedDate === cell.date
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
  selectedDate?: string
  disabled?: boolean
}>()
defineEmits<{ select: [date: string] }>()
const weekdays = ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN']
</script>

<style scoped>
.calendar-grid__weekdays,
.calendar-grid__dates {
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
}
.calendar-grid__weekdays {
  margin-top: 20px;
  color: var(--muted);
  font-size: 10px;
  text-align: center;
}
.calendar-grid__dates {
  grid-auto-rows: 60px;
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
  background: transparent;
  color: var(--text);
  font: inherit;
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
}
.calendar-grid__dates button:disabled {
  cursor: default;
}
.calendar-grid__dates button > span {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  border: 1px solid transparent;
  border-radius: 50%;
}
.calendar-grid__dates button.is-selected:not(.is-today) > span {
  border-color: #f4b082;
  background: var(--brand-light);
}
.calendar-grid__dates button.is-today > span {
  background: #ff791f;
  color: #fff;
}
.calendar-grid__dates button.is-future {
  color: var(--line-strong);
}
.calendar-grid__dates button i {
  position: absolute;
  bottom: 6px;
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: #ff791f;
}
.calendar-grid__dates button:focus-visible {
  outline: 2px solid #df6411;
  outline-offset: -2px;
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
    grid-auto-rows: 66px;
  }
  .calendar-grid__dates button > span {
    width: 38px;
    height: 38px;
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
