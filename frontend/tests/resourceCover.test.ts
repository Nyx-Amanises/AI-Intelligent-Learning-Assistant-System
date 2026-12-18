import { mount } from '@vue/test-utils'
import { expect, it } from 'vitest'
import ResourceCover from '@/components/resources/ResourceCover.vue'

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
