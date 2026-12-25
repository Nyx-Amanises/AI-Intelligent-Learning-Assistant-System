<template>
  <form class="auth-form" novalidate :aria-busy="submitting" @submit.prevent="submit">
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
      <button type="button" class="auth-inline-link" :disabled="submitting" @click="emit('switch-mode', 'reset')">
        忘记密码？
      </button>
    </div>

    <div class="google-form-footer">
      <button
        type="button"
        class="google-text-btn"
        :disabled="submitting"
        @click="emit('switch-mode', isRegister ? 'login' : 'register')"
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

    <OAuthButtons
      :disabled="submitting"
      :loading-provider="oauthLoading"
      @select="(provider) => emit('oauth', provider)"
    />
  </form>
</template>

<script setup lang="ts">
import { computed, nextTick, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'
import { loginApi, registerApi } from '@/api/modules/auth'
import { useUserStore } from '@/stores/user'
import { APP_NAME } from '@/config/brand'
import AppIcon from '@/components/AppIcon.vue'
import { getErrorMessage } from '@/utils/errorMessage'
import OAuthButtons from './OAuthButtons.vue'

type AuthField = 'username' | 'password' | 'confirmPassword'

const props = defineProps<{
  isRegister: boolean
  submitting: boolean
  oauthLoading: 'GOOGLE' | 'GITHUB' | null
  postLoginTarget: string
}>()

const emit = defineEmits<{
  'update:submitting': [value: boolean]
  error: [message: string]
  notice: [message: string]
  'clear-feedback': []
  'switch-mode': [mode: 'login' | 'register' | 'reset']
  'registered-fallback': []
  oauth: [provider: 'GOOGLE' | 'GITHUB']
}>()

const router = useRouter()
const userStore = useUserStore()

const passwordVisible = ref(false)
const confirmPasswordVisible = ref(false)
const usernameInput = ref<HTMLInputElement | null>(null)
const passwordInput = ref<HTMLInputElement | null>(null)

const form = reactive({ username: '', password: '', confirmPassword: '' })
const errors = reactive<Record<AuthField, string>>({
  username: '',
  password: '',
  confirmPassword: ''
})

const passwordDescription = computed(() => (errors.password ? 'auth-password-error' : undefined))

const validateField = (field: AuthField) => {
  let message = ''
  const value = form[field].trim()
  if (field === 'username') {
    if (!value) message = props.isRegister ? '请输入账号。' : '请输入账号或邮箱。'
    else if (props.isRegister && (value.length < 4 || value.length > 20)) message = '账号需要 4–20 个字符。'
    else if (props.isRegister && /\s/.test(value)) message = '账号不能包含空格。'
    else if (props.isRegister && value.includes('@'))
      message = '账号不能包含 @，如需邮箱注册请切换至「邮箱验证码注册」。'
  } else if (field === 'password') {
    if (!value) message = '请输入密码。'
    else if (props.isRegister && (form.password.length < 8 || form.password.length > 20))
      message = '密码需要 8–20 个字符。'
    else if (props.isRegister && (!/[A-Za-z]/.test(form.password) || !/[0-9]/.test(form.password)))
      message = '密码需同时包含字母和数字。'
  } else if (field === 'confirmPassword' && props.isRegister) {
    if (!value) message = '请再次输入密码。'
    else if (form.confirmPassword !== form.password) message = '两次输入的密码不一致。'
  }
  errors[field] = message
  return !message
}

const submit = async () => {
  if (props.submitting) return
  emit('clear-feedback')
  const fields: AuthField[] = props.isRegister
    ? ['username', 'password', 'confirmPassword']
    : ['username', 'password']
  const invalidFields = fields.filter((field) => !validateField(field))
  if (invalidFields.length) {
    await nextTick()
    document.getElementById('auth-' + invalidFields[0])?.focus()
    return
  }
  emit('update:submitting', true)
  try {
    if (props.isRegister) {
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
        await router.replace(props.postLoginTarget)
        return
      } catch {
        form.password = ''
        form.confirmPassword = ''
        emit('registered-fallback')
        emit('notice', '账号已创建，请输入密码登录。')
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
    await router.replace(props.postLoginTarget)
  } catch (error) {
    emit(
      'error',
      getErrorMessage(error, props.isRegister ? '注册失败，请检查填写信息。' : '登录失败，请检查账号或密码。')
    )
  } finally {
    emit('update:submitting', false)
  }
}

const focusUsername = () => {
  usernameInput.value?.focus()
}

const clearErrors = () => {
  for (const field of Object.keys(errors) as AuthField[]) {
    errors[field] = ''
  }
}

const resetPasswords = () => {
  passwordVisible.value = false
  confirmPasswordVisible.value = false
  form.password = ''
  form.confirmPassword = ''
}

const getUsername = () => form.username.trim()
const setUsername = (username: string) => {
  form.username = username
}

defineExpose({
  focusUsername,
  clearErrors,
  resetPasswords,
  getUsername,
  setUsername
})
</script>
