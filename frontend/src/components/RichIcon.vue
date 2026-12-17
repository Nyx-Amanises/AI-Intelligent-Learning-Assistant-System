<template>
  <!-- 浅色、深色与跟随系统主题图标采用内联 SVG + CSS 关键帧，复刻圆点公转太阳、闪烁四芒星新月与明暗交替切换 -->
  <svg
    v-if="name === 'sun'"
    class="rich-icon rich-icon--theme-sun"
    :class="`rich-icon--${tone}`"
    :width="sizeValue"
    :height="sizeValue"
    viewBox="0 0 24 24"
    fill="none"
    aria-hidden="true"
    focusable="false"
  >
    <circle class="rich-sun__core" cx="12" cy="12" r="6" fill="var(--rich-ink, currentColor)" />
    <g transform="translate(12 12)">
      <g
        class="rich-sun__orbit"
        stroke="var(--rich-ink, currentColor)"
        stroke-width="2"
        stroke-linecap="round"
        stroke-linejoin="round"
      >
        <path class="rich-sun__cardinal" d="M0 9v1M9 0h1M0 -9v-1M-9 0h-1" />
        <path class="rich-sun__diagonal" d="M6.5 6.5l0.5 0.5M6.5 -6.5l0.5 -0.5M-6.5 -6.5l-0.5 -0.5M-6.5 6.5l-0.5 0.5" />
      </g>
    </g>
  </svg>

  <svg
    v-else-if="name === 'moon'"
    class="rich-icon rich-icon--theme-moon"
    :class="`rich-icon--${tone}`"
    :width="sizeValue"
    :height="sizeValue"
    viewBox="0 0 24 24"
    fill="none"
    aria-hidden="true"
    focusable="false"
  >
    <path
      class="rich-moon__crescent"
      d="M7 6c0 6.08 4.92 11 11 11c0.53 0 1.05 -0.04 1.56 -0.11c-1.61 2.47 -4.39 4.11 -7.56 4.11c-4.97 0 -9 -4.03 -9 -9c0 -3.17 1.64 -5.95 4.11 -7.56c-0.07 0.51 -0.11 1.03 -0.11 1.56Z"
      stroke="var(--rich-ink, currentColor)"
      stroke-width="2"
      stroke-linecap="round"
      stroke-linejoin="round"
    />
    <path
      class="rich-moon__star rich-moon__star--1"
      d="M15.22 6.03l2.53 -1.94l-3.19 -0.09l-1.06 -3l-1.06 3l-3.19 0.09l2.53 1.94l-0.91 3.06l2.63 -1.81l2.63 1.81l-0.91 -3.06Z"
      fill="var(--rich-ink, currentColor)"
    />
    <path
      class="rich-moon__star rich-moon__star--2"
      d="M19.61 12.25l1.64 -1.25l-2.06 -0.05l-0.69 -1.95l-0.69 1.95l-2.06 0.05l1.64 1.25l-0.59 1.98l1.7 -1.17l1.7 1.17l-0.59 -1.98Z"
      fill="var(--rich-ink, currentColor)"
    />
    <path
      class="rich-moon__star rich-moon__star--3"
      d="M13.61 5.25l1.64 -1.25l-2.06 -0.05l-0.69 -1.95l-0.69 1.95l-2.06 0.05l1.64 1.25l-0.59 1.98l1.7 -1.17l1.7 1.17Z"
      fill="var(--rich-ink, currentColor)"
    />
    <path
      class="rich-moon__star rich-moon__star--4"
      d="M20.83 9.73l1.88 -1.44l-2.37 -0.07l-0.79 -2.22l-0.79 2.23l-2.37 0.07l1.88 1.44l-0.68 2.27l1.95 -1.34l1.95 1.34Z"
      fill="var(--rich-ink, currentColor)"
    />
  </svg>

  <svg
    v-else-if="name === 'system'"
    class="rich-icon rich-icon--theme-system"
    :class="`rich-icon--${tone}`"
    :width="sizeValue"
    :height="sizeValue"
    viewBox="0 0 24 24"
    fill="none"
    aria-hidden="true"
    focusable="false"
  >
    <defs>
      <clipPath :id="systemClipId">
        <rect x="-6" y="15" width="36" height="20" />
      </clipPath>
    </defs>
    <path
      class="rich-system__moon"
      d="M7.54 2A5.5 5.5 0 1 0 7.54 13A6.5 6.5 0 0 1 7.54 2Z"
      fill="var(--rich-ink, currentColor)"
    />
    <g transform="rotate(-45 12 12)">
      <g :clip-path="`url(#${systemClipId})`">
        <path class="rich-system__sun" d="M6.5 15a5.5 5.5 0 0 0 11 0Z" fill="var(--rich-ink, currentColor)" />
        <g transform="translate(12 15) rotate(45)">
          <g class="rich-system__rays" fill="var(--rich-ink, currentColor)">
            <path d="M-1.5 6.5h3l-1.5 2.5Z" transform="rotate(-145)" />
            <path d="M-1.5 6.5h3l-1.5 2.5Z" transform="rotate(-95)" />
            <path d="M-1.5 6.5h3l-1.5 2.5Z" transform="rotate(-45)" />
            <path d="M-1.5 6.5h3l-1.5 2.5Z" transform="rotate(5)" />
          </g>
        </g>
      </g>
      <path
        class="rich-system__divider"
        d="M22 12h-22"
        stroke="var(--rich-ink, currentColor)"
        stroke-width="2"
        stroke-linecap="round"
        stroke-linejoin="round"
      />
    </g>
  </svg>

  <!-- eslint-disable vue/no-v-html -->
  <svg
    v-else
    class="rich-icon"
    :class="`rich-icon--${tone}`"
    :width="sizeValue"
    :height="sizeValue"
    :viewBox="icon.viewBox"
    fill="none"
    aria-hidden="true"
    focusable="false"
    v-html="icon.body"
  />
  <!-- eslint-enable vue/no-v-html -->
</template>

<script setup lang="ts">
import { computed, useId } from 'vue'
import { RICH_ICONS, type RichIconName } from '@/assets/icons/iconifyIcons'

const systemClipId = useId()

const props = withDefaults(
  defineProps<{
    name: RichIconName
    size?: number | string
    tone?: 'default' | 'inherit' | 'warn' | 'muted'
  }>(),
  {
    size: 20,
    tone: 'default'
  }
)

const sizeValue = computed(() => (typeof props.size === 'number' ? `${props.size}px` : props.size))
const icon = computed(() => RICH_ICONS[props.name])
</script>

<style scoped>
.rich-icon {
  display: block;
  flex: 0 0 auto;
}
.rich-icon--default {
  --rich-ink: var(--text);
  --rich-accent: var(--brand);
}
.rich-icon--inherit {
  --rich-ink: currentColor;
  --rich-accent: currentColor;
}
.rich-icon--warn {
  --rich-ink: var(--text);
  --rich-accent: var(--red);
}
.rich-icon--muted {
  --rich-ink: var(--muted);
  --rich-accent: var(--brand);
}

.rich-sun__core {
  transform-origin: 12px 12px;
  animation: rich-sun-enter 0.4s cubic-bezier(0.22, 1, 0.36, 1) both;
}

.rich-sun__orbit {
  transform-origin: 0 0;
  animation: rich-sun-spin 30s linear infinite;
}

.rich-sun__cardinal {
  transform-origin: 0 0;
  animation: rich-sun-ray-pop 0.25s ease-out 0.12s both;
}

.rich-sun__diagonal {
  transform-origin: 0 0;
  animation: rich-sun-ray-pop 0.25s ease-out 0.24s both;
}

.rich-moon__crescent {
  transform-origin: 12px 12px;
  animation: rich-moon-enter 0.4s cubic-bezier(0.22, 1, 0.36, 1) both;
}

.rich-moon__star {
  transform-box: fill-box;
  transform-origin: center;
}

.rich-moon__star--1 {
  animation: rich-star-twinkle-a 6s ease-in-out infinite;
}

.rich-moon__star--2 {
  animation: rich-star-twinkle-b 6s ease-in-out infinite;
}

.rich-moon__star--3 {
  animation: rich-star-twinkle-a 6s ease-in-out -3s infinite;
}

.rich-moon__star--4 {
  animation: rich-star-twinkle-b 6s ease-in-out -3s infinite;
}

.rich-system__moon {
  transform-origin: 7px 7.5px;
  animation: rich-system-enter 0.4s cubic-bezier(0.22, 1, 0.36, 1) both;
}

.rich-system__sun {
  transform-origin: 12px 15px;
  animation: rich-system-enter 0.4s cubic-bezier(0.22, 1, 0.36, 1) 0.08s both;
}

.rich-system__rays {
  transform-origin: 0 0;
  animation: rich-system-rays-sweep 5s linear infinite;
}

.rich-system__divider {
  stroke-dasharray: 24;
  animation:
    rich-system-divider-draw 0.35s ease-out both,
    rich-system-divider-breathe 5s ease-in-out infinite;
}

@keyframes rich-sun-enter {
  from {
    opacity: 0.72;
    transform: scale(0.84);
  }
  to {
    opacity: 1;
    transform: scale(1);
  }
}

@keyframes rich-sun-ray-pop {
  from {
    opacity: 0;
    transform: scale(0.74);
  }
  to {
    opacity: 1;
    transform: scale(1);
  }
}

@keyframes rich-sun-spin {
  from {
    transform: rotate(0deg);
  }
  to {
    transform: rotate(360deg);
  }
}

@keyframes rich-moon-enter {
  from {
    opacity: 0.72;
    transform: rotate(-12deg) scale(0.9);
  }
  to {
    opacity: 1;
    transform: rotate(0deg) scale(1);
  }
}

@keyframes rich-star-twinkle-a {
  0%,
  35%,
  100% {
    opacity: 1;
    transform: scale(1);
  }
  45%,
  85% {
    opacity: 0;
    transform: scale(0.7);
  }
}

@keyframes rich-star-twinkle-b {
  0%,
  10%,
  65%,
  100% {
    opacity: 0;
    transform: scale(0.7);
  }
  20%,
  55% {
    opacity: 1;
    transform: scale(1);
  }
}

@keyframes rich-system-enter {
  from {
    opacity: 0.72;
    transform: scale(0.86);
  }
  to {
    opacity: 1;
    transform: scale(1);
  }
}

@keyframes rich-system-rays-sweep {
  from {
    transform: rotate(0deg);
  }
  to {
    transform: rotate(50deg);
  }
}

@keyframes rich-system-divider-draw {
  from {
    stroke-dashoffset: 24;
  }
  to {
    stroke-dashoffset: 0;
  }
}

@keyframes rich-system-divider-breathe {
  0%,
  100% {
    transform: translateX(0);
  }
  50% {
    transform: translateX(1px);
  }
}

@media (prefers-reduced-motion: reduce) {
  .rich-sun__core,
  .rich-sun__orbit,
  .rich-sun__cardinal,
  .rich-sun__diagonal,
  .rich-moon__crescent,
  .rich-system__moon,
  .rich-system__sun,
  .rich-system__rays,
  .rich-system__divider {
    opacity: 1 !important;
    transform: none !important;
    stroke-dashoffset: 0 !important;
  }

  .rich-moon__star--1,
  .rich-moon__star--4 {
    opacity: 1 !important;
    transform: none !important;
  }

  .rich-moon__star--2,
  .rich-moon__star--3 {
    opacity: 0 !important;
  }
}
</style>
