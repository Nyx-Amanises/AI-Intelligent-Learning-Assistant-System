<template>
  <section class="assistant-home">
    <div class="assistant-home__center">
      <header class="assistant-home__hero">
        <BrandMark :size="48" class="assistant-home__spark" />
        <h2 class="assistant-home__headline">{{ isBoundContext ? '伴读问答已就绪' : '今天想学点什么？' }}</h2>
        <p v-if="isBoundContext" class="assistant-home__context-pill" role="status">
          <AppIcon name="book-open" :size="14" />
          <span>已关联 {{ bindingLabel }}</span>
        </p>
      </header>

      <AssistantComposer
        class="assistant-home__composer"
        :model-value="draft"
        variant="hero"
        :sending="sending"
        :disabled="disabled"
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
        @retry-attachment="emit('retry-attachment', $event)"
        @send="emit('send')"
      />

      <div v-if="suggestionItems.length" class="assistant-suggestion-row" aria-label="快捷提问建议">
        <button
          v-for="item in suggestionItems"
          :key="item.prompt"
          :disabled="disabled"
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
import BrandMark from '@/components/BrandMark.vue'
import AssistantComposer from '@/components/assistant/AssistantComposer.vue'
import type { AssistantAttachment } from '@/composables/useAssistantAttachments'
import type { ThinkingEffort } from '@/composables/useAssistantLauncherPrefs'

const props = defineProps<{
  greetingName: string
  bindingLabel: string
  quickPrompts: string[]
  draft: string
  sending: boolean
  disabled?: boolean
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
  (event: 'retry-attachment', id: string): void
  (event: 'send'): void
  (event: 'pick-prompt', prompt: string): void
}>()

const isBoundContext = computed(() => Boolean(props.bindingLabel && props.bindingLabel !== '通用对话'))

const PRESET_CHIP_META: Array<{ match: RegExp; label: string; icon: string; tone: string }> = [
  { match: /主要讲什么|全书|概览/, label: '全书主要讲什么', icon: 'book-open', tone: 'blue' },
  { match: /核心知识点|章节脉络/, label: '核心知识点', icon: 'summary', tone: 'purple' },
  { match: /阅读与复习|阅读建议|复习提纲|优先掌握|复习建议/, label: '学习路线', icon: 'spark', tone: 'green' },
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

.assistant-home__context-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  max-width: min(100%, 420px);
  margin: 0;
  padding: 5px 12px;
  border: 1px solid color-mix(in srgb, var(--brand) 24%, var(--line));
  border-radius: 999px;
  background: color-mix(in srgb, var(--brand) 8%, var(--panel));
  color: var(--brand);
  font-size: 12.5px;
  font-weight: 500;
  line-height: 1.4;
}

.assistant-home__context-pill span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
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
