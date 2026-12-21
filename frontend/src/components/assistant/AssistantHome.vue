<template>
  <section class="assistant-home">
    <div class="assistant-home__center">
      <header class="assistant-home__hero">
        <div class="assistant-home__greeting-row">
          <svg
            class="assistant-home__spark"
            width="24"
            height="24"
            viewBox="0 0 24 24"
            fill="none"
            aria-hidden="true"
          >
            <defs>
              <linearGradient id="gemini-spark-grad" x1="0" y1="0" x2="24" y2="24" gradientUnits="userSpaceOnUse">
                <stop offset="0%" stop-color="#4285f4" />
                <stop offset="55%" stop-color="#6366f1" />
                <stop offset="100%" stop-color="#a855f7" />
              </linearGradient>
            </defs>
            <path
              d="M12 2C12.7 7.6 16.4 11.3 22 12C16.4 12.7 12.7 16.4 12 22C11.3 16.4 7.6 12.7 2 12C7.6 11.3 11.3 7.6 12 2Z"
              fill="url(#gemini-spark-grad)"
            />
          </svg>
          <span class="assistant-home__greeting">你好，{{ displayGreetingName }}</span>
        </div>
        <h2 class="assistant-home__headline">今天想学点什么？</h2>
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

      <div v-if="suggestionItems.length" class="assistant-suggestion-row" aria-label="快捷提问建议">
        <button
          v-for="item in suggestionItems"
          :key="item.prompt"
          type="button"
          class="assistant-suggestion-chip"
          @click="emit('pick-prompt', item.prompt)"
        >
          <span class="assistant-suggestion-chip__dot" :class="`is-${item.tone}`" aria-hidden="true">
            <AppIcon :name="item.icon" :size="14" />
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

const props = defineProps<{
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

const displayGreetingName = computed(() => props.greetingName?.trim() || '学习者')

const PRESET_CHIP_META: Array<{ match: RegExp; label: string; icon: string; tone: string }> = [
  { match: /教材|资料|Python|数据结构/, label: '找教材资料', icon: 'search', tone: 'blue' },
  { match: /打卡|学习记录/, label: '完成今日打卡', icon: 'calendar-smile', tone: 'green' },
  { match: /错题|错因/, label: '分析高频错题', icon: 'wrong', tone: 'amber' },
  { match: /统计|薄弱|知识点/, label: '查看近期学情', icon: 'analytics', tone: 'purple' },
  { match: /总结|提纲|重点/, label: '提炼知识重点', icon: 'summary', tone: 'blue' },
  { match: /出题|练习/, label: '生成专项练习', icon: 'quiz', tone: 'amber' }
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
      label: compact.length <= 10 ? compact : `${compact.slice(0, 9)}…`,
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
  align-items: stretch;
  gap: 24px;
  width: min(740px, 100%);
  margin: auto 0;
}

.assistant-home__hero {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
  padding: 0 4px;
}

.assistant-home__greeting-row {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.assistant-home__spark {
  flex-shrink: 0;
}

.assistant-home__greeting {
  background: linear-gradient(95deg, #1a73e8 0%, #5b5ce6 58%, #9333ea 100%);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
  font-size: clamp(24px, 2.6vw, 32px);
  font-weight: 650;
  line-height: 1.3;
  letter-spacing: -0.015em;
}

.assistant-home__headline {
  margin: 0;
  color: var(--muted);
  font-size: clamp(22px, 2.4vw, 28px);
  font-weight: 500;
  line-height: 1.3;
  letter-spacing: -0.01em;
}

.assistant-suggestion-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-start;
  gap: 9px;
  width: 100%;
  padding: 0 2px;
}

.assistant-suggestion-chip {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 38px;
  padding: 0 14px 0 10px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: var(--panel);
  color: var(--text);
  font: inherit;
  font-size: 13.5px;
  font-weight: 500;
  white-space: nowrap;
  cursor: pointer;
  box-shadow: 0 1px 3px rgb(15 23 42 / 3%);
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    transform var(--duration-fast) ease;
}

.assistant-suggestion-chip:hover {
  border-color: color-mix(in srgb, #1a73e8 34%, var(--line));
  background: var(--bg-secondary);
}

.assistant-suggestion-chip:active {
  transform: scale(0.97);
}

.assistant-suggestion-chip__dot {
  display: inline-grid;
  place-items: center;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  flex-shrink: 0;
}

.assistant-suggestion-chip__dot.is-blue {
  background: color-mix(in srgb, #1a73e8 12%, var(--panel));
  color: #1a73e8;
}

.assistant-suggestion-chip__dot.is-green {
  background: color-mix(in srgb, #16a34a 12%, var(--panel));
  color: #16a34a;
}

.assistant-suggestion-chip__dot.is-amber {
  background: color-mix(in srgb, #ea580c 12%, var(--panel));
  color: #ea580c;
}

.assistant-suggestion-chip__dot.is-purple {
  background: color-mix(in srgb, #7c3aed 12%, var(--panel));
  color: #7c3aed;
}

:global(html[data-theme='dark'] .assistant-home__greeting) {
  background: linear-gradient(95deg, #8ab4f8 0%, #818cf8 55%, #c084fc 100%);
  -webkit-background-clip: text;
  background-clip: text;
}

:global(html[data-theme='dark'] .assistant-suggestion-chip) {
  background: #1b1d22;
  border-color: rgb(255 255 255 / 10%);
}

:global(html[data-theme='dark'] .assistant-suggestion-chip:hover) {
  background: #23262d;
}

/* Google Gemini 手机网页端布局：顶部无压迫感、渐变问候居上居中黄金位、轻胶囊居中收束、悬浮胶囊贴底 */
@media (max-width: 760px) {
  .assistant-home {
    align-items: stretch;
    justify-content: flex-end;
    padding: 0;
    overflow: hidden;
  }

  .assistant-home__center {
    flex: 1 1 auto;
    justify-content: flex-end;
    gap: 14px;
    width: 100%;
    min-height: 0;
    margin: 0;
  }

  .assistant-home__hero {
    order: 1;
    margin: auto 0 12px;
    padding: 0 6px;
    gap: 4px;
  }

  .assistant-home__greeting {
    font-size: 26px;
  }

  .assistant-home__headline {
    font-size: 24px;
  }

  .assistant-suggestion-row {
    order: 2;
    gap: 8px;
    margin-bottom: auto;
    padding: 0 4px;
  }

  .assistant-suggestion-chip {
    height: 36px;
    padding: 0 13px 0 9px;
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
