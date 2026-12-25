<template>
  <form class="auth-form" novalidate :aria-busy="submitting" @submit.prevent="submitForm">
    <div class="g-field" :class="{ 'is-invalid': errors.email }">
      <label :for="emailInputId">邮箱</label>
      <input
        :id="emailInputId"
        ref="emailInput"
        v-model="form.email"
        type="email"
        autocomplete="email"
        :placeholder="isRegister ? '请输入邮箱地址' : '请输入已注册或绑定的邮箱'"
        :disabled="submitting"
        :aria-invalid="Boolean(errors.email)"
        @blur="validateField('email')"
        @input="errors.email && validateField('email')"
      />
      <p v-if="errors.email" class="g-error" role="alert">{{ errors.email }}</p>
    </div>

    <div class="g-field" :class="{ 'is-invalid': errors.code }">
      <label :for="codeInputId">邮箱验证码</label>
      <div class="g-code-row">
        <input
          :id="codeInputId"
          v-model="form.code"
          type="text"
          inputmode="numeric"
          maxlength="6"
          autocomplete="one-time-code"
          placeholder="6 位数字验证码"
          :disabled="submitting"
          :aria-invalid="Boolean(errors.code)"
          @blur="validateField('code')"
          @input="errors.code && validateField('code')"
        />
        <button
          type="button"
          class="auth-code-btn"
          :disabled="sendingCode || cooldown > 0 || submitting"
          @click="sendCode"
        >
          {{ sendingCode ? '发送中…' : cooldown > 0 ? `${cooldown}s 后重发` : '获取验证码' }}
        </button>
      </div>
      <p v-if="codeSentTip" class="g-hint">{{ codeSentTip }}</p>
      <p v-if="errors.code" class="g-error" role="alert">{{ errors.code }}</p>
      <p v-else-if="isRegister" class="g-hint">
        验证通过后将自动生成账号并登录，后续可在个人中心查看账号与设置密码。
      </p>
    </div>

    <div class="google-form-footer">
      <button
        type="button"
        class="google-text-btn"
        :disabled="submitting"
        @click="emit('switch-mode', isRegister ? 'login' : 'register')"
      >
        <template v-if="isRegister">已有账号？直接登录</template>
        <template v-else>
          <span class="google-text-btn__desktop">创建账号</span>
          <span class="google-text-btn__mobile">还没有账号？<strong>立即注册</strong></span>
        </template>
      </button>
      <button type="submit" class="google-primary-btn" :disabled="submitting">
        {{ submitting ? (isRegister ? '注册中…' : '登录中…') : isRegister ? '验证并注册' : '登录' }}
      </button>
    </div>

    <OAuthButtons
      :disabled="submitting"
      :loading-provider="oauthLoading"
      @select="(provider) => emit('oauth', provider)"
    />
  </form>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'
import {
  loginByEmailApi,
  registerByEmailApi,
  sendEmailLoginCodeApi,
  sendEmailRegisterCodeApi,
  type EmailCodeSendResult
} from '@/api/modules/auth'
import { useUserStore } from '@/stores/user'
import { getErrorMessage } from '@/utils/errorMessage'
import OAuthButtons from './OAuthButtons.vue'

type EmailCodeField = 'email' | 'code'

const props = defineProps<{
  variant: 'login' | 'register'
  submitting: boolean
  oauthLoading: 'GOOGLE' | 'GITHUB' | null
  postLoginTarget: string
}>()

const emit = defineEmits<{
  'update:submitting': [value: boolean]
  error: [message: string]
  'clear-feedback': []
  'switch-mode': [mode: 'login' | 'register']
  oauth: [provider: 'GOOGLE' | 'GITHUB']
}>()

const router = useRouter()
const userStore = useUserStore()

const isRegister = computed(() => props.variant === 'register')
const idPrefix = computed(() => (isRegister.value ? 'email-reg' : 'email-login'))
const emailInputId = computed(() => `${idPrefix.value}-email`)
const codeInputId = computed(() => `${idPrefix.value}-code`)

const emailInput = ref<HTMLInputElement | null>(null)
const sendingCode = ref(false)
const cooldown = ref(0)
const codeSentTip = ref('')
let cooldownTimer: number | undefined

const form = reactive({ email: '', code: '' })
const errors = reactive<Record<EmailCodeField, string>>({
  email: '',
  code: ''
})

const startCooldown = (seconds: number) => {
  window.clearInterval(cooldownTimer)
  cooldown.value = Math.max(1, seconds)
  cooldownTimer = window.setInterval(() => {
    if (cooldown.value <= 1) {
      cooldown.value = 0
      window.clearInterval(cooldownTimer)
      cooldownTimer = undefined
      return
    }
    cooldown.value -= 1
  }, 1000)
}

onBeforeUnmount(() => {
  window.clearInterval(cooldownTimer)
})

const validateField = (field: EmailCodeField) => {
  let message = ''
  const value = form[field].trim()
  if (field === 'email') {
    if (!value) message = '请输入邮箱地址。'
    else if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value)) message = '请输入有效的邮箱地址。'
  } else if (field === 'code') {
    if (!/^\d{6}$/.test(value)) message = '请输入 6 位数字验证码。'
  }
  errors[field] = message
  return !message
}

const sendCode = async () => {
  if (sendingCode.value || cooldown.value > 0) return
  emit('error', '')
  if (!validateField('email')) {
    emailInput.value?.focus()
    return
  }
  sendingCode.value = true
  try {
    const email = form.email.trim()
    const res = isRegister.value
      ? await sendEmailRegisterCodeApi({ email })
      : await sendEmailLoginCodeApi({ email })
    const data = res.data?.data as EmailCodeSendResult | undefined
    const masked = data?.maskedEmail || email
    const minutes = Math.max(1, Math.round((data?.expireSeconds || 300) / 60))
    codeSentTip.value = `验证码已发送至 ${masked}，${minutes} 分钟内有效。`
    startCooldown(data?.cooldownSeconds || 60)
    ElMessage.success('验证码已发送，请查收邮件')
  } catch (error) {
    emit('error', getErrorMessage(error, '发送验证码失败，请稍后重试。'))
  } finally {
    sendingCode.value = false
  }
}

const submitForm = async () => {
  if (props.submitting) return
  emit('clear-feedback')
  const fields: EmailCodeField[] = ['email', 'code']
  const invalidFields = fields.filter((field) => !validateField(field))
  if (invalidFields.length) {
    await nextTick()
    document.getElementById(`${idPrefix.value}-${invalidFields[0]}`)?.focus()
    return
  }
  emit('update:submitting', true)
  try {
    const email = form.email.trim()
    const code = form.code.trim()
    const res = isRegister.value
      ? await registerByEmailApi({ email, code })
      : await loginByEmailApi({ email, code })
    const data = res.data.data
    userStore.setLogin(data.token, {
      id: data.userId,
      username: data.username,
      nickname: data.nickname,
      email,
      roleCode: data.roleCode,
      hasPassword: data.hasPassword ?? !isRegister.value
    })
    ElMessage.success(isRegister.value ? `注册成功，已自动为你分配账号 ${data.username}` : '欢迎回来')
    await router.replace(props.postLoginTarget)
  } catch (error) {
    emit(
      'error',
      getErrorMessage(error, isRegister.value ? '邮箱注册失败，请检查验证码。' : '邮箱验证码登录失败，请检查验证码。')
    )
  } finally {
    emit('update:submitting', false)
  }
}

const focusEmail = () => {
  emailInput.value?.focus()
}

const clearErrors = () => {
  errors.email = ''
  errors.code = ''
}

defineExpose({
  focusEmail,
  clearErrors
})
</script>
