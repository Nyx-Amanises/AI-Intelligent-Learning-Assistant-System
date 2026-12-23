<template>
  <aside v-if="bannerKind" class="pwa-banner" :class="`pwa-banner--${bannerKind}`" role="status" aria-live="polite">
    <div class="pwa-banner__content">
      <AppIcon :name="bannerIcon" :size="16" />
      <p class="pwa-banner__text">{{ bannerText }}</p>
    </div>

    <div class="pwa-banner__actions">
      <button
        v-if="bannerKind === 'draft-sync'"
        type="button"
        class="pwa-banner__btn pwa-banner__btn--primary"
        :disabled="syncingDrafts"
        @click="handleSyncDrafts"
      >
        {{ syncingDrafts ? '同步中…' : '立即同步草稿' }}
      </button>
      <template v-else-if="bannerKind === 'update'">
        <button type="button" class="pwa-banner__btn pwa-banner__btn--primary" @click="applyAppUpdate">
          刷新启用
        </button>
        <button type="button" class="pwa-banner__btn" aria-label="暂时关闭更新提示" @click="dismissUpdateNotice">
          稍后再说
        </button>
      </template>
      <button v-else-if="bannerKind === 'synced'" type="button" class="pwa-banner__btn" @click="clearSyncMessage">
        知道了
      </button>
    </div>
  </aside>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { ElMessage } from 'element-plus'
import AppIcon from '@/components/AppIcon.vue'
import { APP_NAME } from '@/config/brand'
import { useNoteWorkspace } from '@/composables/useNoteWorkspace'
import { usePwa } from '@/composables/usePwa'

const {
  isOnline,
  updateReady,
  pendingDraftCount,
  syncingDrafts,
  lastSyncMessage,
  applyAppUpdate,
  dismissUpdateNotice,
  syncPendingNoteDrafts,
  clearSyncMessage
} = usePwa()
const noteWorkspace = useNoteWorkspace()

type BannerKind = 'offline' | 'draft-sync' | 'synced' | 'update' | null

const bannerKind = computed<BannerKind>(() => {
  if (!isOnline.value) return 'offline'
  if (pendingDraftCount.value > 0) return 'draft-sync'
  if (lastSyncMessage.value) return 'synced'
  if (updateReady.value) return 'update'
  return null
})

const bannerIcon = computed(() => {
  if (bannerKind.value === 'offline') return 'alert'
  if (bannerKind.value === 'draft-sync' || bannerKind.value === 'synced') return 'book-open'
  if (bannerKind.value === 'update') return 'refresh'
  return 'spark'
})

const bannerText = computed(() => {
  if (bannerKind.value === 'offline') {
    return pendingDraftCount.value > 0
      ? `当前已离线，本机已暂存 ${pendingDraftCount.value} 份笔记草稿，恢复联网后将提示同步。`
      : '当前已离线，已缓存应用外壳；笔记编辑会自动保存在本机草稿。'
  }
  if (bannerKind.value === 'draft-sync') {
    return `检测到 ${pendingDraftCount.value} 份本机未同步的个人笔记草稿，联网后可一键同步到云端。`
  }
  if (bannerKind.value === 'synced') {
    return lastSyncMessage.value
  }
  if (bannerKind.value === 'update') {
    return `${APP_NAME}已发现新版本，刷新页面即可切换到最新体验。`
  }
  return ''
})

async function handleSyncDrafts() {
  const { synced, failed } = await syncPendingNoteDrafts()
  if (synced > 0) {
    noteWorkspace.notifySaved()
    ElMessage.success(
      failed > 0 ? `已同步 ${synced} 份草稿，${failed} 份需在笔记中确认` : `已同步 ${synced} 份笔记草稿`
    )
  } else if (failed > 0) {
    ElMessage.warning('部分草稿存在版本冲突或网络异常，请打开「我的笔记」查看')
  }
}
</script>

<style scoped>
.pwa-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px 12px;
  max-width: var(--content-max-wide, 1600px);
  margin: 0 auto 16px;
  padding: 10px 14px;
  border: 1px solid var(--line-strong);
  border-radius: var(--radius);
  background: var(--panel);
  color: var(--text);
  font-size: 13px;
  box-shadow: var(--shadow-sm);
}

.pwa-banner--offline,
.pwa-banner--draft-sync {
  border-color: color-mix(in srgb, var(--accent) 45%, var(--line));
  background: var(--accent-soft);
}

.pwa-banner--synced {
  border-color: color-mix(in srgb, var(--green) 40%, var(--line));
  background: var(--green-soft);
}

.pwa-banner--update {
  border-color: color-mix(in srgb, var(--brand) 30%, var(--line));
  background: var(--brand-light);
}

.pwa-banner__content {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  flex: 1 1 220px;
}

.pwa-banner__text {
  margin: 0;
  line-height: 1.5;
  color: var(--text);
}

.pwa-banner__actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

.pwa-banner__btn {
  min-height: 32px;
  padding: 0 12px;
  border: 1px solid var(--line-strong);
  border-radius: 999px;
  background: var(--panel);
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
}

.pwa-banner__btn--primary {
  border-color: color-mix(in srgb, var(--brand) 42%, var(--line-strong));
  background: var(--panel);
  color: var(--brand);
  font-weight: 600;
}
.pwa-banner__btn--primary:hover:not(:disabled) {
  border-color: var(--brand);
  background: var(--brand-light);
}

.pwa-banner__btn:disabled {
  opacity: 0.65;
  cursor: default;
}

@media (max-width: 760px) {
  .pwa-banner {
    margin: 0 0 12px;
    padding: 10px 12px;
    font-size: 12px;
  }
}
</style>
