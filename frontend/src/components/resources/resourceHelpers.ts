import type { ResourceKind, ResourceSortBy, ResourceStatus, ResourceVO } from '@/api/modules/resource'

export type ResourceTab = 'featured' | 'bookmarks' | 'admin'

export const RESOURCE_SORT_OPTIONS: { value: ResourceSortBy; label: string }[] = [
  { value: 'DEFAULT', label: '综合推荐' },
  { value: 'VIEWS', label: '最多浏览' },
  { value: 'BOOKMARKS', label: '最多收藏' },
  { value: 'LATEST', label: '最新上架' }
]

export const RESOURCE_HOT_SUBJECT_COUNT = 10

export interface MutationOverride<T> {
  value: T
  version: number
  pending: boolean
}

export const RESOURCE_PAGE_SIZE = 18

export const RESOURCE_BROWSE_KINDS: { value: ResourceKind; label: string }[] = [
  { value: 'TEXTBOOK', label: '教材' },
  { value: 'COURSE_PACK', label: '课程' },
  { value: 'REVIEW_PACK', label: '复习' },
  { value: 'EXERCISE_SET', label: '习题集' }
]

export const RESOURCE_SUBJECTS = [
  { value: '', label: '全部学科' },
  { value: '计算机', label: '计算机' },
  { value: '人工智能', label: '人工智能' },
  { value: '操作系统', label: '操作系统' },
  { value: '计算机网络', label: '计网' },
  { value: '数据库', label: '数据库' },
  { value: '计算机组成原理', label: '计组' },
  { value: '软件工程', label: '软件工程' },
  { value: '离散数学', label: '离散数学' },
  { value: '高等数学', label: '高数' },
  { value: '线性代数', label: '线代' },
  { value: '概率论与数理统计', label: '概率' },
  { value: '大学物理', label: '物理' },
  { value: '化学', label: '化学' },
  { value: '信号与系统', label: '信号' },
  { value: '电子信息', label: '电子电路' },
  { value: '大学英语', label: '英语' },
  { value: '经济学', label: '经济' },
  { value: '管理学', label: '管理' },
  { value: '心理学', label: '心理' },
  { value: '哲学', label: '哲学' },
  { value: '历史', label: '历史' },
  { value: '文学', label: '文学' },
  { value: '地理', label: '地理' },
  { value: '国学与传统科技', label: '国学科技' }
]

export const RESOURCE_STATUS_OPTIONS: { value: ResourceStatus; label: string }[] = [
  { value: 'DRAFT', label: '草稿' },
  { value: 'PUBLISHED', label: '已上架' },
  { value: 'WITHDRAWN', label: '已下架' }
]

const LICENSE_LABELS: Record<string, string> = {
  INTERNAL: '本站编写',
  LINK_ONLY: '原站获取',
  'CC-BY-4.0': 'CC BY 4.0 · 署名',
  'CC-BY-SA-4.0': 'CC BY-SA 4.0 · 署名、相同方式共享',
  'CC-BY-NC-SA-4.0': 'CC BY-NC-SA 4.0 · 署名、非商业、相同方式共享',
  'CC-BY-NC-3.0': 'CC BY-NC 3.0 · 署名、非商业',
  'CC-BY-SA-3.0-US': 'CC BY-SA 3.0 US · 署名、相同方式共享',
  'GFDL-1.2-or-later': 'GNU FDL 1.2 或后续版本 · 自由文档许可',
  'GFDL-1.3-or-later': 'GNU FDL 1.3 或后续版本 · 自由文档许可',
  'CC0-1.0': 'CC0 · 公共领域',
  CC0: 'CC0 · 公共领域'
}

export const stringQuery = (value: unknown) => (typeof value === 'string' ? value : '')

/** 资源链接只允许无凭据的 HTTPS 地址，站外内容交由原站呈现。 */
export const allowHttpsUrl = (value?: string) => {
  if (!value) return undefined
  try {
    const url = new URL(value)
    return url.protocol === 'https:' && url.hostname && !url.username && !url.password ? url.href : undefined
  } catch {
    return undefined
  }
}

export const formatLicenseLabel = (code: string) => LICENSE_LABELS[code] || code || '见来源说明'

export const formatReadingLabel = (item: Pick<ResourceVO, 'accessMode' | 'resourceKind'>) =>
  item.accessMode === 'CATALOG_ONLY'
    ? '查看书目'
    : item.resourceKind === 'TEXTBOOK'
      ? '阅读教材'
      : item.resourceKind === 'EXERCISE_SET'
        ? '查看习题集'
        : item.resourceKind === 'REVIEW_PACK'
          ? '查看复习资料'
          : '进入课程'

export const resolveOpenBookPdfUrl = (url?: string | null) =>
  url && /^(?:\/open-books|\/api\/resources\/files)\/[a-z0-9-]+\/book\.pdf$/.test(url) ? url : undefined

export const resolveOpenBookTextUrl = (url?: string | null) =>
  url && /^(?:\/open-books|\/api\/resources\/files)\/[a-z0-9-]+\/full\.txt$/.test(url) ? url : undefined

export const formatCompactCount = (value?: number | null) => {
  const n = typeof value === 'number' && Number.isFinite(value) && value > 0 ? Math.floor(value) : 0
  if (n >= 10000) return `${(n / 10000).toFixed(1).replace(/\.0$/, '')}万`
  return String(n)
}

export const isOpenStaxSourceUrl = (url?: string | null) => /^https:\/\/github\.com\/openstax\//i.test(url || '')

export interface ResourceVolumeBadge {
  label: string
  tone: 'pdf' | 'full' | 'medium' | 'brief'
}

const formatCompactChars = (chars: number) => {
  if (chars >= 10000) return `${(chars / 10000).toFixed(1).replace(/\.0$/, '')} 万字`
  if (chars >= 1000) return `${(chars / 1000).toFixed(1).replace(/\.0$/, '')} 千字`
  return `${chars} 字`
}

/** 列表卡片体量标签：让用户在点击前就能一眼区分完整 PDF、长篇全文与速查提纲。 */
export const formatResourceVolume = (
  item: Pick<ResourceVO, 'documentUrl' | 'pageCount' | 'contentLength' | 'resourceKind'>
): ResourceVolumeBadge | null => {
  if (resolveOpenBookPdfUrl(item.documentUrl)) {
    return {
      label: item.pageCount && item.pageCount > 0 ? `${item.pageCount} 页 PDF` : '完整 PDF',
      tone: 'pdf'
    }
  }
  const chars = typeof item.contentLength === 'number' && item.contentLength > 0 ? item.contentLength : 0
  if (resolveOpenBookTextUrl(item.documentUrl)) {
    return {
      label: chars > 0 ? `完整版 · 约 ${formatCompactChars(chars)}` : '完整全文',
      tone: 'full'
    }
  }
  if (!chars) return null
  if (chars >= 10000) {
    return { label: `约 ${formatCompactChars(chars)}`, tone: 'full' }
  }
  if (chars >= 3000) {
    return { label: `约 ${formatCompactChars(chars)}`, tone: 'medium' }
  }
  return {
    label: item.resourceKind === 'KNOWLEDGE_CARD' ? `速查卡 · ${formatCompactChars(chars)}` : `速查提纲 · ${formatCompactChars(chars)}`,
    tone: 'brief'
  }
}

export interface TextChapter {
  title: string
  content: string
}

const CHAPTER_HEADING_RE =
  /^(?:#{1,2}\s+\S.*|第[一二三四五六七八九十百千万零〇0-9]+[章回卷节篇部].*|卷[一二三四五六七八九十百千万零〇0-9]+(?:\s+.*)?)$/

/** 将长篇完整文本按章节或合理字数分段，保证百万字典籍也能毫秒级渲染与顺畅翻章。 */
export const splitTextIntoChapters = (raw: string, maxChunkChars = 15000): TextChapter[] => {
  const normalized = raw.replace(/\r\n/g, '\n').trim()
  if (!normalized) return []
  if (normalized.length <= maxChunkChars) {
    return [{ title: '全文', content: normalized }]
  }

  const lines = normalized.split('\n')
  const rawSections: TextChapter[] = []
  let currentTitle = '序言 / 开篇'
  let buffer: string[] = []

  const flush = () => {
    const body = buffer.join('\n').trim()
    if (body) rawSections.push({ title: currentTitle, content: body })
    buffer = []
  }

  for (const line of lines) {
    const trimmed = line.trim()
    if (trimmed.length > 0 && trimmed.length <= 60 && CHAPTER_HEADING_RE.test(trimmed)) {
      if (buffer.some((l) => l.trim())) flush()
      currentTitle = trimmed.replace(/^#+\s*/, '')
      buffer.push(line)
    } else {
      buffer.push(line)
    }
  }
  flush()

  // 若未识别到明显章节标题，或单章超过 2.5 倍上限，再按段落边界平滑分页。
  const result: TextChapter[] = []
  const targetSections = rawSections.length >= 2 ? rawSections : [{ title: '正文', content: normalized }]
  for (const sec of targetSections) {
    if (sec.content.length <= maxChunkChars * 1.8) {
      result.push(sec)
      continue
    }
    const paragraphs = sec.content.split(/\n{2,}/)
    let partIdx = 1
    let acc = ''
    for (const para of paragraphs) {
      if (acc && acc.length + para.length + 2 > maxChunkChars) {
        result.push({ title: partIdx === 1 ? sec.title : `${sec.title}（续 ${partIdx}）`, content: acc.trim() })
        partIdx++
        acc = para
      } else {
        acc = acc ? `${acc}\n\n${para}` : para
      }
    }
    if (acc.trim()) {
      result.push({ title: partIdx === 1 ? sec.title : `${sec.title}（续 ${partIdx}）`, content: acc.trim() })
    }
  }

  // 合并过短的相邻碎章（如仅标题或目录行），保持阅读连贯。
  const merged: TextChapter[] = []
  for (const item of result) {
    const prev = merged.at(-1)
    if (prev && prev.content.length < 1800 && prev.content.length + item.content.length <= maxChunkChars) {
      prev.content = `${prev.content}\n\n${item.content}`
    } else {
      merged.push({ ...item })
    }
  }
  return merged
}
