package com.aiassistant.learning.service;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * AI 聊天调用服务接口。
 *
 * <p>这里封装了和大模型聊天接口的交互，业务层只需要传入提示词和模型参数。</p>
 */
public interface AiChatService {

    /** 会话历史只允许真实 user/assistant 角色；系统指令必须通过独立参数提供。 */
    record ChatMessage(String role, String content) {
        public ChatMessage {
            role = role == null ? "" : role.trim().toLowerCase(Locale.ROOT);
            if (!"user".equals(role) && !"assistant".equals(role)) {
                throw new IllegalArgumentException("会话消息角色只允许 user 或 assistant");
            }
            if (content == null || content.isBlank()) {
                throw new IllegalArgumentException("会话消息内容不能为空");
            }
        }
    }

    /**
     * 一次性获取模型回复。
     */
    String chat(String systemPrompt, String userPrompt, String modelName, Double temperature);

    /** 按给定顺序传递会话消息，系统指令独立于历史内容。 */
    String chat(String systemPrompt, List<ChatMessage> messages, String modelName, Double temperature);

    /**
     * 以流式方式获取模型回复。
     *
     * @param onDelta 每收到一段增量文本时触发的回调
     */
    void streamChat(
            String systemPrompt,
            String userPrompt,
            String modelName,
            Double temperature,
            Consumer<String> onDelta
    );

    /** 按给定顺序传递会话消息并消费增量回复，系统指令独立于历史内容。 */
    void streamChat(String systemPrompt, List<ChatMessage> messages, String modelName, Double temperature, Consumer<String> onDelta);

    /**
     * 按给定顺序传递会话消息，同时分别消费思考过程增量（onReasoningDelta）与正文增量（onDelta）。
     *
     * <p>只消费提供商的 reasoning_content/Responses reasoning 事件，正文中的思考标签不算原生推理。</p>
     */
    default void streamChat(
            String systemPrompt,
            List<ChatMessage> messages,
            String modelName,
            Double temperature,
            Consumer<String> onDelta,
            Consumer<String> onReasoningDelta
    ) {
        streamChat(systemPrompt, messages, modelName, temperature, onDelta);
    }

    /** DeepSeek 原生服务端联网搜索返回的单条网页来源。 */
    record NativeWebSearchItem(
            String title,
            String url,
            String snippet,
            String source,
            String publishedAt,
            boolean pageRead
    ) {}

    /** DeepSeek 原生服务端联网搜索（deepseek_web_search / deepseek_read_url）轨迹汇总。 */
    record NativeWebSearchTrace(
            List<String> queries,
            List<NativeWebSearchItem> items,
            int totalCandidates,
            int pagesRead,
            String provider
    ) {}

    /** 流式调用的高级选项：深度思考开关与强度 + 原生服务端联网搜索回调。 */
    record StreamChatOptions(
            Boolean deepThinking,
            String thinkingEffort,
            boolean enableNativeWebSearch,
            Consumer<NativeWebSearchTrace> onNativeWebSearchUpdate
    ) {
        public StreamChatOptions(
                Boolean deepThinking,
                boolean enableNativeWebSearch,
                Consumer<NativeWebSearchTrace> onNativeWebSearchUpdate
        ) {
            this(deepThinking, null, enableNativeWebSearch, onNativeWebSearchUpdate);
        }

        public static StreamChatOptions of(Boolean deepThinking) {
            return new StreamChatOptions(deepThinking, null, false, null);
        }

        public static StreamChatOptions of(Boolean deepThinking, String thinkingEffort) {
            return new StreamChatOptions(deepThinking, thinkingEffort, false, null);
        }
    }

    /** Function Calling 工具定义（OpenAI 兼容 JSON Schema）。 */
    record ToolDefinition(
            String name,
            String description,
            Map<String, Object> parametersSchema
    ) {}

    /** 大模型在 Function Calling 中发起的单次工具调用请求。 */
    record ToolCallRequest(
            String id,
            String name,
            String argumentsJson
    ) {}

    /** OpenAI 兼容多轮 Function Calling 消息（支持 system / user / assistant+tool_calls / tool）。 */
    record ToolConversationMessage(
            String role,
            String content,
            List<ToolCallRequest> toolCalls,
            String toolCallId,
            String reasoningContent
    ) {
        public ToolConversationMessage {
            role = role == null ? "" : role.trim().toLowerCase(Locale.ROOT);
            if (!"system".equals(role) && !"user".equals(role) && !"assistant".equals(role) && !"tool".equals(role)) {
                throw new IllegalArgumentException("工具对话消息角色仅允许 system/user/assistant/tool");
            }
            toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
        }

        public static ToolConversationMessage system(String content) {
            return new ToolConversationMessage("system", content == null ? "" : content, List.of(), null, null);
        }

        public static ToolConversationMessage user(String content) {
            return new ToolConversationMessage("user", content == null ? "" : content, List.of(), null, null);
        }

        public static ToolConversationMessage assistantText(String content) {
            return new ToolConversationMessage("assistant", content == null ? "" : content, List.of(), null, null);
        }

        public static ToolConversationMessage assistantToolCalls(
                String content,
                List<ToolCallRequest> toolCalls,
                String reasoningContent
        ) {
            return new ToolConversationMessage("assistant", content, toolCalls, null, reasoningContent);
        }

        public static ToolConversationMessage toolResult(String toolCallId, String content) {
            return new ToolConversationMessage("tool", content == null ? "{}" : content, List.of(), toolCallId, null);
        }
    }

    /** 带 Function Calling 能力的对话调用结果。 */
    record ToolChatResult(
            String content,
            List<ToolCallRequest> toolCalls,
            String finishReason,
            String reasoningContent
    ) {
        public ToolChatResult(String content, List<ToolCallRequest> toolCalls, String finishReason) {
            this(content, toolCalls, finishReason, null);
        }

        public boolean hasToolCalls() {
            return toolCalls != null && !toolCalls.isEmpty();
        }
    }

    /** 当上游接口或所选模型不支持 DeepSeek 原生服务端搜索工具时抛出，供调用方透明回退到本地搜索。 */
    class NativeWebSearchUnsupportedException extends RuntimeException {
        public NativeWebSearchUnsupportedException(String message) {
            super(message);
        }
    }

    /** 深度思考开关独立传递；仅支持该参数的提供商会收到模式配置。 */
    default void streamChat(String systemPrompt, List<ChatMessage> messages, String modelName, Double temperature,
                            Consumer<String> onDelta, Consumer<String> onReasoningDelta, boolean deepThinking) {
        streamChat(systemPrompt, messages, modelName, temperature, onDelta, onReasoningDelta);
    }

    /** 判断当前配置与模型是否适合尝试 DeepSeek 原生服务端联网搜索（deepseek_web_search / deepseek_read_url）。 */
    default boolean supportsNativeWebSearch(String modelName) {
        return false;
    }

    /** 支持高级选项（含 DeepSeek 原生服务端联网搜索与轨迹回调）的流式对话接口。 */
    default NativeWebSearchTrace streamChatWithOptions(
            String systemPrompt,
            List<ChatMessage> messages,
            String modelName,
            Double temperature,
            Consumer<String> onDelta,
            Consumer<String> onReasoningDelta,
            StreamChatOptions options
    ) {
        boolean deepThinking = options == null || !Boolean.FALSE.equals(options.deepThinking());
        streamChat(systemPrompt, messages, modelName, temperature, onDelta, onReasoningDelta, deepThinking);
        return null;
    }

    /** 带 OpenAI 兼容 Function Calling 工具声明的一次性对话调用。 */
    default ToolChatResult chatWithTools(
            String systemPrompt,
            List<ChatMessage> messages,
            List<ToolDefinition> tools,
            String modelName,
            Double temperature
    ) {
        return new ToolChatResult(null, List.of(), "unsupported");
    }

    /**
     * 支持多轮 OpenAI 兼容 Function Calling（回传 role="tool" 与 assistant.tool_calls / reasoning_content）。
     */
    default ToolChatResult chatWithToolConversation(
            List<ToolConversationMessage> conversation,
            List<ToolDefinition> tools,
            String modelName,
            Double temperature
    ) {
        return new ToolChatResult(null, List.of(), "unsupported");
    }
}
