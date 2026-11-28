<template>
  <section class="flashcard-stage surface" aria-label="记忆闪卡刷背区">
    <div v-if="!card" class="flashcard-stage__done">
      <div class="flashcard-stage__done-icon" aria-hidden="true">
        <AppIcon name="check" :size="26" />
      </div>
      <h2>今日待复习已全部完成</h2>
      <p>已按艾宾浩斯遗忘曲线安排好下一次复习时间。你可以去总结或笔记里一键生成新闪卡，或者手动记一张重点卡片。</p>
      <div class="flashcard-stage__done-actions">
        <el-button type="primary" @click="emit('create')">新建闪卡</el-button>
        <el-button @click="emit('sync')">同步最新错题与知识点</el-button>
      </div>
    </div>

    <template v-else>
      <header class="flashcard-stage__head">
        <div class="flashcard-stage__tags">
          <span class="flashcard-chip flashcard-chip--brand">{{ formatReviewSourceType(card.sourceType) }}</span>
          <span v-if="card.knowledgePoint" class="flashcard-chip">{{ card.knowledgePoint }}</span>
          <span v-if="card.materialTitle" class="flashcard-chip flashcard-chip--muted">{{ card.materialTitle }}</span>
        </div>
        <div class="flashcard-stage__progress">
          <span>留存率约 {{ card.retentionPercent }}%</span>
          <span>剩余 {{ remainingCount }} 张</span>
        </div>
      </header>

      <article class="flashcard-card" :class="{ 'is-flipped': revealed }">
        <div class="flashcard-card__section">
          <span class="flashcard-card__label">正面 · 主动回忆</span>
          <div class="flashcard-card__text">{{ card.frontText }}</div>
          <p v-if="card.hintText && !revealed" class="flashcard-card__hint">提示：{{ card.hintText }}</p>
        </div>

        <div v-if="revealed" class="flashcard-card__divider" aria-hidden="true" />

        <div v-if="revealed" class="flashcard-card__section flashcard-card__section--back">
          <span class="flashcard-card__label">背面 · 答案与解析</span>
          <div class="flashcard-card__text flashcard-card__text--back">{{ card.backText }}</div>
          <p v-if="card.hintText" class="flashcard-card__hint">{{ card.hintText }}</p>
        </div>
      </article>

      <footer class="flashcard-stage__footer">
        <template v-if="!revealed">
          <el-button type="primary" size="large" class="flashcard-reveal-btn" @click="revealed = true">
            显示答案与解析 <kbd>Space</kbd>
          </el-button>
        </template>
        <template v-else>
          <p class="flashcard-rate-tip">根据刚才回忆的流畅度打分，SM-2 算法会自动安排下次复习时间：</p>
          <div class="flashcard-rate-grid">
            <button
              v-for="opt in ratingOptions"
              :key="opt.quality"
              type="button"
              class="flashcard-rate-btn"
              :class="`flashcard-rate-btn--${opt.tone}`"
              :disabled="ratingLoading"
              @click="submitRating(opt.quality)"
            >
              <strong
                >{{ opt.label }} <kbd>{{ opt.shortcut }}</kbd></strong
              >
              <span>{{ opt.hint }}</span>
            </button>
          </div>
        </template>
      </footer>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import type { ReviewCardItem, ReviewRating } from '@/api/modules/review'
import AppIcon from '@/components/AppIcon.vue'
import { buildRatingOptions, formatReviewSourceType } from './reviewHelpers'

const props = defineProps<{
  card: ReviewCardItem | null
  remainingCount: number
  ratingLoading: boolean
}>()

const emit = defineEmits<{
  rate: [cardId: number, quality: ReviewRating]
  create: []
  sync: []
}>()

const revealed = ref(false)

watch(
  () => props.card?.id,
  () => {
    revealed.value = false
  }
)

const ratingOptions = computed(() => (props.card ? buildRatingOptions(props.card) : []))

const submitRating = (quality: ReviewRating) => {
  if (!props.card || props.ratingLoading) return
  emit('rate', props.card.id, quality)
}

const handleKeydown = (event: KeyboardEvent) => {
  if (!props.card || props.ratingLoading) return
  const target = event.target as HTMLElement | null
  if (target && ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName)) return
  if (target?.isContentEditable) return
  if (event.code === 'Space' && !revealed.value) {
    event.preventDefault()
    revealed.value = true
    return
  }
  if (revealed.value && ['1', '2', '3', '4'].includes(event.key)) {
    event.preventDefault()
    submitRating(Number(event.key) as ReviewRating)
  }
}

onMounted(() => window.addEventListener('keydown', handleKeydown))
onUnmounted(() => window.removeEventListener('keydown', handleKeydown))
</script>

<style scoped>
.flashcard-stage {
  padding: 24px;
  border-radius: 20px;
}
.flashcard-stage__head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 18px;
}
.flashcard-stage__tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.flashcard-chip {
  display: inline-flex;
  align-items: center;
  min-height: 28px;
  padding: 0 10px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 12px;
}
.flashcard-chip--brand {
  background: var(--blue-soft);
  color: var(--blue);
  font-weight: 600;
}
.flashcard-chip--muted {
  color: var(--muted);
}
.flashcard-stage__progress {
  display: flex;
  gap: 14px;
  color: var(--muted);
  font-size: 13px;
  font-variant-numeric: tabular-nums;
}
.flashcard-card {
  min-height: 220px;
  padding: 24px;
  border: 1px solid var(--line);
  border-radius: 16px;
  background: var(--bg);
}
.flashcard-card__label {
  display: inline-block;
  margin-bottom: 10px;
  color: var(--muted);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.04em;
}
.flashcard-card__text {
  color: var(--text);
  font-size: 17px;
  line-height: 1.75;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.flashcard-card__text--back {
  font-size: 15px;
  color: var(--text-secondary);
}
.flashcard-card__hint {
  margin: 14px 0 0;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--panel);
  color: var(--muted);
  font-size: 13px;
  line-height: 1.6;
}
.flashcard-card__divider {
  height: 1px;
  margin: 20px 0;
  background: var(--line);
}
.flashcard-stage__footer {
  margin-top: 20px;
}
.flashcard-reveal-btn {
  width: 100%;
  min-height: 48px;
  border-radius: 12px;
  font-size: 15px;
}
.flashcard-reveal-btn kbd,
.flashcard-rate-btn kbd {
  display: inline-block;
  margin-left: 6px;
  padding: 1px 6px;
  border: 1px solid currentColor;
  border-radius: 5px;
  font-family: inherit;
  font-size: 11px;
  opacity: 0.72;
}
.flashcard-rate-tip {
  margin: 0 0 12px;
  color: var(--muted);
  font-size: 13px;
}
.flashcard-rate-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
}
.flashcard-rate-btn {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  min-height: 64px;
  padding: 10px 8px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--panel);
  color: var(--text);
  font: inherit;
  cursor: pointer;
  transition:
    transform 0.15s ease,
    border-color 0.15s ease,
    background-color 0.15s ease;
}
.flashcard-rate-btn strong {
  font-size: 15px;
  font-weight: 600;
}
.flashcard-rate-btn span {
  font-size: 12px;
  color: var(--muted);
}
.flashcard-rate-btn:hover:not(:disabled) {
  transform: translateY(-1px);
}
.flashcard-rate-btn:disabled {
  opacity: 0.55;
  cursor: wait;
}
.flashcard-rate-btn--danger:hover:not(:disabled) {
  border-color: var(--red);
  background: var(--red-soft);
  color: var(--red);
}
.flashcard-rate-btn--warning:hover:not(:disabled) {
  border-color: #d97706;
  background: rgb(217 119 6 / 10%);
  color: #b45309;
}
.flashcard-rate-btn--brand:hover:not(:disabled) {
  border-color: var(--blue);
  background: var(--blue-soft);
  color: var(--blue);
}
.flashcard-rate-btn--success:hover:not(:disabled) {
  border-color: var(--brand);
  background: var(--brand-light);
  color: var(--brand);
}
.flashcard-stage__done {
  display: grid;
  justify-items: center;
  padding: 28px 16px;
  text-align: center;
}
.flashcard-stage__done-icon {
  display: grid;
  place-items: center;
  width: 56px;
  height: 56px;
  margin-bottom: 14px;
  border-radius: 16px;
  background: var(--brand-light);
  color: var(--brand);
}
.flashcard-stage__done h2 {
  margin: 0;
  color: var(--text);
  font-size: 20px;
}
.flashcard-stage__done p {
  max-width: 460px;
  margin: 10px 0 20px;
  color: var(--muted);
  font-size: 14px;
  line-height: 1.7;
}
.flashcard-stage__done-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 10px;
}
@media (max-width: 760px) {
  .flashcard-stage {
    padding: 16px;
    border-radius: 16px;
  }
  .flashcard-card {
    padding: 16px;
  }
  .flashcard-rate-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .flashcard-reveal-btn kbd,
  .flashcard-rate-btn kbd {
    display: none;
  }
}
</style>
