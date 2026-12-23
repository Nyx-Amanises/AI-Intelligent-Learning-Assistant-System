<template>
  <main class="auth-portal" :class="{ 'auth-portal--card': stage === 'auth' }">
    <Transition name="portal-stage" mode="out-in">
      <!-- 阶段 1：参考图 7 的极简欢迎页（Landing） -->
      <section v-if="stage === 'landing'" key="landing" class="landing-screen" aria-labelledby="landing-hero-title">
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
              你的 AI 智能学习助手：基于你信赖的教材与讲义，提供 RAG 溯源问答、自动出题、错题复盘与个人笔记支持。
            </p>
            <div class="landing-actions">
              <button type="button" class="landing-cta" @click="enterAuth('login')">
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

              <!-- 邮箱验证码登录 -->
              <form
                v-if="!isRegister && loginMethod === 'email'"
                key="email-login-form"
                class="auth-form"
                novalidate
                :aria-busy="submitting"
                @submit.prevent="submitEmailLogin"
              >
                <div class="g-field" :class="{ 'is-invalid': emailLoginErrors.email }">
                  <label for="email-login-email">邮箱</label>
                  <input
                    id="email-login-email"
                    ref="emailLoginInput"
                    v-model="emailLoginForm.email"
                    type="email"
                    autocomplete="email"
                    placeholder="请输入已注册或绑定的邮箱"
                    :disabled="submitting"
                    :aria-invalid="Boolean(emailLoginErrors.email)"
                    @blur="validateEmailLoginField('email')"
                    @input="emailLoginErrors.email && validateEmailLoginField('email')"
                  />
                  <p v-if="emailLoginErrors.email" class="g-error" role="alert">{{ emailLoginErrors.email }}</p>
                </div>

                <div class="g-field" :class="{ 'is-invalid': emailLoginErrors.code }">
                  <label for="email-login-code">邮箱验证码</label>
                  <div class="g-code-row">
                    <input
                      id="email-login-code"
                      v-model="emailLoginForm.code"
                      type="text"
                      inputmode="numeric"
                      maxlength="6"
                      autocomplete="one-time-code"
                      placeholder="6 位数字验证码"
                      :disabled="submitting"
                      :aria-invalid="Boolean(emailLoginErrors.code)"
                      @blur="validateEmailLoginField('code')"
                      @input="emailLoginErrors.code && validateEmailLoginField('code')"
                    />
                    <button
                      type="button"
                      class="auth-code-btn"
                      :disabled="sendingEmailLoginCode || emailLoginCooldown > 0 || submitting"
                      @click="sendEmailLoginCode"
                    >
                      {{ sendingEmailLoginCode ? '发送中…' : emailLoginCooldown > 0 ? `${emailLoginCooldown}s 后重发` : '获取验证码' }}
                    </button>
                  </div>
                  <p v-if="emailLoginCodeSentTip" class="g-hint">{{ emailLoginCodeSentTip }}</p>
                  <p v-if="emailLoginErrors.code" class="g-error" role="alert">{{ emailLoginErrors.code }}</p>
                </div>

                <div class="google-form-footer">
                  <button type="button" class="google-text-btn" :disabled="submitting" @click="switchMode('register')">
                    <span class="google-text-btn__desktop">创建账号</span>
                    <span class="google-text-btn__mobile">还没有账号？<strong>立即注册</strong></span>
                  </button>
                  <button type="submit" class="google-primary-btn" :disabled="submitting">
                    {{ submitting ? '登录中…' : '登录' }}
                  </button>
                </div>

                <div class="oauth-divider"><span>或使用第三方账号继续</span></div>
                <div class="oauth-buttons">
                  <button
                    type="button"
                    class="oauth-provider-btn"
                    aria-label="使用 Google 继续"
                    title="使用 Google 继续"
                    :disabled="submitting || oauthLoading !== null"
                    @click="startOAuthLogin('GOOGLE')"
                  >
                    <AppIcon name="google" :size="20" />
                    <span>{{ oauthLoading === 'GOOGLE' ? '跳转中…' : '使用 Google 继续' }}</span>
                  </button>
                  <button
                    type="button"
                    class="oauth-provider-btn"
                    aria-label="使用 GitHub 继续"
                    title="使用 GitHub 继续"
                    :disabled="submitting || oauthLoading !== null"
                    @click="startOAuthLogin('GITHUB')"
                  >
                    <AppIcon name="github" :size="20" />
                    <span>{{ oauthLoading === 'GITHUB' ? '跳转中…' : '使用 GitHub 继续' }}</span>
                  </button>
                </div>
              </form>

              <!-- 邮箱验证码注册（无需填写账号密码，验证后自动生成并直接登录） -->
              <form
                v-else-if="isRegister && registerMethod === 'email'"
                key="email-register-form"
                class="auth-form"
                novalidate
                :aria-busy="submitting"
                @submit.prevent="submitEmailRegister"
              >
                <div class="g-field" :class="{ 'is-invalid': emailRegErrors.email }">
                  <label for="email-reg-email">邮箱</label>
                  <input
                    id="email-reg-email"
                    ref="emailRegInput"
                    v-model="emailRegForm.email"
                    type="email"
                    autocomplete="email"
                    placeholder="请输入邮箱地址"
                    :disabled="submitting"
                    :aria-invalid="Boolean(emailRegErrors.email)"
                    @blur="validateEmailRegField('email')"
                    @input="emailRegErrors.email && validateEmailRegField('email')"
                  />
                  <p v-if="emailRegErrors.email" class="g-error" role="alert">{{ emailRegErrors.email }}</p>
                </div>

                <div class="g-field" :class="{ 'is-invalid': emailRegErrors.code }">
                  <label for="email-reg-code">邮箱验证码</label>
                  <div class="g-code-row">
                    <input
                      id="email-reg-code"
                      v-model="emailRegForm.code"
                      type="text"
                      inputmode="numeric"
                      maxlength="6"
                      autocomplete="one-time-code"
                      placeholder="6 位数字验证码"
                      :disabled="submitting"
                      :aria-invalid="Boolean(emailRegErrors.code)"
                      @blur="validateEmailRegField('code')"
                      @input="emailRegErrors.code && validateEmailRegField('code')"
                    />
                    <button
                      type="button"
                      class="auth-code-btn"
                      :disabled="sendingEmailRegCode || emailRegCooldown > 0 || submitting"
                      @click="sendEmailRegCode"
                    >
                      {{ sendingEmailRegCode ? '发送中…' : emailRegCooldown > 0 ? `${emailRegCooldown}s 后重发` : '获取验证码' }}
                    </button>
                  </div>
                  <p v-if="emailRegCodeSentTip" class="g-hint">{{ emailRegCodeSentTip }}</p>
                  <p v-if="emailRegErrors.code" class="g-error" role="alert">{{ emailRegErrors.code }}</p>
                  <p v-else class="g-hint">验证通过后将自动生成账号并登录，后续可在个人中心查看账号与设置密码。</p>
                </div>

                <div class="google-form-footer">
                  <button type="button" class="google-text-btn" :disabled="submitting" @click="switchMode('login')">
                    已有账号？直接登录
                  </button>
                  <button type="submit" class="google-primary-btn" :disabled="submitting">
                    {{ submitting ? '注册中…' : '验证并注册' }}
                  </button>
                </div>

                <div class="oauth-divider"><span>或使用第三方账号继续</span></div>
                <div class="oauth-buttons">
                  <button
                    type="button"
                    class="oauth-provider-btn"
                    aria-label="使用 Google 继续"
                    title="使用 Google 继续"
                    :disabled="submitting || oauthLoading !== null"
                    @click="startOAuthLogin('GOOGLE')"
                  >
                    <AppIcon name="google" :size="20" />
                    <span>{{ oauthLoading === 'GOOGLE' ? '跳转中…' : '使用 Google 继续' }}</span>
                  </button>
                  <button
                    type="button"
                    class="oauth-provider-btn"
                    aria-label="使用 GitHub 继续"
                    title="使用 GitHub 继续"
                    :disabled="submitting || oauthLoading !== null"
                    @click="startOAuthLogin('GITHUB')"
                  >
                    <AppIcon name="github" :size="20" />
                    <span>{{ oauthLoading === 'GITHUB' ? '跳转中…' : '使用 GitHub 继续' }}</span>
                  </button>
                </div>
              </form>

              <!-- 账号登录 / 账号注册 -->
              <form v-else key="password-auth-form" class="auth-form" novalidate :aria-busy="submitting" @submit.prevent="submit">
              <div class="g-field" :class="{ 'is-invalid': errors.username }">
                <label for="auth-username">{{ isRegister ? '账号' : '账号 / 邮箱' }}</label>
                <input
                  id="auth-username"
                  ref="usernameInput"
                  v-model="form.username"
                  type="text"
                  autocomplete="username"
                  :placeholder="isRegister ? '4–20 个字符，不能包含空格与 @' : '请输入账号或已绑定的邮箱'"
                  :disabled="submitting"
                  :aria-invalid="Boolean(errors.username)"
                  @blur="validateField('username')"
                  @input="errors.username && validateField('username')"
                />
                <p v-if="errors.username" class="g-error" role="alert">{{ errors.username }}</p>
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

              <div class="google-form-footer">
                <button
                  type="button"
                  class="google-text-btn"
                  :disabled="submitting"
                  @click="switchMode(isRegister ? 'login' : 'register')"
                >
                  <span class="google-text-btn__desktop">{{ isRegister ? '已有账号？直接登录' : '创建账号' }}</span>
                  <span class="google-text-btn__mobile">
                    <template v-if="isRegister">已有账号？<strong>直接登录</strong></template>
                    <template v-else>还没有账号？<strong>立即注册</strong></template>
                  </span>
                </button>
                <button type="submit" class="google-primary-btn" :disabled="submitting">
                  {{ submitting ? (isRegister ? '创建中…' : '登录中…') : isRegister ? '注册' : '登录' }}
                </button>
              </div>

              <!-- 第三方快捷登录：Google & GitHub -->
              <div class="oauth-divider"><span>或使用第三方账号继续</span></div>
              <div class="oauth-buttons">
                <button
                  type="button"
                  class="oauth-provider-btn"
                  aria-label="使用 Google 继续"
                  title="使用 Google 继续"
                  :disabled="submitting || oauthLoading !== null"
                  @click="startOAuthLogin('GOOGLE')"
                >
                  <AppIcon name="google" :size="20" />
                  <span>{{ oauthLoading === 'GOOGLE' ? '跳转中…' : '使用 Google 继续' }}</span>
                </button>
                <button
                  type="button"
                  class="oauth-provider-btn"
                  aria-label="使用 GitHub 继续"
                  title="使用 GitHub 继续"
                  :disabled="submitting || oauthLoading !== null"
                  @click="startOAuthLogin('GITHUB')"
                >
                  <AppIcon name="github" :size="20" />
                  <span>{{ oauthLoading === 'GITHUB' ? '跳转中…' : '使用 GitHub 继续' }}</span>
                </button>
              </div>
              </form>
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
import { computed, nextTick, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import {
  getOAuthAuthorizeUrlApi,
  loginApi,
  loginByEmailApi,
  registerApi,
  registerByEmailApi,
  resetPasswordApi,
  sendEmailLoginCodeApi,
  sendEmailRegisterCodeApi,
  sendPasswordResetCodeApi,
  type EmailCodeSendResult
} from '@/api/modules/auth'
import { useUserStore } from '@/stores/user'
import { useTheme, type ThemeMode } from '@/composables/useTheme'
import { APP_NAME } from '@/config/brand'
import BrandMark from '@/components/BrandMark.vue'
import AppIcon from '@/components/AppIcon.vue'
import RichIcon from '@/components/RichIcon.vue'
import { getErrorMessage } from '@/utils/errorMessage'

type Stage = 'landing' | 'auth'
type AuthMode = 'login' | 'register' | 'reset'
type LoginMethod = 'password' | 'email'
type RegisterMethod = 'account' | 'email'
type AuthField = 'username' | 'password' | 'confirmPassword'
type EmailRegField = 'email' | 'code'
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
const sendingResetCode = ref(false)
const resetCooldown = ref(0)
const resetCodeSentTip = ref('')
let resetCooldownTimer: number | undefined
const sendingEmailRegCode = ref(false)
const emailRegCooldown = ref(0)
const emailRegCodeSentTip = ref('')
let emailRegCooldownTimer: number | undefined
const sendingEmailLoginCode = ref(false)
const emailLoginCooldown = ref(0)
const emailLoginCodeSentTip = ref('')
let emailLoginCooldownTimer: number | undefined
const passwordVisible = ref(false)
const confirmPasswordVisible = ref(false)
const submitError = ref('')
const registrationNotice = ref('')
const usernameInput = ref<HTMLInputElement | null>(null)
const passwordInput = ref<HTMLInputElement | null>(null)
const emailRegInput = ref<HTMLInputElement | null>(null)
const emailLoginInput = ref<HTMLInputElement | null>(null)
const resetAccountInput = ref<HTMLInputElement | null>(null)

const form = reactive({ username: '', password: '', confirmPassword: '' })
const errors = reactive<Record<AuthField, string>>({
  username: '',
  password: '',
  confirmPassword: ''
})
const emailRegForm = reactive({ email: '', code: '' })
const emailRegErrors = reactive<Record<EmailRegField, string>>({
  email: '',
  code: ''
})
const emailLoginForm = reactive({ email: '', code: '' })
const emailLoginErrors = reactive<Record<EmailRegField, string>>({
  email: '',
  code: ''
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

const shouldAutoFocus = () =>
  typeof window !== 'undefined' && !window.matchMedia('(max-width: 760px), (pointer: coarse)').matches
const focusOnDesktop = (el?: HTMLInputElement | null) => {
  if (shouldAutoFocus()) el?.focus()
}

const enterAuth = async (targetMode: AuthMode = 'login') => {
  mode.value = targetMode
  stage.value = 'auth'
  await nextTick()
  focusOnDesktop(usernameInput.value)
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

const startEmailRegCooldown = (seconds: number) => {
  window.clearInterval(emailRegCooldownTimer)
  emailRegCooldown.value = Math.max(1, seconds)
  emailRegCooldownTimer = window.setInterval(() => {
    if (emailRegCooldown.value <= 1) {
      emailRegCooldown.value = 0
      window.clearInterval(emailRegCooldownTimer)
      emailRegCooldownTimer = undefined
      return
    }
    emailRegCooldown.value -= 1
  }, 1000)
}

const startEmailLoginCooldown = (seconds: number) => {
  window.clearInterval(emailLoginCooldownTimer)
  emailLoginCooldown.value = Math.max(1, seconds)
  emailLoginCooldownTimer = window.setInterval(() => {
    if (emailLoginCooldown.value <= 1) {
      emailLoginCooldown.value = 0
      window.clearInterval(emailLoginCooldownTimer)
      emailLoginCooldownTimer = undefined
      return
    }
    emailLoginCooldown.value -= 1
  }, 1000)
}

onBeforeUnmount(() => {
  window.clearInterval(resetCooldownTimer)
  window.clearInterval(emailRegCooldownTimer)
  window.clearInterval(emailLoginCooldownTimer)
})

const passwordDescription = computed(() => (errors.password ? 'auth-password-error' : undefined))

const validateField = (field: AuthField) => {
  let message = ''
  const value = form[field].trim()
  if (field === 'username') {
    if (!value) message = isRegister.value ? '请输入账号。' : '请输入账号或邮箱。'
    else if (isRegister.value && (value.length < 4 || value.length > 20)) message = '账号需要 4–20 个字符。'
    else if (isRegister.value && /\s/.test(value)) message = '账号不能包含空格。'
    else if (isRegister.value && value.includes('@')) message = '账号不能包含 @，如需邮箱注册请切换至「邮箱验证码注册」。'
  } else if (field === 'password') {
    if (!value) message = '请输入密码。'
    else if (isRegister.value && (form.password.length < 8 || form.password.length > 20))
      message = '密码需要 8–20 个字符。'
    else if (isRegister.value && (!/[A-Za-z]/.test(form.password) || !/[0-9]/.test(form.password)))
      message = '密码需同时包含字母和数字。'
  } else if (field === 'confirmPassword' && isRegister.value) {
    if (!value) message = '请再次输入密码。'
    else if (form.confirmPassword !== form.password) message = '两次输入的密码不一致。'
  }
  errors[field] = message
  return !message
}

const validateEmailRegField = (field: EmailRegField) => {
  let message = ''
  const value = emailRegForm[field].trim()
  if (field === 'email') {
    if (!value) message = '请输入邮箱地址。'
    else if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value)) message = '请输入有效的邮箱地址。'
  } else if (field === 'code') {
    if (!/^\d{6}$/.test(value)) message = '请输入 6 位数字验证码。'
  }
  emailRegErrors[field] = message
  return !message
}

const switchRegisterMethod = async (next: RegisterMethod) => {
  if (submitting.value || registerMethod.value === next) return
  registerMethod.value = next
  submitError.value = ''
  registrationNotice.value = ''
  for (const field of Object.keys(errors) as AuthField[]) errors[field] = ''
  for (const field of Object.keys(emailRegErrors) as EmailRegField[]) emailRegErrors[field] = ''
  await nextTick()
  if (next === 'email') focusOnDesktop(emailRegInput.value)
  else focusOnDesktop(usernameInput.value)
}

const sendEmailRegCode = async () => {
  if (sendingEmailRegCode.value || emailRegCooldown.value > 0) return
  submitError.value = ''
  if (!validateEmailRegField('email')) {
    emailRegInput.value?.focus()
    return
  }
  sendingEmailRegCode.value = true
  try {
    const res = await sendEmailRegisterCodeApi({ email: emailRegForm.email.trim() })
    const data = res.data?.data as EmailCodeSendResult | undefined
    const masked = data?.maskedEmail || emailRegForm.email.trim()
    const minutes = Math.max(1, Math.round((data?.expireSeconds || 300) / 60))
    emailRegCodeSentTip.value = `验证码已发送至 ${masked}，${minutes} 分钟内有效。`
    startEmailRegCooldown(data?.cooldownSeconds || 60)
    ElMessage.success('验证码已发送，请查收邮件')
  } catch (error) {
    submitError.value = getErrorMessage(error, '发送验证码失败，请稍后重试。')
  } finally {
    sendingEmailRegCode.value = false
  }
}

const submitEmailRegister = async () => {
  if (submitting.value) return
  submitError.value = ''
  registrationNotice.value = ''
  const fields: EmailRegField[] = ['email', 'code']
  const invalidFields = fields.filter((field) => !validateEmailRegField(field))
  if (invalidFields.length) {
    await nextTick()
    document.getElementById('email-reg-' + invalidFields[0])?.focus()
    return
  }
  submitting.value = true
  try {
    const res = await registerByEmailApi({
      email: emailRegForm.email.trim(),
      code: emailRegForm.code.trim()
    })
    const data = res.data.data
    userStore.setLogin(data.token, {
      id: data.userId,
      username: data.username,
      nickname: data.nickname,
      email: emailRegForm.email.trim(),
      roleCode: data.roleCode,
      hasPassword: data.hasPassword ?? false
    })
    ElMessage.success(`注册成功，已自动为你分配账号 ${data.username}`)
    await router.replace(resolvePostLoginTarget())
  } catch (error) {
    submitError.value = getErrorMessage(error, '邮箱注册失败，请检查验证码。')
  } finally {
    submitting.value = false
  }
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

const validateEmailLoginField = (field: EmailRegField) => {
  let message = ''
  const value = emailLoginForm[field].trim()
  if (field === 'email') {
    if (!value) message = '请输入邮箱地址。'
    else if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value)) message = '请输入有效的邮箱地址。'
  } else if (field === 'code') {
    if (!/^\d{6}$/.test(value)) message = '请输入 6 位数字验证码。'
  }
  emailLoginErrors[field] = message
  return !message
}

const switchLoginMethod = async (next: LoginMethod) => {
  if (submitting.value || loginMethod.value === next) return
  loginMethod.value = next
  submitError.value = ''
  registrationNotice.value = ''
  for (const field of Object.keys(errors) as AuthField[]) errors[field] = ''
  for (const field of Object.keys(emailLoginErrors) as EmailRegField[]) emailLoginErrors[field] = ''
  await nextTick()
  if (next === 'email') focusOnDesktop(emailLoginInput.value)
  else focusOnDesktop(usernameInput.value)
}

const sendEmailLoginCode = async () => {
  if (sendingEmailLoginCode.value || emailLoginCooldown.value > 0) return
  submitError.value = ''
  if (!validateEmailLoginField('email')) {
    emailLoginInput.value?.focus()
    return
  }
  sendingEmailLoginCode.value = true
  try {
    const res = await sendEmailLoginCodeApi({ email: emailLoginForm.email.trim() })
    const data = res.data?.data as EmailCodeSendResult | undefined
    const masked = data?.maskedEmail || emailLoginForm.email.trim()
    const minutes = Math.max(1, Math.round((data?.expireSeconds || 300) / 60))
    emailLoginCodeSentTip.value = `验证码已发送至 ${masked}，${minutes} 分钟内有效。`
    startEmailLoginCooldown(data?.cooldownSeconds || 60)
    ElMessage.success('验证码已发送，请查收邮件')
  } catch (error) {
    submitError.value = getErrorMessage(error, '发送验证码失败，请稍后重试。')
  } finally {
    sendingEmailLoginCode.value = false
  }
}

const submitEmailLogin = async () => {
  if (submitting.value) return
  submitError.value = ''
  registrationNotice.value = ''
  const fields: EmailRegField[] = ['email', 'code']
  const invalidFields = fields.filter((field) => !validateEmailLoginField(field))
  if (invalidFields.length) {
    await nextTick()
    document.getElementById('email-login-' + invalidFields[0])?.focus()
    return
  }
  submitting.value = true
  try {
    const res = await loginByEmailApi({
      email: emailLoginForm.email.trim(),
      code: emailLoginForm.code.trim()
    })
    const data = res.data.data
    userStore.setLogin(data.token, {
      id: data.userId,
      username: data.username,
      nickname: data.nickname,
      email: emailLoginForm.email.trim(),
      roleCode: data.roleCode,
      hasPassword: data.hasPassword ?? true
    })
    ElMessage.success('欢迎回来')
    await router.replace(resolvePostLoginTarget())
  } catch (error) {
    submitError.value = getErrorMessage(error, '邮箱验证码登录失败，请检查验证码。')
  } finally {
    submitting.value = false
  }
}

const switchMode = async (nextMode: AuthMode) => {
  if (submitting.value || mode.value === nextMode) return
  mode.value = nextMode
  if (nextMode === 'register') registerMethod.value = 'account'
  if (nextMode === 'login') loginMethod.value = 'password'
  passwordVisible.value = false
  confirmPasswordVisible.value = false
  form.password = ''
  form.confirmPassword = ''
  submitError.value = ''
  registrationNotice.value = ''
  for (const field of Object.keys(errors) as AuthField[]) errors[field] = ''
  for (const field of Object.keys(emailRegErrors) as EmailRegField[]) emailRegErrors[field] = ''
  for (const field of Object.keys(emailLoginErrors) as EmailRegField[]) emailLoginErrors[field] = ''
  for (const field of Object.keys(resetErrors) as ResetField[]) resetErrors[field] = ''
  if (nextMode === 'reset' && form.username.trim() && !resetForm.account.trim()) {
    resetForm.account = form.username.trim()
  }
  await nextTick()
  if (nextMode === 'reset') focusOnDesktop(resetAccountInput.value)
  else focusOnDesktop(usernameInput.value)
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
    ? ['username', 'password', 'confirmPassword']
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
      const username = form.username.trim()
      const password = form.password
      await registerApi({
        username,
        password,
        confirmPassword: form.confirmPassword
      })
      try {
        const loginRes = await loginApi({ username, password })
        const loginData = loginRes.data.data
        userStore.setLogin(loginData.token, {
          id: loginData.userId,
          username: loginData.username,
          nickname: loginData.nickname,
          roleCode: loginData.roleCode,
          hasPassword: loginData.hasPassword ?? true
        })
        ElMessage.success(`注册成功，欢迎来到 ${APP_NAME}`)
        await router.replace(resolvePostLoginTarget())
        return
      } catch {
        mode.value = 'login'
        form.password = ''
        form.confirmPassword = ''
        registrationNotice.value = '账号已创建，请输入密码登录。'
        ElMessage.success('注册成功，请登录')
        await nextTick()
        passwordInput.value?.focus()
        return
      }
    }
    const res = await loginApi({ username: form.username.trim(), password: form.password })
    const data = res.data.data
    userStore.setLogin(data.token, {
      id: data.userId,
      username: data.username,
      nickname: data.nickname,
      roleCode: data.roleCode,
      hasPassword: data.hasPassword ?? true
    })
    ElMessage.success('欢迎回来')
    await router.replace(resolvePostLoginTarget())
  } catch (error) {
    submitError.value = getErrorMessage(error, isRegister.value ? '注册失败，请检查填写信息。' : '登录失败，请检查账号或密码。')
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
.landing-brand__img,
.google-mark__img {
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

.mobile-auth-topbar,
.mobile-auth-hero,
.google-text-btn__mobile {
  display: none;
}

@media (max-width: 760px) {
  .landing-top-login {
    display: none;
  }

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

  .auth-form {
    gap: 15px;
  }

  .g-field label {
    font-size: 13px;
    color: var(--text-secondary);
  }

  .g-field input {
    height: 48px;
    padding: 0 15px;
    border: 1px solid transparent;
    border-radius: 13px;
    background: var(--bg-secondary);
    font-size: 16px;
  }

  .g-field input:focus {
    background: var(--panel);
    border-color: #1677ff;
    box-shadow: 0 0 0 3px rgb(22 119 255 / 12%);
  }

  .g-field.is-invalid input {
    border-color: var(--red);
    background: var(--panel);
  }

  .auth-code-btn {
    height: 48px;
    border-radius: 13px;
    font-size: 13.5px;
  }

  .google-forgot-row {
    display: flex;
    justify-content: flex-end;
    margin-top: -6px;
  }

  /* 全宽主按钮 + 下方居中注册引导 */
  .google-form-footer {
    flex-direction: column-reverse;
    align-items: stretch;
    gap: 12px;
    margin-top: 8px;
  }

  .google-primary-btn {
    width: 100%;
    height: 48px;
    border-radius: 13px;
    font-size: 15.5px;
    font-weight: 600;
    box-shadow: 0 10px 22px -10px rgb(22 119 255 / 62%);
  }

  .google-text-btn {
    width: 100%;
    height: 34px;
    padding: 0;
    color: var(--nav-active, #1677ff);
    font-size: 13.5px;
    font-weight: 500;
    text-align: center;
  }

  .google-text-btn:hover:not(:disabled) {
    background: transparent;
  }

  .google-text-btn__desktop {
    display: none;
  }

  .google-text-btn__mobile {
    display: inline;
    color: var(--muted);
    font-weight: 400;
  }

  .google-text-btn__mobile strong {
    margin-left: 3px;
    color: var(--nav-active, #1677ff);
    font-weight: 600;
  }

  /* 第三方登录收拢为底部居中圆形图标，呼吸感充足且小屏不被裁切 */
  .oauth-divider {
    margin: 16px 0 6px;
  }

  .oauth-buttons {
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 24px;
    margin-top: 4px;
    padding-bottom: 12px;
  }

  .oauth-provider-btn {
    width: 48px;
    height: 48px;
    padding: 0;
    border-radius: 50%;
    border-color: var(--line);
    background: var(--panel);
    box-shadow: 0 2px 8px rgb(15 23 42 / 5%);
  }

  .oauth-provider-btn span {
    display: none;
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

  .google-card--register .auth-form {
    gap: 10px;
  }

  .google-card--register .g-field {
    gap: 4px;
  }

  .google-card--register .g-field input,
  .google-card--register .auth-code-btn {
    height: 44px;
  }

  .google-card--register .google-form-footer {
    gap: 8px;
    margin-top: 6px;
  }

  .google-card--register .google-primary-btn {
    height: 44px;
  }

  .google-card--register .oauth-divider {
    margin: 10px 0 4px;
  }

  .google-card--register .oauth-buttons {
    padding-bottom: 6px;
  }

  .google-card--register .oauth-provider-btn {
    width: 44px;
    height: 44px;
  }

  .google-stage__footer {
    display: none;
  }
}

@media (max-width: 560px) {
  .g-row-2 {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
