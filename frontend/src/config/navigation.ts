import type { RouteLocationNormalizedLoaded, RouteLocationRaw } from 'vue-router'

/**
 * 全站导航单一真源：左侧工作台、顶部面包屑、页面标题、手机底栏、
 * 账户菜单和 Ctrl+K 搜索面板里的页面跳转都从这里派生。
 */
export interface NavigationItem {
  path: string
  /** 汇总页内的子视图；主导航仍使用分区的 path。 */
  query?: Record<string, string>
  label: string
  icon: string
  /** 搜索面板里用来匹配的别名，空格分隔。 */
  keywords?: string
  /** 仅管理员可见（面向开发者的功能）。 */
  adminOnly?: boolean
}

export interface NavigationSection {
  key: string
  label: string
  icon: string
  /** 点击主导航时进入的页面。 */
  path: string
  items: NavigationItem[]
  /** 只在手机底部导航和账户菜单中出现，不放进桌面主导航。 */
  accountOnly?: boolean
}

export interface SidebarSubItem {
  key: string
  label: string
  icon: string
  to: RouteLocationRaw
  match: (route: RouteLocationNormalizedLoaded) => boolean
}

export interface SidebarSubGroup {
  title: string
  column?: 0 | 1
  items: SidebarSubItem[]
}

export interface SidebarRailEntry {
  key: string
  label: string
  icon: string
  to: RouteLocationRaw
  action?: 'assistant'
  groups?: SidebarSubGroup[]
}

export interface RouteBreadcrumb {
  railKey: string
  sectionLabel: string
  pageLabel: string
}

export const homeItem: NavigationItem = {
  path: '/resources',
  label: '找资料',
  icon: 'search',
  keywords: '首页 主页 找资料 学习资料库 书库 教材 课程 讲义'
}

const practiceItems: NavigationItem[] = [
  { path: '/quiz', label: '题集', icon: 'quiz', keywords: '题集 出题 生成 练习题' },
  { path: '/practice', label: '练习记录', icon: 'practice', keywords: '练习 作答 成绩 交卷' },
  { path: '/wrong-questions', label: '错题本', icon: 'wrong', keywords: '错题 复习 重做' }
]

export const isPracticePath = (path: string) => practiceItems.some((item) => item.path === path)

export const isMaterialLibraryRoute = (route: Pick<RouteLocationNormalizedLoaded, 'path' | 'query'>) =>
  route.path === '/materials' &&
  (route.query.view === 'library' ||
    route.query.keyword !== undefined ||
    route.query.materialId !== undefined ||
    route.query.action === 'upload')

export const isMaterialHubRoute = (route: Pick<RouteLocationNormalizedLoaded, 'path' | 'query'>) =>
  route.path === '/materials' && !isMaterialLibraryRoute(route)

export const resolveAiConfigTab = (route: Pick<RouteLocationNormalizedLoaded, 'path' | 'query' | 'hash'>) => {
  if (route.path !== '/ai-config') return ''
  if (route.hash === '#vector-model' || route.query.tab === 'profiles') return 'profiles'
  if (route.query.tab === 'logs') return 'logs'
  return 'usage'
}

export const navigationSections: NavigationSection[] = [
  {
    key: 'library',
    label: '我的内容',
    icon: 'book-open',
    path: '/materials',
    items: [
      {
        path: '/materials',
        query: { view: 'library' },
        label: '我的资料',
        icon: 'folder',
        keywords: '我的资料 资料库 文档 上传 pdf word 文本'
      },
      { path: '/summary', label: '学习总结', icon: 'summary', keywords: '总结 摘要 提纲 考试重点' },
      { path: '/notes', label: '我的笔记', icon: 'edit', keywords: '笔记 随手记 小记 笔记本 摘录 错因 思路' },
      ...practiceItems
    ]
  },
  {
    key: 'insight',
    label: '我的学习',
    icon: 'analytics',
    path: '/analytics',
    items: [
      {
        path: '/analytics',
        query: { view: 'overview' },
        label: '学习概览',
        icon: 'analytics',
        keywords: '统计 概览 趋势 正确率 时长'
      },
      {
        path: '/analytics',
        query: { view: 'calendar' },
        label: '学习日历',
        icon: 'calendar-smile',
        keywords: '日历 打卡 连续学习'
      },
      {
        path: '/analytics',
        query: { view: 'details' },
        label: '详细统计',
        icon: 'bar-chart',
        keywords: '详细统计 报表 趋势 得分率'
      },
      { path: '/mastery', label: '知识掌握', icon: 'mastery', keywords: '知识点 掌握度 薄弱' }
    ]
  },
  {
    key: 'account',
    label: '个人设置',
    icon: 'user',
    path: '/profile',
    accountOnly: true,
    items: [
      {
        path: '/profile',
        query: { view: 'account' },
        label: '个人信息',
        icon: 'user',
        keywords: '账号 头像 昵称 密码'
      },
      { path: '/ai-config', label: 'AI 配置', icon: 'config', keywords: '模型 api key 向量 设置', adminOnly: true },
      { path: '/ai-tasks', label: '任务中心', icon: 'tasks', keywords: '任务 进度 重试 ocr' },
      { path: '/rag-eval', label: '检索评测', icon: 'eval', keywords: 'rag 评测 召回', adminOnly: true },
      {
        path: '/admin/system',
        query: { tab: 'users' },
        label: '用户与安全',
        icon: 'lock',
        keywords: '用户 管理 禁用 强制下线 安全 审计 日志 管理员',
        adminOnly: true
      }
    ]
  }
]

export const primarySections = navigationSections.filter((section) => !section.accountOnly)

export const allNavigationItems: NavigationItem[] = [
  homeItem,
  ...navigationSections.flatMap((section) => section.items)
]

export const findSection = (path: string) =>
  navigationSections.find((section) => section.items.some((item) => item.path === path))

export const findNavigationItem = (path: string) => allNavigationItems.find((item) => item.path === path)

export interface NavigationLink {
  key: string
  label: string
  icon: string
  path: string
}

const toLink = ({ key, label, icon, path }: NavigationSection): NavigationLink => ({ key, label, icon, path })

/** 桌面顶部主导航。 */
export const primaryLinks: NavigationLink[] = [
  { key: 'home', label: homeItem.label, icon: homeItem.icon, path: homeItem.path },
  ...primarySections.map(toLink)
]

/** 手机底部导航：主导航再加上“我的”。 */
export const mobileLinks: NavigationLink[] = [
  ...primaryLinks,
  ...navigationSections.filter((section) => section.accountOnly).map(toLink)
]

/** 当前路径对应的主导航项。 */
export const activeNavigationKey = (path: string) => (path === homeItem.path ? 'home' : findSection(path)?.key || '')

/** 桌面侧边栏菜单定义（与面包屑同源）。 */
export const buildSidebarEntries = (isAdmin: boolean): SidebarRailEntry[] => {
  const entries: SidebarRailEntry[] = [
    {
      key: 'home',
      label: homeItem.label,
      icon: homeItem.icon,
      to: '/resources'
    },
    {
      key: 'assistant',
      label: 'AI 助教',
      icon: 'assistant',
      to: '/resources',
      action: 'assistant'
    },
    {
      key: 'content',
      label: '我的内容',
      icon: 'grid',
      to: '/materials',
      groups: [
        {
          title: '资料与阅读',
          column: 0,
          items: [
            {
              key: 'content-hub',
              label: '内容总览',
              icon: 'grid',
              to: '/materials',
              match: (route) => isMaterialHubRoute(route)
            },
            {
              key: 'materials-library',
              label: '我的资料',
              icon: 'materials',
              to: { path: '/materials', query: { view: 'library' } },
              match: (route) => isMaterialLibraryRoute(route)
            },
            {
              key: 'summary',
              label: '学习总结',
              icon: 'summary',
              to: '/summary',
              match: (route) => route.path === '/summary'
            },
            {
              key: 'notes',
              label: '我的笔记',
              icon: 'edit',
              to: '/notes',
              match: (route) => route.path === '/notes'
            }
          ]
        },
        {
          title: '练习与复盘',
          column: 1,
          items: [
            {
              key: 'quiz',
              label: '题集',
              icon: 'quiz',
              to: '/quiz',
              match: (route) => route.path === '/quiz'
            },
            {
              key: 'practice',
              label: '练习记录',
              icon: 'practice',
              to: '/practice',
              match: (route) => route.path === '/practice'
            },
            {
              key: 'wrong',
              label: '错题本',
              icon: 'wrong',
              to: '/wrong-questions',
              match: (route) => route.path === '/wrong-questions'
            }
          ]
        }
      ]
    },
    {
      key: 'insight',
      label: '我的学习',
      icon: 'analytics',
      to: '/analytics',
      groups: [
        {
          title: '学习洞察',
          column: 0,
          items: [
            {
              key: 'analytics-overview',
              label: '学习概览',
              icon: 'analytics',
              to: { path: '/analytics', query: { view: 'overview' } },
              match: (route) =>
                route.path === '/analytics' && route.query.view !== 'details' && route.query.view !== 'calendar'
            },
            {
              key: 'analytics-calendar',
              label: '学习日历',
              icon: 'calendar-smile',
              to: { path: '/analytics', query: { view: 'calendar' } },
              match: (route) => route.path === '/analytics' && route.query.view === 'calendar'
            },
            {
              key: 'analytics-details',
              label: '详细统计',
              icon: 'bar-chart',
              to: { path: '/analytics', query: { view: 'details' } },
              match: (route) => route.path === '/analytics' && route.query.view === 'details'
            },
            {
              key: 'mastery',
              label: '知识掌握',
              icon: 'mastery',
              to: '/mastery',
              match: (route) => route.path === '/mastery'
            }
          ]
        }
      ]
    }
  ]

  if (isAdmin) {
    entries.push({
      key: 'ai',
      label: '系统管理',
      icon: 'config',
      to: { path: '/ai-config', query: { tab: 'usage' } },
      groups: [
        {
          title: 'AI 与检索',
          column: 0,
          items: [
            {
              key: 'ai-usage',
              label: '模型调用分析',
              icon: 'area-chart',
              to: { path: '/ai-config', query: { tab: 'usage' } },
              match: (route) => resolveAiConfigTab(route) === 'usage'
            },
            {
              key: 'ai-profiles',
              label: '密钥与模型配置',
              icon: 'key',
              to: { path: '/ai-config', query: { tab: 'profiles' } },
              match: (route) => resolveAiConfigTab(route) === 'profiles'
            },
            {
              key: 'ai-logs',
              label: '使用日志',
              icon: 'list',
              to: { path: '/ai-config', query: { tab: 'logs' } },
              match: (route) => resolveAiConfigTab(route) === 'logs'
            },
            {
              key: 'rag-eval',
              label: '检索评测',
              icon: 'eval',
              to: '/rag-eval',
              match: (route) => route.path === '/rag-eval'
            }
          ]
        },
        {
          title: '用户与安全',
          column: 1,
          items: [
            {
              key: 'admin-users',
              label: '用户管理',
              icon: 'user',
              to: { path: '/admin/system', query: { tab: 'users' } },
              match: (route) =>
                route.path === '/admin/system' && route.query.tab !== 'audit' && route.query.tab !== 'health'
            },
            {
              key: 'admin-audit',
              label: '安全审计日志',
              icon: 'lock',
              to: { path: '/admin/system', query: { tab: 'audit' } },
              match: (route) => route.path === '/admin/system' && route.query.tab === 'audit'
            },
            {
              key: 'admin-health',
              label: '运行健康探针',
              icon: 'bar-chart',
              to: { path: '/admin/system', query: { tab: 'health' } },
              match: (route) => route.path === '/admin/system' && route.query.tab === 'health'
            }
          ]
        }
      ]
    })
  }

  entries.push({
    key: 'account',
    label: '个人设置',
    icon: 'user',
    to: '/profile',
    groups: [
      {
        title: '账号与任务',
        column: 0,
        items: [
          {
            key: 'profile-pref',
            label: '学习偏好',
            icon: 'sliders',
            to: '/profile',
            match: (route) =>
              route.path === '/profile' &&
              !['account', 'email', 'password'].includes(String(route.query.view || ''))
          },
          {
            key: 'profile-account',
            label: '个人信息',
            icon: 'user',
            to: { path: '/profile', query: { view: 'account' } },
            match: (route) =>
              route.path === '/profile' && ['account', 'email', 'password'].includes(String(route.query.view || ''))
          },
          {
            key: 'ai-tasks',
            label: '任务中心',
            icon: 'tasks',
            to: '/ai-tasks',
            match: (route) => route.path === '/ai-tasks'
          }
        ]
      }
    ]
  })

  return entries
}

/** 统一解析当前路由对应的侧边栏分组、面包屑与页面标题，与 buildSidebarEntries 保持严格一致。 */
export const resolveRouteBreadcrumb = (
  route: RouteLocationNormalizedLoaded,
  options: { hasPassword?: boolean } = {}
): RouteBreadcrumb => {
  if (route.name === 'not-found') {
    return { railKey: '', sectionLabel: '', pageLabel: '页面未找到' }
  }
  if (route.path === '/resources' || route.path === '/dashboard') {
    return { railKey: 'home', sectionLabel: '', pageLabel: homeItem.label }
  }
  if (route.path === '/profile') {
    const view = String(route.query.view || '')
    if (view === 'email') return { railKey: 'account', sectionLabel: '个人设置', pageLabel: '绑定邮箱' }
    if (view === 'password') {
      return {
        railKey: 'account',
        sectionLabel: '个人设置',
        pageLabel: options.hasPassword === false ? '设置密码' : '修改密码'
      }
    }
  }

  const allEntries = buildSidebarEntries(true)
  for (const entry of allEntries) {
    if (!entry.groups) continue
    for (const group of entry.groups) {
      const matched = group.items.find((item) => item.match(route))
      if (matched) {
        return {
          railKey: entry.key,
          sectionLabel: entry.label,
          pageLabel: matched.label
        }
      }
    }
  }

  const fallback = findNavigationItem(route.path)
  return {
    railKey: '',
    sectionLabel: '',
    pageLabel: fallback?.label || ''
  }
}
