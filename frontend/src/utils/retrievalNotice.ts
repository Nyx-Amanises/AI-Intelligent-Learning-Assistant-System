interface RetrievalStatus {
  materialId?: number | null
  degraded?: boolean
  degradeReason?: string | null
}

/** 主动文本检索和章节直读同样返回 TEXT，只有 degraded 明确为真时才说明回退原因。 */
export function retrievalNotice(status: RetrievalStatus | null) {
  if (status?.degraded !== true) return null

  // 老记录只有原因文本。只用它识别类型，不向用户展示未经筛选的原始内容。
  const reason = typeof status.degradeReason === 'string' ? status.degradeReason : ''
  const scope = status.materialId ? '这份资料' : '检索范围内的部分资料'
  const notice = (label: string, description: string, warning = false) => ({
    title: `文本检索 · ${label}`, description, warning
  })

  if (reason.includes('向量索引未返回可用片段')) {
    return notice('向量检索未命中', '向量索引没有返回可用片段，本次按原文关键词查找。')
  }
  if (/尚未建立向量索引|未完整建立|所有分块的向量化/.test(reason)) {
    return notice('资料索引未就绪', `${scope}尚未完成向量索引。可在「我的资料」中查看索引进度或生成索引。`)
  }
  if (reason.includes('历史索引')) {
    return notice('资料索引需更新', `${scope}缺少向量来源记录。可在「我的资料」中重新生成向量索引。`)
  }
  if (/旧分块|模型不一致|模式不一致/.test(reason)) {
    return notice('资料索引需更新', `${scope}的索引与当前内容、模型或运行模式不匹配。可在「我的资料」中重新生成向量索引。`)
  }
  if (reason.includes('向量检索服务未启用')) {
    return notice('向量检索未启用', '系统尚未启用向量检索，本次按原文关键词查找。')
  }
  if (reason.includes('向量模型调用失败')) {
    return notice('向量模型调用失败', '本次未能生成问题向量，已按原文关键词查找。可稍后重试。', true)
  }
  if (reason.includes('向量数据库查询失败')) {
    return notice('向量库查询失败', '本次向量库查询未成功，已按原文关键词查找。可稍后重试。', true)
  }
  return notice('原因未确认', '本次按原文关键词查找，未能确认改用文本检索的具体原因。')
}
