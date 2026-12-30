<template>
  <section class="learning-page ai-console" aria-labelledby="ai-settings-title">
    <header class="ai-console__head">
      <div class="page-title-row">
        <PageBackButton />
        <div class="ai-console__title-group">
          <h1 id="ai-settings-title" class="ai-console__title">{{ activeTabMeta.title }}</h1>
          <p class="ai-console__subtitle">{{ activeTabMeta.subtitle }}</p>
        </div>
      </div>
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
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import PageBackButton from '@/components/layout/PageBackButton.vue'
import EmptyState from '@/components/EmptyState.vue'
import AiProfilesPanel from '@/components/ai/AiProfilesPanel.vue'
import AiUsageDashboard from '@/components/ai/AiUsageDashboard.vue'
import AiUsageLogsPanel from '@/components/ai/AiUsageLogsPanel.vue'
import { useUserStore } from '@/stores/user'

type TabKey = 'usage' | 'profiles' | 'logs'

const TAB_META: Record<TabKey, { title: string; subtitle: string }> = {
  usage: {
    title: '模型调用分析',
    subtitle: '实时监控全站 AI 请求量、Token 吞吐、缓存命中与预估成本趋势'
  },
  profiles: {
    title: '密钥与模型配置',
    subtitle: '统一维护对话与向量模型档案、首尾脱敏 API Key 及全局 AI 策略'
  },
  logs: {
    title: '使用日志',
    subtitle: '按时间、业务场景与状态检索每一笔真实 AI 接口调用记录'
  }
}

const route = useRoute()
const userStore = useUserStore()

const resolveInitialTab = (): TabKey => {
  if (route.hash === '#vector-model' || route.query.tab === 'profiles') return 'profiles'
  if (route.query.tab === 'logs') return 'logs'
  return 'usage'
}

const activeTab = ref<TabKey>(resolveInitialTab())
const activeTabMeta = computed(() => TAB_META[activeTab.value])

watch(
  () => [route.hash, route.query.tab] as const,
  ([hash, tab]) => {
    if (hash === '#vector-model' || tab === 'profiles') activeTab.value = 'profiles'
    else if (tab === 'logs') activeTab.value = 'logs'
    else activeTab.value = 'usage'
  }
)
</script>

<style scoped>
.ai-console {
  max-width: var(--content-max-wide, 1600px);
}

.ai-console__head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px 20px;
  margin-bottom: 14px;
}

.ai-console__title {
  margin: 0;
  color: var(--text);
  font-size: 20px;
  font-weight: 700;
  line-height: 1.35;
}

.ai-console__subtitle {
  margin: 4px 0 0;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.5;
}
</style>
