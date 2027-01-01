import type { AssistantSessionDetail } from '@/api/modules/assistant'

/** 空白会话优先展示当前页面的建议，有消息后保持会话自身的上下文。 */
export function assistantQuickPrompts(
  session: Pick<AssistantSessionDetail, 'currentContextType' | 'messages'> | null,
  pageContext?: string
) {
  const sessionContext = session?.currentContextType
  const contextType = String(
    (session?.messages?.length ? sessionContext : pageContext || sessionContext) || ''
  ).toUpperCase()

  if (contextType === 'MATERIALS') {
    return ['逐份概括这些附件的核心内容', '比较它们的共同点和差异', '按资料来源整理复习提纲']
  }
  if (contextType === 'MATERIAL' || contextType === 'RESOURCE') {
    return ['这本书主要讲什么？', '帮我梳理核心知识点与章节脉络', '给我一份循序渐进的阅读与复习建议']
  }

  if (contextType === 'PRACTICE_SESSION') {
    return ['帮我分析这次练习的薄弱点', '简答题为什么容易丢分', '根据这次练习给我一个复习顺序']
  }

  if (contextType === 'QUESTION_SET') {
    return ['这套题主要覆盖了哪些知识点', '这套题的难度分布怎么样', '刷完这套题后下一步怎么复习']
  }

  return [
    '帮我找一份 Python 或数据结构教材资料',
    '帮我完成今日学习打卡并汇总近期学习记录',
    '分析我的错题本高频错因并推荐对应课程资源',
    '看看我近 7 天的学习统计与薄弱知识点'
  ]
}

/** 与输入框共用 4000 字上限，引用时保留已有草稿，超长交给调用方提示。 */
export function appendAssistantPrompt(existing: string, prompt: string) {
  const draft = existing.trim()
  const combined = draft && draft !== prompt ? `${existing}\n\n${prompt}` : prompt
  return combined.length > 4000 ? null : combined
}
