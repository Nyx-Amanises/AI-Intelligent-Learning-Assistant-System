package com.aiassistant.learning.service.impl;

import lombok.extern.slf4j.Slf4j;
import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.security.OutboundUrlGuard;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.TextEmbeddingService;
import com.aiassistant.learning.service.ai.AiUsageRecorder;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * 文本 Embedding 服务实现类。
 *
 * <p>负责调用外部 Embedding 接口，也支持 Mock 模式生成稳定的假向量。</p>
 */
@Slf4j
@Service
public class AiTextEmbeddingServiceImpl implements TextEmbeddingService {

    /** Mock 模式下生成的向量维度。 */
    static final int MOCK_VECTOR_SIZE = 1536;
    /** OpenAI 兼容 Embedding 接口。 */
    private static final String PROVIDER_OPENAI_COMPATIBLE = "OPENAI_COMPATIBLE";
    /** 火山 Ark 多模态文本 Embedding 接口。 */
    private static final String PROVIDER_ARK_MULTIMODAL_TEXT = "ARK_MULTIMODAL_TEXT";

    /** AI 配置服务。 */
    private final AiConfigService aiConfigService;
    /** 发请求前校验目标地址，防止 SSRF。 */
    private final OutboundUrlGuard outboundUrlGuard;
    /** 不跟随重定向的 HTTP 客户端，避免被 3xx 引到未经校验的地址。 */
    private final JdkClientHttpRequestFactory requestFactory;
    /** 全站真实调用用量记录器（可选，便于单元测试构造）。 */
    private final AiUsageRecorder usageRecorder;

    public AiTextEmbeddingServiceImpl(AiConfigService aiConfigService, OutboundUrlGuard outboundUrlGuard) {
        this(aiConfigService, outboundUrlGuard, null);
    }

    @Autowired
    public AiTextEmbeddingServiceImpl(
            AiConfigService aiConfigService,
            OutboundUrlGuard outboundUrlGuard,
            AiUsageRecorder usageRecorder
    ) {
        this.aiConfigService = aiConfigService;
        this.outboundUrlGuard = outboundUrlGuard;
        this.usageRecorder = usageRecorder;
        this.requestFactory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build());
        this.requestFactory.setReadTimeout(Duration.ofMinutes(2));
    }

    /**
     * 批量生成文本向量。
     */
    @Override
    public EmbeddingBatchResult embedTexts(List<String> texts, String modelName) {
        if (texts == null || texts.isEmpty()) {
            throw new BusinessException("待向量化文本不能为空");
        }

        AiConfigService.ResolvedAiConfig config = aiConfigService.getResolvedConfig();
        if (!Boolean.TRUE.equals(config.enabled())) {
            throw new BusinessException("AI 功能未启用");
        }

        String resolvedModel = StringUtils.hasText(modelName)
                ? modelName.trim()
                : config.defaultEmbeddingModel();
        if (!StringUtils.hasText(resolvedModel)) {
            throw new BusinessException("未配置默认 Embedding 模型");
        }

        // Mock 模式下用文本 hash 生成稳定向量，方便本地开发验证检索流程。
        if (Boolean.TRUE.equals(config.mockMode())) {
            List<List<Double>> vectors = texts.stream()
                    .map(this::buildMockVector)
                    .toList();
            return new EmbeddingBatchResult(resolvedModel, vectors, true);
        }

        String providerType = normalizeProviderType(config.embeddingProviderType());
        String embeddingBaseUrl = config.embeddingBaseUrl();
        String embeddingPath = config.embeddingPath();
        String embeddingApiKey = config.embeddingApiKey();

        if (!StringUtils.hasText(embeddingApiKey)) {
            throw new BusinessException("Embedding API Key 未配置");
        }
        if (!StringUtils.hasText(embeddingBaseUrl)) {
            throw new BusinessException("Embedding Base URL 未配置");
        }
        if (!StringUtils.hasText(embeddingPath)) {
            throw new BusinessException("Embedding Path 未配置");
        }

        // 先拼出最终地址并校验，再带上 API Key 发请求；路径不能把请求引到 Base URL 之外的主机。
        URI endpoint = OutboundUrlGuard.joinUrl(embeddingBaseUrl, embeddingPath, "Embedding 接口地址");
        outboundUrlGuard.checkRequestTarget(endpoint, "Embedding 接口地址");
        long startedAt = System.currentTimeMillis();
        int estIn = texts.stream().mapToInt(AiUsageRecorder::estimateTokens).sum();

        try {
            RestClient restClient = RestClient.builder()
                    .requestFactory(requestFactory)
                    .build();

            List<List<Double>> vectors = switch (providerType) {
                case PROVIDER_ARK_MULTIMODAL_TEXT -> embedByArkMultimodal(
                        restClient,
                        endpoint,
                        embeddingApiKey,
                        resolvedModel,
                        texts
                );
                case PROVIDER_OPENAI_COMPATIBLE -> embedByOpenAiCompatible(
                        restClient,
                        endpoint,
                        embeddingApiKey,
                        resolvedModel,
                        texts
                );
                default -> throw new BusinessException("不支持的 Embedding Provider 类型: " + providerType);
            };

            if (vectors.size() != texts.size()) {
                throw new BusinessException("Embedding 返回数量与输入文本数量不一致");
            }

            if (usageRecorder != null) {
                usageRecorder.recordSuccess("EMBEDDING", providerType, resolvedModel,
                        estIn, 0, 0, Math.max(1L, System.currentTimeMillis() - startedAt), 200);
            }
            return new EmbeddingBatchResult(resolvedModel, vectors);
        } catch (BusinessException exception) {
            if (usageRecorder != null) {
                usageRecorder.recordFailure("EMBEDDING", providerType, resolvedModel,
                        estIn, Math.max(1L, System.currentTimeMillis() - startedAt), null, exception.getMessage());
            }
            throw exception;
        } catch (RestClientResponseException exception) {
            String responseBody = exception.getResponseBodyAsString();
            int statusCode = exception.getStatusCode().value();
            String desc = AiProviderErrorMessages.describe(statusCode, responseBody, endpoint);
            if (usageRecorder != null) {
                usageRecorder.recordFailure("EMBEDDING", providerType, resolvedModel,
                        estIn, Math.max(1L, System.currentTimeMillis() - startedAt), statusCode, desc);
            }
            log.warn(
                    "Embedding 接口返回错误 HTTP {} (target={}): {}",
                    statusCode,
                    AiProviderErrorMessages.formatSafeTarget(endpoint),
                    AiProviderErrorMessages.forLog(responseBody)
            );
            throw new BusinessException(
                    500,
                    "调用 Embedding 接口失败: " + desc
            );
        } catch (ResourceAccessException exception) {
            if (usageRecorder != null) {
                usageRecorder.recordFailure("EMBEDDING", providerType, resolvedModel,
                        estIn, Math.max(1L, System.currentTimeMillis() - startedAt), null, exception.getMessage());
            }
            throw new BusinessException(
                    500,
                    "调用 Embedding 接口失败: 无法连接到 AI 服务，请检查接口地址、网络或 TLS 配置" + buildCauseSuffix(exception)
            );
        } catch (Exception exception) {
            if (usageRecorder != null) {
                usageRecorder.recordFailure("EMBEDDING", providerType, resolvedModel,
                        estIn, Math.max(1L, System.currentTimeMillis() - startedAt), null, extractBestMessage(exception));
            }
            log.error("调用 Embedding 接口失败: {}", exception.getMessage(), exception);
            throw new BusinessException(500, "调用 Embedding 接口失败: " + extractBestMessage(exception));
        }
    }

    /**
     * 使用 OpenAI 兼容协议批量生成向量。
     */
    private List<List<Double>> embedByOpenAiCompatible(
            RestClient restClient,
            URI endpoint,
            String embeddingApiKey,
            String modelName,
            List<String> texts
    ) {
        Map<String, Object> response = restClient.post()
                .uri(endpoint)
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + embeddingApiKey)
                .body(Map.of(
                        "model", modelName,
                        "input", texts
                ))
                .retrieve()
                .body(Map.class);
        return extractVectorsFromResponse(response);
    }

    /**
     * 使用 Ark 多模态接口生成向量；该接口按文本逐条调用。
     */
    private List<List<Double>> embedByArkMultimodal(
            RestClient restClient,
            URI endpoint,
            String embeddingApiKey,
            String modelName,
            List<String> texts
    ) {
        List<List<Double>> vectors = new ArrayList<>(texts.size());
        for (String text : texts) {
            Map<String, Object> response = restClient.post()
                    .uri(endpoint)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + embeddingApiKey)
                    .body(Map.of(
                            "model", modelName,
                            "input", List.of(
                                    Map.of(
                                            "type", "text",
                                            "text", text
                                    )
                            )
                    ))
                    .retrieve()
                    .body(Map.class);
            List<List<Double>> responseVectors = extractVectorsFromResponse(response);
            if (responseVectors.isEmpty()) {
                throw new BusinessException("豆包 Embedding 接口未返回有效向量");
            }
            vectors.add(responseVectors.get(0));
        }
        return vectors;
    }

    /**
     * 从不同供应商的响应结构中提取向量列表。
     */
    private List<List<Double>> extractVectorsFromResponse(Map<String, Object> response) {
        Object dataObj = response == null ? null : response.get("data");
        List<?> dataList;
        if (dataObj instanceof List<?> list) {
            dataList = list;
        } else if (dataObj instanceof Map<?, ?> map) {
            dataList = List.of(map);
        } else {
            dataList = List.of();
        }
        if (dataList.isEmpty()) {
            Object embeddingsObj = response == null ? null : response.get("embeddings");
            if (embeddingsObj instanceof List<?> embeddingsList && !embeddingsList.isEmpty()) {
                dataList = embeddingsList;
            }
        }
        if (dataList.isEmpty()) {
            throw new BusinessException("Embedding 接口未返回有效向量");
        }

        List<List<Double>> vectors = new ArrayList<>();
        for (Object item : dataList) {
            if (!(item instanceof Map<?, ?> itemMap)) {
                throw new BusinessException("Embedding 返回结构异常");
            }
            List<Double> vector = extractSingleVector(itemMap);
            if (vector.isEmpty()) {
                throw new BusinessException("Embedding 向量格式异常");
            }
            vectors.add(vector);
        }
        return vectors;
    }

    /**
     * 从单个响应条目中提取一个向量。
     */
    private List<Double> extractSingleVector(Map<?, ?> itemMap) {
        Object embeddingObj = itemMap.get("embedding");
        if (!(embeddingObj instanceof List<?>)) {
            embeddingObj = itemMap.get("dense_embedding");
        }
        if (!(embeddingObj instanceof List<?>)) {
            embeddingObj = itemMap.get("vector");
        }
        if (!(embeddingObj instanceof List<?> embeddingList) || embeddingList.isEmpty()) {
            return List.of();
        }

        List<Double> vector = new ArrayList<>(embeddingList.size());
        for (Object value : embeddingList) {
            if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())) {
                throw new BusinessException("Embedding 向量中包含无效数值");
            }
            vector.add(number.doubleValue());
        }
        return vector;
    }

    /**
     * 基于文本内容生成归一化的模拟向量。
     */
    private List<Double> buildMockVector(String text) {
        long seed = text == null ? 0L : text.hashCode();
        double[] raw = new double[MOCK_VECTOR_SIZE];
        double norm = 0D;
        for (int i = 0; i < MOCK_VECTOR_SIZE; i++) {
            double value = Math.sin(seed * 0.0001D + i * 0.017D) + Math.cos(seed * 0.00007D - i * 0.013D);
            raw[i] = value;
            norm += value * value;
        }
        double divisor = norm <= 0 ? 1D : Math.sqrt(norm);
        List<Double> vector = new ArrayList<>(MOCK_VECTOR_SIZE);
        for (double value : raw) {
            vector.add(value / divisor);
        }
        return vector;
    }

    /**
     * 统一供应商类型大小写，并为空值提供默认值。
     */
    private String normalizeProviderType(String providerType) {
        if (!StringUtils.hasText(providerType)) {
            return PROVIDER_OPENAI_COMPATIBLE;
        }
        return providerType.trim().toUpperCase();
    }

    /**
     * 构造网络异常的原因后缀。
     */
    private String buildCauseSuffix(Throwable throwable) {
        String message = extractBestMessage(throwable);
        return StringUtils.hasText(message) ? "（" + truncateMessage(message, 180) + "）" : "";
    }

    /**
     * 从异常链中提取最有用的错误信息。
     */
    private String extractBestMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (StringUtils.hasText(current.getMessage())) {
                return current.getClass().getSimpleName() + ": " + current.getMessage().trim();
            }
            current = current.getCause();
        }
        return "未知异常";
    }

    /**
     * 截断过长错误信息。
     */
    private String truncateMessage(String message, int maxLength) {
        if (!StringUtils.hasText(message)) {
            return "未知错误";
        }
        String normalized = message.trim();
        return normalized.length() > maxLength ? normalized.substring(0, maxLength) : normalized;
    }
}
