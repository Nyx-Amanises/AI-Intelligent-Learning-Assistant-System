<template>
  <details v-if="webLinks.length || relatedLinks.length" class="assistant-references">
    <summary>参考来源与相关资料</summary>
    <nav aria-label="参考来源与相关资料">
      <a v-for="link in webLinks" :key="link.key" :href="link.url" target="_blank" rel="noopener noreferrer">
        {{ link.title }} <span>{{ link.source || '打开网页' }} ↗</span>
      </a>
      <RouterLink v-for="link in relatedLinks" :key="link.key" :to="link.to" @click="emit('openPractice')">
        {{ link.label }} <span>{{ link.actionLabel }}</span>
      </RouterLink>
    </nav>
  </details>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { AssistantToolCall } from '@/api/modules/assistant'
import { toolEntityLinks, toolPracticeRecords, toolWebLinks } from '@/utils/assistantToolPresentation'

const props = defineProps<{ tools: AssistantToolCall[] }>()
const emit = defineEmits<{ openPractice: [] }>()

// 仅保留用户可以继续阅读的来源和入口；工具轨迹仍由服务端保存。
const webLinks = computed(() => [
  ...new Map(props.tools.flatMap(toolWebLinks).map((link) => [link.url, link])).values()
])
const relatedLinks = computed(() => {
  const links = props.tools.flatMap((tool) => [
    ...toolEntityLinks(tool),
    ...toolPracticeRecords(tool).map((record) => ({
      key: `practice-${record.id}`,
      label: record.label,
      actionLabel: '查看练习 →',
      to: { path: '/practice', query: { sessionId: record.id } }
    }))
  ])
  return [...new Map(links.map((link) => [link.key, link])).values()]
})
</script>

<style scoped>
.assistant-references {
  width: 100%;
  margin-top: 10px;
  color: var(--text-secondary);
  font-size: 12px;
}
.assistant-references summary {
  width: fit-content;
  padding: 6px 0;
  cursor: pointer;
}
.assistant-references nav {
  display: grid;
  gap: 8px;
  padding: 8px 0;
}
.assistant-references a {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 10px;
  color: var(--brand);
  line-height: 1.7;
  overflow-wrap: anywhere;
  text-decoration: none;
}
.assistant-references a:hover {
  text-decoration: underline;
}
.assistant-references a span {
  color: var(--muted);
}
</style>
