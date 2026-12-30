<template>
  <el-popover
    v-if="visible"
    v-model:visible="popoverVisible"
    trigger="click"
    placement="bottom-end"
    :width="320"
    popper-class="topbar-task-popper"
  >
    <template #reference>
      <button
        type="button"
        class="task-capsule"
        :class="{
          'task-capsule--running': activeTasks.length > 0,
          'task-capsule--done': activeTasks.length === 0 && recentDone.length > 0 && !hasRecentFailed,
          'task-capsule--error': activeTasks.length === 0 && hasRecentFailed
        }"
        :aria-label="capsuleAriaLabel"
      >
        <span class="task-capsule__dot" aria-hidden="true" />
        <span class="task-capsule__label">{{ capsuleLabel }}</span>
      </button>
    </template>

    <div class="task-popover">
      <div class="task-popover__head">
        <strong>后台任务</strong>
        <button type="button" class="task-popover__link" @click="goTaskCenter">全部任务</button>
      </div>

      <ul class="task-popover__list">
        <li v-for="item in displayTasks" :key="item.id" class="task-popover__item">
          <button type="button" class="task-popover__row" @click="openTask(item)">
            <span class="task-popover__main">
              <strong>{{ formatTaskType(item.taskType) }}</strong>
              <small>{{ item.bizTitle || `任务 #${item.id}` }}</small>
            </span>
            <span class="task-popover__status" :class="`is-${statusTone(item.status)}`">
              {{ statusText(item) }}
            </span>
          </button>
          <button
            v-if="['SUMMARY', 'QUESTION_GENERATE'].includes(item.taskType) && canCancelAiTask(item)"
            type="button"
            class="task-popover__link"
            :disabled="cancellingId !== null"
            :aria-label="`取消任务：${item.bizTitle || item.id}`"
            @click="cancelGeneration(item.id, item.taskType)"
          >取消任务</button>
        </li>
      </ul>

      <div v-if="!activeTasks.length && recentDone.length" class="task-popover__foot">
        <button type="button" class="task-popover__clear" @click="clearRecentDone">清除已完成提醒</button>
      </div>
    </div>
  </el-popover>
</template>

<script setup lang="ts">
import { computed, h, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElNotification } from 'element-plus'
import { useRouter, type RouteLocationRaw } from 'vue-router'
import { getAiTaskPageApi, type AiTaskPageItem, type AiTaskPagePayload } from '@/api/modules/ai'
import { useUserStore } from '@/stores/user'
import { formatTaskType } from '@/utils/labels'
import { canCancelAiTask } from '@/utils/aiTask'
import { useGenerationCancellation } from '@/composables/useGenerationCancellation'

const ACTIVE_STATUSES = new Set(['PENDING', 'RUNNING'])
const ACTIVE_POLL_MS = 4000
const IDLE_POLL_MS = 25000
const RECENT_TTL_MS = 60000

const router = useRouter()
const userStore = useUserStore()

const popoverVisible = ref(false)
const activeTasks = ref<AiTaskPageItem[]>([])
const recentDone = ref<Array<AiTaskPageItem & { completedAt: number }>>([])
const trackedActive = new Map<number, AiTaskPageItem>()

let pollTimer: number | null = null
let pruneTimer: number | null = null
let disposed = false
let inFlight = false
let requestVersion = 0
const { cancellingId, cancelGeneration } = useGenerationCancellation((task) => {
  ++requestVersion
  trackedActive.delete(task.id)
  activeTasks.value = activeTasks.value.filter(item => item.id !== task.id)
  if (!activeTasks.value.length) popoverVisible.value = false
})

const visible = computed(() => Boolean(userStore.token) && (activeTasks.value.length > 0 || recentDone.value.length > 0))
const hasRecentFailed = computed(() =>
  recentDone.value.some((item) => String(item.status).toUpperCase() === 'FAILED')
)
const displayTasks = computed<AiTaskPageItem[]>(() => {
  const seen = new Set<number>()
  const merged: AiTaskPageItem[] = []
  for (const item of [...activeTasks.value, ...recentDone.value]) {
    if (seen.has(item.id)) continue
    seen.add(item.id)
    merged.push(item)
  }
  return merged.slice(0, 6)
})

const capsuleLabel = computed(() => {
  if (activeTasks.value.length > 0) {
    return `${activeTasks.value.length} 个任务进行中`
  }
  if (hasRecentFailed.value) {
    return '有任务执行失败'
  }
  return `${recentDone.value.length} 个任务已完成`
})

const capsuleAriaLabel = computed(() => `${capsuleLabel.value}，点击查看详情`)

const statusTone = (status: string) => {
  const upper = String(status || '').toUpperCase()
  if (ACTIVE_STATUSES.has(upper)) return 'running'
  if (upper === 'SUCCESS') return 'success'
  if (upper === 'FAILED') return 'error'
  return 'muted'
}

const statusText = (item: AiTaskPageItem) => {
  const upper = String(item.status || '').toUpperCase()
  if (upper === 'PENDING') return '排队中'
  if (upper === 'RUNNING') {
    const rate = Math.round(Number(item.progressRate) || 0)
    return rate > 0 && rate < 100 ? `${rate}%` : '处理中'
  }
  if (upper === 'SUCCESS') return '已完成 · 查看'
  if (upper === 'FAILED') return '失败 · 详情'
  return '查看'
}

const resolveTaskTarget = (item: AiTaskPageItem): RouteLocationRaw => {
  const status = String(item.status || '').toUpperCase()
  if (status === 'FAILED') {
    return { path: '/ai-tasks', query: { taskId: String(item.id) } }
  }
  const bizId = item.bizId ? String(item.bizId) : undefined
  switch (String(item.taskType || '').toUpperCase()) {
    case 'SUMMARY':
      return { path: '/summary', query: bizId ? { materialId: bizId } : undefined }
    case 'QUESTION_GENERATE':
      return { path: '/quiz', query: bizId ? { materialId: bizId } : undefined }
    case 'PRACTICE_REVIEW':
      return { path: '/practice', query: bizId ? { sessionId: bizId } : undefined }
    case 'EMBEDDING':
      return { path: '/materials', query: bizId ? { view: 'library', materialId: bizId } : { view: 'library' } }
    case 'PDF_OCR':
      return { path: '/resources', query: bizId ? { resourceId: bizId } : undefined }
    default:
      return { path: '/ai-tasks', query: { taskId: String(item.id) } }
  }
}

const notifyCompletion = (item: AiTaskPageItem) => {
  const isSuccess = String(item.status || '').toUpperCase() === 'SUCCESS'
  const typeLabel = formatTaskType(item.taskType)
  const subject = item.bizTitle ? `《${item.bizTitle}》` : `任务 #${item.id}`
  const target = resolveTaskTarget(item)
  const notification = ElNotification({
    title: isSuccess ? `${typeLabel}已完成` : `${typeLabel}失败`,
    type: isSuccess ? 'success' : 'error',
    duration: 6500,
    position: 'bottom-right',
    message: h('div', { style: 'display:flex;flex-direction:column;gap:6px;font-size:13px;' }, [
      h('span', isSuccess ? `${subject}已就绪。` : item.errorMessage || `${subject}未能完成，可前往任务中心重试。`),
      h(
        'button',
        {
          type: 'button',
          style:
            'align-self:flex-start;padding:0;border:0;background:transparent;color:var(--nav-active,#1677ff);font:inherit;font-weight:600;cursor:pointer;',
          onClick: () => {
            notification.close()
            recentDone.value = recentDone.value.filter((entry) => entry.id !== item.id)
            void router.push(target)
          }
        },
        isSuccess ? '立即查看结果 →' : '前往任务中心 →'
      )
    ])
  })
}

const openTask = (item: AiTaskPageItem) => {
  popoverVisible.value = false
  recentDone.value = recentDone.value.filter((entry) => entry.id !== item.id)
  void router.push(resolveTaskTarget(item))
}

const goTaskCenter = () => {
  popoverVisible.value = false
  recentDone.value = []
  void router.push('/ai-tasks')
}

const clearRecentDone = () => {
  recentDone.value = []
  popoverVisible.value = false
}

const pruneExpiredDone = () => {
  const now = Date.now()
  recentDone.value = recentDone.value.filter((item) => now - item.completedAt < RECENT_TTL_MS)
}

const clearTimers = () => {
  if (pollTimer !== null) {
    window.clearTimeout(pollTimer)
    pollTimer = null
  }
}

const scheduleNext = () => {
  clearTimers()
  if (disposed || !userStore.token || document.hidden) return
  const delay = activeTasks.value.length > 0 ? ACTIVE_POLL_MS : IDLE_POLL_MS
  pollTimer = window.setTimeout(() => {
    void pollTasks()
  }, delay)
}

const pollTasks = async () => {
  if (disposed || inFlight || !userStore.token || document.hidden) return
  inFlight = true
  const version = requestVersion
  try {
    const res = await getAiTaskPageApi({ current: 1, size: 12 })
    if (disposed || !userStore.token || version !== requestVersion) return
    const payload = res.data?.data as AiTaskPagePayload | undefined
    const records = Array.isArray(payload?.records) ? payload.records : []
    const byId = new Map(records.map((item) => [item.id, item]))
    const nextActive = records.filter((item) => ACTIVE_STATUSES.has(String(item.status).toUpperCase()))

    for (const [id, prev] of trackedActive.entries()) {
      const latest = byId.get(id)
      if (!latest) {
        trackedActive.delete(id)
        continue
      }
      const upper = String(latest.status).toUpperCase()
      if (!ACTIVE_STATUSES.has(upper)) {
        trackedActive.delete(id)
        if (upper === 'SUCCESS' || upper === 'FAILED') {
          const mergedItem = { ...prev, ...latest, completedAt: Date.now() }
          recentDone.value = [mergedItem, ...recentDone.value.filter((entry) => entry.id !== id)].slice(0, 5)
          notifyCompletion(mergedItem)
        }
      }
    }

    for (const item of nextActive) {
      trackedActive.set(item.id, item)
    }
    activeTasks.value = nextActive
    pruneExpiredDone()
  } catch {
    // 静默忽略后台轮询偶发失败，避免打断主流程
  } finally {
    inFlight = false
    scheduleNext()
  }
}

const handleVisibilityChange = () => {
  if (document.hidden) {
    clearTimers()
  } else if (userStore.token) {
    void pollTasks()
  }
}

const handleTaskSubmitted = () => {
  if (userStore.token) void pollTasks()
}

watch(
  () => userStore.token,
  (token) => {
    ++requestVersion
    clearTimers()
    trackedActive.clear()
    activeTasks.value = []
    recentDone.value = []
    if (token) void pollTasks()
  },
  { immediate: true }
)

onMounted(() => {
  document.addEventListener('visibilitychange', handleVisibilityChange)
  window.addEventListener('xingyue:task-submitted', handleTaskSubmitted)
  pruneTimer = window.setInterval(pruneExpiredDone, 10000)
})

onBeforeUnmount(() => {
  disposed = true
  clearTimers()
  if (pruneTimer !== null) window.clearInterval(pruneTimer)
  document.removeEventListener('visibilitychange', handleVisibilityChange)
  window.removeEventListener('xingyue:task-submitted', handleTaskSubmitted)
})
</script>

<style scoped>
.task-capsule {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 32px;
  padding: 0 11px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: var(--panel);
  color: var(--text);
  font: inherit;
  font-size: 12.5px;
  font-weight: 550;
  white-space: nowrap;
  cursor: pointer;
  transition:
    border-color var(--duration-fast) ease,
    background-color var(--duration-fast) ease;
}

.task-capsule--running {
  border-color: color-mix(in srgb, var(--nav-active, #1677ff) 36%, var(--line));
  background: var(--nav-active-soft, #eef5ff);
  color: var(--nav-active, #1677ff);
}

.task-capsule--done {
  border-color: color-mix(in srgb, #16a34a 36%, var(--line));
  background: color-mix(in srgb, #16a34a 10%, var(--panel));
  color: #15803d;
}

.task-capsule--error {
  border-color: color-mix(in srgb, #ef4444 38%, var(--line));
  background: color-mix(in srgb, #ef4444 10%, var(--panel));
  color: #dc2626;
}

.task-capsule__dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: currentColor;
  flex-shrink: 0;
}

.task-capsule--running .task-capsule__dot {
  animation: task-capsule-pulse 1.5s ease-in-out infinite;
}

@keyframes task-capsule-pulse {
  0%,
  100% {
    opacity: 1;
    transform: scale(1);
  }
  50% {
    opacity: 0.4;
    transform: scale(0.75);
  }
}

.task-popover__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
  font-size: 13.5px;
}

.task-popover__link,
.task-popover__clear {
  padding: 2px 6px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--nav-active, #1677ff);
  font: inherit;
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
}

.task-popover__link:hover,
.task-popover__clear:hover {
  background: var(--bg-secondary);
}

.task-popover__list {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.task-popover__item {
  display: flex;
  align-items: center;
}

.task-popover__item .task-popover__link {
  flex: none;
}

.task-popover__row {
  min-width: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  width: 100%;
  padding: 8px 10px;
  border: 0;
  border-radius: 10px;
  background: transparent;
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
  transition: background-color var(--duration-fast) ease;
}

.task-popover__row:hover {
  background: var(--bg-secondary);
}

.task-popover__main {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
  flex: 1;
}

.task-popover__main strong {
  color: var(--text);
  font-size: 13px;
  font-weight: 600;
}

.task-popover__main small {
  overflow: hidden;
  color: var(--muted);
  font-size: 11.5px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.task-popover__status {
  flex-shrink: 0;
  font-size: 12px;
  font-weight: 600;
}

.task-popover__status.is-running {
  color: var(--nav-active, #1677ff);
}

.task-popover__status.is-success {
  color: #16a34a;
}

.task-popover__status.is-error {
  color: #dc2626;
}

.task-popover__foot {
  display: flex;
  justify-content: flex-end;
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px solid var(--line);
}

@media (max-width: 960px) {
  .task-capsule__label {
    max-width: 96px;
    overflow: hidden;
    text-overflow: ellipsis;
  }
}
</style>
