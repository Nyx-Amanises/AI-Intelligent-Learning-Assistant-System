<template>
  <main class="login-page">
    <div class="login-shell" :class="{ 'login-shell--register': isRegister }">
      <section class="login-form-panel" aria-labelledby="login-form-title">
        <div class="login-brand">
          <BrandLogo class="login-brand__logo" />
          <span class="login-brand__mobile">{{ APP_NAME }}</span>
        </div>

        <div class="login-form-content">
          <header class="login-form-heading">
            <h1 id="login-form-title">
              {{ mode === 'register' ? '创建账号' : mode === 'reset' ? '找回密码' : '欢迎回来' }}
            </h1>
            <p class="login-form-description">
              {{
                mode === 'register'
                  ? '创建账号，保存资料和练习记录。'
                  : mode === 'reset'
                    ? '通过账号绑定的邮箱验证码安全重置登录密码。'
                    : '登录后，继续上次的学习。'
              }}
            </p>
          </header>

          <p v-if="registrationNotice" class="auth-notice auth-notice--success" role="status">
            {{ registrationNotice }}
          </p>
          <p v-if="submitError" class="auth-notice auth-notice--error" role="alert">{{ submitError }}</p>

          <form
            v-if="mode === 'reset'"
            class="auth-form"
            novalidate
            :aria-busy="submitting"
            @submit.prevent="submitReset"
          >
            <div class="auth-field">
              <label for="reset-account">用户名或绑定邮箱</label>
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
              <p v-if="resetErrors.account" id="reset-account-error" class="auth-field-error">
                {{ resetErrors.account }}
              </p>
            </div>

            <div class="auth-field">
              <label for="reset-code">邮箱验证码</label>
              <div class="auth-code-row">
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
              <label for="reset-newPassword">新密码</label>
              <div class="auth-password">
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
                  <AppIcon :name="passwordVisible ? 'eye-off' : 'eye'" :size="19" />
                </button>
              </div>
              <p class="auth-field-hint">8–20 位，至少包含字母和数字。</p>
              <p v-if="resetErrors.newPassword" class="auth-field-error">{{ resetErrors.newPassword }}</p>
            </div>

            <div class="auth-field">
              <label for="reset-confirmPassword">确认新密码</label>
              <div class="auth-password">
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
                  <AppIcon :name="confirmPasswordVisible ? 'eye-off' : 'eye'" :size="19" />
                </button>
              </div>
              <p v-if="resetErrors.confirmPassword" class="auth-field-error">{{ resetErrors.confirmPassword }}</p>
            </div>

            <button class="auth-submit" type="submit" :disabled="submitting">
              <span v-if="submitting" class="auth-submit__spinner" aria-hidden="true" />
              <span>{{ submitting ? '正在重置密码…' : '重置密码' }}</span>
              <AppIcon v-if="!submitting" name="arrow-right" :size="18" />
            </button>
          </form>

          <form v-else class="auth-form" novalidate :aria-busy="submitting" @submit.prevent="submit">
            <div class="auth-name-row" :class="{ 'auth-name-row--register': isRegister }">
              <div class="auth-field">
                <label for="auth-username">用户名</label>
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
                <p v-if="errors.username" id="auth-username-error" class="auth-field-error">{{ errors.username }}</p>
              </div>

              <div v-if="isRegister" class="auth-field">
                <label for="auth-nickname">昵称</label>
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
                <p v-if="errors.nickname" id="auth-nickname-error" class="auth-field-error">{{ errors.nickname }}</p>
              </div>
            </div>

            <div v-if="isRegister" class="auth-field">
              <label for="auth-email">邮箱<span>选填，用于找回密码</span></label>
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
              <p v-if="errors.email" id="auth-email-error" class="auth-field-error">{{ errors.email }}</p>
            </div>

            <div class="auth-field">
              <div class="auth-label-row">
                <label for="auth-password">密码</label>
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
              <div class="auth-password">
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
                  <AppIcon :name="passwordVisible ? 'eye-off' : 'eye'" :size="19" />
                </button>
              </div>
              <p v-if="isRegister" id="auth-password-hint" class="auth-field-hint">
                8–20 位，至少包含字母和数字，可使用符号。
              </p>
              <p v-if="errors.password" id="auth-password-error" class="auth-field-error">{{ errors.password }}</p>
            </div>

            <div v-if="isRegister" class="auth-field">
              <label for="auth-confirmPassword">确认密码</label>
              <div class="auth-password">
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
                  <AppIcon :name="confirmPasswordVisible ? 'eye-off' : 'eye'" :size="19" />
                </button>
              </div>
              <p v-if="errors.confirmPassword" id="auth-confirmPassword-error" class="auth-field-error">
                {{ errors.confirmPassword }}
              </p>
            </div>

            <button class="auth-submit" type="submit" :disabled="submitting">
              <span v-if="submitting" class="auth-submit__spinner" aria-hidden="true" />
              <span>{{
                submitting ? (isRegister ? '正在创建账号…' : '正在登录…') : isRegister ? '创建账号' : '登录'
              }}</span>
              <AppIcon v-if="!submitting" name="arrow-right" :size="18" />
            </button>
          </form>

          <div class="auth-switch">
            <span>{{ mode === 'login' ? '还没有账号？' : '记起密码了？' }}</span>
            <button type="button" :disabled="submitting" @click="switchMode(mode === 'login' ? 'register' : 'login')">
              {{ mode === 'login' ? '创建账号' : '返回登录' }}
              <AppIcon name="arrow-up-right" :size="13" />
            </button>
          </div>
        </div>
      </section>

      <aside class="login-visual" aria-labelledby="login-visual-title">
        <img
          v-if="showVisualPhoto"
          class="login-visual__image"
          :src="botanicalPhoto"
          alt=""
          width="1400"
          height="1051"
          fetchpriority="high"
          decoding="async"
          draggable="false"
        />
        <figure class="login-visual__copy" aria-live="polite" aria-atomic="true">
          <blockquote class="login-visual__quote">
            <p id="login-visual-title">{{ dailyQuote.text }}</p>
          </blockquote>
          <figcaption class="login-visual__attribution">
            <span>— {{ dailyQuote.author }}</span>
            <cite>《{{ dailyQuote.source }}》</cite>
          </figcaption>
        </figure>
      </aside>
    </div>
  </main>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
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
import { APP_NAME } from '@/config/brand'
import AppIcon from '@/components/AppIcon.vue'
import BrandLogo from '@/components/BrandLogo.vue'
import botanicalPhoto from '@/assets/auth/botanical-study.webp'
import { getErrorMessage } from '@/utils/errorMessage'

// 手机端右侧配图整体隐藏，这里不渲染 <img>，避免白白下载一张大图。
const visualMediaQuery = typeof window !== 'undefined' ? window.matchMedia('(min-width: 761px)') : null
const showVisualPhoto = ref(visualMediaQuery ? visualMediaQuery.matches : true)
const syncVisualPhoto = () => {
  showVisualPhoto.value = Boolean(visualMediaQuery?.matches)
}
onMounted(() => visualMediaQuery?.addEventListener('change', syncVisualPhoto))
onBeforeUnmount(() => visualMediaQuery?.removeEventListener('change', syncVisualPhoto))

type AuthMode = 'login' | 'register' | 'reset'
type AuthField = 'username' | 'nickname' | 'email' | 'password' | 'confirmPassword'
type ResetField = 'account' | 'code' | 'newPassword' | 'confirmPassword'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const dailyQuote = useDailyQuote()
const mode = ref<AuthMode>('login')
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
  if (submitting.value) return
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
.login-brand__mobile {
  display: none;
}

@media (max-width: 760px) {
  .login-brand .login-brand__logo {
    display: none;
  }
  .login-brand__mobile {
    display: block;
    color: var(--text);
    font-size: 28px;
    font-weight: 750;
    letter-spacing: 0.03em;
  }
}
.login-page {
  --auth-ink: var(--text);
  --auth-muted: var(--muted);
  --auth-green: var(--brand);
  --auth-line: var(--line);
  min-height: 100svh;
  display: grid;
  place-items: center;
  padding: 40px 32px;
  background: var(--bg);
  color: var(--auth-ink);
  font-family: var(--font-sans);
}

.login-shell {
  display: grid;
  grid-template-columns: 1.02fr 1fr;
  width: min(1180px, 100%);
  min-height: 704px;
  padding: 12px;
  border: 1px solid var(--line);
  border-radius: var(--radius-xl);
  background: var(--panel);
  box-shadow: var(--shadow-md);
  animation: auth-reveal var(--duration-slow) var(--ease-out) both;
}

.login-form-panel {
  display: flex;
  flex-direction: column;
  min-width: 0;
  padding: 32px 52px 25px;
}

.login-brand {
  display: flex;
  align-items: center;
  width: min(352px, 100%);
  margin-inline: auto;
}
.login-brand__logo {
  width: 184px;
  max-width: 100%;
}
.login-form-content {
  width: min(352px, 100%);
  margin: auto;
  padding: 48px 0;
}
.login-form-heading {
  margin-bottom: 32px;
}
.login-form-description {
  margin: 8px 0 0;
  color: var(--auth-muted);
  font-size: 14px;
  line-height: 1.75;
}
.login-form-heading h1 {
  margin: 0;
  font-size: 28px;
  font-weight: 600;
  line-height: 1.45;
  letter-spacing: 0.01em;
}

.auth-form {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 23px;
  padding: 0;
}
.auth-name-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 16px;
}
.auth-name-row--register {
  grid-template-columns: repeat(2, minmax(0, 1fr));
}
.auth-field {
  min-width: 0;
}
.auth-field label {
  display: block;
  margin-bottom: 9px;
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 500;
}
.auth-field label > span {
  margin-left: 5px;
  color: var(--auth-muted);
  font-size: 11px;
  font-weight: 400;
}
.auth-label-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 9px;
}
.auth-label-row label {
  margin-bottom: 0;
}
.auth-inline-link {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--auth-green);
  font: inherit;
  font-size: 12px;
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
  height: 50px;
  padding: 0 14px;
  border: 1px solid var(--auth-green);
  border-radius: var(--el-border-radius-base);
  background: var(--brand-light);
  color: var(--auth-green);
  font: inherit;
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  transition:
    background-color 0.18s ease,
    opacity 0.18s ease;
}
.auth-code-btn:hover:not(:disabled) {
  background: var(--brand-soft);
}
.auth-code-btn:disabled {
  cursor: not-allowed;
  opacity: 0.65;
}
.auth-field input {
  width: 100%;
  height: 50px;
  padding: 0 15px;
  border: 1px solid var(--line-strong);
  border-radius: var(--el-border-radius-base);
  outline: none;
  background: var(--panel);
  color: var(--auth-ink);
  font: inherit;
  font-size: 14px;
  transition:
    border-color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease,
    background-color var(--duration-fast) ease;
}
.auth-field input::placeholder {
  color: var(--auth-muted);
}
.auth-field input:hover {
  border-color: color-mix(in srgb, var(--brand) 40%, var(--line));
}
.auth-field input:focus {
  border-color: var(--auth-green);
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
.auth-password {
  position: relative;
}
.auth-password input {
  padding-right: 50px;
}
.auth-password__toggle {
  position: absolute;
  top: 3px;
  right: 3px;
  display: grid;
  place-items: center;
  width: 44px;
  height: 44px;
  padding: 0;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--auth-muted);
  cursor: pointer;
  transition:
    color 0.18s ease,
    background-color 0.18s ease;
}
.auth-password__toggle svg {
  width: 19px;
  height: 19px;
}
.auth-password__toggle:hover {
  color: var(--auth-green);
  background: var(--brand-light);
}
.auth-field-error {
  margin: 7px 0 0;
  color: var(--red);
  font-size: 12px;
  line-height: 1.65;
}
.auth-field-hint {
  margin: 8px 0 0;
  color: var(--auth-muted);
  font-size: 12px;
  line-height: 1.65;
}
.auth-notice {
  margin: 0 0 22px;
  padding: 12px 14px;
  border-radius: var(--el-border-radius-base);
  font-size: 13px;
  line-height: 1.75;
}
.auth-notice--error {
  color: var(--red);
  background: var(--red-soft);
}
.auth-notice--success {
  color: var(--green);
  background: var(--brand-light);
}
.auth-submit {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  min-height: 50px;
  margin-top: 5px;
  padding: 12px 45px;
  border: 1px solid var(--auth-green);
  border-radius: var(--el-border-radius-base);
  background: var(--auth-green);
  color: var(--on-brand);
  font: inherit;
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
  box-shadow: var(--shadow-sm);
  transition:
    background-color 0.18s ease,
    border-color 0.18s ease,
    box-shadow 0.18s ease;
}
.auth-submit > .app-icon {
  position: absolute;
  right: 18px;
  transition: transform 0.18s ease;
}
.auth-submit:hover:not(:disabled) {
  background: var(--brand-hover);
  border-color: var(--brand-hover);
  box-shadow: var(--shadow);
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
  border: 2px solid rgb(255 255 255 / 35%);
  border-top-color: currentColor;
  border-radius: 50%;
  animation: auth-spin 0.7s linear infinite;
}
.auth-switch {
  display: flex;
  align-items: center;
  justify-content: center;
  flex-wrap: wrap;
  gap: 1px;
  margin-top: 24px;
  color: var(--auth-muted);
  font-size: 12px;
}
.auth-switch button {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  min-height: 44px;
  padding: 0 7px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--auth-green);
  font: inherit;
  font-weight: 600;
  cursor: pointer;
}
.auth-switch button:hover {
  background: var(--brand-light);
}
.auth-switch button:disabled,
.auth-password__toggle:disabled {
  cursor: wait;
  opacity: 0.6;
}
.auth-switch button:focus-visible,
.auth-password__toggle:focus-visible,
.auth-submit:focus-visible {
  outline: 3px solid var(--brand);
  outline-offset: 3px;
}

.login-visual {
  position: relative;
  isolation: isolate;
  min-width: 0;
  overflow: hidden;
  border-radius: var(--radius);
  background: var(--bg-secondary);
}
.login-visual__image {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  object-position: 52% center;
  mix-blend-mode: multiply;
  filter: saturate(0.82);
}
.login-visual::after {
  position: absolute;
  z-index: -1;
  inset: 0;
  background: linear-gradient(180deg, rgb(239 241 230 / 30%), transparent 42%, transparent 78%, rgb(236 239 226 / 24%));
  content: '';
}
.login-visual__image {
  z-index: -2;
}
.login-visual__copy {
  position: relative;
  margin: 0;
  padding: 47px 42px;
}
.login-visual__quote {
  margin: 0;
}
.login-visual__quote p {
  margin: 0;
  color: var(--brand-hover);
  font-family: var(--font-serif);
  font-size: clamp(27px, 2.6vw, 36px);
  font-weight: 400;
  line-height: 1.7;
  letter-spacing: 0.7px;
  text-wrap: balance;
  overflow-wrap: anywhere;
}
.login-visual__attribution {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 8px;
  margin-top: 20px;
  color: var(--text-secondary);
  font-size: 12px;
  line-height: 1.8;
}
.login-visual__attribution cite {
  font-style: normal;
}
.login-shell--register .login-form-content {
  padding-block: 30px;
}
.login-shell--register .login-form-heading {
  margin-bottom: 25px;
}
.login-shell--register .auth-form {
  gap: 18px;
}
.login-shell--register .auth-switch {
  margin-top: 17px;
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
    padding: 28px;
  }
  .login-form-panel {
    padding: 32px 30px 25px;
  }
  .login-visual__copy {
    padding: 45px 32px;
  }
  .login-visual__quote p {
    font-size: 30px;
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
    min-height: 100svh;
    margin-inline: auto;
    padding: 0;
    border: 0;
    border-radius: 0;
    background: transparent;
    box-shadow: none;
  }
  .login-form-panel {
    padding: calc(36px + env(safe-area-inset-top)) 28px calc(28px + env(safe-area-inset-bottom));
  }
  .login-visual {
    display: none;
  }
  .login-brand,
  .login-form-content {
    width: 100%;
  }
  .login-brand__logo {
    width: 152px;
  }
  .login-form-content {
    padding-block: 52px 24px;
  }
  .login-form-heading,
  .login-shell--register .login-form-heading {
    margin-bottom: 34px;
  }
  .login-form-heading h1 {
    font-size: 34px;
    font-weight: 650;
    line-height: 1.35;
  }
  .login-form-description {
    margin-top: 12px;
    font-size: 15px;
  }
  .auth-form,
  .login-shell--register .auth-form {
    gap: 24px;
  }
  .auth-name-row--register {
    grid-template-columns: minmax(0, 1fr);
    gap: 24px;
  }
  .auth-field label {
    font-size: 14px;
    margin-bottom: 10px;
  }
  .auth-field input {
    height: 52px;
    border-color: transparent;
    border-radius: 12px;
    background: var(--panel);
    font-size: 16px;
  }
  .auth-field input[aria-invalid='true'] {
    border-color: var(--red);
  }
  .auth-password__toggle {
    top: 4px;
    right: 4px;
  }
  .auth-submit {
    min-height: 52px;
    margin-top: 8px;
    border-color: transparent;
    border-radius: 12px;
    background: var(--mobile-accent, var(--brand));
    color: var(--text);
    font-size: 16px;
    font-weight: 600;
    box-shadow: none;
  }
  .auth-submit:hover:not(:disabled) {
    border-color: transparent;
    background: var(--mobile-accent, var(--brand));
    filter: brightness(0.97);
    box-shadow: none;
  }
  .auth-switch {
    font-size: 14px;
  }
}

@media (max-width: 480px) {
  .login-form-panel {
    padding-inline: 24px;
  }
}

@media (max-width: 360px) {
  .login-form-panel {
    padding-inline: 20px;
  }
  .login-form-heading h1 {
    font-size: 32px;
  }
}

@media (max-height: 760px) and (min-width: 761px) {
  .login-page {
    padding-block: 24px;
  }
  .login-shell {
    min-height: 650px;
  }
  .login-form-content {
    padding-block: 30px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .login-shell,
  .auth-submit__spinner {
    animation: none;
  }
  .auth-field input,
  .auth-submit,
  .auth-submit > .app-icon,
  .auth-password__toggle {
    transition: none;
  }
}
</style>
