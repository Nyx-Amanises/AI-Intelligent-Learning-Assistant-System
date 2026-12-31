<template>
  <div class="profiles-panel">
    <!-- 顶部全局运行策略与资料自动化开关（完全兼容现有业务流程） -->
    <section class="global-policy surface" aria-labelledby="policy-title">
      <div class="global-policy__row">
        <div class="global-policy__info">
          <h2 id="policy-title">全站 AI 运行模式</h2>
          <p>{{ modeDescription }}</p>
          <p>已有向量集合时，启用或切换真实向量模型会发送一次简短测试请求。维度不匹配时保留原配置和索引。</p>
        </div>
        <div class="segmented-pills" role="radiogroup" aria-label="AI 运行模式">
          <button
            v-for="mode in USAGE_MODES"
            :key="mode.value"
            type="button"
            role="radio"
            :aria-checked="usageMode === mode.value"
            :class="{ 'is-active': usageMode === mode.value }"
            :disabled="savingGeneral"
            @click="changeUsageMode(mode.value)"
          >
            {{ mode.label }}
          </button>
        </div>
      </div>

      <div class="global-policy__switches">
        <label class="policy-switch">
          <div>
            <strong>解析后自动生成总结</strong>
            <small>资料解析完成自动生成学习总结</small>
          </div>
          <el-switch
            v-model="generalForm.autoSummary"
            :disabled="savingGeneral"
            @change="saveGeneralSettings"
          />
        </label>
        <label class="policy-switch">
          <div>
            <strong>解析后自动生成向量</strong>
            <small>用于语义检索，未配置向量模型时自动跳过</small>
          </div>
          <el-switch
            v-model="generalForm.autoEmbedding"
            :disabled="savingGeneral"
            @change="saveGeneralSettings"
          />
        </label>
      </div>
    </section>

    <!-- 多套 API Key 档案列表 -->
    <section class="profiles-list-card surface" aria-labelledby="profiles-title">
      <header class="profiles-list-card__head">
        <div class="profiles-list-card__left">
          <h2 id="profiles-title">模型与 API Key 档案</h2>
          <div class="segmented-pills" role="group" aria-label="按模型类型筛选">
            <button type="button" :class="{ 'is-active': typeFilter === 'ALL' }" @click="typeFilter = 'ALL'">
              全部 ({{ profiles.length }})
            </button>
            <button type="button" :class="{ 'is-active': typeFilter === 'CHAT' }" @click="typeFilter = 'CHAT'">
              对话模型 ({{ chatCount }})
            </button>
            <button type="button" :class="{ 'is-active': typeFilter === 'EMBEDDING' }" @click="typeFilter = 'EMBEDDING'">
              向量模型 ({{ embeddingCount }})
            </button>
          </div>
        </div>
        <el-button type="primary" size="small" @click="openCreateDialog">
          <AppIcon name="plus" :size="15" />新增配置档案
        </el-button>
      </header>

      <div v-if="loading && !profiles.length" class="profiles-state">正在读取模型配置档案…</div>
      <div v-else-if="loadError && !profiles.length" class="profiles-state profiles-state--err">
        <span>{{ loadError }}</span>
        <el-button size="small" @click="loadAll">重试</el-button>
      </div>
      <div v-else-if="!filteredProfiles.length" class="profiles-state">
        <span>还没有配置档案，点击右上角「新增配置档案」添加上游模型与 API Key。</span>
      </div>

      <div v-else class="profile-grid">
        <article
          v-for="item in filteredProfiles"
          :key="item.id"
          class="profile-item"
          :class="{ 'is-active': item.active, 'is-disabled': !item.enabled }"
        >
          <div class="profile-item__top">
            <div class="profile-item__title-group">
              <span class="type-pill" :class="item.profileType === 'EMBEDDING' ? 'is-embed' : 'is-chat'">
                {{ item.profileType === 'EMBEDDING' ? '向量' : '对话' }}
              </span>
              <h3 :title="item.name">{{ item.name }}</h3>
              <span v-if="item.active" class="active-badge">当前生效</span>
              <span v-else-if="!item.enabled" class="disabled-badge">已停用</span>
            </div>
            <el-switch
              :model-value="item.enabled"
              size="small"
              :disabled="item.active || busyId === item.id"
              :title="item.active ? '当前生效的配置请先切换后再停用' : '启用或停用此配置'"
              @change="(val: string | number | boolean) => handleToggle(item, Boolean(val))"
            />
          </div>

          <dl class="profile-item__meta">
            <div>
              <dt>模型</dt>
              <dd>
                <strong>{{ item.modelName }}</strong>
                <span class="provider-chip">{{ formatProvider(item.providerType) }}</span>
              </dd>
            </div>
            <div>
              <dt>API Key</dt>
              <dd>
                <code class="key-preview" :title="item.apiKeyPreview">{{ item.apiKeyPreview }}</code>
              </dd>
            </div>
            <div>
              <dt>接口地址</dt>
              <dd class="is-url" :title="item.endpoint">{{ item.endpoint || '接口地址无效' }}</dd>
            </div>
            <div v-if="item.inputPricePerMillion > 0 || item.outputPricePerMillion > 0">
              <dt>参考单价</dt>
              <dd class="is-mono">
                输入 ${{ item.inputPricePerMillion }}/1M · 输出 ${{ item.outputPricePerMillion }}/1M
              </dd>
            </div>
          </dl>

          <p v-if="item.remark" class="profile-item__remark">{{ item.remark }}</p>

          <p
            v-if="testResults[item.id]"
            class="profile-item__test"
            role="status"
            :class="{ 'is-err': !testResults[item.id].ok }"
          >
            {{ testResults[item.id].message }}
          </p>

          <footer class="profile-item__actions">
            <el-button
              v-if="!item.active"
              size="small"
              type="primary"
              plain
              :disabled="!item.enabled || busyId === item.id"
              :loading="activatingId === item.id"
              @click="handleActivate(item)"
            >
              设为当前
            </el-button>
            <el-button
              size="small"
              :loading="testingId === item.id"
              :disabled="busyId !== null && testingId !== item.id"
              @click="handleTest(item)"
            >
              测试连通
            </el-button>
            <el-button size="small" :disabled="busyId === item.id" @click="openEditDialog(item)">编辑</el-button>
            <el-button
              size="small"
              type="danger"
              text
              :disabled="item.active || busyId === item.id"
              @click="handleDelete(item)"
            >
              删除
            </el-button>
          </footer>
        </article>
      </div>
    </section>

    <!-- 新增 / 编辑档案弹窗 -->
    <el-dialog
      v-model="dialogVisible"
      :title="editingId ? '编辑模型配置档案' : '新增模型配置档案'"
      width="min(560px, 94vw)"
      append-to-body
      destroy-on-close
    >
      <el-form label-position="top" :model="dialogForm" @submit.prevent="submitDialog">
        <div class="dialog-grid">
          <el-form-item label="配置名称" required>
            <el-input v-model="dialogForm.name" maxlength="100" placeholder="例如：DeepSeek 主力对话" />
          </el-form-item>
          <el-form-item label="模型类型" required>
            <el-select
              v-model="dialogForm.profileType"
              :disabled="Boolean(editingId)"
              style="width: 100%"
              @change="onProfileTypeChange"
            >
              <el-option label="对话模型 (Chat)" value="CHAT" />
              <el-option label="向量模型 (Embedding)" value="EMBEDDING" />
            </el-select>
          </el-form-item>

          <el-form-item label="服务提供方" required>
            <el-select v-model="dialogForm.providerType" style="width: 100%" @change="applyProviderPreset">
              <template v-if="dialogForm.profileType === 'CHAT'">
                <el-option label="OpenAI / 兼容服务" value="OPENAI_COMPATIBLE" />
                <el-option label="DeepSeek" value="DEEPSEEK" />
                <el-option label="豆包（火山方舟）" value="DOUBAO_ARK" />
              </template>
              <template v-else>
                <el-option label="OpenAI / 兼容向量服务" value="OPENAI_COMPATIBLE" />
                <el-option label="豆包（火山方舟多模态向量）" value="ARK_MULTIMODAL_TEXT" />
              </template>
            </el-select>
          </el-form-item>

          <el-form-item label="模型名称" required>
            <el-input
              v-model="dialogForm.modelName"
              maxlength="120"
              :placeholder="dialogForm.profileType === 'CHAT' ? '例如：deepseek-chat / gpt-4o-mini' : '例如：text-embedding-3-small'"
            />
          </el-form-item>
        </div>

        <el-form-item label="服务地址 (Base URL)" required>
          <el-input v-model="dialogForm.baseUrl" placeholder="例如：https://api.deepseek.com" spellcheck="false" />
        </el-form-item>

        <el-form-item label="接口路径 (API Path)">
          <el-input
            v-model="dialogForm.apiPath"
            :placeholder="dialogForm.profileType === 'CHAT' ? '/v1/chat/completions' : '/v1/embeddings'"
            spellcheck="false"
          />
        </el-form-item>

        <el-form-item :label="editingId ? 'API Key（留空保持现有密钥）' : 'API Key'" :required="!editingId">
          <el-input
            v-model="dialogForm.apiKey"
            type="password"
            show-password
            autocomplete="new-password"
            :placeholder="editingId ? `当前密钥：${editingPreview}` : '粘贴上游服务商提供的 API Key'"
          />
        </el-form-item>

        <div class="dialog-grid">
          <el-form-item label="输入单价 ($ / 1M Tokens)">
            <el-input-number v-model="dialogForm.inputPricePerMillion" :min="0" :precision="4" :step="0.05" style="width: 100%" />
          </el-form-item>
          <el-form-item label="输出单价 ($ / 1M Tokens)">
            <el-input-number v-model="dialogForm.outputPricePerMillion" :min="0" :precision="4" :step="0.1" style="width: 100%" />
          </el-form-item>
        </div>

        <el-form-item label="备注">
          <el-input v-model="dialogForm.remark" maxlength="255" placeholder="选填，如账户归属或用途说明" />
        </el-form-item>

        <el-checkbox v-if="!editingId" v-model="dialogForm.setActive">保存后立即设为当前生效配置</el-checkbox>
      </el-form>

      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="dialogSaving" @click="submitDialog">保存档案</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  activateAiProfileApi,
  createAiProfileApi,
  deleteAiProfileApi,
  getGlobalAiConfigApi,
  listAiProfilesApi,
  testAiProfileApi,
  toggleAiProfileApi,
  updateAiProfileApi,
  updateGlobalAiConfigApi,
  type AiConfigResponse,
  type AiModelProfileItem,
  type AiModelProfilePayload,
  type AiProfileType
} from '@/api/modules/ai'
import AppIcon from '@/components/AppIcon.vue'
import { joinAiEndpointUrl } from '@/utils/aiEndpoint'
import { confirmDanger } from '@/utils/confirm'
import { getErrorMessage } from '@/utils/errorMessage'

type UsageMode = 'LIVE' | 'MOCK' | 'OFF'

const USAGE_MODES: { value: UsageMode; label: string }[] = [
  { value: 'LIVE', label: '真实模型' },
  { value: 'MOCK', label: '演示模式' },
  { value: 'OFF', label: '关闭 AI' }
]

const generalForm = reactive({
  enabled: true,
  mockMode: false,
  autoSummary: true,
  autoEmbedding: true
})
const savingGeneral = ref(false)

const usageMode = computed<UsageMode>(() => {
  if (!generalForm.enabled) return 'OFF'
  return generalForm.mockMode ? 'MOCK' : 'LIVE'
})

const modeDescription = computed(() => {
  if (usageMode.value === 'OFF') return '已关闭全站 AI 生成与检索功能，仅保留基础阅读与本地练习。'
  if (usageMode.value === 'MOCK') return '当前为演示模式，使用本地模拟数据返回，不消耗真实上游 API 额度。'
  return '全站学习助手、总结、出题、判分与向量检索均使用下方标记为「当前生效」的模型档案。'
})

const profiles = ref<AiModelProfileItem[]>([])
const loading = ref(false)
const loadError = ref('')
const typeFilter = ref<'ALL' | AiProfileType>('ALL')
const busyId = ref<number | null>(null)
const activatingId = ref<number | null>(null)
const testingId = ref<number | null>(null)
const testResults = reactive<Record<number, { ok: boolean; message: string }>>({})

const chatCount = computed(() => profiles.value.filter((p) => p.profileType === 'CHAT').length)
const embeddingCount = computed(() => profiles.value.filter((p) => p.profileType === 'EMBEDDING').length)
const filteredProfiles = computed(() => profiles.value
  .filter((p) => typeFilter.value === 'ALL' || p.profileType === typeFilter.value)
  .map((p) => ({ ...p, endpoint: joinAiEndpointUrl(p.baseUrl || '', p.apiPath || '') })))

const dialogVisible = ref(false)
const dialogSaving = ref(false)
const editingId = ref<number | null>(null)
const editingPreview = ref('')
const dialogForm = reactive<AiModelProfilePayload>({
  name: '',
  profileType: 'CHAT',
  providerType: 'OPENAI_COMPATIBLE',
  baseUrl: 'https://api.openai.com',
  apiPath: '/v1/chat/completions',
  modelName: '',
  apiKey: '',
  enabled: true,
  setActive: true,
  inputPricePerMillion: 0,
  outputPricePerMillion: 0,
  remark: ''
})

const formatProvider = (code: string) => {
  const map: Record<string, string> = {
    OPENAI_COMPATIBLE: 'OpenAI 兼容',
    DEEPSEEK: 'DeepSeek',
    DOUBAO_ARK: '豆包 · 火山方舟',
    ARK_MULTIMODAL_TEXT: '火山方舟向量'
  }
  return map[code] || code
}

async function loadAll() {
  loading.value = true
  loadError.value = ''
  try {
    const [cfgRes, profRes] = await Promise.all([getGlobalAiConfigApi(), listAiProfilesApi()])
    const cfg = (cfgRes.data?.data || {}) as AiConfigResponse
    generalForm.enabled = cfg.enabled !== false
    generalForm.mockMode = Boolean(cfg.mockMode)
    generalForm.autoSummary = cfg.autoSummary !== false
    generalForm.autoEmbedding = cfg.autoEmbedding !== false
    profiles.value = profRes.data?.data || []
  } catch (err) {
    loadError.value = getErrorMessage(err, '无法加载 AI 配置档案')
  } finally {
    loading.value = false
  }
}

async function saveGeneralSettings() {
  savingGeneral.value = true
  try {
    await updateGlobalAiConfigApi({
      updateScope: 'GENERAL',
      enabled: generalForm.enabled,
      mockMode: generalForm.mockMode,
      autoSummary: generalForm.autoSummary,
      autoEmbedding: generalForm.autoEmbedding
    })
    ElMessage.success('运行策略已保存')
  } catch (err) {
    ElMessage.error(getErrorMessage(err, '保存失败'))
    await loadAll()
  } finally {
    savingGeneral.value = false
  }
}

function changeUsageMode(mode: UsageMode) {
  if (usageMode.value === mode || savingGeneral.value) return
  generalForm.enabled = mode !== 'OFF'
  generalForm.mockMode = mode === 'MOCK'
  void saveGeneralSettings()
}

function openCreateDialog() {
  editingId.value = null
  editingPreview.value = ''
  dialogForm.name = ''
  dialogForm.profileType = typeFilter.value === 'EMBEDDING' ? 'EMBEDDING' : 'CHAT'
  dialogForm.providerType = 'OPENAI_COMPATIBLE'
  dialogForm.baseUrl = 'https://api.openai.com'
  dialogForm.apiPath = dialogForm.profileType === 'EMBEDDING' ? '/v1/embeddings' : '/v1/chat/completions'
  dialogForm.modelName = ''
  dialogForm.apiKey = ''
  dialogForm.enabled = true
  dialogForm.setActive = false
  dialogForm.inputPricePerMillion = 0
  dialogForm.outputPricePerMillion = 0
  dialogForm.remark = ''
  dialogVisible.value = true
}

function openEditDialog(item: AiModelProfileItem) {
  editingId.value = item.id
  editingPreview.value = item.apiKeyPreview
  dialogForm.name = item.name
  dialogForm.profileType = item.profileType
  dialogForm.providerType = item.providerType
  dialogForm.baseUrl = item.baseUrl
  dialogForm.apiPath = item.apiPath
  dialogForm.modelName = item.modelName
  dialogForm.apiKey = ''
  dialogForm.enabled = item.enabled
  dialogForm.setActive = item.active
  dialogForm.inputPricePerMillion = Number(item.inputPricePerMillion) || 0
  dialogForm.outputPricePerMillion = Number(item.outputPricePerMillion) || 0
  dialogForm.remark = item.remark || ''
  dialogVisible.value = true
}

function onProfileTypeChange() {
  dialogForm.providerType = 'OPENAI_COMPATIBLE'
  applyProviderPreset()
}

function applyProviderPreset() {
  if (dialogForm.profileType === 'CHAT') {
    if (dialogForm.providerType === 'DEEPSEEK') {
      dialogForm.baseUrl = 'https://api.deepseek.com'
      dialogForm.apiPath = '/v1/chat/completions'
      if (!dialogForm.modelName) dialogForm.modelName = 'deepseek-chat'
    } else if (dialogForm.providerType === 'DOUBAO_ARK') {
      dialogForm.baseUrl = 'https://ark.cn-beijing.volces.com'
      dialogForm.apiPath = '/api/v3/chat/completions'
    } else {
      dialogForm.apiPath = '/v1/chat/completions'
    }
  } else {
    if (dialogForm.providerType === 'ARK_MULTIMODAL_TEXT') {
      dialogForm.baseUrl = 'https://ark.cn-beijing.volces.com'
      dialogForm.apiPath = '/api/v3/embeddings/multimodal'
    } else {
      dialogForm.apiPath = '/v1/embeddings'
    }
  }
}

async function submitDialog() {
  if (!dialogForm.name.trim() || !dialogForm.modelName.trim() || !dialogForm.baseUrl.trim()) {
    ElMessage.warning('请完整填写配置名称、服务地址与模型名称')
    return
  }
  if (!editingId.value && !dialogForm.apiKey?.trim()) {
    ElMessage.warning('新增档案请填写 API Key')
    return
  }
  dialogSaving.value = true
  try {
    const payload: AiModelProfilePayload = {
      name: dialogForm.name.trim(),
      profileType: dialogForm.profileType,
      providerType: dialogForm.providerType,
      baseUrl: dialogForm.baseUrl.trim(),
      apiPath: dialogForm.apiPath?.trim() || undefined,
      modelName: dialogForm.modelName.trim(),
      apiKey: dialogForm.apiKey?.trim() || undefined,
      enabled: dialogForm.enabled,
      setActive: dialogForm.setActive,
      inputPricePerMillion: dialogForm.inputPricePerMillion || 0,
      outputPricePerMillion: dialogForm.outputPricePerMillion || 0,
      remark: dialogForm.remark?.trim() || undefined
    }
    if (editingId.value) {
      await updateAiProfileApi(editingId.value, payload)
      delete testResults[editingId.value]
      ElMessage.success('配置档案已更新')
    } else {
      await createAiProfileApi(payload)
      ElMessage.success('配置档案已创建')
    }
    dialogVisible.value = false
    await loadAll()
  } catch (err) {
    ElMessage.error(getErrorMessage(err, '保存失败'))
  } finally {
    dialogSaving.value = false
  }
}

async function handleToggle(item: AiModelProfileItem, enabled: boolean) {
  busyId.value = item.id
  try {
    await toggleAiProfileApi(item.id, enabled)
    ElMessage.success(enabled ? '已启用配置' : '已停用配置')
    await loadAll()
  } catch (err) {
    ElMessage.error(getErrorMessage(err, '切换启停失败'))
  } finally {
    busyId.value = null
  }
}

async function handleActivate(item: AiModelProfileItem) {
  busyId.value = item.id
  activatingId.value = item.id
  try {
    await activateAiProfileApi(item.id)
    ElMessage.success(`已切换「${item.name}」为当前生效配置`)
    await loadAll()
  } catch (err) {
    ElMessage.error(getErrorMessage(err, '切换生效配置失败'))
  } finally {
    busyId.value = null
    activatingId.value = null
  }
}

async function handleTest(item: AiModelProfileItem) {
  busyId.value = item.id
  testingId.value = item.id
  delete testResults[item.id]
  try {
    const res = await testAiProfileApi(item.id)
    const d = res.data.data
    testResults[item.id] = {
      ok: true,
      message: `连接成功 · ${d.latencyMs}ms · ${d.replyPreview || '响应正常'}`
    }
    ElMessage.success(`「${item.name}」连接成功，耗时 ${d.latencyMs} ms`)
  } catch (err) {
    testResults[item.id] = {
      ok: false,
      message: getErrorMessage(err, '连通性测试失败')
    }
    ElMessage.error(`「${item.name}」连接失败，请查看档案中的错误信息`)
  } finally {
    busyId.value = null
    testingId.value = null
  }
}

async function handleDelete(item: AiModelProfileItem) {
  const ok = await confirmDanger(`删除后「${item.name}」的密钥将无法恢复，确定删除吗？`, {
    title: '删除配置档案',
    confirmText: '确认删除'
  })
  if (!ok) return
  busyId.value = item.id
  try {
    await deleteAiProfileApi(item.id)
    ElMessage.success('配置档案已删除')
    await loadAll()
  } catch (err) {
    ElMessage.error(getErrorMessage(err, '删除失败'))
  } finally {
    busyId.value = null
  }
}

onMounted(() => {
  void loadAll()
})
</script>

<style scoped>
.profiles-panel {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.global-policy {
  padding: 20px 24px;
  border-radius: 16px;
}

.global-policy__row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px 20px;
}

.global-policy__info h2 {
  margin: 0;
  color: var(--text);
  font-size: 15.5px;
  font-weight: 600;
}

.global-policy__info p {
  margin: 4px 0 0;
  color: var(--muted);
  font-size: 13px;
}

.global-policy__switches {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
  margin-top: 16px;
  padding-top: 16px;
  border-top: 1px solid var(--line);
}

.policy-switch {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 11px 14px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: var(--bg);
  cursor: pointer;
}

.policy-switch strong {
  display: block;
  color: var(--text);
  font-size: 13.5px;
  font-weight: 600;
}

.policy-switch small {
  display: block;
  margin-top: 2px;
  color: var(--muted);
  font-size: 12px;
}

.segmented-pills {
  display: inline-flex;
  padding: 3px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--bg);
}

.segmented-pills button {
  height: 30px;
  padding: 0 12px;
  border: 0;
  border-radius: 7px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 12.5px;
  white-space: nowrap;
  cursor: pointer;
}

.segmented-pills button.is-active {
  background: var(--panel);
  color: var(--text);
  font-weight: 600;
  box-shadow: var(--shadow-sm);
}

.profiles-list-card {
  padding: 20px 24px 24px;
  border-radius: 16px;
}

.profiles-list-card__head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px 16px;
  margin-bottom: 18px;
}

.profiles-list-card__left {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 14px;
}

.profiles-list-card__head h2 {
  margin: 0;
  color: var(--text);
  font-size: 15.5px;
  font-weight: 600;
}

.profiles-state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  min-height: 160px;
  color: var(--muted);
  font-size: 13.5px;
}

.profiles-state--err {
  color: var(--red);
}

.profile-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}

.profile-item {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 18px 20px;
  border: 1px solid var(--line);
  border-radius: 14px;
  background: var(--bg);
  transition: border-color 0.15s ease;
}

.profile-item.is-active {
  border-color: color-mix(in srgb, var(--brand) 48%, var(--line));
  background: color-mix(in srgb, var(--brand) 4%, var(--panel));
}

.profile-item.is-disabled {
  opacity: 0.72;
}

.profile-item__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.profile-item__title-group {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.profile-item__title-group h3 {
  margin: 0;
  overflow: hidden;
  color: var(--text);
  font-size: 15px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.type-pill {
  flex-shrink: 0;
  padding: 2px 8px;
  border-radius: 6px;
  font-size: 11px;
  font-weight: 600;
}

.type-pill.is-chat {
  background: color-mix(in srgb, #2563eb 12%, var(--panel));
  color: #2563eb;
}

.type-pill.is-embed {
  background: color-mix(in srgb, #7c3aed 12%, var(--panel));
  color: #7c3aed;
}

.active-badge {
  flex-shrink: 0;
  padding: 2px 8px;
  border-radius: 999px;
  background: color-mix(in srgb, #16a34a 14%, var(--panel));
  color: #15803d;
  font-size: 11px;
  font-weight: 600;
}

.disabled-badge {
  flex-shrink: 0;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--bg-secondary);
  color: var(--muted);
  font-size: 11px;
}

.profile-item__meta {
  display: grid;
  gap: 8px;
  margin: 0;
}

.profile-item__meta > div {
  display: grid;
  grid-template-columns: 64px minmax(0, 1fr);
  align-items: center;
  gap: 10px;
  font-size: 13px;
}

.profile-item__meta dt {
  color: var(--muted);
  font-size: 12px;
}

.profile-item__meta dd {
  margin: 0;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--text);
}

.provider-chip {
  padding: 1px 7px;
  border-radius: 6px;
  background: var(--panel);
  border: 1px solid var(--line);
  color: var(--text-secondary);
  font-size: 11px;
  white-space: nowrap;
}

.key-preview {
  display: inline-block;
  padding: 3px 9px;
  border: 1px solid var(--line);
  border-radius: 7px;
  background: var(--panel);
  color: var(--text);
  font-family: Consolas, 'SFMono-Regular', monospace;
  font-size: 12.5px;
  letter-spacing: 0.03em;
}

.is-url {
  display: block !important;
  overflow: hidden;
  color: var(--text-secondary) !important;
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.is-mono {
  color: var(--text-secondary) !important;
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.profile-item__remark {
  margin: 0;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.5;
}

.profile-item__test {
  margin: 0;
  padding: 8px 10px;
  border-radius: 8px;
  background: color-mix(in srgb, #16a34a 10%, var(--panel));
  color: #15803d;
  font-size: 12px;
  line-height: 1.5;
}

.profile-item__test.is-err {
  background: color-mix(in srgb, #dc2626 10%, var(--panel));
  color: #dc2626;
}

.profile-item__actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: auto;
  padding-top: 10px;
  border-top: 1px solid var(--line);
}

.profile-item__actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

.dialog-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 14px;
}

@media (max-width: 900px) {
  .global-policy__switches,
  .profile-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 600px) {
  .dialog-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
