<template>
  <el-drawer v-model="visible" title="资料分段参考" size="58%">
    <div v-if="loading" class="state-block" role="status">正在加载资料分段…</div>
    <template v-else-if="materialDetail">
      <div class="detail-meta-grid" style="margin-bottom: 18px">
        <div class="detail-meta-item">
          <span>资料</span>
          <strong>{{ materialDetail.title }}</strong>
        </div>
        <div class="detail-meta-item">
          <span>分段数</span>
          <strong>{{ materialDetail.segments?.length || 0 }}</strong>
        </div>
      </div>
      <div class="rag-segment-list">
        <article v-for="segment in materialDetail.segments || []" :key="segment.id" class="rag-segment-card">
          <div class="rag-segment-card__head">
            <strong>#{{ segment.id }} · {{ segment.sectionTitle || '未命名片段' }}</strong>
            <span>{{ formatSegmentMeta(segment) }}</span>
          </div>
          <p>{{ segment.contentText }}</p>
        </article>
      </div>
    </template>
  </el-drawer>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { formatSegmentMeta } from '@/utils/format'
import type { MaterialDetail } from './ragEvalHelpers'

const props = defineProps<{
  modelValue: boolean
  loading: boolean
  materialDetail: MaterialDetail | null
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})
</script>

<style scoped>
.rag-segment-card:hover {
  box-shadow: none;
  background: var(--panel-hover);
}
</style>
