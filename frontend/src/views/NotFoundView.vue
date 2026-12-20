<template>
  <section class="learning-page not-found-page" aria-labelledby="not-found-title">
    <div class="not-found-card surface">
      <p class="not-found-code" aria-hidden="true">404</p>
      <h1 id="not-found-title" class="not-found-title">页面不存在或已迁移</h1>
      <p class="not-found-desc">
        你访问的地址 <code>{{ route.fullPath }}</code> 当前无法找到，可以返回上一页或回到找资料继续学习。
      </p>
      <div class="not-found-actions">
        <el-button @click="goBack">返回上一页</el-button>
        <el-button type="primary" @click="goResources">前往找资料</el-button>
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import { useRoute, useRouter } from 'vue-router'

const route = useRoute()
const router = useRouter()

const goBack = () => {
  if (window.history.length > 1) {
    router.back()
  } else {
    void router.replace('/resources')
  }
}

const goResources = () => {
  void router.push('/resources')
}
</script>

<style scoped>
.not-found-page {
  display: grid;
  place-items: center;
  min-height: calc(100dvh - 200px);
  padding: 24px 0;
}

.not-found-card {
  width: min(460px, 100%);
  padding: 40px 28px;
  border: 1px solid var(--line);
  border-radius: 18px;
  background: var(--panel);
  text-align: center;
}

.not-found-code {
  margin: 0 0 8px;
  color: var(--nav-active, var(--brand));
  font-size: 52px;
  font-weight: 700;
  line-height: 1.05;
  letter-spacing: -0.03em;
}

.not-found-title {
  margin: 0 0 10px;
  color: var(--text);
  font-size: 20px;
  font-weight: 650;
}

.not-found-desc {
  margin: 0 0 24px;
  color: var(--muted);
  font-size: 14px;
  line-height: 1.75;
  overflow-wrap: anywhere;
}

.not-found-desc code {
  padding: 1px 6px;
  border-radius: 6px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 12.5px;
}

.not-found-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 10px;
}

.not-found-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}
</style>
