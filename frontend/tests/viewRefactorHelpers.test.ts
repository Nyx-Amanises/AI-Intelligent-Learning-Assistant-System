import { describe, expect, it } from 'vitest'
import {
  formatChunking,
  formatEmbeddingProgress,
  formatEmbeddingStatus,
  getEmbeddingActionLabel,
  getProcessingText,
  getTags,
  isProcessingMaterial,
  MATERIAL_TYPES
} from '@/components/materials/materialHelpers'
import {
  buildSampleFormPayload,
  formatLatency,
  formatMetric,
  formatMetricAtK,
  formatNumberList,
  formatRunStatus,
  parseNumberList
} from '@/components/rag/ragEvalHelpers'
import {
  buildDefaultQuestionSetTitle,
  calculateTotalQuestionCount,
  canPracticeQuestionSet,
  canPreviewQuestionSet,
  normalizeKnowledgePoints,
  validateKnowledgeScope
} from '@/components/quiz/quizHelpers'
import {
  allowHttpsUrl,
  formatLicenseLabel,
  formatReadingLabel,
  isOpenStaxSourceUrl,
  resolveOpenBookPdfUrl
} from '@/components/resources/resourceHelpers'

describe('materialHelpers', () => {
  it('parses unique tags and derives processing/embedding helpers', () => {
    expect(getTags(' 高数，线代、高数; 概率 |  ')).toEqual(['高数', '线代', '概率'])
    expect(isProcessingMaterial({ id: 1, title: 'A', parseStatus: 'PROCESSING' })).toBe(true)
    expect(getProcessingText({ id: 1, title: 'A', summaryStatus: 'RUNNING' })).toBe('总结生成中…')
    expect(formatEmbeddingStatus('PARTIAL_FAILED')).toBe('部分失败')
    expect(formatEmbeddingProgress({ id: 1, title: 'A', embeddedSegmentCount: 3, totalSegmentCount: 10 })).toBe(
      '3 / 10 个片段'
    )
    expect(getEmbeddingActionLabel({ id: 1, title: 'A', embeddingStatus: 'FAILED' })).toBe('重新生成向量')
    expect(getEmbeddingActionLabel({ id: 1, title: 'A', embeddingStatus: 'PENDING' })).toBe('生成向量')
    expect(
      formatChunking({ id: 1, title: 'A', chunkStrategy: 'CHAR_WINDOW_V2', chunkSize: 800, chunkOverlap: 120 })
    ).toBe('每段 800 字符，重叠 120 字符')
    expect(MATERIAL_TYPES.map((t) => t.value)).toEqual(expect.arrayContaining(['PPTX', 'MARKDOWN', 'WEB', 'IMAGE']))
  })
})

describe('ragEvalHelpers', () => {
  it('formats metrics, latencies, statuses, and number lists', () => {
    expect(formatMetric(0.856)).toBe('85.6%')
    expect(formatMetric(undefined)).toBe('--')
    expect(formatMetricAtK(0.75, 5, 3)).toBe('—')
    expect(formatMetricAtK(0.75, 5, 5)).toBe('75.0%')
    expect(formatLatency(123.6)).toBe('124 ms')
    expect(formatRunStatus('PARTIAL_FAILED')).toBe('部分失败')
    expect(formatNumberList([12, 18])).toBe('12, 18')
    expect(formatNumberList([])).toBe('--')
  })

  it('parses unique positive integers and validates sample payloads', () => {
    expect(parseNumberList('12, 13， 12  0 -5 abc 18')).toEqual([12, 13, 18])

    expect(
      buildSampleFormPayload({
        queryText: '   ',
        expectedSegmentIdsText: '1',
        expectedPageNosText: '',
        expectedKeywords: '',
        tag: '',
        difficulty: 3,
        note: ''
      }).error
    ).toBe('请填写检索问题')

    expect(
      buildSampleFormPayload({
        queryText: '细胞膜的主要成分是什么？',
        expectedSegmentIdsText: '',
        expectedPageNosText: '',
        expectedKeywords: '',
        tag: '',
        difficulty: 3,
        note: ''
      }).error
    ).toContain('至少填写')

    const valid = buildSampleFormPayload({
      queryText: ' 细胞膜的主要成分是什么？ ',
      expectedSegmentIdsText: '12,13',
      expectedPageNosText: '18',
      expectedKeywords: ' 脂质 ',
      tag: ' 概念 ',
      difficulty: 2,
      note: ''
    })
    expect(valid.payload).toEqual({
      queryText: '细胞膜的主要成分是什么？',
      answerable: true,
      expectedSegmentIds: [12, 13],
      expectedPageNos: [18],
      expectedKeywords: '脂质',
      tag: '概念',
      difficulty: 2,
      sourceType: 'HUMAN',
      note: undefined
    })

    const unanswerable = buildSampleFormPayload({
      queryText: ' 暗物质在细胞膜中的作用是什么？ ',
      answerable: false,
      expectedSegmentIdsText: '',
      expectedPageNosText: '',
      expectedKeywords: '',
      tag: '无答案',
      difficulty: 3,
      note: '用于测试依据不足提示'
    })
    expect(unanswerable.payload).toEqual({
      queryText: '暗物质在细胞膜中的作用是什么？',
      answerable: false,
      expectedSegmentIds: [],
      expectedPageNos: [],
      expectedKeywords: undefined,
      tag: '无答案',
      difficulty: 3,
      sourceType: 'HUMAN',
      note: '用于测试依据不足提示'
    })
  })
})

describe('quizHelpers', () => {
  it('evaluates status permissions and question totals', () => {
    expect(canPracticeQuestionSet('PUBLISHED')).toBe(true)
    expect(canPracticeQuestionSet('DISABLED')).toBe(false)
    expect(canPreviewQuestionSet('DISABLED')).toBe(true)
    expect(canPreviewQuestionSet('GENERATING')).toBe(false)
    expect(calculateTotalQuestionCount({ singleCount: 2, multipleCount: 1, judgeCount: 1, shortAnswerCount: 1 })).toBe(
      5
    )
  })

  it('normalizes knowledge points, validates scope, and builds default titles', () => {
    expect(normalizeKnowledgePoints([' 链表 ', '', '链表', '二叉树'])).toEqual(['链表', '二叉树'])
    expect(validateKnowledgeScope('MATERIAL', [], 5)).toBe('')
    expect(validateKnowledgeScope('KNOWLEDGE', [], 5)).toContain('至少选择或输入 1 个知识点')
    expect(validateKnowledgeScope('KNOWLEDGE', ['未标注知识点'], 5)).toContain('占位名称')
    expect(validateKnowledgeScope('KNOWLEDGE', ['A', 'B', 'C'], 2)).toContain('不能少于知识点数量')
    expect(validateKnowledgeScope('KNOWLEDGE', ['A', 'B'], 5)).toBe('')

    expect(buildDefaultQuestionSetTitle('数据结构', 'MATERIAL', [])).toBe('数据结构 - 练习题')
    expect(buildDefaultQuestionSetTitle('数据结构', 'KNOWLEDGE', ['链表', '栈'])).toBe('数据结构 - 链表、栈专项练习')
  })
})

describe('resourceHelpers', () => {
  it('allows only credential-free HTTPS URLs and validates open book PDF paths', () => {
    expect(allowHttpsUrl('https://openstax.org/books')).toBe('https://openstax.org/books')
    expect(allowHttpsUrl('http://openstax.org/books')).toBeUndefined()
    expect(allowHttpsUrl('https://user:pass@openstax.org/books')).toBeUndefined()
    expect(allowHttpsUrl('javascript:alert(1)')).toBeUndefined()

    expect(resolveOpenBookPdfUrl('/open-books/calculus-1/book.pdf')).toBe('/open-books/calculus-1/book.pdf')
    expect(resolveOpenBookPdfUrl('/open-books/../secret/book.pdf')).toBeUndefined()
    expect(isOpenStaxSourceUrl('https://github.com/openstax/osbooks-calculus')).toBe(true)
    expect(isOpenStaxSourceUrl('https://example.com/book')).toBe(false)
  })

  it('formats reading and license labels', () => {
    expect(formatLicenseLabel('CC-BY-4.0')).toContain('CC BY 4.0')
    expect(formatLicenseLabel('')).toBe('见来源说明')
    expect(formatReadingLabel({ accessMode: 'CATALOG_ONLY', resourceKind: 'TEXTBOOK' })).toBe('查看书目')
    expect(formatReadingLabel({ accessMode: 'OPEN_RESOURCE', resourceKind: 'TEXTBOOK' })).toBe('阅读教材')
    expect(formatReadingLabel({ accessMode: 'OPEN_RESOURCE', resourceKind: 'REVIEW_PACK' })).toBe('查看复习资料')
    expect(formatReadingLabel({ accessMode: 'OPEN_RESOURCE', resourceKind: 'EXERCISE_SET' })).toBe('查看习题集')
    expect(formatReadingLabel({ accessMode: 'OPEN_RESOURCE', resourceKind: 'COURSE_PACK' })).toBe('进入课程')
  })
})
