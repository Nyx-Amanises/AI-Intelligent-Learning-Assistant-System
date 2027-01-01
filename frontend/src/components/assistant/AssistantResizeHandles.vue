<template>
  <div
    v-for="direction in directions"
    :key="direction"
    class="assistant-resize-handle"
    :class="`assistant-resize-handle--${direction}`"
    :title="direction === 'se' ? '拖动调整窗口大小' : undefined"
    aria-hidden="true"
    @pointerdown="emit('resize', direction, $event)"
  />
</template>

<script setup lang="ts">
import type { ResizeDirection } from '@/composables/useAssistantPanel'

const directions: ResizeDirection[] = ['e', 'w', 's', 'n', 'se', 'sw', 'ne', 'nw']
const emit = defineEmits<{ resize: [direction: ResizeDirection, event: PointerEvent] }>()
</script>

<style scoped>
.assistant-resize-handle {
  position: absolute;
  z-index: 6;
  touch-action: none;
}
.assistant-resize-handle--n {
  top: 0;
  right: 12px;
  left: 12px;
  height: 6px;
  cursor: ns-resize;
}
.assistant-resize-handle--s {
  right: 12px;
  bottom: 0;
  left: 12px;
  height: 6px;
  cursor: ns-resize;
}
.assistant-resize-handle--e {
  top: 12px;
  right: 0;
  bottom: 12px;
  width: 6px;
  cursor: ew-resize;
}
.assistant-resize-handle--w {
  top: 12px;
  bottom: 12px;
  left: 0;
  width: 6px;
  cursor: ew-resize;
}
.assistant-resize-handle--nw {
  top: 0;
  left: 0;
  width: 14px;
  height: 14px;
  cursor: nwse-resize;
}
.assistant-resize-handle--ne {
  top: 0;
  right: 0;
  width: 14px;
  height: 14px;
  cursor: nesw-resize;
}
.assistant-resize-handle--sw {
  bottom: 0;
  left: 0;
  width: 14px;
  height: 14px;
  cursor: nesw-resize;
}
.assistant-resize-handle--se {
  right: 0;
  bottom: 0;
  width: 16px;
  height: 16px;
  cursor: nwse-resize;
}
.assistant-resize-handle--se::after {
  content: '';
  position: absolute;
  right: 5px;
  bottom: 5px;
  width: 7px;
  height: 7px;
  border-right: 2px solid color-mix(in srgb, var(--muted) 55%, transparent);
  border-bottom: 2px solid color-mix(in srgb, var(--muted) 55%, transparent);
  border-bottom-right-radius: 2px;
  pointer-events: none;
}
</style>
