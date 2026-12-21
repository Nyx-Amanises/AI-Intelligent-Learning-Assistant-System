const UI_STATE_STORAGE_KEY = 'xingyue-assistant-ui-state'
const MAX_STORED_KEYS = 200

const hashText = (input: string): string => {
  let hash = 2166136261
  for (let i = 0; i < input.length; i++) {
    hash ^= input.charCodeAt(i)
    hash = Math.imul(hash, 16777619)
  }
  return (hash >>> 0).toString(36)
}

/**
 * 为持久化消息内的交互卡片生成稳定的本地状态键。
 * 临时流式消息（负 ID）或空作用域返回 null，避免污染存储。
 */
export const buildUiStateKey = (
  scopeId: number | string | undefined | null,
  uiType: string,
  payloadSeed: string
): string | null => {
  if (scopeId === undefined || scopeId === null || scopeId === '') return null
  if (typeof scopeId === 'number' && (!Number.isSafeInteger(scopeId) || scopeId <= 0)) return null
  return `${scopeId}:${uiType}:${hashText(payloadSeed)}`
}

const readStore = (): Record<string, unknown> => {
  if (typeof localStorage === 'undefined') return {}
  try {
    const raw = localStorage.getItem(UI_STATE_STORAGE_KEY)
    if (!raw) return {}
    const parsed: unknown = JSON.parse(raw)
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? (parsed as Record<string, unknown>) : {}
  } catch {
    return {}
  }
}

const writeStore = (store: Record<string, unknown>) => {
  if (typeof localStorage === 'undefined') return
  try {
    const keys = Object.keys(store)
    if (keys.length > MAX_STORED_KEYS) {
      const pruned: Record<string, unknown> = {}
      for (const k of keys.slice(keys.length - MAX_STORED_KEYS)) {
        pruned[k] = store[k]
      }
      localStorage.setItem(UI_STATE_STORAGE_KEY, JSON.stringify(pruned))
      return
    }
    localStorage.setItem(UI_STATE_STORAGE_KEY, JSON.stringify(store))
  } catch {
    // ignore storage quota/privacy failures
  }
}

export const readUiState = <T>(key: string | null | undefined): T | null => {
  if (!key) return null
  const store = readStore()
  return key in store ? (store[key] as T) : null
}

export const writeUiState = (key: string | null | undefined, value: unknown) => {
  if (!key) return
  const store = readStore()
  delete store[key]
  store[key] = value
  writeStore(store)
}

export const clearUiState = (key: string | null | undefined) => {
  if (!key) return
  const store = readStore()
  if (!(key in store)) return
  delete store[key]
  writeStore(store)
}
