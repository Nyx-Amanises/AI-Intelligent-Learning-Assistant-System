package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.security.OutboundUrlGuard;
import com.aiassistant.learning.common.security.SecretCipher;
import com.aiassistant.learning.common.util.ApiKeyMasker;
import com.aiassistant.learning.dto.ai.AiConfigUpdateRequest;
import com.aiassistant.learning.dto.ai.AiModelProfileRequest;
import com.aiassistant.learning.entity.AiModelProfile;
import com.aiassistant.learning.mapper.AiModelProfileMapper;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.AiModelProfileService;
import com.aiassistant.learning.service.ai.AiUsageContext;
import com.aiassistant.learning.service.ai.AiUsageRecorder;
import com.aiassistant.learning.vo.ai.AiModelProfileVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 管理员多套 AI 模型与 API Key 档案管理实现。
 */
@Service
public class AiModelProfileServiceImpl implements AiModelProfileService {

    private static final String TYPE_CHAT = "CHAT";
    private static final String TYPE_EMBEDDING = "EMBEDDING";
    private static final Set<String> CHAT_PROVIDERS = Set.of("OPENAI_COMPATIBLE", "DEEPSEEK", "DOUBAO_ARK");
    private static final Set<String> EMBEDDING_PROVIDERS = Set.of("OPENAI_COMPATIBLE", "ARK_MULTIMODAL_TEXT");

    private final AiModelProfileMapper profileMapper;
    private final AiConfigService aiConfigService;
    private final SecretCipher secretCipher;
    private final OutboundUrlGuard outboundUrlGuard;
    private final ObjectMapper objectMapper;
    private final AiUsageRecorder usageRecorder;
    private final HttpClient httpClient;

    public AiModelProfileServiceImpl(
            AiModelProfileMapper profileMapper,
            AiConfigService aiConfigService,
            SecretCipher secretCipher,
            OutboundUrlGuard outboundUrlGuard,
            ObjectMapper objectMapper,
            AiUsageRecorder usageRecorder
    ) {
        this.profileMapper = profileMapper;
        this.aiConfigService = aiConfigService;
        this.secretCipher = secretCipher;
        this.outboundUrlGuard = outboundUrlGuard;
        this.objectMapper = objectMapper;
        this.usageRecorder = usageRecorder;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<AiModelProfileVO> listProfiles(Long adminUserId, String profileType) {
        bootstrapFromGlobalConfigIfEmpty(adminUserId);
        LambdaQueryWrapper<AiModelProfile> query = new LambdaQueryWrapper<AiModelProfile>()
                .orderByDesc(AiModelProfile::getIsActive)
                .orderByDesc(AiModelProfile::getEnabled)
                .orderByDesc(AiModelProfile::getUpdatedAt)
                .orderByAsc(AiModelProfile::getId);
        if (StringUtils.hasText(profileType)) {
            query.eq(AiModelProfile::getProfileType, normalizeProfileType(profileType));
        }
        return profileMapper.selectList(query).stream().map(this::toVO).toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AiModelProfileVO createProfile(Long adminUserId, AiModelProfileRequest request) {
        String type = normalizeProfileType(request.getProfileType());
        String provider = normalizeProviderType(type, request.getProviderType());
        if (!StringUtils.hasText(request.getApiKey())) {
            throw new BusinessException("新增配置档案时必须填写 API Key");
        }
        String rawKey = request.getApiKey().trim();
        String baseUrl = normalizeBaseUrl(type, provider, request.getBaseUrl());
        String apiPath = normalizeApiPath(type, provider, request.getApiPath());
        URI target = OutboundUrlGuard.joinUrl(baseUrl, apiPath, "模型服务地址");
        outboundUrlGuard.checkRequestTarget(target, "模型服务地址");

        boolean enabled = request.getEnabled() == null || Boolean.TRUE.equals(request.getEnabled());
        boolean hasActive = profileMapper.selectCount(new LambdaQueryWrapper<AiModelProfile>()
                .eq(AiModelProfile::getProfileType, type)
                .eq(AiModelProfile::getIsActive, true)) > 0;
        boolean activate = Boolean.TRUE.equals(request.getSetActive()) || (!hasActive && enabled);
        if (activate && !enabled) {
            throw new BusinessException("停用状态的配置不能设为当前生效");
        }

        AiModelProfile profile = new AiModelProfile();
        profile.setName(request.getName().trim());
        profile.setProfileType(type);
        profile.setProviderType(provider);
        profile.setBaseUrl(baseUrl);
        profile.setApiPath(apiPath);
        profile.setModelName(request.getModelName().trim());
        profile.setApiKeyEncrypted(secretCipher.encrypt(rawKey));
        profile.setApiKeyPreview(ApiKeyMasker.mask(rawKey));
        profile.setEnabled(enabled);
        profile.setIsActive(false);
        profile.setInputPricePerMillion(nonNegative(request.getInputPricePerMillion()));
        profile.setOutputPricePerMillion(nonNegative(request.getOutputPricePerMillion()));
        profile.setRemark(trimOrNull(request.getRemark()));
        profile.setCreatedBy(adminUserId);
        LocalDateTime now = LocalDateTime.now();
        profile.setCreatedAt(now);
        profile.setUpdatedAt(now);
        profileMapper.insert(profile);

        if (activate) {
            return activateProfile(adminUserId, profile.getId());
        }
        return toVO(profile);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AiModelProfileVO updateProfile(Long adminUserId, Long profileId, AiModelProfileRequest request) {
        AiModelProfile existing = requireProfile(profileId);
        String type = normalizeProfileType(request.getProfileType());
        if (!type.equals(existing.getProfileType())) {
            throw new BusinessException("配置档案创建后不支持修改模型类型，请新建对应类型档案");
        }
        String provider = normalizeProviderType(type, request.getProviderType());
        String baseUrl = normalizeBaseUrl(type, provider, request.getBaseUrl());
        String apiPath = normalizeApiPath(type, provider, request.getApiPath());
        URI target = OutboundUrlGuard.joinUrl(baseUrl, apiPath, "模型服务地址");
        outboundUrlGuard.checkRequestTarget(target, "模型服务地址");

        boolean nextEnabled = request.getEnabled() == null
                ? Boolean.TRUE.equals(existing.getEnabled())
                : Boolean.TRUE.equals(request.getEnabled());
        if (!nextEnabled && Boolean.TRUE.equals(existing.getIsActive())) {
            throw new BusinessException("当前生效的配置不能直接停用，请先切换其他配置为当前生效");
        }

        existing.setName(request.getName().trim());
        existing.setProviderType(provider);
        existing.setBaseUrl(baseUrl);
        existing.setApiPath(apiPath);
        existing.setModelName(request.getModelName().trim());
        if (StringUtils.hasText(request.getApiKey())) {
            String rawKey = request.getApiKey().trim();
            existing.setApiKeyEncrypted(secretCipher.encrypt(rawKey));
            existing.setApiKeyPreview(ApiKeyMasker.mask(rawKey));
        }
        existing.setEnabled(nextEnabled);
        if (request.getInputPricePerMillion() != null) {
            existing.setInputPricePerMillion(nonNegative(request.getInputPricePerMillion()));
        }
        if (request.getOutputPricePerMillion() != null) {
            existing.setOutputPricePerMillion(nonNegative(request.getOutputPricePerMillion()));
        }
        existing.setRemark(trimOrNull(request.getRemark()));
        existing.setUpdatedAt(LocalDateTime.now());
        profileMapper.updateById(existing);

        if (Boolean.TRUE.equals(request.getSetActive()) || Boolean.TRUE.equals(existing.getIsActive())) {
            return activateProfile(adminUserId, existing.getId());
        }
        return toVO(existing);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AiModelProfileVO toggleProfile(Long adminUserId, Long profileId, boolean enabled) {
        AiModelProfile existing = requireProfile(profileId);
        if (!enabled && Boolean.TRUE.equals(existing.getIsActive())) {
            throw new BusinessException("当前生效的配置不能停用，请先切换其他配置生效");
        }
        existing.setEnabled(enabled);
        existing.setUpdatedAt(LocalDateTime.now());
        profileMapper.updateById(existing);
        return toVO(existing);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AiModelProfileVO activateProfile(Long adminUserId, Long profileId) {
        AiModelProfile target = requireProfile(profileId);
        if (!Boolean.TRUE.equals(target.getEnabled())) {
            throw new BusinessException("已停用的配置不能设为当前生效，请先启用");
        }
        String rawKey = secretCipher.decrypt(target.getApiKeyEncrypted());
        if (!StringUtils.hasText(rawKey)) {
            throw new BusinessException("该配置缺少有效 API Key，请编辑补全后再切换");
        }

        // 先同步到全局 ai_config，确保所有现有业务模块零改动立即生效。
        AiConfigUpdateRequest sync = new AiConfigUpdateRequest();
        if (TYPE_CHAT.equals(target.getProfileType())) {
            sync.setUpdateScope("CHAT");
            sync.setChatProviderType(target.getProviderType());
            sync.setBaseUrl(target.getBaseUrl());
            sync.setChatPath(target.getApiPath());
            sync.setDefaultModel(target.getModelName());
            sync.setApiKey(rawKey);
        } else {
            sync.setUpdateScope("EMBEDDING");
            sync.setEmbeddingProviderType(target.getProviderType());
            sync.setEmbeddingBaseUrl(target.getBaseUrl());
            sync.setEmbeddingPath(target.getApiPath());
            sync.setDefaultEmbeddingModel(target.getModelName());
            sync.setEmbeddingApiKey(rawKey);
        }
        aiConfigService.updateGlobalConfig(adminUserId, sync);

        profileMapper.update(null, new LambdaUpdateWrapper<AiModelProfile>()
                .eq(AiModelProfile::getProfileType, target.getProfileType())
                .set(AiModelProfile::getIsActive, false));
        target.setIsActive(true);
        target.setUpdatedAt(LocalDateTime.now());
        profileMapper.updateById(target);
        return toVO(target);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteProfile(Long adminUserId, Long profileId) {
        AiModelProfile existing = requireProfile(profileId);
        if (Boolean.TRUE.equals(existing.getIsActive())) {
            throw new BusinessException("无法删除当前生效的配置，请先切换其他配置生效后再删除");
        }
        profileMapper.deleteById(profileId);
    }

    @Override
    public Map<String, Object> testProfileConnection(Long adminUserId, Long profileId) {
        AiModelProfile profile = requireProfile(profileId);
        String rawKey = secretCipher.decrypt(profile.getApiKeyEncrypted());
        if (!StringUtils.hasText(rawKey)) {
            throw new BusinessException("该配置未保存有效 API Key");
        }
        URI target = OutboundUrlGuard.joinUrl(profile.getBaseUrl(), profile.getApiPath(), "模型服务地址");
        outboundUrlGuard.checkRequestTarget(target, "模型服务地址");

        return AiUsageContext.callWithScene(AiUsageContext.SCENE_CONNECTION_TEST, () -> {
            long startedAt = System.currentTimeMillis();
            if (TYPE_EMBEDDING.equals(profile.getProfileType())) {
                return testEmbeddingProfile(profile, target, rawKey, startedAt);
            }
            return testChatProfile(profile, target, rawKey, startedAt);
        });
    }

    private Map<String, Object> testChatProfile(AiModelProfile profile, URI target, String rawKey, long startedAt) {
        try {
            boolean isResponses = target.getPath() != null && target.getPath().toLowerCase(Locale.ROOT).endsWith("/responses");
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", profile.getModelName());
            if (isResponses) {
                body.put("input", "ping");
                body.put("instructions", "Reply with OK only.");
            } else {
                body.put("temperature", 0.0);
                body.put("max_tokens", 16);
                body.put("messages", List.of(
                        Map.of("role", "system", "content", "你是一个连通性测试助手，请仅回复 OK。"),
                        Map.of("role", "user", "content", "ping")
                ));
            }
            HttpRequest req = HttpRequest.newBuilder(target)
                    .timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + rawKey)
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            long latencyMs = Math.max(1L, System.currentTimeMillis() - startedAt);
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                String msg = AiProviderErrorMessages.describe(resp.statusCode(), resp.body(), target);
                usageRecorder.recordFailure(TYPE_CHAT, profile.getProviderType(), profile.getModelName(),
                        12, latencyMs, resp.statusCode(), msg);
                throw new BusinessException(500, "连通性测试失败: " + msg);
            }
            JsonNode root = objectMapper.readTree(resp.body());
            int inTok = extractInt(root, "usage", "prompt_tokens", "input_tokens", 12);
            int outTok = extractInt(root, "usage", "completion_tokens", "output_tokens", 2);
            usageRecorder.recordSuccess(TYPE_CHAT, profile.getProviderType(), profile.getModelName(),
                    inTok, outTok, 0, latencyMs, resp.statusCode());
            String preview = extractReplyPreview(root);
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("profileId", profile.getId());
            res.put("profileName", profile.getName());
            res.put("profileType", profile.getProfileType());
            res.put("endpoint", target.toString());
            res.put("model", profile.getModelName());
            res.put("latencyMs", latencyMs);
            res.put("replyPreview", preview);
            return res;
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            long latencyMs = Math.max(1L, System.currentTimeMillis() - startedAt);
            usageRecorder.recordFailure(TYPE_CHAT, profile.getProviderType(), profile.getModelName(),
                    12, latencyMs, null, ex.getMessage());
            throw new BusinessException(500, "连通性测试失败: " + ex.getMessage());
        }
    }

    private Map<String, Object> testEmbeddingProfile(AiModelProfile profile, URI target, String rawKey, long startedAt) {
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("model", profile.getModelName());
            if ("ARK_MULTIMODAL_TEXT".equalsIgnoreCase(profile.getProviderType())) {
                body.put("input", List.of(Map.of("type", "text", "text", "connectivity ping")));
            } else {
                body.put("input", List.of("connectivity ping"));
            }
            HttpRequest req = HttpRequest.newBuilder(target)
                    .timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + rawKey)
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            long latencyMs = Math.max(1L, System.currentTimeMillis() - startedAt);
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                String msg = AiProviderErrorMessages.describe(resp.statusCode(), resp.body(), target);
                usageRecorder.recordFailure(TYPE_EMBEDDING, profile.getProviderType(), profile.getModelName(),
                        4, latencyMs, resp.statusCode(), msg);
                throw new BusinessException(500, "向量接口测试失败: " + msg);
            }
            JsonNode root = objectMapper.readTree(resp.body());
            int dimensions = extractVectorDimensions(root);
            int inTok = extractInt(root, "usage", "prompt_tokens", "total_tokens", 4);
            usageRecorder.recordSuccess(TYPE_EMBEDDING, profile.getProviderType(), profile.getModelName(),
                    inTok, 0, 0, latencyMs, resp.statusCode());
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("profileId", profile.getId());
            res.put("profileName", profile.getName());
            res.put("profileType", profile.getProfileType());
            res.put("endpoint", target.toString());
            res.put("model", profile.getModelName());
            res.put("latencyMs", latencyMs);
            res.put("replyPreview", dimensions > 0 ? "返回向量维度 " + dimensions : "向量接口响应正常");
            return res;
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            long latencyMs = Math.max(1L, System.currentTimeMillis() - startedAt);
            usageRecorder.recordFailure(TYPE_EMBEDDING, profile.getProviderType(), profile.getModelName(),
                    4, latencyMs, null, ex.getMessage());
            throw new BusinessException(500, "向量接口测试失败: " + ex.getMessage());
        }
    }

    /** 首次打开新界面时，如果档案表为空但全局 ai_config 已有密钥，自动迁移生成初始档案，无缝衔接。 */
    private void bootstrapFromGlobalConfigIfEmpty(Long adminUserId) {
        if (profileMapper.selectCount(null) > 0) {
            return;
        }
        AiConfigService.ResolvedAiConfig resolved = aiConfigService.getResolvedConfig(adminUserId);
        if (resolved == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        if (StringUtils.hasText(resolved.apiKey()) && StringUtils.hasText(resolved.defaultModel()) && StringUtils.hasText(resolved.baseUrl())) {
            AiModelProfile chat = new AiModelProfile();
            chat.setName("默认对话配置（已迁移）");
            chat.setProfileType(TYPE_CHAT);
            chat.setProviderType(normalizeProviderType(TYPE_CHAT, resolved.chatProviderType()));
            chat.setBaseUrl(resolved.baseUrl().trim());
            chat.setApiPath(StringUtils.hasText(resolved.chatPath()) ? resolved.chatPath().trim() : "/v1/chat/completions");
            chat.setModelName(resolved.defaultModel().trim());
            chat.setApiKeyEncrypted(secretCipher.encrypt(resolved.apiKey().trim()));
            chat.setApiKeyPreview(ApiKeyMasker.mask(resolved.apiKey()));
            chat.setEnabled(true);
            chat.setIsActive(true);
            chat.setInputPricePerMillion(BigDecimal.ZERO);
            chat.setOutputPricePerMillion(BigDecimal.ZERO);
            chat.setCreatedBy(adminUserId);
            chat.setCreatedAt(now);
            chat.setUpdatedAt(now);
            profileMapper.insert(chat);
        }
        if (StringUtils.hasText(resolved.embeddingApiKey())
                && StringUtils.hasText(resolved.defaultEmbeddingModel())
                && StringUtils.hasText(resolved.embeddingBaseUrl())) {
            AiModelProfile emb = new AiModelProfile();
            emb.setName("默认向量配置（已迁移）");
            emb.setProfileType(TYPE_EMBEDDING);
            emb.setProviderType(normalizeProviderType(TYPE_EMBEDDING, resolved.embeddingProviderType()));
            emb.setBaseUrl(resolved.embeddingBaseUrl().trim());
            emb.setApiPath(StringUtils.hasText(resolved.embeddingPath()) ? resolved.embeddingPath().trim() : "/v1/embeddings");
            emb.setModelName(resolved.defaultEmbeddingModel().trim());
            emb.setApiKeyEncrypted(secretCipher.encrypt(resolved.embeddingApiKey().trim()));
            emb.setApiKeyPreview(ApiKeyMasker.mask(resolved.embeddingApiKey()));
            emb.setEnabled(true);
            emb.setIsActive(true);
            emb.setInputPricePerMillion(BigDecimal.ZERO);
            emb.setOutputPricePerMillion(BigDecimal.ZERO);
            emb.setCreatedBy(adminUserId);
            emb.setCreatedAt(now);
            emb.setUpdatedAt(now);
            profileMapper.insert(emb);
        }
    }

    private AiModelProfile requireProfile(Long profileId) {
        if (profileId == null || profileId < 1) {
            throw new BusinessException("配置档案编号无效");
        }
        AiModelProfile profile = profileMapper.selectById(profileId);
        if (profile == null) {
            throw new BusinessException(404, "配置档案不存在");
        }
        return profile;
    }

    private AiModelProfileVO toVO(AiModelProfile p) {
        return AiModelProfileVO.builder()
                .id(p.getId())
                .name(p.getName())
                .profileType(p.getProfileType())
                .providerType(p.getProviderType())
                .baseUrl(p.getBaseUrl())
                .apiPath(p.getApiPath())
                .modelName(p.getModelName())
                .apiKeyPreview(p.getApiKeyPreview())
                .enabled(Boolean.TRUE.equals(p.getEnabled()))
                .active(Boolean.TRUE.equals(p.getIsActive()))
                .inputPricePerMillion(p.getInputPricePerMillion() == null ? BigDecimal.ZERO : p.getInputPricePerMillion())
                .outputPricePerMillion(p.getOutputPricePerMillion() == null ? BigDecimal.ZERO : p.getOutputPricePerMillion())
                .remark(p.getRemark())
                .createdAt(p.getCreatedAt())
                .updatedAt(p.getUpdatedAt())
                .build();
    }

    private static String normalizeProfileType(String raw) {
        if (!StringUtils.hasText(raw)) {
            throw new BusinessException("请选择模型类型");
        }
        String norm = raw.trim().toUpperCase(Locale.ROOT);
        if (!TYPE_CHAT.equals(norm) && !TYPE_EMBEDDING.equals(norm)) {
            throw new BusinessException("模型类型仅支持 CHAT 或 EMBEDDING");
        }
        return norm;
    }

    private static String normalizeProviderType(String profileType, String raw) {
        String norm = StringUtils.hasText(raw) ? raw.trim().toUpperCase(Locale.ROOT) : "OPENAI_COMPATIBLE";
        Set<String> allowed = TYPE_CHAT.equals(profileType) ? CHAT_PROVIDERS : EMBEDDING_PROVIDERS;
        if (!allowed.contains(norm)) {
            return "OPENAI_COMPATIBLE";
        }
        return norm;
    }

    private static String normalizeBaseUrl(String profileType, String provider, String raw) {
        if (StringUtils.hasText(raw)) {
            return raw.trim();
        }
        if (TYPE_CHAT.equals(profileType)) {
            if ("DEEPSEEK".equals(provider)) return "https://api.deepseek.com";
            if ("DOUBAO_ARK".equals(provider)) return "https://ark.cn-beijing.volces.com";
        } else if ("ARK_MULTIMODAL_TEXT".equals(provider)) {
            return "https://ark.cn-beijing.volces.com";
        }
        throw new BusinessException("请填写服务地址");
    }

    private static String normalizeApiPath(String profileType, String provider, String raw) {
        if (StringUtils.hasText(raw)) {
            return raw.trim();
        }
        if (TYPE_CHAT.equals(profileType)) {
            return "DOUBAO_ARK".equals(provider) ? "/api/v3/chat/completions" : "/v1/chat/completions";
        }
        return "ARK_MULTIMODAL_TEXT".equals(provider) ? "/api/v3/embeddings/multimodal" : "/v1/embeddings";
    }

    private static BigDecimal nonNegative(BigDecimal value) {
        return value == null || value.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : value;
    }

    private static String trimOrNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private static int extractInt(JsonNode root, String parent, String k1, String k2, int fallback) {
        JsonNode p = root == null ? null : root.path(parent);
        if (p != null && !p.isMissingNode()) {
            if (p.has(k1) && p.path(k1).isInt()) return p.path(k1).asInt();
            if (p.has(k2) && p.path(k2).isInt()) return p.path(k2).asInt();
        }
        return fallback;
    }

    private static String extractReplyPreview(JsonNode root) {
        if (root == null) return "OK";
        JsonNode content = root.path("choices").path(0).path("message").path("content");
        if (content.isTextual() && StringUtils.hasText(content.asText())) {
            String t = content.asText().trim();
            return t.length() > 60 ? t.substring(0, 60) + "…" : t;
        }
        JsonNode outText = root.path("output_text");
        if (outText.isTextual() && StringUtils.hasText(outText.asText())) {
            String t = outText.asText().trim();
            return t.length() > 60 ? t.substring(0, 60) + "…" : t;
        }
        return "OK";
    }

    private static int extractVectorDimensions(JsonNode root) {
        if (root == null) return 0;
        JsonNode data = root.path("data");
        JsonNode first = data.isArray() && !data.isEmpty() ? data.get(0) : data;
        if (first != null) {
            for (String key : List.of("embedding", "dense_embedding", "vector")) {
                if (first.path(key).isArray()) {
                    return first.path(key).size();
                }
            }
        }
        return 0;
    }
}
