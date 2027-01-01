import type { NoteCatalogItem } from '@/api/modules/note'
import { noteDisplayTitle } from '@/utils/noteTitle'

export const NOTEBOOK_COLORS = [
  { value: 'blue', hex: '#4075D6', label: '雾蓝色' },
  { value: 'green', hex: '#228F7A', label: '松绿色' },
  { value: 'orange', hex: '#B96830', label: '暖橙色' },
  { value: 'purple', hex: '#7E65A3', label: '紫藤色' },
  { value: 'pink', hex: '#A5637A', label: '藕粉色' },
  { value: 'gray', hex: '#6B7280', label: '石灰色' }
]

export const notebookColor = (value?: string | null) =>
  NOTEBOOK_COLORS.find((color) => color.value === value) || NOTEBOOK_COLORS[0]!

export const notebookColorStyle = (color?: string | null) => ({ '--notebook-color': notebookColor(color).hex })

export const noteTitle = (note: NoteCatalogItem) => noteDisplayTitle(note.title) || '无标题文档'
