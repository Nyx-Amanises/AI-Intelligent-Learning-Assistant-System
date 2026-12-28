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

  const prepareIndex = async () => {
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

    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const target = String(input)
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

    const onDataRange = vi.fn()
    const onRangeError = vi.fn()
    class FakeTransport {
      onDataRange = onDataRange
    }

    try {
      const controller = new AbortController()
      const result = await indexedPdfSource(
        versionedUrl,
        FakeTransport as never,
        controller.signal,
        onRangeError
      )
      if (!result.range) throw new Error('未命中索引')
      return { fetchMock, controller, versionedUrl, range: result.range, length: entry.length, onDataRange, onRangeError }
    } finally {
      entry.headHash = originalHead
      entry.indexHash = originalIndex
    }
  }

  it('带 ?v= 版本参数时仍能命中无参数的 page-index.bin 索引，并在 Range 请求中保留版本参数', async () => {
    const { fetchMock, versionedUrl } = await prepareIndex()
    expect(fetchMock).toHaveBeenCalledWith(versionedUrl, expect.anything())
    expect(fetchMock).toHaveBeenCalledWith('/open-books/hello-algo-zh-complete/reading/page-index.bin', expect.anything())
  })

  it('中途断流只重取缺少的字节区间一次，再失败才回退', async () => {
    const { fetchMock, range, length, onDataRange, onRangeError } = await prepareIndex()
    fetchMock.mockClear().mockRejectedValueOnce(new Error('断流')).mockResolvedValueOnce(
      new Response(new Uint8Array([7, 8]), {
        status: 206,
        headers: { 'Content-Range': `bytes 262144-262145/${length}` }
      })
    )
    range.requestDataRange(262144, 262146)
    await vi.waitFor(() => expect(onDataRange).toHaveBeenCalledWith(262144, new Uint8Array([7, 8])))
    expect(fetchMock).toHaveBeenCalledTimes(2)
    expect(fetchMock.mock.calls[0]).toEqual(fetchMock.mock.calls[1])
    expect(onRangeError).not.toHaveBeenCalled()

    fetchMock.mockClear().mockRejectedValue(new Error('无法连接'))
    range.requestDataRange(262146, 262148)
    await vi.waitFor(() => expect(onRangeError).toHaveBeenCalledTimes(1))
    expect(fetchMock).toHaveBeenCalledTimes(2)
    expect(onDataRange).toHaveBeenCalledTimes(1)
  })

  it('文档被关闭时不补取、回退或写入旧数据', async () => {
    const { fetchMock, range, controller, onDataRange, onRangeError } = await prepareIndex()
    fetchMock.mockClear().mockImplementation(async () => {
      controller.abort()
      throw new Error('已取消')
    })
    range.requestDataRange(262144, 262146)
    await vi.waitFor(() => expect(controller.signal.aborted).toBe(true))
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(onDataRange).not.toHaveBeenCalled()
    expect(onRangeError).not.toHaveBeenCalled()
  })
})
