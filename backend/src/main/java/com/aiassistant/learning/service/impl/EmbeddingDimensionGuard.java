package com.aiassistant.learning.service.impl;

import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.security.OutboundUrlGuard;
import com.aiassistant.learning.service.AiConfigService.ResolvedAiConfig;
import com.aiassistant.learning.service.VectorStoreService;
import com.aiassistant.learning.service.ai.AiUsageContext;
import com.aiassistant.learning.service.ai.AiUsageRecorder;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 切换配置与连通性测试共用只读检查，绝不在配置阶段建库或写入资料。 */
@Component
class EmbeddingDimensionGuard {
    private final VectorStoreService vectorStore;
    private final OutboundUrlGuard outboundUrlGuard;
    private final ObjectMapper objectMapper;
    private final AiUsageRecorder usageRecorder;
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    EmbeddingDimensionGuard(VectorStoreService vectorStore, OutboundUrlGuard outboundUrlGuard,
            ObjectMapper objectMapper, AiUsageRecorder usageRecorder) {
        this.vectorStore = vectorStore;
        this.outboundUrlGuard = outboundUrlGuard;
        this.objectMapper = objectMapper;
        this.usageRecorder = usageRecorder;
    }

    void validateSwitch(ResolvedAiConfig config) {
        Integer current = vectorStore.existingCollectionVectorSize();
        if (current == null) return;
        if (Boolean.TRUE.equals(config.mockMode())) {
            VectorStoreService.checkDimensions(current, AiTextEmbeddingServiceImpl.MOCK_VECTOR_SIZE);
            return;
        }
        URI target = OutboundUrlGuard.joinUrl(config.embeddingBaseUrl(), config.embeddingPath(), "向量服务地址");
        int dimensions = probe(config.embeddingProviderType(), config.defaultEmbeddingModel(), target, config.embeddingApiKey());
        VectorStoreService.checkDimensions(current, dimensions);
    }

    int testProfile(String provider, String model, URI target, String key) {
        int dimensions = probe(provider, model, target, key);
        Integer current = vectorStore.existingCollectionVectorSize();
        if (current != null) VectorStoreService.checkDimensions(current, dimensions);
        return dimensions;
    }

    private int probe(String provider, String model, URI target, String key) {
        outboundUrlGuard.checkRequestTarget(target, "向量服务地址");
        return AiUsageContext.callWithScene(AiUsageContext.SCENE_CONNECTION_TEST,
                () -> requestDimensions(provider, model, target, key));
    }

    private int requestDimensions(String provider, String model, URI target, String key) {
        long started = System.currentTimeMillis();
        Integer status = null;
        try {
            List<?> input = "ARK_MULTIMODAL_TEXT".equalsIgnoreCase(provider)
                    ? List.of(Map.of("type", "text", "text", "connectivity ping"))
                    : List.of("connectivity ping");
            HttpRequest request = HttpRequest.newBuilder(target)
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + key)
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(
                            Map.of("model", model, "input", input)), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            status = response.statusCode();
            if (status < 200 || status >= 300) {
                throw new BusinessException(502, "向量接口测试失败: "
                        + AiProviderErrorMessages.describe(status, response.body(), target));
            }
            JsonNode root = objectMapper.readTree(response.body());
            int dimensions = dimensionsOf(root);
            JsonNode usage = root.path("usage");
            int tokens = usage.path("prompt_tokens").asInt(usage.path("total_tokens").asInt(4));
            usageRecorder.recordSuccess("EMBEDDING", provider, model, tokens, 0, 0,
                    Math.max(1L, System.currentTimeMillis() - started), status);
            return dimensions;
        } catch (BusinessException | IOException | InterruptedException exception) {
            if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
            BusinessException failure = exception instanceof BusinessException business ? business
                    : new BusinessException(502, "无法确认向量维度，请检查模型服务是否可用及响应格式");
            usageRecorder.recordFailure("EMBEDDING", provider, model, 4,
                    Math.max(1L, System.currentTimeMillis() - started), status, failure.getMessage());
            throw failure;
        }
    }

    private static int dimensionsOf(JsonNode root) {
        JsonNode data = root.path("data");
        if (data.isMissingNode() || data.isNull() || data.isEmpty()) data = root.path("embeddings");
        JsonNode first = data.isArray() ? data.path(0) : data;
        for (String field : List.of("embedding", "dense_embedding", "vector")) {
            JsonNode vector = first.path(field);
            if (!vector.isArray() || vector.isEmpty()) continue;
            for (JsonNode value : vector) {
                if (!value.isNumber() || !Double.isFinite(value.asDouble())) {
                    throw new BusinessException(502, "向量接口返回了无效数值，请检查模型配置");
                }
            }
            return vector.size();
        }
        throw new BusinessException(502, "向量接口未返回有效向量，无法确认维度");
    }
}
