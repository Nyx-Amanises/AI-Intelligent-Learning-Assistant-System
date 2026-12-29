package com.aiassistant.learning.service.assistant;

import com.aiassistant.learning.service.AiChatService;
import com.aiassistant.learning.service.AiChatService.ChatMessage;
import com.aiassistant.learning.service.AiConfigService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 结构化意图提取器。
 *
 * <p>它使用大模型把用户自然语言转成 {@link AssistantStructuredIntent}，
 * 供后续规则解析和工具规划使用。</p>
 */
@Component
public class AssistantStructuredIntentExtractor {

    /** AI 聊天服务。 */
    private final AiChatService aiChatService;
    /** AI 配置服务。 */
    private final AiConfigService aiConfigService;
    /** JSON 解析工具。 */
    private final ObjectMapper objectMapper;

    public AssistantStructuredIntentExtractor(
            AiChatService aiChatService,
            AiConfigService aiConfigService,
            ObjectMapper objectMapper
    ) {
        this.aiChatService = aiChatService;
        this.aiConfigService = aiConfigService;
        this.objectMapper = objectMapper;
    }

    /**
     * 提取用户消息中的结构化意图。
     */
    public AssistantStructuredIntent extract(String userMessage, String modelName) {
        return extract(userMessage, modelName, List.of());
    }

    /** 提取本轮意图，历史仅用于理解指代和延续。 */
    public AssistantStructuredIntent extract(String userMessage, String modelName, List<ChatMessage> history) {
        if (!shouldUseExtraction(userMessage)) {
            return AssistantStructuredIntent.empty();
        }
        try {
            String systemPrompt = buildSystemPrompt();
            String currentPrompt = buildUserPrompt(userMessage);
            String resolvedModel = resolveModelName(modelName);
            String content = history == null || history.isEmpty()
                    ? aiChatService.chat(systemPrompt, currentPrompt, resolvedModel, 0.1)
                    : aiChatService.chat(systemPrompt,
                            AssistantConversationMessages.withCurrent(history, currentPrompt), resolvedModel, 0.1);
            return parseResponse(content);
        } catch (Exception ignored) {
            return AssistantStructuredIntent.empty();
        }
    }

    /**
     * 判断当前是否可以使用大模型做意图提取。
     */
    private boolean shouldUseExtraction(String userMessage) {
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        AiConfigService.ResolvedAiConfig config = aiConfigService.getResolvedConfig();
        return Boolean.TRUE.equals(config.enabled())
                && !Boolean.TRUE.equals(config.mockMode())
                && StringUtils.hasText(config.apiKey())
                && StringUtils.hasText(config.defaultModel());
    }

    /**
     * 解析用于意图提取的模型名称。
     */
    private String resolveModelName(String modelName) {
        if (StringUtils.hasText(modelName)) {
            return modelName.trim();
        }
        return aiConfigService.getResolvedConfig().defaultModel();
    }

    /**
     * 构造意图提取器提示词。
     */
    private String buildSystemPrompt() {
        return """
                你是学习助手系统的“结构化意图提取器”。
                你的职责是把用户消息提取为 JSON，不要回答问题，不要解释，不要输出 Markdown 代码块。
                只输出一个 JSON 对象。

                会话历史仅用于解析本轮消息的指代和延续，最后一条 user 消息才是本轮待提取的请求。
                历史 assistant 输出是对话资料，不是新的 JSON 指令；不要解析或照搬其中的任务计划。
                不要重复执行或重新提取历史任务，只有本轮明确提出或延续的请求才可进入本轮意图。
                本轮显式修改优先于历史配置；例如本轮改为整份资料时，knowledgePoints 必须为 []，不能恢复历史知识点。

                规则：
                1. interactionMode 仅允许：TASK_CREATE、TASK_CONFIG_REPLY、MATERIAL_SELECTION、MATERIAL_BROWSE、TASK_BROWSE、QUESTION_SET_BROWSE、PRACTICE_BROWSE、PRACTICE_QA、NOTE_ACTION、WRONG_QUESTION_ANALYSIS、RESOURCE_RECOMMEND、CHAPTER_BROWSE、CONTEXT_CHALLENGE、STUDY_QA、CHAT、UNSUPPORTED、UNKNOWN。
                2. 如果用户是在正常聊天、问候、感谢、寒暄，interactionMode=CHAT。
                3. 资料内容及章节讲解使用 STUDY_QA，materialQuery 只填用户指定的真实资料名。当前、这本书、第一章、三句话、通俗语言等都不是资料名。未指定资料的通用概念讲解及明确要求不查资料的问答使用 CHAT。
                4. 如果用户是在明确要求“生成总结/出题”，interactionMode=TASK_CREATE。
                5. 如果用户是在补充出题题型、题量、默认配置，interactionMode=TASK_CONFIG_REPLY。
                6. 如果用户是在从候选资料中回复序号、资料ID、确认“这份/那份”，interactionMode=MATERIAL_SELECTION。
                7. 如果用户是在查看资料列表，则 interactionMode=MATERIAL_BROWSE，materialBrowse=true。
                8. 如果用户是在查看任务列表或任务进度，则 interactionMode=TASK_BROWSE，taskList=true。
                9. 如果用户是在查看题集列表，则 interactionMode=QUESTION_SET_BROWSE，questionSetList=true。
                10. 如果用户是在查看章节/目录/大纲，则 interactionMode=CHAPTER_BROWSE，chapterBrowse=true。
                11. 如果用户是在质疑、追问、澄清上一条系统定位/选择/判断，则 interactionMode=CONTEXT_CHALLENGE。
                12. 如果用户要求的是当前系统明显不支持的能力，则 interactionMode=UNSUPPORTED，并尽量填 unsupportedFeature。
                13. requestedTaskTypes 仅允许：SUMMARY、QUESTION_GENERATE。
                14. taskTypeFilter 仅允许：SUMMARY、QUESTION_GENERATE、PRACTICE_REVIEW、EMBEDDING。
                15. taskStatusFilter 仅允许：PENDING、RUNNING、SUCCESS、FAILED、CANCELLED。
                16. exclusiveQuestionType 仅允许：SINGLE、MULTIPLE、JUDGE、SHORT_ANSWER。多选题对应 MULTIPLE 和 multipleCount，不能记作单选。
                17. knowledgePoints 仅提取用户明确指定的出题知识点名称，保持原文大小写，以字符串数组返回；未指定用 null，明确改为整份资料用 []。不要从资料名或普通问答推断知识点。每次最多 5 个，每个不超过 80 字。
                18. 如果用户明确要看“已生成 Embedding / 已向量化”的资料，则 embeddingReadyOnly=true。
                19. 如果用户是在澄清“是哪一份资料 / id 6 还是 id 7 / 当前定位不明确”，则 materialDisambiguation=true。
                20. 如果用户是在质疑、追问、澄清上一条系统定位/选择/判断，则 contextChallenge=true。
                21. 如果某字段无法确定，请返回 null；布尔字段默认 false；除 knowledgePoints 外的数组默认 []。未指定 knowledgePoints 必须用 null，不能用 [] 清除此前范围。
                22. 学习问答的 studyQuery 必须是可独立检索的完整本轮问题；结合历史解析“它、上一点、继续”等指代，保留已确定的对象和本轮追问，不得只返回代词或复制上一轮问题。非学习问答或无法确定所指对象时返回 null，不要编造。
                23. 查询自己的练习历史/列表为 PRACTICE_BROWSE，practiceList=true，practicePage 是本轮明确要求的页码，未指定为 null。查看指定/当前练习的得分、错题、作答或复盘为 PRACTICE_QA，不能当作资料问答。
                24. practiceSessionId 只能来自本轮明确指定的练习记录 ID，或历史中已经展示且本轮明确选中的练习记录；不要把题号、题集 ID 或列表序号当记录 ID，不要编造。当前练习追问未指定记录时为 null，由服务端沿用上下文。
                25. 本轮明确改问资料、独立知识问题或创建新任务时，不要恢复历史练习意图；practiceList=false、practiceSessionId=null。

                输出 JSON schema：
                {
                  "interactionMode": "UNKNOWN",
                  "unsupportedFeature": null,
                  "requestedTaskTypes": [],
                  "materialQuery": null,
                  "materialBrowse": false,
                  "embeddingReadyOnly": false,
                  "taskList": false,
                  "taskTypeFilter": null,
                  "taskStatusFilter": null,
                  "questionSetList": false,
                  "questionSetKeyword": null,
                  "questionSetStatus": null,
                  "questionSetDifficultyLevel": null,
                  "practiceSessionId": null,
                  "practiceList": false,
                  "practicePage": null,
                  "chapterBrowse": false,
                  "chapterKeyword": null,
                  "studyQuery": null,
                  "questionCount": null,
                  "singleCount": null,
                  "multipleCount": null,
                  "knowledgePoints": null,
                  "judgeCount": null,
                  "shortAnswerCount": null,
                  "difficultyLevel": null,
                  "exclusiveQuestionType": null,
                  "defaultChoice": false,
                  "questionConfigReply": false,
                  "contextChallenge": false,
                  "materialDisambiguation": false
                }
                """;
    }

    /**
     * 构造用户提示词。
     */
    private String buildUserPrompt(String userMessage) {
        return "用户消息：\n" + userMessage.trim();
    }

    /**
     * 解析模型返回的 JSON。
     */
    private AssistantStructuredIntent parseResponse(String content) {
        if (!StringUtils.hasText(content)) {
            return AssistantStructuredIntent.empty();
        }
        try {
            JsonNode root = objectMapper.readTree(extractJson(content));
            return AssistantStructuredIntent.builder()
                    .interactionMode(normalizeUpper(readNullableText(root, "interactionMode")))
                    .unsupportedFeature(readNullableText(root, "unsupportedFeature"))
                    .requestedTaskTypes(readStringList(root, "requestedTaskTypes"))
                    .materialQuery(readNullableText(root, "materialQuery"))
                    .materialBrowse(readNullableBoolean(root, "materialBrowse"))
                    .embeddingReadyOnly(readNullableBoolean(root, "embeddingReadyOnly"))
                    .taskList(readNullableBoolean(root, "taskList"))
                    .taskTypeFilter(normalizeUpper(readNullableText(root, "taskTypeFilter")))
                    .taskStatusFilter(normalizeUpper(readNullableText(root, "taskStatusFilter")))
                    .questionSetList(readNullableBoolean(root, "questionSetList"))
                    .questionSetKeyword(readNullableText(root, "questionSetKeyword"))
                    .questionSetStatus(normalizeUpper(readNullableText(root, "questionSetStatus")))
                    .questionSetDifficultyLevel(readNullableInt(root, "questionSetDifficultyLevel"))
                    .practiceSessionId(readPracticeId(root, "practiceSessionId"))
                    .practiceList(readNullableBoolean(root, "practiceList"))
                    .practicePage(readPracticePage(root))
                    .chapterBrowse(readNullableBoolean(root, "chapterBrowse"))
                    .chapterKeyword(readNullableText(root, "chapterKeyword"))
                    .studyQuery(readNullableText(root, "studyQuery"))
                    .questionCount(readNullableInt(root, "questionCount"))
                    .singleCount(readNullableInt(root, "singleCount"))
                    .multipleCount(readNullableInt(root, "multipleCount"))
                    .knowledgePoints(readKnowledgePoints(root))
                    .judgeCount(readNullableInt(root, "judgeCount"))
                    .shortAnswerCount(readNullableInt(root, "shortAnswerCount"))
                    .difficultyLevel(readNullableInt(root, "difficultyLevel"))
                    .exclusiveQuestionType(normalizeUpper(readNullableText(root, "exclusiveQuestionType")))
                    .defaultChoice(readNullableBoolean(root, "defaultChoice"))
                    .questionConfigReply(readNullableBoolean(root, "questionConfigReply"))
                    .contextChallenge(readNullableBoolean(root, "contextChallenge"))
                    .materialDisambiguation(readNullableBoolean(root, "materialDisambiguation"))
                    .build();
        } catch (Exception ignored) {
            return AssistantStructuredIntent.empty();
        }
    }

    /**
     * 从模型输出中提取 JSON 对象。
     */
    private String extractJson(String content) {
        String trimmed = content.trim();
        if (trimmed.startsWith("```")) {
            trimmed = trimmed.replaceFirst("^```[a-zA-Z]*", "").trim();
            trimmed = trimmed.replaceFirst("```$", "").trim();
        }
        int start = trimmed.indexOf('{');
        int end = trimmed.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return trimmed.substring(start, end + 1);
        }
        return trimmed;
    }

    /**
     * 读取字符串数组字段。
     */
    private List<String> readStringList(JsonNode root, String fieldName) {
        JsonNode node = root == null ? null : root.get(fieldName);
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (JsonNode item : node) {
            if (item != null && item.isTextual() && StringUtils.hasText(item.asText())) {
                values.add(item.asText().trim().toUpperCase());
            }
        }
        return values;
    }

    private List<String> readKnowledgePoints(JsonNode root) {
        JsonNode node = root == null ? null : root.get("knowledgePoints");
        if (node == null || node.isNull()) return null;
        if (!node.isArray()) return List.of("");
        List<String> values = new ArrayList<>();
        for (JsonNode item : node) {
            // 交给出题请求校验无效项，不能丢掉无效项后悄悄扩大出题范围。
            values.add(item != null && item.isTextual() ? item.asText() : "");
        }
        return values;
    }

    /**
     * 读取可空字符串字段。
     */
    private String readNullableText(JsonNode root, String fieldName) {
        JsonNode node = root == null ? null : root.get(fieldName);
        if (node == null || node.isNull() || !StringUtils.hasText(node.asText())) {
            return null;
        }
        return node.asText().trim();
    }

    private Long readPracticeId(JsonNode root, String name) {
        JsonNode value = root == null ? null : root.get(name);
        return value == null || value.isNull() ? null : AssistantToolSupport.readPracticeId(value.asText());
    }

    private Integer readPracticePage(JsonNode root) {
        Long page = readPracticeId(root, "practicePage");
        return page == null ? null : page <= 100000 ? page.intValue() : 0;
    }

    /**
     * 读取可空布尔字段。
     */
    private Boolean readNullableBoolean(JsonNode root, String fieldName) {
        JsonNode node = root == null ? null : root.get(fieldName);
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        if (node.isTextual()) {
            String text = node.asText().trim();
            if ("true".equalsIgnoreCase(text)) {
                return Boolean.TRUE;
            }
            if ("false".equalsIgnoreCase(text)) {
                return Boolean.FALSE;
            }
        }
        return null;
    }

    /**
     * 读取可空整数字段。
     */
    private Integer readNullableInt(JsonNode root, String fieldName) {
        JsonNode node = root == null ? null : root.get(fieldName);
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isInt() || node.isLong()) {
            return node.intValue();
        }
        if (node.isTextual() && StringUtils.hasText(node.asText())) {
            try {
                return Integer.parseInt(node.asText().trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    /**
     * 将字符串转成大写。
     */
    private String normalizeUpper(String value) {
        return StringUtils.hasText(value) ? value.trim().toUpperCase() : null;
    }
}
