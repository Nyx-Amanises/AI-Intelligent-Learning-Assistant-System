import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import NotesView from '@/views/NotesView.vue'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'

const api = vi.hoisted(() => ({
  getNotebooksApi: vi.fn(),
  getNoteCatalogApi: vi.fn(),
  createNotebookApi: vi.fn(),
  updateNotebookApi: vi.fn(),
  updateNoteApi: vi.fn(),
  deleteNotebookApi: vi.fn(),
  deleteNoteApi: vi.fn()
}))
vi.mock('@/api/modules/note', () => api)
vi.mock('@/utils/confirm', () => ({ confirmDanger: vi.fn() }))
vi.mock('vue-router', async (importOriginal) => ({
  ...(await importOriginal<typeof import('vue-router')>()),
  useRoute: () => ({ query: {} })
}))

enableAutoUnmount(afterEach)

const updatedAt = '2026-11-01T10:00:00'
const book = { id: 6, name: '复习', noteCount: 2, color: 'purple', updatedAt }
const catalog = (title: string, total = 2) => ({
  data: {
    data: {
      total,
      records: [
        { id: 4, title, favorite: false, updatedAt },
        { id: 3, title: '收藏笔记', favorite: true, notebookId: 6, updatedAt }
      ]
    }
  }
})

function mountLibrary() {
  return mount(NotesView, {
    global: {
      stubs: {
        AppIcon: true,
        PageBackButton: true,
        RouterLink: true,
        IconMenuButton: true,
        EmptyState: true,
        ElDropdown: true,
        ElDropdownItem: true,
        ElDropdownMenu: true,
        ElPagination: {
          name: 'ElPagination',
          template: '<button @click="$emit(\'current-change\', 3)">第三页</button>'
        },
        ElDialog: {
          props: ['modelValue'],
          template: '<section v-if="modelValue"><slot/><slot name="footer"/></section>'
        },
        ElForm: { template: '<form><slot/></form>' },
        ElFormItem: { props: ['error'], template: '<div>{{error}}<slot/></div>' },
        ElInput: {
          props: ['modelValue'],
          template: '<input :value="modelValue" @input="$emit(\'update:modelValue\', $event.target.value)" />'
        },
        ElButton: { template: '<button><slot/></button>' }
      }
    }
  })
}

describe('知识库与文档列表', () => {
  beforeEach(() => {
    useNoteWorkspace().visible.value = false
    useNoteWorkspace().request.value = null
    api.getNotebooksApi.mockResolvedValue({ data: { data: [book] } })
    api.getNoteCatalogApi.mockResolvedValue(catalog('最新内容'))
  })

  it('关键词输入防抖，回车立即提交一次，切换知识库后保留搜索并组合来源和置顶筛选', async () => {
    vi.useFakeTimers()
    const view = mountLibrary()
    await flushPromises()
    const input = view.get('[aria-label="搜索文档标题或正文"]')
    await input.setValue('复')
    await input.setValue(' 复习 ')
    await vi.advanceTimersByTimeAsync(279)
    expect(api.getNoteCatalogApi).toHaveBeenCalledOnce()
    await input.trigger('keydown.enter')
    await vi.advanceTimersByTimeAsync(300)
    expect(api.getNoteCatalogApi).toHaveBeenCalledTimes(2)
    expect(api.getNoteCatalogApi).toHaveBeenLastCalledWith({ keyword: '复习', pageNum: 1, pageSize: 15 })
    await view.get('.yuque-kb-item__btn').trigger('click')
    await view.get('.yuque-filter-pills button:nth-child(2)').trigger('click')
    await view.get('.yuque-filter-pills button:last-child').trigger('click')
    expect(api.getNoteCatalogApi).toHaveBeenLastCalledWith({
      keyword: '复习',
      pageNum: 1,
      pageSize: 15,
      sourceGroup: 'READING',
      notebookId: 6,
      favorite: true
    })
    await view.get('[aria-label="清空搜索"]').trigger('click')
    await view.get('.yuque-nav__item:first-child').trigger('click')
    expect(api.getNoteCatalogApi).toHaveBeenLastCalledWith({ pageNum: 1, pageSize: 15 })
  })

  it('迟到的初始请求不覆盖筛选结果，置顶文档在前且点击按原编号打开', async () => {
    let respond!: (result: ReturnType<typeof catalog>) => void
    api.getNoteCatalogApi.mockReturnValueOnce(
      new Promise((resolve) => {
        respond = resolve
      })
    )
    const view = mountLibrary()
    await view.get('.yuque-nav__item:nth-child(2)').trigger('click')
    await flushPromises()
    respond(catalog('过期内容'))
    await flushPromises()
    expect(view.findAll('.yuque-doc-row__title').map((item) => item.text())).toEqual(['收藏笔记', '最新内容'])
    expect(view.get('.yuque-doc-row__kb').text()).toBe('复习')
    await view.get('.yuque-doc-row__main').trigger('click')
    expect(useNoteWorkspace().request.value?.id).toBe(3)
  })

  it('翻页时总数缩减，回到最后一页再显示结果', async () => {
    api.getNoteCatalogApi
      .mockResolvedValueOnce(catalog('首页', 31))
      .mockResolvedValueOnce(catalog('越界', 20))
      .mockResolvedValueOnce(catalog('最新内容', 20))
    const view = mountLibrary()
    await flushPromises()
    await view.get('.notes-pagination button').trigger('click')
    await flushPromises()
    expect(api.getNoteCatalogApi.mock.calls.map(([query]) => query.pageNum)).toEqual([1, 3, 2])
    expect(view.text()).toContain('最新内容')
    expect(view.text()).not.toContain('越界')
  })

  it('知识库名校验失败时不提交，保存后只刷新一次列表和知识库', async () => {
    const view = mountLibrary()
    await flushPromises()
    await view.get('[aria-label="新建知识库"]').trigger('click')
    await view.get('form').trigger('submit')
    expect(view.text()).toContain('请输入知识库名称')
    expect(api.createNotebookApi).not.toHaveBeenCalled()
    await view.get('form input').setValue(' 高等数学 ')
    await view.get('[aria-label="松绿色"]').trigger('click')
    await view.get('form').trigger('submit')
    await flushPromises()
    expect(api.createNotebookApi).toHaveBeenCalledWith({ name: '高等数学', color: 'green' })
    expect(api.getNoteCatalogApi).toHaveBeenCalledTimes(2)
    expect(api.getNotebooksApi).toHaveBeenCalledTimes(2)
    expect(view.find('form').exists()).toBe(false)
  })
})
