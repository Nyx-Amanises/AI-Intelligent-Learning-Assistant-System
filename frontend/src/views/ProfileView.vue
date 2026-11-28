<template>
  <section
    class="learning-page profile-page"
    :aria-labelledby="showPreferences ? undefined : 'profile-title'"
    :aria-label="showPreferences ? '学习偏好' : undefined"
  >
    <MobileLearningPreferences v-if="showPreferences" />
    <header v-show="!showPreferences" class="page-header">
      <div class="profile-account-heading">
        <RouterLink to="/profile" class="profile-account-back" aria-label="返回学习偏好">
          <AppIcon name="arrow-left" :size="22" />
        </RouterLink>
        <div>
          <h1 id="profile-title" class="page-title">个人信息</h1>
          <p class="page-desc">管理你的头像、昵称、联系邮箱和登录密码。</p>
        </div>
      </div>
    </header>

    <div v-show="!showPreferences" class="page-card profile-card">
      <div v-if="loading" class="profile-state" role="status" aria-live="polite">
        <AppIcon name="user" :size="28" />
        <p>正在加载个人信息…</p>
      </div>
      <div v-else-if="loadError" class="profile-state" role="alert">
        <AppIcon name="user" :size="28" />
        <h2>个人信息暂时无法加载</h2>
        <p>{{ loadError }}</p>
        <el-button native-type="button" @click="loadProfile">重新加载</el-button>
      </div>
      <template v-else-if="loaded">
        <section class="profile-avatar-row" aria-labelledby="profile-avatar-title" :aria-busy="avatarUploading">
          <div class="profile-avatar" aria-hidden="true">
            <img
              v-if="avatarSrc && !avatarLoadFailed"
              :src="avatarSrc"
              alt=""
              width="88"
              height="88"
              @error="avatarLoadFailed = true"
            />
            <span v-else>{{ avatarText }}</span>
          </div>
          <div class="profile-avatar-content">
            <h2 id="profile-avatar-title">头像</h2>
            <p id="profile-avatar-help">支持 JPG、PNG、WebP、GIF，图片不超过 5 MB。</p>
            <el-button
              native-type="button"
              :loading="avatarUploading"
              :disabled="busy"
              aria-describedby="profile-avatar-help"
              @click="avatarInputRef?.click()"
            >
              <AppIcon v-if="!avatarUploading" name="camera" :size="17" />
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

        <div class="profile-forms">
          <form class="profile-form" novalidate :aria-busy="submitting" @submit.prevent="saveProfile">
            <h2 class="profile-section-title">基本资料</h2>
            <fieldset :disabled="busy">
              <legend class="visually-hidden">账号与个人信息</legend>
              <div class="profile-field">
                <label for="profile-username">账号<span class="profile-label-detail">不可修改</span></label>
                <input
                  id="profile-username"
                  :value="userStore.profile?.username || ''"
                  type="text"
                  readonly
                  autocomplete="username"
                  aria-describedby="profile-username-help"
                />
                <p id="profile-username-help" class="profile-field-help">用于登录的账号。</p>
              </div>
              <div class="profile-field">
                <label for="profile-nickname">昵称<span class="profile-label-detail">必填</span></label>
                <input
                  id="profile-nickname"
                  ref="nicknameInputRef"
                  v-model="form.nickname"
                  type="text"
                  autocomplete="nickname"
                  maxlength="20"
                  required
                  :aria-invalid="Boolean(fieldErrors.nickname)"
                  :aria-describedby="'profile-nickname-help' + (fieldErrors.nickname ? ' profile-nickname-error' : '')"
                  @blur="validateField('nickname')"
                  @input="handleFieldInput('nickname')"
                />
                <p id="profile-nickname-help" class="profile-field-help">1–20 个字符。</p>
                <p v-if="fieldErrors.nickname" id="profile-nickname-error" class="profile-field-error" role="alert">
                  {{ fieldErrors.nickname }}
                </p>
              </div>
              <div class="profile-field profile-email-section">
                <div class="profile-field__header">
                  <label for="profile-email-bind"
                    >联系邮箱<span class="profile-label-detail">用于修改密码与找回密码</span></label
                  >
                  <span class="profile-email-badge" :class="{ 'is-bound': Boolean(savedForm.email) }">
                    {{ savedForm.email ? '已绑定' : '未绑定' }}
                  </span>
                </div>

                <!-- 已绑定且未处于更换模式：展示绑定邮箱 + 更换入口 -->
                <div v-if="savedForm.email && !emailEditing" class="profile-email-summary">
                  <span class="profile-email-summary__address" :title="savedForm.email">{{ savedForm.email }}</span>
                  <el-button native-type="button" size="small" :disabled="busy" @click="startEmailEdit">
                    更换邮箱
                  </el-button>
                </div>

                <!-- 未绑定或正在绑定/更换邮箱：输入新邮箱 -> 发送验证码 -> 验证并绑定 -->
                <div v-else class="profile-email-editor">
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
                      :aria-describedby="'profile-email-help' + (fieldErrors.email ? ' profile-email-error' : '')"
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
                  <div class="profile-email-verify-row">
                    <input
                      v-model="emailVerifyCode"
                      type="text"
                      inputmode="numeric"
                      maxlength="6"
                      placeholder="输入 6 位邮箱验证码"
                      aria-label="绑定邮箱验证码"
                    />
                    <el-button
                      type="primary"
                      native-type="button"
                      :loading="emailVerifying"
                      :disabled="busy || !emailDraft.trim() || !/^\d{6}$/.test(emailVerifyCode.trim())"
                      @click="verifyAndBindEmail"
                    >
                      验证并绑定
                    </el-button>
                    <el-button v-if="savedForm.email" native-type="button" :disabled="busy" @click="cancelEmailEdit">
                      取消
                    </el-button>
                  </div>
                </div>

                <p id="profile-email-help" class="profile-field-help">
                  {{
                    savedForm.email && !emailEditing
                      ? '修改登录密码或忘记密码时，将向该邮箱发送验证码。'
                      : '绑定或更换邮箱需先发送并核验 6 位邮箱验证码，验证成功后立即生效。'
                  }}
                </p>
                <p
                  v-if="emailVerifyFeedback"
                  class="profile-feedback"
                  :class="{ 'profile-feedback--error': emailVerifyFeedback.type === 'error' }"
                  :role="emailVerifyFeedback.type === 'error' ? 'alert' : 'status'"
                >
                  {{ emailVerifyFeedback.message }}
                </p>
                <p v-if="fieldErrors.email" id="profile-email-error" class="profile-field-error" role="alert">
                  {{ fieldErrors.email }}
                </p>
              </div>

              <p v-if="saveFeedback?.type === 'error'" class="profile-feedback profile-feedback--error" role="alert">
                {{ saveFeedback.message }} 请重试。
              </p>
              <div class="profile-form-actions">
                <p class="profile-save-status" role="status" aria-live="polite">
                  <AppIcon v-if="!dirty && !submitting" name="check" :size="16" />
                  {{
                    submitting
                      ? '正在保存…'
                      : saveFeedback?.type === 'success'
                        ? saveFeedback.message
                        : dirty
                          ? '有未保存的更改'
                          : '信息已保存'
                  }}
                </p>
                <div class="profile-form-buttons">
                  <el-button native-type="button" :disabled="!dirty || busy" @click="resetForm">撤销修改</el-button>
                  <el-button type="primary" native-type="submit" :loading="submitting" :disabled="!dirty || busy">{{
                    submitting ? '正在保存…' : '保存修改'
                  }}</el-button>
                </div>
              </div>
            </fieldset>
          </form>

          <form
            class="profile-form profile-password-form"
            novalidate
            :aria-busy="passwordSubmitting"
            @submit.prevent="submitPasswordChange"
          >
            <h2 class="profile-section-title">修改密码</h2>
            <p class="profile-section-desc">修改成功后，其他设备上的登录会失效，需要用新密码重新登录。</p>
            <fieldset :disabled="busy">
              <legend class="visually-hidden">修改登录密码</legend>
              <!-- 供浏览器密码管理器识别账号，不参与交互。 -->
              <input
                :value="userStore.profile?.username || ''"
                type="text"
                autocomplete="username"
                class="visually-hidden"
                tabindex="-1"
                aria-hidden="true"
                readonly
              />
              <div v-for="field in passwordFields" :key="field.name" class="profile-field">
                <label :for="field.id">{{ field.label }}</label>
                <input
                  :id="field.id"
                  v-model="passwordForm[field.name]"
                  type="password"
                  :autocomplete="field.autocomplete"
                  :maxlength="field.name === 'oldPassword' ? undefined : 64"
                  required
                  :aria-invalid="Boolean(passwordErrors[field.name])"
                  :aria-describedby="
                    [field.help ? field.id + '-help' : '', passwordErrors[field.name] ? field.id + '-error' : '']
                      .filter(Boolean)
                      .join(' ') || undefined
                  "
                  @blur="validatePasswordField(field.name)"
                  @input="handlePasswordInput(field.name)"
                />
                <p v-if="field.help" :id="field.id + '-help'" class="profile-field-help">{{ field.help }}</p>
                <p v-if="passwordErrors[field.name]" :id="field.id + '-error'" class="profile-field-error" role="alert">
                  {{ passwordErrors[field.name] }}
                </p>
              </div>

              <div class="profile-field">
                <label for="profile-password-email-code"
                  >邮箱验证码<span class="profile-label-detail">{{
                    savedForm.email ? `发送至 ${savedForm.email}` : '需先绑定邮箱'
                  }}</span></label
                >
                <div v-if="savedForm.email" class="profile-email-row">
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
                <p v-else class="profile-password-bind-tip" role="note">
                  修改密码需要先验证绑定邮箱，请先在左侧「联系邮箱」完成绑定。
                </p>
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
                v-if="passwordFeedback?.type === 'error'"
                class="profile-feedback profile-feedback--error"
                role="alert"
              >
                {{ passwordFeedback.message }}
              </p>
              <div class="profile-form-actions">
                <p class="profile-save-status" role="status" aria-live="polite">
                  <AppIcon v-if="passwordFeedback?.type === 'success'" name="check" :size="16" />
                  {{
                    passwordSubmitting
                      ? '正在修改…'
                      : passwordFeedback?.type === 'success'
                        ? passwordFeedback.message
                        : ''
                  }}
                </p>
                <div class="profile-form-buttons">
                  <el-button native-type="button" :disabled="!passwordDirty || busy" @click="resetPasswordForm"
                    >清空</el-button
                  >
                  <el-button
                    type="primary"
                    native-type="submit"
                    :loading="passwordSubmitting"
                    :disabled="!passwordDirty || !savedForm.email || busy"
                    >{{ passwordSubmitting ? '正在修改…' : '修改密码' }}</el-button
                  >
                </div>
              </div>
            </fieldset>
          </form>
        </div>
      </template>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import {
  changePasswordApi,
  getProfileApi,
  sendBindEmailCodeApi,
  sendChangePasswordCodeApi,
  updateProfileApi,
  uploadAvatarApi,
  verifyBindEmailApi,
  type EmailCodeSendResult
} from '@/api/modules/auth'
import AppIcon from '@/components/AppIcon.vue'
import MobileLearningPreferences from '@/components/mobile/MobileLearningPreferences.vue'
import { useUserStore, type UserProfile } from '@/stores/user'
import { resolveAvatarUrl } from '@/utils/avatar'
import { getErrorMessage } from '@/utils/errorMessage'

type FieldName = 'nickname' | 'email'
type PasswordFieldName = 'oldPassword' | 'newPassword' | 'confirmPassword'
type PasswordErrorFieldName = PasswordFieldName | 'emailCode'
type Feedback = { type: 'success' | 'error'; message: string }

const passwordFields: {
  name: PasswordFieldName
  id: string
  label: string
  autocomplete: string
  help?: string
}[] = [
  { name: 'oldPassword', id: 'profile-old-password', label: '原密码', autocomplete: 'current-password' },
  {
    name: 'newPassword',
    id: 'profile-new-password',
    label: '新密码',
    autocomplete: 'new-password',
    help: '8–20 个字符，需同时包含字母和数字。'
  },
  { name: 'confirmPassword', id: 'profile-confirm-password', label: '确认新密码', autocomplete: 'new-password' }
]

const userStore = useUserStore()
const route = useRoute()
const showPreferences = computed(() => route.query.view !== 'account')
const form = reactive({ nickname: '' })
const savedForm = reactive({ nickname: '', email: '' })
const emailDraft = ref('')
const emailEditing = ref(false)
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

function resetForm() {
  form.nickname = savedForm.nickname
  fieldErrors.nickname = ''
  saveFeedback.value = null
}

function startEmailEdit() {
  emailEditing.value = true
  emailDraft.value = ''
  emailVerifyCode.value = ''
  fieldErrors.email = ''
  emailVerifyFeedback.value = null
}

function cancelEmailEdit() {
  emailEditing.value = false
  emailDraft.value = ''
  emailVerifyCode.value = ''
  fieldErrors.email = ''
  emailVerifyFeedback.value = null
}

function handleEmailDraftInput() {
  emailVerifyFeedback.value = null
  if (fieldErrors.email) validateField('email')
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
    resetForm()
    emailEditing.value = !savedForm.email
    emailDraft.value = ''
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
    if (!profile) throw new Error('未能保存个人信息。')
    updateSavedProfile(profile)
    resetForm()
    saveFeedback.value = { type: 'success', message: '昵称已保存' }
  } catch (error) {
    if (active && userStore.token === requestToken) {
      saveFeedback.value = { type: 'error', message: getErrorMessage(error, '保存失败。') }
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
    message = oldPassword ? '' : '请输入原密码'
  } else if (field === 'newPassword') {
    if (!newPassword) message = '请输入新密码'
    else if (newPassword.length < 8 || newPassword.length > 20) message = '新密码需要 8–20 个字符'
    else if (!/[A-Za-z]/.test(newPassword) || !/[0-9]/.test(newPassword)) message = '新密码需同时包含字母和数字'
    else if (newPassword === oldPassword) message = '新密码不能与原密码相同'
  } else if (field === 'confirmPassword') {
    if (!confirmPassword) message = '请再次输入新密码'
    else if (confirmPassword !== newPassword) message = '两次输入的新密码不一致'
  } else {
    const trimmedCode = emailCode.trim()
    if (!trimmedCode) message = '请输入邮箱验证码'
    else if (!/^\d{6}$/.test(trimmedCode)) message = '请输入 6 位数字验证码'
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
  passwordCodeFeedback.value = null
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
  if (busy.value || !passwordDirty.value || !savedForm.email) return
  const allFields: { name: PasswordErrorFieldName; id: string }[] = [
    ...passwordFields.map((f) => ({ name: f.name, id: f.id })),
    { name: 'emailCode', id: 'profile-password-email-code' }
  ]
  const invalidField = allFields.find((field) => !validatePasswordField(field.name))
  if (invalidField) {
    document.getElementById(invalidField.id)?.focus()
    return
  }
  passwordSubmitting.value = true
  passwordFeedback.value = null
  const requestToken = userStore.token
  try {
    const response = await changePasswordApi({
      oldPassword: passwordForm.oldPassword,
      newPassword: passwordForm.newPassword,
      confirmPassword: passwordForm.confirmPassword,
      emailCode: passwordForm.emailCode.trim()
    })
    const token = response.data.data?.token as string | undefined
    if (!token) throw new Error('未能完成密码修改。')
    // 旧 token 已在服务端失效，换上新 token 才能继续使用当前页面。
    if (userStore.token === requestToken) userStore.setToken(token)
    resetPasswordForm()
    passwordFeedback.value = { type: 'success', message: '密码已修改，其他设备需要重新登录' }
  } catch (error) {
    if (active && userStore.token === requestToken) {
      passwordFeedback.value = { type: 'error', message: getErrorMessage(error, '密码修改失败，请重试。') }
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
    emailEditing.value = false
    emailVerifyFeedback.value = { type: 'success', message: '邮箱已通过验证并绑定成功。' }
  } catch (error) {
    emailVerifyFeedback.value = { type: 'error', message: getErrorMessage(error, '邮箱验证失败，请检查验证码。') }
  } finally {
    emailVerifying.value = false
  }
}

watch(avatarSrc, () => {
  avatarLoadFailed.value = false
})
onMounted(() => {
  void loadProfile()
})
onUnmounted(() => {
  active = false
  window.clearInterval(emailCooldownTimer)
  window.clearInterval(passwordCooldownTimer)
})
</script>

<style scoped>
.profile-account-back {
  display: none;
}
.profile-page {
  max-width: 980px;
}
.profile-card {
  padding: 24px;
}
.profile-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-height: 340px;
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
  align-items: flex-start;
  gap: 20px;
  padding-bottom: 24px;
  border-bottom: 1px solid var(--line);
}
.profile-avatar {
  display: grid;
  place-items: center;
  flex: 0 0 88px;
  width: 88px;
  height: 88px;
  border: 1px solid var(--line);
  border-radius: 50%;
  background: var(--brand-soft);
  color: var(--brand);
  font-size: 32px;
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
  margin: 5px 0 14px;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.7;
}
.profile-forms {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 28px;
  margin-top: 24px;
}
.profile-form {
  display: flex;
  flex-direction: column;
  min-width: 0;
}
.profile-section-title {
  margin: 0 0 22px;
  color: var(--text);
  font-size: 17px;
  font-weight: 600;
}
.profile-password-form {
  padding-left: 28px;
  border-left: 1px solid var(--line);
}
.profile-password-form .profile-section-title {
  margin-bottom: 6px;
}
.profile-section-desc {
  margin: 0 0 22px;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.7;
}
.profile-form fieldset {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
  margin: 0;
  padding: 0;
  border: 0;
}
.profile-field {
  margin-bottom: 22px;
}
.profile-field label {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin-bottom: 8px;
  color: var(--text);
  font-weight: 500;
}
.profile-label-detail {
  color: var(--muted);
  font-size: 12px;
  font-weight: 400;
}
.profile-field input {
  box-sizing: border-box;
  width: 100%;
  min-height: 40px;
  padding: 8px 12px;
  border: 1px solid var(--el-border-color);
  border-radius: var(--el-border-radius-base);
  background: var(--panel);
  color: var(--text);
  font: inherit;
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
.profile-field-help,
.profile-field-error {
  margin: 6px 0 0;
  font-size: 13px;
  line-height: 1.7;
}
.profile-field-help {
  color: var(--muted);
}
.profile-field-error {
  color: var(--red);
}
.profile-field__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 8px;
}
.profile-field__header label {
  margin-bottom: 0;
}
.profile-email-badge {
  flex: none;
  padding: 2px 9px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--muted);
  font-size: 11px;
  font-weight: 500;
}
.profile-email-badge.is-bound {
  background: var(--green-soft);
  color: var(--green);
}
.profile-email-summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  min-height: 44px;
  padding: 6px 12px;
  border: 1px solid var(--line-strong);
  border-radius: var(--el-border-radius-base);
  background: var(--bg);
}
.profile-email-summary__address {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--text);
  font-size: 14px;
}
.profile-email-editor {
  display: grid;
  gap: 8px;
}
.profile-email-row,
.profile-email-verify-row {
  display: flex;
  align-items: center;
  gap: 8px;
}
.profile-email-row input,
.profile-email-verify-row input {
  flex: 1;
  min-width: 0;
}
.profile-code-btn {
  flex: 0 0 auto;
  min-width: 108px;
}
.profile-password-bind-tip {
  margin: 0;
  padding: 10px 12px;
  border-radius: var(--el-border-radius-base);
  background: var(--accent-soft);
  color: var(--accent);
  font-size: 13px;
  line-height: 1.65;
}
.profile-feedback {
  margin: 14px 0 0;
  color: var(--brand);
  font-size: 13px;
  line-height: 1.7;
  overflow-wrap: anywhere;
}
.profile-avatar-content > .profile-feedback {
  margin-bottom: 0;
  color: var(--brand);
}
.profile-feedback--error,
.profile-avatar-content > .profile-feedback--error {
  color: var(--red);
}
.profile-form-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: auto;
  padding-top: 18px;
  border-top: 1px solid var(--line);
}
.profile-save-status {
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 0;
  color: var(--muted);
  font-size: 13px;
}
.profile-save-status .app-icon {
  flex-shrink: 0;
  color: var(--brand);
}
.profile-form-buttons {
  display: flex;
  align-items: center;
  flex-shrink: 0;
  gap: 8px;
}
.profile-form-buttons :deep(.el-button + .el-button) {
  margin-left: 0;
}
@media (min-width: 761px) {
  .profile-page {
    max-width: none;
  }
  .profile-account-heading {
    display: flex;
    align-items: center;
    gap: 10px;
  }
  .profile-account-heading .page-desc {
    display: none;
  }
  .profile-account-back {
    display: grid;
    place-items: center;
    width: 44px;
    height: 44px;
    border-radius: 50%;
    background: var(--panel);
    color: var(--text-secondary);
  }
  .profile-account-back:focus-visible {
    outline: 2px solid var(--brand);
    outline-offset: 3px;
  }
  .profile-card {
    padding: 0;
    border: 0;
    background: transparent;
    box-shadow: none;
  }
  .profile-avatar-row {
    align-items: center;
    padding: 24px;
    border: 0;
    border-radius: 16px;
    background: var(--panel);
  }
  .profile-forms {
    gap: 24px;
  }
  .profile-form {
    padding: 24px;
    border: 0;
    border-radius: 16px;
    background: var(--panel);
  }
  .profile-field input {
    min-height: 44px;
    border-radius: 9px;
  }
}
@media (max-width: 760px) {
  .profile-forms {
    grid-template-columns: minmax(0, 1fr);
    gap: 32px;
    margin-top: 32px;
  }
  .profile-password-form {
    padding: 32px 0 0;
    border-left: 0;
    border-top: 1px solid var(--line);
  }
  .profile-card {
    padding: 4px 0 0;
    border: 0;
    border-radius: 0;
    background: transparent;
  }
  .profile-avatar-row {
    gap: 20px;
    padding-bottom: 28px;
  }
  .profile-section-title {
    margin-bottom: 26px;
    font-size: 21px;
  }
  .profile-avatar-content h2 {
    font-size: 18px;
  }
  .profile-avatar-content > p {
    line-height: 1.8;
  }
  .profile-avatar {
    width: 72px;
    height: 72px;
    flex-basis: 72px;
    font-size: 28px;
  }
  .profile-field input {
    min-height: 48px;
    border-color: transparent;
    border-radius: 12px;
    background: var(--panel);
    font-size: 16px;
  }
  .profile-field input[readonly] {
    background: var(--bg-secondary);
  }
  .profile-field input[aria-invalid='true'] {
    border-color: var(--red);
  }
  .profile-field {
    margin-bottom: 26px;
  }
  .profile-field label {
    font-size: 14px;
  }
  .profile-form-actions {
    align-items: stretch;
    flex-direction: column;
    padding-top: 6px;
    border-top: 0;
  }
  .profile-form-buttons {
    width: 100%;
    gap: 12px;
  }
  .profile-form-buttons :deep(.el-button) {
    padding-inline: 14px;
  }
  .profile-form-buttons :deep(.el-button--primary) {
    flex: 1;
  }
  .profile-form-buttons :deep(.el-button:not(.el-button--primary)) {
    flex: 0 0 auto;
    border-color: transparent;
    background: transparent;
    color: var(--muted);
  }
}
@media (prefers-reduced-motion: reduce) {
  .profile-field input {
    transition: none;
  }
}
</style>
