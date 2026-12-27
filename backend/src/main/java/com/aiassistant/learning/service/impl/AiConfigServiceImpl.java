package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.security.OutboundUrlGuard;
import com.aiassistant.learning.common.security.SecretCipher;
import com.aiassistant.learning.common.security.UserRoles;
import com.aiassistant.learning.common.util.ApiKeyMasker;
import com.aiassistant.learning.config.AiProperties;
import com.aiassistant.learning.context.UserContext;
import com.aiassistant.learning.dto.ai.AiConfigUpdateRequest;
import com.aiassistant.learning.entity.AiConfig;
import com.aiassistant.learning.mapper.AiConfigMapper;
import com.aiassistant.learning.mapper.SysUserMapper;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.vo.ai.AiConfigVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Resolves AI config with this priority:
 * personal user config -> administrator shared config -> legacy JSON file -> env/application config.
 */
@Service
public class AiConfigServiceImpl implements AiConfigService {

    private static final String SCOPE_GLOBAL = "GLOBAL";
    private static final String SCOPE_USER = "USER";
    private static final long GLOBAL_USER_ID = 0L;

    private static final String CHAT_PROVIDER_OPENAI_COMPATIBLE = "OPENAI_COMPATIBLE";
    private static final String CHAT_PROVIDER_DEEPSEEK = "DEEPSEEK";
    private static final String CHAT_PROVIDER_DOUBAO_ARK = "DOUBAO_ARK";
    private static final String EMBEDDING_PROVIDER_OPENAI_COMPATIBLE = "OPENAI_COMPATIBLE";
    private static final String UPDATE_SCOPE_ALL = "ALL";
    private static final String UPDATE_SCOPE_GENERAL = "GENERAL";
    private static final String UPDATE_SCOPE_CHAT = "CHAT";
    private static final String UPDATE_SCOPE_EMBEDDING = "EMBEDDING";
    private static final Logger log = LoggerFactory.getLogger(AiConfigServiceImpl.class);

    private final AiProperties aiProperties;
    private final ObjectMapper objectMapper;
    private final AiConfigMapper aiConfigMapper;
    private final SysUserMapper sysUserMapper;
    /** API Key 落库前加密、读出后解密。 */
    private final SecretCipher secretCipher;
    /** 校验用户填写的服务地址，防止 SSRF。 */
    private final OutboundUrlGuard outboundUrlGuard;
    private final EmbeddingDimensionGuard embeddingDimensionGuard;

    public AiConfigServiceImpl(
            AiProperties aiProperties,
            ObjectMapper objectMapper,
            AiConfigMapper aiConfigMapper,
            SysUserMapper sysUserMapper,
            SecretCipher secretCipher,
            OutboundUrlGuard outboundUrlGuard,
            EmbeddingDimensionGuard embeddingDimensionGuard
    ) {
        this.aiProperties = aiProperties;
        this.objectMapper = objectMapper;
        this.aiConfigMapper = aiConfigMapper;
        this.sysUserMapper = sysUserMapper;
        this.secretCipher = secretCipher;
        this.outboundUrlGuard = outboundUrlGuard;
        this.embeddingDimensionGuard = embeddingDimensionGuard;
    }

    @Override
    public AiConfigVO getConfig(Long userId) {
        requireUser(userId);
        return buildConfigVO(userId, resolveEffectiveConfig(userId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AiConfigVO updateConfig(Long userId, AiConfigUpdateRequest request) {
        return updateGlobalConfig(userId, request);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AiConfigVO clearUserConfig(Long userId) {
        requireAdmin(userId);
        aiConfigMapper.delete(new LambdaQueryWrapper<AiConfig>()
                .eq(AiConfig::getScope, SCOPE_USER)
                .eq(AiConfig::getUserId, userId));
        return getConfig(userId);
    }

    @Override
    public AiConfigVO getGlobalConfig(Long userId) {
        requireAdmin(userId);
        return buildConfigVO(userId, resolveAdminGlobalConfig());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AiConfigVO updateGlobalConfig(Long userId, AiConfigUpdateRequest request) {
        requireAdmin(userId);
        String updateScope = normalizeUpdateScope(request.getUpdateScope());
        AiConfig existing = findConfig(SCOPE_GLOBAL, GLOBAL_USER_ID);
        ConfigDraft legacyFallback = resolveLegacyFallback();
        ConfigDraft previous = existing == null ? null : fromEntity(existing);
        ConfigDraft target = buildTargetConfig(
                request,
                previous,
                legacyFallback,
                true,
                updateScope
        );
        validateEndpoints(target, updateScope);
        validateConfig(target, updateScope);
        if (!UPDATE_SCOPE_CHAT.equals(updateScope) && Boolean.TRUE.equals(target.enabled)) {
            ConfigDraft current = mergeDraft(previous, legacyFallback, true);
            boolean mock = Boolean.TRUE.equals(target.mockMode);
            boolean modeChanged = !Boolean.TRUE.equals(current.enabled) || mock != Boolean.TRUE.equals(current.mockMode);
            ResolvedAiConfig next = toResolvedConfig(target);
            // 常规开关及聊天配置独立保存。仅在启用或更换实际向量来源时校验，Mock 不会发出模型请求。
            if ((modeChanged || (!mock && !usesSameEmbeddingEndpoint(current, target)))
                    && (mock || (hasText(next.embeddingApiKey()) && hasText(next.defaultEmbeddingModel())))) {
                embeddingDimensionGuard.validateSwitch(next);
            }
        }
        upsertConfig(existing, SCOPE_GLOBAL, GLOBAL_USER_ID, target);
        return getGlobalConfig(userId);
    }

    @Override
    public ResolvedAiConfig getResolvedConfig() {
        return getResolvedConfig(UserContext.getCurrentUserId());
    }

    @Override
    public ResolvedAiConfig getResolvedConfig(Long userId) {
        return toResolvedConfig(resolveEffectiveConfig(userId).config);
    }

    private EffectiveConfig resolveEffectiveConfig(Long userId) {
        // AI 配置统一由管理员维护，所有用户均使用管理员配置的全局共享配置。
        return resolveSharedConfig();
    }

    private EffectiveConfig resolveAdminGlobalConfig() {
        ConfigDraft fallback = resolveLegacyFallback();
        String source = hasAnyValue(loadLegacyConfig()) ? "LEGACY" : "ENV";

        AiConfig globalConfig = findConfig(SCOPE_GLOBAL, GLOBAL_USER_ID);
        if (globalConfig != null) {
            ConfigDraft globalDraft = mergeDraft(fromEntity(globalConfig), fallback, true);
            globalDraft.sharedScope = true;
            return new EffectiveConfig(globalDraft, SCOPE_GLOBAL);
        }
        return new EffectiveConfig(fallback, source);
    }

    private EffectiveConfig resolveSharedConfig() {
        ConfigDraft fallback = resolveLegacyFallback();
        String source = hasAnyValue(loadLegacyConfig()) ? "LEGACY" : "ENV";

        AiConfig globalConfig = findConfig(SCOPE_GLOBAL, GLOBAL_USER_ID);
        if (globalConfig != null) {
            ConfigDraft globalDraft = mergeDraft(fromEntity(globalConfig), fallback, true);
            globalDraft.sharedScope = true;
            if (isUsableConfig(globalDraft)) {
                return new EffectiveConfig(globalDraft, SCOPE_GLOBAL);
            }
        }
        return new EffectiveConfig(fallback, source);
    }

    private ConfigDraft resolveLegacyFallback() {
        ConfigDraft fallback = mergeDraft(loadLegacyConfig(), fromProperties(), true);
        fallback.sharedScope = true;
        return fallback;
    }

    private String normalizeUpdateScope(String rawScope) {
        String normalized = normalizeText(rawScope, true);
        if (!hasText(normalized)) {
            return UPDATE_SCOPE_ALL;
        }
        return switch (normalized) {
            case UPDATE_SCOPE_ALL, UPDATE_SCOPE_GENERAL, UPDATE_SCOPE_CHAT, UPDATE_SCOPE_EMBEDDING -> normalized;
            default -> throw new BusinessException("不支持的配置保存范围: " + rawScope);
        };
    }

    /**
     * 根据请求组装要保存的配置。
     *
     * @param sharedScope 是否为共享配置（管理员维护）。共享配置允许回落到环境变量中的 Key；
     *                    但沿用旧 Key 时要求服务主机不变，否则管理员只改 Base URL 就能把共享 Key 发到自己的服务器上。
     * @param updateScope 本次保存的作用范围（ALL / GENERAL / CHAT / EMBEDDING），未包含的分段保持原有已保存值不变。
     */
    private ConfigDraft buildTargetConfig(
            AiConfigUpdateRequest request,
            ConfigDraft existing,
            ConfigDraft fallback,
            boolean sharedScope,
            String updateScope
    ) {
        boolean includeGeneral = UPDATE_SCOPE_ALL.equals(updateScope) || UPDATE_SCOPE_GENERAL.equals(updateScope);
        boolean includeChat = UPDATE_SCOPE_ALL.equals(updateScope) || UPDATE_SCOPE_CHAT.equals(updateScope);
        boolean includeEmbedding = UPDATE_SCOPE_ALL.equals(updateScope) || UPDATE_SCOPE_EMBEDDING.equals(updateScope);

        ConfigDraft target = new ConfigDraft();
        target.sharedScope = sharedScope;
        target.enabled = (!includeGeneral || request.getEnabled() == null)
                ? firstNonNull(bool(existing, "enabled"), fallback.enabled)
                : request.getEnabled();
        target.mockMode = (!includeGeneral || request.getMockMode() == null)
                ? firstNonNull(bool(existing, "mockMode"), fallback.mockMode)
                : request.getMockMode();
        target.autoSummary = (!includeGeneral || request.getAutoSummary() == null)
                ? firstNonNull(bool(existing, "autoSummary"), fallback.autoSummary, Boolean.TRUE)
                : request.getAutoSummary();
        target.autoEmbedding = (!includeGeneral || request.getAutoEmbedding() == null)
                ? firstNonNull(bool(existing, "autoEmbedding"), fallback.autoEmbedding, Boolean.TRUE)
                : request.getAutoEmbedding();

        target.chatProviderType = pickText(
                includeChat ? request.getChatProviderType() : null,
                text(existing, "chatProviderType"),
                fallback.chatProviderType
        );
        target.baseUrl = pickText(
                includeChat ? request.getBaseUrl() : null,
                text(existing, "baseUrl"),
                fallback.baseUrl
        );
        target.chatPath = pickText(
                includeChat ? request.getChatPath() : null,
                text(existing, "chatPath"),
                fallback.chatPath
        );
        target.defaultModel = pickText(
                includeChat ? request.getDefaultModel() : null,
                text(existing, "defaultModel"),
                fallback.defaultModel
        );

        target.embeddingProviderType = pickText(
                includeEmbedding ? request.getEmbeddingProviderType() : null,
                text(existing, "embeddingProviderType"),
                fallback.embeddingProviderType
        );
        target.embeddingBaseUrl = pickText(
                includeEmbedding ? request.getEmbeddingBaseUrl() : null,
                text(existing, "embeddingBaseUrl"),
                fallback.embeddingBaseUrl
        );
        target.embeddingPath = pickText(
                includeEmbedding ? request.getEmbeddingPath() : null,
                text(existing, "embeddingPath"),
                fallback.embeddingPath
        );
        target.defaultEmbeddingModel = pickText(
                includeEmbedding ? request.getDefaultEmbeddingModel() : null,
                text(existing, "defaultEmbeddingModel"),
                fallback.defaultEmbeddingModel
        );

        boolean realCalls = Boolean.TRUE.equals(target.enabled) && !Boolean.TRUE.equals(target.mockMode);
        ResolvedAiConfig targetEndpoints = toResolvedConfig(target);
        // 旧 Key 实际生效时对应的地址：已保存的字段优先，没填的字段落到同一份兜底配置上。
        ResolvedAiConfig existingEndpoints = toResolvedConfig(mergeDraft(existing, fallback, sharedScope));
        ResolvedAiConfig fallbackEndpoints = toResolvedConfig(fallback);
        target.apiKey = resolveSecret(
                includeChat ? request.getApiKey() : null,
                List.of(
                        new SecretSource(text(existing, "apiKey"), existingEndpoints.baseUrl()),
                        new SecretSource(sharedScope ? fallback.apiKey : null, fallbackEndpoints.baseUrl())
                ),
                targetEndpoints.baseUrl(),
                sharedScope,
                "聊天",
                realCalls && (includeChat || includeGeneral)
        );
        target.embeddingApiKey = resolveSecret(
                includeEmbedding ? request.getEmbeddingApiKey() : null,
                List.of(
                        new SecretSource(text(existing, "embeddingApiKey"), existingEndpoints.embeddingBaseUrl()),
                        new SecretSource(sharedScope ? fallback.embeddingApiKey : null, fallbackEndpoints.embeddingBaseUrl())
                ),
                targetEndpoints.embeddingBaseUrl(),
                sharedScope,
                "向量",
                realCalls && includeEmbedding
        );
        return target;
    }

    /**
     * 决定保存时使用哪个 Key：请求里填了新 Key 就用新的；留空时才沿用已有 Key。
     *
     * <p>共享配置沿用已有 Key 的前提是服务主机没有变化。主机变了就不再沿用，
     * 需要真实调用时直接提示重新填写；Mock / 关闭状态下则把 Key 清空。</p>
     *
     * @param candidates 按优先级排列的可沿用 Key 及其原本对应的服务地址
     * @param checkHost 是否要求服务主机不变（共享配置为 true）
     */
    private String resolveSecret(
            String requestedSecret,
            List<SecretSource> candidates,
            String targetUrl,
            boolean checkHost,
            String label,
            boolean realCalls
    ) {
        String provided = normalizeSecret(requestedSecret);
        if (hasText(provided)) {
            return provided;
        }
        boolean droppedForNewHost = false;
        for (SecretSource candidate : candidates) {
            String secret = normalizeSecret(candidate.secret());
            if (!hasText(secret)) {
                continue;
            }
            if (!checkHost || sameOrigin(candidate.url(), targetUrl)) {
                return secret;
            }
            droppedForNewHost = true;
        }
        if (droppedForNewHost && realCalls) {
            throw new BusinessException(label + "服务地址已改为 " + hostOf(targetUrl)
                    + "，请重新填写对应的 API Key（为防止密钥被发送到新地址，原 Key 不会沿用）");
        }
        return null;
    }

    /**
     * 可沿用的 Key 及其原本对应的服务地址。
     */
    private record SecretSource(String secret, String url) {
    }

    /**
     * 校验要保存的聊天 / 向量服务地址（Base URL + 接口路径），拒绝非 http(s)、内网、本机等地址。
     *
     * <p>Mock 或关闭状态下也校验：地址保存后随时可能被切换为真实调用。按 updateScope 仅校验本次修改的分段，
     * 避免单独保存对话模型或向量模型时被另一侧未配置项阻塞。</p>
     */
    private void validateEndpoints(ConfigDraft draft, String updateScope) {
        ResolvedAiConfig config = toResolvedConfig(draft);
        boolean validateChat = !UPDATE_SCOPE_EMBEDDING.equals(updateScope);
        boolean validateEmbedding = !UPDATE_SCOPE_CHAT.equals(updateScope);
        if (validateChat) {
            outboundUrlGuard.validateConfiguredUrl(
                    OutboundUrlGuard.joinUrl(config.baseUrl(), config.chatPath(), "聊天服务地址").toString(), "聊天服务地址");
        }
        if (validateEmbedding) {
            outboundUrlGuard.validateConfiguredUrl(
                    OutboundUrlGuard.joinUrl(config.embeddingBaseUrl(), config.embeddingPath(), "向量服务地址").toString(),
                    "向量服务地址");
        }
    }

    private void validateConfig(ConfigDraft draft, String updateScope) {
        ResolvedAiConfig config = toResolvedConfig(draft);
        if (!Boolean.TRUE.equals(config.enabled())) {
            return;
        }
        if (Boolean.TRUE.equals(config.mockMode())) {
            return;
        }
        boolean validateChat = !UPDATE_SCOPE_EMBEDDING.equals(updateScope);
        boolean validateEmbedding = UPDATE_SCOPE_ALL.equals(updateScope) || UPDATE_SCOPE_EMBEDDING.equals(updateScope);
        if (validateChat) {
            if (!isSupportedChatProvider(config.chatProviderType())) {
                throw new BusinessException("不支持的聊天模型 Provider: " + config.chatProviderType());
            }
            if (!hasText(config.baseUrl())) {
                throw new BusinessException("请填写 AI Base URL");
            }
            if (!hasText(config.chatPath())) {
                throw new BusinessException("请填写 AI Chat Path");
            }
            if (!hasText(config.defaultModel())) {
                throw new BusinessException("请填写默认模型");
            }
            if (!hasText(config.apiKey())) {
                throw new BusinessException("请填写当前配置作用域自己的 AI API Key。普通用户不填写个人 Key 时，只有接口地址、路径和模型与共享配置一致，才会复用管理员共享 Key。");
            }
        }
        if (validateEmbedding) {
            if (!hasText(config.embeddingBaseUrl())) {
                throw new BusinessException("请填写向量服务地址");
            }
            if (!hasText(config.embeddingPath())) {
                throw new BusinessException("请填写向量接口路径");
            }
            if (!hasText(config.defaultEmbeddingModel())) {
                throw new BusinessException("请填写向量模型名称");
            }
            if (!hasText(config.embeddingApiKey())) {
                throw new BusinessException("请填写向量 API Key：向量服务与聊天服务不在同一主机，或与共享配置不一致时，不会复用其他 Key。");
            }
        }
    }

    private void upsertConfig(AiConfig existing, String scope, Long userId, ConfigDraft draft) {
        AiConfig entity = existing == null ? new AiConfig() : existing;
        entity.setScope(scope);
        entity.setUserId(userId);
        entity.setEnabled(draft.enabled);
        entity.setMockMode(draft.mockMode);
        entity.setAutoSummary(draft.autoSummary == null ? Boolean.TRUE : draft.autoSummary);
        entity.setAutoEmbedding(draft.autoEmbedding == null ? Boolean.TRUE : draft.autoEmbedding);
        entity.setChatProviderType(normalizeText(draft.chatProviderType, true));
        entity.setBaseUrl(normalizeText(draft.baseUrl, false));
        entity.setChatPath(normalizeText(draft.chatPath, false));
        entity.setApiKey(secretCipher.encrypt(normalizeSecret(draft.apiKey)));
        entity.setDefaultModel(normalizeText(draft.defaultModel, false));
        entity.setEmbeddingProviderType(normalizeText(draft.embeddingProviderType, true));
        entity.setEmbeddingBaseUrl(normalizeText(draft.embeddingBaseUrl, false));
        entity.setEmbeddingPath(normalizeText(draft.embeddingPath, false));
        entity.setEmbeddingApiKey(secretCipher.encrypt(normalizeSecret(draft.embeddingApiKey)));
        entity.setDefaultEmbeddingModel(normalizeText(draft.defaultEmbeddingModel, false));

        if (existing == null) {
            aiConfigMapper.insert(entity);
            return;
        }
        aiConfigMapper.updateById(entity);
    }

    private AiConfigVO buildConfigVO(Long userId, EffectiveConfig effectiveConfig) {
        ResolvedAiConfig resolvedConfig = toResolvedConfig(effectiveConfig.config);
        return AiConfigVO.builder()
                .enabled(Boolean.TRUE.equals(resolvedConfig.enabled()))
                .mockMode(Boolean.TRUE.equals(resolvedConfig.mockMode()))
                .autoSummary(Boolean.TRUE.equals(resolvedConfig.autoSummary()))
                .autoEmbedding(Boolean.TRUE.equals(resolvedConfig.autoEmbedding()))
                .configSource(effectiveConfig.source)
                .canManageGlobal(isAdmin(userId))
                .personalConfigured(false)
                .globalConfigured(findConfig(SCOPE_GLOBAL, GLOBAL_USER_ID) != null)
                .chatProviderType(resolvedConfig.chatProviderType())
                .baseUrl(resolvedConfig.baseUrl())
                .chatPath(resolvedConfig.chatPath())
                .defaultModel(resolvedConfig.defaultModel())
                .apiKeyConfigured(hasText(resolvedConfig.apiKey()))
                .apiKeyPreview(maskApiKey(resolvedConfig.apiKey()))
                .embeddingProviderType(resolvedConfig.embeddingProviderType())
                .embeddingBaseUrl(resolvedConfig.embeddingBaseUrl())
                .embeddingPath(resolvedConfig.embeddingPath())
                .defaultEmbeddingModel(resolvedConfig.defaultEmbeddingModel())
                .embeddingApiKeyConfigured(hasText(resolvedConfig.embeddingApiKey()))
                .embeddingApiKeyPreview(maskApiKey(resolvedConfig.embeddingApiKey()))
                .build();
    }

    private ResolvedAiConfig toResolvedConfig(ConfigDraft draft) {
        String chatProviderType = normalizeText(draft.chatProviderType, true);
        if (!hasText(chatProviderType)) {
            chatProviderType = CHAT_PROVIDER_OPENAI_COMPATIBLE;
        }

        String baseUrl = normalizeText(draft.baseUrl, false);
        if (!hasText(baseUrl)) {
            baseUrl = switch (chatProviderType) {
                case CHAT_PROVIDER_DEEPSEEK -> "https://api.deepseek.com";
                case CHAT_PROVIDER_DOUBAO_ARK -> "https://ark.cn-beijing.volces.com";
                default -> "https://api.openai.com";
            };
        }

        String chatPath = normalizeText(draft.chatPath, false);
        if (!hasText(chatPath)) {
            chatPath = switch (chatProviderType) {
                case CHAT_PROVIDER_DEEPSEEK -> "/chat/completions";
                case CHAT_PROVIDER_DOUBAO_ARK -> "/api/v3/responses";
                default -> "/v1/chat/completions";
            };
        }

        String defaultModel = normalizeText(draft.defaultModel, false);
        if (!hasText(defaultModel) && CHAT_PROVIDER_DEEPSEEK.equals(chatProviderType)) {
            defaultModel = "deepseek-chat";
        }

        String embeddingProviderType = normalizeText(draft.embeddingProviderType, true);
        if (!hasText(embeddingProviderType)) {
            embeddingProviderType = EMBEDDING_PROVIDER_OPENAI_COMPATIBLE;
        }

        String embeddingBaseUrl = normalizeText(draft.embeddingBaseUrl, false);
        if (!hasText(embeddingBaseUrl)) {
            embeddingBaseUrl = baseUrl;
        }

        String embeddingPath = normalizeText(draft.embeddingPath, false);
        if (!hasText(embeddingPath)) {
            embeddingPath = hasText(chatPath) && chatPath.contains("/chat/completions")
                    ? chatPath.replace("/chat/completions", "/embeddings")
                    : "/v1/embeddings";
        }

        String apiKey = normalizeSecret(draft.apiKey);
        String embeddingApiKey = normalizeSecret(draft.embeddingApiKey);
        // 没有单独的向量 Key 时可借用聊天 Key；但共享 Key 只借给同一主机的向量服务，
        // 否则把向量地址改成别的主机就能让共享聊天 Key 被发过去。
        if (!hasText(embeddingApiKey)
                && !draft.sharedChatKeyInherited
                && (!draft.sharedScope || sameOrigin(embeddingBaseUrl, baseUrl))) {
            embeddingApiKey = apiKey;
        }

        String defaultEmbeddingModel = normalizeText(draft.defaultEmbeddingModel, false);
        if (!hasText(defaultEmbeddingModel)) {
            defaultEmbeddingModel = defaultModel;
        }

        return new ResolvedAiConfig(
                draft.enabled,
                draft.mockMode,
                draft.autoSummary == null ? Boolean.TRUE : draft.autoSummary,
                draft.autoEmbedding == null ? Boolean.TRUE : draft.autoEmbedding,
                chatProviderType,
                baseUrl,
                chatPath,
                embeddingProviderType,
                embeddingBaseUrl,
                embeddingPath,
                apiKey,
                embeddingApiKey,
                defaultModel,
                defaultEmbeddingModel
        );
    }

    private ConfigDraft mergeDraft(ConfigDraft override, ConfigDraft fallback, boolean allowFallbackSecrets) {
        ConfigDraft result = new ConfigDraft();
        ConfigDraft safeOverride = override == null ? new ConfigDraft() : override;
        ConfigDraft safeFallback = fallback == null ? new ConfigDraft() : fallback;
        result.enabled = firstNonNull(safeOverride.enabled, safeFallback.enabled);
        result.mockMode = firstNonNull(safeOverride.mockMode, safeFallback.mockMode);
        result.autoSummary = firstNonNull(safeOverride.autoSummary, safeFallback.autoSummary, Boolean.TRUE);
        result.autoEmbedding = firstNonNull(safeOverride.autoEmbedding, safeFallback.autoEmbedding, Boolean.TRUE);
        result.chatProviderType = pickText(safeOverride.chatProviderType, safeFallback.chatProviderType);
        result.baseUrl = pickText(safeOverride.baseUrl, safeFallback.baseUrl);
        result.chatPath = pickText(safeOverride.chatPath, safeFallback.chatPath);
        result.defaultModel = pickText(safeOverride.defaultModel, safeFallback.defaultModel);
        result.embeddingProviderType = pickText(safeOverride.embeddingProviderType, safeFallback.embeddingProviderType);
        result.embeddingBaseUrl = pickText(safeOverride.embeddingBaseUrl, safeFallback.embeddingBaseUrl);
        result.embeddingPath = pickText(safeOverride.embeddingPath, safeFallback.embeddingPath);
        result.defaultEmbeddingModel = pickText(safeOverride.defaultEmbeddingModel, safeFallback.defaultEmbeddingModel);
        // 兜底配置里的 Key 只补给同一服务主机：保存的地址指向别的主机时，不能把兜底 Key 一起带过去。
        ResolvedAiConfig resultEndpoints = toResolvedConfig(result);
        ResolvedAiConfig fallbackEndpoints = toResolvedConfig(safeFallback);
        boolean fallbackChatKeyAllowed = allowFallbackSecrets
                && sameOrigin(resultEndpoints.baseUrl(), fallbackEndpoints.baseUrl());
        boolean fallbackEmbeddingKeyAllowed = allowFallbackSecrets
                && sameOrigin(resultEndpoints.embeddingBaseUrl(), fallbackEndpoints.embeddingBaseUrl());
        result.apiKey = pickSecret(safeOverride.apiKey, fallbackChatKeyAllowed ? safeFallback.apiKey : null);
        result.embeddingApiKey = pickSecret(
                safeOverride.embeddingApiKey,
                fallbackEmbeddingKeyAllowed ? safeFallback.embeddingApiKey : null
        );
        return result;
    }

    private ConfigDraft applySharedSecretsWhenEndpointMatches(ConfigDraft draft, ConfigDraft sharedConfig) {
        ConfigDraft result = copyDraft(draft);
        if (sharedConfig == null) {
            return result;
        }
        ResolvedAiConfig sharedResolved = toResolvedConfig(sharedConfig);
        if (!hasText(result.apiKey)
                && hasText(sharedResolved.apiKey())
                && usesSameChatEndpoint(result, sharedConfig)) {
            result.apiKey = sharedResolved.apiKey();
            // 继承的聊天 Key 不能绕过下面的向量端点匹配，流向自定义向量服务。
            result.sharedChatKeyInherited = true;
        }
        if (!hasText(result.embeddingApiKey)
                && hasText(sharedResolved.embeddingApiKey())
                && usesSameEmbeddingEndpoint(result, sharedConfig)) {
            result.embeddingApiKey = sharedResolved.embeddingApiKey();
        }
        return result;
    }

    private boolean usesSameChatEndpoint(ConfigDraft draft, ConfigDraft sharedConfig) {
        ResolvedAiConfig current = toResolvedConfig(draft);
        ResolvedAiConfig shared = toResolvedConfig(sharedConfig);
        return sameConfigValue(current.chatProviderType(), shared.chatProviderType())
                && sameUrl(current.baseUrl(), shared.baseUrl())
                && samePath(current.chatPath(), shared.chatPath())
                && sameConfigValue(current.defaultModel(), shared.defaultModel());
    }

    private boolean usesSameEmbeddingEndpoint(ConfigDraft draft, ConfigDraft sharedConfig) {
        ResolvedAiConfig current = toResolvedConfig(draft);
        ResolvedAiConfig shared = toResolvedConfig(sharedConfig);
        return sameConfigValue(current.embeddingProviderType(), shared.embeddingProviderType())
                && sameUrl(current.embeddingBaseUrl(), shared.embeddingBaseUrl())
                && samePath(current.embeddingPath(), shared.embeddingPath())
                && sameConfigValue(current.defaultEmbeddingModel(), shared.defaultEmbeddingModel());
    }

    private ConfigDraft copyDraft(ConfigDraft draft) {
        ConfigDraft source = draft == null ? new ConfigDraft() : draft;
        ConfigDraft target = new ConfigDraft();
        target.enabled = source.enabled;
        target.mockMode = source.mockMode;
        target.autoSummary = source.autoSummary;
        target.autoEmbedding = source.autoEmbedding;
        target.chatProviderType = source.chatProviderType;
        target.baseUrl = source.baseUrl;
        target.chatPath = source.chatPath;
        target.apiKey = source.apiKey;
        target.sharedChatKeyInherited = source.sharedChatKeyInherited;
        target.sharedScope = source.sharedScope;
        target.defaultModel = source.defaultModel;
        target.embeddingProviderType = source.embeddingProviderType;
        target.embeddingBaseUrl = source.embeddingBaseUrl;
        target.embeddingPath = source.embeddingPath;
        target.embeddingApiKey = source.embeddingApiKey;
        target.defaultEmbeddingModel = source.defaultEmbeddingModel;
        return target;
    }

    private boolean sameConfigValue(String left, String right) {
        String normalizedLeft = normalizeText(left, false);
        String normalizedRight = normalizeText(right, false);
        if (!hasText(normalizedLeft) && !hasText(normalizedRight)) {
            return true;
        }
        return normalizedLeft != null && normalizedLeft.equals(normalizedRight);
    }

    private boolean sameUrl(String left, String right) {
        return sameConfigValue(trimTrailingSlash(left), trimTrailingSlash(right));
    }

    /**
     * 判断两个地址是否指向同一服务主机（协议、主机名、端口都相同）。无法解析的地址一律视为不同。
     */
    private boolean sameOrigin(String left, String right) {
        String leftOrigin = originOf(left);
        return leftOrigin != null && leftOrigin.equals(originOf(right));
    }

    private String originOf(String url) {
        if (!hasText(url)) {
            return null;
        }
        try {
            URI uri = new URI(url.trim());
            if (uri.getScheme() == null || uri.getHost() == null) {
                return null;
            }
            String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
            int port = uri.getPort() != -1 ? uri.getPort() : ("https".equals(scheme) ? 443 : 80);
            return scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT) + ":" + port;
        } catch (URISyntaxException exception) {
            return null;
        }
    }

    private String hostOf(String url) {
        String origin = originOf(url);
        return origin == null ? "新地址" : origin.substring(origin.indexOf("://") + 3);
    }

    private boolean samePath(String left, String right) {
        return sameConfigValue(normalizePath(left), normalizePath(right));
    }

    private String trimTrailingSlash(String value) {
        String normalized = normalizeText(value, false);
        if (!hasText(normalized)) {
            return null;
        }
        while (normalized.endsWith("/") && normalized.length() > 1) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private String normalizePath(String value) {
        String normalized = normalizeText(value, false);
        if (!hasText(normalized)) {
            return null;
        }
        return normalized.startsWith("/") ? normalized : "/" + normalized;
    }

    private boolean isUsableConfig(ConfigDraft draft) {
        ResolvedAiConfig config = toResolvedConfig(draft);
        if (!Boolean.TRUE.equals(config.enabled())) {
            return true;
        }
        if (Boolean.TRUE.equals(config.mockMode())) {
            return true;
        }
        return hasText(config.apiKey());
    }

    private ConfigDraft fromEntity(AiConfig entity) {
        ConfigDraft draft = new ConfigDraft();
        draft.enabled = entity.getEnabled();
        draft.mockMode = entity.getMockMode();
        draft.autoSummary = entity.getAutoSummary();
        draft.autoEmbedding = entity.getAutoEmbedding();
        draft.chatProviderType = entity.getChatProviderType();
        draft.baseUrl = entity.getBaseUrl();
        draft.chatPath = entity.getChatPath();
        draft.apiKey = decryptSafely(entity.getApiKey(), "apiKey", entity.getUserId());
        draft.defaultModel = entity.getDefaultModel();
        draft.embeddingProviderType = entity.getEmbeddingProviderType();
        draft.embeddingBaseUrl = entity.getEmbeddingBaseUrl();
        draft.embeddingPath = entity.getEmbeddingPath();
        draft.embeddingApiKey = decryptSafely(entity.getEmbeddingApiKey(), "embeddingApiKey", entity.getUserId());
        draft.defaultEmbeddingModel = entity.getDefaultEmbeddingModel();
        return draft;
    }

    private String decryptSafely(String storedValue, String fieldName, Long userId) {
        if (!StringUtils.hasText(storedValue) || !secretCipher.isEncrypted(storedValue)) {
            return storedValue;
        }
        try {
            return secretCipher.decrypt(storedValue);
        } catch (Exception exception) {
            log.warn("用户 {} 的 {} 解密失败（密钥可能已变更或轮换），将重置为空让用户重新配置: {}",
                    userId, fieldName, exception.getMessage());
            return null;
        }
    }

    private ConfigDraft fromProperties() {
        ConfigDraft draft = new ConfigDraft();
        draft.enabled = aiProperties.getEnabled();
        draft.mockMode = aiProperties.getMockMode();
        draft.autoSummary = true;
        draft.autoEmbedding = true;
        draft.chatProviderType = aiProperties.getChatProviderType();
        draft.baseUrl = aiProperties.getBaseUrl();
        draft.chatPath = aiProperties.getChatPath();
        draft.apiKey = aiProperties.getApiKey();
        draft.defaultModel = aiProperties.getDefaultModel();
        draft.embeddingProviderType = aiProperties.getEmbeddingProviderType();
        draft.embeddingBaseUrl = aiProperties.getEmbeddingBaseUrl();
        draft.embeddingPath = aiProperties.getEmbeddingPath();
        draft.embeddingApiKey = aiProperties.getEmbeddingApiKey();
        draft.defaultEmbeddingModel = aiProperties.getDefaultEmbeddingModel();
        return draft;
    }

    private ConfigDraft loadLegacyConfig() {
        Path configPath = resolveConfigPath();
        if (!Files.exists(configPath)) {
            return new ConfigDraft();
        }
        try {
            return objectMapper.readValue(configPath.toFile(), ConfigDraft.class);
        } catch (IOException exception) {
            throw new BusinessException(500, "读取 AI 配置失败: " + exception.getMessage());
        }
    }

    private Path resolveConfigPath() {
        if (hasText(aiProperties.getConfigFile())) {
            return Paths.get(aiProperties.getConfigFile()).toAbsolutePath();
        }
        return Paths.get(System.getProperty("user.dir"), "runtime", "ai-config.json").toAbsolutePath();
    }

    private AiConfig findConfig(String scope, Long userId) {
        return aiConfigMapper.selectOne(new LambdaQueryWrapper<AiConfig>()
                .eq(AiConfig::getScope, scope)
                .eq(AiConfig::getUserId, userId)
                .last("limit 1"));
    }

    private boolean isAdmin(Long userId) {
        if (userId == null) {
            return false;
        }
        return UserRoles.isAdmin(sysUserMapper.selectById(userId));
    }

    private void requireUser(Long userId) {
        if (userId == null) {
            throw new BusinessException(401, "请先登录");
        }
    }

    private void requireAdmin(Long userId) {
        requireUser(userId);
        if (!isAdmin(userId)) {
            throw new BusinessException(403, "只有管理员可以维护共享 AI 配置");
        }
    }

    private boolean isSupportedChatProvider(String providerType) {
        if (!hasText(providerType)) {
            return true;
        }
        String normalized = providerType.trim().toUpperCase();
        return CHAT_PROVIDER_OPENAI_COMPATIBLE.equals(normalized)
                || CHAT_PROVIDER_DEEPSEEK.equals(normalized)
                || CHAT_PROVIDER_DOUBAO_ARK.equals(normalized);
    }

    private boolean hasAnyValue(ConfigDraft draft) {
        if (draft == null) {
            return false;
        }
        return draft.enabled != null
                || draft.mockMode != null
                || hasText(draft.chatProviderType)
                || hasText(draft.baseUrl)
                || hasText(draft.chatPath)
                || hasText(draft.apiKey)
                || hasText(draft.defaultModel)
                || hasText(draft.embeddingProviderType)
                || hasText(draft.embeddingBaseUrl)
                || hasText(draft.embeddingPath)
                || hasText(draft.embeddingApiKey)
                || hasText(draft.defaultEmbeddingModel);
    }

    private String maskApiKey(String apiKey) {
        return ApiKeyMasker.mask(apiKey);
    }

    private String normalizeText(String value, boolean upperCase) {
        if (!hasText(value)) {
            return null;
        }
        String normalized = value.trim();
        return upperCase ? normalized.toUpperCase() : normalized;
    }

    private String pickText(String... values) {
        for (String value : values) {
            if (hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private String pickSecret(String... values) {
        for (String value : values) {
            String secret = normalizeSecret(value);
            if (hasText(secret)) {
                return secret;
            }
        }
        return null;
    }

    private String normalizeSecret(String value) {
        String normalized = normalizeText(value, false);
        return "replace-with-your-api-key".equalsIgnoreCase(normalized) ? null : normalized;
    }

    private boolean hasText(String value) {
        return StringUtils.hasText(value);
    }

    @SafeVarargs
    private final <T> T firstNonNull(T... values) {
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private Boolean bool(ConfigDraft draft, String fieldName) {
        if (draft == null) {
            return null;
        }
        return switch (fieldName) {
            case "enabled" -> draft.enabled;
            case "mockMode" -> draft.mockMode;
            case "autoSummary" -> draft.autoSummary;
            case "autoEmbedding" -> draft.autoEmbedding;
            default -> null;
        };
    }

    private String text(ConfigDraft draft, String fieldName) {
        if (draft == null) {
            return null;
        }
        return switch (fieldName) {
            case "chatProviderType" -> draft.chatProviderType;
            case "baseUrl" -> draft.baseUrl;
            case "chatPath" -> draft.chatPath;
            case "apiKey" -> draft.apiKey;
            case "defaultModel" -> draft.defaultModel;
            case "embeddingProviderType" -> draft.embeddingProviderType;
            case "embeddingBaseUrl" -> draft.embeddingBaseUrl;
            case "embeddingPath" -> draft.embeddingPath;
            case "embeddingApiKey" -> draft.embeddingApiKey;
            case "defaultEmbeddingModel" -> draft.defaultEmbeddingModel;
            default -> null;
        };
    }

    private record EffectiveConfig(ConfigDraft config, String source) {
    }

    private static class ConfigDraft {

        private Boolean enabled;
        private Boolean mockMode;
        private Boolean autoSummary;
        private Boolean autoEmbedding;
        private String chatProviderType;
        private String baseUrl;
        private String chatPath;
        private String apiKey;
        @JsonIgnore
        private boolean sharedChatKeyInherited;
        /** 是否为共享配置（管理员共享配置或环境变量），共享 Key 只能发往原来的服务主机。 */
        @JsonIgnore
        private boolean sharedScope;
        private String defaultModel;
        private String embeddingProviderType;
        private String embeddingBaseUrl;
        private String embeddingPath;
        private String embeddingApiKey;
        private String defaultEmbeddingModel;

        public Boolean getEnabled() {
            return enabled;
        }

        public void setEnabled(Boolean enabled) {
            this.enabled = enabled;
        }

        public Boolean getMockMode() {
            return mockMode;
        }

        public void setMockMode(Boolean mockMode) {
            this.mockMode = mockMode;
        }

        public Boolean getAutoSummary() {
            return autoSummary;
        }

        public void setAutoSummary(Boolean autoSummary) {
            this.autoSummary = autoSummary;
        }

        public Boolean getAutoEmbedding() {
            return autoEmbedding;
        }

        public void setAutoEmbedding(Boolean autoEmbedding) {
            this.autoEmbedding = autoEmbedding;
        }

        public String getChatProviderType() {
            return chatProviderType;
        }

        public void setChatProviderType(String chatProviderType) {
            this.chatProviderType = chatProviderType;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getChatPath() {
            return chatPath;
        }

        public void setChatPath(String chatPath) {
            this.chatPath = chatPath;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getDefaultModel() {
            return defaultModel;
        }

        public void setDefaultModel(String defaultModel) {
            this.defaultModel = defaultModel;
        }

        public String getEmbeddingProviderType() {
            return embeddingProviderType;
        }

        public void setEmbeddingProviderType(String embeddingProviderType) {
            this.embeddingProviderType = embeddingProviderType;
        }

        public String getEmbeddingBaseUrl() {
            return embeddingBaseUrl;
        }

        public void setEmbeddingBaseUrl(String embeddingBaseUrl) {
            this.embeddingBaseUrl = embeddingBaseUrl;
        }

        public String getEmbeddingPath() {
            return embeddingPath;
        }

        public void setEmbeddingPath(String embeddingPath) {
            this.embeddingPath = embeddingPath;
        }

        public String getEmbeddingApiKey() {
            return embeddingApiKey;
        }

        public void setEmbeddingApiKey(String embeddingApiKey) {
            this.embeddingApiKey = embeddingApiKey;
        }

        public String getDefaultEmbeddingModel() {
            return defaultEmbeddingModel;
        }

        public void setDefaultEmbeddingModel(String defaultEmbeddingModel) {
            this.defaultEmbeddingModel = defaultEmbeddingModel;
        }
    }
}
