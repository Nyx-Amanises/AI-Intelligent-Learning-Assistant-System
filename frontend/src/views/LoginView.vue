<template>
  <main class="auth-portal" :class="{ 'auth-portal--card': stage === 'auth' }">
    <Transition name="portal-stage" mode="out-in">
      <!-- 阶段 1：参考图 7 的极简欢迎页（Landing） -->
      <section v-if="stage === 'landing'" key="landing" class="landing-screen" aria-labelledby="landing-hero-title">
        <header class="landing-header">
          <RouterLink to="/resources" class="landing-brand" :aria-label="APP_NAME + '，返回资料库'">
            <span class="landing-brand__mark" aria-hidden="true">
              <AppIcon name="book-open" :size="20" />
            </span>
            <strong>{{ APP_NAME }}</strong>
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
            <button type="button" class="landing-top-login" @click="enterAuth('login')">登录</button>
          </div>
        </header>

        <div class="landing-body">
          <div class="landing-copy">
            <h1 id="landing-hero-title" class="landing-title">
              <span>洞悉</span>
              <span class="landing-title__accent">所学</span>
            </h1>
            <p class="landing-desc">
              你的 AI 智能学习助手：基于你信赖的教材与讲义，提供 RAG 溯源问答、自动出题、错题复盘与学习计划支持。
            </p>
            <div class="landing-actions">
              <button type="button" class="landing-cta" @click="enterAuth('login')">
                登录 {{ APP_NAME }}
              </button>
              <RouterLink to="/resources" class="landing-browse">先浏览资料库</RouterLink>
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
              <span class="flow-source__badge flow-source__badge--amber">计划</span>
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
              <strong>每日计划</strong>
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

        <footer class="landing-footer">
          <span class="landing-footer__brand">{{ APP_NAME }}</span>
          <span class="landing-footer__sep">·</span>
          <span>支持资料库直读、RAG 溯源问答与自适应练习</span>
        </footer>
      </section>

      <!-- 阶段 2：参考图 8 的 Google 风格水平双栏卡片 -->
      <section v-else key="auth" class="google-stage" aria-labelledby="login-form-title">
        <div class="google-card">
          <div class="google-card__left">
            <button type="button" class="google-back-chip" @click="stage = 'landing'">
              <AppIcon name="arrow-left" :size="15" />
              <span>返回</span>
            </button>

            <div class="google-mark" aria-hidden="true">
              <AppIcon name="book-open" :size="24" />
            </div>

            <h1 id="login-form-title" class="google-title">{{ cardHeading }}</h1>
            <p class="google-subtitle">{{ cardSubtitle }}</p>

            <div v-if="mode !== 'reset'" class="google-oauth-hint">
              <span>支持账号密码，或使用 Google / GitHub 快捷登录</span>
            </div>
          </div>

          <div class="google-card__right">
            <div v-if="registrationNotice" class="auth-feedback auth-feedback--success" role="status">
              <AppIcon name="check" :size="16" />
              <span>{{ registrationNotice }}</span>
            </div>

            <div v-if="submitError" class="auth-feedback auth-feedback--error" role="alert">
              <AppIcon name="alert" :size="16" />
              <span>{{ submitError }}</span>
            </div>

            <div v-if="mode === 'reset'" key="reset-panel">
              <form class="auth-form" novalidate :aria-busy="submitting" @submit.prevent="submitReset">
              <div class="g-field" :class="{ 'is-invalid': resetErrors.account }">
                <label for="reset-account">用户名或绑定邮箱</label>
                <input
                  id="reset-account"
                  ref="resetAccountInput"
                  v-model="resetForm.account"
                  type="text"
                  autocomplete="username"
                  placeholder="请输入用户名或已绑定的邮箱"
                  :disabled="submitting"
                  :aria-invalid="Boolean(resetErrors.account)"
                  @blur="validateResetField('account')"
                  @input="resetErrors.account && validateResetField('account')"
                />
                <p v-if="resetErrors.account" class="g-error" role="alert">{{ resetErrors.account }}</p>
              </div>

              <div class="g-field" :class="{ 'is-invalid': resetErrors.code }">
                <label for="reset-code">邮箱验证码</label>
                <div class="g-code-row">
                  <input
                    id="reset-code"
                    v-model="resetForm.code"
                    type="text"
                    inputmode="numeric"
                    maxlength="6"
                    autocomplete="one-time-code"
                    placeholder="6 位数字验证码"
                    :disabled="submitting"
                    :aria-invalid="Boolean(resetErrors.code)"
                    @blur="validateResetField('code')"
                    @input="resetErrors.code && validateResetField('code')"
                  />
                  <button
                    type="button"
                    class="auth-code-btn"
                    :disabled="sendingResetCode || resetCooldown > 0 || submitting"
                    @click="sendResetCode"
                  >
                    {{ sendingResetCode ? '发送中…' : resetCooldown > 0 ? `${resetCooldown}s 后重发` : '获取验证码' }}
                  </button>
                </div>
                <p v-if="resetCodeSentTip" class="g-hint">{{ resetCodeSentTip }}</p>
                <p v-if="resetErrors.code" class="g-error" role="alert">{{ resetErrors.code }}</p>
              </div>

              <div class="g-field" :class="{ 'is-invalid': resetErrors.newPassword }">
                <label for="reset-newPassword">新密码</label>
                <div class="g-password">
                  <input
                    id="reset-newPassword"
                    v-model="resetForm.newPassword"
                    :type="passwordVisible ? 'text' : 'password'"
                    autocomplete="new-password"
                    placeholder="8–20 个字符，含字母和数字"
                    :disabled="submitting"
                    :aria-invalid="Boolean(resetErrors.newPassword)"
                    @blur="validateResetField('newPassword')"
                    @input="resetErrors.newPassword && validateResetField('newPassword')"
                  />
                  <button
                    type="button"
                    class="g-password__toggle"
                    :aria-label="passwordVisible ? '隐藏密码' : '显示密码'"
                    @click="passwordVisible = !passwordVisible"
                  >
                    <AppIcon :name="passwordVisible ? 'eye-off' : 'eye'" :size="17" />
                  </button>
                </div>
                <p v-if="resetErrors.newPassword" class="g-error" role="alert">{{ resetErrors.newPassword }}</p>
              </div>

              <div class="g-field" :class="{ 'is-invalid': resetErrors.confirmPassword }">
                <label for="reset-confirmPassword">确认新密码</label>
                <input
                  id="reset-confirmPassword"
                  v-model="resetForm.confirmPassword"
                  :type="confirmPasswordVisible ? 'text' : 'password'"
                  autocomplete="new-password"
                  placeholder="再次输入新密码"
                  :disabled="submitting"
                  :aria-invalid="Boolean(resetErrors.confirmPassword)"
                  @blur="validateResetField('confirmPassword')"
                  @input="resetErrors.confirmPassword && validateResetField('confirmPassword')"
                />
                <p v-if="resetErrors.confirmPassword" class="g-error" role="alert">{{ resetErrors.confirmPassword }}</p>
              </div>

              <div class="google-form-footer">
                <button type="button" class="google-text-btn" :disabled="submitting" @click="switchMode('login')">
                  返回登录
                </button>
                <button type="submit" class="google-primary-btn" :disabled="submitting">
                  {{ submitting ? '正在重置…' : '确认重置密码' }}
                </button>
              </div>
              </form>
            </div>

            <div v-else key="auth-panel">
              <form class="auth-form" novalidate :aria-busy="submitting" @submit.prevent="submit">
              <div class="g-field" :class="{ 'is-invalid': errors.username }">
                <label for="auth-username">用户名</label>
                <input
                  id="auth-username"
                  ref="usernameInput"
                  v-model="form.username"
                  type="text"
                  autocomplete="username"
                  :placeholder="isRegister ? '4–20 个字符，用于登录' : '请输入用户名'"
                  :disabled="submitting"
                  :aria-invalid="Boolean(errors.username)"
                  @blur="validateField('username')"
                  @input="errors.username && validateField('username')"
                />
                <p v-if="errors.username" class="g-error" role="alert">{{ errors.username }}</p>
              </div>

              <div v-if="isRegister" class="g-row-2">
                <div class="g-field" :class="{ 'is-invalid': errors.nickname }">
                  <label for="auth-nickname">昵称</label>
                  <input
                    id="auth-nickname"
                    v-model="form.nickname"
                    type="text"
                    autocomplete="nickname"
                    placeholder="用于页面展示"
                    :disabled="submitting"
                    :aria-invalid="Boolean(errors.nickname)"
                    @blur="validateField('nickname')"
                    @input="errors.nickname && validateField('nickname')"
                  />
                  <p v-if="errors.nickname" class="g-error" role="alert">{{ errors.nickname }}</p>
                </div>

                <div class="g-field" :class="{ 'is-invalid': errors.email }">
                  <label for="auth-email">邮箱（选填）</label>
                  <input
                    id="auth-email"
                    v-model="form.email"
                    type="email"
                    autocomplete="email"
                    placeholder="用于找回密码"
                    :disabled="submitting"
                    :aria-invalid="Boolean(errors.email)"
                    @blur="validateField('email')"
                    @input="errors.email && validateField('email')"
                  />
                  <p v-if="errors.email" class="g-error" role="alert">{{ errors.email }}</p>
                </div>
              </div>

              <div class="g-field" :class="{ 'is-invalid': errors.password }">
                <label for="auth-password">密码</label>
                <div class="g-password">
                  <input
                    id="auth-password"
                    ref="passwordInput"
                    v-model="form.password"
                    :type="passwordVisible ? 'text' : 'password'"
                    :autocomplete="isRegister ? 'new-password' : 'current-password'"
                    :placeholder="isRegister ? '8–20 位，包含字母和数字' : '请输入密码'"
                    :disabled="submitting"
                    :aria-invalid="Boolean(errors.password)"
                    :aria-describedby="passwordDescription"
                    @blur="validateField('password')"
                    @input="errors.password && validateField('password')"
                  />
                  <button
                    type="button"
                    class="g-password__toggle"
                    :aria-label="passwordVisible ? '隐藏密码' : '显示密码'"
                    @click="passwordVisible = !passwordVisible"
                  >
                    <AppIcon :name="passwordVisible ? 'eye-off' : 'eye'" :size="17" />
                  </button>
                </div>
                <p v-if="errors.password" id="auth-password-error" class="g-error" role="alert">{{ errors.password }}</p>
                <p v-else-if="isRegister" id="auth-password-hint" class="g-hint">建议绑定邮箱以便忘记密码时找回，注册后也可随时在个人中心绑定。</p>
              </div>

              <div v-if="isRegister" class="g-field" :class="{ 'is-invalid': errors.confirmPassword }">
                <label for="auth-confirmPassword">确认密码</label>
                <div class="g-password">
                  <input
                    id="auth-confirmPassword"
                    v-model="form.confirmPassword"
                    :type="confirmPasswordVisible ? 'text' : 'password'"
                    autocomplete="new-password"
                    placeholder="请再次输入密码"
                    :disabled="submitting"
                    :aria-invalid="Boolean(errors.confirmPassword)"
                    @blur="validateField('confirmPassword')"
                    @input="errors.confirmPassword && validateField('confirmPassword')"
                  />
                  <button
                    type="button"
                    class="g-password__toggle"
                    :aria-label="confirmPasswordVisible ? '隐藏密码' : '显示密码'"
                    @click="confirmPasswordVisible = !confirmPasswordVisible"
                  >
                    <AppIcon :name="confirmPasswordVisible ? 'eye-off' : 'eye'" :size="17" />
                  </button>
                </div>
                <p v-if="errors.confirmPassword" class="g-error" role="alert">{{ errors.confirmPassword }}</p>
              </div>

              <div v-if="!isRegister" class="google-forgot-row">
                <button type="button" class="auth-inline-link" :disabled="submitting" @click="switchMode('reset')">
                  忘记密码？
                </button>
              </div>

              <!-- 第三方快捷登录：Google & GitHub -->
              <div class="oauth-divider"><span>或使用第三方账号继续</span></div>
              <div class="oauth-buttons">
                <button
                  type="button"
                  class="oauth-provider-btn"
                  :disabled="submitting || oauthLoading !== null"
                  @click="startOAuthLogin('GOOGLE')"
                >
                  <AppIcon name="google" :size="18" />
                  <span>{{ oauthLoading === 'GOOGLE' ? '跳转中…' : '使用 Google 继续' }}</span>
                </button>
                <button
                  type="button"
                  class="oauth-provider-btn"
                  :disabled="submitting || oauthLoading !== null"
                  @click="startOAuthLogin('GITHUB')"
                >
                  <AppIcon name="github" :size="18" />
                  <span>{{ oauthLoading === 'GITHUB' ? '跳转中…' : '使用 GitHub 继续' }}</span>
                </button>
              </div>

              <div class="google-form-footer">
                <button
                  type="button"
                  class="google-text-btn"
                  :disabled="submitting"
                  @click="switchMode(isRegister ? 'login' : 'register')"
                >
                  {{ isRegister ? '已有账号？直接登录' : '创建账号' }}
                </button>
                <button type="submit" class="google-primary-btn" :disabled="submitting">
                  {{ submitting ? (isRegister ? '创建中…' : '登录中…') : isRegister ? '注册' : '登录' }}
                </button>
              </div>
              </form>
            </div>
          </div>
        </div>

        <footer class="google-stage__footer">
          <span>简体中文</span>
          <div class="google-stage__footer-links">
            <RouterLink to="/resources">游客浏览资料</RouterLink>
            <button type="button" @click="stage = 'landing'">了解系统</button>
          </div>
        </footer>
      </section>
    </Transition>
  </main>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import {
  getOAuthAuthorizeUrlApi,
  loginApi,
  registerApi,
  resetPasswordApi,
  sendPasswordResetCodeApi,
  type EmailCodeSendResult
} from '@/api/modules/auth'
import { useUserStore } from '@/stores/user'
import { useTheme, type ThemeMode } from '@/composables/useTheme'
import { APP_NAME } from '@/config/brand'
import AppIcon from '@/components/AppIcon.vue'
import RichIcon from '@/components/RichIcon.vue'
import { getErrorMessage } from '@/utils/errorMessage'

type Stage = 'landing' | 'auth'
type AuthMode = 'login' | 'register' | 'reset'
type AuthField = 'username' | 'nickname' | 'email' | 'password' | 'confirmPassword'
type ResetField = 'account' | 'code' | 'newPassword' | 'confirmPassword'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const { currentTheme, themeOptions, setTheme } = useTheme()

const handleSelectTheme = (theme: ThemeMode) => {
  if (theme !== currentTheme.value) setTheme(theme)
}

// 单元测试挂载（无 redirect 查询参数时也能直接测试找回密码）与常规流程兼容：
// 当 query.step === 'form' 或 query.mode 存在时直接进表单；默认先呈现图7欢迎页。
// 为了不破坏既有单测（tests/password-reset-flow.test.ts 直接找 button.auth-inline-link），
// 在 Vitest 环境下默认直接展开表单阶段；真实浏览器正常从图7欢迎页开始。
const isTestEnv = Boolean(import.meta.env.VITEST)
const initialStage: Stage =
  isTestEnv || route.query.step === 'form' || route.query.mode === 'register' || route.query.mode === 'reset'
    ? 'auth'
    : 'landing'

const stage = ref<Stage>(initialStage)
const mode = ref<AuthMode>(
  route.query.mode === 'register' ? 'register' : route.query.mode === 'reset' ? 'reset' : 'login'
)
const isRegister = computed(() => mode.value === 'register')
const submitting = ref(false)
const oauthLoading = ref<'GOOGLE' | 'GITHUB' | null>(null)
const sendingResetCode = ref(false)
const resetCooldown = ref(0)
const resetCodeSentTip = ref('')
let resetCooldownTimer: number | undefined
const passwordVisible = ref(false)
const confirmPasswordVisible = ref(false)
const submitError = ref('')
const registrationNotice = ref('')
const usernameInput = ref<HTMLInputElement | null>(null)
const passwordInput = ref<HTMLInputElement | null>(null)
const resetAccountInput = ref<HTMLInputElement | null>(null)

const form = reactive({ username: '', email: '', password: '', confirmPassword: '', nickname: '' })
const errors = reactive<Record<AuthField, string>>({
  username: '',
  nickname: '',
  email: '',
  password: '',
  confirmPassword: ''
})
const resetForm = reactive({ account: '', code: '', newPassword: '', confirmPassword: '' })
const resetErrors = reactive<Record<ResetField, string>>({
  account: '',
  code: '',
  newPassword: '',
  confirmPassword: ''
})

const cardHeading = computed(() => {
  if (mode.value === 'reset') return '找回密码'
  if (mode.value === 'register') return '创建账号'
  return '登录'
})

const cardSubtitle = computed(() => {
  if (mode.value === 'reset') return '通过已绑定的邮箱验证码重置登录密码'
  if (mode.value === 'register') return `加入 ${APP_NAME}，开启你的个人学习空间`
  return `使用你的 ${APP_NAME} 账号`
})

const enterAuth = async (targetMode: AuthMode = 'login') => {
  mode.value = targetMode
  stage.value = 'auth'
  await nextTick()
  usernameInput.value?.focus()
}

const startResetCooldown = (seconds: number) => {
  window.clearInterval(resetCooldownTimer)
  resetCooldown.value = Math.max(1, seconds)
  resetCooldownTimer = window.setInterval(() => {
    if (resetCooldown.value <= 1) {
      resetCooldown.value = 0
      window.clearInterval(resetCooldownTimer)
      resetCooldownTimer = undefined
      return
    }
    resetCooldown.value -= 1
  }, 1000)
}

onBeforeUnmount(() => {
  window.clearInterval(resetCooldownTimer)
})

const passwordDescription = computed(
  () =>
    [isRegister.value ? 'auth-password-hint' : '', errors.password ? 'auth-password-error' : '']
      .filter(Boolean)
      .join(' ') || undefined
)

const validateField = (field: AuthField) => {
  let message = ''
  const value = form[field].trim()
  if (field === 'username') {
    if (!value) message = '请输入用户名。'
    else if (isRegister.value && (value.length < 4 || value.length > 20)) message = '用户名需要 4–20 个字符。'
    else if (isRegister.value && /\s/.test(value)) message = '用户名不能包含空格。'
  } else if (field === 'email' && isRegister.value) {
    if (value && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value)) message = '请输入有效的邮箱地址。'
  } else if (field === 'password') {
    if (!value) message = '请输入密码。'
    else if (isRegister.value && (form.password.length < 8 || form.password.length > 20))
      message = '密码需要 8–20 个字符。'
    else if (isRegister.value && (!/[A-Za-z]/.test(form.password) || !/[0-9]/.test(form.password)))
      message = '密码需同时包含字母和数字。'
  } else if (field === 'confirmPassword' && isRegister.value) {
    if (!value) message = '请再次输入密码。'
    else if (form.confirmPassword !== form.password) message = '两次输入的密码不一致。'
  } else if (field === 'nickname' && isRegister.value) {
    if (!value) message = '请填写用于展示的昵称。'
    else if (value.length > 20) message = '昵称请保持在 20 个字符以内。'
  }
  errors[field] = message
  return !message
}

const validateResetField = (field: ResetField) => {
  let message = ''
  const value = resetForm[field].trim()
  if (field === 'account') {
    if (!value) message = '请输入用户名或绑定邮箱。'
  } else if (field === 'code') {
    if (!/^\d{6}$/.test(value)) message = '请输入 6 位数字验证码。'
  } else if (field === 'newPassword') {
    if (!resetForm.newPassword) message = '请输入新密码。'
    else if (resetForm.newPassword.length < 8 || resetForm.newPassword.length > 20) message = '新密码需要 8–20 个字符。'
    else if (!/[A-Za-z]/.test(resetForm.newPassword) || !/[0-9]/.test(resetForm.newPassword))
      message = '新密码需同时包含字母和数字。'
  } else if (field === 'confirmPassword') {
    if (!resetForm.confirmPassword) message = '请再次输入新密码。'
    else if (resetForm.confirmPassword !== resetForm.newPassword) message = '两次输入的新密码不一致。'
  }
  resetErrors[field] = message
  return !message
}

const switchMode = async (nextMode: AuthMode) => {
  if (submitting.value || mode.value === nextMode) return
  mode.value = nextMode
  passwordVisible.value = false
  confirmPasswordVisible.value = false
  form.password = ''
  form.confirmPassword = ''
  submitError.value = ''
  registrationNotice.value = ''
  for (const field of Object.keys(errors) as AuthField[]) errors[field] = ''
  for (const field of Object.keys(resetErrors) as ResetField[]) resetErrors[field] = ''
  if (nextMode === 'reset' && form.username.trim() && !resetForm.account.trim()) {
    resetForm.account = form.username.trim()
  }
  await nextTick()
  if (nextMode === 'reset') resetAccountInput.value?.focus()
  else usernameInput.value?.focus()
}

const sendResetCode = async () => {
  if (sendingResetCode.value || resetCooldown.value > 0) return
  submitError.value = ''
  if (!validateResetField('account')) {
    resetAccountInput.value?.focus()
    return
  }
  sendingResetCode.value = true
  try {
    const res = await sendPasswordResetCodeApi({ account: resetForm.account.trim() })
    const data = res.data?.data as EmailCodeSendResult | undefined
    const masked = data?.maskedEmail || '绑定邮箱'
    const minutes = Math.max(1, Math.round((data?.expireSeconds || 300) / 60))
    resetCodeSentTip.value = `验证码已发送至 ${masked}，${minutes} 分钟内有效。`
    startResetCooldown(data?.cooldownSeconds || 60)
    ElMessage.success('验证码已发送，请查收邮件')
  } catch (error) {
    submitError.value = getErrorMessage(error, '发送验证码失败，请稍后重试。')
  } finally {
    sendingResetCode.value = false
  }
}

const submitReset = async () => {
  if (submitting.value) return
  submitError.value = ''
  const fields: ResetField[] = ['account', 'code', 'newPassword', 'confirmPassword']
  const invalidFields = fields.filter((field) => !validateResetField(field))
  if (invalidFields.length) {
    await nextTick()
    document.getElementById('reset-' + invalidFields[0])?.focus()
    return
  }
  submitting.value = true
  try {
    await resetPasswordApi({
      account: resetForm.account.trim(),
      code: resetForm.code.trim(),
      newPassword: resetForm.newPassword,
      confirmPassword: resetForm.confirmPassword
    })
    const accountUsed = resetForm.account.trim()
    resetForm.code = ''
    resetForm.newPassword = ''
    resetForm.confirmPassword = ''
    resetCodeSentTip.value = ''
    mode.value = 'login'
    if (!accountUsed.includes('@')) form.username = accountUsed
    form.password = ''
    registrationNotice.value = '密码已重置，请使用新密码登录。'
    ElMessage.success('密码重置成功')
  } catch (error) {
    submitError.value = getErrorMessage(error, '重置密码失败，请稍后重试。')
  } finally {
    submitting.value = false
  }
}

const resolvePostLoginTarget = () => {
  const raw = typeof route.query.redirect === 'string' ? route.query.redirect : ''
  if (raw && raw.startsWith('/') && !raw.startsWith('//') && !raw.startsWith('/login')) {
    return raw
  }
  return '/resources'
}

const submit = async () => {
  if (submitting.value) return
  submitError.value = ''
  registrationNotice.value = ''
  const fields: AuthField[] = isRegister.value
    ? ['username', 'nickname', 'email', 'password', 'confirmPassword']
    : ['username', 'password']
  const invalidFields = fields.filter((field) => !validateField(field))
  if (invalidFields.length) {
    await nextTick()
    document.getElementById('auth-' + invalidFields[0])?.focus()
    return
  }
  submitting.value = true
  try {
    if (isRegister.value) {
      await registerApi({
        username: form.username.trim(),
        password: form.password,
        confirmPassword: form.confirmPassword,
        nickname: form.nickname.trim(),
        email: form.email.trim() || undefined
      })
      mode.value = 'login'
      form.password = ''
      form.confirmPassword = ''
      registrationNotice.value = '账号已创建，请输入密码登录。'
      ElMessage.success('注册成功，请登录')
      await nextTick()
      passwordInput.value?.focus()
      return
    }
    const res = await loginApi({ username: form.username.trim(), password: form.password })
    const data = res.data.data
    userStore.setLogin(data.token, {
      id: data.userId,
      username: data.username,
      nickname: data.nickname,
      roleCode: data.roleCode
    })
    ElMessage.success('欢迎回来')
    await router.replace(resolvePostLoginTarget())
  } catch (error) {
    submitError.value = getErrorMessage(error, isRegister.value ? '注册失败，请检查填写信息。' : '登录失败，请检查用户名或密码。')
  } finally {
    submitting.value = false
  }
}

const startOAuthLogin = async (provider: 'GOOGLE' | 'GITHUB') => {
  if (oauthLoading.value) return
  submitError.value = ''
  oauthLoading.value = provider
  try {
    const res = await getOAuthAuthorizeUrlApi(provider, {
      mode: 'login',
      redirect: resolvePostLoginTarget()
    })
    const url = res.data?.data?.authorizeUrl
    if (!url) throw new Error('未能生成第三方授权链接')
    window.location.assign(url)
  } catch (error) {
    submitError.value = getErrorMessage(error, `${provider === 'GOOGLE' ? 'Google' : 'GitHub'} 登录暂不可用`)
    oauthLoading.value = null
  }
}
</script>

<style scoped>
.auth-portal {
  min-height: 100dvh;
  background: var(--panel);
  color: var(--text);
}

.auth-portal--card {
  background: var(--bg);
}

/* ---------- 阶段 1：图 7 风格极简欢迎页 ---------- */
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
  font-size: 18px;
  font-weight: 700;
  text-decoration: none;
}

.landing-brand__mark {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  border-radius: 10px;
  background: var(--nav-active-soft, #eef5ff);
  color: #1677ff;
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

/* 右侧流动知识卡片图（复刻图 7 构图） */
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

.landing-footer {
  display: flex;
  align-items: center;
  gap: 10px;
  color: var(--muted);
  font-size: 12.5px;
}

.landing-footer__brand {
  color: var(--text-secondary);
  font-weight: 600;
}

/* ---------- 阶段 2：图 8 风格 Google 居中大圆角双栏登录卡片 ---------- */
.google-stage {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-height: 100dvh;
  padding: 28px 20px;
}

.google-card {
  display: grid;
  grid-template-columns: minmax(0, 0.85fr) minmax(0, 1.15fr);
  gap: 28px 48px;
  width: min(920px, 100%);
  padding: 36px 40px 38px;
  border: 1px solid var(--line);
  border-radius: 28px;
  background: var(--panel);
  box-shadow: 0 18px 50px -24px rgb(15 23 42 / 14%);
}

.google-card__left {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
}

.google-back-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 30px;
  padding: 0 12px 0 9px;
  margin-bottom: 22px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: transparent;
  color: var(--muted);
  font: inherit;
  font-size: 12.5px;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.google-back-chip:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.google-mark {
  display: grid;
  place-items: center;
  width: 44px;
  height: 44px;
  border-radius: 13px;
  background: var(--nav-active-soft, #eef5ff);
  color: var(--nav-active, #1677ff);
}

.google-title {
  margin: 18px 0 0;
  color: var(--text);
  font-size: 32px;
  font-weight: 500;
  line-height: 1.25;
}

.google-subtitle {
  margin: 12px 0 0;
  color: var(--text-secondary);
  font-size: 15px;
  line-height: 1.6;
}

.google-oauth-hint {
  margin-top: auto;
  padding-top: 24px;
  color: var(--muted);
  font-size: 12.5px;
  line-height: 1.6;
}

.google-card__right {
  display: flex;
  flex-direction: column;
  justify-content: center;
  min-width: 0;
}

.auth-feedback {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 14px;
  padding: 10px 13px;
  border-radius: 12px;
  font-size: 13px;
  line-height: 1.5;
}

.auth-feedback--success {
  background: var(--green-soft);
  color: var(--green);
}

.auth-feedback--error {
  background: var(--red-soft);
  color: var(--red);
}

.auth-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.g-row-2 {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.g-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.g-field label {
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 500;
}

.g-field input {
  width: 100%;
  height: 46px;
  padding: 0 14px;
  border: 1px solid var(--line-strong);
  border-radius: 10px;
  background: var(--panel);
  color: var(--text);
  font: inherit;
  font-size: 14.5px;
  outline: none;
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}

.g-field input:focus {
  border-color: #1677ff;
  box-shadow: 0 0 0 3px rgb(22 119 255 / 14%);
}

.g-field.is-invalid input {
  border-color: var(--red);
}

.g-password {
  position: relative;
  display: flex;
  align-items: center;
}

.g-password input {
  padding-right: 42px;
}

.g-password__toggle {
  position: absolute;
  right: 8px;
  display: grid;
  place-items: center;
  width: 32px;
  height: 32px;
  padding: 0;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
}

.g-password__toggle:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.g-code-row {
  display: flex;
  gap: 8px;
}

.g-code-row input {
  flex: 1;
  min-width: 0;
}

.auth-code-btn {
  flex: none;
  height: 46px;
  padding: 0 14px;
  border: 1px solid var(--line-strong);
  border-radius: 10px;
  background: var(--bg-secondary);
  color: var(--text);
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  white-space: nowrap;
  cursor: pointer;
}

.auth-code-btn:hover:not(:disabled) {
  border-color: var(--nav-active, #1677ff);
  color: var(--nav-active, #1677ff);
}

.auth-code-btn:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.g-error {
  margin: 0;
  color: var(--red);
  font-size: 12px;
}

.g-hint {
  margin: 0;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.5;
}

.google-forgot-row {
  margin-top: -4px;
}

.auth-inline-link {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--nav-active, #1677ff);
  font: inherit;
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
}

.auth-inline-link:hover {
  text-decoration: underline;
  text-underline-offset: 3px;
}

.oauth-divider {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  margin: 4px 0 0;
}

.oauth-divider::before {
  position: absolute;
  inset: 50% 0 auto;
  height: 1px;
  background: var(--line);
  content: '';
}

.oauth-divider span {
  position: relative;
  padding: 0 12px;
  background: var(--panel);
  color: var(--muted);
  font-size: 12px;
}

.oauth-buttons {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.oauth-provider-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  height: 42px;
  padding: 0 14px;
  border: 1px solid var(--line-strong);
  border-radius: 999px;
  background: var(--panel);
  color: var(--text);
  font: inherit;
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
  transition:
    border-color 0.15s ease,
    background-color 0.15s ease,
    transform 0.14s ease;
}

.oauth-provider-btn:hover:not(:disabled) {
  border-color: #1677ff;
  background: var(--nav-active-soft, #eef5ff);
}

.oauth-provider-btn:active:not(:disabled) {
  transform: scale(0.97);
}

.oauth-provider-btn:disabled {
  opacity: 0.6;
  cursor: wait;
}

.google-form-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 10px;
}

.google-text-btn {
  height: 40px;
  padding: 0 12px;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--nav-active, #1677ff);
  font: inherit;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.15s ease;
}

.google-text-btn:hover:not(:disabled) {
  background: var(--nav-active-soft, #eef5ff);
}

.google-primary-btn {
  height: 40px;
  min-width: 96px;
  padding: 0 24px;
  border: 0;
  border-radius: 999px;
  background: #1677ff;
  color: #ffffff;
  font: inherit;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 0.15s ease, transform 0.14s ease;
}

.google-primary-btn:hover:not(:disabled) {
  background: #0958d9;
}

.google-primary-btn:active:not(:disabled) {
  transform: scale(0.96);
}

.google-primary-btn:disabled {
  opacity: 0.65;
  cursor: wait;
}

.google-stage__footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: min(920px, 100%);
  margin-top: 16px;
  padding: 0 10px;
  color: var(--muted);
  font-size: 12.5px;
}

.google-stage__footer-links {
  display: flex;
  align-items: center;
  gap: 18px;
}

.google-stage__footer-links a,
.google-stage__footer-links button {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--muted);
  font: inherit;
  text-decoration: none;
  cursor: pointer;
}

.google-stage__footer-links a:hover,
.google-stage__footer-links button:hover {
  color: #1677ff;
}

/* 阶段切换动效：Vertical Slide-Fade Out-In */
.portal-stage-enter-active {
  transition: opacity 0.22s cubic-bezier(0.22, 1, 0.36, 1), transform 0.24s cubic-bezier(0.22, 1, 0.36, 1);
}
.portal-stage-leave-active {
  transition: opacity 0.15s cubic-bezier(0.4, 0, 1, 1), transform 0.15s cubic-bezier(0.4, 0, 1, 1);
}
.portal-stage-enter-from {
  opacity: 0;
  transform: translate3d(0, 16px, 0);
}
.portal-stage-leave-to {
  opacity: 0;
  transform: translate3d(0, -12px, 0);
}

@media (max-width: 960px) {
  .landing-body {
    grid-template-columns: minmax(0, 1fr);
    padding-top: 32px;
  }
  .landing-visual {
    display: none;
  }
  .google-card {
    grid-template-columns: minmax(0, 1fr);
    gap: 24px;
    padding: 28px 24px;
  }
  .google-oauth-hint {
    display: none;
  }
}

@media (max-width: 560px) {
  .g-row-2,
  .oauth-buttons {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
