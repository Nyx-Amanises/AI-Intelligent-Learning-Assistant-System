<template>
  <li class="resource-card">
    <div class="resource-card__media">
      <ResourceCover
        class="resource-card__cover"
        :subject="item.subject"
        :title="item.title"
        :resource-kind="item.resourceKind"
        :cover-url="item.coverUrl"
      />

      <div class="resource-card__top-bar">
        <button
          type="button"
          class="resource-overlay-btn resource-card__info"
          :aria-label="`查看详情：${item.title}`"
          title="查看资料详情"
          @click.stop="emit('info', item)"
        >
          <AppIcon name="info" :size="15" />
        </button>

        <button
          v-if="!isAdminTab"
          type="button"
          class="resource-overlay-btn resource-bookmark"
          :class="{ 'is-active': item.bookmarked }"
          :aria-label="`${bookmarkLoading ? '正在保存' : item.bookmarked ? '取消收藏' : '收藏并加入资料库'}：${item.title}`"
          :title="bookmarkLoading ? '正在保存…' : item.bookmarked ? '已收藏，点击取消收藏' : '收藏并加入资料库'"
          :aria-pressed="item.bookmarked"
          :aria-busy="bookmarkLoading"
          :disabled="bookmarkLoading"
          @click.stop="emit('toggle-bookmark', item)"
        >
          <svg
            v-if="bookmarkLoading"
            class="resource-bookmark__spinner"
            width="17"
            height="17"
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
            class="resource-bookmark__heart"
            width="17"
            height="17"
            viewBox="0 0 24 24"
            :fill="item.bookmarked ? 'currentColor' : 'none'"
            stroke="currentColor"
            stroke-width="1.9"
            stroke-linecap="round"
            stroke-linejoin="round"
            aria-hidden="true"
          >
            <path
              d="M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78z"
            />
          </svg>
        </button>
      </div>

      <div class="resource-card__scrim">
        <div class="resource-card__stats">
          <span class="resource-card__stat" :title="`浏览量 ${item.viewCount ?? 0}`">
            <svg
              width="13"
              height="13"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="2"
              stroke-linecap="round"
              stroke-linejoin="round"
              aria-hidden="true"
            >
              <path d="M2 12s3.5-6.5 10-6.5S22 12 22 12s-3.5 6.5-10 6.5S2 12 2 12Z" />
              <circle cx="12" cy="12" r="2.8" />
            </svg>
            <span>{{ formatCompactCount(item.viewCount) }}</span>
          </span>
          <span class="resource-card__stat" :title="`收藏人数 ${item.bookmarkCount ?? 0}`">
            <svg
              width="12"
              height="12"
              viewBox="0 0 24 24"
              :fill="item.bookmarked ? '#f87171' : 'none'"
              :stroke="item.bookmarked ? '#f87171' : 'currentColor'"
              stroke-width="2"
              stroke-linecap="round"
              stroke-linejoin="round"
              aria-hidden="true"
            >
              <path
                d="M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78z"
              />
            </svg>
            <span>{{ formatCompactCount(item.bookmarkCount) }}</span>
          </span>
        </div>

        <span v-if="volumeBadge" class="resource-card__volume" :title="volumeBadge.label">
          {{ volumeBadge.label }}
        </span>
      </div>
    </div>

    <div class="resource-card__body">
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
      <p v-if="item.author" class="resource-card__author" :title="item.author">{{ item.author }}</p>
      <p
        v-if="item.publisher || item.sourceName"
        class="resource-card__publisher"
        :title="item.publisher || item.sourceName"
      >
        {{ item.publisher || item.sourceName }}
      </p>
      <div v-if="isAdminTab && isAdmin" class="resource-card__admin-actions">
        <el-button
          class="resource-soft-button resource-card__status"
          :disabled="statusLoading || deleteLoading"
          @click.stop="emit('edit', item)"
        >
          编辑
        </el-button>
        <el-button
          class="resource-soft-button resource-card__status"
          :loading="statusLoading"
          :disabled="statusLoading || deleteLoading"
          @click.stop="emit('change-status', item, item.status === 'PUBLISHED' ? 'WITHDRAWN' : 'PUBLISHED')"
        >
          {{ item.status === 'PUBLISHED' ? '下架' : '上架' }}
        </el-button>
        <el-button
          type="danger"
          plain
          class="resource-card__delete"
          :loading="deleteLoading"
          :disabled="statusLoading || deleteLoading"
          @click.stop="emit('delete', item)"
        >
          删除
        </el-button>
      </div>
    </div>
  </li>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { ResourceStatus, ResourceVO } from '@/api/modules/resource'
import AppIcon from '@/components/AppIcon.vue'
import ResourceCover from './ResourceCover.vue'
import { formatCompactCount, formatResourceVolume } from './resourceHelpers'

const props = defineProps<{
  item: ResourceVO
  isAdminTab: boolean
  isAdmin: boolean
  bookmarkLoading: boolean
  statusLoading: boolean
  deleteLoading?: boolean
}>()

const volumeBadge = computed(() => formatResourceVolume(props.item))

const emit = defineEmits<{
  open: [item: ResourceVO]
  info: [item: ResourceVO]
  'toggle-bookmark': [item: ResourceVO]
  'change-status': [item: ResourceVO, status: ResourceStatus]
  edit: [item: ResourceVO]
  delete: [item: ResourceVO]
}>()
</script>

<style scoped>
.resource-card {
  position: relative;
  display: flex;
  flex-direction: column;
  min-width: 0;
  overflow: hidden;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--panel);
  transition:
    border-color var(--duration-fast) ease,
    box-shadow var(--duration-fast) ease,
    transform 0.14s var(--ease-out);
}
.resource-card:hover {
  border-color: color-mix(in srgb, var(--nav-active, #1677ff) 36%, var(--line));
  box-shadow: var(--shadow);
}
.resource-card:active {
  transform: scale(0.985);
}

.resource-card__media {
  position: relative;
  width: 100%;
  aspect-ratio: 3 / 4;
  overflow: hidden;
  background: var(--bg-secondary);
}

.resource-card__cover {
  --resource-cover-width: 100%;
  width: 100%;
  height: 100%;
  border-radius: 0;
  box-shadow: none;
  transition: transform 0.28s cubic-bezier(0.22, 1, 0.36, 1);
}
.resource-card:hover .resource-card__cover {
  transform: scale(1.03);
}

.resource-card__top-bar {
  position: absolute;
  top: 0;
  inset-inline: 0;
  z-index: 2;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 8px 18px;
  background: linear-gradient(180deg, rgb(15 23 42 / 34%) 0%, rgb(15 23 42 / 10%) 58%, transparent 100%);
  pointer-events: none;
}

.resource-overlay-btn {
  pointer-events: auto;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 0;
  border: 1px solid rgb(255 255 255 / 26%);
  border-radius: 999px;
  backdrop-filter: blur(6px);
  cursor: pointer;
  transition:
    transform 0.16s ease,
    background-color 0.16s ease,
    color 0.16s ease,
    opacity 0.16s ease;
}
.resource-overlay-btn:disabled {
  opacity: 0.6;
  cursor: default;
}
.resource-overlay-btn:focus-visible {
  outline: 2px solid var(--blue);
  outline-offset: 2px;
}

.resource-card__info {
  width: 30px;
  height: 30px;
  background: rgb(15 23 42 / 56%);
  color: rgb(255 255 255 / 95%);
  box-shadow: 0 2px 8px rgb(0 0 0 / 18%);
}
.resource-card__info:hover {
  background: rgb(15 23 42 / 78%);
  color: #fff;
  transform: scale(1.06);
}

.resource-bookmark {
  width: 30px;
  height: 30px;
  border-color: rgb(15 23 42 / 10%);
  background: rgb(255 255 255 / 92%);
  color: #262626;
  box-shadow: 0 2px 8px rgb(0 0 0 / 16%);
}
.resource-bookmark:hover:not(:disabled) {
  background: #ffffff;
  color: #ef4444;
  transform: scale(1.08);
}
.resource-bookmark.is-active {
  color: #ef4444;
}
.resource-bookmark__heart {
  transition: transform 0.18s cubic-bezier(0.22, 1, 0.36, 1);
}
.resource-bookmark.is-active .resource-bookmark__heart {
  transform: scale(1.06);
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
  .resource-card:hover .resource-card__cover {
    transform: none;
  }
}

.resource-card__scrim {
  position: absolute;
  inset-inline: 0;
  bottom: 0;
  z-index: 1;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  padding: 26px 9px 7px;
  background: linear-gradient(180deg, transparent 0%, rgb(0 0 0 / 54%) 52%, rgb(0 0 0 / 82%) 100%);
  color: #ffffff;
  font-size: 11.5px;
  font-weight: 500;
  line-height: 1.25;
  text-shadow: 0 1px 2px rgb(0 0 0 / 45%);
  pointer-events: none;
}

.resource-card__stats {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
  font-variant-numeric: tabular-nums;
}

.resource-card__stat {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  color: rgb(255 255 255 / 95%);
}

.resource-card__volume {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: rgb(255 255 255 / 94%);
  font-size: 11.5px;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
  text-align: right;
}

.resource-card__body {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
  padding: 10px 11px 11px;
}

.resource-card__body h2 {
  margin: 0;
  font-size: 13.5px;
}

.resource-card__open {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  width: 100%;
  min-height: 2.8em;
  overflow: hidden;
  margin: 0;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-weight: 600;
  line-height: 1.4;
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
  border-radius: 12px;
  content: '';
}
.resource-card__open:focus-visible {
  outline: none;
}
.resource-card__open:focus-visible::after {
  outline: 2px solid var(--blue);
  outline-offset: 2px;
}

.resource-card__author,
.resource-card__publisher {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 1;
  overflow: hidden;
  margin: 0;
  font-size: 12px;
  line-height: 1.5;
  overflow-wrap: anywhere;
}
.resource-card__author {
  margin-top: 5px;
  color: var(--text-secondary);
}
.resource-card__publisher {
  margin-top: 2px;
  color: var(--muted);
  font-size: 11.5px;
}

.resource-card__admin-actions {
  position: relative;
  z-index: 2;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: 8px;
}
.resource-card__admin-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}
.resource-card__status,
.resource-card__delete {
  min-height: 30px;
  padding: 5px 10px;
  font-size: 12px;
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
  height: 34px;
  min-height: 34px;
  margin: 0;
  padding-inline: 14px;
  border-radius: 8px;
  font-size: 12.5px;
  box-shadow: none;
}

:global(html[data-theme='dark'] .resource-bookmark) {
  background: rgb(24 27 34 / 90%);
  color: #e5e7eb;
}
:global(html[data-theme='dark'] .resource-bookmark:hover:not(:disabled)) {
  background: rgb(30 34 44 / 96%);
  color: #f87171;
}
:global(html[data-theme='dark'] .resource-bookmark.is-active) {
  color: #ef4444;
}
</style>
