import type { ResourceKind, ResourceStatus, ResourceVO } from '@/api/modules/resource'

export type ResourceTab = 'featured' | 'bookmarks' | 'admin'

export interface MutationOverride<T> {
  value: T
  version: number
  pending: boolean
}

export const RESOURCE_PAGE_SIZE = 12

export const RESOURCE_BROWSE_KINDS: { value: ResourceKind; label: string }[] = [
  { value: 'TEXTBOOK', label: '教材' },
  { value: 'COURSE_PACK', label: '课程' },
  { value: 'REVIEW_PACK', label: '复习' }
]

export const RESOURCE_SUBJECTS = [
  { value: '', label: '全部' },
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
      : item.resourceKind === 'REVIEW_PACK'
        ? '查看复习资料'
        : '进入课程'

export const resolveOpenBookPdfUrl = (url?: string | null) =>
  url && /^\/open-books\/[a-z0-9-]+\/book\.pdf$/.test(url) ? url : undefined

export const isOpenStaxSourceUrl = (url?: string | null) => /^https:\/\/github\.com\/openstax\//i.test(url || '')
