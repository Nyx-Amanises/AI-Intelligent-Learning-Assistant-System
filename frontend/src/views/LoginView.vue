<template>
  <main class="login-page">
    <div class="login-shell" :class="{ 'login-shell--register': isRegister }">
      <section class="login-form-panel" aria-labelledby="login-form-title">
        <div class="login-brand-bar">
          <span class="login-brand__name">{{ APP_NAME }}</span>
          <div class="login-theme-switch" role="group" aria-label="切换界面主题">
            <button
              v-for="opt in themeOptions"
              :key="opt.key"
              type="button"
              class="login-theme-btn"
              :class="{ 'is-active': currentTheme === opt.key }"
              :aria-label="opt.label"
              :aria-pressed="currentTheme === opt.key"
              :title="opt.label"
              @click="handleSelectTheme(opt.key)"
            >
              <RichIcon :name="themeRichIcon(opt.key)" :size="15" :tone="currentTheme === opt.key ? 'default' : 'muted'" />
            </button>
          </div>
        </div>

        <div class="login-form-content">
          <div
            v-if="mode !== 'reset'"
            class="auth-mode-tabs"
            :class="{ 'is-register': mode === 'register' }"
            role="tablist"
            aria-label="账号操作切换"
          >
            <span class="auth-mode-tabs__thumb" aria-hidden="true" />
            <button
              type="button"
              role="tab"
              class="auth-mode-tab"
              :class="{ 'is-active': mode === 'login' }"
              :aria-selected="mode === 'login'"
              :disabled="submitting"
              @click="switchMode('login')"
            >
              <RichIcon name="user" :size="16" :tone="mode === 'login' ? 'default' : 'muted'" />
              <span>登录</span>
            </button>
            <button
              type="button"
              role="tab"
              class="auth-mode-tab"
              :class="{ 'is-active': mode === 'register' }"
              :aria-selected="mode === 'register'"
              :disabled="submitting"
              @click="switchMode('register')"
            >
              <RichIcon name="register" :size="16" :tone="mode === 'register' ? 'default' : 'muted'" />
              <span>创建账号</span>
            </button>
          </div>

          <Transition :name="`auth-panel-${transitionDirection}`" mode="out-in">
            <div :key="mode" class="auth-mode-stage">
              <header class="login-form-heading">
                <h1 id="login-form-title">
                  {{ mode === 'register' ? '创建账号' : mode === 'reset' ? '找回密码' : '欢迎回来' }}
                </h1>
                <p class="login-form-description">
                  {{
                    mode === 'register'
                      ? '创建账号，同步保存你的学习资料、练习记录与复习计划。'
                      : mode === 'reset'
                        ? '通过账号绑定的邮箱验证码安全重置登录密码。'
                        : '登录后，继续你的资料检索、专项练习与每日复习。'
                  }}
                </p>
              </header>

              <p v-if="registrationNotice" class="auth-notice auth-notice--success" role="status">
                <RichIcon name="shield" :size="17" />
                <span>{{ registrationNotice }}</span>
              </p>
              <p v-if="submitError" class="auth-notice auth-notice--error" role="alert">
                <RichIcon name="wrong" :size="17" tone="warn" />
                <span>{{ submitError }}</span>
              </p>

              <form
                v-if="mode === 'reset'"
                class="auth-form"
                novalidate
                :aria-busy="submitting"
                @submit.prevent="submitReset"
              >
                <div class="auth-field">
                  <label for="reset-account">用户名或绑定邮箱</label>
                  <div class="auth-input-wrap">
                    <RichIcon name="mail" :size="17" class="auth-input-icon" />
                    <input
                      id="reset-account"
                      ref="resetAccountInput"
                      v-model="resetForm.account"
                      name="account"
                      type="text"
                      autocomplete="username"
                      autocapitalize="none"
                      spellcheck="false"
                      maxlength="100"
                      required
                      :disabled="submitting"
                      placeholder="输入用户名或已绑定的邮箱"
                      :aria-invalid="Boolean(resetErrors.account)"
                      :aria-describedby="resetErrors.account ? 'reset-account-error' : undefined"
                      @blur="validateResetField('account')"
                    />
                  </div>
                  <p v-if="resetErrors.account" id="reset-account-error" class="auth-field-error">
                    {{ resetErrors.account }}
                  </p>
                </div>

                <div class="auth-field">
                  <label for="reset-code">邮箱验证码</label>
                  <div class="auth-code-row">
                    <div class="auth-input-wrap">
                      <RichIcon name="shield" :size="17" class="auth-input-icon" />
                      <input
                        id="reset-code"
                        v-model="resetForm.code"
                        name="code"
                        type="text"
                        inputmode="numeric"
                        autocomplete="one-time-code"
                        maxlength="6"
                        required
                        :disabled="submitting"
                        placeholder="6 位数字验证码"
                        :aria-invalid="Boolean(resetErrors.code)"
                        :aria-describedby="resetErrors.code ? 'reset-code-error' : undefined"
                        @blur="validateResetField('code')"
                      />
                    </div>
                    <button
                      type="button"
                      class="auth-code-btn"
                      :disabled="sendingResetCode || resetCooldown > 0 || submitting"
                      @click="sendResetCode"
                    >
                      {{ sendingResetCode ? '发送中…' : resetCooldown > 0 ? `${resetCooldown}s 后重发` : '获取验证码' }}
                    </button>
                  </div>
                  <p v-if="resetCodeSentTip" class="auth-field-hint">{{ resetCodeSentTip }}</p>
                  <p v-if="resetErrors.code" id="reset-code-error" class="auth-field-error">{{ resetErrors.code }}</p>
                </div>

                <div class="auth-field">
                  <label for="reset-newPassword">新密码<span>8–20 位，至少包含字母和数字</span></label>
                  <div class="auth-password auth-input-wrap">
                    <RichIcon name="lock" :size="17" class="auth-input-icon" />
                    <input
                      id="reset-newPassword"
                      v-model="resetForm.newPassword"
                      name="newPassword"
                      :type="passwordVisible ? 'text' : 'password'"
                      autocomplete="new-password"
                      minlength="8"
                      maxlength="20"
                      required
                      :disabled="submitting"
                      placeholder="设置新密码"
                      :aria-invalid="Boolean(resetErrors.newPassword)"
                      @blur="validateResetField('newPassword')"
                    />
                    <button
                      type="button"
                      class="auth-password__toggle"
                      :disabled="submitting"
                      :aria-label="passwordVisible ? '隐藏密码' : '显示密码'"
                      :aria-pressed="passwordVisible"
                      @click="passwordVisible = !passwordVisible"
                    >
                      <AppIcon :name="passwordVisible ? 'eye-off' : 'eye'" :size="18" />
                    </button>
                  </div>
                  <p v-if="resetErrors.newPassword" class="auth-field-error">{{ resetErrors.newPassword }}</p>
                </div>

                <div class="auth-field">
                  <label for="reset-confirmPassword">确认新密码</label>
                  <div class="auth-password auth-input-wrap">
                    <RichIcon name="lock" :size="17" class="auth-input-icon" />
                    <input
                      id="reset-confirmPassword"
                      v-model="resetForm.confirmPassword"
                      name="confirmPassword"
                      :type="confirmPasswordVisible ? 'text' : 'password'"
                      autocomplete="new-password"
                      minlength="8"
                      maxlength="20"
                      required
                      :disabled="submitting"
                      placeholder="再次输入新密码"
                      :aria-invalid="Boolean(resetErrors.confirmPassword)"
                      @blur="validateResetField('confirmPassword')"
                    />
                    <button
                      type="button"
                      class="auth-password__toggle"
                      :disabled="submitting"
                      :aria-label="confirmPasswordVisible ? '隐藏确认密码' : '显示确认密码'"
                      :aria-pressed="confirmPasswordVisible"
                      @click="confirmPasswordVisible = !confirmPasswordVisible"
                    >
                      <AppIcon :name="confirmPasswordVisible ? 'eye-off' : 'eye'" :size="18" />
                    </button>
                  </div>
                  <p v-if="resetErrors.confirmPassword" class="auth-field-error">{{ resetErrors.confirmPassword }}</p>
                </div>

                <button class="auth-submit" type="submit" :disabled="submitting">
                  <span v-if="submitting" class="auth-submit__spinner" aria-hidden="true" />
                  <span>{{ submitting ? '正在重置密码…' : '重置密码' }}</span>
                  <AppIcon v-if="!submitting" name="arrow-right" :size="17" />
                </button>
              </form>

              <form v-else class="auth-form" novalidate :aria-busy="submitting" @submit.prevent="submit">
                <div class="auth-name-row" :class="{ 'auth-name-row--register': isRegister }">
                  <div class="auth-field">
                    <label for="auth-username">用户名</label>
                    <div class="auth-input-wrap">
                      <RichIcon name="user" :size="17" class="auth-input-icon" />
                      <input
                        id="auth-username"
                        ref="usernameInput"
                        v-model="form.username"
                        name="username"
                        type="text"
                        autocomplete="username"
                        autocapitalize="none"
                        spellcheck="false"
                        required
                        :disabled="submitting"
                        :maxlength="isRegister ? 20 : undefined"
                        :placeholder="isRegister ? '4–20 位用户名' : '输入用户名'"
                        :aria-invalid="Boolean(errors.username)"
                        :aria-describedby="errors.username ? 'auth-username-error' : undefined"
                        @blur="validateField('username')"
                      />
                    </div>
                    <p v-if="errors.username" id="auth-username-error" class="auth-field-error">{{ errors.username }}</p>
                  </div>

                  <div v-if="isRegister" class="auth-field">
                    <label for="auth-nickname">昵称</label>
                    <div class="auth-input-wrap">
                      <RichIcon name="notebook" :size="17" class="auth-input-icon" />
                      <input
                        id="auth-nickname"
                        v-model="form.nickname"
                        name="nickname"
                        type="text"
                        autocomplete="nickname"
                        maxlength="20"
                        required
                        :disabled="submitting"
                        placeholder="输入昵称"
                        :aria-invalid="Boolean(errors.nickname)"
                        :aria-describedby="errors.nickname ? 'auth-nickname-error' : undefined"
                        @blur="validateField('nickname')"
                      />
                    </div>
                    <p v-if="errors.nickname" id="auth-nickname-error" class="auth-field-error">{{ errors.nickname }}</p>
                  </div>
                </div>

                <div v-if="isRegister" class="auth-field">
                  <label for="auth-email">邮箱<span>选填，用于找回密码</span></label>
                  <div class="auth-input-wrap">
                    <RichIcon name="mail" :size="17" class="auth-input-icon" />
                    <input
                      id="auth-email"
                      v-model="form.email"
                      name="email"
                      type="email"
                      autocomplete="email"
                      inputmode="email"
                      maxlength="100"
                      spellcheck="false"
                      :disabled="submitting"
                      placeholder="name@example.com"
                      :aria-invalid="Boolean(errors.email)"
                      :aria-describedby="errors.email ? 'auth-email-error' : undefined"
                      @blur="validateField('email')"
                    />
                  </div>
                  <p v-if="errors.email" id="auth-email-error" class="auth-field-error">{{ errors.email }}</p>
                </div>

                <div class="auth-field">
                  <div class="auth-label-row">
                    <label for="auth-password">
                      密码<span v-if="isRegister" id="auth-password-hint">8–20 位，含字母与数字</span>
                    </label>
                    <button
                      v-if="!isRegister"
                      type="button"
                      class="auth-inline-link"
                      :disabled="submitting"
                      @click="switchMode('reset')"
                    >
                      忘记密码？
                    </button>
                  </div>
                  <div class="auth-password auth-input-wrap">
                    <RichIcon name="lock" :size="17" class="auth-input-icon" />
                    <input
                      id="auth-password"
                      ref="passwordInput"
                      v-model="form.password"
                      name="password"
                      :type="passwordVisible ? 'text' : 'password'"
                      :autocomplete="isRegister ? 'new-password' : 'current-password'"
                      :minlength="isRegister ? 8 : undefined"
                      :maxlength="isRegister ? 20 : undefined"
                      :disabled="submitting"
                      :placeholder="isRegister ? '设置密码' : '输入密码'"
                      :aria-invalid="Boolean(errors.password)"
                      :aria-describedby="passwordDescription"
                      required
                      @blur="validateField('password')"
                    />
                    <button
                      type="button"
                      class="auth-password__toggle"
                      :disabled="submitting"
                      :aria-label="passwordVisible ? '隐藏密码' : '显示密码'"
                      :aria-pressed="passwordVisible"
                      @click="passwordVisible = !passwordVisible"
                    >
                      <AppIcon :name="passwordVisible ? 'eye-off' : 'eye'" :size="18" />
                    </button>
                  </div>
                  <p v-if="errors.password" id="auth-password-error" class="auth-field-error">{{ errors.password }}</p>
                </div>

                <div v-if="isRegister" class="auth-field">
                  <label for="auth-confirmPassword">确认密码</label>
                  <div class="auth-password auth-input-wrap">
                    <RichIcon name="lock" :size="17" class="auth-input-icon" />
                    <input
                      id="auth-confirmPassword"
                      v-model="form.confirmPassword"
                      name="confirmPassword"
                      :type="confirmPasswordVisible ? 'text' : 'password'"
                      autocomplete="new-password"
                      minlength="8"
                      maxlength="20"
                      :disabled="submitting"
                      placeholder="再次输入密码"
                      :aria-invalid="Boolean(errors.confirmPassword)"
                      :aria-describedby="errors.confirmPassword ? 'auth-confirmPassword-error' : undefined"
                      required
                      @blur="validateField('confirmPassword')"
                    />
                    <button
                      type="button"
                      class="auth-password__toggle"
                      :disabled="submitting"
                      :aria-label="confirmPasswordVisible ? '隐藏确认密码' : '显示确认密码'"
                      :aria-pressed="confirmPasswordVisible"
                      @click="confirmPasswordVisible = !confirmPasswordVisible"
                    >
                      <AppIcon :name="confirmPasswordVisible ? 'eye-off' : 'eye'" :size="18" />
                    </button>
                  </div>
                  <p v-if="errors.confirmPassword" id="auth-confirmPassword-error" class="auth-field-error">
                    {{ errors.confirmPassword }}
                  </p>
                </div>

                <button class="auth-submit" type="submit" :disabled="submitting">
                  <span v-if="submitting" class="auth-submit__spinner" aria-hidden="true" />
                  <span>{{
                    submitting ? (isRegister ? '正在创建账号…' : '正在登录…') : isRegister ? '创建账号' : '进入学习工作台'
                  }}</span>
                  <AppIcon v-if="!submitting" name="arrow-right" :size="17" />
                </button>
              </form>

              <div v-if="mode === 'reset'" class="auth-switch">
                <span>记起密码了？</span>
                <button type="button" :disabled="submitting" @click="switchMode('login')">返回登录</button>
              </div>
              <div v-else-if="mode === 'login'" class="auth-switch">
                <span>还没有账号？</span>
                <button type="button" :disabled="submitting" @click="switchMode('register')">立即创建</button>
              </div>
              <div v-else class="auth-switch">
                <span>已有账号？</span>
                <button type="button" :disabled="submitting" @click="switchMode('login')">直接登录</button>
              </div>
            </div>
          </Transition>
        </div>
      </section>

      <aside class="login-visual" aria-labelledby="login-visual-title">
        <figure class="login-visual__copy" aria-live="polite" aria-atomic="true">
          <div class="login-visual__pill">
            <RichIcon name="bot" :size="18" />
            <span>RAG 资料检索 · 自适应复习</span>
          </div>
          <blockquote class="login-visual__quote">
            <p id="login-visual-title">{{ dailyQuote.text }}</p>
          </blockquote>
          <figcaption class="login-visual__attribution">
            <span>— {{ dailyQuote.author }}</span>
            <cite>《{{ dailyQuote.source }}》</cite>
          </figcaption>
        </figure>

        <div class="login-visual__cards" aria-hidden="true">
          <div class="visual-card">
            <span class="visual-card__icon"><RichIcon name="library" :size="24" /></span>
            <div class="visual-card__body">
              <strong>资料问答与溯源引用</strong>
              <p>导入 PDF、Word 与笔记，按语义召回原文段落并附可核对出处。</p>
            </div>
          </div>

          <div class="visual-card">
            <span class="visual-card__icon"><RichIcon name="calendar" :size="24" /></span>
            <div class="visual-card__body">
              <strong>学习计划与日历打卡</strong>
              <p>按备考倒计时与薄弱项自动拆解每日阅读、错题与小测任务。</p>
            </div>
          </div>

          <div class="visual-card">
            <span class="visual-card__icon"><RichIcon name="layers" :size="24" /></span>
            <div class="visual-card__body">
              <strong>SM-2 遗忘曲线闪卡</strong>
              <p>自动评估知识点留存率，在即将遗忘前提醒巩固，减少重复刷题。</p>
            </div>
          </div>

          <div class="visual-card">
            <span class="visual-card__icon"><RichIcon name="trending" :size="24" /></span>
            <div class="visual-card__body">
              <strong>掌握度诊断与趋势统计</strong>
              <p>汇总近 7 天练习节奏与错题频次，清晰定位需要优先突破的考点。</p>
            </div>
          </div>
        </div>
      </aside>
    </div>
  </main>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useRoute, useRouter } from 'vue-router'
import {
  loginApi,
  registerApi,
  resetPasswordApi,
  sendPasswordResetCodeApi,
  type EmailCodeSendResult
} from '@/api/modules/auth'
import { useUserStore } from '@/stores/user'
import { useDailyQuote } from '@/composables/useDailyQuote'
import { useTheme, type ThemeMode } from '@/composables/useTheme'
import { APP_NAME } from '@/config/brand'
import AppIcon from '@/components/AppIcon.vue'
import RichIcon from '@/components/RichIcon.vue'
import { getErrorMessage } from '@/utils/errorMessage'

type AuthMode = 'login' | 'register' | 'reset'
type AuthField = 'username' | 'nickname' | 'email' | 'password' | 'confirmPassword'
type ResetField = 'account' | 'code' | 'newPassword' | 'confirmPassword'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const dailyQuote = useDailyQuote()
const { currentTheme, themeOptions, setTheme } = useTheme()

const handleSelectTheme = (theme: ThemeMode) => {
  if (theme !== currentTheme.value) setTheme(theme)
}

const themeRichIcon = (theme: ThemeMode) => (theme === 'dark' ? 'moon' : theme === 'eye-care' ? 'leaf' : 'sun')

const mode = ref<AuthMode>('login')
const transitionDirection = ref<'forward' | 'backward'>('forward')
const isRegister = computed(() => mode.value === 'register')
const submitting = ref(false)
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
  transitionDirection.value = nextMode === 'login' ? 'backward' : 'forward'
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
    transitionDirection.value = 'backward'
    mode.value = 'login'
    if (!accountUsed.includes('@')) form.username = accountUsed
    form.password = ''
    registrationNotice.value = '密码已重置，请使用新密码登录。'
    ElMessage.success('密码重置成功')
  } catch (error) {
    submitError.value = getErrorMessage(error, '重置密码失败，请稍后重试。')
  } finally {
    submitting.value = false
    if (registrationNotice.value) {
      await nextTick()
      passwordInput.value?.focus()
    }
  }
}

const submit = async () => {
  if (submitting.value) return
  submitError.value = ''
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
      transitionDirection.value = 'backward'
      mode.value = 'login'
      passwordVisible.value = false
      confirmPasswordVisible.value = false
      form.password = ''
      form.confirmPassword = ''
      registrationNotice.value = '注册成功，请登录。'
      return
    }

    const loginRes = await loginApi({ username: form.username.trim(), password: form.password })
    const loginData = loginRes.data?.data
    if (!loginData?.token) throw new Error('暂时无法完成登录，请重试。')
    userStore.setLogin(loginData.token, {
      id: loginData.userId,
      username: loginData.username,
      nickname: loginData.nickname
    })
    ElMessage.success('登录成功')
    const redirect =
      typeof route.query.redirect === 'string' &&
      route.query.redirect.startsWith('/') &&
      !route.query.redirect.startsWith('//') &&
      route.query.redirect !== '/login'
        ? route.query.redirect
        : '/dashboard'
    await router.replace(redirect)
  } catch (error) {
    submitError.value = getErrorMessage(error, '操作失败，请稍后重试。')
  } finally {
    submitting.value = false
    if (registrationNotice.value) {
      await nextTick()
      passwordInput.value?.focus()
    }
  }
}

watch(
  () => form.password,
  () => {
    if (isRegister.value && form.confirmPassword) validateField('confirmPassword')
  }
)

watch(
  () => resetForm.newPassword,
  () => {
    if (mode.value === 'reset' && resetForm.confirmPassword) validateResetField('confirmPassword')
  }
)

watch(
  mode,
  (currentMode) => {
    const label = currentMode === 'register' ? '注册' : currentMode === 'reset' ? '找回密码' : '登录'
    document.title = `${label} · ${APP_NAME}`
  },
  { immediate: true }
)
</script>

<style scoped>
.login-page {
  min-height: 100svh;
  display: grid;
  place-items: center;
  padding: 32px 24px;
  background: var(--bg);
  color: var(--text);
  font-family: var(--font-sans);
}

.login-shell {
  display: grid;
  grid-template-columns: 0.92fr 1.08fr;
  width: min(1120px, 100%);
  height: min(696px, calc(100svh - 48px));
  min-height: 620px;
  border: 1px solid var(--line);
  border-radius: var(--radius-xl);
  background: var(--panel);
  box-shadow: var(--shadow-md);
  overflow: hidden;
  animation: auth-reveal var(--duration-slow) var(--ease-out) both;
}

.login-form-panel {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
  padding: 28px 48px 24px;
  overflow-y: auto;
  scrollbar-width: thin;
}

.login-brand-bar {
  display: flex;
  flex: none;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.login-brand__name {
  color: var(--text);
  font-size: 18px;
  font-weight: 700;
  letter-spacing: 0.02em;
}

.login-theme-switch {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 3px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--bg-secondary);
}

.login-theme-btn {
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  padding: 0;
  border: 0;
  border-radius: 7px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
}

.login-theme-btn:hover {
  color: var(--text);
}

.login-theme-btn.is-active {
  background: var(--panel);
  color: var(--brand);
  box-shadow: var(--shadow-sm);
}

.login-form-content {
  width: min(360px, 100%);
  margin: 0 auto;
  padding: 26px 0 8px;
}

.auth-mode-tabs {
  position: relative;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  padding: 3px;
  margin-bottom: 22px;
  border: 1px solid var(--line-subtle, var(--line));
  border-radius: 11px;
  background: var(--bg);
}

.auth-mode-tabs__thumb {
  position: absolute;
  top: 3px;
  bottom: 3px;
  left: 3px;
  width: calc(50% - 3px);
  border-radius: 8px;
  background: var(--panel);
  box-shadow: var(--shadow-sm);
  pointer-events: none;
  transition: transform 0.28s var(--ease-out);
  will-change: transform;
}

.auth-mode-tabs.is-register .auth-mode-tabs__thumb {
  transform: translateX(100%);
}

.auth-mode-tab {
  position: relative;
  z-index: 1;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  height: 36px;
  padding: 0;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
  transition: color 0.2s ease;
}

.auth-mode-tab:hover:not(.is-active):not(:disabled) {
  color: var(--text);
}

.auth-mode-tab.is-active {
  color: var(--brand);
  font-weight: 600;
}

.auth-mode-stage {
  will-change: transform, opacity;
}

.auth-panel-forward-enter-active,
.auth-panel-backward-enter-active {
  transition:
    opacity 0.22s var(--ease-out),
    transform 0.24s var(--ease-out);
}

.auth-panel-forward-leave-active,
.auth-panel-backward-leave-active {
  transition:
    opacity 0.14s ease-in,
    transform 0.14s ease-in;
}

.auth-panel-forward-enter-from {
  opacity: 0;
  transform: translateX(14px);
}

.auth-panel-forward-leave-to {
  opacity: 0;
  transform: translateX(-14px);
}

.auth-panel-backward-enter-from {
  opacity: 0;
  transform: translateX(-14px);
}

.auth-panel-backward-leave-to {
  opacity: 0;
  transform: translateX(14px);
}

.login-form-heading {
  margin-bottom: 18px;
}

.login-form-heading h1 {
  margin: 0;
  color: var(--text);
  font-family: var(--font-serif);
  font-size: 26px;
  font-weight: 600;
  line-height: 1.35;
  letter-spacing: 0.015em;
}

.login-form-description {
  margin: 5px 0 0;
  color: var(--muted);
  font-size: 13.5px;
  line-height: 1.6;
}

.auth-form {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 13px;
  padding: 0;
}

.auth-name-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 12px;
}

.auth-name-row--register {
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.auth-field {
  min-width: 0;
}

.auth-field label {
  display: block;
  margin-bottom: 7px;
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 500;
}

.auth-field label > span {
  margin-left: 5px;
  color: var(--muted);
  font-size: 11.5px;
  font-weight: 400;
}

.auth-label-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 7px;
}

.auth-label-row label {
  margin-bottom: 0;
}

.auth-inline-link {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--brand);
  font: inherit;
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
}

.auth-inline-link:hover:not(:disabled) {
  text-decoration: underline;
}

.auth-code-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: 10px;
}

.auth-code-btn {
  min-width: 112px;
  height: 42px;
  padding: 0 14px;
  border: 1px solid color-mix(in srgb, var(--brand) 36%, var(--line));
  border-radius: 10px;
  background: var(--brand-light);
  color: var(--brand);
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
  box-shadow: inset 0 1px 0 rgb(255 255 255 / 40%);
}

.auth-code-btn:hover:not(:disabled) {
  background: var(--brand-soft);
}

.auth-code-btn:disabled {
  cursor: not-allowed;
  opacity: 0.65;
}

.auth-input-wrap {
  position: relative;
}

.auth-input-icon {
  position: absolute;
  top: 50%;
  left: 13px;
  color: var(--brand);
  opacity: 0.78;
  transform: translateY(-50%);
  pointer-events: none;
}

.auth-field input {
  width: 100%;
  height: 42px;
  padding: 0 14px 0 38px;
  border: 1px solid var(--line-strong);
  border-radius: 10px;
  outline: none;
  background: var(--panel);
  color: var(--text);
  font: inherit;
  font-size: 14px;
}

.auth-field input::placeholder {
  color: var(--muted);
}

.auth-field input:hover {
  border-color: color-mix(in srgb, var(--brand) 42%, var(--line-strong));
}

.auth-field input:focus {
  border-color: var(--brand);
  background: var(--panel);
  box-shadow: 0 0 0 3px var(--brand-soft);
}

.auth-field input[aria-invalid='true'] {
  border-color: var(--red);
}

.auth-field input[aria-invalid='true']:focus {
  box-shadow: 0 0 0 3px var(--red-soft);
}

.auth-field input:disabled {
  cursor: wait;
  background: var(--bg-secondary);
  opacity: 0.75;
}

.auth-password input {
  padding-right: 46px;
}

.auth-password__toggle {
  position: absolute;
  top: 2px;
  right: 3px;
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  padding: 0;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
}

.auth-password__toggle:hover {
  color: var(--brand);
  background: var(--brand-light);
}

.auth-field-error {
  margin: 6px 0 0;
  color: var(--red);
  font-size: 12px;
  line-height: 1.6;
}

.auth-field-hint {
  margin: 6px 0 0;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.6;
}

.auth-notice {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin: 0 0 18px;
  padding: 11px 14px;
  border-radius: 10px;
  font-size: 13px;
  line-height: 1.7;
}

.auth-notice .rich-icon {
  margin-top: 2px;
}

.auth-notice--error {
  color: var(--red);
  background: var(--red-soft);
}

.auth-notice--success {
  color: var(--green);
  background: var(--brand-light);
}

/* 雕塑质感主按钮 */
.auth-submit {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  min-height: 48px;
  margin-top: 6px;
  padding: 12px 42px;
  border: 1px solid color-mix(in srgb, var(--brand-hover) 65%, var(--brand));
  border-radius: 12px;
  background: linear-gradient(180deg, color-mix(in srgb, var(--brand) 90%, #ffffff 10%) 0%, var(--brand) 100%);
  color: var(--on-brand);
  font: inherit;
  font-size: 14.5px;
  font-weight: 600;
  cursor: pointer;
  box-shadow:
    inset 0 1px 0 rgb(255 255 255 / 22%),
    0 6px 16px -6px color-mix(in srgb, var(--brand) 52%, transparent);
  transition:
    transform var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease,
    filter var(--duration-fast) ease;
}

.auth-submit > .app-icon {
  position: absolute;
  right: 16px;
  transition: transform 0.18s ease;
}

.auth-submit:hover:not(:disabled) {
  filter: brightness(1.04);
  transform: translateY(-1px);
  box-shadow:
    inset 0 1px 0 rgb(255 255 255 / 26%),
    0 10px 22px -8px color-mix(in srgb, var(--brand) 58%, transparent);
}

.auth-submit:active:not(:disabled) {
  transform: translateY(0);
}

.auth-submit:hover:not(:disabled) > .app-icon {
  transform: translateX(3px);
}

.auth-submit:disabled {
  cursor: wait;
  opacity: 0.72;
}

.auth-submit__spinner {
  width: 16px;
  height: 16px;
  border: 2px solid color-mix(in srgb, var(--on-brand) 35%, transparent);
  border-top-color: currentColor;
  border-radius: 50%;
  animation: auth-spin 0.7s linear infinite;
}

.auth-switch {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  margin-top: 16px;
  color: var(--muted);
  font-size: 12.5px;
}

.auth-switch button {
  padding: 4px 8px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--brand);
  font: inherit;
  font-weight: 600;
  cursor: pointer;
}

.auth-switch button:hover {
  background: var(--brand-light);
}

/* 右侧纯色珠白/暗玉功能舞台 + 彩色图标卡片（无图片） */
.login-visual {
  position: relative;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  min-width: 0;
  padding: 44px 44px 38px;
  overflow: hidden;
  border-left: 1px solid var(--line);
  background: var(--bg-stage, var(--bg-secondary));
}

.login-visual::before {
  position: absolute;
  inset: 20px;
  border: 1px solid color-mix(in srgb, var(--brand) 12%, transparent);
  border-radius: 14px;
  content: '';
  pointer-events: none;
}

.login-visual::after {
  position: absolute;
  top: -90px;
  right: -110px;
  width: 420px;
  height: 420px;
  background: var(--stage-glow, none);
  content: '';
  pointer-events: none;
}

.login-visual__copy {
  position: relative;
  z-index: 1;
  margin: 0;
}

.login-visual__pill {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 20px;
  padding: 5px 13px 5px 9px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: var(--panel);
  box-shadow: var(--shadow-sm);
  color: var(--text);
  font-size: 12.5px;
  font-weight: 600;
}

.login-visual__quote {
  margin: 0;
}

.login-visual__quote p {
  max-width: 15em;
  margin: 0;
  color: var(--text);
  font-family: var(--font-serif);
  font-size: clamp(25px, 2.2vw, 30px);
  font-weight: 400;
  line-height: 1.65;
  letter-spacing: 0.03em;
  text-wrap: balance;
}

.login-visual__attribution {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 8px;
  margin-top: 12px;
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.7;
}

.login-visual__attribution cite {
  font-style: normal;
}

.login-visual__cards {
  position: relative;
  z-index: 1;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  margin-top: 28px;
}

.visual-card {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 16px 17px;
  border: 1px solid var(--line);
  border-radius: 14px;
  background: var(--panel);
  box-shadow: var(--shadow-sm);
}

.visual-card__icon {
  display: grid;
  place-items: center;
  width: 40px;
  height: 40px;
  border: 1px solid var(--line-subtle, var(--line));
  border-radius: 11px;
  background: var(--bg);
}

.visual-card__body strong {
  display: block;
  color: var(--text);
  font-size: 13.5px;
  font-weight: 600;
  line-height: 1.4;
}

.visual-card__body p {
  margin: 4px 0 0;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.6;
}

@keyframes auth-reveal {
  from {
    opacity: 0;
    transform: translateY(10px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

@keyframes auth-spin {
  to {
    transform: rotate(360deg);
  }
}

@media (max-width: 1040px) {
  .login-page {
    padding: 24px;
  }
  .login-form-panel {
    padding: 28px 32px;
  }
  .login-visual {
    padding: 32px 28px;
  }
  .login-visual__cards {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 760px) {
  .login-page {
    display: block;
    padding: 0;
  }
  .login-shell {
    grid-template-columns: minmax(0, 1fr);
    width: min(480px, 100%);
    height: auto;
    min-height: 100svh;
    margin-inline: auto;
    border: 0;
    border-radius: 0;
    background: var(--bg);
    box-shadow: none;
  }
  .login-form-panel {
    padding: calc(28px + env(safe-area-inset-top)) 24px calc(28px + env(safe-area-inset-bottom));
    overflow-y: visible;
  }
  .login-visual {
    display: none;
  }
  .login-form-content {
    width: 100%;
    padding-block: 36px 20px;
  }
  .auth-name-row--register {
    grid-template-columns: minmax(0, 1fr);
  }
  .auth-field input {
    height: 50px;
    font-size: 16px;
  }
  .auth-password__toggle {
    top: 6px;
    right: 4px;
  }
  .auth-code-btn {
    height: 50px;
  }
  .auth-submit {
    min-height: 50px;
    font-size: 15.5px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .login-shell,
  .auth-submit__spinner {
    animation: none;
  }
  .auth-mode-tabs__thumb,
  .auth-panel-forward-enter-active,
  .auth-panel-backward-enter-active,
  .auth-panel-forward-leave-active,
  .auth-panel-backward-leave-active {
    transition: none;
  }
}
</style>
