import { Node, NodeViewWrapper, VueNodeViewRenderer, nodeViewProps } from '@tiptap/vue-3'
import { defineComponent, h } from 'vue'
import MermaidBlock from '@/components/assistant/MermaidBlock.vue'
import { renderMathInContainer } from '@/utils/markdownMath'
import { readableFormula } from '@/utils/noteTitle'

/** 公式保留 TeX 以便导出，复制纯文本或搜索时使用可读表示。 */
export const NoteFormula = Node.create({
  name: 'formula',
  group: 'inline',
  inline: true,
  atom: true,
  addAttributes() {
    return { tex: { default: '' }, display: { default: false } }
  },
  renderText({ node }) {
    return readableFormula(node.attrs.tex)
  },
  renderHTML({ node }) {
    return ['span', readableFormula(node.attrs.tex)]
  },
  addNodeView() {
    return ({ node }) => {
      const dom = document.createElement('span')
      const math = document.createElement('span')
      dom.className = node.attrs.display ? 'note-formula note-formula--block' : 'note-formula'
      math.className = 'learning-note__math'
      math.dataset.math = node.attrs.tex
      math.dataset.display = node.attrs.display ? '1' : '0'
      math.textContent = readableFormula(node.attrs.tex)
      dom.appendChild(math)
      void renderMathInContainer(dom)
      return { dom, ignoreMutation: () => true }
    }
  }
})

const DiagramView = defineComponent({
  props: nodeViewProps,
  setup(props) {
    return () => h(NodeViewWrapper, { contenteditable: 'false' }, () =>
      h(MermaidBlock, { code: props.node.attrs.code }))
  }
})

export const NoteDiagram = Node.create({
  name: 'diagram',
  group: 'block',
  atom: true,
  addAttributes() {
    return { code: { default: '' } }
  },
  renderText: () => '流程图',
  renderHTML: () => ['div', '流程图'],
  addNodeView: () => VueNodeViewRenderer(DiagramView)
})
