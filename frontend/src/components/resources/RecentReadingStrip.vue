<template>
  <section v-if="visibleRecentReadings.length" class="recent-strip" aria-label="最近阅读">
    <div class="recent-strip__head">
      <button
        type="button"
        class="recent-strip__toggle"
        :aria-expanded="!collapsed"
        @click="toggleRecentCollapsed"
      >
        <AppIcon name="clock" :size="15" />
        <span class="recent-strip__title">最近阅读</span>
        <span class="recent-strip__count">{{ visibleRecentReadings.length }} 本</span>
        <AppIcon :name="collapsed ? 'chevron-right' : 'chevron-down'" :size="15" class="recent-strip__chevron" />
      </button>
      <button
        v-if="!collapsed"
        type="button"
        class="recent-strip__clear"
        @click="clearRecentReadings"
      >
        清空记录
      </button>
    </div>

    <ul v-if="!collapsed" class="recent-strip__list">
      <li v-for="item in visibleRecentReadings" :key="item.resourceId" class="recent-strip__card">
        <button
          type="button"
          class="recent-strip__main"
          :aria-label="`继续阅读：${item.title}`"
          @click="emit('open', item)"
        >
          <div class="recent-strip__cover">
            <ResourceCover
              :subject="item.subject || ''"
              :title="item.title"
              :resource-kind="item.resourceKind"
              :cover-url="item.coverUrl"
            />
          </div>
          <div class="recent-strip__body">
            <strong class="recent-strip__book-title" :title="item.title">{{ item.title }}</strong>
            <div class="recent-strip__meta">
              <span v-if="item.currentPage && item.totalPages">
                第 {{ item.currentPage }} / {{ item.totalPages }} 页
              </span>
              <span v-else-if="item.currentPage">第 {{ item.currentPage }} 页</span>
              <span v-else-if="item.currentChapter && item.totalChapters">
                第 {{ item.currentChapter }} / {{ item.totalChapters }} 节
              </span>
              <span v-else>上次打开</span>
              <span v-if="item.percent > 0" class="recent-strip__percent">{{ item.percent }}%</span>
            </div>
            <div class="recent-strip__bar" aria-hidden="true">
              <span :style="{ width: `${Math.max(item.percent, item.currentPage ? 4 : 0)}%` }" />
            </div>
          </div>
          <span class="recent-strip__cta">继续阅读</span>
        </button>
        <button
          type="button"
          class="recent-strip__remove"
          :aria-label="`移除最近阅读：${item.title}`"
          title="移除此记录"
          @click.stop="removeRecentReading(item.resourceId)"
        >
          <AppIcon name="close" :size="13" />
        </button>
      </li>
    </ul>
  </section>
</template>

<script setup lang="ts">
import { storeToRefs } from 'pinia'
import AppIcon from '@/components/AppIcon.vue'
import ResourceCover from '@/components/resources/ResourceCover.vue'
import { useRecentReading, type RecentReadingItem } from '@/composables/useRecentReading'

const emit = defineEmits<{
  open: [item: RecentReadingItem]
}>()

const history = useRecentReading()
const { visibleRecentReadings, collapsed } = storeToRefs(history)
const { toggleRecentCollapsed, removeRecentReading, clearRecentReadings } = history
</script>

<style scoped>
.recent-strip {
  margin-bottom: 18px;
  padding: 12px 14px;
  border: 1px solid var(--line);
  border-radius: 14px;
  background: var(--panel);
}

.recent-strip__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.recent-strip__toggle {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 2px 4px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--text);
  font: inherit;
  font-size: 13.5px;
  font-weight: 600;
  cursor: pointer;
}

.recent-strip__toggle:hover {
  color: var(--nav-active, var(--brand));
}

.recent-strip__count {
  padding: 1px 7px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--muted);
  font-size: 11.5px;
  font-weight: 500;
}

.recent-strip__chevron {
  color: var(--muted);
}

.recent-strip__clear {
  padding: 4px 8px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--muted);
  font: inherit;
  font-size: 12px;
  cursor: pointer;
}

.recent-strip__clear:hover {
  background: var(--bg-secondary);
  color: var(--text-secondary);
}

.recent-strip__list {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
  margin: 12px 0 0;
  padding: 0;
  list-style: none;
}

.recent-strip__card {
  position: relative;
  min-width: 0;
}

.recent-strip__main {
  display: flex;
  align-items: center;
  gap: 11px;
  width: 100%;
  padding: 9px 30px 9px 9px;
  border: 1px solid var(--line-subtle, var(--line));
  border-radius: 12px;
  background: var(--bg);
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease;
}

.recent-strip__main:hover {
  border-color: color-mix(in srgb, var(--nav-active, var(--brand)) 40%, var(--line));
  background: var(--panel);
}

.recent-strip__cover {
  width: 38px;
  height: 50px;
  flex-shrink: 0;
  overflow: hidden;
  border-radius: 6px;
}

.recent-strip__cover :deep(.resource-cover) {
  width: 100%;
  height: 100%;
}

.recent-strip__body {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
  flex: 1;
}

.recent-strip__book-title {
  overflow: hidden;
  color: var(--text);
  font-size: 13.5px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.recent-strip__meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  color: var(--muted);
  font-size: 11.5px;
}

.recent-strip__percent {
  color: var(--nav-active, var(--brand));
  font-weight: 600;
}

.recent-strip__bar {
  height: 4px;
  overflow: hidden;
  border-radius: 999px;
  background: var(--bg-secondary);
}

.recent-strip__bar span {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: var(--nav-active, var(--brand));
  transition: width 0.25s ease;
}

.recent-strip__cta {
  flex-shrink: 0;
  padding: 4px 10px;
  border-radius: 999px;
  background: var(--nav-active-soft);
  color: var(--nav-active, var(--brand));
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}

.recent-strip__remove {
  position: absolute;
  top: 6px;
  right: 6px;
  display: grid;
  place-items: center;
  width: 22px;
  height: 22px;
  padding: 0;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--muted);
  cursor: pointer;
  opacity: 0.65;
  transition:
    opacity var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}

.recent-strip__remove:hover {
  opacity: 1;
  background: var(--bg-secondary);
  color: var(--text);
}

@media (max-width: 1080px) {
  .recent-strip__list {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 700px) {
  .recent-strip__list {
    grid-template-columns: minmax(0, 1fr);
  }
  .recent-strip__cta {
    display: none;
  }
}
</style>
