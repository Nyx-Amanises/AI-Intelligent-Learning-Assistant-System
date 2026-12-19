import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import AssistantClarificationCard from '@/components/assistant/AssistantClarificationCard.vue'
import AssistantGenerativeCards from '@/components/assistant/AssistantGenerativeCards.vue'
import LearningNoteContent from '@/components/LearningNoteContent.vue'
import { extractInlineCardKeys, stripInlineCardMarkers } from '@/utils/assistantInlineCards'

const mocks = vi.hoisted(() => ({
  importResource: vi.fn(),
  submitCheckin: vi.fn(),
  msgSuccess: vi.fn(),
  msgError: vi.fn()
}))

vi.mock('element-plus', () => ({
  ElMessage: {
    success: mocks.msgSuccess,
    error: mocks.msgError,
    warning: vi.fn(),
    info: vi.fn()
  }
}))

vi.mock('@/api/modules/resource', () => ({
  importResourceApi: mocks.importResource
}))

vi.mock('@/api/modules/checkin', () => ({
  submitDailyCheckinApi: mocks.submitCheckin
}))

beforeEach(() => {
  mocks.importResource.mockResolvedValue({ data: { data: { materialId: 99 } } })
  mocks.submitCheckin.mockResolvedValue({
    data: {
      data: {
        checkedInToday: true,
        currentStreak: 4,
        longestStreak: 7,
        totalDays: 10
      }
    }
  })
})

describe('AssistantClarificationCard 结构化反问单选/多选卡片', () => {
  it('支持多选勾选多个选项、附加自定义说明并提交汇总文本', async () => {
    const wrapper = mount(AssistantClarificationCard, {
      props: {
        spec: {
          question: '你想优先复习哪些主题？',
          description: '支持多选',
          selectionMode: 'multiple',
          allowCustomInput: true,
          confirmLabel: '开始整理',
          options: [
            { id: 'os', label: '操作系统', description: '进程与内存', badge: '推荐' },
            { id: 'net', label: '计算机网络', description: 'TCP/IP 协议' },
            { id: 'db', label: '数据库系统', description: '索引与事务' }
          ]
        }
      }
    })

    const options = wrapper.findAll('.clarify-option')
    expect(options).toHaveLength(3)
    await options[0].trigger('click')
    await options[2].trigger('click')
    await wrapper.find('.clarify-card__custom input').setValue('重点看期末高频考点')
    await wrapper.find('.clarify-card__submit').trigger('click')

    const emitted = wrapper.emitted('submit')
    expect(emitted).toBeTruthy()
    expect(emitted?.[0]?.[0]).toBe('我选择：操作系统、数据库系统；补充说明：重点看期末高频考点')
    expect(wrapper.classes()).toContain('is-locked')
  })

  it('单选模式下切换选项仅保留最新一项', async () => {
    const wrapper = mount(AssistantClarificationCard, {
      props: {
        spec: {
          question: '选择目标难度',
          selectionMode: 'single',
          allowCustomInput: false,
          options: [
            { id: 'easy', label: '基础入门' },
            { id: 'hard', label: '期末拔高' }
          ]
        }
      }
    })

    const options = wrapper.findAll('.clarify-option')
    await options[0].trigger('click')
    await options[1].trigger('click')
    await wrapper.find('.clarify-card__submit').trigger('click')

    expect(wrapper.emitted('submit')?.[0]?.[0]).toBe('我选择：期末拔高')
  })
})

describe('AssistantGenerativeCards 系统融合交互卡片', () => {
  it('根据工具执行结果渲染找资料资源卡片（含封面与一键导入）、每日打卡与页面跳转卡片', async () => {
    const wrapper = mount(AssistantGenerativeCards, {
      global: {
        stubs: {
          RouterLink: {
            props: ['to'],
            template: '<a class="router-link-stub"><slot /></a>'
          }
        }
      },
      props: {
        tools: [
          {
            id: 1,
            toolName: 'study_resource.recommend',
            status: 'SUCCESS',
            toolResultJson: JSON.stringify({
              resources: [
                {
                  id: 12,
                  title: 'Think Python',
                  subject: '编程',
                  author: 'Allen Downey',
                  coverUrl: '/open-books/think-python/cover.webp',
                  pageCount: 280
                }
              ]
            })
          },
          {
            id: 2,
            toolName: 'study_checkin.manage',
            status: 'SUCCESS',
            toolResultJson: JSON.stringify({
              checkedInToday: false,
              currentStreak: 3,
              longestStreak: 7,
              totalDays: 9
            })
          },
          {
            id: 3,
            toolName: 'app.navigate',
            status: 'SUCCESS',
            toolResultJson: JSON.stringify({
              path: '/wrong-questions',
              query: {},
              label: '错题本',
              description: '集中复盘高频错题'
            })
          }
        ]
      }
    })

    expect(wrapper.text()).toContain('Think Python')
    expect(wrapper.find('.gen-resource-item__cover img').attributes('src')).toBe('/open-books/think-python/cover.webp')
    expect(wrapper.text()).toContain('一键导入资料库')
    expect(wrapper.text()).toContain('今日尚未打卡')
    expect(wrapper.text()).toContain('错题本')

    // 点击行内一键导入
    await wrapper.find('.gen-resource-item button.gen-btn--primary').trigger('click')
    await flushPromises()
    expect(wrapper.text()).toContain('已在资料库 · 去阅读')
  })

  it('支持在正文 [[card:...]] 位置原位内联渲染工具卡片，并在卡片跳转链接携带 from=assistant', () => {
    const markdown = '先看这本经典教材：\n\n[[card:resources]]\n\n学完后再去错题本复盘：\n\n[[card:nav]]'
    expect(extractInlineCardKeys(markdown)).toEqual(['resources', 'nav'])
    expect(stripInlineCardMarkers(markdown)).toBe('先看这本经典教材：\n\n学完后再去错题本复盘：')

    const tools = [
      {
        id: 11,
        toolName: 'study_resource.recommend',
        status: 'SUCCESS',
        toolResultJson: JSON.stringify({
          resources: [{ id: 8, title: 'Hello 算法', subject: '计算机', pageCount: 348 }]
        })
      },
      {
        id: 12,
        toolName: 'app.navigate',
        status: 'SUCCESS',
        toolResultJson: JSON.stringify({
          path: '/wrong-questions',
          query: {},
          label: '错题本',
          description: '集中复盘高频错题'
        })
      }
    ]

    const capturedLinks: unknown[] = []
    const wrapper = mount(LearningNoteContent, {
      global: {
        stubs: {
          RouterLink: {
            props: ['to'],
            setup(props: { to: unknown }) {
              capturedLinks.push(props.to)
              return {}
            },
            template: '<a class="router-link-stub"><slot /></a>'
          }
        }
      },
      props: {
        text: markdown,
        toolCalls: tools
      }
    })

    const children = wrapper.find('.learning-note').element.children
    // 顺序：段落1 -> 内联资源卡片 -> 段落2 -> 内联导航卡片
    expect(children[0].textContent).toContain('先看这本经典教材')
    expect(children[1].textContent).toContain('Hello 算法')
    expect(children[2].textContent).toContain('学完后再去错题本复盘')
    expect(children[3].textContent).toContain('错题本')
    expect(wrapper.text()).not.toContain('[[card:')
    expect(
      capturedLinks.some(
        (to) =>
          typeof to === 'object' &&
          to !== null &&
          (to as { path?: string; query?: Record<string, string> }).path === '/wrong-questions' &&
          (to as { query?: Record<string, string> }).query?.from === 'assistant'
      )
    ).toBe(true)
  })
})
