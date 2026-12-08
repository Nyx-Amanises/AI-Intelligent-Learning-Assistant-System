<template>
  <el-drawer
    v-if="compact"
    :model-value="modelValue"
    class="note-editor-drawer"
    title="学习笔记"
    size="100%"
    :style="{ top: viewportTop + 'px', height: viewportHeight + 'px' }"
    :close-on-click-modal="false"
    :show-close="false"
    append-to-body
    :before-close="beforeClose"
  >
    <template #header><slot name="header" /></template>
    <slot />
    <template #footer><slot name="footer" /></template>
  </el-drawer>
  <Teleport v-else to="body">
    <transition name="note-modal-fade">
      <div
        v-if="modelValue"
        class="note-modal-overlay"
        :class="{ 'note-modal-overlay--fullscreen': fullscreen }"
        :style="{ zIndex }"
        @click.self="beforeClose()"
      >
        <section
          class="note-editor-drawer note-desktop-modal"
          :class="{ 'note-desktop-modal--fullscreen': fullscreen }"
          role="dialog"
          aria-modal="true"
          aria-label="学习笔记"
          tabindex="-1"
          @keydown.esc.stop="beforeClose()"
        >
          <header class="el-drawer__header"><slot name="header" /></header>
          <div class="el-drawer__body"><slot /></div>
          <footer class="el-drawer__footer"><slot name="footer" /></footer>
        </section>
      </div>
    </transition>
  </Teleport>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useZIndex } from 'element-plus'

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    compact: boolean
    fullscreen?: boolean
    beforeClose: (done?: () => void) => void | Promise<void>
  }>(),
  { fullscreen: false }
)
const { nextZIndex } = useZIndex()
const zIndex = ref(nextZIndex())
const viewportHeight = ref(window.innerHeight)
const viewportTop = ref(0)
function syncViewport() {
  const viewport = window.visualViewport
  // Keep the mobile formatting bar above the on-screen keyboard; leave pinch zoom to the browser.
  viewportHeight.value = viewport && viewport.scale === 1 ? viewport.height : window.innerHeight
  viewportTop.value = viewport && viewport.scale === 1 ? viewport.offsetTop : 0
}
watch(
  () => [props.modelValue, props.compact],
  () => {
    syncViewport()
    if (props.modelValue && !props.compact) zIndex.value = nextZIndex()
  },
  { immediate: true }
)
onMounted(() => {
  syncViewport()
  window.addEventListener('resize', syncViewport)
  window.visualViewport?.addEventListener('resize', syncViewport)
  window.visualViewport?.addEventListener('scroll', syncViewport)
})
onBeforeUnmount(() => {
  window.removeEventListener('resize', syncViewport)
  window.visualViewport?.removeEventListener('resize', syncViewport)
  window.visualViewport?.removeEventListener('scroll', syncViewport)
})
</script>

<style>
.note-modal-overlay {
  position: fixed;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background: rgb(15 23 20 / 32%);
  backdrop-filter: blur(2px);
}
.note-modal-overlay--fullscreen {
  padding: 0;
}
.note-desktop-modal {
  display: flex;
  flex-direction: column;
  width: min(940px, calc(100vw - 48px));
  height: min(88dvh, 860px);
  max-width: 100%;
  max-height: 100%;
  border: 1px solid var(--line);
  border-radius: 18px;
  background: var(--panel);
  box-shadow: var(--shadow-xl);
  overflow: hidden;
  outline: none;
  box-sizing: border-box;
  transition:
    width 0.18s var(--ease-out),
    height 0.18s var(--ease-out),
    border-radius 0.18s var(--ease-out);
}
.note-desktop-modal--fullscreen {
  width: 100vw;
  height: 100dvh;
  border: 0;
  border-radius: 0;
}
.note-desktop-modal > .el-drawer__header {
  flex: 0 0 auto;
  margin-bottom: 0;
  padding: 12px 22px;
  border-bottom: 1px solid var(--line);
  background: var(--panel);
}
.note-desktop-modal > .el-drawer__body {
  flex: 1;
  min-height: 0;
  padding: 24px 32px 40px;
  overflow: auto;
  background: var(--panel);
}
.note-desktop-modal > .el-drawer__footer {
  flex: 0 0 auto;
  padding: 10px 22px;
  border-top: 1px solid var(--line);
  background: var(--panel);
}
.note-desktop-modal .note-editor-document {
  max-width: 760px;
  margin-inline: auto;
}
.note-modal-fade-enter-active,
.note-modal-fade-leave-active {
  transition: opacity 0.16s ease;
}
.note-modal-fade-enter-from,
.note-modal-fade-leave-to {
  opacity: 0;
}
.note-modal-fade-enter-active .note-desktop-modal,
.note-modal-fade-leave-active .note-desktop-modal {
  transition: transform 0.18s var(--ease-out);
}
.note-modal-fade-enter-from .note-desktop-modal,
.note-modal-fade-leave-to .note-desktop-modal {
  transform: translateY(8px) scale(0.985);
}
</style>
