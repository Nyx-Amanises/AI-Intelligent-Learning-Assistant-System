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
        class="note-workspace-layer"
        :style="{ zIndex: layerZIndex }"
      >
        <section
          class="note-editor-drawer note-desktop-workspace"
          role="region"
          aria-label="学习笔记工作台"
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

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    compact: boolean
    fullscreen?: boolean
    beforeClose: (done?: () => void) => void | Promise<void>
  }>(),
  { fullscreen: true }
)

// 层级低于左侧导航栏（45）与 AI 助教浮层/悬浮球（100+），
// 这样打开全屏笔记时既可无障碍操作左侧菜单切换页面，也能随时点开悬浮球 AI 助教。
const layerZIndex = 38
const viewportHeight = ref(window.innerHeight)
const viewportTop = ref(0)
function syncViewport() {
  const viewport = window.visualViewport
  viewportHeight.value = viewport && viewport.scale === 1 ? viewport.height : window.innerHeight
  viewportTop.value = viewport && viewport.scale === 1 ? viewport.offsetTop : 0
}
watch(
  () => [props.modelValue, props.compact],
  () => {
    syncViewport()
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
.note-workspace-layer {
  position: fixed;
  top: 0;
  right: 0;
  bottom: 0;
  left: var(--shell-sidebar-width, 82px);
  display: flex;
  flex-direction: column;
  background: var(--panel);
}
.note-desktop-workspace {
  display: flex;
  flex-direction: column;
  width: 100%;
  height: 100%;
  background: var(--panel);
  overflow: hidden;
  outline: none;
  box-sizing: border-box;
}
.note-desktop-workspace > .el-drawer__header {
  flex: 0 0 auto;
  margin-bottom: 0;
  padding: 0 20px;
  height: 54px;
  display: flex;
  align-items: center;
  border-bottom: 1px solid var(--line);
  background: var(--panel);
}
.note-desktop-workspace > .el-drawer__body {
  flex: 1;
  min-height: 0;
  padding: 0;
  overflow: hidden;
  display: flex;
  flex-direction: column;
  background: var(--panel);
}
.note-desktop-workspace > .el-drawer__footer {
  flex: 0 0 auto;
  padding: 0;
  border-top: 1px solid var(--line);
  background: var(--panel);
}
.note-modal-fade-enter-active,
.note-modal-fade-leave-active {
  transition: opacity 0.18s ease, transform 0.2s var(--ease-out);
}
.note-modal-fade-enter-from,
.note-modal-fade-leave-to {
  opacity: 0;
  transform: translate3d(0, 10px, 0);
}
</style>
