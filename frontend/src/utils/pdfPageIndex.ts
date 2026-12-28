import pageIndexes from '@/config/pdfPageIndexes.json'
import type { PDFDataRangeTransport } from 'pdfjs-dist'

export const PDF_RANGE_SIZE = 256 * 1024

// A version check for byte ranges from the same static site, including plain HTTP deployments.
function fingerprint(bytes: Uint8Array) {
  let hash = 2166136261
  for (const byte of bytes) hash = Math.imul(hash ^ byte, 16777619)
  return hash >>> 0
}

/** Present the original PDF and its compact incremental page index as one range-readable file. */
export async function indexedPdfSource(
  url: string,
  Transport: typeof PDFDataRangeTransport,
  signal: AbortSignal,
  onRangeError: () => void
) {
  const baseUrl = url.split('?', 1)[0]
  const index = pageIndexes[baseUrl as keyof typeof pageIndexes]
  if (!index) return { url }
  const requestRange = (begin: number, end: number) =>
    fetch(url, { headers: { Range: `bytes=${begin}-${end - 1}` }, signal })
  const matches = (response: Response, begin: number, end: number) =>
    response.status === 206 && response.headers.get('Content-Range') === `bytes ${begin}-${end - 1}/${index.length}`
  try {
    const [first, appendix] = await Promise.all([
      requestRange(0, PDF_RANGE_SIZE),
      fetch(baseUrl.replace(/book\.pdf$/, 'reading/page-index.bin'), { signal })
    ])
    // Some static hosts ignore Range. Reuse that full response instead of fetching it twice.
    if (first.status === 200) return { data: new Uint8Array(await first.arrayBuffer()) }
    if (!matches(first, 0, PDF_RANGE_SIZE) || !appendix.ok) return { url }
    const [headBuffer, tailBuffer] = await Promise.all([first.arrayBuffer(), appendix.arrayBuffer()])
    const head = new Uint8Array(headBuffer)
    const tail = new Uint8Array(tailBuffer)
    if (fingerprint(head) !== index.headHash || fingerprint(tail) !== index.indexHash) return { url }

    const fetchChunk = async (begin: number, end: number) => {
      const response = await requestRange(begin, end)
      if (!matches(response, begin, end)) throw new Error('Invalid PDF range')
      const data = new Uint8Array(await response.arrayBuffer())
      if (data.length !== end - begin) throw new Error('Incomplete PDF range')
      return data
    }

    class IndexedRanges extends Transport {
      override requestDataRange(begin: number, end: number) {
        // PDF.js registers the range reader after this method returns. A range
        // entirely within our in-memory appendix must also be delivered asynchronously.
        queueMicrotask(() => {
          void this.readRange(begin, end).catch(() => {
            if (!signal.aborted) onRangeError()
          })
        })
      }

      private async readRange(begin: number, end: number) {
        if (signal.aborted) return
        const bytes = new Uint8Array(end - begin)
        const pdfEnd = Math.min(end, index.length)
        if (begin < pdfEnd) {
          // 短暂断流仅补取失败区间一次，切换或关闭文档时不再补取。
          const data = await fetchChunk(begin, pdfEnd).catch((error) => {
            if (signal.aborted) throw error
            return fetchChunk(begin, pdfEnd)
          })
          bytes.set(data)
        }
        if (end > index.length) {
          const start = Math.max(begin, index.length)
          bytes.set(tail.subarray(start - index.length, end - index.length), start - begin)
        }
        if (!signal.aborted) this.onDataRange(begin, bytes)
      }
    }
    return { range: new IndexedRanges(index.length + tail.length, head, true) }
  } catch (error) {
    if (signal.aborted) throw error
    return { url }
  }
}
