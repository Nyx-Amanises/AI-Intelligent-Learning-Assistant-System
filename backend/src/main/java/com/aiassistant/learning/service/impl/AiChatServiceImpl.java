package com.aiassistant.learning.service.impl;

import lombok.extern.slf4j.Slf4j;
import com.aiassistant.learning.common.exception.AiStreamAbortedException;
import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.security.OutboundUrlGuard;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * AI 聊天服务实现类。
 *
 * <p>负责把系统提示词和会话消息组装成 HTTP 请求，并兼容普通 Chat Completions 与 Responses API。</p>
 */
@Slf4j
@Service
public class AiChatServiceImpl implements AiChatService {

    /** AI 配置服务。 */
    private final AiConfigService aiConfigService;
    /** JSON 解析工具。 */
    private final ObjectMapper objectMapper;
    /** Java 标准 HTTP 客户端。默认不跟随重定向，避免被 3xx 引到未经校验的地址。 */
    private final HttpClient httpClient;
    /** 发请求前校验目标地址，防止 SSRF。 */
    private final OutboundUrlGuard outboundUrlGuard;

    public AiChatServiceImpl(AiConfigService aiConfigService, ObjectMapper objectMapper, OutboundUrlGuard outboundUrlGuard) {
        this.aiConfigService = aiConfigService;
        this.objectMapper = objectMapper;
        this.outboundUrlGuard = outboundUrlGuard;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /**
     * 同步调用 AI 聊天接口，返回完整文本。
     */
    @Override
    public String chat(String systemPrompt, String userPrompt, String modelName, Double temperature) {
        return chat(systemPrompt, List.of(new ChatMessage("user", userPrompt)), modelName, temperature);
    }

    @Override
    public String chat(String systemPrompt, List<ChatMessage> messages, String modelName, Double temperature) {
        AiConfigService.ResolvedAiConfig config = validateConfig();
        URI target = resolveTargetUri(config);
        Map<String, Object> requestBody = buildChatRequestBody(target, systemPrompt, messages, modelName, temperature, false);
        HttpRequest request = buildHttpRequest(target, config, requestBody);

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            ensureSuccessStatus(response.statusCode(), response.body(), target);
            JsonNode root = objectMapper.readTree(response.body());
            String content = extractChatContent(root);
            if (!StringUtils.hasText(content)) {
                throw new BusinessException("AI 返回内容为空");
            }
            return content.trim();
        } catch (BusinessException exception) {
            throw exception;
        } catch (java.net.http.HttpTimeoutException exception) {
            throw new BusinessException(500, "调用 AI 接口失败: 请求超时，请稍后重试");
        } catch (java.io.IOException exception) {
            log.error("调用 AI 接口失败，无法连接到 AI 服务: {}", exception.getMessage(), exception);
            throw new BusinessException(
                    500,
                    "调用 AI 接口失败: 无法连接到 AI 服务，请检查接口地址、网络或 TLS 配置"
                            + buildCauseSuffix(exception)
            );
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new BusinessException(500, "调用 AI 接口失败: 请求被中断");
        } catch (Exception exception) {
            log.error("调用 AI 接口失败: {}", exception.getMessage(), exception);
            throw new BusinessException(500, "调用 AI 接口失败: " + extractBestMessage(exception));
        }
    }

    /**
     * 流式调用 AI 聊天接口，每收到一段文本就回调 onDelta。
     */
    @Override
    public void streamChat(
            String systemPrompt,
            String userPrompt,
            String modelName,
            Double temperature,
            Consumer<String> onDelta
    ) {
        streamChat(systemPrompt, List.of(new ChatMessage("user", userPrompt)), modelName, temperature, onDelta);
    }

    @Override
    public void streamChat(
            String systemPrompt,
            List<ChatMessage> messages,
            String modelName,
            Double temperature,
            Consumer<String> onDelta
    ) {
        streamChat(systemPrompt, messages, modelName, temperature, onDelta, null);
    }

    @Override
    public void streamChat(
            String systemPrompt,
            List<ChatMessage> messages,
            String modelName,
            Double temperature,
            Consumer<String> onDelta,
            Consumer<String> onReasoningDelta
    ) {
        streamChatWithMode(systemPrompt, messages, modelName, temperature, onDelta, onReasoningDelta, null);
    }

    @Override
    public void streamChat(String systemPrompt, List<ChatMessage> messages, String modelName, Double temperature,
                           Consumer<String> onDelta, Consumer<String> onReasoningDelta, boolean deepThinking) {
        streamChatWithMode(systemPrompt, messages, modelName, temperature, onDelta, onReasoningDelta, deepThinking);
    }

    private void streamChatWithMode(String systemPrompt, List<ChatMessage> messages, String modelName, Double temperature,
                                    Consumer<String> onDelta, Consumer<String> onReasoningDelta, Boolean deepThinking) {
        AiConfigService.ResolvedAiConfig config = validateConfig();
        URI target = resolveTargetUri(config);
        Map<String, Object> requestBody = buildChatRequestBody(target, systemPrompt, messages, modelName, temperature, true);
        // DeepSeek 官方及兼容代理采用显式模式开关；其他模型保留其原生协议，不能靠提示词伪造推理。
        if (deepThinking != null && modelName.toLowerCase(java.util.Locale.ROOT).startsWith("deepseek")) {
            if (isResponsesApi(target)) {
                requestBody.put("reasoning", Map.of("effort", deepThinking ? "high" : "none"));
            } else {
                requestBody.put("thinking", Map.of("type", deepThinking ? "enabled" : "disabled"));
            }
        }
        HttpRequest request = buildHttpRequest(target, config, requestBody);

        try {
            HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String responseBody = readStreamBody(response.body());
                log.warn(
                        "AI 流式接口返回错误 HTTP {} (target={}): {}",
                        response.statusCode(),
                        AiProviderErrorMessages.formatSafeTarget(target),
                        AiProviderErrorMessages.forLog(responseBody)
                );
                throw new BusinessException(
                        500,
                        "调用 AI 接口失败: " + AiProviderErrorMessages.describe(response.statusCode(), responseBody, target)
                );
            }

            try (InputStream inputStream = response.body();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
                List<String> dataLines = new ArrayList<>();
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.isEmpty()) {
                        consumeEventPayload(dataLines, onDelta, onReasoningDelta);
                        dataLines.clear();
                        continue;
                    }
                    if (line.startsWith(":")) {
                        continue;
                    }
                    if (line.startsWith("data:")) {
                        dataLines.add(line.substring(5).trim());
                    }
                }
                consumeEventPayload(dataLines, onDelta, onReasoningDelta);
            }
        } catch (AiStreamAbortedException exception) {
            throw exception;
        } catch (BusinessException exception) {
            throw exception;
        } catch (java.net.http.HttpTimeoutException exception) {
            throw new BusinessException(500, "调用 AI 接口失败: 请求超时，请稍后重试");
        } catch (java.io.IOException exception) {
            log.error("调用 AI 接口失败，无法连接到 AI 服务: {}", exception.getMessage(), exception);
            throw new BusinessException(
                    500,
                    "调用 AI 接口失败: 无法连接到 AI 服务，请检查接口地址、网络或 TLS 配置"
                            + buildCauseSuffix(exception)
            );
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new BusinessException(500, "调用 AI 接口失败: 请求被中断");
        } catch (Exception exception) {
            log.error("调用 AI 接口失败: {}", exception.getMessage(), exception);
            throw new BusinessException(500, "调用 AI 接口失败: " + extractBestMessage(exception));
        }
    }

    /**
     * 校验真实 AI 调用所需配置。
     */
    private AiConfigService.ResolvedAiConfig validateConfig() {
        AiConfigService.ResolvedAiConfig config = aiConfigService.getResolvedConfig();
        if (!Boolean.TRUE.equals(config.enabled())) {
            throw new BusinessException("AI 功能未启用");
        }
        if (Boolean.TRUE.equals(config.mockMode())) {
            throw new BusinessException("当前仍处于 Mock 模式，请先关闭 Mock 模式再调用真实接口");
        }
        if (!StringUtils.hasText(config.apiKey())) {
            throw new BusinessException("AI API Key 未配置");
        }
        return config;
    }

    private URI resolveTargetUri(AiConfigService.ResolvedAiConfig config) {
        return OutboundUrlGuard.joinUrl(config.baseUrl(), config.chatPath(), "AI 接口地址");
    }

    /**
     * 按接口类型构建请求体。
     */
    private Map<String, Object> buildChatRequestBody(
            URI target,
            String systemPrompt,
            List<ChatMessage> messages,
            String modelName,
            Double temperature,
            boolean stream
    ) {
        if (!StringUtils.hasText(modelName)) {
            throw new BusinessException("AI 默认模型未配置");
        }
        if (messages == null || messages.isEmpty() || messages.stream().anyMatch(java.util.Objects::isNull)) {
            throw new BusinessException("AI 会话消息不能为空");
        }
        List<ChatMessage> conversation = List.copyOf(messages);
        if (isResponsesApi(target)) {
            return buildResponsesRequestBody(systemPrompt, conversation, modelName, temperature, stream);
        }
        Map<String, Object> requestBody = new LinkedHashMap<>();
        requestBody.put("model", modelName.trim());
        requestBody.put("temperature", temperature == null ? 0.7 : temperature);
        requestBody.put("stream", stream);
        List<Map<String, String>> wireMessages = new ArrayList<>();
        if (StringUtils.hasText(systemPrompt)) {
            wireMessages.add(Map.of("role", "system", "content", systemPrompt));
        }
        for (ChatMessage message : conversation) {
            wireMessages.add(Map.of("role", message.role(), "content", message.content()));
        }
        requestBody.put("messages", wireMessages);
        return requestBody;
    }

    /**
     * 构建 Responses API 请求体。
     */
    private Map<String, Object> buildResponsesRequestBody(
            String systemPrompt,
            List<ChatMessage> messages,
            String modelName,
            Double temperature,
            boolean stream
    ) {
        Map<String, Object> requestBody = new LinkedHashMap<>();
        requestBody.put("model", modelName.trim());
        requestBody.put("temperature", temperature == null ? 0.7 : temperature);
        if (stream) {
            requestBody.put("stream", true);
        }
        if (StringUtils.hasText(systemPrompt)) {
            requestBody.put("instructions", systemPrompt);
        }
        // Responses 接受带 role 的文本消息；保持 assistant 角色，不能把历史回答重新当作用户输入。
        requestBody.put("input", messages.stream()
                .map(message -> Map.of("role", message.role(), "content", message.content()))
                .toList());
        return requestBody;
    }

    /**
     * 判断当前目标地址是否使用 Responses API。
     */
    private boolean isResponsesApi(URI target) {
        return target != null
                && StringUtils.hasText(target.getPath())
                && target.getPath().trim().toLowerCase().contains("/responses");
    }

    /**
     * 构建带认证头的 HTTP 请求。
     *
     * <p>先按最终 URL 校验目标地址，再放上 API Key：地址可能来自用户配置，不能把请求和密钥发到内网或本机。</p>
     */
    private HttpRequest buildHttpRequest(
            URI target,
            AiConfigService.ResolvedAiConfig config,
            Map<String, Object> requestBody
    ) {
        try {
            outboundUrlGuard.checkRequestTarget(target, "AI 接口地址");
            return HttpRequest.newBuilder(target)
                    .timeout(Duration.ofMinutes(3))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + config.apiKey())
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(requestBody), StandardCharsets.UTF_8))
                    .build();
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BusinessException(500, "调用 AI 接口失败: 请求构建失败 - " + extractBestMessage(exception));
        }
    }

    /**
     * 检查 HTTP 状态码是否成功。失败时只把服务商的错误说明返回前端，原始响应写日志。
     */
    private void ensureSuccessStatus(int statusCode, String responseBody, URI target) {
        if (statusCode >= 200 && statusCode < 300) {
            return;
        }
        log.warn(
                "AI 接口返回错误 HTTP {} (target={}): {}",
                statusCode,
                AiProviderErrorMessages.formatSafeTarget(target),
                AiProviderErrorMessages.forLog(responseBody)
        );
        throw new BusinessException(500, "调用 AI 接口失败: " + AiProviderErrorMessages.describe(statusCode, responseBody, target));
    }

    /**
     * 消费 SSE 的 data 行，并分别提取思考增量与正文增量。
     */
    private void consumeEventPayload(
            List<String> dataLines,
            Consumer<String> onDelta,
            Consumer<String> onReasoningDelta
    ) {
        if (dataLines == null || dataLines.isEmpty()) {
            return;
        }
        String payload = String.join("\n", dataLines).trim();
        if (!StringUtils.hasText(payload) || "[DONE]".equals(payload)) {
            return;
        }
        try {
            JsonNode root = objectMapper.readTree(payload);
            if (onReasoningDelta != null) {
                String reasoningDelta = extractReasoningDelta(root);
                if (reasoningDelta != null && !reasoningDelta.isEmpty()) {
                    onReasoningDelta.accept(reasoningDelta);
                }
            }
            String deltaText = extractDeltaContent(root);
            if (deltaText != null && !deltaText.isEmpty()) {
                onDelta.accept(deltaText);
            }
        } catch (AiStreamAbortedException exception) {
            // 前端已断开连接，停止继续消费模型输出。
            throw exception;
        } catch (Exception ignored) {
            // 某些中转站会插入非标准事件，这里忽略无法解析的分片，避免中断整条流。
        }
    }

    /**
     * 从流式响应片段中提取原生思考增量（兼容 OpenAI/DeepSeek reasoning_content 与 Responses API reasoning 事件）。
     */
    private String extractReasoningDelta(JsonNode root) {
        if (root == null) {
            return null;
        }
        String eventType = root.path("type").asText("");
        if ("response.reasoning_summary_text.delta".equals(eventType)
                || "response.reasoning_text.delta".equals(eventType)
                || "response.reasoning.delta".equals(eventType)) {
            String delta = root.path("delta").asText("");
            return delta.isEmpty() ? null : delta;
        }
        JsonNode choices = root.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
            return null;
        }
        JsonNode deltaNode = choices.get(0).path("delta");
        if (deltaNode.isMissingNode() || deltaNode.isNull()) {
            return null;
        }
        for (String field : List.of("reasoning_content", "reasoning", "thought")) {
            String extracted = extractContentNode(deltaNode.path(field));
            if (extracted != null && !extracted.isEmpty()) {
                return extracted;
            }
        }
        return null;
    }

    /**
     * 从非流式响应中提取模型回复文本。
     */
    private String extractChatContent(JsonNode root) {
        JsonNode choices = root == null ? null : root.path("choices");
        if (choices != null && choices.isArray() && !choices.isEmpty()) {
            JsonNode firstChoice = choices.get(0);
            JsonNode messageNode = firstChoice.path("message");
            if (!messageNode.isMissingNode()) {
                return extractContentNode(messageNode.path("content"));
            }
        }
        String responsesContent = extractResponsesContent(root);
        if (StringUtils.hasText(responsesContent)) {
            return responsesContent;
        }
        throw new BusinessException("AI 返回结果为空");
    }

    /**
     * 从流式响应片段中提取增量文本。
     */
    private String extractDeltaContent(JsonNode root) {
        if (root != null && StringUtils.hasText(root.path("type").asText())) {
            String eventType = root.path("type").asText();
            if ("response.output_text.delta".equals(eventType) || "response.refusal.delta".equals(eventType)) {
                String delta = root.path("delta").asText();
                return StringUtils.hasText(delta) ? delta : null;
            }
        }
        JsonNode choices = root == null ? null : root.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
            return null;
        }
        JsonNode firstChoice = choices.get(0);
        JsonNode deltaNode = firstChoice.path("delta");
        if (!deltaNode.isMissingNode()) {
            return extractContentNode(deltaNode.path("content"));
        }
        JsonNode messageNode = firstChoice.path("message");
        if (!messageNode.isMissingNode()) {
            return extractContentNode(messageNode.path("content"));
        }
        return null;
    }

    /**
     * 提取 Responses API 的输出文本。
     */
    private String extractResponsesContent(JsonNode root) {
        if (root == null || root.isMissingNode() || root.isNull()) {
            return null;
        }
        JsonNode outputTextNode = root.path("output_text");
        if (outputTextNode.isTextual() && StringUtils.hasText(outputTextNode.asText())) {
            return outputTextNode.asText();
        }
        JsonNode responseNode = root.path("response");
        if (!responseNode.isMissingNode() && !responseNode.isNull()) {
            String nested = extractResponsesContent(responseNode);
            if (StringUtils.hasText(nested)) {
                return nested;
            }
        }
        JsonNode outputNode = root.path("output");
        if (!outputNode.isArray()) {
            return null;
        }
        StringBuilder builder = new StringBuilder();
        for (JsonNode item : outputNode) {
            JsonNode contentNode = item.path("content");
            if (!contentNode.isArray()) {
                continue;
            }
            for (JsonNode contentItem : contentNode) {
                String text = extractContentNode(contentItem.path("text"));
                if (!StringUtils.hasText(text)) {
                    text = extractContentNode(contentItem.path("content"));
                }
                if (StringUtils.hasText(text)) {
                    builder.append(text);
                }
            }
        }
        return builder.toString();
    }

    /**
     * 兼容字符串和数组两种 content 结构。
     */
    private String extractContentNode(JsonNode contentNode) {
        if (contentNode == null || contentNode.isMissingNode() || contentNode.isNull()) {
            return null;
        }
        if (contentNode.isTextual()) {
            return contentNode.asText();
        }
        if (contentNode.isArray()) {
            StringBuilder builder = new StringBuilder();
            for (JsonNode node : contentNode) {
                if (node == null || node.isNull()) {
                    continue;
                }
                if (node.isTextual()) {
                    builder.append(node.asText());
                    continue;
                }
                JsonNode textNode = node.path("text");
                if (textNode.isTextual()) {
                    builder.append(textNode.asText());
                }
            }
            return builder.toString();
        }
        return null;
    }

    /**
     * 读取错误响应体。
     */
    private String readStreamBody(InputStream inputStream) {
        if (inputStream == null) {
            return "未知错误";
        }
        try (InputStream stream = inputStream) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception exception) {
            return extractBestMessage(exception);
        }
    }

    /**
     * 构造异常原因后缀，帮助用户定位网络或 TLS 问题。
     */
    private String buildCauseSuffix(Throwable throwable) {
        Throwable rootCause = extractRootCause(throwable);
        if (rootCause == null) {
            return "";
        }
        String message = buildThrowableLabel(rootCause);
        return StringUtils.hasText(message) ? "（" + truncateMessage(message, 180) + "）" : "";
    }

    /**
     * 从异常链中提取最有用的错误信息。
     */
    private String extractBestMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (StringUtils.hasText(current.getMessage())) {
                return current.getMessage().trim();
            }
            current = current.getCause();
        }
        Throwable rootCause = extractRootCause(throwable);
        return rootCause == null ? "未知异常" : rootCause.getClass().getSimpleName();
    }

    /**
     * 获取最底层异常。
     */
    private Throwable extractRootCause(Throwable throwable) {
        Throwable current = throwable;
        Throwable root = throwable;
        while (current != null) {
            root = current;
            current = current.getCause();
        }
        return root;
    }

    /**
     * 生成异常类型和消息的短标签。
     */
    private String buildThrowableLabel(Throwable throwable) {
        if (throwable == null) {
            return null;
        }
        String simpleName = throwable.getClass().getSimpleName();
        if (StringUtils.hasText(throwable.getMessage())) {
            return simpleName + ": " + throwable.getMessage().trim();
        }
        return simpleName;
    }

    /**
     * 截断过长的错误信息。
     */
    private String truncateMessage(String message, int maxLength) {
        if (!StringUtils.hasText(message)) {
            return "未知错误";
        }
        String normalized = message.trim();
        return normalized.length() > maxLength ? normalized.substring(0, maxLength) : normalized;
    }

    /**
     * 流式拆分内联 {@code <think>...</think>} 思考块：支持标签被跨 chunk 截断的场景。
     */
    static final class ThinkTagStreamSplitter {
        private static final String OPEN_TAG = "<think>";
        private static final String CLOSE_TAG = "</think>";

        private final Consumer<String> onContent;
        private final Consumer<String> onReasoning;
        private final StringBuilder pending = new StringBuilder();
        private boolean inThink = false;
        private boolean trimNextContentLeadingNewlines = false;

        ThinkTagStreamSplitter(Consumer<String> onContent, Consumer<String> onReasoning) {
            this.onContent = onContent;
            this.onReasoning = onReasoning;
        }

        void accept(String chunk) {
            if (chunk == null || chunk.isEmpty()) {
                return;
            }
            pending.append(chunk);
            drain(false);
        }

        void finish() {
            drain(true);
        }

        private void drain(boolean eof) {
            while (pending.length() > 0) {
                String targetTag = inThink ? CLOSE_TAG : OPEN_TAG;
                String current = pending.toString();
                int idx = current.toLowerCase(java.util.Locale.ROOT).indexOf(targetTag);
                if (idx >= 0) {
                    if (idx > 0) {
                        emit(current.substring(0, idx), inThink);
                    }
                    pending.delete(0, idx + targetTag.length());
                    if (inThink) {
                        inThink = false;
                        trimNextContentLeadingNewlines = true;
                    } else {
                        inThink = true;
                    }
                    continue;
                }
                if (eof) {
                    emit(current, inThink);
                    pending.setLength(0);
                    return;
                }
                int holdLength = trailingPrefixLength(current, targetTag);
                int emitLength = current.length() - holdLength;
                if (emitLength <= 0) {
                    return;
                }
                emit(current.substring(0, emitLength), inThink);
                pending.delete(0, emitLength);
            }
        }

        private void emit(String text, boolean reasoning) {
            if (text.isEmpty()) {
                return;
            }
            if (reasoning) {
                onReasoning.accept(text);
                return;
            }
            String output = text;
            if (trimNextContentLeadingNewlines) {
                int i = 0;
                while (i < output.length() && (output.charAt(i) == '\n' || output.charAt(i) == '\r')) {
                    i++;
                }
                output = output.substring(i);
                if (!output.isEmpty()) {
                    trimNextContentLeadingNewlines = false;
                }
            }
            if (!output.isEmpty()) {
                onContent.accept(output);
            }
        }

        private static int trailingPrefixLength(String text, String tag) {
            String lower = text.toLowerCase(java.util.Locale.ROOT);
            int max = Math.min(tag.length() - 1, lower.length());
            for (int len = max; len >= 1; len--) {
                if (lower.endsWith(tag.substring(0, len))) {
                    return len;
                }
            }
            return 0;
        }
    }
}
