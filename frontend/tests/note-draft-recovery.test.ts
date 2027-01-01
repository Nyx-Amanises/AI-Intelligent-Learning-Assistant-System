import { createPinia, setActivePinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { emptyNoteDocument, noteDocumentMarkdown, noteSourceRoute, readNoteDocument } from '@/utils/noteDocument'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'
import { NOTE_DRAFT_CHANGED_EVENT, syncPendingNoteDrafts } from '@/composables/usePwa'
import { useUserStore } from '@/stores/user'
import NoteEditorDrawer from '@/components/notes/NoteEditorDrawer.vue'
import NotesView from '@/views/NotesView.vue'
import type { PersonalNote } from '@/api/modules/note'

const {
  mockGetNoteApi,
  mockGetNoteCatalogApi,
  mockCreateNoteApi,
  mockDeleteNoteApi,
  mockConfirm,
  mockBeforeEach,
  mockReturn,
  route,
  mockUpdateNoteApi,
  mockGetNotebooksApi,
  mockUploadNoteImageApi,
  mockRouterPush,
  mockElMessage
} = vi.hoisted(() => ({
  mockGetNoteApi: vi.fn(),
  mockGetNoteCatalogApi: vi.fn(),
  mockCreateNoteApi: vi.fn(),
  mockDeleteNoteApi: vi.fn(),
  mockConfirm: vi.fn(),
  mockBeforeEach: vi.fn(),
  mockReturn: vi.fn(),
  route: { path: '/notes', query: {} as Record<string, string> },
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
    useRoute: () => route,
    useRouter: () => ({ push: mockRouterPush, beforeEach: mockBeforeEach, replace: vi.fn() })
  }
})

vi.mock('element-plus', () => ({
  ElMessage: mockElMessage
}))
vi.mock('@/utils/confirm', () => ({ confirmDanger: mockConfirm }))
vi.mock('@/composables/useSourceNavigation', () => ({
  useSourceNavigation: () => ({ returnToAssistant: mockReturn, sourceBack: null })
}))

vi.mock('@/api/modules/note', async (importOriginal) => {
  const actual = await importOriginal<typeof import('@/api/modules/note')>()
  return {
    ...actual,
    getNoteApi: (...args: unknown[]) => mockGetNoteApi(...args),
    deleteNoteApi: mockDeleteNoteApi,
    getNoteCatalogApi: mockGetNoteCatalogApi,
    createNoteApi: (...args: unknown[]) => mockCreateNoteApi(...args),
    updateNoteApi: (...args: unknown[]) => mockUpdateNoteApi(...args),
    getNotebooksApi: (...args: unknown[]) => mockGetNotebooksApi(...args),
    uploadNoteImageApi: (...args: unknown[]) => mockUploadNoteImageApi(...args),
    getNoteImageApi: async () => new Blob(['image'], { type: 'image/png' })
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

const noteResponse = (note: PersonalNote) => ({ data: { data: note } })
const catalogResponse = (id: number, title: string, total = 1) => ({
  data: { data: { total, records: [{ id, title, notebookId: null, favorite: false, updatedAt: '2026-11-01T10:00:00' }] } }
})

const pendingNoteResponse = () => {
  let resolve!: (value: ReturnType<typeof noteResponse>) => void
  const promise = new Promise<ReturnType<typeof noteResponse>>((done) => {
    resolve = done
  })
  return { promise, respond: (note: PersonalNote) => resolve(noteResponse(note)) }
}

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

const imageUrl = '/api/notes/images/12345678-1234-1234-1234-123456789abc.png'
const uploadedImage = { data: { data: { url: imageUrl, width: 320, height: 240 } } }
const pickImage = async (wrapper: ReturnType<typeof mountNoteDrawer>) => {
  const file = new File(['image'], '课堂笔记.png', { type: 'image/png' })
  const input = wrapper.get<HTMLInputElement>('[aria-label="选择笔记图片"]')
  Object.defineProperty(input.element, 'files', { configurable: true, value: [file] })
  await input.trigger('change')
  await flushPromises()
  return file
}

describe('笔记文档校验与本地草稿恢复', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    const userStore = useUserStore()
    userStore.setLogin('token-user-7', { id: 7, username: 'tester', nickname: '测试用户' })

    const workspace = useNoteWorkspace()
    workspace.visible.value = false
    workspace.request.value = null

    mockGetNotebooksApi.mockResolvedValue({ data: { data: [] } })
    mockGetNoteCatalogApi.mockReset().mockResolvedValue(catalogResponse(77, '下一篇'))
    mockGetNoteApi.mockReset()
    mockCreateNoteApi.mockReset()
    mockConfirm.mockReset()
    mockBeforeEach.mockReset()
    mockDeleteNoteApi.mockReset()
    mockReturn.mockReset()
    route.query = {}
    mockUpdateNoteApi.mockReset()
    mockUploadNoteImageApi.mockReset()
    mockElMessage.warning.mockReset()
    mockElMessage.error.mockReset()
  })

  it.each([480, 1440])('宽度 %s 下编辑器内删除需确认，成功清除当前草稿，自动保存不会再发起请求', async width => {
    vi.useFakeTimers()
    vi.stubGlobal('innerWidth', width)
    const workspace = useNoteWorkspace()
    workspace.openNote(42)
    mockGetNoteApi.mockResolvedValueOnce(noteResponse(buildServerNote()))
    mockConfirm.mockResolvedValueOnce(false).mockResolvedValueOnce(true)
    const wrapper = mountNoteDrawer()
    try {
      await flushPromises()
      await wrapper.get('input.note-title-input').setValue('待删文档')
      await wrapper.get('[aria-label="删除笔记"]').trigger('click')
      await flushPromises()
      expect(mockConfirm).toHaveBeenCalledWith(expect.stringContaining('待删文档'), { title: '删除笔记' })
      expect(mockDeleteNoteApi).not.toHaveBeenCalled()
      expect(workspace.visible.value).toBe(true)
      const revision = workspace.refreshVersion.value
      await wrapper.get('[aria-label="删除笔记"]').trigger('click')
      await flushPromises()
      expect(mockDeleteNoteApi).toHaveBeenCalledWith(42)
      expect(workspace.request.value).toBeNull()
      expect(workspace.refreshVersion.value).toBe(revision + 1)
      expect(localStorage.getItem('personal-note-draft:7:note-42')).toBeNull()
      await vi.advanceTimersByTimeAsync(1000)
      expect(mockUpdateNoteApi).not.toHaveBeenCalled()
    } finally {
      wrapper.unmount()
      vi.unstubAllGlobals()
    }
  })

  it('阅读器中新建笔记可以丢弃未落库草稿，不创建额外记录', async () => {
    vi.useFakeTimers()
    const workspace = useNoteWorkspace()
    workspace.createNote({ sourceType: 'RESOURCE', sourceId: 7, pageNumber: 17 })
    mockConfirm.mockResolvedValueOnce(true)
    const wrapper = mountNoteDrawer()
    try {
      await flushPromises()
      await wrapper.get('input.note-title-input').setValue('阅读器草稿')
      await wrapper.get('[aria-label="删除笔记"]').trigger('click')
      await flushPromises()
      expect(mockConfirm.mock.calls[0][1].title).toBe('丢弃草稿')
      expect(workspace.request.value).toBeNull()
      expect(localStorage.getItem('personal-note-draft:7:new-RESOURCE-7-0-17-0')).toBeNull()
      await vi.advanceTimersByTimeAsync(1000)
      expect(mockDeleteNoteApi).not.toHaveBeenCalled()
      expect(mockCreateNoteApi).not.toHaveBeenCalled()
    } finally {
      wrapper.unmount()
    }
  })

  it('删除失败时保留本机修改；切换账号后迟到的确认无效', async () => {
    mockGetNoteApi.mockResolvedValueOnce(noteResponse(buildServerNote()))
    mockDeleteNoteApi.mockRejectedValueOnce(new Error('删除请求失败'))
    let confirm!: () => void
    mockConfirm.mockResolvedValueOnce(true).mockReturnValueOnce(new Promise(resolve => { confirm = () => resolve(true) }))
    const workspace = useNoteWorkspace()
    workspace.openNote(42)
    const wrapper = mountNoteDrawer()
    try {
      await flushPromises()
      await wrapper.get('input.note-title-input').setValue('不能丢失')
      await wrapper.get('[aria-label="删除笔记"]').trigger('click')
      await flushPromises()
      expect(mockElMessage.error).toHaveBeenCalledWith('删除请求失败')
      expect(workspace.visible.value).toBe(true)
      expect(localStorage.getItem('personal-note-draft:7:note-42')).toContain('不能丢失')
      await wrapper.get('[aria-label="删除笔记"]').trigger('click')
      useUserStore().logout()
      confirm()
      await flushPromises()
      expect(mockDeleteNoteApi).toHaveBeenCalledTimes(1)
    } finally {
      wrapper.unmount()
    }
  })

  it('从助教打开笔记，后退和按钮返回都先保存，失败时留在编辑器内', async () => {
    route.query = { from: 'assistant', noteId: '42' }
    mockGetNoteApi.mockResolvedValueOnce(noteResponse(buildServerNote()))
    mockUpdateNoteApi.mockRejectedValueOnce(new Error('稍后重试'))
    const workspace = useNoteWorkspace()
    workspace.openNote(42)
    const wrapper = mountNoteDrawer()
    try {
      await flushPromises()
      await wrapper.get('input.note-title-input').setValue('保存后再离开')
      const guard = mockBeforeEach.mock.calls[0][0]
      expect(await guard({ query: { assistant: 'workspace' } }, route)).toBe(false)
      expect(workspace.visible.value).toBe(true)
      expect(mockReturn).not.toHaveBeenCalled()
      mockUpdateNoteApi.mockImplementationOnce((_id, data) => noteResponse(buildServerNote({ ...data, version: 4 })))
      await wrapper.get('.note-back-assistant').trigger('click')
      await flushPromises()
      expect(workspace.request.value).toBeNull()
      expect(mockReturn).toHaveBeenCalledTimes(1)
    } finally {
      wrapper.unmount()
    }
  })

  it('目录按笔记本分页、全量搜索并丢弃过期响应，筛选不改变原笔记归档', async () => {
    vi.useFakeTimers()
    vi.stubGlobal('innerWidth', 1440)
    mockGetNotebooksApi.mockResolvedValue({ data: { data: [{ id: 6, name: '高数' }] } })
    mockGetNoteApi.mockResolvedValue(noteResponse(buildServerNote({ notebookId: 6 })))
    let complete!: (value: ReturnType<typeof catalogResponse>) => void
    mockGetNoteCatalogApi
      .mockResolvedValueOnce(catalogResponse(77, '第一页', 72))
      .mockReturnValueOnce(new Promise((resolve) => { complete = resolve }))
      .mockResolvedValueOnce(catalogResponse(12, '第六十篇'))
    useNoteWorkspace().openNote(42)
    const wrapper = mountNoteDrawer()
    try {
      await flushPromises()
      expect(mockGetNoteCatalogApi.mock.calls[0][0]).toMatchObject({ notebookId: 6, pageNum: 1, pageSize: 30 })
      expect(wrapper.get('.note-yuque-sidebar__footer').text()).toContain('72 篇文档')
      await wrapper.get('.note-catalog-pager button:last-child').trigger('click')
      expect(mockGetNoteCatalogApi.mock.calls[1][0]).toMatchObject({ notebookId: 6, pageNum: 2 })
      const search = wrapper.get('[aria-label="筛选左侧目录文档"]')
      await search.setValue('正文')
      await search.setValue(' 正文关键词 ')
      expect(mockGetNoteCatalogApi.mock.calls[1][1].aborted).toBe(true)
      expect(mockGetNoteCatalogApi).toHaveBeenCalledTimes(2)
      await vi.advanceTimersByTimeAsync(300)
      expect(mockGetNoteCatalogApi).toHaveBeenCalledTimes(3)
      expect(mockGetNoteCatalogApi.mock.calls[2][0]).toMatchObject({ keyword: '正文关键词', notebookId: 6, pageNum: 1 })
      complete(catalogResponse(90, '过期响应', 72))
      await flushPromises()
      expect(wrapper.find('[title="第六十篇"]').exists()).toBe(true)
      expect(wrapper.text()).not.toContain('过期响应')
      const book = wrapper.get('select[aria-label="筛选目录笔记本"]')
      await book.setValue('0')
      expect(mockGetNoteCatalogApi.mock.calls[3][0]).toMatchObject({ notebookId: 0, pageNum: 1 })
      await book.setValue('')
      expect(mockGetNoteCatalogApi.mock.calls[4][0].notebookId).toBeUndefined()
      await vi.advanceTimersByTimeAsync(800)
      expect(wrapper.get<HTMLSelectElement>('[aria-label="归档到笔记本"]').element.value).toBe('6')
      expect(mockUpdateNoteApi).not.toHaveBeenCalled()
    } finally {
      wrapper.unmount()
      vi.unstubAllGlobals()
    }
  })

  it('目录加载失败只重试列表，普通自动保存原地更新标题，无需重复拉取笔记或目录', async () => {
    vi.useFakeTimers()
    vi.stubGlobal('innerWidth', 1440)
    mockGetNoteApi.mockResolvedValue(noteResponse(buildServerNote()))
    mockGetNoteCatalogApi.mockRejectedValueOnce(new Error('目录网络中断'))
      .mockResolvedValueOnce(catalogResponse(42, '旧标题'))
    mockUpdateNoteApi.mockImplementation((_id, payload) =>
      Promise.resolve(noteResponse(buildServerNote({ ...payload, version: payload.version + 1 })))
    )
    useNoteWorkspace().openNote(42)
    const wrapper = mountNoteDrawer()
    try {
      await flushPromises()
      const alert = wrapper.get('.note-yuque-sidebar [role="alert"]')
      expect(alert.text()).toContain('目录网络中断')
      await alert.get('button').trigger('click')
      await flushPromises()
      expect(wrapper.get('.note-yuque-sidebar__title').text()).toBe('旧标题')
      for (const title of ['第一次自动保存', '第二次自动保存']) {
        await wrapper.get('input.note-title-input').setValue(title)
        await vi.advanceTimersByTimeAsync(750)
        expect(wrapper.get('.note-yuque-sidebar__title').text()).toBe(title)
      }
      expect(mockGetNoteApi).toHaveBeenCalledTimes(1)
      expect(mockUpdateNoteApi).toHaveBeenCalledTimes(2)
      expect(mockGetNoteCatalogApi).toHaveBeenCalledTimes(2)
    } finally {
      wrapper.unmount()
      vi.unstubAllGlobals()
    }
  })

  it.each([8, 0])('筛选目录 %s 时忽略其他笔记本的自动保存，移入和移出仍刷新当前页', async filter => {
    vi.useFakeTimers()
    vi.stubGlobal('innerWidth', 1440)
    mockGetNotebooksApi.mockResolvedValue({ data: { data: [{ id: 6, name: '高数' }, { id: 8, name: '英语' }] } })
    mockGetNoteApi.mockResolvedValue(noteResponse(buildServerNote({ notebookId: 6 })))
    mockGetNoteCatalogApi.mockResolvedValue(catalogResponse(77, '其他文档', 72))
    mockUpdateNoteApi.mockImplementation((_id, payload) =>
      Promise.resolve(noteResponse(buildServerNote({ ...payload, version: payload.version + 1 })))
    )
    useNoteWorkspace().openNote(42)
    const wrapper = mountNoteDrawer()
    try {
      await flushPromises()
      await wrapper.get('[aria-label="筛选目录笔记本"]').setValue(String(filter))
      await wrapper.get('[aria-label="筛选左侧目录文档"]').setValue('高数')
      await vi.advanceTimersByTimeAsync(300)
      await wrapper.get('.note-catalog-pager button:last-child').trigger('click')
      await flushPromises()
      const query = { notebookId: filter, keyword: '高数', pageNum: 2, pageSize: 30 }
      expect(mockGetNoteCatalogApi).toHaveBeenLastCalledWith(query, expect.any(AbortSignal))
      mockGetNoteCatalogApi.mockClear()

      for (const title of ['课堂笔记', '课后习题']) {
        await wrapper.get('.note-title-input').setValue(title)
        await vi.advanceTimersByTimeAsync(750)
      }
      expect(mockUpdateNoteApi).toHaveBeenCalledTimes(2)
      expect(mockGetNoteCatalogApi).not.toHaveBeenCalled()

      const archive = wrapper.get<HTMLSelectElement>('[aria-label="归档到笔记本"]')
      await archive.setValue(filter === 0 ? archive.element.options[0].value : String(filter))
      await vi.advanceTimersByTimeAsync(750)
      expect(mockGetNoteCatalogApi).toHaveBeenCalledTimes(1)
      expect(mockGetNoteCatalogApi).toHaveBeenLastCalledWith(query, expect.any(AbortSignal))
      await archive.setValue('6')
      await vi.advanceTimersByTimeAsync(750)
      expect(mockGetNoteCatalogApi).toHaveBeenCalledTimes(2)
      expect(mockGetNoteCatalogApi).toHaveBeenLastCalledWith(query, expect.any(AbortSignal))
      expect(mockGetNotebooksApi).toHaveBeenCalledTimes(1)
      expect(mockGetNoteApi).toHaveBeenCalledTimes(1)
    } finally {
      wrapper.unmount()
      vi.unstubAllGlobals()
    }
  })

  it('连续输入即时写草稿但不反复触发全库计数，关闭编辑器再合并刷新主列表', async () => {
    vi.useFakeTimers()
    vi.stubGlobal('innerWidth', 1440)
    const count = vi.fn()
    window.addEventListener(NOTE_DRAFT_CHANGED_EVENT, count)
    mockGetNoteApi.mockResolvedValue(noteResponse(buildServerNote()))
    mockGetNoteCatalogApi.mockResolvedValue(catalogResponse(42, '初始标题'))
    mockUpdateNoteApi.mockImplementation((_id, payload) =>
      Promise.resolve(noteResponse(buildServerNote({ ...payload, version: payload.version + 1 })))
    )
    const view = mount(NotesView, {
      global: {
        stubs: {
          AppIcon: true, PageBackButton: true, RouterLink: true, IconMenuButton: true, EmptyState: true,
          ElButton: true, ElDialog: true, ElDropdown: true, ElDropdownItem: true, ElDropdownMenu: true,
          ElForm: true, ElFormItem: true, ElInput: true, ElPagination: true
        }
      }
    })
    useNoteWorkspace().openNote(42)
    const wrapper = mountNoteDrawer()
    try {
      await flushPromises()
      for (const text of ['正在', '正在输', '正在输入']) {
        await wrapper.get('input.note-title-input').setValue(text)
        expect(JSON.parse(localStorage.getItem('personal-note-draft:7:note-42')!).title).toBe(text)
      }
      expect(count).toHaveBeenCalledTimes(1)
      await vi.advanceTimersByTimeAsync(750)
      expect(count).toHaveBeenCalledTimes(2)
      await wrapper.get('input.note-title-input').setValue('第二次保存')
      await vi.advanceTimersByTimeAsync(750)
      expect(mockUpdateNoteApi).toHaveBeenCalledTimes(2)
      expect(mockGetNoteCatalogApi).toHaveBeenCalledTimes(2)
      expect(mockGetNotebooksApi).toHaveBeenCalledTimes(2)
      mockGetNoteCatalogApi.mockResolvedValue(catalogResponse(42, '第二次保存'))
      await wrapper.get('[aria-label="关闭笔记"]').trigger('click')
      await flushPromises()
      expect(mockGetNoteCatalogApi).toHaveBeenCalledTimes(3)
      expect(mockGetNotebooksApi).toHaveBeenCalledTimes(3)
      expect(view.find('[title="第二次保存"]').exists()).toBe(true)
    } finally {
      window.removeEventListener(NOTE_DRAFT_CHANGED_EVENT, count)
      wrapper.unmount()
      view.unmount()
      vi.unstubAllGlobals()
    }
  })

  it('移动端不会为隐藏的侧栏请求目录', async () => {
    vi.stubGlobal('innerWidth', 390)
    mockGetNoteApi.mockResolvedValue(noteResponse(buildServerNote()))
    useNoteWorkspace().openNote(42)
    const wrapper = mountNoteDrawer()
    try {
      await flushPromises()
      expect(mockGetNoteCatalogApi).not.toHaveBeenCalled()
      expect(wrapper.find('[aria-label="归档到笔记本"]').exists()).toBe(true)
    } finally {
      wrapper.unmount()
      vi.unstubAllGlobals()
    }
  })

  it('图片上传期间切换、侧栏新建和外部新建都保留当前笔记，上传后先保存图片再切换', async () => {
    vi.stubGlobal('innerWidth', 1440)
    let complete!: (value: typeof uploadedImage) => void
    mockUploadNoteImageApi.mockReturnValueOnce(new Promise((resolve) => { complete = resolve }))
    mockGetNoteApi.mockImplementation((id) => Promise.resolve(noteResponse(buildServerNote({ id }))))
    mockUpdateNoteApi.mockImplementation((_id, payload) => Promise.resolve(noteResponse(buildServerNote({ ...payload, version: 4 }))))
    const workspace = useNoteWorkspace()
    workspace.openNote(42)
    const wrapper = mountNoteDrawer()
    try {
      await flushPromises()
      await pickImage(wrapper)
      const next = wrapper.get('[title="下一篇"]')
      await next.trigger('click')
      await wrapper.get('[aria-label="新建一篇笔记"]').trigger('click')
      await wrapper.get('[aria-label="关闭笔记"]').trigger('click')
      workspace.createNote({ sourceType: 'RESOURCE', sourceId: 9 })
      workspace.openNote(77)
      await flushPromises()
      expect(workspace.request.value?.id).toBe(42)
      expect(mockElMessage.info).toHaveBeenCalledWith(expect.stringContaining('图片正在上传'))
      expect(mockUploadNoteImageApi.mock.calls[0][1].aborted).toBe(false)
      complete(uploadedImage)
      await flushPromises()
      await next.trigger('click')
      await flushPromises()
      expect(mockUpdateNoteApi).toHaveBeenCalledWith(42, expect.objectContaining({ contentJson: expect.stringContaining(imageUrl) }))
      expect(workspace.request.value?.id).toBe(77)
    } finally {
      wrapper.unmount()
      vi.unstubAllGlobals()
    }
  })

  it('等待保存切换时又开始上传，图片失败后可重试并在新建前写入原笔记', async () => {
    vi.stubGlobal('innerWidth', 1440)
    const update = pendingNoteResponse()
    mockGetNoteApi.mockResolvedValue(noteResponse(buildServerNote()))
    mockUpdateNoteApi.mockReturnValueOnce(update.promise)
      .mockImplementation((_id, payload) => Promise.resolve(noteResponse(buildServerNote({ ...payload, version: 5 }))))
    let fail!: (error: Error) => void
    mockUploadNoteImageApi.mockReturnValueOnce(new Promise((_resolve, reject) => { fail = reject }))
      .mockResolvedValueOnce(uploadedImage)
    const workspace = useNoteWorkspace()
    workspace.openNote(42)
    const wrapper = mountNoteDrawer()
    try {
      await flushPromises()
      await wrapper.get('input.note-title-input').setValue('正在保存')
      await wrapper.get('[title="下一篇"]').trigger('click')
      const file = await pickImage(wrapper)
      update.respond(buildServerNote({ title: '正在保存', version: 4 }))
      await flushPromises()
      expect(workspace.request.value?.id).toBe(42)
      fail(new Error('图片上传失败'))
      await flushPromises()
      await wrapper.get('[aria-label="新建一篇笔记"]').trigger('click')
      expect(workspace.request.value?.id).toBe(42)
      expect(wrapper.get('[role="alert"]').text()).toContain('图片上传失败')
      expect(wrapper.get('.note-save-state').text()).toContain('未插入')
      await wrapper.get('.note-save-error button').trigger('click')
      await flushPromises()
      expect(mockUploadNoteImageApi).toHaveBeenLastCalledWith(file, expect.any(AbortSignal))
      expect(wrapper.find('.note-save-error').exists()).toBe(false)
      await wrapper.get('[aria-label="新建一篇笔记"]').trigger('click')
      await flushPromises()
      expect(mockUpdateNoteApi).toHaveBeenLastCalledWith(42, expect.objectContaining({ contentJson: expect.stringContaining(imageUrl) }))
      expect(workspace.request.value?.context?.sourceType).toBe('GENERAL')
    } finally {
      wrapper.unmount()
      vi.unstubAllGlobals()
    }
  })

  it('明确放弃失败的图片后可以关闭笔记', async () => {
    mockGetNoteApi.mockResolvedValue(noteResponse(buildServerNote()))
    mockUploadNoteImageApi.mockRejectedValueOnce(new Error('图片过大'))
    const workspace = useNoteWorkspace()
    workspace.openNote(42)
    const wrapper = mountNoteDrawer()
    try {
      await flushPromises()
      await pickImage(wrapper)
      await wrapper.get('[aria-label="关闭笔记"]').trigger('click')
      expect(workspace.visible.value).toBe(true)
      await wrapper.get('.note-save-error button:last-child').trigger('click')
      await wrapper.get('[aria-label="关闭笔记"]').trigger('click')
      await flushPromises()
      expect(workspace.request.value).toBeNull()
    } finally {
      wrapper.unmount()
    }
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

  it('首次创建已落库但响应超时，重试收到旧首版后必须按版本补写最新内容再清草稿', async () => {
    vi.useFakeTimers()
    const draftKey = 'personal-note-draft:7:new-GENERAL-0-0-0-0'
    const update = pendingNoteResponse()
    mockCreateNoteApi.mockRejectedValueOnce(new Error('请求超时'))
    mockUpdateNoteApi.mockReturnValueOnce(update.promise)
    useNoteWorkspace().createNote()
    const wrapper = mountNoteDrawer()
    await flushPromises()
    const title = wrapper.get('input.note-title-input')
    await title.setValue('初稿')
    await wrapper.get('[aria-label="保存笔记"]').trigger('click')
    await flushPromises()
    const first = buildServerNote({ ...mockCreateNoteApi.mock.calls[0][0], version: 1 })
    expect(first.clientKey).toBeTruthy()
    expect(first.title).toBe('初稿')
    expect(JSON.parse(localStorage.getItem(draftKey)!)).toMatchObject({ clientKey: first.clientKey, title: '初稿' })

    mockCreateNoteApi.mockResolvedValueOnce(noteResponse(first))
    await title.setValue('超时后继续写的内容')
    await vi.advanceTimersByTimeAsync(750)
    await flushPromises()
    expect(mockCreateNoteApi).toHaveBeenCalledTimes(2)
    expect(mockCreateNoteApi).toHaveBeenLastCalledWith(
      expect.objectContaining({ clientKey: first.clientKey, title: '超时后继续写的内容' })
    )
    expect(mockUpdateNoteApi).toHaveBeenCalledWith(
      42,
      expect.objectContaining({ title: '超时后继续写的内容', version: 1 })
    )
    expect(JSON.parse(localStorage.getItem(draftKey)!).title).toBe('超时后继续写的内容')
    expect(wrapper.get('.note-save-state').text()).not.toBe('已保存')

    update.respond({ ...first, title: '超时后继续写的内容', version: 2 })
    await flushPromises()
    expect(mockUpdateNoteApi).toHaveBeenCalledTimes(1)
    expect(localStorage.getItem(draftKey)).toBeNull()
    expect(wrapper.get('.note-save-state').text()).toBe('已保存')
    wrapper.unmount()
  })

  it('创建返回已被其他窗口改过的版本时保留草稿，不能自动覆盖', async () => {
    mockCreateNoteApi.mockImplementationOnce((payload) =>
      Promise.resolve(noteResponse(buildServerNote({ ...payload, title: '另一窗口修改', version: 2 })))
    )
    useNoteWorkspace().createNote()
    const wrapper = mountNoteDrawer()
    await flushPromises()
    await wrapper.get('input.note-title-input').setValue('本机未同步')
    await wrapper.get('[aria-label="保存笔记"]').trigger('click')
    await flushPromises()
    expect(mockUpdateNoteApi).not.toHaveBeenCalled()
    expect(mockElMessage.success).not.toHaveBeenCalled()
    expect(wrapper.get('.note-save-state').text()).not.toBe('已保存')
    expect(JSON.parse(localStorage.getItem('personal-note-draft:7:new-GENERAL-0-0-0-0')!).title).toBe('本机未同步')
    wrapper.unmount()
  })

  it.each([
    ['版本未递增', { version: 3 }],
    ['笔记编号不符', { id: 99 }],
    ['创建标识不符', { clientKey: 'another-client-key' }],
    ['正文不符', { contentText: '未确认的正文' }],
    ['富文本不符', { contentJson: buildDocJson('不同的富文本') }]
  ] as const)('更新回包%s时不报保存成功，也不删除草稿', async (_reason, mismatch) => {
    mockGetNoteApi.mockResolvedValue(noteResponse(buildServerNote()))
    mockUpdateNoteApi.mockResolvedValueOnce(noteResponse(buildServerNote({ title: '待确认', version: 4, ...mismatch })))
    useNoteWorkspace().openNote(42)
    const wrapper = mountNoteDrawer()
    await flushPromises()
    await wrapper.get('input.note-title-input').setValue('待确认')
    await wrapper.get('[aria-label="保存笔记"]').trigger('click')
    await flushPromises()
    expect(mockUpdateNoteApi).toHaveBeenCalledTimes(1)
    expect(mockElMessage.success).not.toHaveBeenCalled()
    expect(wrapper.get('.note-save-state').text()).not.toBe('已保存')
    expect(JSON.parse(localStorage.getItem('personal-note-draft:7:note-42')!)).toMatchObject({
      id: 42,
      title: '待确认',
      version: 3,
      clientKey: 'client-key-42'
    })
    wrapper.unmount()
  })

  it('保存期间继续输入时串行提交，第一份回包不能清掉第二份草稿', async () => {
    vi.useFakeTimers()
    const first = pendingNoteResponse()
    const second = pendingNoteResponse()
    mockGetNoteApi.mockResolvedValue(noteResponse(buildServerNote()))
    mockUpdateNoteApi.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise)
    useNoteWorkspace().openNote(42)
    const wrapper = mountNoteDrawer()
    await flushPromises()
    const title = wrapper.get('input.note-title-input')
    await title.setValue('第一份修改')
    await wrapper.get('[aria-label="保存笔记"]').trigger('click')
    await title.setValue('第二份修改')
    await vi.advanceTimersByTimeAsync(750)
    expect(mockUpdateNoteApi).toHaveBeenCalledTimes(1)
    first.respond(buildServerNote({ title: '第一份修改', version: 4 }))
    await flushPromises()
    expect(mockUpdateNoteApi).toHaveBeenLastCalledWith(42, expect.objectContaining({ title: '第二份修改', version: 4 }))
    expect(JSON.parse(localStorage.getItem('personal-note-draft:7:note-42')!)).toMatchObject({
      title: '第二份修改',
      version: 4
    })
    expect(mockElMessage.success).not.toHaveBeenCalled()
    second.respond(buildServerNote({ title: '第二份修改', version: 5 }))
    await flushPromises()
    expect(mockUpdateNoteApi).toHaveBeenCalledTimes(2)
    expect(localStorage.getItem('personal-note-draft:7:note-42')).toBeNull()
    expect(wrapper.get('.note-save-state').text()).toBe('已保存')
    wrapper.unmount()
  })

  it('点击立即同步与编辑器共用同一保存任务，只发送一次更新', async () => {
    const update = pendingNoteResponse()
    mockGetNoteApi.mockResolvedValue(noteResponse(buildServerNote()))
    mockUpdateNoteApi.mockReturnValueOnce(update.promise)
    useNoteWorkspace().openNote(42)
    const wrapper = mountNoteDrawer()
    await flushPromises()
    await wrapper.get('input.note-title-input').setValue('合并保存')
    await wrapper.get('[aria-label="保存笔记"]').trigger('click')
    const job = syncPendingNoteDrafts()
    update.respond(buildServerNote({ title: '合并保存', version: 4 }))
    expect(await job).toEqual({ synced: 1, failed: 0 })
    expect(mockUpdateNoteApi).toHaveBeenCalledTimes(1)
    expect(localStorage.getItem('personal-note-draft:7:note-42')).toBeNull()
    expect(wrapper.get('.note-save-state').text()).toBe('已保存')
    wrapper.unmount()
  })

  it('在途撤销到原文后请求超时，必须重新确认才能关闭编辑器', async () => {
    const note = buildServerNote()
    mockGetNoteApi.mockResolvedValue(noteResponse(note))
    let reject!: (reason: Error) => void
    mockUpdateNoteApi.mockReturnValueOnce(
      new Promise((_resolve, fail) => {
        reject = fail
      })
    )
    const workspace = useNoteWorkspace()
    workspace.openNote(42)
    const wrapper = mountNoteDrawer()
    await flushPromises()
    const title = wrapper.get('input.note-title-input')
    await title.setValue('可能已落库的修改')
    await wrapper.get('[aria-label="保存笔记"]').trigger('click')
    await title.setValue(note.title)
    reject(new Error('请求超时'))
    await flushPromises()
    mockUpdateNoteApi.mockRejectedValueOnce(new Error('版本冲突'))
    await wrapper.get('[aria-label="关闭笔记"]').trigger('click')
    await flushPromises()
    expect(mockUpdateNoteApi).toHaveBeenCalledTimes(2)
    expect(workspace.visible.value).toBe(true)
    expect(mockElMessage.success).not.toHaveBeenCalled()
    expect(JSON.parse(localStorage.getItem('personal-note-draft:7:note-42')!).title).toBe(note.title)
    wrapper.unmount()
  })

  it('新建成功后继续离线编辑，从已保存笔记的入口可以恢复修改', async () => {
    mockCreateNoteApi.mockImplementationOnce((payload) =>
      Promise.resolve(noteResponse(buildServerNote({ ...payload, version: 1 })))
    )
    const workspace = useNoteWorkspace()
    workspace.createNote()
    const wrapper = mountNoteDrawer()
    await flushPromises()
    await wrapper.get('input.note-title-input').setValue('已保存')
    await wrapper.get('[aria-label="保存笔记"]').trigger('click')
    await flushPromises()
    await wrapper.get('input.note-title-input').setValue('离线编辑')
    wrapper.unmount()
    expect(localStorage.getItem('personal-note-draft:7:new-GENERAL-0-0-0-0')).toBeNull()
    expect(JSON.parse(localStorage.getItem('personal-note-draft:7:note-42')!)).toMatchObject({
      id: 42,
      version: 1,
      title: '离线编辑'
    })
    workspace.openNote(42)
    mockGetNoteApi.mockRejectedValueOnce(new Error('Network Error'))
    const reopened = mountNoteDrawer()
    await flushPromises()
    expect(reopened.get<HTMLInputElement>('input.note-title-input').element.value).toBe('离线编辑')
    reopened.unmount()
  })

  it('编辑器保存期间其他窗口改写同一个草稿，先前的回包与卸载都不删除新内容', async () => {
    const update = pendingNoteResponse()
    const key = 'personal-note-draft:7:note-42'
    mockGetNoteApi.mockResolvedValue(noteResponse(buildServerNote()))
    mockUpdateNoteApi.mockReturnValueOnce(update.promise)
    useNoteWorkspace().openNote(42)
    const wrapper = mountNoteDrawer()
    await flushPromises()
    await wrapper.get('input.note-title-input').setValue('当前窗口')
    await wrapper.get('[aria-label="保存笔记"]').trigger('click')
    const newer = JSON.stringify({ ...JSON.parse(localStorage.getItem(key)!), title: '另一窗口' })
    localStorage.setItem(key, newer)
    update.respond(buildServerNote({ title: '当前窗口', version: 4 }))
    await flushPromises()
    expect(localStorage.getItem(key)).toBe(newer)
    wrapper.unmount()
    expect(localStorage.getItem(key)).toBe(newer)
  })

  it('切换账号时关闭旧编辑请求，迟到的保存响应不能清除原账号草稿或继续提交', async () => {
    vi.useFakeTimers()
    const update = pendingNoteResponse()
    mockGetNoteApi.mockResolvedValue(noteResponse(buildServerNote()))
    mockUpdateNoteApi.mockReturnValueOnce(update.promise)
    const workspace = useNoteWorkspace()
    workspace.openNote(42)
    const wrapper = mountNoteDrawer()
    await flushPromises()
    const title = wrapper.get('input.note-title-input')
    await title.setValue('原账号修改')
    await wrapper.get('[aria-label="保存笔记"]').trigger('click')
    await title.setValue('原账号继续输入的内容')
    useUserStore().setLogin('token-user-8', { id: 8, username: 'other' })
    await flushPromises()
    expect(workspace.visible.value).toBe(false)
    expect(workspace.request.value).toBeNull()
    update.respond(buildServerNote({ title: '原账号修改', version: 4 }))
    await vi.advanceTimersByTimeAsync(1000)
    await flushPromises()
    expect(mockUpdateNoteApi).toHaveBeenCalledTimes(1)
    expect(mockElMessage.success).not.toHaveBeenCalled()
    expect(JSON.parse(localStorage.getItem('personal-note-draft:7:note-42')!).title).toBe('原账号继续输入的内容')
    expect(localStorage.getItem('personal-note-draft:8:note-42')).toBeNull()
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
    mockCreateNoteApi.mockImplementationOnce((payload) =>
      Promise.resolve(noteResponse(buildServerNote({ ...payload, id: 99, version: 1 })))
    )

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
    expect(mockCreateNoteApi.mock.calls[0][0].clientKey).not.toBe('client-key-42')
    expect(wrapper.get('.note-save-state').text()).toBe('已保存')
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
