<template>
  <div class="usage-chart" @mouseleave="hoveredIndex = null">
    <div v-if="!points.length" class="usage-chart__empty">当前时间范围内暂无调用记录</div>
    <template v-else>
      <div class="usage-chart__stage">
        <svg
          class="usage-chart__svg"
          :viewBox="`0 0 ${VIEW_W} ${VIEW_H}`"
          preserveAspectRatio="none"
          role="img"
          :aria-label="ariaLabel"
        >
          <defs>
            <linearGradient :id="gradientId" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" :stop-color="accentColor" stop-opacity="0.22" />
              <stop offset="100%" :stop-color="accentColor" stop-opacity="0.01" />
            </linearGradient>
          </defs>

          <!-- 水平辅助网格线 -->
          <g class="usage-chart__grid">
            <line
              v-for="tick in yTicks"
              :key="tick.y"
              :x1="PAD_L"
              :x2="VIEW_W - PAD_R"
              :y1="tick.y"
              :y2="tick.y"
            />
          </g>

          <!-- Y 轴刻度标签 -->
          <g class="usage-chart__y-labels">
            <text
              v-for="tick in yTicks"
              :key="`t-${tick.y}`"
              :x="PAD_L - 10"
              :y="tick.y + 4"
              text-anchor="end"
            >
              {{ tick.label }}
            </text>
          </g>

          <!-- 柱状图模式 -->
          <g v-if="mode === 'bar'">
            <rect
              v-for="(bar, idx) in bars"
              :key="points[idx].key"
              :x="bar.x"
              :y="bar.y"
              :width="bar.w"
              :height="bar.h"
              rx="4"
              :fill="accentColor"
              :opacity="hoveredIndex === null || hoveredIndex === idx ? 0.92 : 0.45"
              class="usage-chart__bar"
              @mouseenter="hoveredIndex = idx"
            />
          </g>

          <!-- 平滑面积折线图模式 -->
          <g v-else>
            <path v-if="areaPath" :d="areaPath" :fill="`url(#${gradientId})`" />
            <path
              v-if="linePath"
              :d="linePath"
              fill="none"
              :stroke="accentColor"
              stroke-width="2.2"
              stroke-linecap="round"
              stroke-linejoin="round"
            />
            <line
              v-if="hoveredIndex !== null && coords[hoveredIndex]"
              :x1="coords[hoveredIndex].x"
              :x2="coords[hoveredIndex].x"
              :y1="PAD_T"
              :y2="PLOT_BOTTOM"
              class="usage-chart__crosshair"
            />
            <circle
              v-for="(pt, idx) in coords"
              :key="`pt-${points[idx].key}`"
              :cx="pt.x"
              :cy="pt.y"
              :r="hoveredIndex === idx ? 5 : points.length <= 16 ? 3 : 0"
              :fill="accentColor"
              stroke="var(--panel)"
              stroke-width="2"
            />
            <!-- 透明悬停命中条 -->
            <rect
              v-for="(pt, idx) in coords"
              :key="`hit-${points[idx].key}`"
              :x="pt.hitX"
              :y="PAD_T"
              :width="pt.hitW"
              :height="PLOT_H"
              fill="transparent"
              class="usage-chart__hit"
              @mouseenter="hoveredIndex = idx"
            />
          </g>

          <!-- X 轴刻度标签 -->
          <g class="usage-chart__x-labels">
            <text
              v-for="item in xLabels"
              :key="item.key"
              :x="item.x"
              :y="VIEW_H - 10"
              text-anchor="middle"
            >
              {{ item.label }}
            </text>
          </g>
        </svg>

        <!-- 悬浮提示卡 -->
        <div
          v-if="hoveredPoint"
          class="usage-chart__tooltip"
          :style="{ left: `${tooltipLeftPercent}%` }"
          role="status"
        >
          <strong>{{ hoveredPoint.label }}</strong>
          <div class="usage-chart__tooltip-main">
            <i :style="{ background: accentColor }" />
            <span>{{ seriesName }}：<b>{{ formatValue(hoveredPoint.value) }}</b></span>
          </div>
          <small v-if="hoveredPoint.sub">{{ hoveredPoint.sub }}</small>
        </div>
      </div>

      <div class="usage-chart__legend">
        <span class="usage-chart__legend-item">
          <i :style="{ background: accentColor }" />
          {{ seriesName }}
        </span>
      </div>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'

export interface UsageChartPoint {
  key: string
  label: string
  value: number
  sub?: string
}

const props = withDefaults(
  defineProps<{
    points: UsageChartPoint[]
    mode: 'bar' | 'area'
    seriesName: string
    accentColor?: string
    valueFormatter?: (v: number) => string
    ariaLabel?: string
  }>(),
  {
    accentColor: '#2563eb',
    ariaLabel: 'AI 调用趋势图表'
  }
)

const VIEW_W = 920
const VIEW_H = 260
const PAD_L = 58
const PAD_R = 20
const PAD_T = 18
const PAD_B = 34
const PLOT_W = VIEW_W - PAD_L - PAD_R
const PLOT_H = VIEW_H - PAD_T - PAD_B
const PLOT_BOTTOM = PAD_T + PLOT_H

const gradientId = `ai-usage-grad-${Math.random().toString(36).slice(2, 9)}`
const hoveredIndex = ref<number | null>(null)

const formatValue = (v: number) => {
  if (props.valueFormatter) return props.valueFormatter(v)
  if (v >= 10000) return `${(v / 10000).toFixed(1)}万`
  return Number.isInteger(v) ? String(v) : v.toFixed(2)
}

const maxVal = computed(() => {
  const raw = Math.max(0, ...props.points.map((p) => p.value))
  if (raw <= 0) return 4
  const exp = Math.pow(10, Math.floor(Math.log10(raw)))
  const norm = raw / exp
  const nice = norm <= 1 ? 1 : norm <= 2 ? 2 : norm <= 5 ? 5 : 10
  return nice * exp
})

const yTicks = computed(() => {
  const steps = 4
  return Array.from({ length: steps + 1 }, (_, i) => {
    const ratio = i / steps
    const val = maxVal.value * (1 - ratio)
    const y = PAD_T + ratio * PLOT_H
    return { y, label: formatValue(val) }
  })
})

const coords = computed(() => {
  const n = props.points.length
  if (!n) return []
  const step = n === 1 ? PLOT_W : PLOT_W / (n - 1)
  return props.points.map((p, idx) => {
    const x = n === 1 ? PAD_L + PLOT_W / 2 : PAD_L + idx * step
    const y = PLOT_BOTTOM - (Math.max(0, p.value) / maxVal.value) * PLOT_H
    const hitW = n === 1 ? PLOT_W : step
    const hitX = Math.max(PAD_L, x - hitW / 2)
    return { x, y, hitX, hitW }
  })
})

const bars = computed(() => {
  const n = props.points.length
  if (!n) return []
  const slot = PLOT_W / n
  const barW = Math.min(72, Math.max(8, slot * 0.56))
  return props.points.map((p, idx) => {
    const h = p.value > 0 ? Math.max(3, (p.value / maxVal.value) * PLOT_H) : 0
    const x = PAD_L + idx * slot + (slot - barW) / 2
    const y = PLOT_BOTTOM - h
    return { x, y, w: barW, h }
  })
})

const linePath = computed(() => {
  const pts = coords.value
  if (!pts.length) return ''
  if (pts.length === 1) return `M ${pts[0].x} ${pts[0].y}`
  let d = `M ${pts[0].x} ${pts[0].y}`
  for (let i = 0; i < pts.length - 1; i++) {
    const p0 = pts[Math.max(0, i - 1)]
    const p1 = pts[i]
    const p2 = pts[i + 1]
    const p3 = pts[Math.min(pts.length - 1, i + 2)]
    const cp1x = p1.x + (p2.x - p0.x) / 6
    const cp1y = Math.min(PLOT_BOTTOM, Math.max(PAD_T, p1.y + (p2.y - p0.y) / 6))
    const cp2x = p2.x - (p3.x - p1.x) / 6
    const cp2y = Math.min(PLOT_BOTTOM, Math.max(PAD_T, p2.y - (p3.y - p1.y) / 6))
    d += ` C ${cp1x} ${cp1y}, ${cp2x} ${cp2y}, ${p2.x} ${p2.y}`
  }
  return d
})

const areaPath = computed(() => {
  const pts = coords.value
  if (pts.length < 2) return ''
  return `${linePath.value} L ${pts[pts.length - 1].x} ${PLOT_BOTTOM} L ${pts[0].x} ${PLOT_BOTTOM} Z`
})

const xLabels = computed(() => {
  const n = props.points.length
  if (!n) return []
  const maxLabels = 8
  const stride = Math.max(1, Math.ceil(n / maxLabels))
  const slot = PLOT_W / n
  const result: { key: string; label: string; x: number }[] = []
  for (let i = 0; i < n; i++) {
    if (i % stride === 0 || i === n - 1) {
      const x =
        props.mode === 'bar'
          ? PAD_L + i * slot + slot / 2
          : coords.value[i]?.x ?? PAD_L
      result.push({ key: props.points[i].key, label: props.points[i].label, x })
    }
  }
  return result
})

const hoveredPoint = computed(() =>
  hoveredIndex.value !== null ? props.points[hoveredIndex.value] ?? null : null
)

const tooltipLeftPercent = computed(() => {
  if (hoveredIndex.value === null || !props.points.length) return 50
  const x =
    props.mode === 'bar'
      ? (bars.value[hoveredIndex.value]?.x ?? PAD_L) + (bars.value[hoveredIndex.value]?.w ?? 0) / 2
      : coords.value[hoveredIndex.value]?.x ?? PAD_L
  return Math.min(84, Math.max(16, (x / VIEW_W) * 100))
})
</script>

<style scoped>
.usage-chart {
  width: 100%;
}

.usage-chart__empty {
  display: grid;
  place-items: center;
  min-height: 220px;
  color: var(--muted);
  font-size: 13.5px;
}

.usage-chart__stage {
  position: relative;
  width: 100%;
  height: 260px;
}

.usage-chart__svg {
  display: block;
  width: 100%;
  height: 100%;
  overflow: visible;
}

.usage-chart__grid line {
  stroke: var(--line);
  stroke-width: 1;
}

.usage-chart__y-labels text,
.usage-chart__x-labels text {
  fill: var(--muted);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}

.usage-chart__bar {
  cursor: pointer;
  transition: opacity 0.15s ease;
}

.usage-chart__hit {
  cursor: pointer;
}

.usage-chart__crosshair {
  stroke: var(--line-strong);
  stroke-width: 1;
  stroke-dasharray: 3 3;
}

.usage-chart__tooltip {
  position: absolute;
  top: 8px;
  z-index: 5;
  min-width: 152px;
  padding: 9px 12px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--panel);
  box-shadow: var(--shadow);
  color: var(--text);
  font-size: 12px;
  transform: translateX(-50%);
  pointer-events: none;
}

.usage-chart__tooltip strong {
  display: block;
  margin-bottom: 4px;
  color: var(--muted);
  font-size: 11.5px;
  font-weight: 500;
}

.usage-chart__tooltip-main {
  display: flex;
  align-items: center;
  gap: 6px;
}

.usage-chart__tooltip-main i {
  width: 8px;
  height: 8px;
  border-radius: 2px;
  flex-shrink: 0;
}

.usage-chart__tooltip-main b {
  font-variant-numeric: tabular-nums;
}

.usage-chart__tooltip small {
  display: block;
  margin-top: 4px;
  color: var(--muted);
  font-size: 11px;
}

.usage-chart__legend {
  display: flex;
  justify-content: center;
  margin-top: 8px;
}

.usage-chart__legend-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--text-secondary);
  font-size: 12px;
}

.usage-chart__legend-item i {
  width: 10px;
  height: 10px;
  border-radius: 2px;
}
</style>
