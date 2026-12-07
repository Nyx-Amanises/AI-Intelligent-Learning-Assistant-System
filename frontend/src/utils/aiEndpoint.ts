/**
 * 与后端 OutboundUrlGuard.joinUrl 保持一致的 AI 接口地址智能拼接规则：
 * 自动避免 /v1 + /v1/chat/completions、/api/v3 + /v1/chat/completions 或完整端点重复拼接。
 */
const trimTrailingSlashes = (value: string) => value.trim().replace(/\/+$/, '')

const splitSegments = (path: string) =>
  path
    .replace(/^\/+/, '')
    .replace(/\/+$/, '')
    .split('/')
    .filter(Boolean)

const isVersionedApiRootSegment = (segment: string) =>
  /^v\d+(?:beta\d*|alpha\d*)?$/i.test(segment) ||
  segment.toLowerCase() === 'openai' ||
  segment.toLowerCase() === 'compatible-mode'

const isBaseAlreadyCompleteEndpoint = (rawBasePath: string, normalizedPath: string) => {
  if (!rawBasePath) return false
  const baseLower = rawBasePath.toLowerCase()
  const pathLower = trimTrailingSlashes(normalizedPath).toLowerCase()
  if (!pathLower) return true
  if (baseLower === pathLower || baseLower.endsWith(pathLower)) return true
  const targetIsChat = pathLower.endsWith('/chat/completions') || pathLower.endsWith('/responses')
  if (targetIsChat && (baseLower.endsWith('/chat/completions') || baseLower.endsWith('/responses'))) return true
  const targetIsEmbedding = pathLower.endsWith('/embeddings') || pathLower.endsWith('/embeddings/multimodal')
  return targetIsEmbedding && (baseLower.endsWith('/embeddings') || baseLower.endsWith('/embeddings/multimodal'))
}

const deduplicatePath = (rawBasePath: string, normalizedPath: string) => {
  if (!rawBasePath) return normalizedPath
  const cleanPath = trimTrailingSlashes(normalizedPath)
  if (!cleanPath) return ''
  const baseSegments = splitSegments(rawBasePath)
  const pathSegments = splitSegments(cleanPath)
  if (!baseSegments.length || !pathSegments.length) return normalizedPath

  const maxOverlap = Math.min(baseSegments.length, pathSegments.length)
  for (let overlap = maxOverlap; overlap >= 1; overlap--) {
    let matches = true
    for (let i = 0; i < overlap; i++) {
      if (baseSegments[baseSegments.length - overlap + i].toLowerCase() !== pathSegments[i].toLowerCase()) {
        matches = false
        break
      }
    }
    if (matches) {
      const rest = pathSegments.slice(overlap)
      return rest.length ? `/${rest.join('/')}` : ''
    }
  }

  const lastBaseSeg = baseSegments[baseSegments.length - 1]
  if (pathSegments.length >= 2 && pathSegments[0].toLowerCase() === 'v1' && isVersionedApiRootSegment(lastBaseSeg)) {
    return `/${pathSegments.slice(1).join('/')}`
  }
  return normalizedPath
}

export const joinAiEndpointUrl = (baseUrl: string, path: string): string => {
  const normalizedBase = baseUrl.trim()
  if (!normalizedBase) return ''
  let parsed: URL
  try {
    parsed = new URL(normalizedBase)
    if (!['http:', 'https:'].includes(parsed.protocol)) return ''
  } catch {
    return ''
  }

  const queryIndex = normalizedBase.indexOf('?')
  const beforeQuery = queryIndex >= 0 ? normalizedBase.slice(0, queryIndex) : normalizedBase
  const querySuffix = queryIndex >= 0 ? normalizedBase.slice(queryIndex) : ''
  const cleanBase = beforeQuery.replace(/\/+$/, '')

  const rawPath = path.trim()
  if (!rawPath) return `${cleanBase}${querySuffix}`
  if (rawPath.includes('://')) return ''
  const normalizedPath = rawPath.startsWith('/') ? rawPath : `/${rawPath}`
  const rawBasePath = trimTrailingSlashes(parsed.pathname)

  if (isBaseAlreadyCompleteEndpoint(rawBasePath, normalizedPath)) {
    return `${cleanBase}${querySuffix}`
  }
  const effectivePath = deduplicatePath(rawBasePath, normalizedPath)
  return `${cleanBase}${effectivePath}${querySuffix}`
}
