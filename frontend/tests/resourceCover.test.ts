import { mount } from '@vue/test-utils'
import { expect, it } from 'vitest'
import ResourceCover from '@/components/resources/ResourceCover.vue'

it('uses the matching publisher cover, retries the local edition and resets for another book', async () => {
  const local = '/open-books/openstax-writing-guide/cover.webp'
  const cover = mount(ResourceCover, { props: { title: 'Writing Guide with Handbook', subject: '大学英语', coverUrl: local } })
  expect(cover.get('img').attributes('src')).toBe('https://he.kendallhunt.com/sites/default/files/product_images_small/1501337.jpg')
  await cover.get('img').trigger('error')
  expect(cover.get('img').attributes('src')).toBe(local)
  await cover.get('img').trigger('error')
  expect(cover.find('img').exists()).toBe(false)
  expect(cover.get('svg').isVisible()).toBe(true)
  await cover.setProps({ coverUrl: 'blob:https://example.org/custom-cover' })
  expect(cover.get('img').attributes('src')).toBe('blob:https://example.org/custom-cover')
})
