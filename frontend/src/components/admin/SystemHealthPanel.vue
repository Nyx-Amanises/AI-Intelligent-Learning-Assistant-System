<template>
  <div class="system-health">
    <div class="health-banner surface">
      <div class="health-banner__left">
        <span class="health-dot" :class="health?.status === 'UP' ? 'is-up' : 'is-down'" />
        <div>
          <strong>系统总体状态：{{ health?.status || (loading ? '检测中…' : '未知') }}</strong>
          <p>聚合 Spring Boot Actuator 探针（MySQL / Redis / Qdrant / 本地 OCR / 磁盘）与 JVM 实时运行指标</p>
        </div>
      </div>
      <div class="health-banner__actions">
        <el-button size="small" :loading="loading" @click="loadHealth">
          <AppIcon v-if="!loading" name="refresh" :size="14" />刷新探针
        </el-button>
      </div>
    </div>

    <div v-if="loading && !health" class="health-state surface">正在采集系统健康探针与运行指标…</div>
    <div v-else-if="error" class="health-state health-state--error surface">
      <span>{{ error }}</span>
      <el-button size="small" @click="loadHealth">重试</el-button>
    </div>

    <template v-else-if="health">
      <div class="health-kpi-grid" aria-label="JVM 运行指标">
        <div class="health-kpi surface">
          <span>已连续运行</span>
          <strong>{{ formatUptime(health.jvm.uptimeSeconds) }}</strong>
        </div>
        <div class="health-kpi surface">
          <span>JVM 已用 / 已分配内存</span>
          <strong>{{ health.jvm.usedMemoryMb }} / {{ health.jvm.totalMemoryMb }} MB</strong>
        </div>
        <div class="health-kpi surface">
          <span>JVM 最大堆内存</span>
          <strong>{{ health.jvm.maxMemoryMb }} MB</strong>
        </div>
        <div class="health-kpi surface">
          <span>可用 CPU 核心</span>
          <strong>{{ health.jvm.availableProcessors }} 核</strong>
        </div>
      </div>

      <section class="health-components surface" aria-label="依赖组件探针明细">
        <header class="health-components__head">
          <h3>依赖组件健康探针（Actuator）</h3>
          <span>OpenAPI 交互文档：本地/开发模式访问 <code>/swagger-ui.html</code> 与 <code>/v3/api-docs</code></span>
        </header>
        <div v-if="!componentEntries.length" class="health-empty">暂无组件明细（可通过 Actuator 探针配置开启）</div>
        <div v-else class="health-card-grid">
          <article v-for="item in componentEntries" :key="item.name" class="health-comp-card">
            <div class="health-comp-card__top">
              <strong>{{ item.label }}</strong>
              <span class="status-pill" :class="item.status === 'UP' ? 'is-ok' : 'is-fail'">
                {{ item.status }}
              </span>
            </div>
            <dl v-if="item.detailPairs.length" class="health-comp-card__details">
              <div v-for="pair in item.detailPairs" :key="pair.key">
                <dt>{{ pair.key }}</dt>
                <dd>{{ pair.value }}</dd>
              </div>
            </dl>
          </article>
        </div>
      </section>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { getAdminSystemHealthApi, type SystemHealthPayload } from '@/api/modules/admin'
import AppIcon from '@/components/AppIcon.vue'
import { getErrorMessage } from '@/utils/errorMessage'

const COMPONENT_LABELS: Record<string, string> = {
  db: 'MySQL 数据库',
  redis: 'Redis 缓存与限流',
  qdrant: 'Qdrant 向量数据库',
  pdfOcr: 'PDF 本地 OCR 引擎（OCRmyPDF）',
  diskSpace: '服务器磁盘空间',
  ping: '应用存活探针',
  livenessState: '存活状态（Liveness）',
  readinessState: '就绪状态（Readiness）',
  mail: 'SMTP 邮件服务'
}

const health = ref<SystemHealthPayload | null>(null)
const loading = ref(false)
const error = ref('')

const formatDetailValue = (key: string, value: unknown): string => {
  if (typeof value === 'number' && (key === 'total' || key === 'free' || key === 'threshold')) {
    return `${(value / (1024 * 1024 * 1024)).toFixed(2)} GB`
  }
  if (key === 'latencyMs' && typeof value === 'number') {
    return `${value} ms`
  }
  if (typeof value === 'boolean') {
    return value ? '是' : '否'
  }
  if (value && typeof value === 'object') {
    return JSON.stringify(value)
  }
  return String(value ?? '—')
}

const componentEntries = computed(() => {
  const comps = health.value?.components || {}
  return Object.entries(comps).map(([name, info]) => {
    const rawDetails = info.details || {}
    const detailPairs = Object.entries(rawDetails)
      .slice(0, 6)
      .map(([key, value]) => ({
        key,
        value: formatDetailValue(key, value)
      }))
    return {
      name,
      label: COMPONENT_LABELS[name] || name,
      status: info.status || 'UNKNOWN',
      detailPairs
    }
  })
})

const formatUptime = (seconds: number) => {
  if (!Number.isFinite(seconds) || seconds < 0) return '—'
  const days = Math.floor(seconds / 86400)
  const hours = Math.floor((seconds % 86400) / 3600)
  const mins = Math.floor((seconds % 3600) / 60)
  if (days > 0) return `${days} 天 ${hours} 小时`
  if (hours > 0) return `${hours} 小时 ${mins} 分钟`
  return `${mins} 分钟 ${seconds % 60} 秒`
}

const loadHealth = async () => {
  loading.value = true
  error.value = ''
  try {
    const res = await getAdminSystemHealthApi()
    health.value = res.data.data as SystemHealthPayload
  } catch (err) {
    error.value = getErrorMessage(err, '获取系统运行健康指标失败')
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  void loadHealth()
})
</script>

<style scoped>
.system-health {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.health-banner {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 18px 20px;
  border-radius: 16px;
}

.health-banner__left {
  display: flex;
  align-items: center;
  gap: 12px;
}

.health-banner__left strong {
  color: var(--text);
  font-size: 15px;
}

.health-banner__left p {
  margin: 4px 0 0;
  color: var(--muted);
  font-size: 12.5px;
}

.health-dot {
  width: 12px;
  height: 12px;
  border-radius: 50%;
  flex-shrink: 0;
}

.health-dot.is-up {
  background: #16a34a;
  box-shadow: 0 0 0 4px rgba(22, 163, 74, 0.16);
}

.health-dot.is-down {
  background: #dc2626;
  box-shadow: 0 0 0 4px rgba(220, 38, 38, 0.16);
}

.health-state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  min-height: 180px;
  border-radius: 16px;
  color: var(--muted);
  font-size: 13.5px;
}

.health-state--error {
  color: var(--red);
}

.health-kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.health-kpi {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 16px 18px;
  border-radius: 14px;
}

.health-kpi span {
  color: var(--muted);
  font-size: 12.5px;
}

.health-kpi strong {
  color: var(--text);
  font-size: 20px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.health-components {
  padding: 20px 22px;
  border-radius: 16px;
}

.health-components__head {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px 16px;
  margin-bottom: 14px;
}

.health-components__head h3 {
  margin: 0;
  color: var(--text);
  font-size: 15px;
}

.health-components__head span {
  color: var(--muted);
  font-size: 12.5px;
}

.health-components__head code {
  padding: 1px 5px;
  border-radius: 4px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
}

.health-empty {
  padding: 32px 0;
  text-align: center;
  color: var(--muted);
  font-size: 13px;
}

.health-card-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 12px;
}

.health-comp-card {
  padding: 14px 16px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--bg);
}

.health-comp-card__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 10px;
}

.health-comp-card__top strong {
  color: var(--text);
  font-size: 13.5px;
}

.status-pill {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 600;
}

.status-pill.is-ok {
  background: rgba(22, 163, 74, 0.12);
  color: #15803d;
}

.status-pill.is-fail {
  background: rgba(220, 38, 38, 0.12);
  color: #dc2626;
}

.health-comp-card__details {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin: 0;
  font-size: 12px;
}

.health-comp-card__details > div {
  display: flex;
  justify-content: space-between;
  gap: 10px;
}

.health-comp-card__details dt {
  color: var(--muted);
}

.health-comp-card__details dd {
  margin: 0;
  color: var(--text-secondary);
  text-align: right;
  word-break: break-all;
}

@media (max-width: 900px) {
  .health-kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
