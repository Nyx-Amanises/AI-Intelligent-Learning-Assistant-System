<template>
  <section class="mobile-preferences" aria-label="学习偏好">
    <header class="preferences-desktop-heading">
      <h1>学习偏好</h1>
      <nav aria-label="我的学习与偏好">
        <RouterLink to="/analytics">我的学习</RouterLink>
        <RouterLink to="/profile" aria-current="page">学习偏好</RouterLink>
      </nav>
    </header>
    <div class="preference-group">
      <h2 class="preference-group__title">账户</h2>
      <RouterLink :to="{ path: '/profile', query: { view: 'account' } }" class="preference-row">
        <span class="preference-row__label">账户资料</span>
        <span class="preference-row__value" :title="displayName">{{ displayName }}</span>
        <MobileIcon name="next" :size="16" />
      </RouterLink>
    </div>
    <div class="preference-group">
      <h2 class="preference-group__title">阅读与助手</h2>
      <button
        type="button"
        class="preference-row"
        :aria-expanded="themeExpanded"
        aria-controls="mobile-reading-themes"
        @click="themeExpanded = !themeExpanded"
      >
        <span class="preference-row__label">阅读主题</span>
        <span class="preference-row__value">{{ currentThemeOption.label }}</span>
        <MobileIcon :name="themeExpanded ? 'down' : 'next'" :size="16" />
      </button>
      <div
        v-if="themeExpanded"
        id="mobile-reading-themes"
        class="preference-theme-options"
        role="group"
        aria-label="选择阅读主题"
      >
        <button
          v-for="option in themeOptions"
          :key="option.key"
          type="button"
          :aria-pressed="currentTheme === option.key"
          @click="setTheme(option.key)"
        >
          <RichIcon :name="option.icon" :size="18" tone="inherit" />{{ option.label }}
          <AppIcon v-if="currentTheme === option.key" name="check" :size="16" />
        </button>
      </div>
      <button
        type="button"
        class="preference-row"
        :aria-expanded="figureZoomExpanded"
        aria-controls="mobile-reflow-figure-zoom"
        @click="figureZoomExpanded = !figureZoomExpanded"
      >
        <span class="preference-row__label">重排图片默认大小</span>
        <span class="preference-row__value">{{ reflowFigureDefaultZoom }}%</span>
        <MobileIcon :name="figureZoomExpanded ? 'down' : 'next'" :size="16" />
      </button>
      <div
        v-if="figureZoomExpanded"
        id="mobile-reflow-figure-zoom"
        class="preference-figure-zoom"
        role="group"
        aria-label="调整重排图片默认大小"
      >
        <div class="preference-figure-zoom__presets">
          <button
            v-for="option in reflowFigureZoomOptions"
            :key="option.value"
            type="button"
            :aria-pressed="reflowFigureDefaultZoom === option.value"
            @click="handleReflowFigureZoomPreset(option.value)"
          >
            {{ option.label }}
          </button>
        </div>
        <label class="preference-figure-zoom__slider">
          <span class="preference-figure-zoom__bound">{{ MIN_REFLOW_FIGURE_ZOOM }}%</span>
          <input
            type="range"
            :min="MIN_REFLOW_FIGURE_ZOOM"
            :max="MAX_REFLOW_FIGURE_ZOOM"
            step="5"
            :value="reflowFigureDefaultZoom"
            aria-label="重排图片默认宽度百分比"
            @input="handleReflowFigureZoomInput"
          />
          <span class="preference-figure-zoom__bound">{{ MAX_REFLOW_FIGURE_ZOOM }}%</span>
        </label>
        <p class="preference-figure-zoom__hint">控制 PDF 图文重排模式下插图的默认宽度，阅读时单张插图仍可单独缩放。</p>
      </div>
      <button
        type="button"
        class="preference-row"
        :aria-expanded="assistantModeExpanded"
        aria-controls="mobile-assistant-launcher-mode"
        @click="assistantModeExpanded = !assistantModeExpanded"
      >
        <span class="preference-row__label">伴读悬浮球</span>
        <span class="preference-row__value">{{ floatingAssistantOption.label }}</span>
        <MobileIcon :name="assistantModeExpanded ? 'down' : 'next'" :size="16" />
      </button>
      <div
        v-if="assistantModeExpanded"
        id="mobile-assistant-launcher-mode"
        class="preference-theme-options"
        role="group"
        aria-label="选择伴读悬浮球显示模式"
      >
        <button
          v-for="option in floatingAssistantOptions"
          :key="option.value"
          type="button"
          :aria-pressed="floatingAssistantMode === option.value"
          @click="handleAssistantModeChange(option.value)"
        >
          <span>{{ option.label }}</span>
          <AppIcon v-if="floatingAssistantMode === option.value" name="check" :size="16" />
        </button>
      </div>
      <div class="preference-row preference-row--switch">
        <div class="preference-row__stack">
          <span class="preference-row__label">AI 深度思考</span>
          <small class="preference-row__sub">默认开启推理思考，关闭后 AI 将极速直接回答</small>
        </div>
        <el-switch
          :model-value="deepThinkingEnabled"
          aria-label="开启或关闭 AI 深度思考"
          @change="(val: string | number | boolean) => handleDeepThinkingChange(Boolean(val))"
        />
      </div>
      <RouterLink v-if="userStore.isAdmin" to="/ai-config" class="preference-row">
        <span class="preference-row__label">AI 配置</span>
        <MobileIcon name="next" :size="16" />
      </RouterLink>
    </div>
    <div class="preference-group">
      <h2 class="preference-group__title">学习工具</h2>
      <RouterLink to="/ai-tasks" class="preference-row">
        <span class="preference-row__label">任务中心</span>
        <MobileIcon name="next" :size="16" />
      </RouterLink>
      <RouterLink v-if="userStore.isAdmin" to="/rag-eval" class="preference-row">
        <span class="preference-row__label">检索评测</span>
        <MobileIcon name="next" :size="16" />
      </RouterLink>
    </div>
    <div class="preference-group">
      <h2 class="preference-group__title">更多</h2>
      <RouterLink to="/materials" class="preference-row">
        <span class="preference-row__label">我的内容</span>
        <MobileIcon name="next" :size="16" />
      </RouterLink>
      <button
        type="button"
        class="preference-row"
        :aria-expanded="installExpanded"
        aria-controls="preference-install-app"
        @click="toggleInstallPanel"
      >
        <span class="preference-row__label">添加到桌面</span>
        <span class="preference-row__value">{{ isStandalone ? '已安装' : '桌面应用' }}</span>
        <MobileIcon :name="installExpanded ? 'down' : 'next'" :size="16" />
      </button>
      <div v-if="installExpanded" id="preference-install-app" ref="installPanelRef" class="preference-install-panel">
        <p class="preference-install-panel__desc">将「{{ APP_NAME }}」添加到桌面，全屏启动获得类原生 App 学习体验。</p>
        <p v-if="isStandalone" class="preference-install-panel__hint">当前已处于桌面独立应用模式。</p>
        <div v-else-if="hasNativeInstallPrompt" class="preference-install-panel__actions">
          <button type="button" class="preference-install-btn" @click="handleInstallApp">
            <AppIcon name="download" :size="15" />
            <span>安装到桌面</span>
          </button>
        </div>
        <p v-else-if="isIosSafari" class="preference-install-panel__hint">
          在 Safari 点击底部「分享」按钮，选择「添加到主屏幕」，即可像 App 一样打开{{ APP_NAME }}。
        </p>
        <p v-else class="preference-install-panel__hint">
          可在浏览器地址栏右侧点击安装图标，或在浏览器菜单中选择「安装应用 / 添加到主屏幕」。
        </p>
      </div>
      <button type="button" class="preference-row" @click="logout">
        <span class="preference-row__label">退出登录</span>
        <MobileIcon name="next" :size="16" />
      </button>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { RouterLink, useRouter } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import MobileIcon from '@/components/MobileIcon.vue'
import RichIcon from '@/components/RichIcon.vue'
import { APP_NAME } from '@/config/brand'
import { useAssistantLauncherPrefs, type FloatingAssistantMode } from '@/composables/useAssistantLauncherPrefs'
import { MAX_REFLOW_FIGURE_ZOOM, MIN_REFLOW_FIGURE_ZOOM, useReaderPrefs } from '@/composables/useReaderPrefs'
import { usePwa } from '@/composables/usePwa'
import { useTheme } from '@/composables/useTheme'
import { useUserStore } from '@/stores/user'

const userStore = useUserStore()
const assistantModeExpanded = ref(false)
const figureZoomExpanded = ref(false)
const { reflowFigureDefaultZoom, reflowFigureZoomOptions, setReflowFigureDefaultZoom } = useReaderPrefs()
const {
  floatingAssistantMode,
  floatingAssistantOption,
  floatingAssistantOptions,
  setFloatingAssistantMode,
  deepThinkingEnabled,
  setDeepThinkingEnabled
} = useAssistantLauncherPrefs()
const handleReflowFigureZoomPreset = (value: number) => {
  const next = setReflowFigureDefaultZoom(value)
  ElMessage.success(`重排图片默认大小已设为 ${next}%`)
}
const handleReflowFigureZoomInput = (event: Event) => {
  const target = event.target as HTMLInputElement
  setReflowFigureDefaultZoom(Number(target.value))
}
const handleAssistantModeChange = (mode: FloatingAssistantMode) => {
  setFloatingAssistantMode(mode)
  const target = floatingAssistantOptions.find((item) => item.value === mode)
  if (target) ElMessage.success(`伴读悬浮球已设为「${target.label}」`)
}
const handleDeepThinkingChange = (enabled: boolean) => {
  setDeepThinkingEnabled(enabled)
  ElMessage.success(
    enabled ? '已开启 AI 深度思考，可在对话界面调节低/中/高强度' : '已关闭 AI 深度思考，当前为快速直答模式'
  )
}
const router = useRouter()
const displayName = computed(() => userStore.profile?.nickname || userStore.profile?.username || '未设置昵称')
const themeExpanded = ref(false)
const installExpanded = ref(false)
const installPanelRef = ref<HTMLElement | null>(null)
const { currentTheme, currentThemeOption, themeOptions, setTheme } = useTheme()
const { isStandalone, isIosSafari, hasNativeInstallPrompt, promptInstall } = usePwa()

const toggleInstallPanel = async () => {
  installExpanded.value = !installExpanded.value
  if (installExpanded.value) {
    await nextTick()
    installPanelRef.value?.scrollIntoView({ behavior: 'smooth', block: 'nearest' })
  }
}

const handleInstallApp = async () => {
  const accepted = await promptInstall()
  if (accepted) {
    ElMessage.success('正在添加到桌面')
  } else {
    ElMessage.info('未发起安装，你也可以通过浏览器地址栏右侧安装图标或菜单选择「安装应用 / 添加到主屏幕」')
  }
}

const logout = () => {
  userStore.logout()
  void router.push('/login')
}
</script>

<style scoped>
.preferences-desktop-heading,
.preference-group__title {
  display: none;
}
.mobile-preferences {
  display: grid;
  gap: 12px;
  padding: 8px 0 32px;
}
.preference-group {
  padding: 2px 16px;
  border-radius: 13px;
  background: var(--panel);
}
.preference-row {
  display: flex;
  align-items: center;
  gap: 12px;
  width: 100%;
  min-height: 56px;
  padding: 10px 0;
  border: 0;
  background: transparent;
  color: var(--text);
  font: inherit;
  text-align: left;
  cursor: pointer;
}
.preference-row__label {
  flex: 1;
  font-size: 14px;
  font-weight: 500;
  white-space: nowrap;
}
.preference-row__value {
  max-width: 52%;
  overflow: hidden;
  color: var(--muted);
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.preference-row--switch {
  cursor: default;
}
.preference-row__stack {
  display: flex;
  flex-direction: column;
  gap: 2px;
  flex: 1;
  min-width: 0;
  padding: 6px 0;
}
.preference-row__sub {
  color: var(--muted);
  font-size: 12px;
  line-height: 1.4;
}
.preference-row > .mobile-icon {
  flex-shrink: 0;
  color: #999;
}
.preference-theme-options {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  padding: 4px 0 14px;
}
.preference-theme-options button {
  display: flex;
  flex: 1;
  align-items: center;
  justify-content: center;
  gap: 8px;
  min-height: 44px;
  padding: 8px;
  border: 0;
  border-radius: 10px;
  background: transparent;
  color: var(--muted);
  font: inherit;
  font-size: 14px;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}
.preference-theme-options button:hover {
  color: var(--text);
}
.preference-theme-options button[aria-pressed='true'] {
  color: var(--nav-active);
  background: var(--nav-active-soft);
}
.preference-figure-zoom {
  display: grid;
  gap: 10px;
  padding: 4px 0 14px;
}
.preference-figure-zoom__presets {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 6px;
}
.preference-figure-zoom__presets button {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 40px;
  padding: 6px 4px;
  border: 0;
  border-radius: 10px;
  background: var(--bg);
  color: var(--muted);
  font: inherit;
  font-size: 13px;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}
.preference-figure-zoom__presets button:hover {
  color: var(--text);
}
.preference-figure-zoom__presets button[aria-pressed='true'] {
  color: var(--nav-active);
  background: var(--nav-active-soft);
  font-weight: 600;
}
.preference-figure-zoom__slider {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 2px 2px 0;
}
.preference-figure-zoom__slider input[type='range'] {
  flex: 1;
  min-width: 0;
  height: 28px;
  accent-color: var(--brand);
  cursor: pointer;
}
.preference-figure-zoom__bound {
  flex: none;
  color: var(--muted);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}
.preference-figure-zoom__hint {
  margin: 0;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.5;
}
.preference-install-panel {
  margin: 0 0 12px;
  padding: 12px 14px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--bg);
}
.preference-install-panel__desc {
  margin: 0;
  color: var(--text);
  font-size: 13px;
  line-height: 1.65;
}
.preference-install-panel__hint {
  margin: 6px 0 0;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.65;
}
.preference-install-panel__actions {
  margin-top: 10px;
}
.preference-install-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 36px;
  padding: 0 14px;
  border: 1px solid color-mix(in srgb, var(--brand) 38%, var(--line-strong));
  border-radius: 9px;
  background: var(--panel);
  color: var(--brand);
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
}
.preference-install-btn:hover {
  border-color: var(--brand);
  background: var(--brand-light);
}
.mobile-preferences a:focus-visible,
.mobile-preferences button:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 3px;
}
@media (min-width: 761px) {
  .mobile-preferences {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    align-items: start;
    gap: 24px;
    width: 100%;
    max-width: var(--content-max-wide, 1600px);
    margin: 0 auto;
    padding-top: 0;
  }
  .preferences-desktop-heading {
    display: flex;
    grid-column: 1 / -1;
    align-items: center;
    justify-content: space-between;
    gap: 20px;
    min-height: 52px;
    margin-bottom: 8px;
  }
  .preferences-desktop-heading h1 {
    margin: 0;
    font-size: 26px;
    font-weight: 600;
    line-height: 1.35;
  }
  .preferences-desktop-heading nav {
    display: flex;
    align-items: center;
    gap: 4px;
    padding: 4px;
    border-radius: 26px;
    background: var(--panel);
  }
  .preferences-desktop-heading a {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    height: 44px;
    padding: 0 20px;
    border-radius: 22px;
    color: var(--text-secondary);
    font-size: 14px;
    font-weight: 500;
    text-decoration: none;
    white-space: nowrap;
  }
  .preferences-desktop-heading a[aria-current='page'] {
    background: var(--brand-soft);
    color: var(--brand);
  }
  .preference-group {
    min-width: 0;
    padding: 20px 24px 12px;
    border-radius: 16px;
  }
  .preference-group__title {
    display: block;
    margin: 0 0 8px;
    color: var(--muted);
    font-size: 12px;
    font-weight: 500;
  }
  .preference-row {
    min-height: 60px;
  }
  .preference-row__label {
    font-size: 15px;
  }
  .preference-row__value {
    font-size: 13px;
  }
}
@media (max-width: 360px) {
  .preference-group {
    padding-inline: 14px;
  }
}
</style>
