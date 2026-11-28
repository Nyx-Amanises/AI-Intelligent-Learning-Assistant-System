import { describe, expect, it } from 'vitest'
import { detectFigureRegions, mergeFiguresIntoReadingBlocks, reflowPdfText } from '@/utils/pdfReadingLayout'

const createPixelBuffer = (width: number, height: number) => {
  const data = new Uint8ClampedArray(width * height * 4)
  for (let i = 0; i < data.length; i += 4) {
    data[i] = 255
    data[i + 1] = 255
    data[i + 2] = 255
    data[i + 3] = 255
  }
  return { width, height, data } as unknown as ImageData
}

const paintRect = (
  pixels: ImageData,
  x0: number,
  y0: number,
  x1: number,
  y1: number,
  rgb: [number, number, number]
) => {
  for (let y = y0; y < y1; y++) {
    for (let x = x0; x < x1; x++) {
      const idx = (y * pixels.width + x) * 4
      pixels.data[idx] = rgb[0]
      pixels.data[idx + 1] = rgb[1]
      pixels.data[idx + 2] = rgb[2]
      pixels.data[idx + 3] = 255
    }
  }
}

describe('pdfReadingLayout figure detection and reflow merging', () => {
  it('tracks normalized vertical ratios on reflowed blocks and interleaves figures cleanly', () => {
    const blocks = reflowPdfText(
      [
        {
          str: '第一章 算法概述',
          transform: [16, 0, 0, 16, 60, 720],
          width: 120,
          height: 16,
          fontName: 'body',
          hasEOL: true
        },
        {
          str: '算法是解决特定问题的一系列清晰步骤，下面展示了核心流程结构。',
          transform: [11, 0, 0, 11, 60, 680],
          width: 420,
          height: 11,
          fontName: 'body',
          hasEOL: true
        },
        {
          str: '图1-1 算法流程图',
          transform: [10, 0, 0, 10, 220, 320],
          width: 120,
          height: 10,
          fontName: 'body',
          hasEOL: true
        },
        {
          str: '综上可以看出时间复杂度决定了程序在大数据规模下的运行效率。',
          transform: [11, 0, 0, 11, 60, 240],
          width: 420,
          height: 11,
          fontName: 'body',
          hasEOL: true
        }
      ],
      { body: { fontFamily: 'sans-serif' } },
      800
    )

    expect(blocks).toHaveLength(4)
    expect(blocks[0]?.topRatio).toBeLessThan(0.15)
    expect(blocks[2]?.type).toBe('caption')

    const pixels = createPixelBuffer(300, 400)
    // Paint a colorful diagram between y=120..220 (topRatio ~0.30..0.55)
    paintRect(pixels, 50, 120, 250, 220, [36, 168, 152])

    const regions = detectFigureRegions(pixels, blocks, true)
    expect(regions).toHaveLength(1)
    expect(regions[0]!.topRatio).toBeGreaterThan(0.25)
    expect(regions[0]!.bottomRatio).toBeLessThan(0.6)

    const merged = mergeFiguresIntoReadingBlocks(blocks, [
      {
        topRatio: regions[0]!.topRatio,
        bottomRatio: regions[0]!.bottomRatio,
        imageUrl: 'data:image/png;base64,test',
        width: 200,
        height: 100
      }
    ])
    expect(merged.map((b) => b.type)).toEqual(['heading', 'paragraph', 'figure', 'caption', 'paragraph'])
  })

  it('captures full visual page as figure on text-sparse cover pages', () => {
    const pixels = createPixelBuffer(300, 400)
    paintRect(pixels, 20, 30, 280, 360, [42, 180, 165])
    const regions = detectFigureRegions(pixels, [], true)
    expect(regions).toHaveLength(1)
    expect(regions[0]!.bottomRatio - regions[0]!.topRatio).toBeGreaterThan(0.7)
  })
})
