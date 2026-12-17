<template>
  <section class="learning-page ai-console" aria-labelledby="ai-settings-title">
    <header class="page-header ai-console__header">
      <div class="page-title-row">
        <PageBackButton />
        <div>
          <h1 id="ai-settings-title" class="page-title">AI 配置与用量分析</h1>
          <p class="page-desc">管理员统一维护上游模型密钥档案，并实时监控全站真实 AI 调用与 Token 消耗。</p>
        </div>
      </div>

      <nav v-if="userStore.isAdmin" class="ai-console__tabs" role="tablist" aria-label="AI 配置分区">
        <button
          v-for="tab in TABS"
          :key="tab.key"
          type="button"
          role="tab"
          :aria-selected="activeTab === tab.key"
          :class="{ 'is-active': activeTab === tab.key }"
          @click="activeTab = tab.key"
        >
          {{ tab.label }}
        </button>
      </nav>
    </header>

    <EmptyState
      v-if="!userStore.isAdmin"
      icon="lock"
      title="仅限管理员访问"
      description="模型密钥管理与全站 AI 用量监控仅对系统管理员开放。"
    />

    <template v-else>
      <AiUsageDashboard v-if="activeTab === 'usage'" />
      <AiProfilesPanel v-else-if="activeTab === 'profiles'" />
      <AiUsageLogsPanel v-else />
    </template>
  </section>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import EmptyState from '@/components/EmptyState.vue'
import PageBackButton from '@/components/layout/PageBackButton.vue'
import AiProfilesPanel from '@/components/ai/AiProfilesPanel.vue'
import AiUsageDashboard from '@/components/ai/AiUsageDashboard.vue'
import AiUsageLogsPanel from '@/components/ai/AiUsageLogsPanel.vue'
import { useUserStore } from '@/stores/user'

type TabKey = 'usage' | 'profiles' | 'logs'

const TABS: { key: TabKey; label: string }[] = [
  { key: 'usage', label: '模型调用分析' },
  { key: 'profiles', label: '密钥与模型配置' },
  { key: 'logs', label: '使用日志' }
]

const route = useRoute()
const userStore = useUserStore()

const resolveInitialTab = (): TabKey => {
  if (route.hash === '#vector-model' || route.query.tab === 'profiles') return 'profiles'
  if (route.query.tab === 'logs') return 'logs'
  return 'usage'
}

const activeTab = ref<TabKey>(resolveInitialTab())

watch(
  () => [route.hash, route.query.tab] as const,
  ([hash, tab]) => {
    if (hash === '#vector-model' || tab === 'profiles') activeTab.value = 'profiles'
    else if (tab === 'logs') activeTab.value = 'logs'
    else if (tab === 'usage') activeTab.value = 'usage'
  }
)
</script>

<style scoped>
.ai-console {
  max-width: var(--content-max-wide, 1600px);
}

.ai-console__header {
  align-items: center;
  margin-bottom: 20px;
}

.ai-console__tabs {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--panel);
  box-shadow: var(--shadow-sm);
}

.ai-console__tabs button {
  height: 36px;
  padding: 0 16px;
  border: 0;
  border-radius: 9px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 13.5px;
  font-weight: 500;
  white-space: nowrap;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.ai-console__tabs button:hover {
  color: var(--text);
}

.ai-console__tabs button.is-active {
  background: var(--bg-secondary);
  color: var(--text);
  font-weight: 600;
}

@media (max-width: 760px) {
  .ai-console__tabs {
    width: 100%;
    justify-content: space-between;
  }
  .ai-console__tabs button {
    flex: 1;
    padding: 0 8px;
    font-size: 13px;
  }
}
</style>
