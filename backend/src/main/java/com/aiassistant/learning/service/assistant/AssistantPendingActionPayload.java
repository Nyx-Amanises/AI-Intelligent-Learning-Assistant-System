package com.aiassistant.learning.service.assistant;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 会话中等待用户确认的动作参数。
 *
 * <p>例如同名资料需要用户选择、出题配置需要用户补充时，会把待办信息暂存在会话里。</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AssistantPendingActionPayload {

    /** 服务端持久化的固定动作预览标识。 */
    private String actionId;

    /** 追问用户的提示文本。 */
    private String promptText;

    /** 资料查询关键词。 */
    private String materialQuery;

    /** 已确定的资料 ID。 */
    private Long materialId;

    /** 创建确认卡时由服务端核实的标题，供后续修改时区分原资料和新资料。 */
    private String materialTitle;

    /** 用户确认后要继续执行的动作类型。 */
    private String followUpActionType;

    /** 用户确认后要继续使用的消息。 */
    private String followUpUserMessage;

    /** 已结合会话历史补全的学习问题；资料确认后继续使用，原始消息另行保留。 */
    private String studyQuery;

    /** 章节关键词。 */
    private String chapterKeyword;

    /** 候选资料列表。 */
    @Builder.Default
    private List<AssistantMaterialCandidate> materialCandidates = new ArrayList<>();

    /** 待提交的任务列表。 */
    @Builder.Default
    private List<AssistantPlannedTask> tasks = new ArrayList<>();

    /** 规划、按编号选择和按序号选择必须看到同一组候选，避免反序列化别名时覆盖冲突的编号。 */
    static ObjectNode readSnapshot(ObjectMapper mapper, String json) throws JsonProcessingException {
        if (!(mapper.readTree(json) instanceof ObjectNode snapshot)) return null;
        JsonNode candidates = snapshot.get("materialCandidates");
        if (candidates == null || !candidates.isArray()) return snapshot;
        var normalized = snapshot.putArray("materialCandidates");
        for (JsonNode candidate : candidates) {
            // 无效项保留空位，不能把“第二份”前移成“第一份”。
            ObjectNode item = normalized.addObject();
            if (!(candidate instanceof ObjectNode source)) continue;
            Long id = AssistantToolSupport.readPracticeId(candidate.path("id").asText(null));
            Long alias = AssistantToolSupport.readPracticeId(candidate.path("materialId").asText(null));
            if (id == null) id = alias;
            if (id == null || id <= 0 || (alias != null && !id.equals(alias))) continue;
            item.setAll(source);
            item.remove("materialId");
            item.put("id", id);
        }
        return snapshot;
    }

    /** 规划时只需知道当前选择与可修改配置，两个规划入口共用同一份精简上下文。 */
    static String planningContext(ObjectMapper mapper, JsonNode source) {
        if (source == null || !source.isObject()) return "{}";
        ObjectNode context = mapper.createObjectNode();
        copyFields(source, context, List.of("materialId", "materialQuery", "followUpActionType", "studyQuery", "chapterKeyword"));
        var candidates = context.putArray("materialCandidates");
        for (JsonNode candidate : source.path("materialCandidates")) {
            copyFields(candidate, candidates.addObject(), List.of("id", "title"));
        }
        var tasks = context.putArray("tasks");
        for (JsonNode task : source.path("tasks")) {
            copyFields(task, tasks.addObject(), List.of("taskType", "modelName", "summaryType", "temperature",
                    "saveAsNote", "questionCount", "singleCount", "multipleCount", "judgeCount", "shortAnswerCount",
                    "difficultyLevel", "knowledgePoints", "requiresQuestionTypeConfirmation", "resourceId", "resourceTitle"));
        }
        return AssistantToolSupport.abbreviate(context.toString(), 3500);
    }

    private static void copyFields(JsonNode source, ObjectNode target, List<String> keys) {
        for (String key : keys) {
            if (source.hasNonNull(key)) target.set(key, source.get(key));
        }
    }
}
