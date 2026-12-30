import { ref, shallowRef } from 'vue'
import type { NoteContext } from '@/api/modules/note'
export type { NoteContext } from '@/api/modules/note'

interface NoteRequest {
  key: number
  id?: number
  context?: NoteContext
  notebookId?: number
}
const visible = ref(false)
const request = shallowRef<NoteRequest | null>(null)
// 同一窗口只有编辑器持有最新的正文和版本，手动同步不能与其并行发送相同草稿。
const activeDraft = shallowRef<{
  storageKey: string
  save: () => Promise<boolean>
  canReplace: () => boolean
  noteId: () => number | null
  remove: () => Promise<void>
} | null>(null)
const refreshVersion = ref(0)
let sequence = 0

export const useNoteWorkspace = () => ({
  visible,
  request,
  activeDraft,
  refreshVersion,
  openNote(id: number) {
    if (activeDraft.value && !activeDraft.value.canReplace()) return
    request.value = { key: ++sequence, id }
    visible.value = true
  },
  createNote(context: NoteContext = { sourceType: 'GENERAL' }, notebookId?: number) {
    if (activeDraft.value && !activeDraft.value.canReplace()) return
    request.value = { key: ++sequence, context: { ...context }, notebookId }
    visible.value = true
  },
  notifySaved() {
    refreshVersion.value++
  }
})
