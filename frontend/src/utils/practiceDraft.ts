import { getPracticeDraftsApi, type PracticeDraftSummary } from '@/api/modules/practice'
import { readStorage, removeStorage, writeStorageJson } from '@/utils/storage'

/**
 * 每份本机草稿用一个独立键保存，避免不同标签页修改共享列表时覆盖其他试卷。
 * 旧版没有账号信息，只有服务端确认练习归属后才能读取其答案。
 */
export const PRACTICE_DRAFT_KEY_PREFIX = 'ai-learning-assistant:practice-draft:'
export const PRACTICE_ACTIVE_DRAFT_KEY = 'ai-learning-assistant:practice-draft:active'

export const getPracticeDraftKey = (sessionId: number, owner?: number) =>
  `${PRACTICE_DRAFT_KEY_PREFIX}${owner ? `user:${owner}:` : ''}${sessionId}`

export interface PracticeDraft extends PracticeDraftSummary {
  answeredCount: number
  updatedAt: number
}

const validId = (value: number) => Number.isSafeInteger(value) && value > 0

const parseAnswers = (draft: unknown): Record<number, string> => {
  if (!draft || typeof draft !== 'object' || Array.isArray(draft)) return {}
  return Object.fromEntries(
    Object.entries(draft)
      .filter(([id, value]) => validId(Number(id)) && (typeof value === 'string' || typeof value === 'number'))
      .map(([questionId, value]) => [Number(questionId), String(value)])
  )
}

/** 调用方必须已通过练习详情或草稿列表确认会话属于当前账号。 */
export const readPracticeDraft = (owner: number, sessionId: number) => {
  if (!validId(owner) || !validId(sessionId)) return null
  try {
    const saved = readStorage(getPracticeDraftKey(sessionId, owner))
    if (saved !== null) {
      const data = JSON.parse(saved)
      return { answers: parseAnswers(data.answers), updatedAt: Number(data.updatedAt) || 0 }
    }
    const legacy = readStorage(getPracticeDraftKey(sessionId))
    if (legacy === null) return null
    return { answers: parseAnswers(JSON.parse(legacy)), updatedAt: 0 }
  } catch {
    // 不清理格式异常的旧数据，避免误删。
    return null
  }
}

export const writePracticeDraft = (owner: number, sessionId: number, answers: Record<number, string>) =>
  validId(owner) && validId(sessionId) &&
  writeStorageJson(getPracticeDraftKey(sessionId, owner), { answers, updatedAt: Date.now() })

/** 仅在详情确认已交卷、交卷或删除成功、用户清空答案时移除该会话。 */
export const removePracticeDraft = (owner: number, sessionId: number) => {
  if (!validId(owner) || !validId(sessionId)) return
  removeStorage(getPracticeDraftKey(sessionId, owner))
  removeStorage(getPracticeDraftKey(sessionId))
  if (readStorage(PRACTICE_ACTIVE_DRAFT_KEY) === String(sessionId)) removeStorage(PRACTICE_ACTIVE_DRAFT_KEY)
}

export const listPracticeDrafts = async (owner: number, stale: () => boolean): Promise<PracticeDraft[]> => {
  if (!validId(owner)) return []
  const ids = new Set<number>()
  const scoped = `${PRACTICE_DRAFT_KEY_PREFIX}user:${owner}:`
  const storage = window.localStorage
  for (let i = 0; i < storage.length; i++) {
    const key = storage.key(i)
    if (!key?.startsWith(PRACTICE_DRAFT_KEY_PREFIX)) continue
    const rawId = key.slice(key.startsWith(scoped) ? scoped.length : PRACTICE_DRAFT_KEY_PREFIX.length)
    if (/^[1-9]\d*$/.test(rawId) && validId(Number(rawId))) ids.add(Number(rawId))
  }
  const candidates = [...ids]
  const result: PracticeDraft[] = []
  for (let i = 0; i < candidates.length; i += 100) {
    if (stale()) return []
    const batch = candidates.slice(i, i + 100)
    const response = await getPracticeDraftsApi(batch)
    if (stale()) return []
    for (const item of response.data.data) {
      if (!ids.has(item.sessionId)) continue
      const draft = readPracticeDraft(owner, item.sessionId)
      if (!draft) continue
      const answeredCount = Object.values(draft.answers).filter((answer) => answer.trim()).length
      if (answeredCount) result.push({ ...item, answeredCount, updatedAt: draft.updatedAt })
    }
  }
  const lastLegacy = Number(readStorage(PRACTICE_ACTIVE_DRAFT_KEY))
  return result.sort((a, b) => b.updatedAt - a.updatedAt ||
    Number(b.sessionId === lastLegacy) - Number(a.sessionId === lastLegacy) || b.sessionId - a.sessionId)
}
