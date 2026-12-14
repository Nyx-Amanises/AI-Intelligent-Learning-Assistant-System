<template>
  <section class="learning-page ai-settings" aria-labelledby="ai-settings-title">
    <header class="page-header ai-settings__header">
      <div class="page-title-row">
        <PageBackButton />
        <div>
          <h1 id="ai-settings-title" class="page-title">AI 配置</h1>
          <p class="page-desc">管理员统一配置全站共享的模型服务，所有用户默认使用此配置。</p>
        </div>
      </div>
    </header>

    <div v-if="loading" class="page-card config-state" role="status" aria-live="polite">
      <AppIcon name="config" :size="28" />
      <p>正在读取模型配置…</p>
    </div>
    <div v-else-if="loadError" class="page-card config-state" role="alert">
      <h2>配置暂时无法加载</h2>
      <p>{{ loadError }}</p>
      <el-button @click="loadConfig">重新加载</el-button>
    </div>

    <template v-else-if="loaded">
      <div class="config-context">
        <span class="config-context__source"><i aria-hidden="true" />{{ sourceLabel }} · {{ savedModeLabel }}</span>
        <p>{{ scopeDescription }}</p>
      </div>

      <el-form
        class="config-form"
        :model="form"
        label-position="top"
        :disabled="saving"
        :aria-busy="saving"
        @submit.prevent="saveConfig"
      >
        <fieldset :disabled="saving">
          <legend class="visually-hidden">模型配置</legend>
          <section class="config-mode" aria-labelledby="config-mode-title">
            <div>
              <h2 id="config-mode-title">使用方式</h2>
              <p id="config-mode-help">{{ modeDescription }}</p>
            </div>
            <div
              class="config-mode__choices"
              role="radiogroup"
              aria-label="AI 使用方式"
              aria-describedby="config-mode-help"
            >
              <label v-for="mode in usageModes" :key="mode.value" :class="{ 'is-selected': usageMode === mode.value }">
                <input v-model="usageMode" type="radio" name="ai-usage-mode" :value="mode.value" />
                <span>{{ mode.label }}</span>
              </label>
            </div>
          </section>

          <section class="page-card config-section" aria-labelledby="automation-title">
            <div class="config-section__heading">
              <span class="config-section__icon"><AppIcon name="refresh" :size="22" /></span>
              <div>
                <h2 id="automation-title">资料处理</h2>
                <p>选择资料解析完成后自动执行的操作。</p>
              </div>
            </div>

            <div class="config-automation-list">
              <div class="config-automation-item">
                <div class="config-automation-item__info">
                  <label for="auto-summary-switch" class="config-automation-item__title">自动生成总结</label>
                  <p class="config-automation-item__desc">解析完成后生成学习总结，可以在学习总结页查看。</p>
                </div>
                <el-switch id="auto-summary-switch" v-model="form.autoSummary" aria-label="自动生成总结" />
              </div>

              <div class="config-automation-item">
                <div class="config-automation-item__info">
                  <label for="auto-embedding-switch" class="config-automation-item__title">自动生成向量</label>
                  <p class="config-automation-item__desc">让资料支持按含义检索。未配置向量模型时会跳过。</p>
                </div>
                <el-switch id="auto-embedding-switch" v-model="form.autoEmbedding" aria-label="自动生成向量" />
              </div>
            </div>

            <footer class="config-section__footer">
              <span class="config-section__status" :class="{ 'is-dirty': generalDirty }">
                <AppIcon v-if="!generalDirty" name="check" :size="14" />
                {{
                  savingScope === 'GENERAL'
                    ? '正在保存基础设置…'
                    : generalDirty
                      ? '使用方式或资料处理有未保存更改'
                      : sectionFeedback.GENERAL || '基础设置已保存'
                }}
              </span>
              <div class="config-section__actions">
                <el-button
                  size="small"
                  native-type="button"
                  :disabled="!generalDirty || busy"
                  @click="resetSection('GENERAL')"
                >
                  撤销
                </el-button>
                <el-button
                  size="small"
                  type="primary"
                  native-type="button"
                  :loading="savingScope === 'GENERAL'"
                  :disabled="!generalDirty || busy"
                  @click="saveSection('GENERAL')"
                >
                  保存基础设置
                </el-button>
              </div>
            </footer>
          </section>

          <section class="page-card config-section" aria-labelledby="chat-model-title">
            <div class="config-section__heading">
              <span class="config-section__icon"><AppIcon name="assistant" :size="22" /></span>
              <div>
                <h2 id="chat-model-title">对话模型</h2>
                <p>用于 AI 总结、出题和学习助手，可独立保存不影响向量模型。</p>
              </div>
            </div>

            <div>
              <div class="config-fields">
                <el-form-item label="对话服务" for="chat-provider">
                  <el-select
                    id="chat-provider"
                    v-model="form.chatProviderType"
                    aria-label="对话服务"
                    @change="applyChatPreset"
                  >
                    <el-option label="OpenAI / 兼容服务" value="OPENAI_COMPATIBLE" />
                    <el-option label="DeepSeek" value="DEEPSEEK" />
                    <el-option label="豆包（火山方舟）" value="DOUBAO_ARK" />
                  </el-select>
                </el-form-item>
                <el-form-item label="对话模型" for="chat-model" :error="errors.defaultModel">
                  <el-input
                    id="chat-model"
                    v-model="form.defaultModel"
                    :placeholder="chatModelPlaceholder"
                    autocomplete="off"
                  />
                </el-form-item>
                <el-form-item
                  v-if="form.chatProviderType === 'OPENAI_COMPATIBLE'"
                  class="config-fields__wide"
                  label="服务地址"
                  for="chat-base-url"
                  :error="errors.baseUrl"
                >
                  <el-input
                    id="chat-base-url"
                    v-model="form.baseUrl"
                    placeholder="例如：https://api.openai.com 或 https://xxx/v1"
                    spellcheck="false"
                  />
                  <p class="config-field-help">
                    支持填写根地址、带 /v1（或 /api/v3 等版本前缀）的 Base URL，或完整接口地址，系统会自动去重拼接。
                  </p>
                </el-form-item>
                <el-form-item
                  class="config-fields__wide"
                  label="对话 API Key"
                  for="chat-api-key"
                  :error="errors.apiKey"
                >
                  <el-input
                    id="chat-api-key"
                    v-model="form.apiKey"
                    type="password"
                    show-password
                    autocomplete="new-password"
                    :placeholder="configInfo.apiKeyConfigured ? '留空保留现有密钥' : '粘贴服务商提供的 API Key'"
                  />
                  <p class="config-field-help" :class="{ 'config-field-help--ready': configInfo.apiKeyConfigured }">
                    <AppIcon v-if="configInfo.apiKeyConfigured" name="check" :size="14" />
                    {{
                      configInfo.apiKeyConfigured
                        ? '已配置密钥，留空即可沿用；服务地址换到其他主机时需要重新填写。'
                        : '尚未配置密钥。演示体验无需填写。'
                    }}
                  </p>
                </el-form-item>
              </div>

              <details
                v-if="showAdvancedSettings"
                class="config-advanced"
                :open="chatAdvancedOpen"
                @toggle="chatAdvancedOpen = ($event.target as HTMLDetailsElement).open"
              >
                <summary>高级设置 <AppIcon name="chevron-down" :size="16" /></summary>
                <div class="config-advanced__body">
                  <p>默认接口已自动填写，需要自定义时再修改。</p>
                  <el-form-item
                    v-if="form.chatProviderType !== 'OPENAI_COMPATIBLE'"
                    label="服务地址"
                    for="chat-custom-url"
                    :error="errors.baseUrl"
                  >
                    <el-input
                      id="chat-custom-url"
                      v-model="form.baseUrl"
                      :placeholder="activeChatPreset.baseUrl"
                      spellcheck="false"
                    />
                  </el-form-item>
                  <el-form-item label="对话接口路径" for="chat-path" :error="errors.chatPath">
                    <el-input
                      id="chat-path"
                      v-model="form.chatPath"
                      :placeholder="activeChatPreset.path"
                      spellcheck="false"
                    />
                  </el-form-item>
                  <button type="button" class="config-text-button" @click="restoreChatEndpoint">恢复默认接口</button>
                </div>
              </details>

              <p v-if="chatEndpointPreview" class="config-endpoint-preview">
                <span>实际请求地址</span>
                <code>{{ chatEndpointPreview }}</code>
              </p>

              <p
                v-if="chatTestFeedback"
                class="config-test-feedback"
                :class="`config-test-feedback--${chatTestFeedback.type}`"
                :role="chatTestFeedback.type === 'error' ? 'alert' : 'status'"
              >
                <AppIcon :name="chatTestFeedback.type === 'success' ? 'check' : 'alert'" :size="15" />
                <span>{{ chatTestFeedback.message }}</span>
              </p>

              <footer class="config-section__footer">
                <span class="config-section__status" :class="{ 'is-dirty': chatDirty }">
                  <AppIcon v-if="!chatDirty" name="check" :size="14" />
                  {{
                    savingScope === 'CHAT'
                      ? '正在保存对话模型…'
                      : chatDirty
                        ? '对话模型有未保存更改'
                        : sectionFeedback.CHAT || '对话模型已保存'
                  }}
                </span>
                <div class="config-section__actions">
                  <el-button
                    size="small"
                    native-type="button"
                    :loading="testingChat"
                    :disabled="busy || testingChat || chatDirty || generalDirty || !savedRealMode"
                    :title="
                      chatDirty || generalDirty
                        ? '请先保存修改后再测试连接'
                        : !savedRealMode
                          ? '请先切换为「真实模型」并保存'
                          : '向已保存的对话模型发送一次连通性探测'
                    "
                    @click="testChatConnection"
                  >
                    {{ testingChat ? '测试中…' : '测试连接' }}
                  </el-button>
                  <el-button
                    size="small"
                    native-type="button"
                    :disabled="!chatDirty || busy"
                    @click="resetSection('CHAT')"
                  >
                    撤销
                  </el-button>
                  <el-button
                    size="small"
                    type="primary"
                    native-type="button"
                    :loading="savingScope === 'CHAT'"
                    :disabled="!chatDirty || busy"
                    @click="saveSection('CHAT')"
                  >
                    保存对话模型
                  </el-button>
                </div>
              </footer>
            </div>
          </section>

          <details
            id="vector-model"
            ref="vectorSection"
            class="page-card config-section config-vector"
            :open="vectorExpanded"
            @toggle="vectorExpanded = ($event.target as HTMLDetailsElement).open"
          >
            <summary class="config-vector__summary">
              <span class="config-section__icon"><AppIcon name="search" :size="22" /></span>
              <span class="config-vector__intro">
                <span class="config-vector__title">
                  向量模型
                  <span class="config-optional">资料检索时使用 · 可单独保存</span>
                  <span v-if="vectorDirty" class="config-dirty-badge">未保存</span>
                </span>
                <span class="config-vector__description">让 AI 按含义找到资料中的相关段落。</span>
              </span>
              <span class="config-vector__toggle"
                >{{ vectorExpanded ? '收起' : '配置' }}<AppIcon name="chevron-down" :size="17"
              /></span>
            </summary>

            <div class="config-vector__body">
              <div class="config-vector__guide">
                <p>配置后，到资料库「生成向量」，再用「检索预览」查找内容。</p>
                <RouterLink to="/materials">去资料库<AppIcon name="arrow-right" :size="15" /></RouterLink>
              </div>
              <div>
                <div class="config-fields">
                  <el-form-item label="向量服务" for="embedding-provider">
                    <el-select
                      id="embedding-provider"
                      v-model="form.embeddingProviderType"
                      aria-label="向量服务"
                      @change="applyEmbeddingPreset"
                    >
                      <el-option label="OpenAI / 兼容服务" value="OPENAI_COMPATIBLE" />
                      <el-option label="豆包多模态向量" value="ARK_MULTIMODAL_TEXT" />
                    </el-select>
                  </el-form-item>
                  <el-form-item label="向量模型名称" for="embedding-model" :error="errors.defaultEmbeddingModel">
                    <el-input
                      id="embedding-model"
                      v-model="form.defaultEmbeddingModel"
                      :placeholder="embeddingModelPlaceholder"
                      autocomplete="off"
                    />
                  </el-form-item>
                  <el-form-item
                    v-if="form.embeddingProviderType === 'OPENAI_COMPATIBLE'"
                    class="config-fields__wide"
                    label="向量服务地址"
                    for="embedding-base-url"
                    :error="errors.embeddingBaseUrl"
                  >
                    <el-input
                      id="embedding-base-url"
                      v-model="form.embeddingBaseUrl"
                      placeholder="例如：https://api.openai.com"
                      spellcheck="false"
                    />
                  </el-form-item>
                  <el-form-item
                    class="config-fields__wide"
                    label="向量 API Key"
                    for="embedding-api-key"
                    :error="errors.embeddingApiKey"
                  >
                    <el-input
                      id="embedding-api-key"
                      v-model="form.embeddingApiKey"
                      type="password"
                      show-password
                      autocomplete="new-password"
                      :placeholder="
                        configInfo.embeddingApiKeyConfigured ? '留空保留现有密钥' : '填写向量服务的 API Key'
                      "
                    />
                    <p class="config-field-help">
                      {{
                        configInfo.embeddingApiKeyConfigured
                          ? '已配置密钥；更换为其他服务时，请填写对应密钥。'
                          : '使用不同的模型服务时，请单独填写该服务的密钥。'
                      }}
                    </p>
                  </el-form-item>
                </div>
                <p v-if="form.chatProviderType === 'DEEPSEEK'" class="config-note">
                  DeepSeek 用于对话；向量检索需选择支持向量模型的服务。
                </p>

                <details
                  v-if="showAdvancedSettings"
                  class="config-advanced"
                  :open="embeddingAdvancedOpen"
                  @toggle="embeddingAdvancedOpen = ($event.target as HTMLDetailsElement).open"
                >
                  <summary>高级设置 <AppIcon name="chevron-down" :size="16" /></summary>
                  <div class="config-advanced__body">
                    <p>接口路径会随所选服务自动填写，也可以手动调整。</p>
                    <el-form-item
                      v-if="form.embeddingProviderType !== 'OPENAI_COMPATIBLE'"
                      label="向量服务地址"
                      for="embedding-custom-url"
                      :error="errors.embeddingBaseUrl"
                    >
                      <el-input
                        id="embedding-custom-url"
                        v-model="form.embeddingBaseUrl"
                        :placeholder="activeEmbeddingPreset.baseUrl"
                        spellcheck="false"
                      />
                    </el-form-item>
                    <el-form-item label="向量接口路径" for="embedding-path" :error="errors.embeddingPath">
                      <el-input
                        id="embedding-path"
                        v-model="form.embeddingPath"
                        :placeholder="activeEmbeddingPreset.path"
                        spellcheck="false"
                      />
                    </el-form-item>
                    <button type="button" class="config-text-button" @click="restoreEmbeddingEndpoint">
                      恢复默认接口
                    </button>
                  </div>
                </details>
                <p v-if="embeddingEndpointPreview" class="config-endpoint-preview">
                  <span>实际请求地址</span>
                  <code>{{ embeddingEndpointPreview }}</code>
                </p>
                <p class="config-vector__rebuild-note">更换向量模型后，需要在资料库重新生成向量。</p>

                <footer class="config-section__footer">
                  <span class="config-section__status" :class="{ 'is-dirty': vectorDirty }">
                    <AppIcon v-if="!vectorDirty" name="check" :size="14" />
                    {{
                      savingScope === 'EMBEDDING'
                        ? '正在保存向量模型…'
                        : vectorDirty
                          ? '向量模型有未保存更改'
                          : sectionFeedback.EMBEDDING || '向量模型已保存'
                    }}
                  </span>
                  <div class="config-section__actions">
                    <el-button
                      size="small"
                      native-type="button"
                      :disabled="!vectorDirty || busy"
                      @click="resetSection('EMBEDDING')"
                    >
                      撤销
                    </el-button>
                    <el-button
                      size="small"
                      type="primary"
                      native-type="button"
                      :loading="savingScope === 'EMBEDDING'"
                      :disabled="!vectorDirty || busy"
                      @click="saveSection('EMBEDDING')"
                    >
                      保存向量模型
                    </el-button>
                  </div>
                </footer>
              </div>
            </div>
          </details>
        </fieldset>

        <p v-if="saveError" class="config-error" role="alert">{{ saveError }}</p>
        <footer class="config-save-bar">
          <p role="status" aria-live="polite">
            <AppIcon v-if="!dirty && !saving" name="check" :size="16" />
            {{ saving ? '正在保存…' : dirty ? '有未保存的更改（可分块单独保存或一次保存全部）' : savedFeedback || '全部配置已保存' }}
          </p>
          <div>
            <el-button native-type="button" :disabled="!dirty || busy" @click="resetChanges">撤销全部</el-button>
            <el-button
              type="primary"
              native-type="submit"
              :loading="savingScope === 'ALL'"
              :disabled="!dirty || busy"
            >
              保存全部配置
            </el-button>
          </div>
        </footer>
      </el-form>

      <div class="config-secondary-actions">
        <button type="button" class="config-text-button" :disabled="busy" @click="reloadConfig">重新加载</button>
      </div>
    </template>
  </section>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import AppIcon from '@/components/AppIcon.vue'
import PageBackButton from '@/components/layout/PageBackButton.vue'
import {
  getGlobalAiConfigApi,
  testGlobalChatConnectionApi,
  updateGlobalAiConfigApi,
  type AiConfigPayload,
  type AiConfigResponse,
  type AiConfigUpdateScope
} from '@/api/modules/ai'
import { useUserStore } from '@/stores/user'
import { joinAiEndpointUrl } from '@/utils/aiEndpoint'
import { getErrorMessage } from '@/utils/errorMessage'

type UsageMode = 'live' | 'demo' | 'off'
type ConfigForm = {
  enabled: boolean
  mockMode: boolean
  autoSummary: boolean
  autoEmbedding: boolean
  chatProviderType: string
  baseUrl: string
  chatPath: string
  defaultModel: string
  apiKey: string
  embeddingProviderType: string
  embeddingBaseUrl: string
  embeddingPath: string
  defaultEmbeddingModel: string
  embeddingApiKey: string
}
type ErrorField =
  | 'baseUrl'
  | 'chatPath'
  | 'defaultModel'
  | 'apiKey'
  | 'embeddingBaseUrl'
  | 'embeddingPath'
  | 'defaultEmbeddingModel'
  | 'embeddingApiKey'
type ProviderPreset = { baseUrl: string; path: string; model: string; placeholder: string }

const GENERAL_KEYS = ['enabled', 'mockMode', 'autoSummary', 'autoEmbedding'] as const
const CHAT_KEYS = ['chatProviderType', 'baseUrl', 'chatPath', 'defaultModel', 'apiKey'] as const
const EMBEDDING_KEYS = [
  'embeddingProviderType',
  'embeddingBaseUrl',
  'embeddingPath',
  'defaultEmbeddingModel',
  'embeddingApiKey'
] as const

const route = useRoute()
const loading = ref(false)
const loaded = ref(false)
const savingScope = ref<AiConfigUpdateScope | null>(null)
const saving = computed(() => savingScope.value !== null)
const testingChat = ref(false)
const chatTestFeedback = ref<{ type: 'success' | 'error'; message: string } | null>(null)
const busy = computed(() => loading.value || saving.value)
const loadError = ref('')
const saveError = ref('')
const savedFeedback = ref('')
const sectionFeedback = reactive<Record<'GENERAL' | 'CHAT' | 'EMBEDDING', string>>({
  GENERAL: '',
  CHAT: '',
  EMBEDDING: ''
})
const userStore = useUserStore()
/** 接口路径等高级设置对管理员展示。 */
const showAdvancedSettings = computed(() => userStore.isAdmin)
const globalConfigured = ref(false)
const configSource = ref<AiConfigResponse['configSource']>('ENV')
const configInfo = reactive({ apiKeyConfigured: false, embeddingApiKeyConfigured: false })
const chatAdvancedOpen = ref(false)
const embeddingAdvancedOpen = ref(false)
const vectorExpanded = ref(false)
const vectorSection = ref<HTMLDetailsElement | null>(null)
const errors = reactive<Partial<Record<ErrorField, string>>>({})
const savedForm = ref<ConfigForm | null>(null)
let loadSequence = 0

const form = reactive<ConfigForm>({
  enabled: true,
  mockMode: true,
  autoSummary: true,
  autoEmbedding: true,
  chatProviderType: 'OPENAI_COMPATIBLE',
  baseUrl: '',
  chatPath: '',
  defaultModel: '',
  apiKey: '',
  embeddingProviderType: 'OPENAI_COMPATIBLE',
  embeddingBaseUrl: '',
  embeddingPath: '',
  defaultEmbeddingModel: '',
  embeddingApiKey: ''
})

const usageModes: { value: UsageMode; label: string }[] = [
  { value: 'live', label: '真实模型' },
  { value: 'demo', label: '演示体验' },
  { value: 'off', label: '关闭 AI' }
]
const usageMode = computed<UsageMode>({
  get: () => (!form.enabled ? 'off' : form.mockMode ? 'demo' : 'live'),
  set: (mode) => {
    form.enabled = mode !== 'off'
    if (mode !== 'off') form.mockMode = mode === 'demo'
  }
})
const modeDescription = computed(
  () =>
    ({
      live: '使用所配置的模型服务，保存后生效。',
      demo: '使用模拟结果体验流程，无需 API Key；真实向量检索需切换到真实模型。',
      off: '暂停 AI 调用，已填写的模型配置会保留。'
    })[usageMode.value]
)
const savedModeLabel = computed(() =>
  !savedForm.value?.enabled ? 'AI 已关闭' : savedForm.value.mockMode ? '演示模式' : '真实模型'
)
const sourceLabel = computed(
  () =>
    ({
      USER: '我的个人配置',
      GLOBAL: '管理员共享配置',
      LEGACY: '系统配置',
      ENV: '系统默认'
    })[configSource.value || 'ENV']
)
const scopeDescription = computed(() =>
  globalConfigured.value
    ? '所有用户统一使用此处保存的管理员共享配置，保存后立即生效。'
    : '当前沿用系统默认配置，保存后将作为全站共享配置对所有用户生效。'
)

const chatPresets: Record<string, ProviderPreset> = {
  OPENAI_COMPATIBLE: {
    baseUrl: 'https://api.openai.com',
    path: '/v1/chat/completions',
    model: '',
    placeholder: '例如：gpt-4o-mini，或服务商提供的模型名'
  },
  DEEPSEEK: {
    baseUrl: 'https://api.deepseek.com',
    path: '/chat/completions',
    model: 'deepseek-chat',
    placeholder: '例如：deepseek-chat 或 deepseek-flash（支持官方服务端联网搜索）'
  },
  DOUBAO_ARK: {
    baseUrl: 'https://ark.cn-beijing.volces.com',
    path: '/api/v3/responses',
    model: '',
    placeholder: '填写火山方舟的模型名或接入点 ID'
  }
}
const embeddingPresets: Record<string, ProviderPreset> = {
  OPENAI_COMPATIBLE: {
    baseUrl: 'https://api.openai.com',
    path: '/v1/embeddings',
    model: 'text-embedding-3-small',
    placeholder: '例如：text-embedding-3-small'
  },
  ARK_MULTIMODAL_TEXT: {
    baseUrl: 'https://ark.cn-beijing.volces.com',
    path: '/api/v3/embeddings/multimodal',
    model: '',
    placeholder: '填写豆包向量模型名或接入点 ID'
  }
}
const activeChatPreset = computed(() => chatPresets[form.chatProviderType] || chatPresets.OPENAI_COMPATIBLE)
const activeEmbeddingPreset = computed(
  () => embeddingPresets[form.embeddingProviderType] || embeddingPresets.OPENAI_COMPATIBLE
)
const savedRealMode = computed(() => Boolean(savedForm.value?.enabled) && !Boolean(savedForm.value?.mockMode))
const chatEndpointPreview = computed(() =>
  joinAiEndpointUrl(form.baseUrl || activeChatPreset.value.baseUrl, form.chatPath || activeChatPreset.value.path)
)
const embeddingEndpointPreview = computed(() =>
  joinAiEndpointUrl(
    form.embeddingBaseUrl || activeEmbeddingPreset.value.baseUrl,
    form.embeddingPath || activeEmbeddingPreset.value.path
  )
)
const chatModelPlaceholder = computed(() => activeChatPreset.value.placeholder)
const embeddingModelPlaceholder = computed(() => activeEmbeddingPreset.value.placeholder)

function normalize(values: ConfigForm): ConfigForm {
  return Object.fromEntries(
    Object.entries(values).map(([key, value]) => [key, typeof value === 'string' ? value.trim() : value])
  ) as ConfigForm
}
function isKeysDirty<K extends keyof ConfigForm>(keys: readonly K[]) {
  if (!savedForm.value) return false
  return keys.some((key) => {
    const cur = form[key]
    const prev = savedForm.value![key]
    return (typeof cur === 'string' ? cur.trim() : cur) !== (typeof prev === 'string' ? prev.trim() : prev)
  })
}
const generalDirty = computed(() => isKeysDirty(GENERAL_KEYS))
const chatDirty = computed(() => isKeysDirty(CHAT_KEYS))
const vectorDirty = computed(() => isKeysDirty(EMBEDDING_KEYS))
const dirty = computed(() => generalDirty.value || chatDirty.value || vectorDirty.value)

function clearErrors(scope: AiConfigUpdateScope = 'ALL') {
  const fields: ErrorField[] =
    scope === 'CHAT'
      ? ['baseUrl', 'chatPath', 'defaultModel', 'apiKey']
      : scope === 'EMBEDDING'
        ? ['embeddingBaseUrl', 'embeddingPath', 'defaultEmbeddingModel', 'embeddingApiKey']
        : [
            'baseUrl',
            'chatPath',
            'defaultModel',
            'apiKey',
            'embeddingBaseUrl',
            'embeddingPath',
            'defaultEmbeddingModel',
            'embeddingApiKey'
          ]
  for (const field of fields) delete errors[field]
  saveError.value = ''
  if (scope === 'CHAT' || scope === 'ALL') {
    chatTestFeedback.value = null
  }
}
function restoreChatEndpoint() {
  form.baseUrl = activeChatPreset.value.baseUrl
  form.chatPath = activeChatPreset.value.path
}
function applyChatPreset() {
  restoreChatEndpoint()
  form.defaultModel = activeChatPreset.value.model
  clearErrors('CHAT')
}
function restoreEmbeddingEndpoint() {
  form.embeddingBaseUrl = activeEmbeddingPreset.value.baseUrl
  form.embeddingPath = activeEmbeddingPreset.value.path
}
function applyEmbeddingPreset() {
  restoreEmbeddingEndpoint()
  form.defaultEmbeddingModel = activeEmbeddingPreset.value.model
  clearErrors('EMBEDDING')
}

function mapResponseToForm(data: AiConfigResponse): ConfigForm {
  return {
    enabled: Boolean(data.enabled),
    mockMode: Boolean(data.mockMode),
    autoSummary: data.autoSummary !== false,
    autoEmbedding: data.autoEmbedding !== false,
    chatProviderType: data.chatProviderType || 'OPENAI_COMPATIBLE',
    baseUrl: data.baseUrl || '',
    chatPath: data.chatPath || '',
    defaultModel: data.defaultModel || '',
    apiKey: '',
    embeddingProviderType: data.embeddingProviderType || 'OPENAI_COMPATIBLE',
    embeddingBaseUrl: data.embeddingBaseUrl || '',
    embeddingPath: data.embeddingPath || '',
    defaultEmbeddingModel: data.defaultEmbeddingModel || '',
    embeddingApiKey: ''
  }
}

function applyLoadedConfig(data: AiConfigResponse, scope: AiConfigUpdateScope = 'ALL') {
  const incoming = mapResponseToForm(data)
  if (scope === 'ALL' || !savedForm.value) {
    Object.assign(form, incoming)
    savedForm.value = { ...incoming }
  } else {
    const keys = scope === 'GENERAL' ? GENERAL_KEYS : scope === 'CHAT' ? CHAT_KEYS : EMBEDDING_KEYS
    for (const key of keys) {
      ;(form as Record<string, unknown>)[key] = incoming[key]
      ;(savedForm.value as Record<string, unknown>)[key] = incoming[key]
    }
  }
  configInfo.apiKeyConfigured = Boolean(data.apiKeyConfigured)
  configInfo.embeddingApiKeyConfigured = Boolean(data.embeddingApiKeyConfigured)
  globalConfigured.value = Boolean(data.globalConfigured)
  configSource.value = data.configSource || 'ENV'
  loaded.value = true
  clearErrors(scope)
}

async function focusVectorSection() {
  if (route.hash !== '#vector-model' || !loaded.value || loading.value) return
  vectorExpanded.value = true
  await nextTick()
  vectorSection.value?.scrollIntoView({ block: 'start', behavior: 'auto' })
}
watch(() => route.hash, focusVectorSection)

async function loadConfig() {
  const sequence = ++loadSequence
  loading.value = true
  loadError.value = ''
  savedFeedback.value = ''
  try {
    const response = await getGlobalAiConfigApi()
    if (sequence !== loadSequence) return
    if (!response.data.data) throw new Error('未能读取配置，请重试。')
    applyLoadedConfig(response.data.data)
  } catch (error) {
    if (sequence === loadSequence) {
      loaded.value = false
      loadError.value = getErrorMessage(error, '请检查网络后重试。')
    }
  } finally {
    if (sequence === loadSequence) {
      loading.value = false
      await focusVectorSection()
    }
  }
}

async function confirmDiscard() {
  if (!dirty.value) return true
  try {
    await ElMessageBox.confirm('有未保存的修改，离开后将不会保留。', '放弃当前修改？', {
      confirmButtonText: '放弃修改',
      cancelButtonText: '继续编辑',
      type: 'warning'
    })
    return true
  } catch {
    return false
  }
}
async function reloadConfig() {
  if (!busy.value && (await confirmDiscard())) await loadConfig()
}
function resetChanges() {
  if (!savedForm.value || busy.value) return
  Object.assign(form, savedForm.value)
  clearErrors('ALL')
  savedFeedback.value = ''
  sectionFeedback.GENERAL = ''
  sectionFeedback.CHAT = ''
  sectionFeedback.EMBEDDING = ''
}

function resetSection(scope: 'GENERAL' | 'CHAT' | 'EMBEDDING') {
  if (!savedForm.value || busy.value) return
  const keys = scope === 'GENERAL' ? GENERAL_KEYS : scope === 'CHAT' ? CHAT_KEYS : EMBEDDING_KEYS
  for (const key of keys) {
    ;(form as Record<string, unknown>)[key] = savedForm.value[key]
  }
  clearErrors(scope)
  sectionFeedback[scope] = ''
}

function sameOrigin(left: string, right: string) {
  try {
    return new URL(left).origin === new URL(right).origin
  } catch {
    return false
  }
}

function validateConfig(scope: AiConfigUpdateScope) {
  clearErrors(scope)
  const values = normalize(form)
  const effectiveLive =
    scope === 'GENERAL' || scope === 'ALL'
      ? usageMode.value === 'live'
      : Boolean(savedForm.value?.enabled) && !Boolean(savedForm.value?.mockMode)

  const checkUrl = (value: string, field: ErrorField) => {
    try {
      if (!['http:', 'https:'].includes(new URL(value).protocol)) throw new Error()
    } catch {
      errors[field] = '请填写以 http:// 或 https:// 开头的服务地址。'
    }
  }

  if (scope === 'CHAT' || (scope === 'ALL' && effectiveLive)) {
    checkUrl(values.baseUrl, 'baseUrl')
    if (!values.chatPath.startsWith('/')) errors.chatPath = '接口路径应以 / 开头。'
    if (effectiveLive) {
      if (!values.defaultModel) errors.defaultModel = '请填写服务商提供的模型名称。'
      const hostChanged = savedForm.value ? !sameOrigin(values.baseUrl, savedForm.value.baseUrl) : false
      if (!values.apiKey && (!configInfo.apiKeyConfigured || hostChanged)) {
        errors.apiKey = hostChanged ? '服务地址已变更，请重新填写对应的 API Key。' : '请填写 API Key，或选择演示体验。'
      }
    }
  }

  if (scope === 'EMBEDDING' || (scope === 'ALL' && effectiveLive && vectorDirty.value)) {
    checkUrl(values.embeddingBaseUrl, 'embeddingBaseUrl')
    if (!values.embeddingPath.startsWith('/')) errors.embeddingPath = '接口路径应以 / 开头。'
    if (effectiveLive) {
      if (!values.defaultEmbeddingModel) errors.defaultEmbeddingModel = '请填写向量模型名称或接入点 ID。'
      const hostChanged = savedForm.value
        ? !sameOrigin(values.embeddingBaseUrl, savedForm.value.embeddingBaseUrl)
        : false
      const canReuseChatKey = sameOrigin(values.embeddingBaseUrl, values.baseUrl) && (Boolean(values.apiKey) || configInfo.apiKeyConfigured)
      if (!values.embeddingApiKey && (!configInfo.embeddingApiKeyConfigured || hostChanged) && !canReuseChatKey) {
        errors.embeddingApiKey = hostChanged
          ? '向量服务地址已变更，请重新填写对应的向量 API Key。'
          : '请填写向量 API Key。'
      }
    }
  }

  if (errors.chatPath || (errors.baseUrl && form.chatProviderType !== 'OPENAI_COMPATIBLE'))
    chatAdvancedOpen.value = true
  if (errors.embeddingPath || errors.embeddingBaseUrl || errors.defaultEmbeddingModel || errors.embeddingApiKey)
    vectorExpanded.value = true
  if (errors.embeddingPath || (errors.embeddingBaseUrl && form.embeddingProviderType !== 'OPENAI_COMPATIBLE'))
    embeddingAdvancedOpen.value = true
  return Object.keys(errors).length === 0
}

function buildPayload(scope: AiConfigUpdateScope): AiConfigPayload {
  const values = normalize(form)
  if (scope === 'GENERAL') {
    return {
      updateScope: 'GENERAL',
      enabled: values.enabled,
      mockMode: values.mockMode,
      autoSummary: values.autoSummary,
      autoEmbedding: values.autoEmbedding
    }
  }
  if (scope === 'CHAT') {
    return {
      updateScope: 'CHAT',
      chatProviderType: values.chatProviderType,
      baseUrl: values.baseUrl,
      chatPath: values.chatPath,
      defaultModel: values.defaultModel,
      apiKey: values.apiKey || undefined
    }
  }
  if (scope === 'EMBEDDING') {
    return {
      updateScope: 'EMBEDDING',
      embeddingProviderType: values.embeddingProviderType,
      embeddingBaseUrl: values.embeddingBaseUrl,
      embeddingPath: values.embeddingPath,
      defaultEmbeddingModel: values.defaultEmbeddingModel,
      embeddingApiKey: values.embeddingApiKey || undefined
    }
  }
  return {
    updateScope: 'ALL',
    ...values,
    apiKey: values.apiKey || undefined,
    embeddingApiKey: values.embeddingApiKey || undefined
  }
}

async function saveSection(scope: AiConfigUpdateScope) {
  const isScopeDirty =
    scope === 'GENERAL'
      ? generalDirty.value
      : scope === 'CHAT'
        ? chatDirty.value
        : scope === 'EMBEDDING'
          ? vectorDirty.value
          : dirty.value
  if (busy.value || !loaded.value || !isScopeDirty) return
  if (!validateConfig(scope)) {
    await nextTick()
    document.querySelector<HTMLElement>('.ai-settings .is-error input')?.focus()
    return
  }
  savingScope.value = scope
  try {
    const response = await updateGlobalAiConfigApi(buildPayload(scope))
    if (!response.data.data) throw new Error('未能确认保存结果，请重新加载后检查。')
    applyLoadedConfig(response.data.data, scope)
    const msgMap: Record<AiConfigUpdateScope, string> = {
      GENERAL: '基础设置已保存',
      CHAT: '对话模型配置已单独保存',
      EMBEDDING: '向量模型配置已单独保存',
      ALL: '全部共享配置已保存'
    }
    const msg = msgMap[scope]
    if (scope === 'ALL') {
      savedFeedback.value = msg
      sectionFeedback.GENERAL = '基础设置已保存'
      sectionFeedback.CHAT = '对话模型已保存'
      sectionFeedback.EMBEDDING = '向量模型已保存'
    } else {
      sectionFeedback[scope] = msg
    }
    ElMessage.success(msg)
  } catch (error) {
    saveError.value = getErrorMessage(error, '保存失败，请重试。')
  } finally {
    savingScope.value = null
  }
}

async function saveConfig() {
  await saveSection('ALL')
}

async function testChatConnection() {
  if (busy.value || testingChat.value || chatDirty.value || generalDirty.value || !savedRealMode.value) return
  testingChat.value = true
  chatTestFeedback.value = null
  try {
    const response = await testGlobalChatConnectionApi()
    const result = response.data?.data
    const summary = result
      ? `连接成功（${result.latencyMs} ms）· ${result.model} · ${result.endpoint}`
      : '对话模型连接成功'
    chatTestFeedback.value = { type: 'success', message: summary }
    ElMessage.success('对话模型连接测试通过')
  } catch (error) {
    const message = getErrorMessage(error, '测试连接失败，请检查模型配置。')
    chatTestFeedback.value = { type: 'error', message }
  } finally {
    testingChat.value = false
  }
}

function handleBeforeUnload(event: BeforeUnloadEvent) {
  if (!dirty.value) return
  event.preventDefault()
  event.returnValue = ''
}
onBeforeRouteLeave(async () => !saving.value && (await confirmDiscard()))
onMounted(() => {
  window.addEventListener('beforeunload', handleBeforeUnload)
  void loadConfig()
})
onBeforeUnmount(() => {
  loadSequence++
  window.removeEventListener('beforeunload', handleBeforeUnload)
})
</script>

<style scoped>
.ai-settings {
  max-width: 980px;
  margin-inline: auto;
}
.ai-settings__header {
  align-items: center;
  margin-bottom: 24px;
}
.config-scope {
  flex-shrink: 0;
}
.config-context {
  display: flex;
  align-items: baseline;
  gap: 10px 18px;
  flex-wrap: wrap;
  margin-bottom: 20px;
  font-size: 13px;
}
.config-context__source {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: var(--brand);
}
.config-context__source i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}
.config-context p {
  margin: 0;
  color: var(--muted);
  line-height: 1.7;
}
.config-form > fieldset {
  display: grid;
  min-width: 0;
  gap: 18px;
  padding: 0;
  border: 0;
  margin: 0;
}
.config-mode {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px 28px;
  padding: 20px 24px;
  border: 1px solid var(--line);
  border-radius: var(--radius-lg);
  background: var(--panel);
}
.config-mode h2 {
  margin: 0 0 7px;
  font-size: 17px;
  font-weight: 600;
  color: var(--text);
}
.config-mode p {
  max-width: 440px;
  margin: 0;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.8;
}
.config-mode__choices {
  display: flex;
  flex-shrink: 0;
  padding: 3px;
  gap: 2px;
  background: var(--bg-secondary);
  border-radius: 10px;
}
.config-mode__choices label {
  position: relative;
  display: block;
  padding: 8px 14px;
  border-radius: var(--radius-sm);
  color: var(--muted);
  font-size: 13px;
  cursor: pointer;
  white-space: nowrap;
}
.config-mode__choices input {
  position: absolute;
  width: 1px;
  height: 1px;
  opacity: 0;
}
.config-mode__choices .is-selected {
  background: var(--panel);
  color: var(--text);
  box-shadow: var(--shadow-sm);
  font-weight: 500;
}
.config-mode__choices label:has(input:focus-visible) {
  outline: 2px solid var(--brand);
  outline-offset: 3px;
}
.config-section {
  padding: 24px;
}
.config-section__heading {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 22px;
}
.config-section__icon {
  flex-shrink: 0;
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  border-radius: var(--radius);
  background: var(--brand-light);
  color: var(--brand);
}
.config-section__heading h2 {
  margin: 0;
  font-size: 17px;
  font-weight: 600;
  color: var(--text);
}
.config-section__heading p {
  margin: 3px 0 0;
  font-size: 13px;
  color: var(--muted);
  line-height: 1.65;
}
.config-fields {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 24px;
}
.config-fields__wide {
  grid-column: 1 / -1;
}
.config-section :deep(.el-select) {
  width: 100%;
}
.config-section :deep(.el-form-item) {
  margin-bottom: 24px;
}
.config-section :deep(.el-form-item__label) {
  font-size: 13px;
}
.config-section :deep(.el-form-item__content) {
  align-content: flex-start;
}
.config-section :deep(.el-form-item__error) {
  position: static;
  padding-top: 6px;
  line-height: 1.6;
}
.config-section :deep(.el-input__inner),
.config-section :deep(.el-select__placeholder) {
  font-size: 14px;
}
.config-field-help {
  display: flex;
  align-items: flex-start;
  gap: 5px;
  margin: 8px 0 0;
  width: 100%;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.7;
}
.config-field-help .app-icon {
  margin-top: 3px;
}
.config-field-help--ready {
  color: var(--brand);
}
.config-advanced {
  border-top: 1px solid var(--line);
}
.config-advanced > summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 17px 0 0;
  color: var(--muted);
  font-size: 13px;
  cursor: pointer;
  list-style: none;
}
.config-advanced > summary::-webkit-details-marker,
.config-vector > summary::-webkit-details-marker {
  display: none;
}
.config-advanced[open] > summary {
  color: var(--brand);
}
.config-advanced[open] > summary .app-icon,
.config-vector[open] .config-vector__toggle .app-icon {
  transform: rotate(180deg);
}
.config-advanced__body {
  padding-top: 16px;
}
.config-advanced__body > p {
  margin: 0 0 18px;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.7;
}
.config-text-button {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 2px 0;
  border: 0;
  color: var(--brand);
  background: transparent;
  font: inherit;
  font-size: 12px;
  cursor: pointer;
}
.config-text-button:hover {
  text-decoration: underline;
  text-underline-offset: 3px;
}
.config-vector {
  scroll-margin-top: 110px;
}
.config-vector__summary {
  display: flex;
  align-items: center;
  gap: 14px;
  cursor: pointer;
  list-style: none;
}
.config-vector__intro {
  flex: 1;
  min-width: 0;
}
.config-vector__title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px 12px;
  font-size: 17px;
  font-weight: 600;
  color: var(--text);
}
.config-optional {
  color: var(--muted);
  font-size: 11px;
  font-weight: 400;
}
.config-vector__description {
  display: block;
  margin-top: 6px;
  color: var(--muted);
  font-size: 13px;
  line-height: 1.65;
}
.config-vector__toggle {
  display: flex;
  align-items: center;
  gap: 6px;
  color: var(--brand);
  font-size: 12px;
}
.config-vector__body {
  padding-top: 26px;
}
.config-vector__guide {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px 16px;
  padding: 13px 16px;
  margin-bottom: 24px;
  border-radius: 12px;
  background: var(--bg);
  font-size: 12px;
  line-height: 1.75;
}
.config-vector__guide p {
  margin: 0;
  color: var(--text-secondary);
}
.config-vector__guide a {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: var(--brand);
  text-decoration: none;
  white-space: nowrap;
}
.config-note {
  margin: -3px 0 20px;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.8;
}
.config-vector__rebuild-note {
  margin: 18px 0 0;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.8;
}
.config-error {
  margin: 18px 0 0;
  padding: 13px 17px;
  border-radius: 12px;
  color: var(--red);
  background: var(--red-soft);
  font-size: 13px;
  line-height: 1.7;
}
.config-automation-list {
  display: flex;
  flex-direction: column;
}
.config-automation-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  padding: 14px 0;
  border-top: 1px solid var(--line);
}
.config-automation-item__info {
  flex: 1;
  min-width: 0;
}
.config-automation-item__title {
  display: block;
  font-size: 14px;
  font-weight: 600;
  color: var(--text);
  margin-bottom: 4px;
  cursor: pointer;
}
.config-automation-item__desc {
  margin: 0;
  font-size: 12px;
  color: var(--muted);
  line-height: 1.6;
}

.config-endpoint-preview {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 6px 10px;
  margin: 14px 0 0;
  padding: 9px 12px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--bg);
  font-size: 12px;
  line-height: 1.6;
}
.config-endpoint-preview span {
  flex-shrink: 0;
  color: var(--muted);
}
.config-endpoint-preview code {
  color: var(--text-secondary);
  font-family: var(--font-mono);
  font-size: 12px;
  word-break: break-all;
}
.config-test-feedback {
  display: flex;
  align-items: flex-start;
  gap: 7px;
  margin: 12px 0 0;
  padding: 10px 12px;
  border-radius: 10px;
  font-size: 12.5px;
  line-height: 1.65;
  overflow-wrap: anywhere;
}
.config-test-feedback .app-icon {
  margin-top: 3px;
}
.config-test-feedback--success {
  background: var(--brand-light);
  color: var(--brand);
}
.config-test-feedback--error {
  background: var(--red-soft);
  color: var(--red);
}
.config-section__footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  margin-top: 20px;
  padding-top: 16px;
  border-top: 1px solid var(--line);
}
.config-section__status {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--muted);
  font-size: 12.5px;
}
.config-section__status.is-dirty {
  color: var(--brand);
  font-weight: 500;
}
.config-section__actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.config-section__actions :deep(.el-button + .el-button) {
  margin-left: 0;
}
.config-dirty-badge {
  padding: 1px 7px;
  border-radius: 999px;
  background: var(--brand-soft);
  color: var(--brand);
  font-size: 11px;
  font-weight: 600;
}
.config-save-bar {
  position: sticky;
  bottom: 18px;
  z-index: 5;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 16px 22px;
  margin-top: 22px;
  border: 1px solid var(--line);
  border-radius: 16px;
  background: var(--panel);
  box-shadow: var(--shadow);
}
.config-save-bar > p {
  display: flex;
  align-items: center;
  gap: 7px;
  margin: 0;
  color: var(--muted);
  font-size: 12px;
}
.config-save-bar > div {
  display: flex;
  gap: 10px;
}
.config-save-bar :deep(.el-button + .el-button) {
  margin-left: 0;
}
.config-secondary-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 18px;
  padding: 18px 3px 0;
}
.config-state {
  min-height: 220px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-direction: column;
  gap: 12px;
  color: var(--muted);
  text-align: center;
}
.config-state h2 {
  margin: 0;
  color: var(--text);
  font-size: 18px;
}
.config-state p {
  margin: 0;
  font-size: 14px;
  line-height: 1.8;
}
.ai-settings button:disabled {
  cursor: not-allowed;
  opacity: 0.55;
}
.ai-settings summary:focus-visible,
.ai-settings button:focus-visible {
  outline: 2px solid var(--brand);
  outline-offset: 4px;
  border-radius: 5px;
}

@media (max-width: 900px) {
  .config-mode {
    align-items: flex-start;
    flex-direction: column;
  }
  .config-mode p {
    max-width: none;
  }
}
@media (max-width: 760px) {
  .ai-settings__header {
    align-items: flex-start;
    gap: 24px;
  }
  .config-scope {
    width: 100%;
  }
  .config-scope button {
    flex: 1;
    min-height: 44px;
  }
  .config-context {
    gap: 8px;
    margin-bottom: 32px;
    font-size: 13px;
  }
  .config-context p {
    width: 100%;
  }
  .config-form > fieldset {
    gap: 0;
  }
  .config-mode,
  .config-section {
    padding: 28px 0;
    border: 0;
    border-top: 1px solid var(--line);
    border-radius: 0;
    background: transparent;
  }
  .config-mode {
    padding-top: 0;
    border-top: 0;
    gap: 20px;
  }
  .config-mode h2,
  .config-section__heading h2,
  .config-vector__title {
    font-size: 21px;
  }
  .config-mode p,
  .config-section__heading p,
  .config-vector__description {
    font-size: 14px;
    line-height: 1.8;
  }
  .config-section__heading {
    margin-bottom: 24px;
  }
  .config-section__icon {
    display: none;
  }
  .config-mode__choices {
    width: 100%;
  }
  .config-mode__choices label {
    display: flex;
    flex: 1;
    align-items: center;
    justify-content: center;
    min-height: 44px;
    padding: 10px 6px;
    font-size: 14px;
  }
  .config-mode__choices .is-selected {
    color: var(--text);
  }
  .config-automation-item {
    gap: 20px;
    padding: 18px 0;
  }
  .config-automation-item:first-child {
    padding-top: 0;
    border-top: 0;
  }
  .config-automation-item:last-child {
    padding-bottom: 0;
  }
  .config-automation-item__title {
    font-size: 16px;
  }
  .config-automation-item__desc {
    font-size: 13px;
    line-height: 1.8;
  }
  .config-fields {
    grid-template-columns: minmax(0, 1fr);
  }
  .config-section :deep(.el-form-item) {
    margin-bottom: 26px;
  }
  .config-section :deep(.el-form-item__label) {
    font-size: 14px;
  }
  .config-section :deep(.el-input__inner) {
    font-size: 16px;
  }
  .config-field-help {
    font-size: 13px;
    line-height: 1.8;
    overflow-wrap: anywhere;
  }
  .config-vector__summary {
    gap: 12px;
    align-items: flex-start;
  }
  .config-vector__title {
    gap: 6px 12px;
  }
  .config-vector__toggle {
    min-height: 32px;
    margin-top: 0;
    font-size: 14px;
  }
  .config-vector__guide {
    padding: 16px;
    background: var(--panel);
    font-size: 13px;
  }
  .config-save-bar {
    bottom: calc(12px + env(safe-area-inset-bottom));
    flex-wrap: wrap;
    gap: 12px;
    padding: 16px;
    margin-top: 8px;
    border: 0;
    border-radius: 16px;
    box-shadow: var(--shadow);
  }
  .config-save-bar > div {
    width: 100%;
    gap: 12px;
  }
  .config-save-bar :deep(.el-button) {
    padding-inline: 14px;
  }
  .config-save-bar :deep(.el-button--primary) {
    flex: 1;
  }
  .config-save-bar :deep(.el-button:not(.el-button--primary)) {
    flex: 0 0 auto;
    border-color: transparent;
    background: transparent;
    color: var(--muted);
  }
  .config-secondary-actions {
    justify-content: center;
    gap: 12px 24px;
  }
  .config-secondary-actions button {
    min-height: 44px;
    font-size: 13px;
  }
}
@media (max-width: 360px) {
  .config-optional {
    width: 100%;
  }
  .config-save-bar :deep(.el-button) {
    padding-inline: 10px;
  }
}
</style>
