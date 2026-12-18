import { createPinia, setActivePinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { emptyNoteDocument, noteDocumentMarkdown, noteSourceRoute, readNoteDocument } from '@/utils/noteDocument'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'
import { useUserStore } from '@/stores/user'
import NoteEditorDrawer from '@/components/notes/NoteEditorDrawer.vue'
import type { PersonalNote } from '@/api/modules/note'

const {
  mockGetNoteApi,
  mockCreateNoteApi,
  mockUpdateNoteApi,
  mockGetNotebooksApi,
  mockUploadNoteImageApi,
  mockRouterPush,
  mockElMessage
} = vi.hoisted(() => ({
  mockGetNoteApi: vi.fn(),
  mockCreateNoteApi: vi.fn(),
  mockUpdateNoteApi: vi.fn(),
  mockGetNotebooksApi: vi.fn(),
  mockUploadNoteImageApi: vi.fn(),
  mockRouterPush: vi.fn(),
  mockElMessage: {
    warning: vi.fn(),
    error: vi.fn(),
    info: vi.fn(),
    success: vi.fn()
  }
}))

vi.mock('vue-router', async (importOriginal) => {
  const actual = await importOriginal<typeof import('vue-router')>()
  return {
    ...actual,
    useRoute: () => ({ path: '/notes', query: {} }),
    useRouter: () => ({ push: mockRouterPush })
  }
})

vi.mock('element-plus', () => ({
  ElMessage: mockElMessage
}))

vi.mock('@/api/modules/note', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/modules/note')>()
  return {
    ...actual,
    getNoteApi: (...args: unknown[]) => mockGetNoteApi(...args),
    getNotesApi: () => Promise.resolve({ data: { data: { records: [], total: 0, current: 1, size: 50, pages: 0 } } }),
    createNoteApi: (...args: unknown[]) => mockCreateNoteApi(...args),
    updateNoteApi: (...args: unknown[]) => mockUpdateNoteApi(...args),
    getNotebooksApi: (...args: unknown[]) => mockGetNotebooksApi(...args),
    uploadNoteImageApi: (...args: unknown[]) => mockUploadNoteImageApi(...args)
  }
})

const buildDocJson = (text: string) =>
  JSON.stringify({
    type: 'doc',
    content: [{ type: 'paragraph', content: [{ type: 'text', text }] }]
  })

const buildServerNote = (overrides: Partial<PersonalNote> = {}): PersonalNote => ({
  id: 42,
  clientKey: 'client-key-42',
  title: '服务端原标题',
  contentJson: buildDocJson('服务端正文'),
  contentText: '服务端正文',
  notebookId: null,
  favorite: false,
  version: 3,
  sourceType: 'GENERAL',
  createdAt: '2026-11-01T10:00:00',
  updatedAt: '2026-11-01T10:00:00',
  ...overrides
})

const mountNoteDrawer = () =>
  mount(NoteEditorDrawer, {
    global: {
      stubs: {
        NotePanelShell: {
          props: ['modelValue', 'compact', 'beforeClose'],
          template: '<div class="note-shell-stub"><slot name="header" /><slot /><slot name="footer" /></div>'
        },
        AppIcon: true,
        MobileIcon: true,
        EditorContent: true
      }
    }
  })

describe('笔记文档校验与本地草稿恢复', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    const userStore = useUserStore()
    userStore.setLogin('token-user-7', { id: 7, username: 'tester', nickname: '测试用户' })

    const workspace = useNoteWorkspace()
    workspace.visible.value = false
    workspace.request.value = null

    mockGetNotebooksApi.mockResolvedValue({ data: { data: [] } })
    mockGetNoteApi.mockReset()
    mockCreateNoteApi.mockReset()
    mockUpdateNoteApi.mockReset()
    mockElMessage.warning.mockReset()
    mockElMessage.error.mockReset()
  })

  it('手动保存立即提交，收起后可继续同一笔记，关闭才结束编辑', async () => {
    vi.useFakeTimers()
    mockGetNoteApi.mockResolvedValue({ data: { data: buildServerNote() } })
    mockUpdateNoteApi.mockImplementation((_id, payload) =>
      Promise.resolve({ data: { data: buildServerNote({ ...payload, version: 4 }) } })
    )
    const workspace = useNoteWorkspace()
    workspace.openNote(42)
    const wrapper = mountNoteDrawer()
    await flushPromises()
    await wrapper.find('input.note-title-input').setValue('手动保存的标题')
    await wrapper.find('[aria-label="保存笔记"]').trigger('click')
    await flushPromises()
    expect(mockUpdateNoteApi).toHaveBeenCalledTimes(1)
    expect(mockUpdateNoteApi).toHaveBeenCalledWith(42, expect.objectContaining({ title: '手动保存的标题' }))
    await vi.advanceTimersByTimeAsync(1000)
    expect(mockUpdateNoteApi).toHaveBeenCalledTimes(1)

    await wrapper.find('[aria-label="收起笔记"]').trigger('click')
    await flushPromises()
    expect(workspace.visible.value).toBe(false)
    expect(workspace.request.value?.id).toBe(42)
    const resume = document.querySelector<HTMLButtonElement>('[aria-label="继续编辑笔记"]')
    expect(resume).not.toBeNull()
    resume!.click()
    await flushPromises()
    expect(workspace.visible.value).toBe(true)
    expect(wrapper.find<HTMLInputElement>('input.note-title-input').element.value).toBe('手动保存的标题')
    expect(mockGetNoteApi).toHaveBeenCalledTimes(1)

    await wrapper.find('[aria-label="关闭笔记"]').trigger('click')
    await flushPromises()
    expect(workspace.visible.value).toBe(false)
    expect(workspace.request.value).toBeNull()
    expect(document.querySelector('[aria-label="继续编辑笔记"]')).toBeNull()
    wrapper.unmount()
  })

  it('关闭时保存失败保持编辑器打开并保留草稿', async () => {
    mockGetNoteApi.mockResolvedValue({ data: { data: buildServerNote() } })
    mockUpdateNoteApi.mockRejectedValue(new Error('网络暂时不可用'))
    const workspace = useNoteWorkspace()
    workspace.openNote(42)
    const wrapper = mountNoteDrawer()
    await flushPromises()
    await wrapper.find('input.note-title-input').setValue('不能丢失的修改')
    await wrapper.find('[aria-label="关闭笔记"]').trigger('click')
    await flushPromises()
    expect(workspace.visible.value).toBe(true)
    expect(workspace.request.value?.id).toBe(42)
    expect(wrapper.text()).toContain('网络暂时不可用')
    expect(JSON.parse(localStorage.getItem('personal-note-draft:7:note-42')!).title).toBe('不能丢失的修改')
    wrapper.unmount()
  })

  it('readNoteDocument 应拒绝非法节点和危险图片地址并保留合法内容', () => {
    const valid = readNoteDocument(buildDocJson('线性代数特征值'))
    expect(valid.type).toBe('doc')

    expect(() =>
      readNoteDocument(JSON.stringify({ type: 'doc', content: [{ type: 'script', text: 'alert(1)' }] }))
    ).toThrow('笔记内容格式无法读取')

    expect(() =>
      readNoteDocument(
        JSON.stringify({
          type: 'doc',
          content: [{ type: 'image', attrs: { src: 'javascript:alert(1)' } }]
        })
      )
    ).toThrow('笔记图片地址无效')

    expect(noteSourceRoute({ sourceType: 'QUESTION', sourceId: 9, practiceSessionId: 55 })).toEqual({
      path: '/practice',
      query: { sessionId: 55 },
      hash: '#question-9'
    })

    const md = noteDocumentMarkdown({
      type: 'doc',
      content: [
        { type: 'heading', attrs: { level: 2 }, content: [{ type: 'text', text: '复习重点' }] },
        {
          type: 'taskList',
          content: [
            {
              type: 'taskItem',
              attrs: { checked: true },
              content: [{ type: 'paragraph', content: [{ type: 'text', text: '推导泰勒公式' }] }]
            }
          ]
        }
      ]
    })
    expect(md).toContain('## 复习重点')
    expect(md).toContain('- [x] 推导泰勒公式')
  })

  it('打开已有笔记时，若本地存在同版本未保存草稿应优先恢复并自动触发保存', async () => {
    vi.useFakeTimers()
    const draftKey = 'personal-note-draft:7:note-42'
    const draftContentJson = buildDocJson('断网前刚写完的草稿内容')
    window.localStorage.setItem(
      draftKey,
      JSON.stringify({
        id: 42,
        title: '本地未同步标题',
        contentJson: draftContentJson,
        contentText: '断网前刚写完的草稿内容',
        notebookId: null,
        favorite: true,
        version: 3,
        clientKey: 'client-key-42',
        source: { sourceType: 'GENERAL' }
      })
    )

    mockGetNoteApi.mockResolvedValue({ data: { data: buildServerNote({ version: 3 }) } })
    mockUpdateNoteApi.mockResolvedValue({
      data: {
        data: buildServerNote({
          title: '本地未同步标题',
          contentJson: draftContentJson,
          contentText: '断网前刚写完的草稿内容',
          favorite: true,
          version: 4
        })
      }
    })

    const workspace = useNoteWorkspace()
    workspace.openNote(42)
    const wrapper = mountNoteDrawer()
    await flushPromises()

    const titleInput = wrapper.find<HTMLInputElement>('input.note-title-input')
    expect(titleInput.element.value).toBe('本地未同步标题')
    expect(wrapper.find('.note-save-state').text()).toBe('已恢复草稿')

    // 700ms 防抖后自动补发更新请求，并在保存成功后清理本地草稿
    await vi.advanceTimersByTimeAsync(750)
    await flushPromises()

    expect(mockUpdateNoteApi).toHaveBeenCalledTimes(1)
    expect(mockUpdateNoteApi).toHaveBeenCalledWith(
      42,
      expect.objectContaining({
        title: '本地未同步标题',
        contentText: '断网前刚写完的草稿内容',
        version: 3
      })
    )
    expect(window.localStorage.getItem(draftKey)).toBeNull()
    expect(wrapper.find('.note-save-state').text()).toBe('已保存')
    wrapper.unmount()
  })

  it('当服务端版本已领先于本机草稿时应进入版本冲突保护，不自动覆盖，支持另存一份', async () => {
    vi.useFakeTimers()
    const draftKey = 'personal-note-draft:7:note-42'
    const draftJson = buildDocJson('本地冲突草稿')
    window.localStorage.setItem(
      draftKey,
      JSON.stringify({
        id: 42,
        title: '我的草稿标题',
        contentJson: draftJson,
        contentText: '本地冲突草稿',
        notebookId: null,
        favorite: false,
        version: 3,
        clientKey: 'client-key-42',
        source: { sourceType: 'GENERAL' }
      })
    )

    mockGetNoteApi.mockResolvedValue({
      data: { data: buildServerNote({ version: 5, title: '另一窗口已更新' }) }
    })
    mockCreateNoteApi.mockResolvedValue({
      data: {
        data: buildServerNote({
          id: 99,
          title: '我的草稿标题（副本）',
          contentJson: draftJson,
          contentText: '本地冲突草稿',
          version: 1
        })
      }
    })

    const workspace = useNoteWorkspace()
    workspace.openNote(42)
    const wrapper = mountNoteDrawer()
    await flushPromises()

    expect(wrapper.text()).toContain('笔记已在其他窗口更新，本机草稿已保留，可另存一份')
    expect(wrapper.find<HTMLInputElement>('input.note-title-input').element.value).toBe('我的草稿标题')

    // 冲突状态下绝不自动覆盖服务端笔记
    await vi.advanceTimersByTimeAsync(2000)
    await flushPromises()
    expect(mockUpdateNoteApi).not.toHaveBeenCalled()

    // 点击“另存一份”创建新副本
    const saveCopyBtn = wrapper.findAll('button').find((btn) => btn.text() === '另存一份')
    expect(saveCopyBtn).toBeDefined()
    await saveCopyBtn!.trigger('click')
    await flushPromises()

    expect(mockCreateNoteApi).toHaveBeenCalledTimes(1)
    expect(mockCreateNoteApi).toHaveBeenCalledWith(
      expect.objectContaining({
        title: '我的草稿标题（副本）',
        contentText: '本地冲突草稿'
      })
    )
    wrapper.unmount()
  })

  it('拉取服务端笔记失败时仍应回退打开本地草稿；草稿损坏时应安全回退服务器版本', async () => {
    const draftKey = 'personal-note-draft:7:note-42'
    window.localStorage.setItem(
      draftKey,
      JSON.stringify({
        id: 42,
        title: '离线可读草稿',
        contentJson: buildDocJson('离线内容'),
        contentText: '离线内容',
        notebookId: null,
        favorite: false,
        version: 2,
        clientKey: 'client-key-42',
        source: { sourceType: 'GENERAL' }
      })
    )
    mockGetNoteApi.mockRejectedValueOnce(new Error('Network Error'))

    const workspace = useNoteWorkspace()
    workspace.openNote(42)
    const wrapper = mountNoteDrawer()
    await flushPromises()

    expect(wrapper.find<HTMLInputElement>('input.note-title-input').element.value).toBe('离线可读草稿')
    expect(wrapper.text()).toContain('暂时无法同步，已打开本机草稿')
    wrapper.unmount()

    // 场景 2：本机草稿 JSON 损坏时应给出警告并安全回退服务端版本
    window.localStorage.setItem(draftKey, '{broken-json')
    mockGetNoteApi.mockResolvedValueOnce({
      data: {
        data: buildServerNote({
          title: '服务器正常版本',
          contentJson: JSON.stringify(emptyNoteDocument()),
          contentText: ''
        })
      }
    })

    workspace.openNote(42)
    const wrapper2 = mountNoteDrawer()
    await flushPromises()

    expect(mockElMessage.warning).toHaveBeenCalledWith('本机草稿无法读取，将尝试打开服务器版本')
    expect(wrapper2.find<HTMLInputElement>('input.note-title-input').element.value).toBe('服务器正常版本')
    wrapper2.unmount()
  })

  it('新建笔记的旧草稿若与服务端已保存内容完全一致，再次新建时应清空草稿避免误改旧笔记', async () => {
    const newDraftKey = 'personal-note-draft:7:new-GENERAL-0-0-0-0'
    const serverNote = buildServerNote({
      id: 88,
      title: '已经同步过的笔记',
      contentJson: buildDocJson('同步内容'),
      contentText: '同步内容',
      version: 1
    })
    window.localStorage.setItem(
      newDraftKey,
      JSON.stringify({
        id: 88,
        title: serverNote.title,
        contentJson: serverNote.contentJson,
        contentText: serverNote.contentText,
        notebookId: null,
        favorite: false,
        version: 1,
        clientKey: serverNote.clientKey,
        source: { sourceType: 'GENERAL' }
      })
    )
    mockGetNoteApi.mockResolvedValueOnce({ data: { data: serverNote } })

    const workspace = useNoteWorkspace()
    workspace.createNote({ sourceType: 'GENERAL' })
    const wrapper = mountNoteDrawer()
    await flushPromises()

    expect(window.localStorage.getItem(newDraftKey)).toBeNull()
    expect(wrapper.find<HTMLInputElement>('input.note-title-input').element.value).toBe('')
    wrapper.unmount()
  })

  it('在非 HTTPS 环境下 crypto.randomUUID 不可用时仍能正常打开新建笔记而不卡加载', async () => {
    const originalRandomUuid = crypto.randomUUID
    Object.defineProperty(crypto, 'randomUUID', { value: undefined, configurable: true })
    try {
      const workspace = useNoteWorkspace()
      workspace.createNote({ sourceType: 'GENERAL' })
      const wrapper = mountNoteDrawer()
      await flushPromises()

      expect(wrapper.text()).not.toContain('正在打开笔记')
      expect(wrapper.find('input.note-title-input').exists()).toBe(true)
      wrapper.unmount()
    } finally {
      Object.defineProperty(crypto, 'randomUUID', { value: originalRandomUuid, configurable: true })
    }
  })
})
