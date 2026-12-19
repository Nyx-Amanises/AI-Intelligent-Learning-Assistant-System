import { afterEach, describe, expect, it, vi } from 'vitest'
import pageIndexes from '@/config/pdfPageIndexes.json'
import { indexedPdfSource, PDF_RANGE_SIZE } from '@/utils/pdfPageIndex'

const fnv1a = (bytes: Uint8Array) => {
  let hash = 2166136261
  for (const byte of bytes) hash = Math.imul(hash ^ byte, 16777619)
  return hash >>> 0
}

describe('indexedPdfSource', () => {
  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('带 ?v= 版本参数时仍能命中无参数的 page-index.bin 索引，并在 Range 请求中保留版本参数', async () => {
    const baseUrl = '/open-books/hello-algo-zh-complete/book.pdf'
    const versionedUrl = `${baseUrl}?v=NOT_NEEDED-123456`
    const entry = pageIndexes[baseUrl as keyof typeof pageIndexes]
    expect(entry).toBeDefined()

    const head = new Uint8Array(PDF_RANGE_SIZE)
    const tail = new Uint8Array([1, 2, 3, 4])
    const expectedHeadHash = fnv1a(head)
    const expectedIndexHash = fnv1a(tail)

    // Temporarily align expected hashes for this unit test without touching the JSON file.
    const originalHead = entry.headHash
    const originalIndex = entry.indexHash
    entry.headHash = expectedHeadHash
    entry.indexHash = expectedIndexHash

    const requestedUrls: string[] = []
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const target = String(input)
      requestedUrls.push(target)
      if (target === versionedUrl) {
        return new Response(head, {
          status: 206,
          headers: { 'Content-Range': `bytes 0-${PDF_RANGE_SIZE - 1}/${entry.length}` }
        })
      }
      if (target === '/open-books/hello-algo-zh-complete/reading/page-index.bin') {
        return new Response(tail, { status: 200 })
      }
      return new Response(null, { status: 404 })
    })

    class FakeTransport {
      length: number
      initialData: Uint8Array
      progressiveDone: boolean
      constructor(length: number, initialData: Uint8Array, progressiveDone: boolean) {
        this.length = length
        this.initialData = initialData
        this.progressiveDone = progressiveDone
      }
    }

    try {
      const controller = new AbortController()
      const result = await indexedPdfSource(
        versionedUrl,
        FakeTransport as never,
        controller.signal,
        vi.fn()
      )
      expect('range' in result).toBe(true)
      expect(requestedUrls).toContain(versionedUrl)
      expect(requestedUrls).toContain('/open-books/hello-algo-zh-complete/reading/page-index.bin')
    } finally {
      entry.headHash = originalHead
      entry.indexHash = originalIndex
    }
  })
})
