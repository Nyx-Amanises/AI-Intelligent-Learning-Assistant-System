import { beforeEach, describe, expect, it, vi } from 'vitest'
import {
  NOTE_DRAFT_KEY_PREFIX,
  countLocalNoteDrafts,
  listLocalNoteDrafts,
  refreshPendingDraftCount,
  syncPendingNoteDrafts
} from '@/composables/usePwa'

const createNoteApiMock = vi.fn()
const updateNoteApiMock = vi.fn()

vi.mock('@/api/modules/note', () => ({
  createNoteApi: (...args: unknown[]) => createNoteApiMock(...args),
  updateNoteApi: (...args: unknown[]) => updateNoteApiMock(...args)
}))

describe('usePwa local note draft sync', () => {
  beforeEach(() => {
    localStorage.clear()
    createNoteApiMock.mockReset()
    updateNoteApiMock.mockReset()
    refreshPendingDraftCount()
  })

  it('counts and parses valid personal note drafts while ignoring unrelated or malformed keys', () => {
    localStorage.setItem('other-key', 'value')
    localStorage.setItem(`${NOTE_DRAFT_KEY_PREFIX}user:bad`, '{not-json')
    localStorage.setItem(
      `${NOTE_DRAFT_KEY_PREFIX}user:new`,
      JSON.stringify({
        id: null,
        title: '离线草稿',
        contentJson: JSON.stringify({ type: 'doc', content: [{ type: 'paragraph' }] }),
        contentText: '先记下来，联网同步',
        notebookId: null,
        favorite: false,
        version: 0,
        clientKey: '11111111-1111-4111-8111-111111111111',
        source: { sourceType: 'GENERAL' }
      })
    )

    expect(countLocalNoteDrafts()).toBe(1)
    const drafts = listLocalNoteDrafts()
    expect(drafts).toHaveLength(1)
    expect(drafts[0]?.title).toBe('离线草稿')
    expect(drafts[0]?.id).toBeNull()
  })

  it('syncs both new and existing local note drafts and cleans synced keys', async () => {
    const newKey = `${NOTE_DRAFT_KEY_PREFIX}user:new-1`
    const editKey = `${NOTE_DRAFT_KEY_PREFIX}user:note:9`
    localStorage.setItem(
      newKey,
      JSON.stringify({
        id: null,
        title: '新建离线笔记',
        contentJson: JSON.stringify({ type: 'doc', content: [] }),
        contentText: '正文1',
        notebookId: null,
        favorite: false,
        version: 0,
        clientKey: '22222222-2222-4222-8222-222222222222',
        source: { sourceType: 'GENERAL' }
      })
    )
    localStorage.setItem(
      editKey,
      JSON.stringify({
        id: 9,
        title: '已存在笔记修改',
        contentJson: JSON.stringify({ type: 'doc', content: [] }),
        contentText: '正文2',
        notebookId: 3,
        favorite: true,
        version: 4,
        clientKey: '33333333-3333-4333-8333-333333333333',
        source: { sourceType: 'GENERAL' }
      })
    )

    createNoteApiMock.mockResolvedValue({ data: { data: { id: 101 } } })
    updateNoteApiMock.mockResolvedValue({ data: { data: { id: 9 } } })

    const outcome = await syncPendingNoteDrafts()
    expect(outcome).toEqual({ synced: 2, failed: 0 })
    expect(createNoteApiMock).toHaveBeenCalledTimes(1)
    expect(updateNoteApiMock).toHaveBeenCalledTimes(1)
    expect(updateNoteApiMock).toHaveBeenCalledWith(
      9,
      expect.objectContaining({ title: '已存在笔记修改', version: 4, notebookId: 3, favorite: true })
    )
    expect(countLocalNoteDrafts()).toBe(0)
  })
})
