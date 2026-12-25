<template>
  <main class="auth-portal" :class="{ 'auth-portal--card': stage === 'auth' }">
    <Transition name="portal-stage" mode="out-in">
      <LoginLandingSection
        v-if="stage === 'landing'"
        key="landing"
        @enter-auth="enterAuth"
      />

      <!-- 阶段 2：桌面端 Google 双栏卡片，移动端无卡片满屏白底 + 紧致顶栏 -->
      <section v-else key="auth" class="google-stage" aria-labelledby="login-form-title">
        <header class="mobile-auth-topbar">
          <button
            type="button"
            class="mobile-auth-topbar__back"
            :aria-label="mode === 'reset' ? '返回登录' : '返回'"
            @click="mode === 'reset' ? switchMode('login') : (stage = 'landing')"
          >
            <AppIcon name="arrow-left" :size="22" />
          </button>
        </header>

        <div class="google-card" :class="{ 'google-card--register': isRegister }">
          <div class="mobile-auth-hero">
            <BrandMark :size="60" class="mobile-auth-hero__logo" />
            <h2 class="mobile-auth-hero__title">
              {{ mode === 'reset' ? '重置密码' : isRegister ? `加入 ${APP_NAME}` : `欢迎回到 ${APP_NAME}` }}
            </h2>
            <p class="mobile-auth-hero__desc">
              {{ mode === 'reset' ? '通过已绑定邮箱验证并设置新密码' : isRegister ? '开启你的 AI 智能学习工作台' : '你的 AI 智能学习助手' }}
            </p>
          </div>
          <div class="google-card__left">
            <button type="button" class="google-back-chip" aria-label="返回" title="返回" @click="stage = 'landing'">
              <AppIcon name="arrow-left" :size="22" />
            </button>

            <div class="google-mark" aria-hidden="true">
              <BrandMark :size="52" class="google-mark__img" />
            </div>

            <h1 id="login-form-title" class="google-title">{{ cardHeading }}</h1>
            <p class="google-subtitle">{{ cardSubtitle }}</p>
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
              <LoginResetForm
                ref="resetFormRef"
                :initial-account="resetInitialAccount"
                :submitting="submitting"
                @update:submitting="(val) => (submitting = val)"
                @error="(msg) => (submitError = msg)"
                @success="handleResetSuccess"
                @back-to-login="switchMode('login')"
              />
            </div>

            <div v-else key="auth-panel">
              <div class="register-method-tabs" role="tablist" :aria-label="isRegister ? '注册方式' : '登录方式'">
                <button
                  type="button"
                  role="tab"
                  :aria-selected="isRegister ? registerMethod === 'account' : loginMethod === 'password'"
                  :class="{ 'is-active': isRegister ? registerMethod === 'account' : loginMethod === 'password' }"
                  :disabled="submitting"
                  @click="isRegister ? switchRegisterMethod('account') : switchLoginMethod('password')"
                >
                  {{ isRegister ? '账号注册' : '密码登录' }}
                </button>
                <button
                  type="button"
                  role="tab"
                  :aria-selected="isRegister ? registerMethod === 'email' : loginMethod === 'email'"
                  :class="{ 'is-active': isRegister ? registerMethod === 'email' : loginMethod === 'email' }"
                  :disabled="submitting"
                  @click="isRegister ? switchRegisterMethod('email') : switchLoginMethod('email')"
                >
                  {{ isRegister ? '邮箱验证码注册' : '邮箱验证码登录' }}
                </button>
              </div>

              <LoginEmailCodeForm
                v-if="!isRegister && loginMethod === 'email'"
                ref="emailLoginFormRef"
                key="email-login-form"
                variant="login"
                :submitting="submitting"
                :oauth-loading="oauthLoading"
                :post-login-target="postLoginTarget"
                @update:submitting="(val) => (submitting = val)"
                @error="(msg) => (submitError = msg)"
                @clear-feedback="clearFeedback"
                @switch-mode="switchMode"
                @oauth="startOAuthLogin"
              />

              <LoginEmailCodeForm
                v-else-if="isRegister && registerMethod === 'email'"
                ref="emailRegFormRef"
                key="email-register-form"
                variant="register"
                :submitting="submitting"
                :oauth-loading="oauthLoading"
                :post-login-target="postLoginTarget"
                @update:submitting="(val) => (submitting = val)"
                @error="(msg) => (submitError = msg)"
                @clear-feedback="clearFeedback"
                @switch-mode="switchMode"
                @oauth="startOAuthLogin"
              />

              <LoginPasswordForm
                v-else
                ref="passwordFormRef"
                key="password-auth-form"
                :is-register="isRegister"
                :submitting="submitting"
                :oauth-loading="oauthLoading"
                :post-login-target="postLoginTarget"
                @update:submitting="(val) => (submitting = val)"
                @error="(msg) => (submitError = msg)"
                @notice="(msg) => (registrationNotice = msg)"
                @clear-feedback="clearFeedback"
                @switch-mode="switchMode"
                @registered-fallback="mode = 'login'"
                @oauth="startOAuthLogin"
              />
            </div>
          </div>
        </div>

        <footer class="google-stage__footer">
          <span>简体中文</span>
        </footer>
      </section>
    </Transition>
  </main>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { getOAuthAuthorizeUrlApi } from '@/api/modules/auth'
import { APP_NAME } from '@/config/brand'
import BrandMark from '@/components/BrandMark.vue'
import AppIcon from '@/components/AppIcon.vue'
import LoginLandingSection from '@/components/auth/LoginLandingSection.vue'
import LoginResetForm from '@/components/auth/LoginResetForm.vue'
import LoginEmailCodeForm from '@/components/auth/LoginEmailCodeForm.vue'
import LoginPasswordForm from '@/components/auth/LoginPasswordForm.vue'
import { getErrorMessage } from '@/utils/errorMessage'
import '@/components/auth/auth-forms.css'

type Stage = 'landing' | 'auth'
type AuthMode = 'login' | 'register' | 'reset'
type LoginMethod = 'password' | 'email'
type RegisterMethod = 'account' | 'email'

const route = useRoute()

// 单元测试挂载（无 redirect 查询参数时也能直接测试找回密码）与常规流程兼容：
// 当 query.step === 'form' 或 query.mode 存在时直接进表单；默认先呈现欢迎页。
// 在 Vitest 环境下默认直接展开表单阶段；真实浏览器正常从欢迎页开始。
const isTestEnv = Boolean(import.meta.env.VITEST)
const hasRedirectTarget = typeof route.query.redirect === 'string' && route.query.redirect.startsWith('/')
const initialStage: Stage =
  isTestEnv ||
  hasRedirectTarget ||
  route.query.step === 'form' ||
  route.query.mode === 'register' ||
  route.query.mode === 'reset'
    ? 'auth'
    : 'landing'

const stage = ref<Stage>(initialStage)
const mode = ref<AuthMode>(
  route.query.mode === 'register' ? 'register' : route.query.mode === 'reset' ? 'reset' : 'login'
)

watch(
  [stage, mode],
  ([currentStage, currentMode]) => {
    if (typeof document === 'undefined') return
    if (currentStage === 'landing') {
      document.title = `${APP_NAME} · AI 智能学习助手`
    } else if (currentMode === 'register') {
      document.title = `注册 · ${APP_NAME}`
    } else if (currentMode === 'reset') {
      document.title = `找回密码 · ${APP_NAME}`
    } else {
      document.title = `登录 · ${APP_NAME}`
    }
  },
  { immediate: true }
)

const loginMethod = ref<LoginMethod>('password')
const registerMethod = ref<RegisterMethod>('account')
const isRegister = computed(() => mode.value === 'register')
const submitting = ref(false)
const oauthLoading = ref<'GOOGLE' | 'GITHUB' | null>(null)
const submitError = ref('')
const registrationNotice = ref('')
const resetInitialAccount = ref('')

const passwordFormRef = ref<InstanceType<typeof LoginPasswordForm> | null>(null)
const emailLoginFormRef = ref<InstanceType<typeof LoginEmailCodeForm> | null>(null)
const emailRegFormRef = ref<InstanceType<typeof LoginEmailCodeForm> | null>(null)
const resetFormRef = ref<InstanceType<typeof LoginResetForm> | null>(null)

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

const postLoginTarget = computed(() => {
  const raw = typeof route.query.redirect === 'string' ? route.query.redirect : ''
  if (raw && raw.startsWith('/') && !raw.startsWith('//') && !raw.startsWith('/login')) {
    return raw
  }
  return '/resources'
})

const shouldAutoFocus = () =>
  typeof window !== 'undefined' && !window.matchMedia('(max-width: 760px), (pointer: coarse)').matches

const clearFeedback = () => {
  submitError.value = ''
  registrationNotice.value = ''
}

const enterAuth = async (targetMode: AuthMode = 'login') => {
  mode.value = targetMode
  stage.value = 'auth'
  await nextTick()
  if (shouldAutoFocus()) passwordFormRef.value?.focusUsername()
}

const switchRegisterMethod = async (next: RegisterMethod) => {
  if (submitting.value || registerMethod.value === next) return
  registerMethod.value = next
  clearFeedback()
  passwordFormRef.value?.clearErrors()
  emailRegFormRef.value?.clearErrors()
  await nextTick()
  if (!shouldAutoFocus()) return
  if (next === 'email') emailRegFormRef.value?.focusEmail()
  else passwordFormRef.value?.focusUsername()
}

const switchLoginMethod = async (next: LoginMethod) => {
  if (submitting.value || loginMethod.value === next) return
  loginMethod.value = next
  clearFeedback()
  passwordFormRef.value?.clearErrors()
  emailLoginFormRef.value?.clearErrors()
  await nextTick()
  if (!shouldAutoFocus()) return
  if (next === 'email') emailLoginFormRef.value?.focusEmail()
  else passwordFormRef.value?.focusUsername()
}

const switchMode = async (nextMode: AuthMode) => {
  if (submitting.value || mode.value === nextMode) return
  const currentUsername = passwordFormRef.value?.getUsername() || ''
  mode.value = nextMode
  if (nextMode === 'register') registerMethod.value = 'account'
  if (nextMode === 'login') loginMethod.value = 'password'
  passwordFormRef.value?.resetPasswords()
  passwordFormRef.value?.clearErrors()
  emailRegFormRef.value?.clearErrors()
  emailLoginFormRef.value?.clearErrors()
  resetFormRef.value?.clearErrors()
  clearFeedback()
  if (nextMode === 'reset' && currentUsername) {
    resetInitialAccount.value = currentUsername
  }
  await nextTick()
  if (!shouldAutoFocus()) return
  if (nextMode === 'reset') resetFormRef.value?.focusAccount()
  else passwordFormRef.value?.focusUsername()
}

const handleResetSuccess = async (accountUsed: string) => {
  mode.value = 'login'
  loginMethod.value = 'password'
  registrationNotice.value = '密码已重置，请使用新密码登录。'
  await nextTick()
  if (accountUsed && !accountUsed.includes('@')) {
    passwordFormRef.value?.setUsername(accountUsed)
  }
  passwordFormRef.value?.resetPasswords()
}

const startOAuthLogin = async (provider: 'GOOGLE' | 'GITHUB') => {
  if (oauthLoading.value) return
  submitError.value = ''
  oauthLoading.value = provider
  try {
    const res = await getOAuthAuthorizeUrlApi(provider, {
      mode: 'login',
      redirect: postLoginTarget.value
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

/* ---------- 阶段 2：Google 居中大圆角双栏登录卡片 ---------- */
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
  display: inline-grid;
  place-items: center;
  width: 38px;
  height: 38px;
  padding: 0;
  margin-bottom: 18px;
  margin-left: -8px;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease, transform 0.14s ease;
}

.google-back-chip:hover {
  background: var(--bg-secondary);
  color: var(--text);
}

.google-back-chip:active {
  transform: scale(0.94);
}

.register-method-tabs {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 4px;
  margin-bottom: 16px;
  padding: 4px;
  border-radius: 12px;
  background: var(--bg-secondary);
}

.register-method-tabs button {
  height: 34px;
  border: 0;
  border-radius: 9px;
  background: transparent;
  color: var(--muted);
  font: inherit;
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease, box-shadow 0.15s ease;
}

.register-method-tabs button:hover {
  color: var(--text);
}

.register-method-tabs button.is-active {
  background: var(--panel);
  color: var(--nav-active, #1677ff);
  font-weight: 600;
  box-shadow: var(--shadow-sm);
}

.google-mark {
  display: grid;
  place-items: center;
  width: 58px;
  height: 58px;
  background: transparent;
}

.google-mark__img {
  width: 100%;
  height: 100%;
  display: block;
  object-fit: contain;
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
  .google-card {
    grid-template-columns: minmax(0, 1fr);
    gap: 24px;
    padding: 28px 24px;
  }
}

.mobile-auth-topbar,
.mobile-auth-hero {
  display: none;
}

@media (max-width: 760px) {
  /* 移动端登录/注册页：无卡片通栏满屏 + 极淡顶部氛围光晕 + 黄金比例垂直居中 */
  .auth-portal--card {
    background:
      radial-gradient(ellipse 90% 34% at 50% 0%, color-mix(in srgb, #1677ff 7%, transparent), transparent 72%),
      var(--panel);
  }

  .google-stage {
    position: relative;
    align-items: stretch;
    justify-content: flex-start;
    min-height: 100dvh;
    padding: env(safe-area-inset-top, 0px) 0 max(28px, calc(env(safe-area-inset-bottom) + 18px));
  }

  .mobile-auth-topbar {
    display: flex;
    align-items: center;
    height: 44px;
    padding: 4px 12px 0;
    flex-shrink: 0;
  }

  .mobile-auth-topbar__back {
    display: grid;
    place-items: center;
    width: 40px;
    height: 40px;
    padding: 0;
    border: 0;
    border-radius: 50%;
    background: transparent;
    color: var(--text);
    cursor: pointer;
    -webkit-tap-highlight-color: transparent;
  }

  .mobile-auth-topbar__back:active {
    background: var(--bg-secondary);
  }

  .google-card {
    display: flex;
    flex: 0 0 auto;
    flex-direction: column;
    justify-content: flex-start;
    width: 100%;
    max-width: 440px;
    margin: auto;
    padding: 8px 26px 24px;
    gap: 0;
    border: 0;
    border-radius: 0;
    background: transparent;
    box-shadow: none;
  }

  .google-card__left {
    display: none;
  }

  .mobile-auth-hero {
    display: flex;
    flex-direction: column;
    align-items: center;
    text-align: center;
    margin-bottom: 20px;
  }

  .mobile-auth-hero__logo {
    width: 62px;
    height: 62px;
    display: block;
    object-fit: contain;
    margin-bottom: 10px;
  }

  .mobile-auth-hero__title {
    margin: 0;
    color: var(--text);
    font-size: 21px;
    font-weight: 700;
    line-height: 1.3;
    letter-spacing: -0.01em;
  }

  .mobile-auth-hero__desc {
    margin: 5px 0 0;
    color: var(--muted);
    font-size: 13px;
    line-height: 1.45;
  }

  /* 移动端极简居中无底线 Tab（仅保留短指示条，消除双横线压抑感） */
  .register-method-tabs {
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 28px;
    margin-bottom: 18px;
    padding: 0;
    border: 0;
    border-radius: 0;
    background: transparent;
  }

  .register-method-tabs button {
    position: relative;
    height: 36px;
    padding: 0 2px;
    border-radius: 0;
    background: transparent;
    box-shadow: none;
    color: var(--muted);
    font-size: 15px;
    font-weight: 500;
  }

  .register-method-tabs button.is-active {
    background: transparent;
    box-shadow: none;
    color: var(--text);
    font-weight: 650;
  }

  .register-method-tabs button.is-active::after {
    position: absolute;
    left: 50%;
    bottom: 0;
    width: 24px;
    height: 3px;
    border-radius: 999px;
    background: var(--nav-active, #1677ff);
    transform: translateX(-50%);
    content: '';
  }

  .google-card--register {
    padding-top: 2px;
    padding-bottom: 14px;
  }

  .google-card--register .mobile-auth-hero {
    margin-bottom: 12px;
  }

  .google-card--register .mobile-auth-hero__logo {
    width: 48px;
    height: 48px;
    margin-bottom: 6px;
  }

  .google-card--register .mobile-auth-hero__title {
    font-size: 19px;
  }

  .google-card--register .mobile-auth-hero__desc {
    display: none;
  }

  .google-card--register .register-method-tabs {
    margin-bottom: 12px;
  }

  .google-stage__footer {
    display: none;
  }
}
</style>
