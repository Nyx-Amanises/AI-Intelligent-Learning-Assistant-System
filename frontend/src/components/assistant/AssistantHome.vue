<template>
  <section class="assistant-home">
    <div class="assistant-home__center">
      <header class="assistant-home__hero">
        <AssistantMark :size="32" class="assistant-home__logo" />
        <h2>{{ greetingHeadline }}</h2>
      </header>

      <AssistantComposer
        :model-value="draft"
        variant="hero"
        :sending="sending"
        :deep-thinking="deepThinking"
        :web-search="webSearch"
        @update:model-value="emit('update:draft', $event)"
        @update:deep-thinking="emit('update:deepThinking', $event)"
        @update:web-search="emit('update:webSearch', $event)"
        @send="emit('send')"
      />

      <div v-if="quickPrompts.length" class="assistant-suggestion-row">
        <button
          v-for="prompt in quickPrompts"
          :key="prompt"
          type="button"
          class="assistant-suggestion-chip"
          @click="emit('pick-prompt', prompt)"
        >
          {{ prompt }}
        </button>
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import AssistantComposer from '@/components/assistant/AssistantComposer.vue'
import AssistantMark from '@/components/assistant/AssistantMark.vue'

defineProps<{
  greetingName: string
  bindingLabel: string
  quickPrompts: string[]
  draft: string
  sending: boolean
  deepThinking: boolean
  webSearch: boolean
}>()

const emit = defineEmits<{
  (event: 'update:draft', value: string): void
  (event: 'update:deepThinking', value: boolean): void
  (event: 'update:webSearch', value: boolean): void
  (event: 'send'): void
  (event: 'pick-prompt', prompt: string): void
}>()

const greetingHeadline = computed(() => {
  const hour = new Date().getHours()
  const period = hour < 6 ? '夜深了' : hour < 12 ? '上午好' : hour < 18 ? '下午好' : '晚上好'
  return `${period}，我能帮什么忙吗？`
})
</script>

<style scoped>
.assistant-home {
  display: flex;
  flex: 1;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-height: 0;
  padding: 20px 16px 48px;
  overflow-x: hidden;
  overflow-y: auto;
}

.assistant-home__center {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 24px;
  width: min(740px, 100%);
  margin: auto 0;
}

.assistant-home__hero {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  text-align: center;
}

.assistant-home__logo {
  flex-shrink: 0;
}

.assistant-home__hero h2 {
  margin: 0;
  color: var(--text);
  font-size: clamp(22px, 2.3vw, 27px);
  font-weight: 650;
  line-height: 1.35;
  letter-spacing: 0.01em;
}

.assistant-suggestion-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
  gap: 8px;
  width: 100%;
}

.assistant-suggestion-chip {
  display: inline-flex;
  align-items: center;
  min-height: 34px;
  padding: 6px 13px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: var(--bg);
  color: var(--text-secondary);
  font-size: 12.5px;
  line-height: 1.5;
  text-align: left;
  cursor: pointer;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.assistant-suggestion-chip:hover {
  border-color: color-mix(in srgb, #4d6bfe 36%, var(--line));
  background: color-mix(in srgb, #4d6bfe 7%, var(--panel));
  color: #3b63e8;
}

@media (max-width: 760px) {
  .assistant-home {
    justify-content: flex-start;
    padding: 28px 0 16px;
  }

  .assistant-home__center {
    gap: 20px;
    margin: 0;
  }

  .assistant-home__hero h2 {
    font-size: 22px;
  }

  .assistant-suggestion-row {
    justify-content: flex-start;
  }
}

@media (prefers-reduced-motion: reduce) {
  .assistant-suggestion-chip {
    transition: none;
  }
}
</style>
