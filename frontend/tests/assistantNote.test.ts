import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { Editor, EditorContent } from '@tiptap/vue-3'
import StarterKit from '@tiptap/starter-kit'
import type { PersonalNote } from '@/api/modules/note'
import AssistantMessageTurn from '@/components/assistant/AssistantMessageTurn.vue'
import { NoteDiagram, NoteFormula } from '@/components/notes/noteRichExtensions'
import { assistantNoteFields, legacyAssistantNote } from '@/utils/assistantNote'
import { noteDisplayTitle } from '@/utils/noteTitle'
import { noteDocumentMarkdown, readNoteDocument } from '@/utils/noteDocument'

const mock = vi.hoisted(() => ({ create: vi.fn(), success: vi.fn() }))
vi.mock('@/api/modules/note', () => ({ createNoteApi: mock.create }))
vi.mock('element-plus', () => ({ ElMessage: { success: mock.success, error: vi.fn() } }))
vi.mock('mermaid', () => ({
  default: { initialize: vi.fn(), render: vi.fn().mockResolvedValue({ svg: '<svg class="test-mermaid"></svg>' }) }
}))

const source = [
  '# 一、三句话理解 $O(n\\log n)$',
  '复杂度是 **规模** 和 `n` 的函数。',
  '',
  '- 先拆分',
  '- 再合并',
  '',
  '```mermaid', 'graph TD', 'A[拆分]-->B[合并]', '```',
  '```ui:quiz', JSON.stringify({
    question: '归并排序的时间复杂度？',
    options: ['$O(1)$', '$O(n\\log n)$'], answerIndex: 1, explanation: '**分治** 思想'
  }), '```',
  '```ui:action', '{"title":"内部动作","payload":{"action":"checkin"}}', '```',
  '[[card:resources]]'
].join('\n')

describe('助手回复写入个人笔记', () => {
  it('写入时保留编辑器支持的富文本、LaTeX、Mermaid，小测转为普通问答，标题和检索文本无源码', async () => {
    mock.create.mockResolvedValue({ data: { data: { id: 7 } } })
    const wrapper = mount(AssistantMessageTurn, {
      props: {
        message: { id: 10, role: 'ASSISTANT', contentText: source }, streaming: false, toolCalls: [],
        memories: [], clarificationAnswered: false, busy: false
      },
      global: { stubs: { LearningNoteContent: true, RouterLink: true } }
    })
    await wrapper.get('[aria-label="写入个人笔记"]').trigger('click')
    await flushPromises()
    const payload = mock.create.mock.calls[0][0]
    expect(payload.title).toBe('一、三句话理解 O(n log n)')
    expect(payload.contentText).toContain('归并排序的时间复杂度？')
    expect(payload.contentText).toContain('B. O(n log n)')
    expect(payload.contentText).toContain('参考答案 B')
    expect(payload.contentText).not.toMatch(/```|\$|\\log|ui:|graph TD|内部动作|\[\[card|\*\*/)
    const doc = readNoteDocument(payload.contentJson)
    expect(doc.content?.map(n => n.type)).toEqual(expect.arrayContaining(['heading', 'bulletList', 'diagram']))
    const markdown = noteDocumentMarkdown(doc)
    expect(markdown).toContain('**规模**')
    expect(markdown).toContain('`n`')
    expect(markdown).toContain('$O(n\\log n)$')
    expect(markdown).toContain('```mermaid\ngraph TD')
    expect(markdown).not.toMatch(/ui:|answerIndex|内部动作/)
    expect(mock.success).toHaveBeenCalledOnce()
    wrapper.unmount()
    // happy-dom 默认不提供标准文档模式，显式模拟入口 index.html 的 <!doctype html>。
    Object.defineProperty(document, 'compatMode', { configurable: true, value: 'CSS1Compat' })
    const editor = new Editor({ extensions: [StarterKit, NoteDiagram, NoteFormula], content: doc })
    const rendered = mount(EditorContent, { props: { editor } })
    try {
      await vi.waitFor(() => expect(rendered.find('.test-mermaid').exists()).toBe(true), { timeout: 3000 })
      await vi.waitFor(() => expect(rendered.find('.note-formula .katex').exists()).toBe(true), { timeout: 3000 })
      editor.state.doc.check()
      expect(editor.getText()).toContain('一、三句话理解 O(n log n)')
      expect(editor.getText()).toContain('流程图')
      expect(editor.getText()).not.toContain('graph TD')
      expect(editor.view.dom.querySelector('.note-formula')).toBeTruthy()
      expect(editor.getJSON().content?.find(n => n.type === 'diagram')?.attrs?.code).toContain('A[拆分]')
    } finally {
      rendered.unmount()
      editor.destroy()
      Reflect.deleteProperty(document, 'compatMode')
    }
  })

  it('旧版自动生成的逐行文档只做兼容展示，标题、侧栏和搜索使用可读文本，手改过的内容不替换', () => {
    const title = '一、三句话理解 $O(n\\log n)$'
    const contentText = '# ' + title + '\n**原文**'
    const contentJson = JSON.stringify({ type: 'doc', content: [
      { type: 'heading', attrs: { level: 1 }, content: [{ type: 'text', text: title }] },
      { type: 'paragraph', content: [{ type: 'text', text: '**原文**' }] }
    ] })
    const old = { title, contentJson, contentText, sourceType: 'GENERAL' } as PersonalNote
    expect(noteDisplayTitle(title)).toBe('一、三句话理解 O(n log n)')
    expect(noteDisplayTitle('预算 $5 和 $10')).toBe('预算 $5 和 $10')
    expect(legacyAssistantNote(old)?.title).toBe(noteDisplayTitle(title))
    expect(legacyAssistantNote({ ...old, title: '我的标题' })).toBeNull()
    expect(legacyAssistantNote({ ...old, contentJson: contentJson.replace('原文', '已编辑') })).toBeNull()
    expect(old.contentJson).toBe(contentJson)
  })

  it('无效卡片、未闭合的交互块、空动作不会泄漏 JSON 或产生空白笔记', () => {
    expect(assistantNoteFields('```ui:quiz\n{broken:1213}\n```')).toBeNull()
    const fields = assistantNoteFields('普通正文\n```ui:steps\n{"steps":[{"title":"动手","detail":"试算"}]}\n```\n```ui:quiz\n{"options":')
    expect(fields?.contentText).toBe('普通正文\n动手 · 试算')
    expect(fields?.contentJson).not.toContain('options')
  })

  it('不注入外部图片或 HTML，保留正常代码、表格文字、引用和公式', () => {
    const raw = [
      '> 查看 <script>alert(1)</script> 和 ![图片](https://example.test/a.jpg)',
      '', '| 变量 | 含义 |', '|---|---|', '| n | 大小 |', '',
      '```ts', 'console.log(1)', '```', '', '$$\\frac{a}{b}$$'
    ].join('\n')
    const fields = assistantNoteFields(raw)!
    expect(fields.contentText).toContain('n  |  大小')
    expect(fields.contentText).toContain('(a)/(b)')
    expect(fields.contentJson).not.toMatch(/example\.test|"type":"image"/)
    expect(fields.contentJson).toContain('"type":"blockquote"')
    expect(fields.contentJson).toContain('"type":"codeBlock"')
  })
})
