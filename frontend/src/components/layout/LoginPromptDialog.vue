<template>
  <el-dialog
    v-model="state.visible"
    width="min(420px, calc(100vw - 32px))"
    align-center
    append-to-body
    class="login-prompt-dialog"
    :show-close="false"
  >
    <div class="login-prompt">
      <div class="login-prompt__icon" aria-hidden="true">
        <AppIcon name="book-open" :size="24" />
      </div>
      <h2 class="login-prompt__title">{{ state.title }}</h2>
      <p class="login-prompt__desc">{{ state.description }}</p>
      <div class="login-prompt__actions">
        <button type="button" class="login-prompt__btn login-prompt__btn--ghost" @click="closeLoginPrompt">
          先逛逛
        </button>
        <button type="button" class="login-prompt__btn login-prompt__btn--primary" @click="goLogin">
          去登录
        </button>
      </div>
    </div>
  </el-dialog>
</template>

<script setup lang="ts">
import { useRouter } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import { useLoginPrompt } from '@/composables/useLoginPrompt'

const router = useRouter()
const { state, closeLoginPrompt } = useLoginPrompt()

function goLogin() {
  const redirect = state.redirect && !state.redirect.startsWith('/login') ? state.redirect : '/resources'
  closeLoginPrompt()
  void router.push({
    path: '/login',
    query: redirect && redirect !== '/resources' ? { redirect } : undefined
  })
}
</script>

<style scoped>
.login-prompt {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 8px 6px 4px;
  text-align: center;
}

.login-prompt__icon {
  display: grid;
  place-items: center;
  width: 52px;
  height: 52px;
  border-radius: 16px;
  background: var(--nav-active-soft, #eef5ff);
  color: var(--nav-active, #1677ff);
}

.login-prompt__title {
  margin: 16px 0 0;
  color: var(--text);
  font-size: 18px;
  font-weight: 700;
}

.login-prompt__desc {
  margin: 8px 0 0;
  color: var(--muted);
  font-size: 13.5px;
  line-height: 1.65;
}

.login-prompt__actions {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
  width: 100%;
  margin-top: 22px;
}

.login-prompt__btn {
  height: 40px;
  border-radius: 999px;
  font: inherit;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) ease,
    border-color var(--duration-fast) ease,
    transform var(--duration-fast) ease;
}

.login-prompt__btn:active {
  transform: scale(0.97);
}

.login-prompt__btn--ghost {
  border: 1px solid var(--line-strong);
  background: var(--panel);
  color: var(--text);
}

.login-prompt__btn--ghost:hover {
  background: var(--bg-secondary);
}

.login-prompt__btn--primary {
  border: 0;
  background: #1677ff;
  color: #ffffff;
}

.login-prompt__btn--primary:hover {
  background: #0958d9;
}
</style>
