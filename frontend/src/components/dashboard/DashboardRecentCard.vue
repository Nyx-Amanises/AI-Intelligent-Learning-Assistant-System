<template>
  <section class="recent-card surface" aria-labelledby="recent-card-title" :aria-busy="loading">
    <header class="recent-card__head">
      <div class="recent-card__title-wrap">
        <span class="card-icon"><RichIcon name="document" :size="20" tone="inherit" /></span>
        <div>
          <h2 id="recent-card-title">最近资料</h2>
        </div>
      </div>
      <RouterLink to="/materials" class="text-link">全部 {{ total || '' }}<AppIcon name="arrow-right" :size="14" /></RouterLink>
    </header>

    <div v-if="loading && !materials.length" aria-hidden="true">
      <div v-for="n in 3" :key="n" class="recent-card__row">
        <span class="skeleton recent-card__skeleton-badge" /><span class="skeleton recent-card__skeleton-text" />
      </div>
    </div>
    <div v-else-if="error && !materials.length" class="recent-card__empty" role="alert">
      <p>资料列表没有加载出来。</p>
      <button type="button" class="text-link" @click="emit('reload')">重新加载</button>
    </div>
    <div v-else-if="!materials.length" class="recent-card__empty">
      <p>还没有资料，上传后会出现在这里。</p>
      <RouterLink :to="uploadRoute" class="text-link"><RichIcon name="upload" :size="16" />上传资料</RouterLink>
    </div>
    <template v-else>
      <ul class="recent-card__list">
        <li v-for="item in materials" :key="item.id">
          <RouterLink :to="materialRoute(item.id)" class="recent-card__row">
            <MaterialCover
              v-if="item.coverUrl"
              class="recent-card__cover"
              :material-id="item.id"
              :title="item.title"
              :cover-url="item.coverUrl"
            />
            <MaterialTypeBadge v-else :type="item.materialType" :filename="item.title" :size="38" />
            <span class="recent-card__text">
              <strong :title="item.title">{{ item.title }}</strong>
              <small>{{ rowMeta(item) }}</small>
            </span>
            <StatusPill
              v-if="item.parseStatus !== 'SUCCESS'"
              :tone="statusTone(item.parseStatus)"
              :label="formatParseStatus(item.parseStatus)"
            />
            <AppIcon class="recent-card__go" name="chevron-right" :size="15" />
          </RouterLink>
        </li>
      </ul>
      <div class="recent-card__foot">
        <RouterLink :to="uploadRoute" class="recent-card__add">
          <RichIcon name="upload" :size="17" tone="inherit" class="recent-card__add-icon" />
          <span><strong>添加学习资料</strong><small>PDF、Word、TXT 或粘贴文字</small></span>
        </RouterLink>
      </div>
    </template>
    <p v-if="error && materials.length" class="recent-card__stale" role="status">
      刷新失败，显示的是上次加载的内容。<button type="button" @click="emit('reload')">重试</button>
    </p>
  </section>
</template>

<script setup lang="ts">
import { RouterLink } from 'vue-router'
import AppIcon from '@/components/AppIcon.vue'
import MaterialTypeBadge from '@/components/MaterialTypeBadge.vue'
import MaterialCover from '@/components/resources/MaterialCover.vue'
import RichIcon from '@/components/RichIcon.vue'
import StatusPill from '@/components/StatusPill.vue'
import type { MaterialPageItem } from '@/api/modules/material'
import { formatRelativeDay } from '@/utils/format'
import { formatMaterialType, formatParseStatus, statusTone } from '@/utils/labels'
import { materialRoute, uploadRoute } from './routes'

/** 首页“最近添加的资料”：最多四条，点开直接进入资料详情。 */
defineProps<{ loading: boolean; error: boolean; materials: MaterialPageItem[]; total: number }>()
const emit = defineEmits<{ reload: [] }>()

const rowMeta = (item: MaterialPageItem) =>
  [formatMaterialType(item.materialType, '文档'), `${formatRelativeDay(item.createdAt)}添加`]
    .filter(Boolean)
    .join(' · ')
</script>

<style scoped>
.recent-card {
  display: flex;
  flex-direction: column;
  height: 100%;
  padding: 22px 24px 20px;
  border-radius: 16px;
  box-shadow: var(--shadow);
}
.recent-card__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}
.recent-card__title-wrap {
  display: flex;
  align-items: center;
  gap: 11px;
  min-width: 0;
}
.card-icon {
  display: grid;
  flex: 0 0 38px;
  place-items: center;
  width: 38px;
  height: 38px;
  border-radius: 11px;
  background: color-mix(in srgb, #228f7a 12%, var(--panel));
  color: #228f7a;
}
.recent-card__head h2 {
  margin: 0;
  color: var(--text);
  font-size: 16px;
  font-weight: 600;
}
.recent-card__head p {
  margin: 2px 0 0;
  color: var(--muted);
  font-size: 12.5px;
}
.recent-card__head .text-link {
  display: inline-flex;
  align-items: center;
  min-height: 32px;
  font-size: 13px;
}
.recent-card__list {
  flex: 1 0 auto;
  margin: 0 -8px;
  padding: 0;
  list-style: none;
}
.recent-card__row {
  display: flex;
  align-items: center;
  gap: 12px;
  min-height: 58px;
  padding: 8px;
  border-radius: 10px;
  transition: background-color var(--duration-fast) ease;
}
a.recent-card__row:hover {
  background: var(--panel-hover);
}
.recent-card__cover {
  --resource-cover-width: 34px;
  border-radius: 4px;
}
.recent-card__text {
  display: grid;
  flex: 1;
  min-width: 0;
  gap: 2px;
}
.recent-card__text strong {
  overflow: hidden;
  color: var(--text);
  font-size: 13.5px;
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}
a.recent-card__row:hover strong {
  color: var(--nav-active, #1677ff);
}
a.recent-card__row:active {
  transform: scale(0.985);
}
.recent-card__text small {
  color: var(--muted);
  font-size: 12px;
}
.recent-card__go {
  color: var(--muted);
  transition: transform var(--duration) var(--ease-out);
}
a.recent-card__row:hover .recent-card__go {
  transform: translateX(2px);
}
.recent-card__foot {
  margin-top: auto;
  padding-top: 12px;
}
.recent-card__add {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 9px;
  min-height: 40px;
  padding: 8px 14px;
  border: 1px dashed var(--line-strong);
  border-radius: 11px;
  background: var(--bg);
  color: var(--text-secondary);
  font-size: 13px;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease,
    color var(--duration-fast) ease;
}
.recent-card__add-icon {
  color: var(--brand);
}
.recent-card__add span {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 6px;
}
.recent-card__add strong {
  color: var(--text);
  font-weight: 600;
}
.recent-card__add small {
  color: var(--muted);
  font-size: 12px;
}
.recent-card__add:hover {
  border-color: var(--brand);
  background: var(--brand-light);
  color: var(--brand);
}
.recent-card__add:hover strong {
  color: var(--brand);
}
.recent-card__skeleton-badge {
  flex: 0 0 36px;
  height: 36px;
  border-radius: 10px;
}
.recent-card__skeleton-text {
  flex: 0 1 60%;
  height: 14px;
}
.recent-card__empty {
  display: grid;
  justify-items: start;
  gap: 4px;
  padding: 12px 0 4px;
  color: var(--text-secondary);
  font-size: 14px;
}
.recent-card__empty p {
  margin: 0;
}
.recent-card__stale {
  margin: 8px 0 0;
  color: var(--muted);
  font-size: 12px;
}
.recent-card__stale button {
  padding: 0 4px;
  border: 0;
  background: none;
  color: var(--brand);
  font: inherit;
  cursor: pointer;
}
@media (max-width: 760px) {
  .recent-card {
    padding: 18px 16px;
  }
}
</style>
