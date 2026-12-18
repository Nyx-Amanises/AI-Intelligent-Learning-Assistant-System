<template>
  <section
    class="learning-page profile-page"
    :class="{ 'profile-page--narrow': activeView !== 'preferences' }"
    :aria-labelledby="activeView === 'preferences' ? undefined : 'profile-title'"
    :aria-label="activeView === 'preferences' ? '学习偏好' : undefined"
  >
    <MobileLearningPreferences v-if="activeView === 'preferences'" />

    <template v-else>
      <header class="page-header">
        <div class="page-title-row">
          <PageBackButton :to="headerBack.to" :label="headerBack.label" />
          <h1 id="profile-title" class="page-title">{{ headerTitle }}</h1>
        </div>
      </header>

      <div class="profile-container">
        <div v-if="loading" class="profile-card profile-state" role="status" aria-live="polite">
          <AppIcon name="user" :size="28" />
          <p>正在加载个人信息…</p>
        </div>

        <div v-else-if="loadError" class="profile-card profile-state" role="alert">
          <AppIcon name="user" :size="28" />
          <h2>个人信息暂时无法加载</h2>
          <p>{{ loadError }}</p>
          <el-button native-type="button" @click="loadProfile">重新加载</el-button>
        </div>

        <!-- 一级界面：个人信息 -->
        <template v-else-if="loaded && activeView === 'account'">
          <section class="profile-card profile-avatar-row" aria-labelledby="profile-avatar-title" :aria-busy="avatarUploading">
            <div class="profile-avatar" aria-hidden="true">
              <img
                v-if="avatarSrc && !avatarLoadFailed"
                :src="avatarSrc"
                alt=""
                width="76"
                height="76"
                @error="avatarLoadFailed = true"
              />
              <span v-else>{{ avatarText }}</span>
            </div>
            <div class="profile-avatar-content">
              <h2 id="profile-avatar-title">头像</h2>
              <p id="profile-avatar-help">支持 JPG、PNG、WebP、GIF，不超过 5 MB</p>
              <el-button
                native-type="button"
                size="small"
                :loading="avatarUploading"
                :disabled="busy"
                aria-describedby="profile-avatar-help"
                @click="avatarInputRef?.click()"
              >
                <AppIcon v-if="!avatarUploading" name="camera" :size="15" />
                {{ avatarUploading ? '正在上传…' : '更换头像' }}
              </el-button>
              <p
                v-if="avatarFeedback"
                class="profile-feedback"
                :class="{ 'profile-feedback--error': avatarFeedback.type === 'error' }"
                :role="avatarFeedback.type === 'error' ? 'alert' : 'status'"
              >
                {{ avatarFeedback.message }}
              </p>
            </div>
            <input
              ref="avatarInputRef"
              type="file"
              accept="image/jpeg,image/png,image/webp,image/gif"
              class="visually-hidden"
              tabindex="-1"
              aria-hidden="true"
              :disabled="busy"
              @change="handleAvatarChange"
            />
          </section>

          <form class="profile-card profile-basic-card" novalidate :aria-busy="submitting" @submit.prevent="saveProfile">
            <h2 class="profile-section-title">基本资料</h2>
            <fieldset :disabled="busy">
              <legend class="visually-hidden">账号与昵称</legend>
              <div class="profile-field">
                <label for="profile-username">账号</label>
                <input
                  id="profile-username"
                  :value="userStore.profile?.username || ''"
                  type="text"
                  readonly
                  autocomplete="username"
                />
              </div>

              <div class="profile-field profile-field--last">
                <label for="profile-nickname">昵称</label>
                <div class="profile-inline-row">
                  <input
                    id="profile-nickname"
                    ref="nicknameInputRef"
                    v-model="form.nickname"
                    type="text"
                    autocomplete="nickname"
                    maxlength="20"
                    placeholder="1–20 个字符"
                    :aria-invalid="Boolean(fieldErrors.nickname)"
                    :aria-describedby="fieldErrors.nickname ? 'profile-nickname-error' : undefined"
                    @blur="handleNicknameBlur"
                    @input="handleFieldInput('nickname')"
                  />
                  <el-button
                    v-if="dirty"
                    type="primary"
                    native-type="submit"
                    class="profile-inline-save"
                    :loading="submitting"
                    :disabled="busy"
                  >
                    保存
                  </el-button>
                </div>
                <p v-if="fieldErrors.nickname" id="profile-nickname-error" class="profile-field-error" role="alert">
                  {{ fieldErrors.nickname }}
                </p>
                <p
                  v-if="saveFeedback"
                  class="profile-feedback"
                  :class="{ 'profile-feedback--error': saveFeedback.type === 'error' }"
                  :role="saveFeedback.type === 'error' ? 'alert' : 'status'"
                >
                  {{ saveFeedback.message }}
                </p>
              </div>
            </fieldset>
          </form>

          <section class="profile-card profile-links-card" aria-label="账号安全">
            <h2 class="profile-section-title">账号安全</h2>
            <nav class="profile-nav-list">
              <RouterLink :to="{ path: '/profile', query: { view: 'email' } }" class="profile-nav-item">
                <span class="profile-nav-item__label">联系邮箱</span>
                <span class="profile-nav-item__value">
                  <span v-if="savedForm.email" class="profile-nav-item__text">{{ savedForm.email }}</span>
                  <span v-else class="profile-nav-item__placeholder">未绑定</span>
                  <AppIcon name="chevron-right" :size="16" />
                </span>
              </RouterLink>

              <RouterLink :to="{ path: '/profile', query: { view: 'password' } }" class="profile-nav-item">
                <span class="profile-nav-item__label">{{ hasPassword ? '修改密码' : '设置密码' }}</span>
                <span class="profile-nav-item__value">
                  <span class="profile-nav-item__placeholder">{{ hasPassword ? '去修改' : '未设置' }}</span>
                  <AppIcon name="chevron-right" :size="16" />
                </span>
              </RouterLink>
            </nav>
          </section>

          <section class="profile-card profile-oauth-card" aria-label="第三方账号绑定">
            <div class="profile-oauth-head">
              <div>
                <h2 class="profile-section-title">第三方账号绑定</h2>
                <p class="profile-oauth-desc">绑定 Google 或 GitHub 后，可使用第三方账号快捷登录。</p>
              </div>
            </div>
            <ul class="profile-oauth-list">
              <li v-for="item in oauthBindings" :key="item.provider" class="profile-oauth-item">
                <div class="profile-oauth-item__left">
                  <span class="profile-oauth-icon">
                    <AppIcon :name="item.provider === 'GOOGLE' ? 'google' : 'github'" :size="20" />
                  </span>
                  <div class="profile-oauth-meta">
                    <strong>{{ item.label }}</strong>
                    <span v-if="item.bound" class="profile-oauth-bound-text">
                      已绑定：{{ item.providerUsername || item.providerEmail || '已连接' }}
                    </span>
                    <span v-else class="profile-oauth-unbound-text">
                      {{ item.configured ? '未绑定' : '服务端暂未配置 OAuth 凭据' }}
                    </span>
                  </div>
                </div>
                <div class="profile-oauth-item__actions">
                  <button
                    v-if="item.bound"
                    type="button"
                    class="profile-oauth-btn profile-oauth-btn--unbind"
                    :disabled="oauthActionProvider === item.provider"
                    @click="handleUnbindOAuth(item)"
                  >
                    {{ oauthActionProvider === item.provider ? '解绑中…' : '解除绑定' }}
                  </button>
                  <button
                    v-else
                    type="button"
                    class="profile-oauth-btn profile-oauth-btn--bind"
                    :disabled="!item.configured || oauthActionProvider === item.provider"
                    @click="handleBindOAuth(item.provider)"
                  >
                    {{ oauthActionProvider === item.provider ? '跳转中…' : '立即绑定' }}
                  </button>
                </div>
              </li>
            </ul>
          </section>
        </template>

        <!-- 二级界面：绑定 / 更换邮箱 -->
        <form
          v-else-if="loaded && activeView === 'email'"
          class="profile-card profile-subpage-card"
          novalidate
          :aria-busy="emailVerifying"
          @submit.prevent="verifyAndBindEmail"
        >
          <p v-if="savedForm.email" class="profile-current-email">
            当前已绑定邮箱：<strong>{{ savedForm.email }}</strong>
          </p>

          <fieldset :disabled="busy">
            <legend class="visually-hidden">绑定或更换联系邮箱</legend>
            <div class="profile-field">
              <label for="profile-email-bind">{{ savedForm.email ? '新邮箱地址' : '邮箱地址' }}</label>
              <div class="profile-email-row">
                <input
                  id="profile-email-bind"
                  ref="emailInputRef"
                  v-model="emailDraft"
                  type="email"
                  autocomplete="email"
                  inputmode="email"
                  maxlength="100"
                  spellcheck="false"
                  :placeholder="savedForm.email ? '输入新的邮箱地址' : '输入要绑定的邮箱地址'"
                  :aria-invalid="Boolean(fieldErrors.email)"
                  :aria-describedby="fieldErrors.email ? 'profile-email-error' : undefined"
                  @blur="validateField('email')"
                  @input="handleEmailDraftInput"
                />
                <el-button
                  native-type="button"
                  class="profile-code-btn"
                  :loading="emailCodeSending"
                  :disabled="busy || emailCodeCooldown > 0 || !emailDraft.trim()"
                  @click="sendEmailVerifyCode"
                >
                  {{ emailCodeCooldown > 0 ? `${emailCodeCooldown}s 后重发` : '发送验证码' }}
                </el-button>
              </div>
              <p v-if="fieldErrors.email" id="profile-email-error" class="profile-field-error" role="alert">
                {{ fieldErrors.email }}
              </p>
            </div>

            <div class="profile-field">
              <label for="profile-email-code">验证码</label>
              <input
                id="profile-email-code"
                v-model="emailVerifyCode"
                type="text"
                inputmode="numeric"
                maxlength="6"
                autocomplete="one-time-code"
                placeholder="输入 6 位邮箱验证码"
              />
            </div>

            <p
              v-if="emailVerifyFeedback"
              class="profile-feedback"
              :class="{ 'profile-feedback--error': emailVerifyFeedback.type === 'error' }"
              :role="emailVerifyFeedback.type === 'error' ? 'alert' : 'status'"
            >
              {{ emailVerifyFeedback.message }}
            </p>

            <div class="profile-subpage-actions">
              <el-button
                type="primary"
                native-type="submit"
                :loading="emailVerifying"
                :disabled="busy || !emailDraft.trim() || !/^\d{6}$/.test(emailVerifyCode.trim())"
              >
                {{ emailVerifying ? '正在验证…' : '确认绑定' }}
              </el-button>
            </div>
          </fieldset>
        </form>

        <!-- 二级界面：修改密码 / 首次设置密码（根据 hasPassword 智能切换） -->
        <form
          v-else-if="loaded && activeView === 'password'"
          class="profile-card profile-subpage-card"
          autocomplete="off"
          novalidate
          :aria-busy="passwordSubmitting"
          @submit.prevent="submitPasswordChange"
        >
          <p class="profile-section-desc">
            {{
              hasPassword
                ? '修改成功后，其他设备上的登录会失效，需要用新密码重新登录。'
                : '设置密码后，可使用账号或已绑定邮箱 + 密码直接登录。'
            }}
          </p>
          <fieldset :disabled="busy">
            <legend class="visually-hidden">{{ hasPassword ? '修改登录密码' : '设置登录密码' }}</legend>
            <div v-for="field in visiblePasswordFields" :key="field.name" class="profile-field">
              <label :for="field.id">{{ field.label }}</label>
              <input
                :id="field.id"
                v-model="passwordForm[field.name]"
                type="password"
                :name="`profile_${field.name}_input`"
                autocomplete="new-password"
                :readonly="field.name === 'oldPassword' && oldPasswordLocked"
                :placeholder="field.placeholder"
                :maxlength="field.name === 'oldPassword' ? undefined : 64"
                required
                :aria-invalid="Boolean(passwordErrors[field.name])"
                :aria-describedby="passwordErrors[field.name] ? field.id + '-error' : undefined"
                @focus="field.name === 'oldPassword' && (oldPasswordLocked = false)"
                @pointerdown="field.name === 'oldPassword' && (oldPasswordLocked = false)"
                @blur="validatePasswordField(field.name)"
                @input="handlePasswordInput(field.name)"
              />
              <p v-if="passwordErrors[field.name]" :id="field.id + '-error'" class="profile-field-error" role="alert">
                {{ passwordErrors[field.name] }}
              </p>
            </div>

            <div v-if="hasPassword && savedForm.email" class="profile-field">
              <label for="profile-password-email-code">
                邮箱验证码<span class="profile-label-detail">发送至 {{ savedForm.email }}</span>
              </label>
              <div class="profile-email-row">
                <input
                  id="profile-password-email-code"
                  v-model="passwordForm.emailCode"
                  type="text"
                  inputmode="numeric"
                  maxlength="6"
                  autocomplete="one-time-code"
                  placeholder="输入 6 位邮箱验证码"
                  :aria-invalid="Boolean(passwordErrors.emailCode)"
                  :aria-describedby="passwordErrors.emailCode ? 'profile-password-email-code-error' : undefined"
                  @blur="validatePasswordField('emailCode')"
                  @input="handlePasswordInput('emailCode')"
                />
                <el-button
                  native-type="button"
                  class="profile-code-btn"
                  :loading="passwordCodeSending"
                  :disabled="busy || passwordCodeCooldown > 0"
                  @click="sendPasswordChangeCode"
                >
                  {{ passwordCodeCooldown > 0 ? `${passwordCodeCooldown}s 后重发` : '发送验证码' }}
                </el-button>
              </div>
              <p
                v-if="passwordCodeFeedback"
                class="profile-feedback"
                :class="{ 'profile-feedback--error': passwordCodeFeedback.type === 'error' }"
                :role="passwordCodeFeedback.type === 'error' ? 'alert' : 'status'"
              >
                {{ passwordCodeFeedback.message }}
              </p>
              <p
                v-if="passwordErrors.emailCode"
                id="profile-password-email-code-error"
                class="profile-field-error"
                role="alert"
              >
                {{ passwordErrors.emailCode }}
              </p>
            </div>

            <p
              v-if="passwordFeedback"
              class="profile-feedback"
              :class="{ 'profile-feedback--error': passwordFeedback.type === 'error' }"
              :role="passwordFeedback.type === 'error' ? 'alert' : 'status'"
            >
              {{ passwordFeedback.message }}
            </p>

            <div class="profile-subpage-actions">
              <el-button
                type="primary"
                native-type="submit"
                :loading="passwordSubmitting"
                :disabled="!passwordDirty || busy"
              >
                {{
                  passwordSubmitting
                    ? hasPassword
                      ? '正在修改…'
                      : '正在设置…'
                    : hasPassword
                      ? '确认修改'
                      : '确认设置'
                }}
              </el-button>
            </div>
          </fieldset>
        </form>
      </div>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import {
  changePasswordApi,
  getOAuthAuthorizeUrlApi,
  getProfileApi,
  getUserOAuthBindingsApi,
  initPasswordApi,
  sendBindEmailCodeApi,
  sendChangePasswordCodeApi,
  unbindUserOAuthApi,
  updateProfileApi,
  uploadAvatarApi,
  verifyBindEmailApi,
  type EmailCodeSendResult,
  type UserOAuthBindingItem
} from '@/api/modules/auth'
import AppIcon from '@/components/AppIcon.vue'
import PageBackButton from '@/components/layout/PageBackButton.vue'
import MobileLearningPreferences from '@/components/mobile/MobileLearningPreferences.vue'
import { useUserStore, type UserProfile } from '@/stores/user'
import { resolveAvatarUrl } from '@/utils/avatar'
import { getErrorMessage } from '@/utils/errorMessage'

type ProfileSubview = 'preferences' | 'account' | 'email' | 'password'
type FieldName = 'nickname' | 'email'
type PasswordFieldName = 'oldPassword' | 'newPassword' | 'confirmPassword'
type PasswordErrorFieldName = PasswordFieldName | 'emailCode'
type Feedback = { type: 'success' | 'error'; message: string }

const passwordFields: {
  name: PasswordFieldName
  id: string
  label: string
  autocomplete: string
  placeholder?: string
}[] = [
  { name: 'oldPassword', id: 'profile-old-password', label: '原密码', autocomplete: 'current-password', placeholder: '输入当前密码' },
  {
    name: 'newPassword',
    id: 'profile-new-password',
    label: '新密码',
    autocomplete: 'new-password',
    placeholder: '8–20 位，需包含字母和数字'
  },
  {
    name: 'confirmPassword',
    id: 'profile-confirm-password',
    label: '确认新密码',
    autocomplete: 'new-password',
    placeholder: '再次输入新密码'
  }
]

const userStore = useUserStore()
const route = useRoute()
const router = useRouter()

const activeView = computed<ProfileSubview>(() => {
  const v = String(route.query.view || '')
  if (v === 'account' || v === 'email' || v === 'password') return v
  return 'preferences'
})

const hasPassword = computed(() => userStore.profile?.hasPassword !== false)

const visiblePasswordFields = computed(() =>
  hasPassword.value ? passwordFields : passwordFields.filter((f) => f.name !== 'oldPassword')
)

const headerTitle = computed(() => {
  if (activeView.value === 'email') return savedForm.email ? '更换邮箱' : '绑定邮箱'
  if (activeView.value === 'password') return hasPassword.value ? '修改密码' : '设置密码'
  return '个人信息'
})

const headerBack = computed(() => {
  if (activeView.value === 'email' || activeView.value === 'password') {
    return { to: { path: '/profile', query: { view: 'account' } }, label: '返回个人信息' }
  }
  return { to: '/profile', label: '返回学习偏好' }
})

const form = reactive({ nickname: '' })
const savedForm = reactive({ nickname: '', email: '' })
const emailDraft = ref('')
const fieldErrors = reactive({ nickname: '', email: '' })
const passwordForm = reactive<Record<PasswordErrorFieldName, string>>({
  oldPassword: '',
  newPassword: '',
  confirmPassword: '',
  emailCode: ''
})
const passwordErrors = reactive<Record<PasswordErrorFieldName, string>>({
  oldPassword: '',
  newPassword: '',
  confirmPassword: '',
  emailCode: ''
})

const loading = ref(false)
const loaded = ref(false)
const submitting = ref(false)
const avatarUploading = ref(false)
const passwordSubmitting = ref(false)
const passwordCodeSending = ref(false)
const passwordCodeCooldown = ref(0)
let passwordCooldownTimer: number | undefined
const oldPasswordLocked = ref(true)
const emailCodeSending = ref(false)
const emailVerifying = ref(false)
const emailVerifyCode = ref('')
const emailCodeCooldown = ref(0)
let emailCooldownTimer: number | undefined

const loadError = ref('')
const saveFeedback = ref<Feedback | null>(null)
const avatarFeedback = ref<Feedback | null>(null)
const passwordFeedback = ref<Feedback | null>(null)
const passwordCodeFeedback = ref<Feedback | null>(null)
const emailVerifyFeedback = ref<Feedback | null>(null)
const avatarLoadFailed = ref(false)
const avatarInputRef = ref<HTMLInputElement | null>(null)
const nicknameInputRef = ref<HTMLInputElement | null>(null)
const emailInputRef = ref<HTMLInputElement | null>(null)

const busy = computed(
  () =>
    loading.value ||
    submitting.value ||
    avatarUploading.value ||
    passwordSubmitting.value ||
    passwordCodeSending.value ||
    emailCodeSending.value ||
    emailVerifying.value
)
const dirty = computed(() => form.nickname.trim() !== savedForm.nickname)
const passwordDirty = computed(() => Object.values(passwordForm).some(Boolean))
const displayName = computed(() => userStore.profile?.nickname || userStore.profile?.username || '学习者')
const avatarText = computed(() => Array.from(displayName.value)[0]?.toUpperCase() || '学')
const avatarSrc = computed(() => resolveAvatarUrl(userStore.profile?.avatarUrl))
let active = true

function updateSavedProfile(profile: UserProfile) {
  userStore.setProfile(profile)
  savedForm.nickname = profile.nickname?.trim() || ''
  savedForm.email = profile.email?.trim() || ''
}

function resetNicknameDraft() {
  form.nickname = savedForm.nickname
  fieldErrors.nickname = ''
}

function validateField(field: FieldName) {
  const value = field === 'nickname' ? form.nickname.trim() : emailDraft.value.trim()
  if (field === 'nickname') {
    fieldErrors.nickname = !value ? '请填写昵称' : value.length > 20 ? '昵称不能超过 20 个字符' : ''
  } else {
    fieldErrors.email = !value
      ? '请填写邮箱地址'
      : value.length > 100
        ? '邮箱不能超过 100 个字符'
        : !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value)
          ? '请填写有效的邮箱地址'
          : ''
  }
  return !fieldErrors[field]
}

function handleFieldInput(field: FieldName) {
  saveFeedback.value = null
  if (fieldErrors[field]) validateField(field)
}

function handleNicknameBlur() {
  validateField('nickname')
}

function handleEmailDraftInput() {
  emailVerifyFeedback.value = null
  if (fieldErrors.email) validateField('email')
}

async function loadProfile() {
  if (busy.value) return
  loading.value = true
  loadError.value = ''
  const requestToken = userStore.token
  try {
    const response = await getProfileApi()
    if (!active || !requestToken || userStore.token !== requestToken) return
    const profile = response.data.data as UserProfile | undefined
    if (!profile) throw new Error('未能读取个人信息，请重新加载。')
    updateSavedProfile(profile)
    resetNicknameDraft()
    loaded.value = true
  } catch (error) {
    if (active && userStore.token === requestToken) {
      loadError.value = getErrorMessage(error, '请检查网络后重试。')
    }
  } finally {
    loading.value = false
  }
}

async function saveProfile() {
  if (busy.value || !loaded.value || !dirty.value) return
  if (!validateField('nickname')) {
    nicknameInputRef.value?.focus()
    return
  }
  submitting.value = true
  saveFeedback.value = null
  const requestToken = userStore.token
  try {
    const response = await updateProfileApi({ nickname: form.nickname.trim(), email: savedForm.email || null })
    if (!requestToken || userStore.token !== requestToken) return
    const profile = response.data.data as UserProfile | undefined
    if (!profile) throw new Error('未能保存昵称。')
    updateSavedProfile(profile)
    resetNicknameDraft()
    ElMessage.success('昵称已更新')
  } catch (error) {
    if (active && userStore.token === requestToken) {
      saveFeedback.value = { type: 'error', message: getErrorMessage(error, '保存失败，请重试。') }
    }
  } finally {
    submitting.value = false
  }
}

async function handleAvatarChange(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file || busy.value || !loaded.value) return
  avatarFeedback.value = null
  if (!['image/jpeg', 'image/png', 'image/webp', 'image/gif'].includes(file.type)) {
    avatarFeedback.value = { type: 'error', message: '请选择 JPG、PNG、WebP 或 GIF 图片。' }
    return
  }
  if (file.size > 5 * 1024 * 1024) {
    avatarFeedback.value = { type: 'error', message: '图片不能超过 5 MB，请选择较小的图片。' }
    return
  }
  if (!file.size) {
    avatarFeedback.value = { type: 'error', message: '图片为空，请重新选择。' }
    return
  }
  avatarUploading.value = true
  const requestToken = userStore.token
  try {
    const response = await uploadAvatarApi(file)
    if (!requestToken || userStore.token !== requestToken) return
    const profile = response.data.data as UserProfile | undefined
    if (!profile) throw new Error('未能更新头像。')
    updateSavedProfile(profile)
    avatarFeedback.value = { type: 'success', message: '头像已更新' }
  } catch (error) {
    if (active && userStore.token === requestToken) {
      avatarFeedback.value = {
        type: 'error',
        message: getErrorMessage(error, '头像上传失败。') + ' 请重新选择图片后重试。'
      }
    }
  } finally {
    avatarUploading.value = false
  }
}

function validatePasswordField(field: PasswordErrorFieldName) {
  const { oldPassword, newPassword, confirmPassword, emailCode } = passwordForm
  let message = ''
  if (field === 'oldPassword') {
    message = !hasPassword.value || oldPassword ? '' : '请输入原密码'
  } else if (field === 'newPassword') {
    if (!newPassword) message = '请输入新密码'
    else if (newPassword.length < 8 || newPassword.length > 20) message = '新密码需要 8–20 个字符'
    else if (!/[A-Za-z]/.test(newPassword) || !/[0-9]/.test(newPassword)) message = '新密码需同时包含字母和数字'
    else if (hasPassword.value && newPassword === oldPassword) message = '新密码不能与原密码相同'
  } else if (field === 'confirmPassword') {
    if (!confirmPassword) message = '请再次输入新密码'
    else if (confirmPassword !== newPassword) message = '两次输入的新密码不一致'
  } else if (hasPassword.value && savedForm.email) {
    const trimmed = emailCode.trim()
    if (!trimmed) message = '请输入邮箱验证码'
    else if (!/^\d{6}$/.test(trimmed)) message = '请输入 6 位数字验证码'
  }
  passwordErrors[field] = message
  return !message
}

function handlePasswordInput(field: PasswordErrorFieldName) {
  passwordFeedback.value = null
  if (field === 'emailCode') passwordCodeFeedback.value = null
  if (passwordErrors[field]) validatePasswordField(field)
  if (field === 'newPassword' && passwordErrors.confirmPassword) validatePasswordField('confirmPassword')
}

function resetPasswordForm() {
  for (const field of passwordFields) {
    passwordForm[field.name] = ''
    passwordErrors[field.name] = ''
  }
  passwordForm.emailCode = ''
  passwordErrors.emailCode = ''
  passwordFeedback.value = null
  passwordCodeFeedback.value = null
  oldPasswordLocked.value = true
}

function startPasswordCooldown(seconds: number) {
  window.clearInterval(passwordCooldownTimer)
  passwordCodeCooldown.value = Math.max(1, seconds)
  passwordCooldownTimer = window.setInterval(() => {
    if (passwordCodeCooldown.value <= 1) {
      passwordCodeCooldown.value = 0
      window.clearInterval(passwordCooldownTimer)
      passwordCooldownTimer = undefined
      return
    }
    passwordCodeCooldown.value -= 1
  }, 1000)
}

async function sendPasswordChangeCode() {
  if (busy.value || passwordCodeCooldown.value > 0 || !savedForm.email) return
  passwordCodeFeedback.value = null
  passwordCodeSending.value = true
  try {
    const response = await sendChangePasswordCodeApi()
    const data = response.data.data as EmailCodeSendResult | undefined
    startPasswordCooldown(data?.cooldownSeconds || 60)
    const minutes = Math.max(1, Math.round((data?.expireSeconds || 300) / 60))
    passwordCodeFeedback.value = {
      type: 'success',
      message: `验证码已发送至 ${data?.maskedEmail || savedForm.email}，${minutes} 分钟内有效。`
    }
  } catch (error) {
    passwordCodeFeedback.value = { type: 'error', message: getErrorMessage(error, '验证码发送失败，请稍后重试。') }
  } finally {
    passwordCodeSending.value = false
  }
}

async function submitPasswordChange() {
  if (busy.value || !passwordDirty.value) return
  const checkFields: { name: PasswordErrorFieldName; id: string }[] = [
    ...visiblePasswordFields.value.map((f) => ({ name: f.name, id: f.id })),
    ...(hasPassword.value && savedForm.email ? [{ name: 'emailCode' as const, id: 'profile-password-email-code' }] : [])
  ]
  const invalidField = checkFields.find((field) => !validatePasswordField(field.name))
  if (invalidField) {
    document.getElementById(invalidField.id)?.focus()
    return
  }
  passwordSubmitting.value = true
  passwordFeedback.value = null
  const requestToken = userStore.token
  try {
    const response = hasPassword.value
      ? await changePasswordApi({
          oldPassword: passwordForm.oldPassword,
          newPassword: passwordForm.newPassword,
          confirmPassword: passwordForm.confirmPassword,
          emailCode: savedForm.email ? passwordForm.emailCode.trim() : undefined
        })
      : await initPasswordApi({
          newPassword: passwordForm.newPassword,
          confirmPassword: passwordForm.confirmPassword
        })
    const token = response.data.data?.token as string | undefined
    if (!token) throw new Error(hasPassword.value ? '未能完成密码修改。' : '未能完成密码设置。')
    if (userStore.token === requestToken) {
      userStore.setToken(token)
      if (userStore.profile) {
        userStore.setProfile({ ...userStore.profile, hasPassword: true })
      }
    }
    const wasInit = !hasPassword.value
    resetPasswordForm()
    ElMessage.success(wasInit ? '密码设置成功，现在可使用账号或邮箱登录' : '密码已修改，其他设备需要重新登录')
    await router.replace({ path: '/profile', query: { view: 'account' } })
  } catch (error) {
    if (active && userStore.token === requestToken) {
      passwordFeedback.value = {
        type: 'error',
        message: getErrorMessage(error, hasPassword.value ? '密码修改失败，请重试。' : '密码设置失败，请重试。')
      }
    }
  } finally {
    passwordSubmitting.value = false
  }
}

function startEmailCooldown(seconds: number) {
  window.clearInterval(emailCooldownTimer)
  emailCodeCooldown.value = Math.max(1, seconds)
  emailCooldownTimer = window.setInterval(() => {
    if (emailCodeCooldown.value <= 1) {
      emailCodeCooldown.value = 0
      window.clearInterval(emailCooldownTimer)
      emailCooldownTimer = undefined
      return
    }
    emailCodeCooldown.value -= 1
  }, 1000)
}

async function sendEmailVerifyCode() {
  if (busy.value || emailCodeCooldown.value > 0) return
  emailVerifyFeedback.value = null
  if (!validateField('email')) {
    emailInputRef.value?.focus()
    return
  }
  const targetEmail = emailDraft.value.trim()
  if (savedForm.email && targetEmail.toLowerCase() === savedForm.email.toLowerCase()) {
    fieldErrors.email = '新邮箱不能与当前已绑定邮箱相同'
    emailInputRef.value?.focus()
    return
  }
  emailCodeSending.value = true
  try {
    const response = await sendBindEmailCodeApi({ email: targetEmail })
    const data = response.data.data as EmailCodeSendResult | undefined
    startEmailCooldown(data?.cooldownSeconds || 60)
    const minutes = Math.max(1, Math.round((data?.expireSeconds || 300) / 60))
    emailVerifyFeedback.value = {
      type: 'success',
      message: `验证码已发送至 ${data?.maskedEmail || targetEmail}，${minutes} 分钟内有效。`
    }
  } catch (error) {
    emailVerifyFeedback.value = { type: 'error', message: getErrorMessage(error, '验证码发送失败，请稍后重试。') }
  } finally {
    emailCodeSending.value = false
  }
}

async function verifyAndBindEmail() {
  if (busy.value || !validateField('email')) return
  const code = emailVerifyCode.value.trim()
  if (!/^\d{6}$/.test(code)) {
    emailVerifyFeedback.value = { type: 'error', message: '请输入 6 位数字验证码。' }
    return
  }
  emailVerifying.value = true
  emailVerifyFeedback.value = null
  const requestToken = userStore.token
  try {
    const response = await verifyBindEmailApi({ email: emailDraft.value.trim(), code })
    if (!requestToken || userStore.token !== requestToken) return
    const profile = response.data.data as UserProfile | undefined
    if (!profile) throw new Error('未能完成邮箱绑定。')
    updateSavedProfile(profile)
    emailDraft.value = ''
    emailVerifyCode.value = ''
    ElMessage.success('邮箱绑定成功')
    await router.replace({ path: '/profile', query: { view: 'account' } })
  } catch (error) {
    emailVerifyFeedback.value = { type: 'error', message: getErrorMessage(error, '邮箱验证失败，请检查验证码。') }
  } finally {
    emailVerifying.value = false
  }
}

watch(activeView, (next) => {
  if (next === 'email') {
    emailDraft.value = ''
    emailVerifyCode.value = ''
    fieldErrors.email = ''
    emailVerifyFeedback.value = null
  } else if (next === 'password') {
    resetPasswordForm()
  }
})

watch(avatarSrc, () => {
  avatarLoadFailed.value = false
})

const oauthBindings = ref<UserOAuthBindingItem[]>([
  { provider: 'GOOGLE', label: 'Google', configured: false, bound: false },
  { provider: 'GITHUB', label: 'GitHub', configured: false, bound: false }
])
const oauthActionProvider = ref<'GOOGLE' | 'GITHUB' | null>(null)

async function loadOAuthBindings() {
  try {
    const res = await getUserOAuthBindingsApi()
    if (Array.isArray(res.data?.data) && res.data.data.length) {
      oauthBindings.value = res.data.data
    }
  } catch {
    /* 忽略加载失败，保留默认展示 */
  }
}

async function handleBindOAuth(provider: 'GOOGLE' | 'GITHUB') {
  if (oauthActionProvider.value) return
  oauthActionProvider.value = provider
  try {
    const res = await getOAuthAuthorizeUrlApi(provider, {
      mode: 'bind',
      redirect: '/profile?view=account'
    })
    const url = res.data?.data?.authorizeUrl
    if (!url) throw new Error('未能生成授权地址')
    window.location.assign(url)
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '暂时无法发起第三方绑定'))
    oauthActionProvider.value = null
  }
}

async function handleUnbindOAuth(item: UserOAuthBindingItem) {
  if (oauthActionProvider.value) return
  oauthActionProvider.value = item.provider
  try {
    await unbindUserOAuthApi(item.provider)
    ElMessage.success(`已解除 ${item.label} 绑定`)
    await loadOAuthBindings()
  } catch (error) {
    ElMessage.error(getErrorMessage(error, '解除绑定失败'))
  } finally {
    oauthActionProvider.value = null
  }
}

onMounted(() => {
  void loadProfile()
  void loadOAuthBindings()
})

onUnmounted(() => {
  active = false
  window.clearInterval(emailCooldownTimer)
  window.clearInterval(passwordCooldownTimer)
})
</script>

<style scoped>
.profile-page--narrow {
  max-width: 720px;
}

.profile-label-detail {
  margin-left: 8px;
  color: var(--muted);
  font-size: 12px;
  font-weight: 400;
}

.profile-container {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.profile-card {
  padding: 22px 24px;
  border: 1px solid var(--line);
  border-radius: 16px;
  background: var(--panel);
  box-shadow: var(--shadow-sm);
}

.profile-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-height: 280px;
  gap: 12px;
  color: var(--muted);
  text-align: center;
}

.profile-state h2 {
  margin: 0;
  color: var(--text);
  font-size: 18px;
  font-weight: 600;
}

.profile-state p {
  margin: 0 0 8px;
  overflow-wrap: anywhere;
}

.profile-avatar-row {
  display: flex;
  align-items: center;
  gap: 20px;
}

.profile-avatar {
  display: grid;
  place-items: center;
  flex: 0 0 76px;
  width: 76px;
  height: 76px;
  border: 1px solid var(--line);
  border-radius: 50%;
  background: var(--brand-soft);
  color: var(--brand);
  font-size: 28px;
  font-weight: 600;
  overflow: hidden;
}

.profile-avatar img {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.profile-avatar-content {
  min-width: 0;
}

.profile-avatar-content h2 {
  margin: 0;
  color: var(--text);
  font-size: 16px;
  font-weight: 600;
}

.profile-avatar-content > p {
  margin: 4px 0 12px;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.6;
}

.profile-section-title {
  margin: 0 0 18px;
  color: var(--text);
  font-size: 16px;
  font-weight: 600;
}

.profile-section-desc {
  margin: 0 0 20px;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.7;
}

.profile-current-email {
  margin: 0 0 18px;
  padding: 10px 14px;
  border-radius: 10px;
  background: var(--bg);
  color: var(--text-secondary);
  font-size: 13.5px;
}

.profile-current-email strong {
  color: var(--text);
}

.profile-card fieldset {
  display: flex;
  flex-direction: column;
  min-width: 0;
  margin: 0;
  padding: 0;
  border: 0;
}

.profile-field {
  margin-bottom: 18px;
}

.profile-field--last {
  margin-bottom: 0;
}

.profile-field label {
  display: block;
  margin-bottom: 8px;
  color: var(--text);
  font-size: 14px;
  font-weight: 500;
}

.profile-field input {
  box-sizing: border-box;
  width: 100%;
  min-height: 42px;
  padding: 8px 12px;
  border: 1px solid var(--el-border-color);
  border-radius: 10px;
  background: var(--panel);
  color: var(--text);
  font: inherit;
  font-size: 14px;
  line-height: 1.5;
  transition:
    border-color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease;
}

.profile-field input:hover:not(:disabled):not(:read-only) {
  border-color: var(--muted);
}

.profile-field input:focus {
  outline: none;
  box-shadow: 0 0 0 3px var(--brand-soft);
  border-color: var(--brand);
}

.profile-field input[readonly] {
  background: var(--bg-secondary);
  color: var(--text-secondary);
}

.profile-field input:disabled {
  cursor: wait;
  color: var(--muted);
  background: var(--bg-secondary);
}

.profile-field input[aria-invalid='true'] {
  border-color: var(--red);
}

.profile-inline-row,
.profile-email-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.profile-inline-row input,
.profile-email-row input {
  flex: 1;
  min-width: 0;
}

.profile-inline-save {
  flex: 0 0 auto;
  height: 42px;
  padding-inline: 18px;
}

.profile-code-btn {
  flex: 0 0 auto;
  min-width: 112px;
  height: 42px;
}

.profile-field-error {
  margin: 6px 0 0;
  color: var(--red);
  font-size: 13px;
  line-height: 1.6;
}

.profile-feedback {
  margin: 10px 0 0;
  color: var(--brand);
  font-size: 13px;
  line-height: 1.6;
  overflow-wrap: anywhere;
}

.profile-feedback--error {
  color: var(--red);
}

.profile-nav-list {
  display: flex;
  flex-direction: column;
  margin: 0 -10px;
}

.profile-nav-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  min-height: 52px;
  padding: 10px;
  border-radius: 10px;
  color: var(--text);
  text-decoration: none;
  transition: background-color var(--duration-fast) ease;
}

.profile-nav-item + .profile-nav-item {
  border-top: 1px solid var(--line);
  border-top-left-radius: 0;
  border-top-right-radius: 0;
}

.profile-nav-item:hover {
  background: var(--panel-hover);
}

.profile-nav-item__label {
  font-size: 14.5px;
  font-weight: 500;
}

.profile-nav-item__value {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  color: var(--muted);
  font-size: 13.5px;
}

.profile-nav-item__text {
  overflow: hidden;
  color: var(--text-secondary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.profile-nav-item__placeholder {
  color: var(--muted);
}

.profile-oauth-desc {
  margin: 4px 0 14px;
  color: var(--muted);
  font-size: 13px;
}

.profile-oauth-list {
  display: flex;
  flex-direction: column;
  margin: 0;
  padding: 0;
  list-style: none;
}

.profile-oauth-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 14px 0;
  border-top: 1px solid var(--line-subtle);
}

.profile-oauth-item:first-child {
  border-top: 0;
  padding-top: 4px;
}

.profile-oauth-item:last-child {
  padding-bottom: 0;
}

.profile-oauth-item__left {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}

.profile-oauth-icon {
  display: grid;
  place-items: center;
  flex: 0 0 38px;
  width: 38px;
  height: 38px;
  border: 1px solid var(--line);
  border-radius: 11px;
  background: var(--bg);
  color: var(--text);
}

.profile-oauth-meta {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.profile-oauth-meta strong {
  color: var(--text);
  font-size: 14.5px;
  font-weight: 600;
}

.profile-oauth-bound-text {
  margin-top: 2px;
  color: var(--green);
  font-size: 12.5px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.profile-oauth-unbound-text {
  margin-top: 2px;
  color: var(--muted);
  font-size: 12.5px;
}

.profile-oauth-btn {
  height: 34px;
  padding: 0 14px;
  border-radius: 999px;
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  white-space: nowrap;
  cursor: pointer;
  transition: background-color 0.15s ease, border-color 0.15s ease, color 0.15s ease;
}

.profile-oauth-btn--bind {
  border: 1px solid color-mix(in srgb, #1677ff 45%, var(--line));
  background: var(--nav-active-soft, #eef5ff);
  color: #1677ff;
}

.profile-oauth-btn--bind:hover:not(:disabled) {
  background: #1677ff;
  border-color: #1677ff;
  color: #ffffff;
}

.profile-oauth-btn--unbind {
  border: 1px solid var(--line-strong);
  background: var(--panel);
  color: var(--text-secondary);
}

.profile-oauth-btn--unbind:hover:not(:disabled) {
  border-color: var(--red);
  background: var(--red-soft);
  color: var(--red);
}

.profile-oauth-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.profile-subpage-actions {
  display: flex;
  justify-content: flex-end;
  margin-top: 8px;
}

.profile-subpage-actions :deep(.el-button) {
  min-width: 120px;
  height: 42px;
}

@media (max-width: 760px) {
  .profile-card {
    padding: 18px 16px;
    border-radius: 14px;
  }
  .profile-avatar {
    width: 64px;
    height: 64px;
    flex-basis: 64px;
    font-size: 24px;
  }
  .profile-subpage-actions :deep(.el-button) {
    width: 100%;
  }
}
</style>
