import type { SourceSegmentLike } from '@/utils/format'
import type { GenerationMode } from '@/utils/generationMode'

/** 题集分页列表项（/question-set/page）。 */
export interface QuestionSetItem {
  id: number
  taskId?: number
  materialId?: number
  sourceType?: string
  generationMode?: GenerationMode
  title: string
  status?: string
  questionCount?: number
  totalScore?: number
  difficultyLevel?: number
  createdAt?: string
}

export interface QuestionSetQuestion {
  id: number
  sortNo?: number
  questionType?: string
  stemText?: string
  score?: number
  optionA?: string
  optionB?: string
  optionC?: string
  optionD?: string
  correctAnswer?: string
  answerAnalysis?: string
  knowledgePoint?: string
}

/** 题集详情（/question-set/{id}），出题任务成功后的 resultJson 也是同一结构。 */
export interface QuestionSetDetail extends QuestionSetItem {
  questions?: QuestionSetQuestion[]
  sourceMode?: 'GENERATION_SNAPSHOT' | 'UNAVAILABLE'
  sourceSegments?: SourceSegmentLike[]
}

export interface AssistantQuestionContext {
  questionSetId?: number
  materialId?: number
}

export type QuizExtractScope = 'MATERIAL' | 'CHAPTER' | 'PAGE_RANGE'
export type QuizGenerateScope = QuizExtractScope | 'KNOWLEDGE'

export interface QuizGenerateFormState {
  materialId: number | undefined
  scope: QuizGenerateScope
  knowledgePoints: string[]
  chapterTitles: string[]
  startPage: number | undefined
  endPage: number | undefined
  questionSetTitle: string
  modelName: string
  singleCount: number
  multipleCount: number
  judgeCount: number
  shortAnswerCount: number
  difficultyLevel: number
}

export interface QuizExtractFormState {
  materialId: number | undefined
  scope: QuizExtractScope
  chapterTitles: string[]
  startPage: number | undefined
  endPage: number | undefined
  extractQuestionCount: number
  answerMaterialId: number | undefined
  forceReextract: boolean
  questionSetTitle: string
  modelName: string
}

export interface QuizGenerateSubmission {
  materialId: number
  sourceQuestionSetId: number | null
  title?: string
  modelName?: string
  rawModelName: string
  questionCount: number
  singleCount: number
  multipleCount: number
  judgeCount: number
  shortAnswerCount: number
  difficultyLevel: number
  scope: QuizGenerateScope
  knowledgePoints: string[]
  chapterTitles: string[]
  startPage?: number
  endPage?: number
  configurationReviewed: boolean
}

export interface QuizExtractSubmission {
  materialId: number
  title?: string
  modelName?: string
  questionCount: number
  scope: QuizExtractScope
  chapterTitles: string[]
  startPage?: number
  endPage?: number
  answerMaterialId?: number
  forceReextract?: boolean
}

export const MAX_QUESTION_COUNT = 50
export const MAX_KNOWLEDGE_POINTS = 5
export const MAX_CHAPTER_TITLES = 5
export const MAX_KNOWLEDGE_POINT_LENGTH = 80
export const FILTERABLE_STATUSES = ['GENERATING', 'PUBLISHED', 'FAILED', 'CANCELLED', 'DISABLED']
export const CARD_HINTS: Record<string, string> = {
  GENERATING: '正在根据资料出题（大题量自动分批生成），完成后即可预览和练习。',
  FAILED: '这次没有生成成功，可以在任务中心查看原因。',
  CANCELLED: '这次生成已取消。'
}

export const createDefaultQuizForm = (): QuizGenerateFormState => ({
  materialId: undefined,
  scope: 'MATERIAL',
  knowledgePoints: [],
  chapterTitles: [],
  startPage: undefined,
  endPage: undefined,
  questionSetTitle: '',
  modelName: '',
  singleCount: 2,
  multipleCount: 1,
  judgeCount: 1,
  shortAnswerCount: 1,
  difficultyLevel: 3
})

export const createDefaultQuizExtractForm = (): QuizExtractFormState => ({
  materialId: undefined,
  scope: 'MATERIAL',
  chapterTitles: [],
  startPage: undefined,
  endPage: undefined,
  extractQuestionCount: 20,
  answerMaterialId: undefined,
  forceReextract: false,
  questionSetTitle: '',
  modelName: ''
})

export const canPracticeQuestionSet = (status?: string) => status === 'PUBLISHED'

export const canPreviewQuestionSet = (status?: string) => canPracticeQuestionSet(status) || status === 'DISABLED'

export const normalizeKnowledgePoints = (points: string[]) => [
  ...new Set(points.map((point) => point.trim()).filter(Boolean))
]

export const calculateTotalQuestionCount = (
  counts: Pick<QuizGenerateFormState, 'singleCount' | 'multipleCount' | 'judgeCount' | 'shortAnswerCount'>
) =>
  Number(counts.singleCount || 0) +
  Number(counts.multipleCount || 0) +
  Number(counts.judgeCount || 0) +
  Number(counts.shortAnswerCount || 0)

export const validateKnowledgeScope = (
  scope: QuizGenerateScope,
  knowledgePoints: string[],
  totalQuestionCount: number,
  options?: {
    chapterTitles?: string[]
    startPage?: number
    endPage?: number
    extractMode?: boolean
    hasPageNumbers?: boolean
    minPageNo?: number | null
    maxPageNo?: number | null
    availablePageNumbers?: number[]
  }
) => {
  if (scope === 'CHAPTER') {
    const chapters = options?.chapterTitles || []
    if (!chapters.length) return '至少选择 1 个章节。'
    if (chapters.length > MAX_CHAPTER_TITLES) return `最多选 ${MAX_CHAPTER_TITLES} 个章节。`
    return ''
  }
  if (scope === 'PAGE_RANGE') {
    if (options?.hasPageNumbers === false) return '当前资料没有可用的页码信息，请手动改选「按章节」或「整份资料」。'
    const start = options?.startPage
    const end = options?.endPage
    if (options?.extractMode && (start == null || end == null)) return '请填写起始页和结束页，提取单页时填写相同页码。'
    if (start == null && end == null) return '请设置起始页码或结束页码。'
    for (const page of [start, end]) {
      if (page == null) continue
      if (!Number.isSafeInteger(page) || page < 1) return '页码必须为正整数。'
      if (options?.minPageNo && page < options.minPageNo) return `页码不能小于首个可用页码（第 ${options.minPageNo} 页）。`
      if (options?.maxPageNo && page > options.maxPageNo) return `页码不能超过最后一个可用页码（第 ${options.maxPageNo} 页）。`
    }
    if (start != null && end != null && start > end) return '起始页码不能大于结束页码。'
    if (options?.availablePageNumbers &&
      !options.availablePageNumbers.some((page) => page >= (start ?? 1) && page <= (end ?? Infinity))) {
      return '所选页码内没有可读正文，请改选有文字的页面。'
    }
    return ''
  }
  if (scope !== 'KNOWLEDGE') return ''
  if (!knowledgePoints.length) return '至少选择或输入 1 个知识点。'
  if (knowledgePoints.length > MAX_KNOWLEDGE_POINTS) return `最多选 ${MAX_KNOWLEDGE_POINTS} 个知识点。`
  if (knowledgePoints.some((point) => point.trim() === '未标注知识点'))
    return '“未标注知识点”只是占位名称，请换成具体的知识点。'
  if (knowledgePoints.some((point) => !point.trim() || point.length > MAX_KNOWLEDGE_POINT_LENGTH)) {
    return `知识点名称不能为空，每个最多 ${MAX_KNOWLEDGE_POINT_LENGTH} 字。`
  }
  if (knowledgePoints.length > totalQuestionCount) return '题目数量不能少于知识点数量，多加几道题或减少知识点。'
  return ''
}

export const buildDefaultQuestionSetTitle = (
  materialTitle: string | undefined,
  scope: QuizGenerateScope,
  knowledgePoints: string[],
  options?: { chapterTitles?: string[]; startPage?: number; endPage?: number; extractMode?: boolean }
) => {
  const modeSuffix = options?.extractMode ? '原题练习' : '练习题'
  let suffix = modeSuffix
  if (scope === 'KNOWLEDGE') {
    suffix = `${knowledgePoints.join('、') || '知识点'}专项练习`
  } else if (scope === 'CHAPTER') {
    suffix = `${(options?.chapterTitles || []).slice(0, 2).join('、') || '章节'}${options?.extractMode ? '原题' : '练习'}`
  } else if (scope === 'PAGE_RANGE') {
    const start = options?.startPage ?? 1
    const end = options?.endPage
    const pages = end ? (end === start ? `第${start}页` : `第${start}-${end}页`) : `第${start}页起`
    suffix = `${pages}${options?.extractMode ? '原题' : '练习'}`
  }
  return (materialTitle ? `${materialTitle} - ${suffix}` : suffix).slice(0, 200)
}
