import type { PDFPageProxy } from 'pdfjs-dist'
import {
  detectFigureRegions,
  mergeFiguresIntoReadingBlocks,
  type ReadingBlock
} from '@/utils/pdfReadingLayout'

/**
 * 从 PDF 单页中检测并裁剪非文字插图区域，合并回图文重排块列表。
 * 纯文字页且无内嵌图片、无图注时直接跳过像素检测以保证秒开。
 */
export async function extractReflowFigures(
  page: PDFPageProxy,
  blocks: ReadingBlock[],
  isStale: () => boolean
): Promise<ReadingBlock[]> {
  const base = page.getViewport({ scale: 1 })
  let hasEmbeddedImage = false
  try {
    const ops = await page.getOperatorList()
    // PDF.js OPS image paint opcodes: 82 (paintImageMaskXObject), 85 (paintImageXObject), 88 (paintInlineImageXObject)
    hasEmbeddedImage = ops.fnArray.some((fn) => fn === 82 || fn === 85 || fn === 88)
  } catch {
    hasEmbeddedImage = false
  }
  const hasFigureCaption = blocks.some((b) => b.type === 'caption')
  const bodyChars = blocks.reduce((sum, b) => sum + b.text.replace(/\s+/g, '').length, 0)
  if (!hasEmbeddedImage && !hasFigureCaption && bodyChars >= 16) return blocks

  const renderScale = Math.min(1.6, 900 / Math.max(base.width, base.height))
  const view = page.getViewport({ scale: renderScale })
  const offscreen = window.document.createElement('canvas')
  offscreen.width = Math.ceil(view.width)
  offscreen.height = Math.ceil(view.height)
  const task = page.render({ canvas: offscreen, viewport: view })
  try {
    await task.promise
    if (isStale()) return blocks
    const ctx = offscreen.getContext('2d', { willReadFrequently: true })
    if (!ctx) return blocks
    const pixels = ctx.getImageData(0, 0, offscreen.width, offscreen.height)
    const regions = detectFigureRegions(pixels, blocks, hasEmbeddedImage)
    if (!regions.length) return blocks

    const extracted = []
    for (const region of regions.slice(0, 4)) {
      const sx = Math.max(0, Math.floor(region.leftRatio * offscreen.width))
      const sy = Math.max(0, Math.floor(region.topRatio * offscreen.height))
      const sw = Math.min(offscreen.width - sx, Math.ceil((region.rightRatio - region.leftRatio) * offscreen.width))
      const sh = Math.min(offscreen.height - sy, Math.ceil((region.bottomRatio - region.topRatio) * offscreen.height))
      if (sw < 40 || sh < 30) continue
      const crop = window.document.createElement('canvas')
      crop.width = sw
      crop.height = sh
      const cropCtx = crop.getContext('2d')
      if (!cropCtx) continue
      cropCtx.fillStyle = '#ffffff'
      cropCtx.fillRect(0, 0, sw, sh)
      cropCtx.drawImage(offscreen, sx, sy, sw, sh, 0, 0, sw, sh)
      extracted.push({
        region,
        topRatio: region.topRatio,
        bottomRatio: region.bottomRatio,
        imageUrl: crop.toDataURL('image/png'),
        width: sw,
        height: sh
      })
      crop.width = 0
      crop.height = 0
    }
    return mergeFiguresIntoReadingBlocks(blocks, extracted)
  } catch {
    return blocks
  } finally {
    offscreen.width = 0
    offscreen.height = 0
  }
}
