<template>
  <figure class="mermaid-card" aria-label="Mermaid 流程图">
    <div class="mermaid-card__bar">
      <span class="mermaid-card__label">流程图</span>
      <div class="mermaid-card__actions">
        <button
          v-if="svg && !errorMessage"
          type="button"
          class="mermaid-card__btn"
          :aria-pressed="showSource"
          @click="showSource = !showSource"
        >
          {{ showSource ? '查看图表' : '查看源码' }}
        </button>
        <button type="button" class="mermaid-card__btn" @click="copyCode">
          {{ copied ? '已复制' : '复制' }}
        </button>
      </div>
    </div>

    <div v-if="rendering && !svg && !errorMessage" class="mermaid-card__loading" role="status">正在绘制流程图…</div>
    <!-- eslint-disable vue/no-v-html -->
    <div v-else-if="svg && !showSource && !errorMessage" class="mermaid-card__canvas" v-html="svg" />
    <!-- eslint-enable vue/no-v-html -->
    <template v-else>
      <p v-if="errorMessage" class="mermaid-card__error" role="status">图表语法暂无法渲染，已展示源码</p>
      <pre class="mermaid-card__code"><code>{{ code }}</code></pre>
    </template>
  </figure>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'

const props = defineProps<{
  code: string
}>()

const svg = ref('')
const errorMessage = ref('')
const rendering = ref(false)
const showSource = ref(false)
const copied = ref(false)
const isDark = ref(false)
let copiedTimer: number | undefined
let renderSeq = 0
let themeObserver: MutationObserver | undefined

const syncTheme = () => {
  if (typeof document === 'undefined') return
  isDark.value = document.documentElement.getAttribute('data-theme') === 'dark'
}

const renderDiagram = async () => {
  const source = props.code.trim()
  if (!source) {
    svg.value = ''
    errorMessage.value = 'empty'
    return
  }
  const current = ++renderSeq
  rendering.value = true
  errorMessage.value = ''
  try {
    const mermaid = (await import('mermaid')).default
    if (current !== renderSeq) return
    mermaid.initialize({
      startOnLoad: false,
      securityLevel: 'strict',
      theme: isDark.value ? 'dark' : 'default',
      fontFamily: 'inherit'
    })
    const id = `xy-mermaid-${Math.random().toString(36).slice(2, 10)}`
    const result = await mermaid.render(id, source)
    if (current !== renderSeq) return
    svg.value = result.svg
  } catch {
    if (current !== renderSeq) return
    svg.value = ''
    errorMessage.value = 'render-failed'
  } finally {
    if (current === renderSeq) rendering.value = false
  }
}

const copyCode = async () => {
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(props.code)
    }
    copied.value = true
    window.clearTimeout(copiedTimer)
    copiedTimer = window.setTimeout(() => {
      copied.value = false
    }, 1600)
  } catch {
    ElMessage.error('复制失败，请手动复制')
  }
}

watch([() => props.code, isDark], () => {
  void renderDiagram()
})

onMounted(() => {
  syncTheme()
  if (typeof MutationObserver !== 'undefined' && typeof document !== 'undefined') {
    themeObserver = new MutationObserver(syncTheme)
    themeObserver.observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] })
  }
  void renderDiagram()
})

onBeforeUnmount(() => {
  themeObserver?.disconnect()
  window.clearTimeout(copiedTimer)
})
</script>

<style scoped>
.mermaid-card {
  margin: 14px 0 18px;
  border: 1px solid var(--line);
  border-radius: 13px;
  background: var(--panel);
  overflow: hidden;
}
.mermaid-card__bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 7px 12px;
  border-bottom: 1px solid var(--line);
  background: var(--bg);
}
.mermaid-card__label {
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 600;
}
.mermaid-card__actions {
  display: flex;
  align-items: center;
  gap: 6px;
}
.mermaid-card__btn {
  padding: 3px 9px;
  border: 1px solid var(--line);
  border-radius: 7px;
  background: var(--panel);
  color: var(--text-secondary);
  font: inherit;
  font-size: 12px;
  cursor: pointer;
}
.mermaid-card__btn:hover {
  border-color: var(--brand);
  color: var(--brand);
}
.mermaid-card__loading {
  padding: 24px 16px;
  color: var(--muted);
  font-size: 13px;
  text-align: center;
}
.mermaid-card__canvas {
  overflow-x: auto;
  padding: 16px;
  -webkit-overflow-scrolling: touch;
}
.mermaid-card__canvas :deep(svg) {
  display: block;
  max-width: 100%;
  height: auto;
  margin: 0 auto;
}
.mermaid-card__error {
  margin: 0;
  padding: 8px 14px 0;
  color: var(--muted);
  font-size: 12px;
}
.mermaid-card__code {
  margin: 0;
  padding: 12px 14px;
  overflow-x: auto;
  color: var(--text);
  font-size: 13px;
  line-height: 1.6;
}
</style>
