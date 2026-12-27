import { createNoteApi, updateNoteApi, type NoteContext, type PersonalNote } from '@/api/modules/note'
import { useUserStore } from '@/stores/user'

export const NOTE_DRAFT_KEY_PREFIX = 'personal-note-draft:'

type NoteFields = Pick<PersonalNote, 'title' | 'contentJson' | 'contentText' | 'notebookId' | 'favorite'>
export interface NoteDraft extends NoteFields {
  id: number | null
  clientKey: string
  version: number
  source: NoteContext
}

export function currentDraftPrefix() {
  const user = useUserStore()
  const id = user.profile?.id
  return user.token && id && Number.isSafeInteger(id) && id > 0 ? `${NOTE_DRAFT_KEY_PREFIX}${id}:` : null
}

export function parseNoteDraft(raw: string): NoteDraft {
  const draft = JSON.parse(raw) as NoteDraft
  if (
    typeof draft.title !== 'string' ||
    typeof draft.contentJson !== 'string' ||
    typeof draft.contentText !== 'string' ||
    typeof draft.favorite !== 'boolean' ||
    typeof draft.clientKey !== 'string' ||
    !draft.clientKey ||
    !(draft.notebookId === null || Number.isSafeInteger(draft.notebookId)) ||
    !Number.isSafeInteger(draft.version) ||
    (draft.id === null ? draft.version !== 0 : !Number.isSafeInteger(draft.id) || draft.id <= 0 || draft.version <= 0)
  )
    throw new Error('本机草稿格式错误')
  return { ...draft, source: draft.source ?? { sourceType: 'GENERAL' } }
}

function noteFields(value: NoteFields): NoteFields {
  return {
    title: value.title.trim(),
    contentJson: value.contentJson,
    contentText: value.contentText,
    notebookId: value.notebookId || null,
    favorite: value.favorite
  }
}

export const fieldsFingerprint = (value: NoteFields) => JSON.stringify(noteFields(value))

// 与 PersonalNoteServiceImpl 的空白标题规则一致，编辑中的空白新笔记仍然保留空标题。
export function matchesSavedFields(note: PersonalNote, submitted: NoteFields) {
  return fieldsFingerprint(note) === fieldsFingerprint({ ...submitted, title: submitted.title.trim() || '未命名笔记' })
}

function checkSaveResponse(note: PersonalNote, clientKey: string) {
  if (
    !Number.isSafeInteger(note?.id) ||
    note.id <= 0 ||
    !Number.isSafeInteger(note.version) ||
    note.version <= 0 ||
    note.clientKey?.toLowerCase() !== clientKey.toLowerCase() ||
    typeof note.title !== 'string' ||
    typeof note.contentJson !== 'string' ||
    typeof note.contentText !== 'string' ||
    typeof note.favorite !== 'boolean' ||
    !(note.notebookId === null || Number.isSafeInteger(note.notebookId))
  )
    throw new Error('未能确认笔记版本，请重试或另存一份')
}

/** POST 按 clientKey 返回首次创建的记录。只有首版能补写一次，后续版本交给用户处理冲突。 */
export async function saveNoteDraft(draft: NoteDraft, isCurrent: () => boolean): Promise<PersonalNote> {
  const fields = noteFields(draft)
  let { id, version } = draft
  const { clientKey, source } = draft
  if (!isCurrent()) throw new Error('草稿已更新，请重新确认')
  if (id === null) {
    const { sourceType, sourceId, practiceSessionId, pageNumber, sourceTitle, sourceExcerpt } = source
    const { data } = await createNoteApi({
      ...fields,
      clientKey,
      sourceType,
      sourceId,
      practiceSessionId,
      pageNumber,
      sourceTitle,
      sourceExcerpt
    })
    const created = data.data
    checkSaveResponse(created, clientKey)
    if (matchesSavedFields(created, fields)) return created
    if (created.version !== 1 || !isCurrent()) throw new Error('笔记已更新，请检查版本或另存一份')
    id = created.id
    version = created.version
  }

  const { data } = await updateNoteApi(id, { ...fields, version })
  const saved = data.data
  checkSaveResponse(saved, clientKey)
  if (saved.id !== id || saved.version !== version + 1 || !matchesSavedFields(saved, fields)) {
    throw new Error('服务器返回的版本或内容与本次提交不一致，请重试或另存一份')
  }
  return saved
}
