import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useUserStore } from '@/stores/user'
import {
  NOTE_DRAFT_KEY_PREFIX,
  countLocalNoteDrafts,
  initPwa,
  listLocalNoteDrafts,
  refreshPendingDraftCount,
  syncPendingNoteDrafts,
  usePwa
} from '@/composables/usePwa'

const createNoteApiMock = vi.fn()
const updateNoteApiMock = vi.fn()

vi.mock('@/api/modules/note', () => ({
  createNoteApi: (...args: unknown[]) => createNoteApiMock(...args),
  updateNoteApi: (...args: unknown[]) => updateNoteApiMock(...args)
}))

const draft = {
  id: null,
  title: '离线草稿',
  contentJson: JSON.stringify({ type: 'doc', content: [{ type: 'paragraph' }] }),
  contentText: '先记下来，联网同步',
  notebookId: null,
  favorite: false,
  version: 0,
  clientKey: '11111111-1111-4111-8111-111111111111',
  source: { sourceType: 'GENERAL' }
}
const newKey = `${NOTE_DRAFT_KEY_PREFIX}7:new-1`
const editKey = `${NOTE_DRAFT_KEY_PREFIX}7:note-9`
const otherKey = `${NOTE_DRAFT_KEY_PREFIX}70:new-1`
const created = { ...draft, id: 101, version: 1 }
const response = (note: unknown) => ({ data: { data: note } })
const pinia = createPinia()

describe('usePwa local note draft sync', () => {
  beforeEach(() => {
    localStorage.clear()
    setActivePinia(pinia)
    initPwa()
    useUserStore().logout()
    useUserStore().setLogin('token-7', { id: 7 })
    createNoteApiMock.mockReset()
    updateNoteApiMock.mockReset()
    refreshPendingDraftCount()
  })

  it('counts and parses valid personal note drafts while ignoring unrelated or malformed keys', () => {
    localStorage.setItem('other-key', 'value')
    localStorage.setItem(`${NOTE_DRAFT_KEY_PREFIX}7:bad`, '{not-json')
    localStorage.setItem(newKey, JSON.stringify(draft))

    expect(countLocalNoteDrafts()).toBe(1)
    const drafts = listLocalNoteDrafts()
    expect(drafts).toHaveLength(1)
    expect(drafts[0]?.title).toBe('离线草稿')
    expect(drafts[0]?.id).toBeNull()
  })

  it('syncs both new and existing local note drafts and cleans synced keys', async () => {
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

    createNoteApiMock.mockImplementation(async (payload) => response({ ...payload, id: 101, version: 1 }))
    updateNoteApiMock.mockImplementation(async (id, payload) =>
      response({ ...payload, id, clientKey: '33333333-3333-4333-8333-333333333333', version: 5 })
    )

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

  it('只统计和提交当前用户的草稿，切换账号或退出后立即刷新', async () => {
    const user = useUserStore()
    const { pendingDraftCount, lastSyncMessage } = usePwa()
    localStorage.setItem(newKey, JSON.stringify(draft))
    localStorage.setItem(otherKey, JSON.stringify({ ...draft, title: '其他账号' }))
    localStorage.setItem(`${NOTE_DRAFT_KEY_PREFIX}tester:new`, JSON.stringify(draft))
    expect(refreshPendingDraftCount()).toBe(1)
    createNoteApiMock.mockResolvedValue(response(created))
    expect(await syncPendingNoteDrafts()).toEqual({ synced: 1, failed: 0 })
    expect(createNoteApiMock).toHaveBeenCalledTimes(1)
    expect(createNoteApiMock).toHaveBeenCalledWith(expect.objectContaining({ title: draft.title }))
    expect(localStorage.getItem(otherKey)).not.toBeNull()
    expect(lastSyncMessage.value).toContain('已同步')
    expect(pendingDraftCount.value).toBe(0)
    user.setLogin('token-70', { id: 70 })
    expect(lastSyncMessage.value).toBe('')
    expect(pendingDraftCount.value).toBe(1)
    expect(listLocalNoteDrafts()[0].title).toBe('其他账号')
    user.logout()
    expect(pendingDraftCount.value).toBe(0)
    user.setLogin('incomplete', { username: 'tester' })
    expect(await syncPendingNoteDrafts()).toEqual({ synced: 0, failed: 0 })
    expect(createNoteApiMock).toHaveBeenCalledTimes(1)
  })

  it('同步期间有新输入时保留最新快照，不把旧响应计为成功', async () => {
    localStorage.setItem(newKey, JSON.stringify(draft))
    createNoteApiMock.mockResolvedValue(response(created))
    const job = syncPendingNoteDrafts()
    expect(createNoteApiMock).toHaveBeenCalledTimes(1)
    const newer = JSON.stringify({ ...draft, title: '继续输入' })
    localStorage.setItem(newKey, newer)
    expect(await job).toEqual({ synced: 0, failed: 0 })
    expect(localStorage.getItem(newKey)).toBe(newer)
    expect(usePwa().pendingDraftCount.value).toBe(1)
    expect(usePwa().lastSyncMessage.value).toBe('')
  })

  it('遍历到后面的草稿前重新检查快照，不再发送旧内容', async () => {
    localStorage.setItem(newKey, JSON.stringify(draft))
    localStorage.setItem(editKey, JSON.stringify({ ...created, id: 9 }))
    createNoteApiMock.mockResolvedValue(response(created))
    const job = syncPendingNoteDrafts()
    const newer = JSON.stringify({ ...created, id: 9, title: '新标题' })
    localStorage.setItem(editKey, newer)
    expect(await job).toEqual({ synced: 1, failed: 0 })
    expect(updateNoteApiMock).not.toHaveBeenCalled()
    expect(localStorage.getItem(editKey)).toBe(newer)
  })

  it.each(['切换账号', '退出后重新登录', '同令牌变更资料编号'])(
    '%s时终止旧同步，不补写、不清理、不继续发请求',
    async (change) => {
      const user = useUserStore()
      localStorage.setItem(newKey, JSON.stringify(draft))
      localStorage.setItem(editKey, JSON.stringify({ ...created, id: 9 }))
      createNoteApiMock.mockResolvedValue(response({ ...created, title: '初稿' }))
      const job = syncPendingNoteDrafts()
      if (change === '切换账号') user.setLogin('token-70', { id: 70 })
      else if (change === '同令牌变更资料编号') user.setProfile({ id: 70 })
      else {
        user.logout()
        user.setLogin('token-7', { id: 7 })
      }
      expect(await job).toEqual({ synced: 0, failed: 0 })
      expect(createNoteApiMock).toHaveBeenCalledTimes(1)
      expect(updateNoteApiMock).not.toHaveBeenCalled()
      expect(localStorage.getItem(newKey)).toBe(JSON.stringify(draft))
      expect(localStorage.getItem(editKey)).not.toBeNull()
      expect(usePwa().lastSyncMessage.value).toBe('')
    }
  )

  it('幂等创建返回旧首版时只补写一次，确认后再删除', async () => {
    localStorage.setItem(newKey, JSON.stringify(draft))
    createNoteApiMock.mockResolvedValue(response({ ...created, title: '初稿' }))
    updateNoteApiMock.mockResolvedValue(response({ ...created, version: 2 }))
    expect(await syncPendingNoteDrafts()).toEqual({ synced: 1, failed: 0 })
    expect(updateNoteApiMock).toHaveBeenCalledTimes(1)
    expect(updateNoteApiMock).toHaveBeenCalledWith(101, expect.objectContaining({ title: draft.title, version: 1 }))
    expect(localStorage.getItem(newKey)).toBeNull()
  })

  it.each([{ id: 101 }, { ...created, clientKey: 'different' }, { ...created, version: 2, title: '其他窗口' }])(
    '不能确认创建结果时保留草稿且不覆盖已有笔记',
    async (saved) => {
      localStorage.setItem(newKey, JSON.stringify(draft))
      createNoteApiMock.mockResolvedValue(response(saved))
      expect(await syncPendingNoteDrafts()).toEqual({ synced: 0, failed: 1 })
      expect(updateNoteApiMock).not.toHaveBeenCalled()
      expect(localStorage.getItem(newKey)).toBe(JSON.stringify(draft))
    }
  )

  it('补写返回的字段不匹配时不清草稿、不循环重试', async () => {
    localStorage.setItem(newKey, JSON.stringify(draft))
    createNoteApiMock.mockResolvedValue(response({ ...created, title: '初稿' }))
    updateNoteApiMock.mockResolvedValue(response({ ...created, version: 2, favorite: true }))
    expect(await syncPendingNoteDrafts()).toEqual({ synced: 0, failed: 1 })
    expect(updateNoteApiMock).toHaveBeenCalledTimes(1)
    expect(localStorage.getItem(newKey)).toBe(JSON.stringify(draft))
  })

  it('允许服务器将空白标题规范化为未命名笔记', async () => {
    localStorage.setItem(newKey, JSON.stringify({ ...draft, title: '  ' }))
    createNoteApiMock.mockResolvedValue(response({ ...created, title: '未命名笔记' }))
    expect(await syncPendingNoteDrafts()).toEqual({ synced: 1, failed: 0 })
    expect(updateNoteApiMock).not.toHaveBeenCalled()
    expect(localStorage.getItem(newKey)).toBeNull()
  })
})
