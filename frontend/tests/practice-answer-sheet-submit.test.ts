import { reactive } from 'vue'
import { flushPromises, mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import PracticeAnswerSheet from '@/components/practice/PracticeAnswerSheet.vue'
import {
  countAnswered,
  formatAnswer,
  groupAnswers,
  joinMultiAnswer,
  MAX_PRACTICE_ANSWER_LENGTH,
  questionNavStatus,
  type PracticeAnswer,
  type PracticeDetail
} from '@/components/practice/practiceHelpers'
import {
  getPracticeDraftKey,
  PRACTICE_ACTIVE_DRAFT_KEY,
  readActiveDraftSessionId,
  readDraftAnswers
} from '@/utils/practiceDraft'
import PracticeView from '@/views/PracticeView.vue'

const deferred = <T>() => {
  let resolve!: (value: T) => void
  let reject!: (reason?: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

const mockRoute = reactive<{
  path: string
  query: Record<string, string>
  hash: string
}>({
  path: '/practice',
  query: {},
  hash: ''
})

const mockRouter = {
  push: vi.fn(),
  replace: vi.fn((location: { path?: string; query?: Record<string, string> }) => {
    if (location.query) {
      mockRoute.query = { ...location.query }
    }
    return Promise.resolve()
  })
}

const {
  mockGetPracticePageApi,
  mockGetPracticeDetailApi,
  mockSubmitPracticeApi,
  mockSubmitPracticeReviewTaskApi,
  mockWaitAiTaskApi,
  mockStartPracticeApi,
  mockDeletePracticeApi,
  mockRenamePracticeApi,
  mockConfirmDanger,
  mockElMessage
} = vi.hoisted(() => ({
  mockGetPracticePageApi: vi.fn(),
  mockGetPracticeDetailApi: vi.fn(),
  mockSubmitPracticeApi: vi.fn(),
  mockSubmitPracticeReviewTaskApi: vi.fn(),
  mockWaitAiTaskApi: vi.fn(),
  mockStartPracticeApi: vi.fn(),
  mockDeletePracticeApi: vi.fn(),
  mockRenamePracticeApi: vi.fn(),
  mockConfirmDanger: vi.fn(),
  mockElMessage: {
    success: vi.fn(),
    warning: vi.fn(),
    error: vi.fn(),
    info: vi.fn()
  }
}))

vi.mock('vue-router', async (importOriginal) => {
  const actual = await importOriginal<typeof import('vue-router')>()
  return {
    ...actual,
    useRoute: () => mockRoute,
    useRouter: () => mockRouter,
    onBeforeRouteLeave: vi.fn(),
    RouterLink: {
      props: ['to'],
      template: '<a><slot /></a>'
    }
  }
})

vi.mock('element-plus', () => ({
  ElMessage: mockElMessage
}))

vi.mock('@/utils/confirm', () => ({
  confirmDanger: (...args: unknown[]) => mockConfirmDanger(...args)
}))

vi.mock('@/composables/useAssistantContext', () => ({
  useAssistantContext: () => ({
    sync: vi.fn().mockResolvedValue(undefined)
  })
}))

vi.mock('@/api/modules/ai', () => ({
  submitPracticeReviewTaskApi: mockSubmitPracticeReviewTaskApi,
  waitAiTaskApi: mockWaitAiTaskApi
}))

vi.mock('@/api/modules/practice', () => ({
  getPracticePageApi: (...args: unknown[]) => mockGetPracticePageApi(...args),
  getPracticeDetailApi: (...args: unknown[]) => mockGetPracticeDetailApi(...args),
  submitPracticeApi: (...args: unknown[]) => mockSubmitPracticeApi(...args),
  startPracticeApi: (...args: unknown[]) => mockStartPracticeApi(...args),
  deletePracticeApi: (...args: unknown[]) => mockDeletePracticeApi(...args),
  renamePracticeApi: (...args: unknown[]) => mockRenamePracticeApi(...args)
}))

const sampleAnswers: PracticeAnswer[] = [
  {
    questionId: 301,
    questionType: 'SHORT',
    stemText: '简述导数的几何意义'
  },
  {
    questionId: 101,
    questionType: 'SINGLE',
    stemText: '1 + 1 = ?',
    optionA: '1',
    optionB: '2',
    optionC: '3',
    optionD: '4'
  },
  {
    questionId: 201,
    questionType: 'MULTIPLE',
    stemText: '以下哪些是质数？',
    optionA: '2',
    optionB: '3',
    optionC: '4',
    optionD: '5'
  }
]

const buildPracticeDetail = (overrides: Partial<PracticeDetail> = {}): PracticeDetail => ({
  sessionId: 501,
  sessionName: '高数第一章专项练习',
  sessionStatus: 'IN_PROGRESS',
  questionSetId: 12,
  materialId: 8,
  totalQuestions: 2,
  totalScore: 100,
  answers: [
    {
      questionId: 101,
      questionType: 'SINGLE',
      stemText: '极限 lim(x->0) sin(x)/x 等于？',
      optionA: '0',
      optionB: '1',
      optionC: '∞',
      optionD: '不存在',
      userAnswer: ''
    },
    {
      questionId: 102,
      questionType: 'SHORT',
      stemText: '说明连续与可导的关系',
      userAnswer: ''
    }
  ],
  ...overrides
})

const mountPracticeView = () =>
  mount(PracticeView, {
    global: {
      stubs: {
        RouterLink: {
          props: ['to'],
          template: '<a><slot /></a>'
        },
        AppIcon: true,
        EmptyState: true,
        RenameDialog: true,
        StatusPill: true,
        PracticeHistoryList: true,
        'el-button': {
          template: '<button type="button" @click="$emit(\'click\')"><slot /></button>'
        },
        'el-skeleton': true,
        PracticePaper: {
          name: 'PracticePaper',
          props: ['answerForm', 'submitting', 'submitted', 'answeredCount', 'unansweredCount', 'reviewError'],
          emits: ['update:answerForm', 'submit', 'back', 'restart', 'rename', 'retryReview'],
          template: `
            <div class="practice-paper-stub">
              <button class="submit-btn" type="button" :disabled="submitting || submitted" @click="$emit('submit')">
                提交试卷
              </button>
            </div>
          `
        }
      }
    }
  })

describe('答题卡分组状态与草稿工具', () => {
  it('groupAnswers 应按单选→多选→判断→简答排序并连续编号，答案格式化正确', () => {
    const sections = groupAnswers(sampleAnswers)
    expect(sections.map((s) => s.type)).toEqual(['SINGLE', 'MULTIPLE', 'SHORT'])
    expect(sections.flatMap((s) => s.items.map((item) => [item.questionId, item.globalIndex]))).toEqual([
      [101, 1],
      [201, 2],
      [301, 3]
    ])
    expect(joinMultiAnswer(['d', 'a', 'A', 'b'])).toBe('A,B,D')
    expect(formatAnswer(sampleAnswers[2], 'A,B')).toBe('A. 2 / B. 3')
    expect(countAnswered(sampleAnswers, { 101: 'B', 201: '  ', 301: '切线斜率' })).toBe(2)
  })

  it('PracticeAnswerSheet 应准确展示已作答/判分样式并在点击题号时发出 select 事件', async () => {
    const sections = groupAnswers([
      { questionId: 1, questionType: 'SINGLE', isCorrect: true },
      { questionId: 2, questionType: 'SINGLE', isCorrect: false },
      { questionId: 3, questionType: 'SHORT', reviewMode: 'AI_PENDING' }
    ])

    // 未交卷态
    const wrapper = mount(PracticeAnswerSheet, {
      props: {
        sections,
        answerForm: { 1: 'A', 2: '' },
        submitted: false,
        activeQuestionId: 1,
        answeredCount: 1,
        totalQuestions: 3
      }
    })
    const buttons = wrapper.findAll('button.practice-paper-sidebar__item')
    expect(buttons).toHaveLength(3)
    expect(buttons[0].classes()).toContain('practice-paper-sidebar__item--active')
    expect(buttons[0].classes()).toContain('practice-paper-sidebar__item--done')
    expect(buttons[1].classes()).not.toContain('practice-paper-sidebar__item--done')
    expect(buttons[0].attributes('aria-label')).toContain('已作答')
    expect(buttons[1].attributes('aria-label')).toContain('未作答')

    await buttons[2].trigger('click')
    expect(wrapper.emitted('select')).toEqual([[3]])

    // 已交卷态：答对 / 待复习 / AI 评分中
    await wrapper.setProps({ submitted: true })
    expect(buttons[0].classes()).toContain('practice-paper-sidebar__item--correct')
    expect(buttons[1].classes()).toContain('practice-paper-sidebar__item--wrong')
    expect(buttons[2].classes()).not.toContain('practice-paper-sidebar__item--wrong')
    expect(questionNavStatus(sections[1].items[0], {}, true)).toBe('AI 评分中')
  })

  it('practiceDraft 工具应过滤无效题号并正确读写当前活动练习草稿', () => {
    window.localStorage.setItem(PRACTICE_ACTIVE_DRAFT_KEY, '501')
    window.localStorage.setItem(getPracticeDraftKey(501), JSON.stringify({ 101: 'B', invalid: 'x', 102: null }))
    expect(readActiveDraftSessionId()).toBe(501)
    expect(readDraftAnswers(501)).toEqual({ 101: 'B' })

    window.localStorage.setItem(PRACTICE_ACTIVE_DRAFT_KEY, '-1')
    expect(readActiveDraftSessionId()).toBe(0)
  })
})

describe('练习页交卷防重、草稿清理与切题保护', () => {
  beforeEach(() => {
    mockRoute.path = '/practice'
    mockRoute.query = { sessionId: '501' }
    mockRoute.hash = ''
    mockRouter.push.mockReset()
    mockRouter.replace.mockClear()
    mockGetPracticePageApi.mockResolvedValue({ data: { data: { records: [], total: 0 } } })
    mockGetPracticeDetailApi.mockReset()
    mockSubmitPracticeApi.mockReset()
    mockSubmitPracticeReviewTaskApi.mockReset()
    mockWaitAiTaskApi.mockReset()
    mockConfirmDanger.mockReset()
    mockElMessage.success.mockReset()
    mockElMessage.warning.mockReset()
    mockElMessage.error.mockReset()
  })

  it('在途交卷时连续触发 submit 不应重复调用 submitPracticeApi，交卷成功后应清理本地草稿', async () => {
    const detail = buildPracticeDetail()
    window.localStorage.setItem(PRACTICE_ACTIVE_DRAFT_KEY, '501')
    window.localStorage.setItem(getPracticeDraftKey(501), JSON.stringify({ 101: 'B', 102: '可导必连续' }))

    mockGetPracticeDetailApi.mockResolvedValue({ data: { data: detail } })
    const submitDeferred = deferred<{ data: { data: PracticeDetail } }>()
    mockSubmitPracticeApi.mockReturnValue(submitDeferred.promise)

    const wrapper = mountPracticeView()
    await flushPromises()

    const paper = wrapper.findComponent({ name: 'PracticePaper' })
    expect(paper.props('answeredCount')).toBe(2)

    // 连续触发两次交卷事件（模拟双击或并发触发）
    paper.vm.$emit('submit')
    paper.vm.$emit('submit')
    await flushPromises()

    expect(mockSubmitPracticeApi).toHaveBeenCalledTimes(1)
    expect(mockSubmitPracticeApi).toHaveBeenCalledWith(501, [
      { questionId: 101, userAnswer: 'B' },
      { questionId: 102, userAnswer: '可导必连续' }
    ])
    expect(paper.props('submitting')).toBe(true)

    // 交卷返回后，本地草稿被清空且再次触发 submit 不会重复提交
    submitDeferred.resolve({
      data: {
        data: buildPracticeDetail({
          sessionStatus: 'SUBMITTED',
          answers: detail.answers?.map((item) => ({ ...item, isCorrect: true }))
        })
      }
    })
    await flushPromises()

    expect(window.localStorage.getItem(getPracticeDraftKey(501))).toBeNull()
    expect(window.localStorage.getItem(PRACTICE_ACTIVE_DRAFT_KEY)).toBeNull()
    expect(paper.props('submitted')).toBe(true)

    paper.vm.$emit('submit')
    await flushPromises()
    expect(mockSubmitPracticeApi).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })

  it('交卷后直接跟踪服务端返回的任务，不重复派单，完成后刷新成绩', async () => {
    const pending = buildPracticeDetail({
      sessionStatus: 'SUBMITTED',
      reviewTaskId: 74,
      answers: [{ questionId: 102, questionType: 'SHORT', reviewMode: 'AI_PENDING' }]
    })
    mockConfirmDanger.mockResolvedValue(true)
    mockGetPracticeDetailApi
      .mockResolvedValueOnce({ data: { data: buildPracticeDetail() } })
      .mockResolvedValueOnce({ data: { data: { ...pending, answers: [{ questionId: 102, reviewMode: 'AI' }] } } })
    mockSubmitPracticeApi.mockResolvedValue({ data: { data: pending } })
    mockWaitAiTaskApi.mockResolvedValue({ data: { data: { id: 74, status: 'SUCCESS' } } })
    const wrapper = mountPracticeView()
    await flushPromises()
    wrapper.findComponent({ name: 'PracticePaper' }).vm.$emit('submit')
    await flushPromises()
    expect(mockWaitAiTaskApi).toHaveBeenCalledWith(74, 20000)
    expect(mockSubmitPracticeReviewTaskApi).not.toHaveBeenCalled()
    expect(mockGetPracticeDetailApi).toHaveBeenCalledTimes(2)
    expect(mockElMessage.success).toHaveBeenCalledWith('简答题评分已完成')
    wrapper.unmount()
  })

  it('取消后的评分不自动重派，用户可手动恢复，切题后不显示旧任务的结果', async () => {
    const pending = buildPracticeDetail({
      sessionStatus: 'SUBMITTED',
      reviewTaskId: 74,
      answers: [{ questionId: 102, questionType: 'SHORT', reviewMode: 'AI_PENDING' }]
    })
    mockGetPracticeDetailApi.mockImplementation((sessionId: number) =>
      Promise.resolve({ data: { data: sessionId === 501 ? pending : buildPracticeDetail({ sessionId }) } })
    )
    const retried = deferred<{ data: { data: { id: number; status: string } } }>()
    mockWaitAiTaskApi
      .mockResolvedValueOnce({ data: { data: { id: 74, status: 'CANCELLED', errorMessage: '已取消' } } })
      .mockReturnValueOnce(retried.promise)
    mockSubmitPracticeReviewTaskApi.mockResolvedValue({ data: { data: { id: 75 } } })
    const wrapper = mountPracticeView()
    await flushPromises()
    expect(mockSubmitPracticeReviewTaskApi).not.toHaveBeenCalled()
    const paper = wrapper.findComponent({ name: 'PracticePaper' })
    expect(paper.props('reviewError')).toContain('已取消')
    paper.vm.$emit('retryReview')
    await flushPromises()
    expect(mockSubmitPracticeReviewTaskApi).toHaveBeenCalledWith(501)
    expect(mockWaitAiTaskApi).toHaveBeenCalledWith(75, 20000)
    mockRoute.query = { sessionId: '502' }
    await flushPromises()
    retried.resolve({ data: { data: { id: 75, status: 'SUCCESS' } } })
    await flushPromises()
    expect(mockGetPracticeDetailApi).toHaveBeenLastCalledWith(502)
    expect(mockElMessage.success).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('确认弹窗等待期间切换到了另一份练习，原练习确认后绝不应误交卷', async () => {
    mockGetPracticeDetailApi.mockImplementation((sessionId: number) =>
      Promise.resolve({ data: { data: buildPracticeDetail({ sessionId }) } })
    )
    const confirmDeferred = deferred<boolean>()
    mockConfirmDanger.mockReturnValue(confirmDeferred.promise)

    const wrapper = mountPracticeView()
    await flushPromises()

    const paper = wrapper.findComponent({ name: 'PracticePaper' })
    paper.vm.$emit('submit')
    await flushPromises()
    expect(mockConfirmDanger).toHaveBeenCalledTimes(1)

    // 在弹窗尚未关闭前，路由切换到了另一份练习 502
    mockRoute.query = { sessionId: '502' }
    await flushPromises()

    confirmDeferred.resolve(true)
    await flushPromises()

    expect(mockSubmitPracticeApi).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('简答题答案超过字符上限时应阻止交卷并提示定位到超长题目', async () => {
    const detail = buildPracticeDetail()
    const tooLong = '答'.repeat(MAX_PRACTICE_ANSWER_LENGTH + 1)
    window.localStorage.setItem(getPracticeDraftKey(501), JSON.stringify({ 101: 'B', 102: tooLong }))
    mockGetPracticeDetailApi.mockResolvedValue({ data: { data: detail } })

    const wrapper = mountPracticeView()
    await flushPromises()

    const paper = wrapper.findComponent({ name: 'PracticePaper' })
    paper.vm.$emit('submit')
    await flushPromises()

    expect(mockSubmitPracticeApi).not.toHaveBeenCalled()
    expect(mockElMessage.warning).toHaveBeenCalledWith(expect.stringContaining(`${MAX_PRACTICE_ANSWER_LENGTH}`))
    wrapper.unmount()
  })
})
