<template>
  <li class="resource-card">
    <ResourceCover
      class="resource-card__cover"
      :subject="item.subject"
      :title="item.title"
      :resource-kind="item.resourceKind"
      :cover-url="item.coverUrl"
    />
    <div class="resource-card__body">
      <div class="resource-card__heading">
        <h2>
          <button
            type="button"
            class="resource-card__open"
            :aria-label="`打开：${item.title}`"
            @click="emit('open', item)"
          >
            {{ item.title }}
          </button>
        </h2>
        <div class="resource-card__actions">
          <button
            type="button"
            class="resource-icon-button resource-card__info"
            :aria-label="`查看详情：${item.title}`"
            title="查看资料详情"
            @click.stop="emit('info', item)"
          >
            <AppIcon name="info" :size="18" />
          </button>
          <button
            v-if="!isAdminTab"
            type="button"
            class="resource-icon-button resource-bookmark"
            :class="{ 'is-active': item.bookmarked }"
            :aria-label="`${bookmarkLoading ? '正在保存' : item.bookmarked ? '取消收藏' : '收藏并加入资料库'}：${item.title}`"
            :title="bookmarkLoading ? '正在保存…' : item.bookmarked ? '已加入资料库，点击取消收藏' : '收藏并加入资料库'"
            :aria-pressed="item.bookmarked"
            :aria-busy="bookmarkLoading"
            :disabled="bookmarkLoading"
            @click.stop="emit('toggle-bookmark', item)"
          >
            <svg
              v-if="bookmarkLoading"
              class="resource-bookmark__spinner"
              width="20"
              height="20"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="2"
              aria-hidden="true"
            >
              <circle cx="12" cy="12" r="8" stroke-dasharray="36 15" />
            </svg>
            <svg
              v-else
              width="20"
              height="20"
              viewBox="0 0 24 24"
              :fill="item.bookmarked ? 'currentColor' : 'none'"
              stroke="currentColor"
              stroke-width="1.7"
              stroke-linejoin="round"
              aria-hidden="true"
            >
              <path d="M6 3.5h12v17l-6-4-6 4v-17Z" />
            </svg>
          </button>
        </div>
      </div>
      <p v-if="item.author" class="resource-card__author" :title="item.author">{{ item.author }}</p>
      <p
        v-if="item.publisher || item.sourceName"
        class="resource-card__publisher"
        :title="item.publisher || item.sourceName"
      >
        {{ item.publisher || item.sourceName }}
      </p>
      <div v-if="volumeBadge" class="resource-card__badges">
        <span class="resource-card__volume" :class="`resource-card__volume--${volumeBadge.tone}`">
          {{ volumeBadge.label }}
        </span>
      </div>
      <el-button
        v-if="isAdminTab && isAdmin"
        class="resource-soft-button resource-card__status"
        :loading="statusLoading"
        :disabled="statusLoading"
        @click="emit('change-status', item, item.status === 'PUBLISHED' ? 'WITHDRAWN' : 'PUBLISHED')"
      >
        {{ item.status === 'PUBLISHED' ? '下架' : '上架' }}
      </el-button>
    </div>
  </li>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { ResourceStatus, ResourceVO } from '@/api/modules/resource'
import AppIcon from '@/components/AppIcon.vue'
import ResourceCover from './ResourceCover.vue'
import { formatResourceVolume } from './resourceHelpers'

const props = defineProps<{
  item: ResourceVO
  isAdminTab: boolean
  isAdmin: boolean
  bookmarkLoading: boolean
  statusLoading: boolean
}>()

const volumeBadge = computed(() => formatResourceVolume(props.item))

const emit = defineEmits<{
  open: [item: ResourceVO]
  info: [item: ResourceVO]
  'toggle-bookmark': [item: ResourceVO]
  'change-status': [item: ResourceVO, status: ResourceStatus]
}>()
</script>

<style scoped>
.resource-card {
  position: relative;
  display: grid;
  grid-template-columns: 72px minmax(0, 1fr);
  align-items: start;
  column-gap: 12px;
  min-width: 0;
  padding: 12px;
  border: 1px solid var(--line);
  border-radius: 14px;
  background: var(--panel);
}
.resource-card__cover {
  width: 72px;
  margin-top: 3px;
}
.resource-card__body {
  display: flex;
  flex-direction: column;
  min-width: 0;
}
.resource-card__heading {
  display: flex;
  align-items: flex-start;
  gap: 6px;
}
.resource-card__heading h2 {
  flex: 1;
  min-width: 0;
  margin: 0;
  font-size: 14px;
}
.resource-card__open {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  width: 100%;
  overflow: hidden;
  margin: 0;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-weight: 600;
  line-height: 1.5;
  text-align: left;
  overflow-wrap: anywhere;
  cursor: pointer;
  transition: color var(--duration-fast) ease;
}
.resource-card__open:hover,
.resource-card:hover .resource-card__open {
  color: var(--nav-active, #1677ff);
}
.resource-card__open::after {
  position: absolute;
  inset: 0;
  border-radius: 14px;
  content: '';
}
.resource-card__open:focus-visible {
  outline: none;
}
.resource-card__open:focus-visible::after {
  outline: 2px solid var(--blue);
  outline-offset: 2px;
}
.resource-icon-button {
  display: inline-flex;
  flex: 0 0 44px;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  padding: 0;
  border: 0;
  border-radius: 12px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
}
.resource-icon-button:hover:not(:disabled) {
  background: var(--bg-secondary);
}
.resource-icon-button:disabled {
  opacity: 0.45;
  cursor: default;
}
.resource-icon-button:focus-visible {
  outline: 2px solid var(--blue);
  outline-offset: 2px;
}
.resource-bookmark.is-active {
  color: var(--brand);
}
.resource-bookmark__spinner {
  animation: resource-bookmark-spin 0.9s linear infinite;
}
@keyframes resource-bookmark-spin {
  to {
    transform: rotate(360deg);
  }
}
@media (prefers-reduced-motion: reduce) {
  .resource-bookmark__spinner {
    animation: none;
  }
}
.resource-card__actions {
  position: relative;
  z-index: 1;
  display: inline-flex;
  align-items: center;
  flex-shrink: 0;
  gap: 0;
  margin-top: -7px;
  margin-bottom: -6px;
  margin-right: -6px;
}
.resource-card__actions .resource-icon-button {
  flex: 0 0 34px;
  width: 34px;
  height: 34px;
  border-radius: 9px;
}
.resource-card__info:hover {
  color: var(--brand);
}
.resource-card__author,
.resource-card__publisher {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 1;
  overflow: hidden;
  margin: 6px 0 0;
  font-size: 12px;
  line-height: 1.65;
  overflow-wrap: anywhere;
}
.resource-card__author {
  color: var(--text-secondary);
}
.resource-card__publisher {
  margin-top: 2px;
  color: var(--muted);
}
.resource-card__badges {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: 7px;
}
.resource-card__volume {
  display: inline-flex;
  align-items: center;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
  line-height: 1.45;
  font-variant-numeric: tabular-nums;
}
.resource-card__volume--pdf {
  background: color-mix(in srgb, #2b6cb0 12%, var(--panel));
  color: #2b6cb0;
}
.resource-card__volume--full {
  background: color-mix(in srgb, #208b78 12%, var(--panel));
  color: #1c7c6b;
}
.resource-card__volume--medium {
  background: var(--bg-secondary);
  color: var(--text-secondary);
}
.resource-card__volume--brief {
  background: color-mix(in srgb, #b7791f 13%, var(--panel));
  color: #9c6213;
}
:global(html[data-theme='dark'] .resource-card__volume--pdf) {
  color: #7cc0ff;
}
:global(html[data-theme='dark'] .resource-card__volume--full) {
  color: #6ee7c8;
}
:global(html[data-theme='dark'] .resource-card__volume--brief) {
  color: #f6c478;
}
.resource-card__status {
  position: relative;
  z-index: 1;
  align-self: flex-start;
  margin-top: 6px;
}
:root .el-button.resource-soft-button {
  --el-button-text-color: var(--blue);
  --el-button-bg-color: var(--blue-soft);
  --el-button-border-color: transparent;
  --el-button-hover-text-color: var(--blue);
  --el-button-hover-bg-color: color-mix(in srgb, var(--blue) 15%, var(--panel));
  --el-button-hover-border-color: transparent;
  --el-button-active-text-color: var(--blue);
  --el-button-active-bg-color: color-mix(in srgb, var(--blue) 20%, var(--panel));
  --el-button-active-border-color: transparent;
  height: 44px;
  min-height: 44px;
  margin: 0;
  padding-inline: 16px;
  border-radius: 10px;
  font-size: 13px;
  box-shadow: none;
}
@media (max-width: 760px) {
  .resource-card {
    padding: 12px;
  }
}
@media (min-width: 761px) {
  .resource-card {
    min-height: 142px;
    padding: 16px;
    border-radius: 18px;
  }
  .resource-card:hover {
    border-color: var(--line-strong);
  }
  .resource-card__heading h2 {
    font-size: 15px;
  }
  .resource-card__author,
  .resource-card__publisher {
    font-size: 13px;
  }
  .resource-card__open::after {
    border-radius: 18px;
  }
}
</style>
