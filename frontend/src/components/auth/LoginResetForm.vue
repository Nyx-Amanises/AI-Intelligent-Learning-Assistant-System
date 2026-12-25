<template>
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
      <button type="button" class="google-text-btn" :disabled="submitting" @click="emit('back-to-login')">
        返回登录
      </button>
      <button type="submit" class="google-primary-btn" :disabled="submitting">
        {{ submitting ? '正在重置…' : '确认重置密码' }}
      </button>
    </div>
  </form>
</template>

<script setup lang="ts">
import { nextTick, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  resetPasswordApi,
  sendPasswordResetCodeApi,
  type EmailCodeSendResult
} from '@/api/modules/auth'
import AppIcon from '@/components/AppIcon.vue'
import { getErrorMessage } from '@/utils/errorMessage'

type ResetField = 'account' | 'code' | 'newPassword' | 'confirmPassword'

const props = defineProps<{
  initialAccount?: string
  submitting: boolean
}>()

const emit = defineEmits<{
  'update:submitting': [value: boolean]
  error: [message: string]
  success: [accountUsed: string]
  'back-to-login': []
}>()

const resetAccountInput = ref<HTMLInputElement | null>(null)
const sendingResetCode = ref(false)
const resetCooldown = ref(0)
const resetCodeSentTip = ref('')
const passwordVisible = ref(false)
const confirmPasswordVisible = ref(false)
let resetCooldownTimer: number | undefined

const resetForm = reactive({
  account: props.initialAccount?.trim() || '',
  code: '',
  newPassword: '',
  confirmPassword: ''
})
const resetErrors = reactive<Record<ResetField, string>>({
  account: '',
  code: '',
  newPassword: '',
  confirmPassword: ''
})

watch(
  () => props.initialAccount,
  (next) => {
    if (next && next.trim() && !resetForm.account.trim()) {
      resetForm.account = next.trim()
    }
  }
)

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

const validateResetField = (field: ResetField) => {
  let message = ''
  const value = resetForm[field].trim()
  if (field === 'account') {
    if (!value) message = '请输入用户名或绑定邮箱。'
  } else if (field === 'code') {
    if (!/^\d{6}$/.test(value)) message = '请输入 6 位数字验证码。'
  } else if (field === 'newPassword') {
    if (!resetForm.newPassword) message = '请输入新密码。'
    else if (resetForm.newPassword.length < 8 || resetForm.newPassword.length > 20)
      message = '新密码需要 8–20 个字符。'
    else if (!/[A-Za-z]/.test(resetForm.newPassword) || !/[0-9]/.test(resetForm.newPassword))
      message = '新密码需同时包含字母和数字。'
  } else if (field === 'confirmPassword') {
    if (!resetForm.confirmPassword) message = '请再次输入新密码。'
    else if (resetForm.confirmPassword !== resetForm.newPassword) message = '两次输入的新密码不一致。'
  }
  resetErrors[field] = message
  return !message
}

const sendResetCode = async () => {
  if (sendingResetCode.value || resetCooldown.value > 0) return
  emit('error', '')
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
    emit('error', getErrorMessage(error, '发送验证码失败，请稍后重试。'))
  } finally {
    sendingResetCode.value = false
  }
}

const submitReset = async () => {
  if (props.submitting) return
  emit('error', '')
  const fields: ResetField[] = ['account', 'code', 'newPassword', 'confirmPassword']
  const invalidFields = fields.filter((field) => !validateResetField(field))
  if (invalidFields.length) {
    await nextTick()
    document.getElementById('reset-' + invalidFields[0])?.focus()
    return
  }
  emit('update:submitting', true)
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
    ElMessage.success('密码重置成功')
    emit('success', accountUsed)
  } catch (error) {
    emit('error', getErrorMessage(error, '重置密码失败，请稍后重试。'))
  } finally {
    emit('update:submitting', false)
  }
}

const focusAccount = () => {
  resetAccountInput.value?.focus()
}

const clearErrors = () => {
  for (const field of Object.keys(resetErrors) as ResetField[]) {
    resetErrors[field] = ''
  }
}

defineExpose({
  focusAccount,
  clearErrors
})
</script>
