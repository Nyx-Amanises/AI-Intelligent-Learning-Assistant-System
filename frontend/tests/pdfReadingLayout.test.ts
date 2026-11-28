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

  it('keeps inline math superscripts and subscripts on the same line without breaking or reordering', () => {
    const blocks = reflowPdfText(
      [
        {
          str: '4. 指数阶 ',
          transform: [10.5, 0, 0, 10.5, 56.69, 317.695],
          width: 59.6,
          height: 10.5,
          fontName: 'body',
          hasEOL: false,
          bold: true
        },
        {
          str: '𝑂(2',
          transform: [11.881, 0, 0, 11.881, 116.35, 317.695],
          width: 19.675,
          height: 11.881,
          fontName: 'math',
          hasEOL: false,
          bold: true
        },
        {
          str: '𝑛',
          transform: [8.317, 0, 0, 8.317, 136.037, 322.008],
          width: 5.872,
          height: 8.317,
          fontName: 'math',
          hasEOL: false,
          bold: true
        },
        {
          str: ')',
          transform: [11.881, 0, 0, 11.881, 142.407, 317.695],
          width: 4.622,
          height: 11.881,
          fontName: 'math',
          hasEOL: true,
          bold: true
        },
        {
          str: '指数阶常见于二叉树。节点数量为 2',
          transform: [10.5, 0, 0, 10.5, 56.69, 289.092],
          width: 180,
          height: 10.5,
          fontName: 'body',
          hasEOL: false
        },
        {
          str: '𝑛',
          transform: [8.317, 0, 0, 8.317, 237.0, 293.405],
          width: 5.872,
          height: 8.317,
          fontName: 'math',
          hasEOL: false
        },
        {
          str: '−1，占用 O(2',
          transform: [10.5, 0, 0, 10.5, 243.5, 289.092],
          width: 68,
          height: 10.5,
          fontName: 'body',
          hasEOL: false
        },
        {
          str: '𝑛',
          transform: [8.317, 0, 0, 8.317, 312.0, 293.405],
          width: 5.872,
          height: 8.317,
          fontName: 'math',
          hasEOL: false
        },
        {
          str: ') 空间。',
          transform: [10.5, 0, 0, 10.5, 318.4, 289.092],
          width: 36,
          height: 10.5,
          fontName: 'body',
          hasEOL: true
        }
      ],
      { body: { fontFamily: 'sans-serif' }, math: { fontFamily: 'serif' } },
      842
    )

    expect(blocks).toHaveLength(2)
    expect(blocks[0]?.text).toBe('4. 指数阶 𝑂(2𝑛)')
    expect(blocks[0]?.runs.some((run) => run.script === 'sup' && run.text === '𝑛')).toBe(true)
    expect(blocks[1]?.text).toBe('指数阶常见于二叉树。节点数量为 2𝑛−1，占用 O(2𝑛) 空间。')
    expect(blocks[1]?.runs.filter((run) => run.script === 'sup')).toHaveLength(2)
  })
})
