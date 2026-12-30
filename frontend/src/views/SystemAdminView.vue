<template>
  <section class="learning-page system-admin" aria-labelledby="system-admin-title">
    <header class="system-admin__head">
      <div class="page-title-row">
        <PageBackButton />
        <div class="system-admin__title-group">
          <h1 id="system-admin-title" class="system-admin__title">{{ activeTabMeta.title }}</h1>
          <p class="system-admin__subtitle">{{ activeTabMeta.subtitle }}</p>
        </div>
      </div>

      <div v-if="userStore.isAdmin" class="segmented-pills" role="tablist" aria-label="系统管理切换">
        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'users'"
          :class="{ 'is-active': activeTab === 'users' }"
          @click="switchTab('users')"
        >
          用户管理
        </button>
        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'audit'"
          :class="{ 'is-active': activeTab === 'audit' }"
          @click="switchTab('audit')"
        >
          安全审计日志
        </button>
        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'health'"
          :class="{ 'is-active': activeTab === 'health' }"
          @click="switchTab('health')"
        >
          运行健康探针
        </button>
      </div>
    </header>

    <EmptyState
      v-if="!userStore.isAdmin"
      icon="lock"
      title="仅限管理员访问"
      description="注册用户治理与系统安全审计日志仅对系统管理员开放。"
    />

    <template v-else>
      <AdminUsersPanel v-if="activeTab === 'users'" />
      <SecurityAuditPanel v-else-if="activeTab === 'audit'" />
      <SystemHealthPanel v-else />
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import PageBackButton from '@/components/layout/PageBackButton.vue'
import EmptyState from '@/components/EmptyState.vue'
import AdminUsersPanel from '@/components/admin/AdminUsersPanel.vue'
import SecurityAuditPanel from '@/components/admin/SecurityAuditPanel.vue'
import SystemHealthPanel from '@/components/admin/SystemHealthPanel.vue'
import { useUserStore } from '@/stores/user'

type TabKey = 'users' | 'audit' | 'health'

const TAB_META: Record<TabKey, { title: string; subtitle: string }> = {
  users: {
    title: '用户管理',
    subtitle: '查看平台注册账号状态、启用或禁用异常用户，并支持即时吊销历史登录令牌'
  },
  audit: {
    title: '安全审计日志',
    subtitle: '追踪全站登录、锁定、接口限流、密码变更、AI 全局配置修改及账号治理操作记录'
  },
  health: {
    title: '运行健康探针',
    subtitle: '基于 Spring Boot Actuator 实时巡检 MySQL、Redis、Qdrant 向量库与 JVM 内存运行状态'
  }
}

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const resolveTab = (tab: unknown): TabKey =>
  tab === 'audit' ? 'audit' : tab === 'health' ? 'health' : 'users'

const activeTab = ref<TabKey>(resolveTab(route.query.tab))
const activeTabMeta = computed(() => TAB_META[activeTab.value])

watch(
  () => route.query.tab,
  (tab) => {
    activeTab.value = resolveTab(tab)
  }
)

const switchTab = (tab: TabKey) => {
  if (activeTab.value === tab) return
  activeTab.value = tab
  void router.replace({ path: '/admin/system', query: { tab } })
}
</script>

<style scoped>
.system-admin {
  max-width: var(--content-max-wide, 1600px);
}

.system-admin__head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px 20px;
  margin-bottom: 14px;
}

.system-admin__title {
  margin: 0;
  color: var(--text);
  font-size: 20px;
  font-weight: 700;
  line-height: 1.35;
}

.system-admin__subtitle {
  margin: 4px 0 0;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.5;
}

.segmented-pills {
  display: inline-flex;
  padding: 3px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--bg);
}

.segmented-pills button {
  height: 30px;
  padding: 0 14px;
  border: 0;
  border-radius: 7px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 13px;
  cursor: pointer;
}

.segmented-pills button.is-active {
  background: var(--panel);
  color: var(--text);
  font-weight: 600;
  box-shadow: var(--shadow-sm);
}
</style>
