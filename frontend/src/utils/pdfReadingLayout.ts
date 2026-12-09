/** Reflow PDF text without treating every printed line as a paragraph. */
export interface PdfReadingSpan {
  str: string
  transform: number[]
  width: number
  height: number
  fontName: string
  hasEOL: boolean
  color?: string
  bold?: boolean
  italic?: boolean
  monospace?: boolean
}
export interface ReadingRun {
  text: string
  color?: string
  bold?: boolean
  italic?: boolean
  monospace?: boolean
  script?: 'sup' | 'sub'
}
export interface ReadingBlock {
  type: 'paragraph' | 'heading' | 'code' | 'caption' | 'figure'
  text: string
  runs: ReadingRun[]
  /** 块在 PDF 页面中的纵向范围（自顶向下归一化 0..1），用于把图解精准插回重排顺序。 */
  topRatio?: number
  bottomRatio?: number
  /** 重排模式下从原页截取的插图/图解 data URL。 */
  imageUrl?: string
  imageWidth?: number
  imageHeight?: number
  imageRegion?: FigureRegion
}
interface ReadingLine {
  text: string
  runs: ReadingRun[]
  x: number
  y: number
  end: number
  height: number
  monoCharacters: number
}

function appendRun(runs: ReadingRun[], run: ReadingRun) {
  if (!run.text) return
  const last = runs.at(-1)
  if (
    last &&
    last.color === run.color &&
    last.bold === run.bold &&
    last.italic === run.italic &&
    last.monospace === run.monospace &&
    last.script === run.script
  ) {
    last.text += run.text
  } else {
    runs.push({ ...run })
  }
}

function appendRuns(runs: ReadingRun[], additions: ReadingRun[]) {
  for (const run of additions) appendRun(runs, run)
}

function trimRuns(runs: ReadingRun[]): ReadingRun[] {
  const trimmed = runs.map((run) => ({ ...run }))
  while (trimmed.length) {
    trimmed[0]!.text = trimmed[0]!.text.trimStart()
    if (trimmed[0]!.text) break
    trimmed.shift()
  }
  while (trimmed.length) {
    trimmed[trimmed.length - 1]!.text = trimmed[trimmed.length - 1]!.text.trimEnd()
    if (trimmed[trimmed.length - 1]!.text) break
    trimmed.pop()
  }
  return trimmed
}

function runsText(runs: ReadingRun[]): string {
  return runs.map((run) => run.text).join('')
}

export function reflowPdfText(
  items: PdfReadingSpan[],
  styles: Record<string, { fontFamily: string }>,
  pageHeight?: number
): ReadingBlock[] {
  const lines: ReadingLine[] = []
  let line: ReadingLine | undefined
  for (const item of items) {
    if (!item.str) {
      if (item.hasEOL) line = undefined
      continue
    }
    const x = item.transform[4] || 0
    const y = item.transform[5] || 0
    const height = Math.max(1, Math.abs(item.height || item.transform[3] || 10))
    const mono = item.monospace ?? /mono|courier|consolas/i.test(styles[item.fontName]?.fontFamily || '')
    const characters = item.str.replace(/\s/g, '').length
    const run: ReadingRun = {
      text: item.str,
      color: item.color,
      bold: item.bold,
      italic: item.italic,
      monospace: mono
    }
    const refHeight = line ? Math.max(height, line.height) : height
    const deltaY = line ? y - line.y : 0
    const isHorizontallyContinuing = Boolean(
      line && x >= line.end - refHeight * 0.85 && x <= line.end + refHeight * 2.8
    )
    const isInlineScript = Boolean(
      line &&
      isHorizontallyContinuing &&
      Math.abs(deltaY) > refHeight * 0.14 &&
      Math.abs(deltaY) <= refHeight * 0.82 &&
      height <= line.height * 0.96
    )
    const isSameLine = Boolean(line && (Math.abs(deltaY) <= refHeight * 0.45 || isInlineScript))
    if (isInlineScript) {
      run.script = deltaY > 0 ? 'sup' : 'sub'
    }
    if (!line || !isSameLine) {
      line = { text: item.str, runs: [run], x, y, end: x + item.width, height, monoCharacters: mono ? characters : 0 }
      lines.push(line)
    } else {
      const gap = x - line.end
      const prevRun = line.runs.at(-1)
      const spaceCount = mono && prevRun?.monospace ? Math.min(12, Math.max(1, Math.round(gap / (height * 0.6)))) : 1
      const startsWithClosingPunctuation = /^[\s),.;:!?，。；：！？\]}）]/.test(item.str)
      const needsSeparator =
        !isInlineScript &&
        !(prevRun?.script && startsWithClosingPunctuation) &&
        gap > height * 0.18 &&
        !/\s$/.test(line.text) &&
        !startsWithClosingPunctuation
      const separator = needsSeparator ? ' '.repeat(spaceCount) : ''
      if (!isInlineScript) {
        const oldLength = line.text.trim().length
        const addedLength = item.str.trim().length
        if (oldLength + addedLength) {
          line.height = (line.height * oldLength + height * addedLength) / (oldLength + addedLength)
        }
      }
      if (separator) {
        appendRun(line.runs, { ...prevRun, script: undefined, text: separator })
      }
      appendRun(line.runs, run)
      line.text += separator + item.str
      line.end = Math.max(line.end, x + item.width)
      line.monoCharacters += mono ? characters : 0
    }
    if (item.hasEOL) line = undefined
  }
  const weightedSizes = lines.flatMap((item) => Array(Math.min(item.text.length, 100)).fill(item.height) as number[])
  weightedSizes.sort((a, b) => a - b)
  const bodySize = weightedSizes[Math.floor(weightedSizes.length / 2)] || 10
  const blocks: ReadingBlock[] = []
  const codeLines = new Map<ReadingBlock, ReadingLine[]>()
  const toTopRatio = (lineTopY: number) =>
    pageHeight && pageHeight > 0 ? Math.max(0, Math.min(1, 1 - lineTopY / pageHeight)) : undefined
  const toBottomRatio = (lineBottomY: number) =>
    pageHeight && pageHeight > 0 ? Math.max(0, Math.min(1, 1 - lineBottomY / pageHeight)) : undefined
  let previous: ReadingLine | undefined
  for (const current of lines) {
    const text = current.text.trim()
    if (!text) continue
    const atPageEdge = pageHeight && (current.y > pageHeight * 0.9 || current.y < pageHeight * 0.08)
    // Running page numbers and website headers are navigation furniture, not body paragraphs.
    if (atPageEdge && (/^\d+$/.test(text) || (text.length < 120 && /www[.．]|https?:\/\//.test(text)))) continue
    const type: ReadingBlock['type'] =
      current.monoCharacters > text.replace(/\s/g, '').length * 0.65 || /^(?:#\s|\/\/|\/\*)/.test(text)
        ? 'code'
        : current.height > bodySize * 1.13 || /^(?:第.{1,12}[章节]|\d+(?:\.\d+)+\s*[^\d\s]|\d+[.．]\s+\S)/.test(text)
          ? 'heading'
          : /^(?:图|表)\s*\d|^Figure\s+\d|^(?:https?:\/\/|www\.)/.test(text) || /^\d+$/.test(text)
            ? 'caption'
            : 'paragraph'
    const currentTopRatio = toTopRatio(current.y + current.height)
    const currentBottomRatio = toBottomRatio(current.y - current.height * 0.25)
    const last = blocks.at(-1)
    const lineGap = previous ? Math.abs(current.y - previous.y) : Infinity
    const sameParagraph =
      previous &&
      type === 'paragraph' &&
      last?.type === 'paragraph' &&
      lineGap < bodySize * 1.9 &&
      Math.abs(previous.x - current.x) < bodySize * 1.6 &&
      Math.abs(previous.height - current.height) < bodySize * 0.12 &&
      !/[。！？!?：:]$/.test(previous.text.trimEnd()) &&
      !/^[•●▪\-*]\s/.test(text)
    if (last && type === 'code' && last.type === 'code' && lineGap < bodySize * 2) {
      codeLines.get(last)?.push(current)
      if (currentTopRatio !== undefined && (last.topRatio === undefined || currentTopRatio < last.topRatio))
        last.topRatio = currentTopRatio
      if (currentBottomRatio !== undefined && (last.bottomRatio === undefined || currentBottomRatio > last.bottomRatio))
        last.bottomRatio = currentBottomRatio
    } else if (last && sameParagraph) {
      const betweenLatinWords = /[A-Za-z0-9,;.)]$/.test(last.text) && /^[A-Za-z0-9(]/.test(text)
      appendRun(last.runs, { ...last.runs.at(-1), text: betweenLatinWords ? ' ' : '' })
      appendRuns(last.runs, trimRuns(current.runs))
      last.text = runsText(last.runs)
      if (currentTopRatio !== undefined && (last.topRatio === undefined || currentTopRatio < last.topRatio))
        last.topRatio = currentTopRatio
      if (currentBottomRatio !== undefined && (last.bottomRatio === undefined || currentBottomRatio > last.bottomRatio))
        last.bottomRatio = currentBottomRatio
    } else {
      const runs = trimRuns(current.runs)
      const block: ReadingBlock = {
        type,
        text: runsText(runs),
        runs,
        topRatio: currentTopRatio,
        bottomRatio: currentBottomRatio
      }
      blocks.push(block)
      if (type === 'code') codeLines.set(block, [current])
    }
    previous = current
  }
  for (const [block, code] of codeLines) {
    const origin = Math.min(...code.map((item) => item.x))
    block.runs = []
    for (const [index, item] of code.entries()) {
      if (index) appendRun(block.runs, { text: '\n' })
      const indent = ' '.repeat(Math.min(48, Math.max(0, Math.round((item.x - origin) / (item.height * 0.6)))))
      appendRun(block.runs, { text: indent, monospace: true })
      appendRuns(block.runs, item.runs)
    }
    block.text = runsText(block.runs)
  }
  return blocks
}

export interface PageBounds {
  x: number
  y: number
  width: number
  height: number
}

/** Measure rendered marks, including diagrams; never crop based only on text. */
export function measurePageInk(pixels: ImageData, pageWidth: number, pageHeight: number): PageBounds {
  let left = pixels.width,
    top = pixels.height,
    right = -1,
    bottom = -1
  for (let y = 0; y < pixels.height; y++) {
    for (let x = 0; x < pixels.width; x++) {
      const index = (y * pixels.width + x) * 4
      if (
        pixels.data[index + 3]! > 8 &&
        Math.min(pixels.data[index]!, pixels.data[index + 1]!, pixels.data[index + 2]!) < 248
      ) {
        left = Math.min(left, x)
        right = Math.max(right, x)
        top = Math.min(top, y)
        bottom = Math.max(bottom, y)
      }
    }
  }
  if (right < left) return { x: 0, y: 0, width: pageWidth, height: pageHeight }
  const scaleX = pageWidth / pixels.width,
    scaleY = pageHeight / pixels.height
  // Bound the crop on sparse title pages and keep a little space around every mark.
  const x = Math.max(0, Math.min(left * scaleX - 8, pageWidth * 0.15))
  const y = Math.max(0, Math.min(top * scaleY - 8, pageHeight * 0.08))
  const endX = Math.min(pageWidth, Math.max((right + 1) * scaleX + 8, pageWidth * 0.85))
  const endY = Math.min(pageHeight, Math.max((bottom + 1) * scaleY + 8, pageHeight * 0.8))
  return { x, y, width: endX - x, height: endY - y }
}

export interface FigureRegion {
  topRatio: number
  bottomRatio: number
  leftRatio: number
  rightRatio: number
}

/**
 * 在重排模式下识别 PDF 页内的插图/图解区域：
 * 利用已渲染像素与正文行分布，找出非纯文字的大块图形带（兼容位图插画、算法流程图、公式图与封面页）。
 */
export function detectFigureRegions(
  pixels: ImageData,
  blocks: ReadingBlock[],
  hasEmbeddedImage: boolean
): FigureRegion[] {
  const { width, height, data } = pixels
  if (width < 40 || height < 40) return []

  // 页面几乎无正文（例如封面页或纯图页）时，直接提取整页有效内容作为插图。
  const bodyCharCount = blocks
    .filter((block) => block.type === 'paragraph' || block.type === 'heading' || block.type === 'code')
    .reduce((sum, block) => sum + block.text.replace(/\s+/g, '').length, 0)
  if (bodyCharCount < 16) {
    const bounds = measurePageInk(pixels, 1, 1)
    if (bounds.height > 0.12 && bounds.width > 0.12) {
      return [
        {
          topRatio: bounds.y,
          bottomRatio: bounds.y + bounds.height,
          leftRatio: bounds.x,
          rightRatio: bounds.x + bounds.width
        }
      ]
    }
    return []
  }

  // 忽略页眉与页脚装饰区（上下各 6%）。
  const minRow = Math.floor(height * 0.06)
  const maxRow = Math.ceil(height * 0.94)
  const textRowMask = new Uint8Array(height)

  // 只把确定的正文段落、大标题和代码块标记为“纯文本行”；图内短标签（常被拆成零碎段落）留给后续色彩/间隙判断。
  for (const block of blocks) {
    if (block.topRatio === undefined || block.bottomRatio === undefined) continue
    const isSolidTextBlock =
      block.type === 'code' ||
      block.type === 'heading' ||
      (block.type === 'paragraph' && block.text.trim().length >= 18) ||
      block.type === 'caption'
    if (!isSolidTextBlock) continue
    const start = Math.max(0, Math.floor(block.topRatio * height) - 3)
    const end = Math.min(height - 1, Math.ceil(block.bottomRatio * height) + 3)
    for (let y = start; y <= end; y++) textRowMask[y] = 1
  }

  const rowInkCount = new Uint16Array(height)
  const rowColorCount = new Uint16Array(height)
  const rowMinX = new Int32Array(height).fill(width)
  const rowMaxX = new Int32Array(height).fill(-1)

  for (let y = minRow; y < maxRow; y++) {
    let ink = 0
    let colorful = 0
    let left = width
    let right = -1
    const rowOffset = y * width * 4
    for (let x = 0; x < width; x++) {
      const idx = rowOffset + x * 4
      const a = data[idx + 3]!
      if (a <= 12) continue
      const r = data[idx]!
      const g = data[idx + 1]!
      const b = data[idx + 2]!
      const minCh = Math.min(r, g, b)
      const maxCh = Math.max(r, g, b)
      if (minCh < 242) {
        ink++
        if (x < left) left = x
        if (x > right) right = x
        if (maxCh - minCh > 24) colorful++
      }
    }
    rowInkCount[y] = ink
    rowColorCount[y] = colorful
    rowMinX[y] = left
    rowMaxX[y] = right
  }

  // 逐行扫描非纯文本区的连续墨迹带，容许图解内部最多 18px 留白。
  const gapTolerance = Math.max(10, Math.round(height * 0.022))
  const minFigureHeight = Math.max(44, Math.round(height * (hasEmbeddedImage ? 0.075 : 0.095)))
  const regions: FigureRegion[] = []
  let bandStart = -1
  let bandEnd = -1
  let blankRun = 0

  const flushBand = () => {
    if (bandStart < 0 || bandEnd <= bandStart) return
    const bandHeight = bandEnd - bandStart + 1
    if (bandHeight < minFigureHeight) return
    let left = width
    let right = -1
    let totalInk = 0
    let totalColor = 0
    for (let y = bandStart; y <= bandEnd; y++) {
      if (rowInkCount[y]! > 0) {
        totalInk += rowInkCount[y]!
        totalColor += rowColorCount[y]!
        if (rowMinX[y]! < left) left = rowMinX[y]!
        if (rowMaxX[y]! > right) right = rowMaxX[y]!
      }
    }
    const bandWidth = right - left + 1
    const inkDensity = totalInk / Math.max(1, bandWidth * bandHeight)
    const colorRatio = totalColor / Math.max(1, totalInk)
    // 过滤细分割线或极稀疏杂点：需要足够宽高与像素密度或彩色图形特征。
    if (bandWidth < width * 0.16) return
    if (!hasEmbeddedImage && inkDensity < 0.025 && colorRatio < 0.12) return
    const padX = Math.max(6, Math.round(width * 0.015))
    const padY = Math.max(6, Math.round(height * 0.01))
    regions.push({
      topRatio: Math.max(0, (bandStart - padY) / height),
      bottomRatio: Math.min(1, (bandEnd + padY) / height),
      leftRatio: Math.max(0, (left - padX) / width),
      rightRatio: Math.min(1, (right + padX) / width)
    })
  }

  for (let y = minRow; y < maxRow; y++) {
    const isGraphicRow = textRowMask[y] === 0 && rowInkCount[y]! >= 6
    if (isGraphicRow) {
      if (bandStart < 0) bandStart = y
      bandEnd = y
      blankRun = 0
    } else if (bandStart >= 0) {
      blankRun++
      if (textRowMask[y] === 1 || blankRun > gapTolerance) {
        flushBand()
        bandStart = -1
        bandEnd = -1
        blankRun = 0
      }
    }
  }
  flushBand()
  return regions
}

/** 将提取出的插图按页面纵向位置合并进重排文字块，并剔除落在插图内部已被截图包含的零碎图注文字。 */
export function mergeFiguresIntoReadingBlocks(
  blocks: ReadingBlock[],
  figures: {
    topRatio: number
    bottomRatio: number
    imageUrl: string
    width: number
    height: number
    region?: FigureRegion
  }[]
): ReadingBlock[] {
  if (!figures.length) return blocks
  const filteredText = blocks.filter((block) => {
    if (block.type === 'caption' || block.topRatio === undefined || block.bottomRatio === undefined) return true
    const mid = (block.topRatio + block.bottomRatio) / 2
    const insideFigure = figures.some((fig) => mid >= fig.topRatio && mid <= fig.bottomRatio)
    return !(insideFigure && block.text.trim().length < 22)
  })
  const combined: ReadingBlock[] = [
    ...filteredText,
    ...figures.map((fig) => ({
      type: 'figure' as const,
      text: '',
      runs: [],
      topRatio: fig.topRatio,
      bottomRatio: fig.bottomRatio,
      imageUrl: fig.imageUrl,
      imageWidth: fig.width,
      imageHeight: fig.height,
      imageRegion: fig.region
    }))
  ]
  return combined.sort((a, b) => (a.topRatio ?? 0.5) - (b.topRatio ?? 0.5))
}
