import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { expect, it, vi } from 'vitest'
import { getMaterialCoverApi } from '@/api/modules/material'
import { useUserStore } from '@/stores/user'
import MaterialCover from '@/components/resources/MaterialCover.vue'
import ResourceCover from '@/components/resources/ResourceCover.vue'

vi.mock('@/api/modules/material', () => ({ getMaterialCoverApi: vi.fn() }))

it('导入的公共教材沿用托管封面，仅当前资料的私有地址请求鉴权接口', async () => {
  const pinia = createPinia()
  useUserStore(pinia).setLogin('login', { id: 7 })
  const publicUrl = '/api/resources/files/book-1234abcd/cover.jpg'
  const view = mount(MaterialCover, {
    global: { plugins: [pinia] },
    props: { materialId: 9, title: '教材', coverUrl: publicUrl }
  })
  expect(view.get('img').attributes('src')).toBe(publicUrl)
  await view.setProps({ coverUrl: '/api/material/10/cover?v=pdf-page' })
  expect(view.find('img').exists()).toBe(false)
  expect(getMaterialCoverApi).not.toHaveBeenCalled()

  vi.mocked(getMaterialCoverApi).mockRejectedValueOnce(new Error('图片读取失败'))
  await view.setProps({ coverUrl: '/api/material/9/cover?v=pdf-page' })
  await flushPromises()
  expect(getMaterialCoverApi).toHaveBeenCalledWith(9, expect.any(AbortSignal))
  expect(view.get('svg').isVisible()).toBe(true)
  await view.setProps({ coverUrl: publicUrl })
  expect(view.get('img').attributes('src')).toBe(publicUrl)
  expect(getMaterialCoverApi).toHaveBeenCalledTimes(1)
  view.unmount()
})

it('uses local PDF first-page covers directly for OpenStax books and retries local fallback for publisher covers', async () => {
  const openstaxLocal = '/open-books/openstax-writing-guide/cover.webp'
  const openstax = mount(ResourceCover, {
    props: { title: 'Writing Guide with Handbook', subject: '大学英语', coverUrl: openstaxLocal }
  })
  expect(openstax.get('img').attributes('src')).toBe(openstaxLocal)

  const local = '/open-books/think-java-2e/cover.webp'
  const cover = mount(ResourceCover, { props: { title: 'Think Java 2e', subject: '计算机', coverUrl: local } })
  expect(cover.get('img').attributes('src')).toBe(
    'https://greenteapress.com/wp/wp-content/uploads/2020/06/think_java_covr_large-229x300.png'
  )
  await cover.get('img').trigger('error')
  expect(cover.get('img').attributes('src')).toBe(local)
  await cover.get('img').trigger('error')
  expect(cover.find('img').exists()).toBe(false)
  expect(cover.get('svg').isVisible()).toBe(true)
  await cover.setProps({ coverUrl: 'blob:https://example.org/custom-cover' })
  expect(cover.get('img').attributes('src')).toBe('blob:https://example.org/custom-cover')
  await cover.setProps({ coverUrl: '/api/resources/files/book-1234abcd/cover.jpg' })
  expect(cover.get('img').attributes('src')).toBe('/api/resources/files/book-1234abcd/cover.jpg')
})
