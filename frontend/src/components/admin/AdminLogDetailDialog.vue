<template>
  <el-dialog
    :model-value="true"
    :title="title"
    width="min(520px, 94vw)"
    align-center
    append-to-body
    @closed="$emit('close')"
  >
    <dl class="log-detail">
      <template v-for="(value, name) in fields" :key="name">
        <dt>{{ name }}</dt>
        <dd>{{ value == null || value === '' ? '—' : value }}</dd>
      </template>
    </dl>
  </el-dialog>
</template>

<script setup lang="ts">
defineProps<{
  title: string
  fields: Record<string, string | number | null | undefined>
}>()
defineEmits<{ close: [] }>()
</script>

<style scoped>
.log-detail {
  display: grid;
  grid-template-columns: max-content minmax(0, 1fr);
  gap: 10px 18px;
  max-height: 70dvh;
  overflow-y: auto;
  margin: 0;
  line-height: 1.55;
}

dt {
  color: var(--muted);
}

dd {
  margin: 0;
  color: var(--text);
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}
</style>
