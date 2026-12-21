<template>
  <section class="assistant-home">
    <div class="assistant-home__center">
      <header class="assistant-home__hero">
        <svg
          class="assistant-home__spark"
          width="38"
          height="38"
          viewBox="0 0 36 36"
          fill="none"
          aria-hidden="true"
        >
          <defs>
            <linearGradient id="gemini-star-a" x1="3" y1="3" x2="33" y2="33" gradientUnits="userSpaceOnUse">
              <stop offset="0%" stop-color="#f97316" />
              <stop offset="28%" stop-color="#ef4444" />
              <stop offset="56%" stop-color="#3b82f6" />
              <stop offset="82%" stop-color="#22c55e" />
              <stop offset="100%" stop-color="#0ea5e9" />
            </linearGradient>
          </defs>
          <path
            d="M18 3C19.2 11.4 24.6 16.8 33 18C24.6 19.2 19.2 24.6 18 33C16.8 24.6 11.4 19.2 3 18C11.4 16.8 16.8 11.4 18 3Z"
            fill="url(#gemini-star-a)"
          />
        </svg>
        <h2 class="assistant-home__headline">今天想学点什么？</h2>
      </header>

      <AssistantComposer
        class="assistant-home__composer"
        :model-value="draft"
        variant="hero"
        :sending="sending"
        :deep-thinking="deepThinking"
        :thinking-effort="thinkingEffort"
        :web-search="webSearch"
        :attachments="attachments"
        :has-pending-attachments="hasPendingAttachments"
        @update:model-value="emit('update:draft', $event)"
        @update:deep-thinking="emit('update:deepThinking', $event)"
        @update:thinking-effort="emit('update:thinkingEffort', $event)"
        @update:web-search="emit('update:webSearch', $event)"
        @add-files="emit('add-files', $event)"
        @remove-attachment="emit('remove-attachment', $event)"
        @send="emit('send')"
      />

      <div v-if="suggestionItems.length" class="assistant-suggestion-row" aria-label="快捷提问建议">
        <button
          v-for="item in suggestionItems"
          :key="item.prompt"
          type="button"
          class="assistant-suggestion-chip"
          @click="emit('pick-prompt', item.prompt)"
        >
          <span class="assistant-suggestion-chip__dot" :class="`is-${item.tone}`" aria-hidden="true">
            <AppIcon :name="item.icon" :size="13" />
          </span>
          <span class="assistant-suggestion-chip__label">{{ item.label }}</span>
        </button>
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import AppIcon from '@/components/AppIcon.vue'
import AssistantComposer from '@/components/assistant/AssistantComposer.vue'
import type { AssistantAttachment } from '@/composables/useAssistantAttachments'
import type { ThinkingEffort } from '@/composables/useAssistantLauncherPrefs'

const props = defineProps<{
  greetingName: string
  bindingLabel: string
  quickPrompts: string[]
  draft: string
  sending: boolean
  deepThinking: boolean
  thinkingEffort: ThinkingEffort
  webSearch: boolean
  attachments?: AssistantAttachment[]
  hasPendingAttachments?: boolean
}>()

const emit = defineEmits<{
  (event: 'update:draft', value: string): void
  (event: 'update:deepThinking', value: boolean): void
  (event: 'update:thinkingEffort', value: ThinkingEffort): void
  (event: 'update:webSearch', value: boolean): void
  (event: 'add-files', files: FileList | File[]): void
  (event: 'remove-attachment', id: string): void
  (event: 'send'): void
  (event: 'pick-prompt', prompt: string): void
}>()

const PRESET_CHIP_META: Array<{ match: RegExp; label: string; icon: string; tone: string }> = [
  { match: /教材|资料|Python|数据结构/, label: '找教材资料', icon: 'search', tone: 'blue' },
  { match: /打卡|学习记录/, label: '今日打卡', icon: 'calendar-smile', tone: 'green' },
  { match: /错题|错因/, label: '复盘错题', icon: 'wrong', tone: 'amber' },
  { match: /统计|薄弱|知识点/, label: '近期学情', icon: 'analytics', tone: 'purple' },
  { match: /总结|提纲|重点/, label: '知识重点', icon: 'summary', tone: 'blue' },
  { match: /出题|练习/, label: '专项练习', icon: 'quiz', tone: 'amber' }
]

const suggestionItems = computed(() =>
  props.quickPrompts.map((prompt, index) => {
    const preset = PRESET_CHIP_META.find((item) => item.match.test(prompt))
    if (preset) {
      return { prompt, label: preset.label, icon: preset.icon, tone: preset.tone }
    }
    const tones = ['blue', 'green', 'amber', 'purple']
    const compact = prompt.replace(/^(帮我|请帮我|看看我|请)/, '').trim()
    return {
      prompt,
      label: compact.length <= 8 ? compact : `${compact.slice(0, 7)}…`,
      icon: 'spark',
      tone: tones[index % tones.length]
    }
  })
)
</script>

<style scoped>
.assistant-home {
  display: flex;
  flex: 1;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-height: 0;
  padding: 20px 16px 40px;
  overflow-x: hidden;
  overflow-y: auto;
}

.assistant-home__center {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 24px;
  width: min(720px, 100%);
  margin: auto 0;
}

.assistant-home__hero {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  text-align: center;
}

.assistant-home__spark {
  flex-shrink: 0;
  filter: drop-shadow(0 4px 12px rgb(59 130 246 / 18%));
}

.assistant-home__headline {
  margin: 0;
  color: var(--text);
  font-size: clamp(23px, 2.5vw, 29px);
  font-weight: 500;
  line-height: 1.3;
  letter-spacing: -0.01em;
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
  gap: 6px;
  height: 36px;
  padding: 0 14px 0 10px;
  border: 0;
  border-radius: 999px;
  background: rgb(255 255 255 / 88%);
  color: var(--text);
  font: inherit;
  font-size: 13px;
  font-weight: 500;
  white-space: nowrap;
  cursor: pointer;
  box-shadow:
    0 2px 10px -3px rgb(37 99 235 / 12%),
    0 1px 2px rgb(15 23 42 / 5%);
  transition:
    background-color var(--duration-fast) ease,
    transform var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease;
}

.assistant-suggestion-chip:hover {
  background: #ffffff;
  box-shadow:
    0 4px 14px -4px rgb(37 99 235 / 18%),
    0 1px 3px rgb(15 23 42 / 7%);
}

.assistant-suggestion-chip:active {
  transform: scale(0.96);
}

.assistant-suggestion-chip__dot {
  display: inline-grid;
  place-items: center;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  flex-shrink: 0;
}

.assistant-suggestion-chip__dot.is-blue {
  background: rgb(26 115 232 / 11%);
  color: #1a73e8;
}

.assistant-suggestion-chip__dot.is-green {
  background: rgb(22 163 74 / 11%);
  color: #16a34a;
}

.assistant-suggestion-chip__dot.is-amber {
  background: rgb(234 88 12 / 11%);
  color: #ea580c;
}

.assistant-suggestion-chip__dot.is-purple {
  background: rgb(124 58 237 / 11%);
  color: #7c3aed;
}

:global(html[data-theme='dark'] .assistant-suggestion-chip) {
  background: rgb(30 35 46 / 84%);
  box-shadow: 0 2px 10px rgb(0 0 0 / 26%);
}

:global(html[data-theme='dark'] .assistant-suggestion-chip:hover) {
  background: rgb(38 45 60 / 95%);
}

/* 对标 Gemini 手机版截图：居中星标与标题、底部浅蓝云雾上方轻盈白胶囊 + 纯白悬浮大胶囊输入条 */
@media (max-width: 760px) {
  .assistant-home {
    align-items: stretch;
    justify-content: flex-end;
    padding: 0 0 4px;
    overflow: visible;
  }

  .assistant-home__center {
    flex: 1 1 auto;
    justify-content: flex-end;
    gap: 16px;
    width: 100%;
    min-height: 0;
    margin: 0;
  }

  .assistant-home__hero {
    order: 1;
    margin: auto 0;
    padding: 0 12px 24px;
    gap: 14px;
  }

  .assistant-home__headline {
    font-size: 24px;
    font-weight: 500;
  }

  .assistant-suggestion-row {
    order: 2;
    flex-wrap: nowrap;
    justify-content: flex-start;
    gap: 8px;
    margin: 0 -16px;
    padding: 2px 16px 4px;
    overflow-x: auto;
    scrollbar-width: none;
    -webkit-overflow-scrolling: touch;
  }

  .assistant-suggestion-row::-webkit-scrollbar {
    display: none;
  }

  .assistant-suggestion-chip {
    flex: 0 0 auto;
    height: 36px;
    padding: 0 14px 0 10px;
    font-size: 13px;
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
