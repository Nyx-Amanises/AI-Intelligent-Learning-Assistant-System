import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import BookmarkedResourcesPanel from '@/components/resources/BookmarkedResourcesPanel.vue'
import type { ResourceVO } from '@/api/modules/resource'

const mocks = vi.hoisted(() => ({ page: vi.fn(), bookmark: vi.fn(), push: vi.fn(), success: vi.fn(), error: vi.fn() }))
vi.mock('@/api/modules/resource', () => ({ getResourcePageApi: mocks.page, setResourceBookmarkApi: mocks.bookmark }))
vi.mock('vue-router', () => ({ useRouter: () => ({ push: mocks.push }) }))
vi.mock('element-plus', () => ({ ElMessage: { success: mocks.success, error: mocks.error } }))

const resource = (id: number, materialId?: number) =>
  ({ id, title: `教材${id}`, bookmarked: true, materialId }) as ResourceVO
const response = (records: ResourceVO[]) => ({ data: { data: { records, total: records.length } } })
const createPanel = () =>
  mount(BookmarkedResourcesPanel, {
    global: {
      stubs: {
        ResourceCard: {
          props: ['item', 'bookmarkLoading'],
          emits: ['open', 'toggle-bookmark'],
          template:
            '<li><button class="open" @click="$emit(\'open\', item)">{{ item.title }}</button><button class="remove" :disabled="bookmarkLoading" @click="$emit(\'toggle-bookmark\', item)">取消收藏</button></li>'
        },
        EmptyState: { props: ['title'], template: '<div>{{ title }}<slot /></div>' },
        ElInput: true,
        ElPagination: true,
        ElButton: { template: '<button><slot /></button>' }
      }
    }
  })

beforeEach(() => {
  mocks.page.mockReset()
  mocks.bookmark.mockReset()
  mocks.page.mockResolvedValue(response([resource(1, 91), resource(2)]))
})

describe('资料库的收藏资料', () => {
  it('loads persisted bookmarks and opens hosted material or external resource in the correct reader', async () => {
    const panel = createPanel()
    await flushPromises()
    expect(mocks.page).toHaveBeenCalledWith(expect.objectContaining({ bookmarkedOnly: true }))
    await panel.findAll('.open')[0].trigger('click')
    expect(mocks.push).toHaveBeenLastCalledWith({
      path: '/materials',
      query: { view: 'library', collection: 'bookmarks', materialId: '91' }
    })
    await panel.findAll('.open')[1].trigger('click')
    expect(mocks.push).toHaveBeenLastCalledWith({ path: '/resources', query: { tab: 'bookmarks', resourceId: '2' } })
    panel.unmount()
  })

  it('blocks repeated removal until saved and refreshes the collection without deleting the imported copy', async () => {
    let finish!: () => void
    mocks.bookmark.mockReturnValue(
      new Promise<void>((resolve) => {
        finish = resolve
      })
    )
    const panel = createPanel()
    await flushPromises()
    await panel.find('.remove').trigger('click')
    expect(panel.find('.remove').attributes('disabled')).toBeDefined()
    await panel.find('.remove').trigger('click')
    expect(mocks.bookmark).toHaveBeenCalledTimes(1)
    expect(mocks.bookmark).toHaveBeenCalledWith(1, false)
    mocks.page.mockResolvedValue(response([resource(2)]))
    finish()
    await flushPromises()
    expect(panel.text()).not.toContain('教材1')
    expect(mocks.success).toHaveBeenCalledWith('已取消收藏，学习资料仍会保留')
    panel.unmount()
  })

  it('retains the resource and reports a failed save so the user can retry', async () => {
    mocks.bookmark.mockRejectedValue(new Error('offline'))
    const panel = createPanel()
    await flushPromises()
    await panel.find('.remove').trigger('click')
    await flushPromises()
    expect(panel.text()).toContain('教材1')
    expect(panel.find('.remove').attributes('disabled')).toBeUndefined()
    expect(mocks.error).toHaveBeenCalledWith('取消收藏失败，请重试')
    panel.unmount()
  })
})
