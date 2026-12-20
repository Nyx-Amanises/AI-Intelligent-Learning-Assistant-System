<template>
  <section class="assistant-home">
    <div class="assistant-home__center">
      <header class="assistant-home__hero">
        <AssistantMark :size="36" class="assistant-home__logo" />
        <div class="assistant-home__hero-text">
          <h2>{{ greetingHeadline }}</h2>
          <p class="assistant-home__sub">教材溯源问答 · 联网检索 · 错题与计划分析</p>
        </div>
      </header>

      <AssistantComposer
        class="assistant-home__composer"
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

      <div v-if="quickPrompts.length" class="assistant-suggestion-row" aria-label="快捷提问建议">
        <button
          v-for="prompt in quickPrompts"
          :key="prompt"
          type="button"
          class="assistant-suggestion-chip"
          @click="emit('pick-prompt', prompt)"
        >
          <span>{{ prompt }}</span>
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

.assistant-home__hero-text {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.assistant-home__hero h2 {
  margin: 0;
  color: var(--text);
  font-size: clamp(22px, 2.3vw, 27px);
  font-weight: 650;
  line-height: 1.35;
  letter-spacing: 0.01em;
}

.assistant-home__sub {
  display: none;
  margin: 0;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.5;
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

/* ChatGPT / Gemini / Claude 手机网页端布局：欢迎语居中、建议卡片紧贴底部、输入框吸附底栏 */
@media (max-width: 760px) {
  .assistant-home {
    align-items: stretch;
    justify-content: flex-end;
    padding: 0;
    overflow: hidden;
  }

  .assistant-home__center {
    flex: 1 1 auto;
    align-items: stretch;
    justify-content: flex-end;
    gap: 12px;
    width: 100%;
    min-height: 0;
    margin: 0;
  }

  .assistant-home__hero {
    flex-direction: column;
    gap: 12px;
    margin: auto 0;
    padding: 20px 12px;
    order: 1;
  }

  .assistant-home__hero h2 {
    font-size: 21px;
    font-weight: 650;
  }

  .assistant-home__sub {
    display: block;
  }

  .assistant-suggestion-row {
    order: 2;
    flex-wrap: nowrap;
    justify-content: flex-start;
    gap: 8px;
    margin: 0 -14px;
    padding: 2px 14px 4px;
    overflow-x: auto;
    scrollbar-width: none;
    -webkit-overflow-scrolling: touch;
  }

  .assistant-suggestion-row::-webkit-scrollbar {
    display: none;
  }

  .assistant-suggestion-chip {
    flex: 0 0 auto;
    max-width: 224px;
    min-height: 54px;
    padding: 10px 13px;
    border-radius: 15px;
    background: var(--bg-secondary);
    border-color: var(--line);
    color: var(--text);
    font-size: 13px;
    line-height: 1.4;
    align-items: flex-start;
  }

  .assistant-suggestion-chip span {
    display: -webkit-box;
    overflow: hidden;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: 2;
    line-clamp: 2;
  }

  .assistant-home__composer {
    order: 3;
    width: 100%;
    flex-shrink: 0;
  }
}

@media (prefers-reduced-motion: reduce) {
  .assistant-suggestion-chip {
    transition: none;
  }
}
</style>
