<template>
  <main class="oauth-callback-page">
    <div class="oauth-card">
      <div class="oauth-spinner" v-if="!errorMessage" aria-hidden="true" />
      <AppIcon v-else name="alert" :size="28" class="oauth-error-icon" />
      <h1>{{ errorMessage ? '授权未完成' : '正在完成授权…' }}</h1>
      <p>{{ errorMessage || '正在同步你的账号信息，即将自动跳转。' }}</p>
      <div v-if="errorMessage" class="oauth-actions">
        <button type="button" class="oauth-btn" @click="goBack">返回继续</button>
      </div>
    </div>
  </main>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getProfileApi } from '@/api/modules/auth'
import AppIcon from '@/components/AppIcon.vue'
import { useUserStore } from '@/stores/user'

const router = useRouter()
const userStore = useUserStore()
const errorMessage = ref('')
const fallbackTarget = ref('/resources')

const parseFragment = () => {
  const hash = window.location.hash.replace(/^#/, '')
  const params = new URLSearchParams(hash)
  const search = new URLSearchParams(window.location.search)
  const get = (key: string) => params.get(key) || search.get(key) || ''
  return {
    mode: get('mode') || 'login',
    provider: get('provider'),
    token: get('token'),
    redirect: get('redirect'),
    error: get('error')
  }
}

const sanitizeTarget = (raw: string, fallback: string) => {
  if (!raw || !raw.startsWith('/') || raw.startsWith('//') || raw.startsWith('/login')) return fallback
  return raw
}

function goBack() {
  void router.replace(fallbackTarget.value)
}

onMounted(async () => {
  const { mode, provider, token, redirect, error } = parseFragment()
  const providerLabel = provider === 'GITHUB' ? 'GitHub' : provider === 'GOOGLE' ? 'Google' : '第三方账号'
  fallbackTarget.value = sanitizeTarget(redirect, mode === 'bind' ? '/profile?view=account' : '/login')

  // 立即清理地址栏中的 token hash，避免留在历史记录或被截屏泄露。
  if (window.location.hash) {
    window.history.replaceState(null, '', window.location.pathname)
  }

  if (error) {
    errorMessage.value = error
    return
  }

  if (mode === 'bind') {
    ElMessage.success(`${providerLabel} 账号绑定成功`)
    void router.replace(sanitizeTarget(redirect, '/profile?view=account'))
    return
  }

  if (!token) {
    errorMessage.value = '未获取到登录令牌，请重新发起登录。'
    return
  }

  // 新令牌对应的用户资料尚未返回，期间不能沿用上一账号的草稿归属。
  userStore.setLogin(token, null)
  try {
    const profileRes = await getProfileApi()
    if (userStore.token !== token) return
    userStore.setLogin(token, profileRes.data.data || null)
    ElMessage.success(`已通过 ${providerLabel} 登录`)
    void router.replace(sanitizeTarget(redirect, '/resources'))
  } catch {
    if (userStore.token && userStore.token !== token) return
    userStore.logout()
    errorMessage.value = '账号信息同步失败，请重新登录。'
  }
})
</script>

<style scoped>
.oauth-callback-page {
  display: grid;
  place-items: center;
  min-height: 100dvh;
  padding: 24px;
  background: var(--bg);
}

.oauth-card {
  display: flex;
  flex-direction: column;
  align-items: center;
  width: min(400px, 100%);
  padding: 36px 28px;
  border: 1px solid var(--line);
  border-radius: 22px;
  background: var(--panel);
  box-shadow: var(--shadow-md);
  text-align: center;
}

.oauth-spinner {
  width: 32px;
  height: 32px;
  border: 3px solid var(--line);
  border-top-color: #1677ff;
  border-radius: 50%;
  animation: oauth-spin 0.8s linear infinite;
}

.oauth-error-icon {
  color: var(--red);
}

.oauth-card h1 {
  margin: 18px 0 0;
  color: var(--text);
  font-size: 18px;
  font-weight: 700;
}

.oauth-card p {
  margin: 8px 0 0;
  color: var(--muted);
  font-size: 13.5px;
  line-height: 1.6;
}

.oauth-actions {
  margin-top: 22px;
}

.oauth-btn {
  height: 38px;
  padding: 0 22px;
  border: 0;
  border-radius: 999px;
  background: #1677ff;
  color: #ffffff;
  font: inherit;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
}

@keyframes oauth-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>
