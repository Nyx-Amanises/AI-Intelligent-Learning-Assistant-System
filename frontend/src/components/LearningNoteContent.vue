<template>
  <!-- eslint-disable vue/no-v-html -->
  <div ref="containerRef" class="learning-note" @click="handleContainerClick" v-html="renderedHtml" />
  <!-- eslint-enable vue/no-v-html -->
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue'
import { ElMessage } from 'element-plus'
import MarkdownIt from 'markdown-it'

const props = defineProps<{ text?: string | null }>()

const containerRef = ref<HTMLElement | null>(null)
let codeBlocks: string[] = []
let copiedTimer: number | undefined

const isSafeHttpUrl = (rawUrl: string) => {
  try {
    const parsed = new URL(rawUrl.trim())
    return parsed.protocol === 'http:' || parsed.protocol === 'https:'
  } catch {
    return false
  }
}

const createMarkdownRenderer = () => {
  const md = new MarkdownIt({
    html: false,
    breaks: true,
    linkify: false,
    typographer: false
  })

  md.validateLink = (url: string) => isSafeHttpUrl(url)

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
    tokens[idx].attrJoin('class', 'learning-note__quote')
    return self.renderToken(tokens, idx, options)
  }

  md.renderer.rules.hr = () => '<hr class="learning-note__rule" />'

  md.renderer.rules.table_open = () => '<div class="learning-note__table-wrap"><table class="learning-note__table">'
  md.renderer.rules.table_close = () => '</table></div>'

  md.renderer.rules.link_open = (tokens, idx, options, env, self) => {
    const token = tokens[idx]
    const nextText = tokens[idx + 1]?.type === 'text' ? tokens[idx + 1].content.trim() : ''
    const isCitationNum = /^\[?\d{1,2}\]?$/.test(nextText)
    token.attrSet('target', '_blank')
    token.attrSet('rel', 'noopener noreferrer')
    token.attrJoin('class', isCitationNum ? 'learning-note__citation' : 'learning-note__link')
    return self.renderToken(tokens, idx, options)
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

const renderedHtml = computed(() => {
  const source = props.text || ''
  if (!source) {
    codeBlocks = []
    return ''
  }
  const env: { codeBlocks: string[] } = { codeBlocks: [] }
  const html = mdRenderer.render(source, env)
  codeBlocks = env.codeBlocks
  return html
})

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
  const button = (event.target as HTMLElement | null)?.closest<HTMLButtonElement>('.learning-note__copy')
  if (!button) return
  const index = Number(button.dataset.codeIndex)
  const rawCode = Number.isInteger(index) ? codeBlocks[index] : undefined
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
  color: var(--text);
  font-size: 15px;
  line-height: 1.88;
  overflow-wrap: anywhere;
}
.learning-note :deep(> :first-child) {
  margin-top: 0;
}
.learning-note :deep(> :last-child) {
  margin-bottom: 0;
}
.learning-note :deep(.learning-note__heading) {
  margin: 22px 0 10px;
  color: var(--text);
  font-weight: 650;
  line-height: 1.5;
}
.learning-note :deep(h2.learning-note__heading) {
  font-size: 20px;
  letter-spacing: -0.2px;
}
.learning-note :deep(h3.learning-note__heading) {
  font-size: 17px;
}
.learning-note :deep(h4.learning-note__heading),
.learning-note :deep(h5.learning-note__heading),
.learning-note :deep(h6.learning-note__heading) {
  font-size: 15.5px;
}
.learning-note :deep(.learning-note__paragraph) {
  margin: 0 0 12px;
}
.learning-note :deep(.learning-note__list) {
  margin: 8px 0 14px;
  padding-left: 1.55em;
}
.learning-note :deep(.learning-note__list .learning-note__list) {
  margin: 6px 0 6px;
}
.learning-note :deep(.learning-note__list li) {
  padding-left: 3px;
}
.learning-note :deep(.learning-note__list li > .learning-note__paragraph) {
  margin-bottom: 4px;
}
.learning-note :deep(.learning-note__list li > .learning-note__paragraph:last-child) {
  margin-bottom: 0;
}
.learning-note :deep(.learning-note__list li + li) {
  margin-top: 6px;
}
.learning-note :deep(.learning-note__list li::marker) {
  color: var(--text-secondary);
  font-weight: 600;
}
.learning-note :deep(strong) {
  font-weight: 650;
}
.learning-note :deep(.learning-note__link) {
  display: inline;
  padding: 1px 6px;
  margin: 0 2px;
  border-radius: 6px;
  background: color-mix(in srgb, #4d6bfe 9%, var(--panel));
  color: #365be0;
  font-size: 0.92em;
  font-weight: 500;
  text-decoration: none;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}
.learning-note :deep(.learning-note__link:hover) {
  background: color-mix(in srgb, #4d6bfe 16%, var(--panel));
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
  background: color-mix(in srgb, #4d6bfe 12%, var(--bg-secondary));
  color: #365be0;
  font-size: 11px;
  font-weight: 600;
  line-height: 1;
  text-decoration: none;
  vertical-align: middle;
}
.learning-note :deep(.learning-note__citation:hover) {
  background: #4d6bfe;
  color: #ffffff;
}
:global([data-theme='dark']) .learning-note :deep(.learning-note__link),
:global([data-theme='dark']) .learning-note :deep(.learning-note__citation) {
  color: #9bb4ff;
}
.learning-note :deep(code) {
  padding: 2px 5px;
  border: 1px solid var(--line);
  border-radius: 5px;
  background: var(--bg-secondary);
  color: var(--brand);
  font-family: Consolas, 'SFMono-Regular', monospace;
  font-size: 0.9em;
}
.learning-note :deep(.learning-note__code-block) {
  margin: 16px 0 20px;
  border: 1px solid var(--line);
  border-radius: var(--radius-sm);
  background: var(--bg-secondary);
  overflow: hidden;
}
.learning-note :deep(.learning-note__code-bar) {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 6px 10px 6px 16px;
  border-bottom: 1px solid var(--line);
  color: var(--muted);
  font-size: 12px;
  letter-spacing: 0.02em;
}
.learning-note :deep(.learning-note__copy) {
  min-height: 28px;
  padding: 3px 11px;
  border: 1px solid transparent;
  border-radius: 999px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 12px;
  cursor: pointer;
  transition:
    color 0.15s ease,
    background-color 0.15s ease,
    border-color 0.15s ease;
}
.learning-note :deep(.learning-note__copy:hover) {
  color: var(--brand);
  border-color: var(--line);
  background: var(--panel);
}
.learning-note :deep(.learning-note__copy.is-copied) {
  color: var(--green);
}
.learning-note :deep(.learning-note__copy:focus-visible) {
  outline: 2px solid var(--brand);
  outline-offset: 2px;
}
.learning-note :deep(.learning-note__code) {
  margin: 0;
  padding: 15px 18px;
  overflow-x: auto;
  border: 0;
  border-radius: 0;
  background: transparent;
  white-space: pre;
  overflow-wrap: normal;
  tab-size: 4;
}
.learning-note :deep(.learning-note__code code) {
  padding: 0;
  border: 0;
  border-radius: 0;
  background: transparent;
  color: var(--text);
  line-height: 1.7;
}
.learning-note :deep(.learning-note__rule) {
  height: 0;
  margin: 20px 0;
  border: 0;
  border-top: 1px solid var(--line);
}
.learning-note :deep(.learning-note__quote) {
  margin: 12px 0 16px;
  padding: 8px 16px;
  border-left: 3px solid var(--brand);
  border-radius: 0 var(--radius-sm) var(--radius-sm) 0;
  background: var(--brand-light);
  color: var(--text-secondary);
}
.learning-note :deep(.learning-note__quote p) {
  margin: 0;
}
.learning-note :deep(.learning-note__table-wrap) {
  margin: 12px 0 18px;
  overflow-x: auto;
}
.learning-note :deep(.learning-note__table) {
  width: 100%;
  border-collapse: collapse;
  font-size: 0.94em;
  line-height: 1.6;
}
.learning-note :deep(.learning-note__table th),
.learning-note :deep(.learning-note__table td) {
  padding: 9px 12px;
  border: 1px solid var(--line);
  text-align: left;
  vertical-align: top;
}
.learning-note :deep(.learning-note__table th) {
  background: var(--bg-secondary);
  color: var(--text);
  font-weight: 600;
}
.learning-note :deep(.learning-note__table tbody tr:nth-child(even) td) {
  background: color-mix(in srgb, var(--bg-secondary) 50%, transparent);
}
@media (max-width: 640px) {
  .learning-note {
    font-size: 14px;
  }
  .learning-note :deep(h2.learning-note__heading) {
    font-size: 19px;
  }
  .learning-note :deep(h3.learning-note__heading) {
    font-size: 16px;
  }
  .learning-note :deep(.learning-note__code) {
    padding: 13px;
  }
  .learning-note :deep(.learning-note__table th),
  .learning-note :deep(.learning-note__table td) {
    padding: 7px 9px;
  }
}
</style>
