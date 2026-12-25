<template>
  <aside v-if="showOutline" class="note-yuque-outline" aria-label="文档大纲">
    <div class="note-yuque-outline__head">
      <span>大纲</span>
      <div class="note-yuque-outline__head-right">
        <span class="note-yuque-outline__count">{{ outline.length ? `${outline.length} 节` : '自动生成' }}</span>
        <button
          type="button"
          class="note-yuque-outline__collapse"
          aria-label="收起大纲"
          title="收起大纲"
          @click="emit('update:showOutline', false)"
        >
          <svg
            width="14"
            height="14"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="2"
            stroke-linecap="round"
            stroke-linejoin="round"
            aria-hidden="true"
          >
            <path d="m9 6 6 6-6 6" />
          </svg>
        </button>
      </div>
    </div>
    <nav v-if="outline.length" class="note-yuque-outline__list">
      <button
        v-for="heading in outline"
        :key="heading.pos"
        type="button"
        class="note-yuque-outline__item"
        :class="`note-yuque-outline__item--h${heading.level}`"
        @click="emit('jump-heading', heading.pos)"
      >
        {{ heading.text || '未命名标题' }}
      </button>
    </nav>
    <p v-else class="note-yuque-outline__empty">
      在正文中使用标题（标题 1 / 2 / 3）后，这里会自动生成目录大纲，点击即可定位。
    </p>
  </aside>
  <button
    v-else
    type="button"
    class="note-yuque-outline-expand"
    aria-label="展开大纲"
    title="展开大纲"
    @click="emit('update:showOutline', true)"
  >
    <svg
      width="14"
      height="14"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      stroke-width="2"
      stroke-linecap="round"
      stroke-linejoin="round"
      aria-hidden="true"
    >
      <path d="m15 6-6 6 6 6" />
    </svg>
    <span>大纲</span>
  </button>
</template>

<script setup lang="ts">
export interface NoteOutlineHeading {
  pos: number
  level: number
  text: string
}

defineProps<{
  showOutline: boolean
  outline: NoteOutlineHeading[]
}>()

const emit = defineEmits<{
  'update:showOutline': [value: boolean]
  'jump-heading': [pos: number]
}>()
</script>
