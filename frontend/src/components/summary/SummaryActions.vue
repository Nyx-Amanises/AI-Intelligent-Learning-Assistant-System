<template>
  <el-dropdown trigger="click" :disabled="disabled" @command="run">
    <IconMenuButton :label="`${title || '这份总结'}的更多操作`" :disabled="disabled" />
    <template #dropdown>
      <el-dropdown-menu>
        <el-dropdown-item v-if="ready" command="edit">编辑总结</el-dropdown-item>
        <el-dropdown-item v-if="ready" command="markdown">导出 Markdown</el-dropdown-item>
        <el-dropdown-item v-if="ready" command="print">打印 / 另存为 PDF</el-dropdown-item>
        <el-dropdown-item command="delete" class="menu-item--danger" :divided="ready">删除总结</el-dropdown-item>
      </el-dropdown-menu>
    </template>
  </el-dropdown>
</template>

<script setup lang="ts">
import IconMenuButton from '@/components/IconMenuButton.vue'

defineProps<{ title?: string; ready: boolean; disabled: boolean }>()
const emit = defineEmits<{ action: [command: string] }>()
const run = (command: string) => emit('action', command)
</script>
