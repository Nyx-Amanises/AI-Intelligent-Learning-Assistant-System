<template>
  <div ref="containerRef" class="learning-note" @click="handleContainerClick">
    <template v-for="(segment, sIdx) in rendered.segments" :key="sIdx">
      <GenerativeUiBlock
        v-if="segment.kind === 'ui'"
        :ui-type="segment.uiType"
        :data="segment.data"
        :busy="busy"
        :state-key="segment.stateKey"
        @navigate="emit('navigate')"
        @action-prompt="emit('actionPrompt', $event)"
      />
      <MermaidBlock v-else-if="segment.kind === 'mermaid'" :code="segment.code" />
      <div
        v-else-if="segment.kind === 'ui-skeleton'"
        class="learning-note__card-skeleton"
        :class="{ 'is-action': segment.uiType === 'action' }"
        role="status"
        :aria-label="segment.uiType === 'mermaid' ? '正在生成流程图' : '正在生成交互卡片'"
      >
        <span class="learning-note__skeleton-icon" aria-hidden="true" />
        <span class="learning-note__skeleton-lines" aria-hidden="true">
          <i class="is-title" />
          <i class="is-desc" />
        </span>
        <span class="learning-note__skeleton-pill" aria-hidden="true" />
      </div>
      <AssistantGenerativeCards
        v-else-if="segment.kind === 'tool-card' && toolCalls?.length"
        :tools="toolCalls"
        :only="segment.cardKey"
        :resource-id="segment.cardKey === 'resources' ? segment.itemId : undefined"
        :material-id="segment.cardKey === 'materials' ? segment.itemId : undefined"
        :exclude-resource-ids="segment.itemId ? undefined : segment.excludeResourceIds"
        :exclude-material-ids="segment.itemId ? undefined : segment.excludeMaterialIds"
        inline
        @navigate="emit('navigate')"
      />
      <!-- eslint-disable vue/no-v-html -->
      <div v-else-if="segment.kind === 'markdown'" class="learning-note__md" v-html="segment.html" />
      <!-- eslint-enable vue/no-v-html -->
    </template>

    <Teleport to="body">
      <div
        v-if="lightboxImage"
        class="learning-note-lightbox"
        role="dialog"
        aria-modal="true"
        aria-label="图片大图预览"
        @click.self="lightboxImage = null"
      >
        <div class="learning-note-lightbox__inner">
          <button
            type="button"
            class="learning-note-lightbox__close"
            aria-label="关闭预览"
            @click="lightboxImage = null"
          >
            ✕
          </button>
          <img :src="lightboxImage.src" :alt="lightboxImage.alt" />
          <p v-if="lightboxImage.alt">{{ lightboxImage.alt }}</p>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import MarkdownIt from 'markdown-it'
import type { AssistantToolCall } from '@/api/modules/assistant'
import AssistantGenerativeCards from '@/components/assistant/AssistantGenerativeCards.vue'
import GenerativeUiBlock, { type GenerativeUiType } from '@/components/assistant/GenerativeUiBlock.vue'
import MermaidBlock from '@/components/assistant/MermaidBlock.vue'
import { extractInlineCardTargets, type InlineToolCardKey } from '@/utils/assistantInlineCards'
import { buildUiStateKey } from '@/utils/assistantUiState'
import { registerMathPlugin, renderMathInContainer } from '@/utils/markdownMath'

const props = defineProps<{
  text?: string | null
  toolCalls?: AssistantToolCall[]
  /** 是否处于流式输出中；启用时未闭合的卡片块先显示骨架占位，避免闪烁原始 JSON。 */
  streaming?: boolean
  /** 当前对话是否正在发送/生成回复（用于禁用卡片内继续提问按钮）。 */
  busy?: boolean
  /** 持久化交互卡片状态的作用域 ID（如助手消息 ID 或笔记 ID）。 */
  scopeId?: number | string
}>()

const emit = defineEmits<{
  navigate: []
  actionPrompt: [prompt: string]
}>()

const containerRef = ref<HTMLElement | null>(null)
const lightboxImage = ref<{ src: string; alt: string } | null>(null)
let copiedTimer: number | undefined

const EMOJI_SHORTCODES: Record<string, string> = {
  sparkles: '✨',
  books: '📚',
  book: '📖',
  bulb: '💡',
  fire: '🔥',
  rocket: '🚀',
  check: '✅',
  white_check_mark: '✅',
  x: '❌',
  warning: '⚠️',
  memo: '📝',
  pencil: '✏️',
  target: '🎯',
  tada: '🎉',
  star: '⭐',
  brain: '🧠',
  pin: '📌',
  pushpin: '📌',
  chart: '📊',
  bar_chart: '📊',
  thumbsup: '👍',
  '+1': '👍',
  clap: '👏',
  clock: '⏱️',
  question: '❓',
  info: 'ℹ️',
  zap: '⚡',
  trophy: '🏆',
  graduation_cap: '🎓',
  mag: '🔍',
  link: '🔗'
}

const GENERATIVE_UI_TYPES = new Set<GenerativeUiType>(['quiz', 'steps', 'cards', 'progress', 'callout', 'action'])

const isSafeHttpUrl = (rawUrl: string) => {
  try {
    const parsed = new URL(rawUrl.trim())
    return parsed.protocol === 'http:' || parsed.protocol === 'https:'
  } catch {
    return false
  }
}

const isSafeMediaUrl = (rawUrl: string) => {
  const trimmed = rawUrl.trim()
  if (!trimmed || trimmed.startsWith('//')) return false
  if (/^\/(?:open-books|api|icons)\//i.test(trimmed)) return true
  return isSafeHttpUrl(trimmed)
}

/** 仅在非代码块与非行内代码区域替换常用 Emoji 短码，避免误改代码内容。 */
const expandEmojiShortcodes = (markdown: string): string => {
  const parts = markdown.split(/(```[\s\S]*?```|`[^`\n]+`)/g)
  return parts
    .map((part, idx) => {
      if (idx % 2 === 1) return part
      return part.replace(/:([a-z0-9_+]+):/gi, (match, code: string) => {
        const hit = EMOJI_SHORTCODES[code.toLowerCase()]
        return hit || match
      })
    })
    .join('')
}

/** 将 GitHub/Obsidian 风格引用块（> [!TIP] / [!NOTE] / [!WARNING] / [!IMPORTANT]）做轻量语义标记。 */
const CALLOUT_LABELS: Record<string, { label: string; icon: string; tone: string }> = {
  TIP: { label: '学习提示', icon: '💡', tone: 'tip' },
  NOTE: { label: '补充说明', icon: 'ℹ️', tone: 'info' },
  WARNING: { label: '注意事项', icon: '⚠️', tone: 'warning' },
  IMPORTANT: { label: '核心重点', icon: '📌', tone: 'important' }
}

const createMarkdownRenderer = () => {
  const md = new MarkdownIt({
    html: false,
    breaks: true,
    linkify: false,
    typographer: false
  })

  md.validateLink = (url: string) => isSafeMediaUrl(url)
  registerMathPlugin(md)

  md.renderer.rules.heading_open = (tokens, idx, options, env, self) => {
    const token = tokens[idx]
    const level = Math.min(Number(token.tag.slice(1)) + 1, 6)
    token.tag = `h${level}`
    token.attrJoin('class', 'learning-note__heading')
    return self.renderToken(tokens, idx, options)
  }

  md.renderer.rules.heading_close = (tokens, idx, options, env, self) => {
    const token = tokens[idx]
    const level = Math.min(Number(token.tag.slice(1)) + 1, 6)
    token.tag = `h${level}`
    return self.renderToken(tokens, idx, options)
  }

  md.renderer.rules.paragraph_open = (tokens, idx, options, env, self) => {
    tokens[idx].attrJoin('class', 'learning-note__paragraph')
    return self.renderToken(tokens, idx, options)
  }

  md.renderer.rules.bullet_list_open = (tokens, idx, options, env, self) => {
    tokens[idx].attrJoin('class', 'learning-note__list')
    return self.renderToken(tokens, idx, options)
  }

  md.renderer.rules.ordered_list_open = (tokens, idx, options, env, self) => {
    tokens[idx].attrJoin('class', 'learning-note__list')
    return self.renderToken(tokens, idx, options)
  }

  md.renderer.rules.blockquote_open = (tokens, idx, options, env, self) => {
    const nextInline = tokens[idx + 2]
    let toneClass = ''
    if (nextInline?.type === 'inline' && nextInline.children?.length) {
      const firstText = nextInline.children[0]
      const match =
        firstText?.type === 'text' ? firstText.content.match(/^\[!(TIP|NOTE|WARNING|IMPORTANT)\]\s*/i) : null
      if (match) {
        const meta = CALLOUT_LABELS[match[1].toUpperCase()]
        if (meta) {
          toneClass = ` learning-note__quote--${meta.tone}`
          firstText.content = `${meta.icon} ${meta.label}：${firstText.content.slice(match[0].length)}`
        }
      }
    }
    tokens[idx].attrJoin('class', `learning-note__quote${toneClass}`)
    return self.renderToken(tokens, idx, options)
  }

  md.renderer.rules.hr = () => '<hr class="learning-note__rule" />'

  md.renderer.rules.table_open = () =>
    '<div class="learning-note__table-card"><div class="learning-note__table-wrap"><table class="learning-note__table">'
  md.renderer.rules.table_close = () =>
    '</table></div>' +
    '<div class="learning-note__table-bar">' +
    '<button type="button" class="learning-note__table-copy" aria-label="复制表格">复制表格</button>' +
    '</div></div>'

  md.renderer.rules.link_open = (tokens, idx, options, env, self) => {
    const token = tokens[idx]
    const href = String(token.attrGet('href') ?? '')
    if (!isSafeHttpUrl(href)) {
      token.attrSet('href', '#')
    }
    const nextText = tokens[idx + 1]?.type === 'text' ? tokens[idx + 1].content.trim() : ''
    const isCitationNum = /^\[?\d{1,2}\]?$/.test(nextText)
    token.attrSet('target', '_blank')
    token.attrSet('rel', 'noopener noreferrer')
    token.attrJoin('class', isCitationNum ? 'learning-note__citation' : 'learning-note__link')
    return self.renderToken(tokens, idx, options)
  }

  md.renderer.rules.image = (tokens, idx) => {
    const token = tokens[idx]
    const src = String(token.attrGet('src') ?? '')
    if (!isSafeMediaUrl(src)) return ''
    const alt = String(token.content || token.attrGet('alt') || '')
    const safeSrc = md.utils.escapeHtml(src)
    const safeAlt = md.utils.escapeHtml(alt)
    return (
      `<figure class="learning-note__figure">` +
      `<img class="learning-note__image" src="${safeSrc}" alt="${safeAlt}" loading="lazy" data-preview-src="${safeSrc}" data-preview-alt="${safeAlt}" />` +
      (safeAlt ? `<figcaption class="learning-note__figcaption">${safeAlt}</figcaption>` : '') +
      `</figure>`
    )
  }

  md.renderer.rules.text = (tokens, idx) => {
    const raw = tokens[idx].content
    if (/^\[[ xX]\]\s+/.test(raw) && tokens[idx - 1] === undefined) {
      const checked = raw[1].toLowerCase() === 'x'
      const rest = md.utils.escapeHtml(raw.slice(4))
      return `<span class="learning-note__task-box ${checked ? 'is-checked' : ''}" aria-hidden="true">${checked ? '✓' : ''}</span>${rest}`
    }
    return md.utils.escapeHtml(raw)
  }

  md.renderer.rules.fence = (tokens, idx, _options, env) => {
    const token = tokens[idx]
    const lang = token.info.trim().split(/\s+/)[0] || ''
    const rawCode = token.content || ''
    const store = (env as { codeBlocks?: string[] })?.codeBlocks
    const codeIndex = store ? store.push(rawCode) - 1 : idx
    const safeLang = md.utils.escapeHtml(lang || '代码')
    const safeCode = md.utils.escapeHtml(rawCode)
    return (
      `<div class="learning-note__code-block">` +
      `<div class="learning-note__code-bar">` +
      `<span>${safeLang}</span>` +
      `<button type="button" class="learning-note__copy" data-code-index="${codeIndex}" aria-label="复制代码">复制</button>` +
      `</div>` +
      `<pre class="learning-note__code"><code>${safeCode}</code></pre>` +
      `</div>`
    )
  }

  return md
}

const mdRenderer = createMarkdownRenderer()

type ContentSegment =
  | { kind: 'markdown'; html: string }
  | { kind: 'ui'; uiType: GenerativeUiType; data: Record<string, unknown>; stateKey: string | null }
  | { kind: 'mermaid'; code: string }
  | { kind: 'ui-skeleton'; uiType: GenerativeUiType | 'card' | 'mermaid' }
  | {
      kind: 'tool-card'
      cardKey: InlineToolCardKey
      itemId?: number
      excludeResourceIds?: number[]
      excludeMaterialIds?: number[]
    }

const EMBEDDED_BLOCK_REGEX =
  /```ui:(quiz|steps|cards|progress|callout|action)\s*\r?\n([\s\S]*?)```|```mermaid\s*\r?\n([\s\S]*?)```|\[\[\s*card\s*:\s*(?:(resources|materials|checkin|analytics|nav)|(resource|material)\s*:\s*(\d+))\s*\]\]/gi

const PARTIAL_UI_BLOCK_REGEX = /```(ui:(?:quiz|steps|cards|progress|callout|action)|mermaid)\b[\s\S]*$/i
const PARTIAL_CARD_MARKER_REGEX = /\[\[\s*card(?:\s*:\s*[a-z_0-9:]*)?$/i

const rendered = computed(() => {
  const source = props.text || ''
  const env: { codeBlocks: string[] } = { codeBlocks: [] }
  const result: ContentSegment[] = []
  if (!source) return { segments: result, codeBlocks: env.codeBlocks }

  const expanded = expandEmojiShortcodes(source)
  const declaredTargets = extractInlineCardTargets(expanded)
  const emittedCardKeys = new Set<InlineToolCardKey>()
  const emittedItemKeys = new Set<string>()
  let lastIndex = 0
  for (const match of expanded.matchAll(EMBEDDED_BLOCK_REGEX)) {
    const before = expanded.slice(lastIndex, match.index)
    if (before.trim()) {
      result.push({ kind: 'markdown', html: mdRenderer.render(before, env) })
    }
    if (match[4]) {
      const cardKey = match[4].toLowerCase() as InlineToolCardKey
      if (!emittedCardKeys.has(cardKey)) {
        emittedCardKeys.add(cardKey)
        result.push({
          kind: 'tool-card',
          cardKey,
          excludeResourceIds: cardKey === 'resources' ? declaredTargets.resourceIds : undefined,
          excludeMaterialIds: cardKey === 'materials' ? declaredTargets.materialIds : undefined
        })
      }
    } else if (match[5] && match[6]) {
      const itemType = match[5].toLowerCase()
      const itemId = Number(match[6])
      const dedupeKey = `${itemType}:${itemId}`
      if (Number.isSafeInteger(itemId) && itemId > 0 && !emittedItemKeys.has(dedupeKey)) {
        emittedItemKeys.add(dedupeKey)
        result.push({
          kind: 'tool-card',
          cardKey: itemType === 'resource' ? 'resources' : 'materials',
          itemId
        })
      }
    } else if (match[3] !== undefined) {
      result.push({ kind: 'mermaid', code: match[3].trim() })
    } else {
      const uiType = match[1].toLowerCase() as GenerativeUiType
      const rawJson = match[2].trim()
      let parsed: Record<string, unknown> | null = null
      if (GENERATIVE_UI_TYPES.has(uiType)) {
        try {
          const candidate: unknown = JSON.parse(rawJson)
          if (candidate && typeof candidate === 'object' && !Array.isArray(candidate)) {
            parsed = candidate as Record<string, unknown>
          }
        } catch {
          parsed = null
        }
      }
      if (parsed) {
        const stateKey = buildUiStateKey(props.scopeId, uiType, `${match.index}:${rawJson}`)
        result.push({ kind: 'ui', uiType, data: parsed, stateKey })
      } else if (uiType !== 'action') {
        result.push({ kind: 'markdown', html: mdRenderer.render(match[0], env) })
      }
    }
    lastIndex = match.index + match[0].length
  }

  let tail = expanded.slice(lastIndex)
  let pendingSkeleton: GenerativeUiType | 'card' | 'mermaid' | null = null
  if (props.streaming && tail) {
    const partialUi = tail.match(PARTIAL_UI_BLOCK_REGEX)
    const partialCard = partialUi ? null : tail.match(PARTIAL_CARD_MARKER_REGEX)
    if (partialUi && partialUi.index !== undefined) {
      const kind = partialUi[1].toLowerCase()
      pendingSkeleton = kind === 'mermaid' ? 'mermaid' : (kind.replace(/^ui:/, '') as GenerativeUiType)
      tail = tail.slice(0, partialUi.index)
    } else if (partialCard && partialCard.index !== undefined) {
      pendingSkeleton = 'card'
      tail = tail.slice(0, partialCard.index)
    }
  }

  if (tail.trim() || (!result.length && !pendingSkeleton)) {
    result.push({ kind: 'markdown', html: mdRenderer.render(tail, env) })
  }
  if (pendingSkeleton) {
    result.push({ kind: 'ui-skeleton', uiType: pendingSkeleton })
  }

  return { segments: result, codeBlocks: env.codeBlocks }
})

watch(
  [containerRef, rendered, () => props.streaming],
  ([el]) => {
    void renderMathInContainer(el)
  },
  { flush: 'post' }
)

const writeClipboard = async (text: string) => {
  if (navigator.clipboard?.writeText) {
    await navigator.clipboard.writeText(text)
    return
  }
  const helper = document.createElement('textarea')
  helper.value = text
  helper.setAttribute('readonly', '')
  helper.style.position = 'fixed'
  helper.style.opacity = '0'
  document.body.appendChild(helper)
  helper.select()
  const copied = document.execCommand('copy')
  document.body.removeChild(helper)
  if (!copied) throw new Error('copy command failed')
}

const handleContainerClick = async (event: MouseEvent) => {
  const target = event.target as HTMLElement | null
  const img = target?.closest<HTMLImageElement>('.learning-note__image')
  if (img?.dataset.previewSrc) {
    lightboxImage.value = {
      src: img.dataset.previewSrc,
      alt: img.dataset.previewAlt || ''
    }
    return
  }

  const tableCopyBtn = target?.closest<HTMLButtonElement>('.learning-note__table-copy')
  if (tableCopyBtn) {
    const table = tableCopyBtn.closest('.learning-note__table-card')?.querySelector('table')
    if (!table) return
    const rows = Array.from(table.querySelectorAll('tr')).map((tr) =>
      Array.from(tr.querySelectorAll('th, td'))
        .map((cell) => (cell.textContent || '').replace(/\s+/g, ' ').trim())
        .join('\t')
    )
    const tsv = rows.filter(Boolean).join('\n')
    if (!tsv) return
    try {
      await writeClipboard(tsv)
      tableCopyBtn.classList.add('is-copied')
      tableCopyBtn.textContent = '已复制'
      window.clearTimeout(copiedTimer)
      copiedTimer = window.setTimeout(() => {
        tableCopyBtn.classList.remove('is-copied')
        tableCopyBtn.textContent = '复制表格'
      }, 1600)
    } catch {
      ElMessage.error('复制失败，请手动选中表格复制')
    }
    return
  }

  const button = target?.closest<HTMLButtonElement>('.learning-note__copy')
  if (!button) return
  const index = Number(button.dataset.codeIndex)
  const rawCode = Number.isInteger(index) ? rendered.value.codeBlocks[index] : undefined
  if (rawCode === undefined) return
  try {
    await writeClipboard(rawCode.replace(/\n$/, ''))
    const allButtons = containerRef.value?.querySelectorAll<HTMLButtonElement>('.learning-note__copy')
    allButtons?.forEach((el) => {
      el.classList.remove('is-copied')
      el.textContent = '复制'
      el.setAttribute('aria-label', '复制代码')
    })
    button.classList.add('is-copied')
    button.textContent = '已复制'
    button.setAttribute('aria-label', '代码已复制')
    window.clearTimeout(copiedTimer)
    copiedTimer = window.setTimeout(() => {
      button.classList.remove('is-copied')
      button.textContent = '复制'
      button.setAttribute('aria-label', '复制代码')
    }, 1600)
  } catch {
    ElMessage.error('复制失败，请手动选中代码后复制')
  }
}

onBeforeUnmount(() => window.clearTimeout(copiedTimer))
</script>

<style scoped>
.learning-note {
  --note-ink: #1f1f1f;
  --note-ink-soft: #444746;
  --note-surface-subtle: #f4f7fb;
  --note-surface-head: #f8fafd;
  --note-code-pill-bg: #eef2f7;
  --note-accent: #1a73e8;
  color: var(--note-ink);
  font-size: 15.5px;
  line-height: 1.78;
  letter-spacing: 0.004em;
  overflow-wrap: anywhere;
}
.learning-note :deep(.learning-note__md > :first-child) {
  margin-top: 0;
}
.learning-note :deep(.learning-note__md > :last-child) {
  margin-bottom: 0;
}
.learning-note :deep(.learning-note__heading) {
  margin: 26px 0 11px;
  color: var(--note-ink);
  font-weight: 600;
  line-height: 1.45;
}
.learning-note :deep(h2.learning-note__heading) {
  font-size: 19.5px;
  letter-spacing: -0.015em;
}
.learning-note :deep(h3.learning-note__heading) {
  margin-top: 22px;
  font-size: 17px;
  letter-spacing: -0.01em;
}
.learning-note :deep(h4.learning-note__heading),
.learning-note :deep(h5.learning-note__heading),
.learning-note :deep(h6.learning-note__heading) {
  margin-top: 18px;
  font-size: 15.5px;
}
.learning-note :deep(.learning-note__paragraph) {
  margin: 0 0 15px;
}
.learning-note :deep(.learning-note__list) {
  margin: 10px 0 16px;
  padding-left: 1.5em;
}
.learning-note :deep(.learning-note__list .learning-note__list) {
  margin: 7px 0 7px;
}
.learning-note :deep(.learning-note__list li) {
  padding-left: 4px;
}
.learning-note :deep(.learning-note__list li > .learning-note__paragraph) {
  margin-bottom: 6px;
}
.learning-note :deep(.learning-note__list li > .learning-note__paragraph:last-child) {
  margin-bottom: 0;
}
.learning-note :deep(.learning-note__list li + li) {
  margin-top: 9px;
}
.learning-note :deep(.learning-note__list li::marker) {
  color: var(--muted);
  font-weight: 500;
}
.learning-note :deep(.learning-note__task-box) {
  display: inline-grid;
  place-items: center;
  width: 15px;
  height: 15px;
  margin-right: 6px;
  border: 1.5px solid var(--line-strong);
  border-radius: 4px;
  font-size: 10px;
  vertical-align: -2px;
}
.learning-note :deep(.learning-note__task-box.is-checked) {
  border-color: var(--note-accent);
  background: var(--note-accent);
  color: #fff;
}
.learning-note :deep(strong) {
  font-weight: 600;
}
.learning-note :deep(.learning-note__figure) {
  margin: 16px 0 20px;
  text-align: center;
}
.learning-note :deep(.learning-note__image) {
  display: block;
  max-width: 100%;
  max-height: 420px;
  margin: 0 auto;
  border: 1px solid color-mix(in srgb, var(--line) 80%, transparent);
  border-radius: 14px;
  background: var(--note-surface-subtle);
  cursor: zoom-in;
  object-fit: contain;
}
.learning-note :deep(.learning-note__figcaption) {
  margin-top: 8px;
  color: var(--muted);
  font-size: 12.5px;
}
.learning-note :deep(.learning-note__link) {
  display: inline;
  padding: 1px 6px;
  margin: 0 2px;
  border-radius: 6px;
  background: color-mix(in srgb, var(--note-accent) 9%, var(--panel));
  color: var(--note-accent);
  font-size: 0.93em;
  font-weight: 500;
  text-decoration: none;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}
.learning-note :deep(.learning-note__link:hover) {
  background: color-mix(in srgb, var(--note-accent) 16%, var(--panel));
  text-decoration: underline;
  text-underline-offset: 2px;
}
.learning-note :deep(.learning-note__citation) {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 18px;
  height: 18px;
  margin: 0 2px;
  padding: 0 5px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--note-accent) 11%, var(--bg-secondary));
  color: var(--note-accent);
  font-size: 11px;
  font-weight: 600;
  line-height: 1;
  text-decoration: none;
  vertical-align: middle;
}
.learning-note :deep(.learning-note__citation:hover) {
  background: var(--note-accent);
  color: #ffffff;
}
.learning-note :deep(code) {
  padding: 2px 6px;
  border: 0;
  border-radius: 6px;
  background: var(--note-code-pill-bg);
  color: var(--note-ink);
  font-family: 'JetBrains Mono', 'Cascadia Code', Consolas, 'SFMono-Regular', monospace;
  font-size: 0.875em;
}
.learning-note :deep(.learning-note__code-block) {
  margin: 18px 0 22px;
  border: 0;
  border-radius: 16px;
  background: var(--note-surface-subtle);
  overflow: hidden;
}
.learning-note :deep(.learning-note__code-bar) {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 8px 12px 8px 18px;
  border-bottom: 1px solid color-mix(in srgb, var(--line) 70%, transparent);
  color: var(--muted);
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0.02em;
}
.learning-note :deep(.learning-note__copy) {
  min-height: 28px;
  padding: 3px 11px;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 12px;
  cursor: pointer;
  transition:
    color 0.15s ease,
    background-color 0.15s ease;
}
.learning-note :deep(.learning-note__copy:hover) {
  color: var(--note-ink);
  background: rgb(15 23 42 / 6%);
}
.learning-note :deep(.learning-note__copy.is-copied) {
  color: var(--green);
}
.learning-note :deep(.learning-note__copy:focus-visible) {
  outline: 2px solid var(--note-accent);
  outline-offset: 2px;
}
.learning-note :deep(.learning-note__code) {
  margin: 0;
  padding: 15px 18px;
  overflow-x: auto;
  border: 0;
  border-radius: 0;
  background: transparent;
  font-size: 13.5px;
  line-height: 1.68;
  white-space: pre;
  overflow-wrap: normal;
  tab-size: 4;
}
.learning-note :deep(.learning-note__code code) {
  display: block;
  padding: 0;
  border: 0;
  border-radius: 0;
  background: transparent;
  color: var(--note-ink);
  font-size: inherit;
  line-height: inherit;
}
.learning-note :deep(.learning-note__rule) {
  height: 0;
  margin: 26px 0;
  border: 0;
  border-top: 1px solid color-mix(in srgb, var(--line) 75%, transparent);
}
.learning-note :deep(.learning-note__quote) {
  margin: 16px 0 20px;
  padding: 11px 16px;
  border-left: 3px solid color-mix(in srgb, var(--note-accent) 65%, transparent);
  border-radius: 0 12px 12px 0;
  background: var(--note-surface-subtle);
  color: var(--note-ink-soft);
}
.learning-note :deep(.learning-note__quote--warning) {
  border-left-color: #d97706;
  background: color-mix(in srgb, #d97706 7%, var(--panel));
}
.learning-note :deep(.learning-note__quote--info) {
  border-left-color: var(--note-accent);
  background: color-mix(in srgb, var(--note-accent) 7%, var(--panel));
}
.learning-note :deep(.learning-note__quote--important) {
  border-left-color: #b45309;
  background: color-mix(in srgb, #b45309 7%, var(--panel));
}
.learning-note :deep(.learning-note__quote p) {
  margin: 0;
}
/* 对标 Gemini 网页端：大圆角无竖线现代表格卡片 + 底部轻量复制条 */
.learning-note :deep(.learning-note__table-card) {
  margin: 18px 0 22px;
  border: 1px solid color-mix(in srgb, var(--line) 85%, transparent);
  border-radius: 16px;
  background: var(--panel);
  overflow: hidden;
}
.learning-note :deep(.learning-note__table-wrap) {
  overflow-x: auto;
}
.learning-note :deep(.learning-note__table) {
  width: 100%;
  border-collapse: collapse;
  font-size: 14.5px;
  line-height: 1.65;
}
.learning-note :deep(.learning-note__table th),
.learning-note :deep(.learning-note__table td) {
  padding: 12px 16px;
  border: 0;
  border-bottom: 1px solid color-mix(in srgb, var(--line) 72%, transparent);
  text-align: left;
  vertical-align: top;
}
.learning-note :deep(.learning-note__table th) {
  background: var(--note-surface-head);
  color: var(--note-ink-soft);
  font-size: 13.5px;
  font-weight: 600;
  white-space: nowrap;
}
.learning-note :deep(.learning-note__table tbody tr:last-child td) {
  border-bottom: 0;
}
.learning-note :deep(.learning-note__table tbody tr:hover td) {
  background: color-mix(in srgb, var(--note-surface-subtle) 75%, transparent);
}
.learning-note :deep(.learning-note__table-bar) {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  padding: 6px 10px;
  border-top: 1px solid color-mix(in srgb, var(--line) 65%, transparent);
  background: var(--note-surface-head);
}
.learning-note :deep(.learning-note__table-copy) {
  min-height: 26px;
  padding: 2px 10px;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--muted);
  font: inherit;
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  transition:
    background-color 0.15s ease,
    color 0.15s ease;
}
.learning-note :deep(.learning-note__table-copy:hover) {
  background: rgb(15 23 42 / 6%);
  color: var(--note-ink);
}
.learning-note :deep(.learning-note__table-copy.is-copied) {
  color: var(--green);
}
:global(html[data-theme='dark'] .learning-note) {
  --note-ink: #e3e6eb;
  --note-ink-soft: #b6bec9;
  --note-surface-subtle: #1c2028;
  --note-surface-head: #191d24;
  --note-code-pill-bg: rgb(255 255 255 / 9%);
  --note-accent: #8ab4f8;
}
:global(html[data-theme='dark'] .learning-note .learning-note__copy:hover),
:global(html[data-theme='dark'] .learning-note .learning-note__table-copy:hover) {
  background: rgb(255 255 255 / 8%);
}
.learning-note-lightbox {
  position: fixed;
  inset: 0;
  z-index: 9999;
  display: grid;
  place-items: center;
  padding: 24px;
  background: rgb(15 23 42 / 76%);
  backdrop-filter: blur(4px);
}
.learning-note-lightbox__inner {
  position: relative;
  max-width: min(92vw, 960px);
  max-height: 88vh;
  text-align: center;
}
.learning-note-lightbox__inner img {
  display: block;
  max-width: 100%;
  max-height: 80vh;
  border-radius: 12px;
  box-shadow: 0 20px 50px rgb(0 0 0 / 45%);
}
.learning-note-lightbox__inner p {
  margin: 10px 0 0;
  color: #f8fafc;
  font-size: 13px;
}
.learning-note-lightbox__close {
  position: absolute;
  top: -14px;
  right: -14px;
  width: 32px;
  height: 32px;
  border: 0;
  border-radius: 50%;
  background: #ffffff;
  color: #0f172a;
  font-size: 15px;
  cursor: pointer;
  box-shadow: 0 4px 12px rgb(0 0 0 / 28%);
}
@media (max-width: 640px) {
  .learning-note {
    font-size: 15px;
    line-height: 1.76;
  }
  .learning-note :deep(h2.learning-note__heading) {
    font-size: 18.5px;
  }
  .learning-note :deep(h3.learning-note__heading) {
    font-size: 16.5px;
  }
  .learning-note :deep(.learning-note__code) {
    padding: 13px 14px;
  }
  .learning-note :deep(.learning-note__table th),
  .learning-note :deep(.learning-note__table td) {
    padding: 10px 12px;
    font-size: 13.5px;
  }
}

.learning-note__card-skeleton {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 14px 0 18px;
  padding: 12px 14px 12px 12px;
  border: 1px solid var(--line);
  border-radius: 16px;
  background: var(--panel);
}
.learning-note__skeleton-icon,
.learning-note__skeleton-lines i,
.learning-note__skeleton-pill {
  background: linear-gradient(90deg, var(--bg-secondary) 25%, var(--bg) 50%, var(--bg-secondary) 75%);
  background-size: 200% 100%;
  animation: learning-note-shimmer 1.3s ease-in-out infinite;
}
.learning-note__skeleton-icon {
  flex: none;
  width: 42px;
  height: 42px;
  border-radius: 12px;
}
.learning-note__skeleton-lines {
  display: grid;
  flex: 1;
  min-width: 0;
  gap: 7px;
}
.learning-note__skeleton-lines i {
  display: block;
  height: 12px;
  border-radius: 999px;
}
.learning-note__skeleton-lines i.is-title {
  width: 46%;
}
.learning-note__skeleton-lines i.is-desc {
  width: 82%;
  height: 10px;
}
.learning-note__skeleton-pill {
  flex: none;
  width: 78px;
  height: 36px;
  border-radius: 999px;
}
.learning-note__card-skeleton:not(.is-action) .learning-note__skeleton-pill {
  display: none;
}
@keyframes learning-note-shimmer {
  from {
    background-position: 200% 0;
  }
  to {
    background-position: -200% 0;
  }
}
@media (prefers-reduced-motion: reduce) {
  .learning-note__skeleton-icon,
  .learning-note__skeleton-lines i,
  .learning-note__skeleton-pill {
    animation: none;
  }
}
.learning-note :deep(.learning-note__math--inline) {
  padding-inline: 1px;
}
.learning-note :deep(.learning-note__math--block) {
  display: block;
  margin: 12px 0;
  padding: 10px 8px;
  overflow-x: auto;
  overflow-y: hidden;
  text-align: center;
  -webkit-overflow-scrolling: touch;
}
.learning-note :deep(.learning-note__math--block .katex-display) {
  margin: 0;
}
</style>
