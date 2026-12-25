<template>
  <section class="landing-screen" aria-labelledby="landing-hero-title">
    <header class="landing-header">
      <RouterLink to="/resources" class="landing-brand" :aria-label="APP_NAME + '，前往找资料'">
        <span class="landing-brand__mark" aria-hidden="true">
          <BrandMark :size="40" class="landing-brand__img" />
        </span>
        <span class="landing-brand__info">
          <strong>{{ APP_NAME }}</strong>
          <small>你的AI智能学习助手</small>
        </span>
      </RouterLink>

      <div class="landing-header__right">
        <div class="portal-theme-switch" role="group" aria-label="切换界面主题">
          <button
            v-for="opt in themeOptions"
            :key="opt.key"
            type="button"
            class="portal-theme-btn"
            :class="{ 'is-active': currentTheme === opt.key }"
            :aria-label="opt.label"
            :aria-pressed="currentTheme === opt.key"
            :title="opt.label"
            @click="handleSelectTheme(opt.key)"
          >
            <RichIcon :name="opt.icon" :size="16" tone="inherit" />
          </button>
        </div>
        <button type="button" class="landing-top-login" @click="emit('enter-auth', 'login')">登录</button>
      </div>
    </header>

    <div class="landing-body">
      <div class="landing-copy">
        <h1 id="landing-hero-title" class="landing-title">
          <span>洞悉</span>
          <span class="landing-title__accent">所学</span>
        </h1>
        <p class="landing-desc">
          你的 AI 智能学习助手：基于你信赖的教材与讲义，提供 RAG 溯源问答、自动出题、错题复盘与个人笔记支持。
        </p>
        <div class="landing-actions">
          <button type="button" class="landing-cta" @click="emit('enter-auth', 'login')">
            登录 {{ APP_NAME }}
          </button>
          <RouterLink to="/resources" class="landing-browse">浏览找资料</RouterLink>
        </div>
      </div>

      <div class="landing-visual" aria-hidden="true">
        <svg class="landing-flow-svg" viewBox="0 0 540 420" fill="none">
          <path d="M168 62 C295 62 325 210 432 210" class="flow-line" />
          <path d="M196 146 C305 146 335 210 432 210" class="flow-line" />
          <path d="M180 218 C290 218 340 210 432 210" class="flow-line" />
          <path d="M172 302 C295 302 330 210 432 210" class="flow-line" />
          <path d="M194 374 C315 374 345 210 432 210" class="flow-line" />
          <circle cx="305" cy="118" r="3.5" class="flow-dot" />
          <circle cx="332" cy="176" r="3" class="flow-dot" />
          <circle cx="294" cy="215" r="3.5" class="flow-dot" />
          <circle cx="318" cy="264" r="3.5" class="flow-dot" />
          <circle cx="336" cy="316" r="3" class="flow-dot" />
        </svg>

        <div class="flow-source flow-source--1">
          <span class="flow-source__badge flow-source__badge--blue">PDF</span>
          <div class="flow-source__bars">
            <i style="width: 72%" />
            <i style="width: 54%" />
          </div>
        </div>

        <div class="flow-source flow-source--2">
          <span class="flow-source__badge flow-source__badge--indigo">笔记</span>
          <div class="flow-source__wave">
            <svg viewBox="0 0 110 26" fill="none">
              <path
                d="M2 15 Q16 3 30 14 T58 12 T86 15 T108 11"
                stroke="#6366f1"
                stroke-width="2"
                stroke-linecap="round"
              />
            </svg>
          </div>
        </div>

        <div class="flow-source flow-source--3">
          <span class="flow-source__badge flow-source__badge--rose">错题</span>
          <div class="flow-source__bars">
            <i style="width: 82%" />
            <i style="width: 48%" />
          </div>
        </div>

        <div class="flow-source flow-source--4">
          <span class="flow-source__badge flow-source__badge--amber">总结</span>
          <div class="flow-source__bars">
            <i style="width: 66%" />
            <i style="width: 60%" />
          </div>
        </div>

        <div class="flow-pill flow-pill--1">
          <span>将教材转化为</span>
          <strong>知识总结</strong>
        </div>
        <div class="flow-pill flow-pill--2">
          <span>将笔记转化为</span>
          <strong>专项题集</strong>
        </div>
        <div class="flow-pill flow-pill--3">
          <span>将薄弱点转化为</span>
          <strong>错题复盘</strong>
        </div>

        <div class="flow-hub">
          <span class="flow-hub__icon">
            <AppIcon name="assistant" :size="22" />
          </span>
          <div class="flow-hub__lines">
            <i style="width: 74px" />
            <i style="width: 48px" />
          </div>
        </div>
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import { RouterLink } from 'vue-router'
import { useTheme, type ThemeMode } from '@/composables/useTheme'
import { APP_NAME } from '@/config/brand'
import BrandMark from '@/components/BrandMark.vue'
import AppIcon from '@/components/AppIcon.vue'
import RichIcon from '@/components/RichIcon.vue'

const emit = defineEmits<{
  'enter-auth': [mode: 'login' | 'register' | 'reset']
}>()

const { currentTheme, themeOptions, setTheme } = useTheme()

const handleSelectTheme = (theme: ThemeMode) => {
  if (theme !== currentTheme.value) setTheme(theme)
}
</script>

<style scoped>
.landing-screen {
  position: relative;
  display: flex;
  flex-direction: column;
  min-height: 100dvh;
  padding: 20px clamp(20px, 4vw, 48px) 24px;
  background:
    radial-gradient(640px 340px at 92% 96%, color-mix(in srgb, #60a5fa 14%, transparent), transparent 72%),
    radial-gradient(480px 260px at 8% 96%, color-mix(in srgb, #93c5fd 12%, transparent), transparent 72%),
    var(--panel);
  overflow: hidden;
}

.landing-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.landing-brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  color: var(--text);
  text-decoration: none;
}

.landing-brand__info {
  display: flex;
  flex-direction: column;
  gap: 1px;
}

.landing-brand__info strong {
  font-size: 18px;
  font-weight: 700;
  line-height: 1.2;
}

.landing-brand__info small {
  color: var(--muted);
  font-size: 12px;
  font-weight: 400;
  line-height: 1.3;
}

.landing-brand__mark {
  display: grid;
  place-items: center;
  width: 46px;
  height: 46px;
  background: transparent;
}

.landing-brand__img {
  width: 100%;
  height: 100%;
  display: block;
  object-fit: contain;
}

.landing-header__right {
  display: flex;
  align-items: center;
  gap: 12px;
}

.portal-theme-switch {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.portal-theme-btn {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  padding: 0;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.portal-theme-btn:hover {
  color: var(--text);
}

.portal-theme-btn.is-active {
  background: var(--nav-active-soft);
  color: var(--nav-active);
}

.landing-top-login {
  height: 38px;
  padding: 0 22px;
  border: 0;
  border-radius: 999px;
  background: #93c5fd;
  color: #0b1c36;
  font: inherit;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.16s ease, transform 0.14s ease;
}

.landing-top-login:hover {
  background: #60a5fa;
}

.landing-top-login:active {
  transform: scale(0.96);
}

.landing-body {
  display: grid;
  grid-template-columns: minmax(0, 0.95fr) minmax(0, 1.15fr);
  align-items: center;
  gap: 32px clamp(28px, 5vw, 72px);
  width: 100%;
  max-width: 1260px;
  margin: auto;
  padding: 24px 0;
}

.landing-copy {
  max-width: 440px;
}

.landing-title {
  display: flex;
  flex-direction: column;
  margin: 0;
  font-size: clamp(44px, 5.4vw, 68px);
  font-weight: 700;
  line-height: 1.14;
  letter-spacing: -0.02em;
  color: var(--text);
}

.landing-title__accent {
  background: linear-gradient(95deg, #3b82f6 0%, #7c98ff 100%);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.landing-desc {
  margin: 22px 0 0;
  color: var(--muted);
  font-size: 17px;
  line-height: 1.7;
}

.landing-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 14px;
  margin-top: 30px;
}

.landing-cta {
  height: 46px;
  padding: 0 28px;
  border: 0;
  border-radius: 999px;
  background: #93c5fd;
  color: #0b1c36;
  font: inherit;
  font-size: 15px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.16s ease, transform 0.14s ease, box-shadow 0.16s ease;
}

.landing-cta:hover {
  background: #60a5fa;
  box-shadow: 0 10px 24px -10px rgb(59 130 246 / 45%);
}

.landing-cta:active {
  transform: scale(0.97);
}

.landing-browse {
  display: inline-flex;
  align-items: center;
  height: 46px;
  padding: 0 18px;
  border-radius: 999px;
  color: var(--text-secondary);
  font-size: 14px;
  font-weight: 500;
  text-decoration: none;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.landing-browse:hover {
  background: var(--bg-secondary);
  color: #1677ff;
}

.landing-visual {
  position: relative;
  height: 430px;
  width: 100%;
  max-width: 580px;
  justify-self: end;
}

.landing-flow-svg {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
}

.flow-line {
  stroke: #60a5fa;
  stroke-width: 1.6;
  opacity: 0.72;
}

.flow-dot {
  fill: #3b82f6;
}

.flow-source {
  position: absolute;
  display: flex;
  flex-direction: column;
  gap: 10px;
  width: 148px;
  padding: 12px 14px;
  border: 1px solid var(--line);
  border-radius: 16px;
  background: var(--panel);
  box-shadow: 0 10px 26px -14px rgb(15 23 42 / 14%);
}

.flow-source--1 { top: 22px; left: 56px; }
.flow-source--2 { top: 112px; left: 86px; width: 166px; }
.flow-source--3 { top: 204px; left: 46px; }
.flow-source--4 { top: 306px; left: 74px; }

.flow-source__badge {
  display: inline-flex;
  width: fit-content;
  padding: 2px 8px;
  border-radius: 6px;
  font-size: 11px;
  font-weight: 700;
}

.flow-source__badge--blue { background: color-mix(in srgb, #2563eb 14%, var(--panel)); color: var(--nav-active, #2563eb); }
.flow-source__badge--indigo { background: color-mix(in srgb, #6366f1 14%, var(--panel)); color: #6366f1; }
.flow-source__badge--rose { background: color-mix(in srgb, #ef4444 14%, var(--panel)); color: var(--red, #dc2626); }
.flow-source__badge--amber { background: color-mix(in srgb, #d97706 14%, var(--panel)); color: var(--accent, #d97706); }

.flow-source__bars {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.flow-source__bars i {
  display: block;
  height: 7px;
  border-radius: 999px;
  background: var(--bg-secondary);
}

.flow-source__wave svg {
  display: block;
  width: 100%;
  height: 24px;
}

.flow-pill {
  position: absolute;
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 9px 14px;
  border: 1px solid var(--line);
  border-radius: 14px;
  background: var(--panel);
  box-shadow: 0 12px 28px -12px rgb(15 23 42 / 16%);
  font-size: 12.5px;
  line-height: 1.4;
}

.flow-pill span { color: var(--text-secondary); }
.flow-pill strong { color: var(--nav-active, #1677ff); font-weight: 600; }

.flow-pill--1 { top: 56px; left: 266px; }
.flow-pill--2 { top: 224px; left: 196px; }
.flow-pill--3 { top: 320px; left: 266px; }

.flow-hub {
  position: absolute;
  top: 178px;
  right: 0;
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px 18px;
  border: 1px solid var(--line);
  border-radius: 18px;
  background: var(--panel);
  box-shadow: 0 16px 38px -12px rgb(37 99 235 / 22%);
}

.flow-hub__icon {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  border-radius: 12px;
  background: var(--nav-active-soft, #eff6ff);
  color: var(--nav-active, #1677ff);
}

.flow-hub__lines {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.flow-hub__lines i {
  display: block;
  height: 7px;
  border-radius: 999px;
  background: var(--bg-secondary);
}

@media (max-width: 960px) {
  .landing-body {
    grid-template-columns: minmax(0, 1fr);
    padding-top: 32px;
  }
  .landing-visual {
    display: none;
  }
}

@media (max-width: 760px) {
  .landing-top-login {
    display: none;
  }
}
</style>
