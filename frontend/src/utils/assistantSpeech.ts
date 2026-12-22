import { stripInlineCardMarkers } from '@/utils/assistantInlineCards'

const VALID_SPEAKABLE_FALLBACK_MAX = 6000

/**
 * 将助手 Markdown 回复清洗为适合 TTS 朗读的纯文本：
 * - 移除 `ui:*` / `mermaid` 交互代码块、内联卡片标记与代码块围栏；
 * - 去掉常见 Markdown 语法符号（保留标题/链接/列表可读正文）。
 */
export const toSpeakableText = (raw?: string | null): string => {
  if (!raw) return ''
  let text = stripInlineCardMarkers(raw)
  // 去掉 ui:*、mermaid 与纯代码围栏块，避免朗读一堆 JSON 或符号
  text = text.replace(/```(?:ui:[a-z0-9_-]+|mermaid)[\s\S]*?```/gi, ' ')
  text = text.replace(/```[^\n]*\n[\s\S]*?```/g, ' 代码段已省略。 ')
  // 去掉块级与行内公式符号，保留可读提示或简洁表达
  text = text.replace(/\$\$[\s\S]*?\$\$/g, ' 数学公式。 ')
  text = text.replace(/`([^`]+)`/g, '$1')
  // 链接保留文字
  text = text.replace(/\[([^\]]+)\]\([^)]+\)/g, '$1')
  // 去掉 HTML 标签与引用标记
  text = text.replace(/<[^>]+>/g, ' ')
  text = text.replace(/^#{1,6}\s+/gm, '')
  text = text.replace(/^\s*>\s?/gm, '')
  text = text.replace(/^\s*[-*+]\s+/gm, '')
  text = text.replace(/[*_~]+/g, '')
  text = text.replace(/\|/g, ' ')
  text = text.replace(/\s+/g, ' ').trim()
  return text.length <= VALID_SPEAKABLE_FALLBACK_MAX ? text : text.slice(0, VALID_SPEAKABLE_FALLBACK_MAX)
}

export const isTtsSupported = (): boolean =>
  typeof window !== 'undefined' && 'speechSynthesis' in window && typeof window.SpeechSynthesisUtterance !== 'undefined'

let activeStopCallback: (() => void) | null = null

export const registerActiveTtsStop = (stop: () => void) => {
  if (activeStopCallback && activeStopCallback !== stop) {
    activeStopCallback()
  }
  activeStopCallback = stop
}

export const clearActiveTtsStop = (stop: () => void) => {
  if (activeStopCallback === stop) {
    activeStopCallback = null
  }
}

export const pickPreferredChineseVoice = (voices: SpeechSynthesisVoice[]): SpeechSynthesisVoice | undefined => {
  if (!voices.length) return undefined
  return (
    voices.find((v) => /^zh[-_]CN$/i.test(v.lang) && v.localService) ||
    voices.find((v) => /^zh[-_]CN$/i.test(v.lang)) ||
    voices.find((v) => /^zh/i.test(v.lang))
  )
}
