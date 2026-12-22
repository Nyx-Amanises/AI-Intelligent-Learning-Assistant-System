import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import AssistantClarificationCard from '@/components/assistant/AssistantClarificationCard.vue'
import AssistantGenerativeCards from '@/components/assistant/AssistantGenerativeCards.vue'
import LearningNoteContent from '@/components/LearningNoteContent.vue'
import { parseActionCardSpec } from '@/utils/assistantActionCard'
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
    expect(wrapper.find('.gen-book-card__cover img').attributes('src')).toBe('/open-books/think-python/cover.webp')
    expect(wrapper.text()).toContain('导入资料库')
    expect(wrapper.text()).toContain('今日尚未打卡')
    expect(wrapper.text()).toContain('错题本')

    // 点击行内一键导入
    await wrapper.find('.gen-book-card button.gen-btn--primary').trigger('click')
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

  it('支持 [[card:resource:ID]] 在重点推荐段落下方原位渲染单本卡片，并与 [[card:resources]] 自动去重', () => {
    const markdown = [
      '最匹配的是《操作系统》考研复习：',
      '',
      '[[card:resource:1571]]',
      '',
      '其余补充教材如下：',
      '',
      '[[card:resources]]'
    ].join('\n')
    expect(stripInlineCardMarkers(markdown)).toBe('最匹配的是《操作系统》考研复习：\n\n其余补充教材如下：')

    const tools = [
      {
        id: 21,
        toolName: 'study_resource.recommend',
        status: 'SUCCESS',
        toolResultJson: JSON.stringify({
          resources: [
            { id: 1571, title: '《操作系统》考研复习', subject: '操作系统', pageCount: 280 },
            { id: 1064, title: 'MIT 6.S081 xv6-riscv', subject: '计算机科学', pageCount: 112 }
          ]
        })
      }
    ]

    const wrapper = mount(LearningNoteContent, {
      global: { stubs: { RouterLink: { template: '<a><slot /></a>' } } },
      props: { text: markdown, toolCalls: tools }
    })

    const children = wrapper.find('.learning-note').element.children
    // 段落1 -> 单本重点卡片（仅 #1571，无顶部书架标题）-> 段落2 -> 剩余书架（仅 #1064）
    expect(children[0].textContent).toContain('最匹配的是《操作系统》考研复习')
    expect(children[1].textContent).toContain('《操作系统》考研复习')
    expect(children[1].textContent).not.toContain('MIT 6.S081')
    expect(children[1].querySelector('.gen-shelf__head')).toBeNull()
    expect(children[2].textContent).toContain('其余补充教材如下')
    expect(children[3].textContent).toContain('MIT 6.S081')
    expect(children[3].textContent).not.toContain('《操作系统》考研复习')
  })
})

describe('ui:action 通用横排动作卡片与流式防闪烁骨架', () => {
  it('严格校验白名单动作与安全路由，拦截管理页、外链与非法参数', () => {
    expect(
      parseActionCardSpec({
        title: '学习偏好',
        description: '调整主题与重排图片大小',
        icon: 'sliders',
        buttonLabel: '去设置',
        actionType: 'open_settings'
      })
    ).toMatchObject({
      title: '学习偏好',
      path: '/profile',
      query: { view: 'preferences' },
      icon: 'sliders',
      buttonLabel: '去设置'
    })

    expect(
      parseActionCardSpec({
        title: '个人资料库',
        actionType: 'navigate',
        target: '/materials',
        query: { view: 'library', materialId: '12', evil: '1', taskId: 'abc' }
      })
    ).toMatchObject({
      path: '/materials',
      query: { view: 'library', materialId: '12' }
    })

    expect(parseActionCardSpec({ actionType: 'navigate', target: '/ai-config' })).toBeNull()
    expect(parseActionCardSpec({ actionType: 'navigate', target: 'https://evil.example' })).toBeNull()
    expect(parseActionCardSpec({ actionType: 'delete_material', title: '删除' })).toBeNull()
    expect(parseActionCardSpec({ actionType: 'import_resource', resourceId: 0 })).toBeNull()
    expect(parseActionCardSpec({ actionType: 'send_prompt', title: '空提示' })).toBeNull()
  })

  it('在正文中原位渲染 ui:action 横排卡片，支持 send_prompt / checkin / import_resource 交互并在复制纯文本时剥离 JSON', async () => {
    const markdown = [
      '可以先调整一下阅读偏好：',
      '```ui:action',
      '{"title":"学习偏好","description":"调整重排图片默认大小","icon":"sliders","buttonLabel":"去设置","actionType":"open_settings"}',
      '```',
      '设置好后，点下面的按钮我直接继续帮你出题：',
      '```ui:action',
      '{"title":"随堂巩固","description":"根据本章知识点生成 5 道选择题","icon":"quiz","buttonLabel":"立即出题","actionType":"send_prompt","prompt":"请帮我生成 5 道本章选择题"}',
      '```',
      '也可以顺手完成今日打卡：',
      '```ui:action',
      '{"title":"每日打卡","description":"延续连续学习记录","icon":"flame","buttonLabel":"打卡","actionType":"checkin"}',
      '```',
      '顺便导入这本教材：',
      '```ui:action',
      '{"title":"Hello 算法","description":"数据结构与算法图解","icon":"book-open","buttonLabel":"导入","actionType":"import_resource","resourceId":8}',
      '```',
      '```ui:action',
      '{"title":"危险操作","actionType":"navigate","target":"/admin/system"}',
      '```'
    ].join('\n\n')

    expect(stripInlineCardMarkers(markdown)).not.toContain('ui:action')
    expect(stripInlineCardMarkers(markdown)).toContain('可以先调整一下阅读偏好')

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
      props: { text: markdown }
    })

    const cards = wrapper.findAll('.gen-ui--action')
    // 危险操作卡片被白名单拦截，不会渲染
    expect(cards).toHaveLength(4)
    expect(wrapper.text()).not.toContain('危险操作')
    expect(wrapper.text()).not.toContain('"actionType"')
    expect(
      capturedLinks.some(
        (to) =>
          typeof to === 'object' &&
          to !== null &&
          (to as { path?: string; query?: Record<string, string> }).path === '/profile' &&
          (to as { query?: Record<string, string> }).query?.view === 'preferences' &&
          (to as { query?: Record<string, string> }).query?.from === 'assistant'
      )
    ).toBe(true)

    // 点击 send_prompt 按钮
    await cards[1].get('button.gen-ui__action-btn').trigger('click')
    expect(wrapper.emitted('actionPrompt')?.[0]).toEqual(['请帮我生成 5 道本章选择题'])
    expect(cards[1].get('button.gen-ui__action-btn').text()).toContain('已发送')

    // 点击 checkin 按钮
    await cards[2].get('button.gen-ui__action-btn').trigger('click')
    await flushPromises()
    expect(mocks.submitCheckin).toHaveBeenCalledTimes(1)
    expect(cards[2].get('button.gen-ui__action-btn').text()).toContain('已打卡')

    // 点击 import_resource 按钮
    await cards[3].get('button.gen-ui__action-btn').trigger('click')
    await flushPromises()
    expect(mocks.importResource).toHaveBeenCalledWith(8)
    expect(cards[3].text()).toContain('去阅读')

    wrapper.unmount()
  })

  it('流式生成未闭合的 ui:action 或 [[card:*]] 片段时渲染骨架占位，避免闪烁原始 JSON', async () => {
    const partialAction = '请先连接学习偏好：\n\n```ui:action\n{"title":"学习偏好","descr'
    const wrapper = mount(LearningNoteContent, {
      props: { text: partialAction, streaming: true }
    })

    expect(wrapper.find('.learning-note__card-skeleton.is-action').exists()).toBe(true)
    expect(wrapper.text()).toContain('请先连接学习偏好')
    expect(wrapper.text()).not.toContain('{"title"')

    await wrapper.setProps({ text: '推荐这本资料：\n\n[[card:resou', streaming: true })
    expect(wrapper.find('.learning-note__card-skeleton').exists()).toBe(true)
    expect(wrapper.text()).not.toContain('[[card:')

    // 结束后若仍未闭合，按普通 Markdown 兜底不吞内容
    await wrapper.setProps({ text: partialAction, streaming: false })
    expect(wrapper.find('.learning-note__card-skeleton').exists()).toBe(false)

    wrapper.unmount()
  })
})
