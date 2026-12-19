import pdfWorkerUrl from 'pdfjs-dist/build/pdf.worker.min.mjs?worker&url'

export interface ExtractedResourceSample {
  fileName: string
  fileType: 'PDF' | 'TXT' | 'MD'
  pageCount?: number
  pdfTitle?: string
  pdfAuthor?: string
  pdfSubject?: string
  pdfKeywords?: string
  sampleText: string
  sampledPages?: number
  isScannedPdf?: boolean
}

const MAX_PDF_SAMPLE_PAGES = 10
const MAX_SAMPLE_CHARS = 12000
const MAX_TEXT_SLICE_BYTES = 64 * 1024

function detectFileType(name: string): 'PDF' | 'TXT' | 'MD' {
  const lower = name.toLowerCase()
  if (lower.endsWith('.pdf')) return 'PDF'
  if (lower.endsWith('.md')) return 'MD'
  return 'TXT'
}

function cleanMetaString(value: unknown, maxLen: number): string | undefined {
  if (typeof value !== 'string') return undefined
  const trimmed = value.replace(/\s+/g, ' ').trim()
  if (!trimmed) return undefined
  return trimmed.slice(0, maxLen)
}

function normalizeSampleText(raw: string): string {
  return raw
    .replace(/\r\n?/g, '\n')
    .replace(/[ \t]+\n/g, '\n')
    .replace(/\n{3,}/g, '\n\n')
    .trim()
    .slice(0, MAX_SAMPLE_CHARS)
}

async function readTextSlice(file: File): Promise<string> {
  const slice = file.slice(0, MAX_TEXT_SLICE_BYTES)
  if (typeof slice.text === 'function') {
    return await slice.text()
  }
  return await new Promise<string>((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => resolve(typeof reader.result === 'string' ? reader.result : '')
    reader.onerror = () => reject(reader.error || new Error('读取文本失败'))
    reader.readAsText(slice, 'utf-8')
  })
}

async function extractPdfSample(file: File): Promise<ExtractedResourceSample> {
  const pdf = await import('pdfjs-dist')
  pdf.GlobalWorkerOptions.workerSrc = pdfWorkerUrl

  const buffer = await file.arrayBuffer()
  const loadingTask = pdf.getDocument({
    data: new Uint8Array(buffer),
    useWorkerFetch: false,
    isEvalSupported: false
  })
  const doc = await loadingTask.promise

  try {
    const pageCount = doc.numPages
    let pdfTitle: string | undefined
    let pdfAuthor: string | undefined
    let pdfSubject: string | undefined
    let pdfKeywords: string | undefined

    try {
      const metadata = await doc.getMetadata()
      const info = (metadata?.info || {}) as Record<string, unknown>
      pdfTitle = cleanMetaString(info.Title, 300)
      pdfAuthor = cleanMetaString(info.Author, 200)
      pdfSubject = cleanMetaString(info.Subject, 300)
      pdfKeywords = cleanMetaString(info.Keywords, 400)
    } catch {
      // 忽略损坏的 PDF 元数据字段，继续提取前几页文本。
    }

    const pagesToRead = Math.min(pageCount, MAX_PDF_SAMPLE_PAGES)
    const chunks: string[] = []
    let collectedChars = 0
    let sampledPages = 0

    for (let pageNo = 1; pageNo <= pagesToRead; pageNo += 1) {
      const page = await doc.getPage(pageNo)
      try {
        const textContent = await page.getTextContent()
        const pageText = textContent.items
          .map((item) => ('str' in item && typeof item.str === 'string' ? item.str : ''))
          .join(' ')
          .replace(/\s+/g, ' ')
          .trim()
        sampledPages = pageNo
        if (pageText) {
          chunks.push(`[第 ${pageNo} 页] ${pageText}`)
          collectedChars += pageText.length
        }
      } finally {
        page.cleanup()
      }
      if (collectedChars >= MAX_SAMPLE_CHARS) {
        break
      }
    }

    const sampleText = normalizeSampleText(chunks.join('\n'))
    return {
      fileName: file.name,
      fileType: 'PDF',
      pageCount,
      pdfTitle,
      pdfAuthor,
      pdfSubject,
      pdfKeywords,
      sampleText,
      sampledPages,
      isScannedPdf: sampleText.length < 40
    }
  } finally {
    try {
      await doc.destroy()
    } catch {
      // 忽略清理异常
    }
  }
}

export async function extractResourceSample(file: File): Promise<ExtractedResourceSample> {
  const fileType = detectFileType(file.name)
  if (fileType === 'PDF') {
    return await extractPdfSample(file)
  }
  const rawText = await readTextSlice(file)
  return {
    fileName: file.name,
    fileType,
    sampleText: normalizeSampleText(rawText)
  }
}
