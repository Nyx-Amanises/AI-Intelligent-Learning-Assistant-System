import { ref } from 'vue'

export const MIN_REFLOW_FIGURE_ZOOM = 50
export const MAX_REFLOW_FIGURE_ZOOM = 250
export const REFLOW_FIGURE_ZOOM_STEP = 25
export const DEFAULT_REFLOW_FIGURE_ZOOM = 100
export const REFLOW_FIGURE_ZOOM_STORAGE_KEY = 'book-reader-figure-default-zoom'

export const REFLOW_FIGURE_ZOOM_OPTIONS: ReadonlyArray<{
  value: number
  label: string
  description: string
}> = [
  { value: 50, label: '50%', description: '紧凑' },
  { value: 75, label: '75%', description: '适中' },
  { value: 100, label: '100%', description: '栏宽' },
  { value: 125, label: '125%', description: '偏大' },
  { value: 150, label: '150%', description: '大图' }
]

export const clampReflowFigureZoom = (value: number): number => {
  if (!Number.isFinite(value)) return DEFAULT_REFLOW_FIGURE_ZOOM
  return Math.max(MIN_REFLOW_FIGURE_ZOOM, Math.min(MAX_REFLOW_FIGURE_ZOOM, Math.round(value)))
}

const readReflowFigureDefaultZoom = (): number => {
  if (typeof localStorage === 'undefined') return DEFAULT_REFLOW_FIGURE_ZOOM
  try {
    const raw = localStorage.getItem(REFLOW_FIGURE_ZOOM_STORAGE_KEY)
    if (raw === null || raw.trim() === '') return DEFAULT_REFLOW_FIGURE_ZOOM
    const parsed = Number(raw)
    if (!Number.isFinite(parsed)) return DEFAULT_REFLOW_FIGURE_ZOOM
    return clampReflowFigureZoom(parsed)
  } catch {
    return DEFAULT_REFLOW_FIGURE_ZOOM
  }
}

const reflowFigureDefaultZoom = ref<number>(readReflowFigureDefaultZoom())

export const syncReflowFigureDefaultZoom = () => {
  reflowFigureDefaultZoom.value = readReflowFigureDefaultZoom()
  return reflowFigureDefaultZoom.value
}

export const setReflowFigureDefaultZoom = (next: number) => {
  const clamped = clampReflowFigureZoom(next)
  reflowFigureDefaultZoom.value = clamped
  if (typeof localStorage !== 'undefined') {
    try {
      localStorage.setItem(REFLOW_FIGURE_ZOOM_STORAGE_KEY, String(clamped))
    } catch {
      // ignore storage errors
    }
  }
  return clamped
}

export const useReaderPrefs = () => ({
  reflowFigureDefaultZoom,
  reflowFigureZoomOptions: REFLOW_FIGURE_ZOOM_OPTIONS,
  setReflowFigureDefaultZoom,
  syncReflowFigureDefaultZoom
})
