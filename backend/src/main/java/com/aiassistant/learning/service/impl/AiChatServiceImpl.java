package com.aiassistant.learning.service.impl;

import lombok.extern.slf4j.Slf4j;
import com.aiassistant.learning.common.exception.AiStreamAbortedException;
import com.aiassistant.learning.common.exception.BusinessException;
import com.aiassistant.learning.common.security.OutboundUrlGuard;
import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiConfigService;
import com.aiassistant.learning.service.ai.AiUsageRecorder;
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
import org.springframework.beans.factory.annotation.Autowired;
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
    /** 全站真实调用用量记录器（可选，便于单元测试构造）。 */
    private final AiUsageRecorder usageRecorder;

    public AiChatServiceImpl(AiConfigService aiConfigService, ObjectMapper objectMapper, OutboundUrlGuard outboundUrlGuard) {
        this(aiConfigService, objectMapper, outboundUrlGuard, null);
    }

    @Autowired
    public AiChatServiceImpl(
            AiConfigService aiConfigService,
            ObjectMapper objectMapper,
            OutboundUrlGuard outboundUrlGuard,
            AiUsageRecorder usageRecorder
    ) {
        this.aiConfigService = aiConfigService;
        this.objectMapper = objectMapper;
        this.outboundUrlGuard = outboundUrlGuard;
        this.usageRecorder = usageRecorder;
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
        long startedAt = System.currentTimeMillis();
        int estIn = estimatePromptTokens(systemPrompt, messages);
        String resolvedModel = StringUtils.hasText(modelName) ? modelName.trim() : config.defaultModel();

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                recordChatFailure(config, resolvedModel, estIn, startedAt, response.statusCode(),
                        AiProviderErrorMessages.describe(response.statusCode(), response.body(), target));
            }
            ensureSuccessStatus(response.statusCode(), response.body(), target);
            JsonNode root = objectMapper.readTree(response.body());
            String content = extractChatContent(root);
            if (!StringUtils.hasText(content)) {
                recordChatFailure(config, resolvedModel, estIn, startedAt, response.statusCode(), "AI 返回内容为空");
                throw new BusinessException("AI 返回内容为空");
            }
            String trimmed = content.trim();
            recordChatUsageFromJson(config, resolvedModel, root, estIn, AiUsageRecorder.estimateTokens(trimmed),
                    startedAt, response.statusCode());
            return trimmed;
        } catch (BusinessException exception) {
            throw exception;
        } catch (java.net.http.HttpTimeoutException exception) {
            recordChatFailure(config, resolvedModel, estIn, startedAt, null, "请求超时");
            throw new BusinessException(500, "调用 AI 接口失败: 请求超时，请稍后重试");
        } catch (java.io.IOException exception) {
            recordChatFailure(config, resolvedModel, estIn, startedAt, null, exception.getMessage());
            log.error("调用 AI 接口失败，无法连接到 AI 服务: {}", exception.getMessage(), exception);
            throw new BusinessException(
                    500,
                    "调用 AI 接口失败: 无法连接到 AI 服务，请检查接口地址、网络或 TLS 配置"
                            + buildCauseSuffix(exception)
            );
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            recordChatFailure(config, resolvedModel, estIn, startedAt, null, "请求被中断");
            throw new BusinessException(500, "调用 AI 接口失败: 请求被中断");
        } catch (Exception exception) {
            recordChatFailure(config, resolvedModel, estIn, startedAt, null, extractBestMessage(exception));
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
        streamChatWithMode(systemPrompt, messages, modelName, temperature, onDelta, onReasoningDelta,
                new StreamChatOptions(deepThinking, false, null));
    }

    @Override
    public boolean supportsNativeWebSearch(String modelName) {
        AiConfigService.ResolvedAiConfig config = aiConfigService.getResolvedConfig();
        if (config == null || !Boolean.TRUE.equals(config.enabled()) || Boolean.TRUE.equals(config.mockMode())
                || !StringUtils.hasText(config.apiKey())) {
            return false;
        }
        String effectiveModel = StringUtils.hasText(modelName) ? modelName.trim() : config.defaultModel();
        if (StringUtils.hasText(effectiveModel)
                && effectiveModel.toLowerCase(java.util.Locale.ROOT).startsWith("deepseek")) {
            return true;
        }
        return isDeepSeekHost(config.baseUrl());
    }

    @Override
    public NativeWebSearchTrace streamChatWithOptions(
            String systemPrompt,
            List<ChatMessage> messages,
            String modelName,
            Double temperature,
            Consumer<String> onDelta,
            Consumer<String> onReasoningDelta,
            StreamChatOptions options
    ) {
        return streamChatWithMode(systemPrompt, messages, modelName, temperature, onDelta, onReasoningDelta, options);
    }

    @Override
    public ToolChatResult chatWithTools(
            String systemPrompt,
            List<ChatMessage> messages,
            List<ToolDefinition> tools,
            String modelName,
            Double temperature
    ) {
        AiConfigService.ResolvedAiConfig config = validateConfig();
        URI target = resolveTargetUri(config);
        Map<String, Object> requestBody = buildChatRequestBody(target, systemPrompt, messages, modelName, temperature, false);
        if (tools != null && !tools.isEmpty()) {
            if (isResponsesApi(target)) {
                List<Map<String, Object>> responsesTools = new ArrayList<>();
                for (ToolDefinition tool : tools) {
                    Map<String, Object> spec = new LinkedHashMap<>();
                    spec.put("type", "function");
                    spec.put("name", tool.name());
                    spec.put("description", tool.description());
                    spec.put("parameters", tool.parametersSchema());
                    responsesTools.add(spec);
                }
                requestBody.put("tools", responsesTools);
                requestBody.put("tool_choice", "auto");
            } else {
                List<Map<String, Object>> openAiTools = new ArrayList<>();
                for (ToolDefinition tool : tools) {
                    Map<String, Object> fn = new LinkedHashMap<>();
                    fn.put("name", tool.name());
                    fn.put("description", tool.description());
                    fn.put("parameters", tool.parametersSchema());
                    openAiTools.add(Map.of("type", "function", "function", fn));
                }
                requestBody.put("tools", openAiTools);
                requestBody.put("tool_choice", "auto");
            }
        }
        HttpRequest request = buildHttpRequest(target, config, requestBody);
        long startedAt = System.currentTimeMillis();
        int estIn = estimatePromptTokens(systemPrompt, messages);
        String resolvedModel = StringUtils.hasText(modelName) ? modelName.trim() : config.defaultModel();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                recordChatFailure(config, resolvedModel, estIn, startedAt, response.statusCode(),
                        AiProviderErrorMessages.describe(response.statusCode(), response.body(), target));
            }
            ensureSuccessStatus(response.statusCode(), response.body(), target);
            JsonNode root = objectMapper.readTree(response.body());
            ToolChatResult result = extractToolChatResult(root);
            int estOut = AiUsageRecorder.estimateTokens(result == null ? "" : result.content());
            recordChatUsageFromJson(config, resolvedModel, root, estIn, estOut, startedAt, response.statusCode());
            return result;
        } catch (BusinessException exception) {
            throw exception;
        } catch (java.net.http.HttpTimeoutException exception) {
            recordChatFailure(config, resolvedModel, estIn, startedAt, null, "请求超时");
            throw new BusinessException(500, "调用 AI 接口失败: 请求超时，请稍后重试");
        } catch (java.io.IOException exception) {
            recordChatFailure(config, resolvedModel, estIn, startedAt, null, exception.getMessage());
            log.error("调用 AI Function Calling 接口失败: {}", exception.getMessage(), exception);
            throw new BusinessException(500, "调用 AI 接口失败: 无法连接到 AI 服务" + buildCauseSuffix(exception));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            recordChatFailure(config, resolvedModel, estIn, startedAt, null, "请求被中断");
            throw new BusinessException(500, "调用 AI 接口失败: 请求被中断");
        } catch (Exception exception) {
            recordChatFailure(config, resolvedModel, estIn, startedAt, null, extractBestMessage(exception));
            log.error("调用 AI Function Calling 接口失败: {}", exception.getMessage(), exception);
            throw new BusinessException(500, "调用 AI 接口失败: " + extractBestMessage(exception));
        }
    }

    @Override
    public ToolChatResult chatWithToolConversation(
            List<ToolConversationMessage> conversation,
            List<ToolDefinition> tools,
            String modelName,
            Double temperature
    ) {
        if (conversation == null || conversation.isEmpty()) {
            throw new BusinessException("AI 工具对话消息不能为空");
        }
        AiConfigService.ResolvedAiConfig config = validateConfig();
        URI target = resolveTargetUri(config);
        String resolvedModel = StringUtils.hasText(modelName) ? modelName.trim() : config.defaultModel();
        if (!StringUtils.hasText(resolvedModel)) {
            throw new BusinessException("AI 默认模型未配置");
        }

        Map<String, Object> requestBody = new LinkedHashMap<>();
        requestBody.put("model", resolvedModel);
        requestBody.put("temperature", temperature == null ? 0.1 : temperature);

        if (isResponsesApi(target)) {
            List<Object> inputItems = new ArrayList<>();
            StringBuilder instructions = new StringBuilder();
            for (ToolConversationMessage message : conversation) {
                if (message == null) continue;
                switch (message.role()) {
                    case "system" -> {
                        if (StringUtils.hasText(message.content())) {
                            if (instructions.length() > 0) instructions.append("\n\n");
                            instructions.append(message.content());
                        }
                    }
                    case "user" -> inputItems.add(Map.of("role", "user", "content", message.content() == null ? "" : message.content()));
                    case "assistant" -> {
                        if (StringUtils.hasText(message.content())) {
                            inputItems.add(Map.of("role", "assistant", "content", message.content()));
                        }
                        for (ToolCallRequest call : message.toolCalls()) {
                            Map<String, Object> item = new LinkedHashMap<>();
                            item.put("type", "function_call");
                            item.put("call_id", call.id());
                            item.put("name", call.name());
                            item.put("arguments", StringUtils.hasText(call.argumentsJson()) ? call.argumentsJson() : "{}");
                            inputItems.add(item);
                        }
                    }
                    case "tool" -> {
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("type", "function_call_output");
                        item.put("call_id", message.toolCallId() == null ? "" : message.toolCallId());
                        item.put("output", message.content() == null ? "{}" : message.content());
                        inputItems.add(item);
                    }
                }
            }
            if (instructions.length() > 0) {
                requestBody.put("instructions", instructions.toString());
            }
            requestBody.put("input", inputItems);
            if (tools != null && !tools.isEmpty()) {
                List<Map<String, Object>> responsesTools = new ArrayList<>();
                for (ToolDefinition tool : tools) {
                    Map<String, Object> spec = new LinkedHashMap<>();
                    spec.put("type", "function");
                    spec.put("name", tool.name());
                    spec.put("description", tool.description());
                    spec.put("parameters", tool.parametersSchema());
                    responsesTools.add(spec);
                }
                requestBody.put("tools", responsesTools);
                requestBody.put("tool_choice", "auto");
            }
        } else {
            requestBody.put("stream", false);
            boolean isDeepSeekModel = resolvedModel.toLowerCase(java.util.Locale.ROOT).startsWith("deepseek");
            if (isDeepSeekModel) {
                // 多轮工具决策阶段默认关闭思考以降低首字延迟与成本；最终回复流式阶段再按用户设置开启。
                requestBody.put("thinking", Map.of("type", "disabled"));
            }
            List<Map<String, Object>> wireMessages = new ArrayList<>();
            for (ToolConversationMessage message : conversation) {
                if (message == null) continue;
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("role", message.role());
                if ("tool".equals(message.role())) {
                    row.put("tool_call_id", message.toolCallId() == null ? "" : message.toolCallId());
                    row.put("content", message.content() == null ? "{}" : message.content());
                } else if ("assistant".equals(message.role()) && !message.toolCalls().isEmpty()) {
                    row.put("content", message.content() == null ? "" : message.content());
                    if (StringUtils.hasText(message.reasoningContent())) {
                        row.put("reasoning_content", message.reasoningContent());
                    }
                    List<Map<String, Object>> serializedCalls = new ArrayList<>();
                    for (ToolCallRequest call : message.toolCalls()) {
                        Map<String, Object> fn = new LinkedHashMap<>();
                        fn.put("name", call.name());
                        fn.put("arguments", StringUtils.hasText(call.argumentsJson()) ? call.argumentsJson() : "{}");
                        Map<String, Object> entry = new LinkedHashMap<>();
                        entry.put("id", call.id());
                        entry.put("type", "function");
                        entry.put("function", fn);
                        serializedCalls.add(entry);
                    }
                    row.put("tool_calls", serializedCalls);
                } else {
                    row.put("content", message.content() == null ? "" : message.content());
                }
                wireMessages.add(row);
            }
            requestBody.put("messages", wireMessages);
            if (tools != null && !tools.isEmpty()) {
                List<Map<String, Object>> openAiTools = new ArrayList<>();
                for (ToolDefinition tool : tools) {
                    Map<String, Object> fn = new LinkedHashMap<>();
                    fn.put("name", tool.name());
                    fn.put("description", tool.description());
                    fn.put("parameters", tool.parametersSchema());
                    openAiTools.add(Map.of("type", "function", "function", fn));
                }
                requestBody.put("tools", openAiTools);
                requestBody.put("tool_choice", "auto");
            }
        }

        HttpRequest request = buildHttpRequest(target, config, requestBody);
        long startedAt = System.currentTimeMillis();
        int estChars = 0;
        for (ToolConversationMessage m : conversation) {
            if (m != null && m.content() != null) estChars += m.content().length();
        }
        int estIn = estChars == 0 ? 0 : Math.max(1, (int) Math.ceil(estChars / 2.2));
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                recordChatFailure(config, resolvedModel, estIn, startedAt, response.statusCode(),
                        AiProviderErrorMessages.describe(response.statusCode(), response.body(), target));
            }
            ensureSuccessStatus(response.statusCode(), response.body(), target);
            JsonNode root = objectMapper.readTree(response.body());
            ToolChatResult result = extractToolChatResult(root);
            int estOut = AiUsageRecorder.estimateTokens(result == null ? "" : result.content());
            recordChatUsageFromJson(config, resolvedModel, root, estIn, estOut, startedAt, response.statusCode());
            return result;
        } catch (BusinessException exception) {
            throw exception;
        } catch (java.net.http.HttpTimeoutException exception) {
            recordChatFailure(config, resolvedModel, estIn, startedAt, null, "请求超时");
            throw new BusinessException(500, "调用 AI 接口失败: 请求超时，请稍后重试");
        } catch (java.io.IOException exception) {
            recordChatFailure(config, resolvedModel, estIn, startedAt, null, exception.getMessage());
            log.error("调用 AI 多轮 Function Calling 接口失败: {}", exception.getMessage(), exception);
            throw new BusinessException(500, "调用 AI 接口失败: 无法连接到 AI 服务" + buildCauseSuffix(exception));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            recordChatFailure(config, resolvedModel, estIn, startedAt, null, "请求被中断");
            throw new BusinessException(500, "调用 AI 接口失败: 请求被中断");
        } catch (Exception exception) {
            recordChatFailure(config, resolvedModel, estIn, startedAt, null, extractBestMessage(exception));
            log.error("调用 AI 多轮 Function Calling 接口失败: {}", exception.getMessage(), exception);
            throw new BusinessException(500, "调用 AI 接口失败: " + extractBestMessage(exception));
        }
    }

    private NativeWebSearchTrace streamChatWithMode(
            String systemPrompt,
            List<ChatMessage> messages,
            String modelName,
            Double temperature,
            Consumer<String> onDelta,
            Consumer<String> onReasoningDelta,
            StreamChatOptions options
    ) {
        Boolean deepThinking = options == null ? null : options.deepThinking();
        String thinkingEffort = normalizeThinkingEffort(options == null ? null : options.thinkingEffort());
        boolean useNativeWebSearch = options != null && options.enableNativeWebSearch();
        Consumer<NativeWebSearchTrace> onWebUpdate = options == null ? null : options.onNativeWebSearchUpdate();

        AiConfigService.ResolvedAiConfig config = validateConfig();
        URI target = resolveTargetUri(config);
        String activeModel = modelName;

        try {
            return executeStreamRequest(target, config, systemPrompt, messages, activeModel, temperature,
                    deepThinking, thinkingEffort, useNativeWebSearch, onDelta, onReasoningDelta, onWebUpdate);
        } catch (NativeWebSearchUnsupportedException firstReject) {
            // 若在 DeepSeek 官方域名下配置了 deepseek-chat / deepseek-reasoner，官方 Web Tools 要求使用 deepseek-flash，自动重试一次。
            if (useNativeWebSearch
                    && isDeepSeekHost(config.baseUrl())
                    && activeModel != null
                    && !"deepseek-flash".equalsIgnoreCase(activeModel.trim())) {
                log.info("DeepSeek 原生搜索在模型 {} 上不被支持，自动切换为 deepseek-flash 重试", activeModel);
                return executeStreamRequest(target, config, systemPrompt, messages, "deepseek-flash", temperature,
                        deepThinking, thinkingEffort, true, onDelta, onReasoningDelta, onWebUpdate);
            }
            throw firstReject;
        }
    }

    private static String normalizeThinkingEffort(String effort) {
        if (effort == null || effort.isBlank()) return "high";
        String lower = effort.trim().toLowerCase(java.util.Locale.ROOT);
        return ("low".equals(lower) || "medium".equals(lower) || "high".equals(lower)) ? lower : "high";
    }

    private NativeWebSearchTrace executeStreamRequest(
            URI target,
            AiConfigService.ResolvedAiConfig config,
            String systemPrompt,
            List<ChatMessage> messages,
            String modelName,
            Double temperature,
            Boolean deepThinking,
            String thinkingEffort,
            boolean enableNativeWebSearch,
            Consumer<String> onDelta,
            Consumer<String> onReasoningDelta,
            Consumer<NativeWebSearchTrace> onWebUpdate
    ) {
        Map<String, Object> requestBody = buildChatRequestBody(target, systemPrompt, messages, modelName, temperature, true);
        boolean isDeepSeekModel = modelName != null && modelName.toLowerCase(java.util.Locale.ROOT).startsWith("deepseek");
        // DeepSeek 官方及兼容代理采用显式模式开关；Responses API 原生支持 low/medium/high 思考强度。
        if (deepThinking != null && (isDeepSeekModel || enableNativeWebSearch)) {
            if (isResponsesApi(target)) {
                requestBody.put("reasoning", Map.of("effort", deepThinking ? thinkingEffort : "none"));
            } else {
                requestBody.put("thinking", Map.of("type", deepThinking ? "enabled" : "disabled"));
            }
        }
        if (enableNativeWebSearch) {
            // DeepSeek 官方应用级 Web Tools：在 tools 声明 deepseek_web_search 与 deepseek_read_url，
            // 搜索与网页抓取完全在 DeepSeek 服务端完成（不可同时传 web_search_options 或指定 tool_choice）。
            requestBody.put("tools", List.of(
                    Map.of("type", "deepseek_web_search"),
                    Map.of("type", "deepseek_read_url")
            ));
        }
        HttpRequest request = buildHttpRequest(target, config, requestBody);
        NativeWebSearchAccumulator webAccumulator = enableNativeWebSearch ? new NativeWebSearchAccumulator(onWebUpdate) : null;
        long startedAt = System.currentTimeMillis();
        int estIn = estimatePromptTokens(systemPrompt, messages);
        String resolvedModel = StringUtils.hasText(modelName) ? modelName.trim() : config.defaultModel();
        int[] streamedChars = {0};
        Consumer<String> trackingDelta = delta -> {
            if (delta != null) streamedChars[0] += delta.length();
            if (onDelta != null) onDelta.accept(delta);
        };
        Consumer<String> trackingReasoning = delta -> {
            if (delta != null) streamedChars[0] += delta.length();
            if (onReasoningDelta != null) onReasoningDelta.accept(delta);
        };

        try {
            HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String responseBody = readStreamBody(response.body());
                if (enableNativeWebSearch && (response.statusCode() == 400 || response.statusCode() == 404 || response.statusCode() == 422)) {
                    log.info("上游模型接口暂不支持 DeepSeek 原生联网搜索工具 (HTTP {} model={}): {}",
                            response.statusCode(), modelName, AiProviderErrorMessages.forLog(responseBody));
                    throw new NativeWebSearchUnsupportedException("HTTP " + response.statusCode() + ": "
                            + AiProviderErrorMessages.describe(response.statusCode(), responseBody, target));
                }
                log.warn(
                        "AI 流式接口返回错误 HTTP {} (target={}): {}",
                        response.statusCode(),
                        AiProviderErrorMessages.formatSafeTarget(target),
                        AiProviderErrorMessages.forLog(responseBody)
                );
                String errDesc = AiProviderErrorMessages.describe(response.statusCode(), responseBody, target);
                recordChatFailure(config, resolvedModel, estIn, startedAt, response.statusCode(), errDesc);
                throw new BusinessException(
                        500,
                        "调用 AI 接口失败: " + errDesc
                );
            }

            try (InputStream inputStream = response.body();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
                List<String> dataLines = new ArrayList<>();
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.isEmpty()) {
                        consumeEventPayload(dataLines, trackingDelta, trackingReasoning, webAccumulator);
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
                consumeEventPayload(dataLines, trackingDelta, trackingReasoning, webAccumulator);
            }
            if (usageRecorder != null) {
                int estOut = streamedChars[0] == 0 ? 0 : Math.max(1, (int) Math.ceil(streamedChars[0] / 2.2));
                usageRecorder.recordSuccess("CHAT", config.chatProviderType(), resolvedModel,
                        estIn, estOut, 0, Math.max(1L, System.currentTimeMillis() - startedAt), response.statusCode());
            }
            return webAccumulator == null ? null : webAccumulator.snapshot();
        } catch (NativeWebSearchUnsupportedException | AiStreamAbortedException | BusinessException exception) {
            throw exception;
        } catch (java.net.http.HttpTimeoutException exception) {
            recordChatFailure(config, resolvedModel, estIn, startedAt, null, "请求超时");
            throw new BusinessException(500, "调用 AI 接口失败: 请求超时，请稍后重试");
        } catch (java.io.IOException exception) {
            recordChatFailure(config, resolvedModel, estIn, startedAt, null, exception.getMessage());
            log.error("调用 AI 接口失败，无法连接到 AI 服务: {}", exception.getMessage(), exception);
            throw new BusinessException(
                    500,
                    "调用 AI 接口失败: 无法连接到 AI 服务，请检查接口地址、网络或 TLS 配置"
                            + buildCauseSuffix(exception)
            );
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            recordChatFailure(config, resolvedModel, estIn, startedAt, null, "请求被中断");
            throw new BusinessException(500, "调用 AI 接口失败: 请求被中断");
        } catch (Exception exception) {
            recordChatFailure(config, resolvedModel, estIn, startedAt, null, extractBestMessage(exception));
            log.error("调用 AI 接口失败: {}", exception.getMessage(), exception);
            throw new BusinessException(500, "调用 AI 接口失败: " + extractBestMessage(exception));
        }
    }

    private void recordChatUsageFromJson(
            AiConfigService.ResolvedAiConfig config,
            String modelName,
            JsonNode root,
            int fallbackIn,
            int fallbackOut,
            long startedAt,
            int httpStatus
    ) {
        if (usageRecorder == null) {
            return;
        }
        JsonNode usage = root == null ? null : root.path("usage");
        int inTok = fallbackIn;
        int outTok = fallbackOut;
        int cachedTok = 0;
        if (usage != null && !usage.isMissingNode() && usage.isObject()) {
            if (usage.has("prompt_tokens") && usage.path("prompt_tokens").isInt()) {
                inTok = usage.path("prompt_tokens").asInt();
            } else if (usage.has("input_tokens") && usage.path("input_tokens").isInt()) {
                inTok = usage.path("input_tokens").asInt();
            }
            if (usage.has("completion_tokens") && usage.path("completion_tokens").isInt()) {
                outTok = usage.path("completion_tokens").asInt();
            } else if (usage.has("output_tokens") && usage.path("output_tokens").isInt()) {
                outTok = usage.path("output_tokens").asInt();
            }
            JsonNode details = usage.path("prompt_tokens_details");
            if (details.has("cached_tokens") && details.path("cached_tokens").isInt()) {
                cachedTok = details.path("cached_tokens").asInt();
            } else if (usage.has("prompt_cache_hit_tokens") && usage.path("prompt_cache_hit_tokens").isInt()) {
                cachedTok = usage.path("prompt_cache_hit_tokens").asInt();
            }
        }
        usageRecorder.recordSuccess("CHAT", config.chatProviderType(), modelName,
                inTok, outTok, cachedTok, Math.max(1L, System.currentTimeMillis() - startedAt), httpStatus);
    }

    private void recordChatFailure(
            AiConfigService.ResolvedAiConfig config,
            String modelName,
            int estIn,
            long startedAt,
            Integer httpStatus,
            String err
    ) {
        if (usageRecorder == null) {
            return;
        }
        usageRecorder.recordFailure("CHAT", config.chatProviderType(), modelName,
                estIn, Math.max(1L, System.currentTimeMillis() - startedAt), httpStatus, err);
    }

    private static int estimatePromptTokens(String systemPrompt, List<ChatMessage> messages) {
        int chars = systemPrompt == null ? 0 : systemPrompt.length();
        if (messages != null) {
            for (ChatMessage m : messages) {
                if (m != null && m.content() != null) {
                    chars += m.content().length();
                }
            }
        }
        return chars == 0 ? 0 : Math.max(1, (int) Math.ceil(chars / 2.2));
    }

    private boolean isDeepSeekHost(String baseUrl) {
        if (!StringUtils.hasText(baseUrl)) {
            return false;
        }
        try {
            URI uri = URI.create(baseUrl.trim());
            String host = uri.getHost();
            return host != null && host.toLowerCase(java.util.Locale.ROOT).contains("deepseek");
        } catch (Exception ignored) {
            return baseUrl.toLowerCase(java.util.Locale.ROOT).contains("deepseek");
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
     * 消费 SSE 的 data 行，并分别提取思考增量、DeepSeek 服务端搜索事件与正文增量。
     */
    private void consumeEventPayload(
            List<String> dataLines,
            Consumer<String> onDelta,
            Consumer<String> onReasoningDelta,
            NativeWebSearchAccumulator webAccumulator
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
            if (webAccumulator != null) {
                webAccumulator.ingestChunk(root);
            }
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
     * 解析 OpenAI Chat Completions 与 Responses API 的 Function Calling 响应。
     */
    private ToolChatResult extractToolChatResult(JsonNode root) {
        if (root == null || root.isMissingNode() || root.isNull()) {
            return new ToolChatResult(null, List.of(), "empty");
        }
        List<ToolCallRequest> toolCalls = new ArrayList<>();
        String content = null;
        String finishReason = null;

        JsonNode choices = root.path("choices");
        if (choices.isArray() && !choices.isEmpty()) {
            JsonNode first = choices.get(0);
            finishReason = first.path("finish_reason").asText(null);
            JsonNode messageNode = first.path("message");
            content = extractContentNode(messageNode.path("content"));
            JsonNode reasoningNode = messageNode.path("reasoning_content");
            String reasoningContent = reasoningNode.isMissingNode() || reasoningNode.isNull()
                    ? null : reasoningNode.asText(null);
            JsonNode calls = messageNode.path("tool_calls");
            if (calls.isArray()) {
                for (JsonNode call : calls) {
                    String id = call.path("id").asText("");
                    JsonNode fn = call.path("function");
                    String name = fn.path("name").asText("");
                    JsonNode argsNode = fn.path("arguments");
                    String argsJson = argsNode.isTextual() ? argsNode.asText() : argsNode.toString();
                    if (StringUtils.hasText(name)) {
                        toolCalls.add(new ToolCallRequest(id, name.trim(), argsJson));
                    }
                }
            }
            return new ToolChatResult(content, List.copyOf(toolCalls), finishReason, reasoningContent);
        }

        // Responses API 兼容：output 数组里的 function_call 项与文本输出。
        JsonNode output = root.path("output");
        if (output.isArray()) {
            for (JsonNode item : output) {
                if ("function_call".equals(item.path("type").asText())) {
                    String id = item.path("call_id").asText(item.path("id").asText(""));
                    String name = item.path("name").asText("");
                    JsonNode argsNode = item.path("arguments");
                    String argsJson = argsNode.isTextual() ? argsNode.asText() : argsNode.toString();
                    if (StringUtils.hasText(name)) {
                        toolCalls.add(new ToolCallRequest(id, name.trim(), argsJson));
                    }
                }
            }
        }
        content = extractResponsesContent(root);
        finishReason = toolCalls.isEmpty() ? "stop" : "tool_calls";
        return new ToolChatResult(content, List.copyOf(toolCalls), finishReason);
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
     * 聚合 DeepSeek 原生服务端搜索工具（deepseek_web_search / deepseek_read_url）在流式 SSE 中的轨迹与来源。
     */
    static final class NativeWebSearchAccumulator {
        private final Consumer<NativeWebSearchTrace> onUpdate;
        private final java.util.LinkedHashSet<String> queries = new java.util.LinkedHashSet<>();
        private final Map<String, NativeWebSearchItem> itemsByUrl = new LinkedHashMap<>();

        NativeWebSearchAccumulator(Consumer<NativeWebSearchTrace> onUpdate) {
            this.onUpdate = onUpdate;
        }

        void ingestChunk(JsonNode root) {
            if (root == null || root.isMissingNode() || root.isNull()) {
                return;
            }
            boolean changed = false;

            // 1. Chat Completions SSE 扩展字段：choices[0].server_tool_event + choices[0].delta.server_tool_calls / annotations
            JsonNode choices = root.path("choices");
            if (choices.isArray() && !choices.isEmpty()) {
                JsonNode first = choices.get(0);
                JsonNode serverEvent = first.path("server_tool_event");
                if (serverEvent.isObject()) {
                    changed |= ingestServerCall(serverEvent.path("call"));
                }
                JsonNode delta = first.path("delta");
                if (delta.isObject()) {
                    changed |= ingestServerToolSteps(delta.path("server_tool_calls"));
                    changed |= ingestAnnotations(delta.path("annotations"));
                }
                JsonNode message = first.path("message");
                if (message.isObject()) {
                    changed |= ingestServerToolSteps(message.path("server_tool_calls"));
                    changed |= ingestAnnotations(message.path("annotations"));
                }
            }

            // 2. Responses API 事件：response.output_item.added / done 与 response.output_text.annotation.added
            String eventType = root.path("type").asText("");
            if ("response.output_item.added".equals(eventType) || "response.output_item.done".equals(eventType)) {
                changed |= ingestServerCall(root.path("item"));
            } else if ("response.output_text.annotation.added".equals(eventType)) {
                changed |= ingestAnnotation(root.path("annotation"));
            }

            if (changed && onUpdate != null) {
                NativeWebSearchTrace trace = snapshot();
                if (trace != null) {
                    onUpdate.accept(trace);
                }
            }
        }

        private boolean ingestServerToolSteps(JsonNode steps) {
            if (!steps.isArray()) {
                return false;
            }
            boolean changed = false;
            for (JsonNode step : steps) {
                JsonNode calls = step.path("calls");
                if (calls.isArray()) {
                    for (JsonNode call : calls) {
                        changed |= ingestServerCall(call);
                    }
                }
            }
            return changed;
        }

        private boolean ingestServerCall(JsonNode call) {
            if (call == null || !call.isObject()) {
                return false;
            }
            boolean changed = false;
            JsonNode action = call.path("action");
            if (action.isObject()) {
                JsonNode queriesNode = action.path("queries");
                if (queriesNode.isArray()) {
                    for (JsonNode q : queriesNode) {
                        if (q.isTextual() && StringUtils.hasText(q.asText())) {
                            changed |= queries.add(q.asText().trim());
                        }
                    }
                }
                String actionType = action.path("type").asText("");
                String actionUrl = action.path("url").asText("");
                if (StringUtils.hasText(actionUrl)
                        && ("open_page".equals(actionType) || "read_link".equals(actionType) || "find_in_page".equals(actionType))) {
                    changed |= upsertItem(actionUrl, null, null, null, null, true);
                }
            }

            JsonNode sources = call.path("sources");
            if (sources.isArray()) {
                for (JsonNode src : sources) {
                    String url = src.path("url").asText("");
                    if (!StringUtils.hasText(url)) {
                        continue;
                    }
                    changed |= upsertItem(
                            url,
                            src.path("title").asText(""),
                            src.path("snippet").asText(""),
                            src.path("site_name").asText(""),
                            src.path("published_at").asText(""),
                            false
                    );
                }
            }

            JsonNode page = call.path("page");
            if (page.isObject()) {
                String pageUrl = page.path("url").asText("");
                if (StringUtils.hasText(pageUrl)) {
                    changed |= upsertItem(
                            pageUrl,
                            page.path("title").asText(""),
                            null,
                            null,
                            page.path("published_at").asText(""),
                            true
                    );
                }
            }
            return changed;
        }

        private boolean ingestAnnotations(JsonNode annotations) {
            if (!annotations.isArray()) {
                return false;
            }
            boolean changed = false;
            for (JsonNode ann : annotations) {
                changed |= ingestAnnotation(ann);
            }
            return changed;
        }

        private boolean ingestAnnotation(JsonNode ann) {
            if (ann == null || !ann.isObject()) {
                return false;
            }
            JsonNode citation = ann.has("url_citation") ? ann.path("url_citation") : ann;
            String url = citation.path("url").asText("");
            if (!StringUtils.hasText(url)) {
                return false;
            }
            return upsertItem(url, citation.path("title").asText(""), null, null, null, false);
        }

        private boolean upsertItem(
                String rawUrl,
                String title,
                String snippet,
                String source,
                String publishedAt,
                boolean pageRead
        ) {
            String url = rawUrl == null ? "" : rawUrl.trim();
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                return false;
            }
            NativeWebSearchItem existing = itemsByUrl.get(url);
            String nextTitle = StringUtils.hasText(title) ? title.trim()
                    : (existing != null && StringUtils.hasText(existing.title()) ? existing.title() : url);
            String nextSnippet = StringUtils.hasText(snippet) ? snippet.trim()
                    : (existing != null ? existing.snippet() : "");
            String nextSource = StringUtils.hasText(source) ? source.trim()
                    : (existing != null && StringUtils.hasText(existing.source()) ? existing.source() : extractHost(url));
            String nextPublished = StringUtils.hasText(publishedAt) ? publishedAt.trim()
                    : (existing != null ? existing.publishedAt() : "");
            boolean nextRead = pageRead || (existing != null && existing.pageRead());
            NativeWebSearchItem next = new NativeWebSearchItem(nextTitle, url, nextSnippet, nextSource, nextPublished, nextRead);
            if (next.equals(existing)) {
                return false;
            }
            itemsByUrl.put(url, next);
            return true;
        }

        private String extractHost(String url) {
            try {
                String host = URI.create(url).getHost();
                return host == null ? "" : host;
            } catch (Exception ignored) {
                return "";
            }
        }

        NativeWebSearchTrace snapshot() {
            if (queries.isEmpty() && itemsByUrl.isEmpty()) {
                return null;
            }
            List<NativeWebSearchItem> items = List.copyOf(itemsByUrl.values());
            int pagesRead = (int) items.stream().filter(NativeWebSearchItem::pageRead).count();
            return new NativeWebSearchTrace(List.copyOf(queries), items, items.size(), pagesRead, "deepseek_native");
        }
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
