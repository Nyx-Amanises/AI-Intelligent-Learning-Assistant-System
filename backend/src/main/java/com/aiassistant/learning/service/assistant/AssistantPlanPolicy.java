package com.aiassistant.learning.service.assistant;

import com.aiassistant.learning.entity.AssistantSession;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.util.StringUtils;

/** 模型只能提议操作。执行前在这里校验计划、待办决策与参数，任何阶段都必须遵守资料范围。 */
final class AssistantPlanPolicy {
    private static final Set<String> STRATEGIES = Set.of("DIRECT_REPLY", "USE_MODEL", "ASK_CLARIFICATION",
            "EXECUTE_TOOLS", "UNSUPPORTED");
    private static final Set<String> DECISIONS = Set.of("CONTINUE", "CANCEL", "INTERRUPT", "CLARIFY");
    private static final List<String> COUNTS = List.of("singleCount", "multipleCount", "judgeCount", "shortAnswerCount");
    private static final List<String> TYPES = List.of("SINGLE", "MULTIPLE", "JUDGE", "SHORT_ANSWER");
    private static final String UNCERTAIN = "我还不能确定这次要执行哪项操作，请补充一下目标或需要修改的参数。";

    private AssistantPlanPolicy() {}

    static AssistantToolPlan clarify(String question) {
        return AssistantToolPlan.builder().planned(true).semantic(true).interactionMode("CHAT")
                .pendingDecision("CLARIFY").replyStrategy("ASK_CLARIFICATION").clarificationPrompt(question).build();
    }

    static AssistantToolPlan validate(AssistantToolPlan plan, AssistantSession session) {
        if (!plan.hasUsablePlan()) return AssistantToolPlan.empty();
        String strategy = plan.getReplyStrategy();
        if ("FALLBACK".equals(strategy)) return AssistantToolPlan.empty();
        if (strategy == null || !STRATEGIES.contains(strategy)) return clarify(UNCERTAIN);
        if ("UNSUPPORTED".equals(plan.getInteractionMode()) || "UNSUPPORTED".equals(strategy)) {
            return AssistantToolPlan.builder().planned(true).semantic(true).replyStrategy("UNSUPPORTED")
                    .interactionMode("UNSUPPORTED").unsupportedFeature(plan.getUnsupportedFeature()).build();
        }
        try {
            AssistantInteractionMode.valueOf(plan.getInteractionMode());
        } catch (IllegalArgumentException | NullPointerException invalid) {
            return clarify(UNCERTAIN);
        }
        Double confidence = plan.getConfidence();
        if (confidence != null && (!Double.isFinite(confidence) || confidence < 0.65 || confidence > 1)
                && !"ASK_CLARIFICATION".equals(strategy)) return clarify(UNCERTAIN);
        if (session != null && session.getPendingActionType() != null) {
            String pending = plan.getPendingDecision();
            if ("ASK_CLARIFICATION".equals(strategy)) plan.setPendingDecision("CLARIFY");
            else if (pending == null || !DECISIONS.contains(pending)) return clarify(UNCERTAIN);
            else if ("CLARIFY".equals(pending)) return clarify(UNCERTAIN);
        } else {
            plan.setPendingDecision(null);
        }
        boolean continuing = "CONTINUE".equals(plan.getPendingDecision());
        if (plan.getSelectedMaterialId() != null && (!continuing || plan.getSelectedMaterialId() < 1
                || !"MATERIAL_SELECTION".equals(session.getPendingActionType()))) return clarify(UNCERTAIN);
        if ("DIRECT_REPLY".equals(strategy) && !StringUtils.hasText(plan.getDirectReply())) return clarify(UNCERTAIN);
        if ("EXECUTE_TOOLS".equals(strategy) && plan.getToolCalls().isEmpty() && !continuing
                && !"CANCEL".equals(plan.getPendingDecision())) return clarify(UNCERTAIN);
        if (!"EXECUTE_TOOLS".equals(strategy) && !plan.getToolCalls().isEmpty()) return clarify(UNCERTAIN);
        Set<String> tasks = new HashSet<>();
        Set<String> materials = new HashSet<>();
        int writes = 0;
        for (var call : plan.getToolCalls()) {
            String name = call.getToolName();
            Map<String, Object> args = call.getArguments();
            if ("material.search".equals(name) && args.get("queryText") != null) materials.add(args.get("queryText").toString().trim());
            if ("material.chapter_outline".equals(name) && args.get("materialQuery") != null)
                materials.add(args.get("materialQuery").toString().trim());
            if (name.startsWith("task.submit_")) {
                if (!tasks.add(name) || !validTask(name, args, continuing)) return clarify("请核对题量、题型、难度或总结设置。每次最多 50 道题，难度为 1 到 5。");
                if (args.get("materialQuery") != null) materials.add(args.get("materialQuery").toString().trim());
            } else if (!AssistantReActLoop.isReadOnlyToolCall(name, args)) {
                if (!validWrite(name, args)) return clarify(UNCERTAIN);
                writes++;
            }
        }
        if (materials.size() > 1 && !tasks.isEmpty() || writes > 1 || (writes > 0 && !tasks.isEmpty()))
            return clarify("这些操作需要分别确认，请先指定一份资料或一项写入操作。");
        if (continuing && Boolean.TRUE.equals(plan.getExcludeMaterials()) && writes == 0 && tasks.isEmpty()
                && plan.getSelectedMaterialId() == null && plan.getToolCalls().stream().anyMatch(c -> !materialTool(c.getToolName()))) {
            plan.setPendingDecision("INTERRUPT");
            continuing = false;
        }
        if (continuing && (writes > 0 || plan.getToolCalls().stream().anyMatch(c ->
                !c.getToolName().startsWith("task.submit_") && !"material.search".equals(c.getToolName())))) {
            return clarify("请确认是继续调整上一项配置，还是切换到新的请求？");
        }
        if (!tasks.isEmpty() && !continuing) plan.setInteractionMode("TASK_CREATE");
        if ("TASK_CREATE".equals(plan.getInteractionMode()) && tasks.isEmpty() && !continuing
                && !"CANCEL".equals(plan.getPendingDecision()) && !"ASK_CLARIFICATION".equals(strategy))
            return clarify(UNCERTAIN);
        plan.setSemantic(true);
        return plan;
    }

    private static boolean validWrite(String name, Map<String, Object> args) {
        String action = String.valueOf(args.get("action"));
        return switch (name) {
            case "note.personal" -> "SAVE".equals(action);
            case "study_checkin.manage" -> "CHECKIN".equals(action);
            case "study_resource.action" -> Set.of("IMPORT", "BOOKMARK", "UNBOOKMARK").contains(action)
                    && (args.get("resourceId") == null || validResourceId(args.get("resourceId")));
            default -> false;
        };
    }

    private static boolean validResourceId(Object value) {
        Long id = AssistantToolSupport.readPracticeId(value);
        return id != null && id > 0;
    }

    private static boolean validTask(String name, Map<String, Object> args, boolean continuing) {
        if (args.get("modelName") != null && !args.get("modelName").toString().matches("[A-Za-z0-9][A-Za-z0-9._:/-]{0,99}")) return false;
        if ("task.submit_summary".equals(name)) {
            Object temp = args.get("temperature");
            return (args.get("summaryType") == null || Set.of("STANDARD", "OUTLINE", "EXAM").contains(args.get("summaryType")))
                    && (args.get("saveAsNote") == null || args.get("saveAsNote") instanceof Boolean)
                    && (temp == null || (temp instanceof Number n && n.doubleValue() >= 0 && n.doubleValue() <= 2));
        }
        Object points = args.get("knowledgePoints");
        if (points != null && (!(points instanceof List<?> list) || list.size() > 5 || args.get("wrongPointCount") != null
                || list.stream().anyMatch(p -> !(p instanceof String s) || s.isBlank() || s.length() > 80))) return false;
        if (!inRange(args, "difficultyLevel", 1, 5) || !inRange(args, "wrongPointCount", 1, 5)
                || !inRange(args, "questionCount", 1, AssistantTaskIntentParser.QUESTION_LIMIT)
                || (args.get("defaultChoice") != null && !(args.get("defaultChoice") instanceof Boolean))) return false;
        Object exclusive = args.get("exclusiveQuestionType");
        if (exclusive != null && !TYPES.contains(exclusive)) return false;
        int sum = 0;
        int specified = 0;
        for (String key : COUNTS) {
            if (args.get(key) == null) continue;
            if (!inRange(args, key, 0, AssistantTaskIntentParser.QUESTION_LIMIT)) return false;
            int count = Integer.parseInt(args.get(key).toString());
            if (exclusive != null && count > 0 && !TYPES.get(COUNTS.indexOf(key)).equals(exclusive)) return false;
            sum += count;
            specified++;
        }
        int total = args.get("questionCount") == null ? AssistantTaskIntentParser.QUESTION_LIMIT
                : Integer.parseInt(args.get("questionCount").toString());
        if (sum > total || (specified == 4 && sum == 0)
                || (!continuing && specified > 0 && sum == 0 && args.get("questionCount") == null)) return false;
        if (continuing && args.get("wrongPointCount") != null) return false;
        return args.get("questionCount") == null || (specified < 4 && exclusive == null) || specified == 0 || sum == total;
    }

    private static boolean inRange(Map<String, Object> args, String key, int min, int max) {
        if (args.get(key) == null) return true;
        String value = args.get(key).toString();
        return value.matches("[0-9]{1,3}") && Integer.parseInt(value) >= min && Integer.parseInt(value) <= max;
    }

    static boolean group(AssistantSession session) {
        return session != null && "MATERIALS".equals(session.getCurrentContextType());
    }

    static boolean materialTool(String name) {
        return name.startsWith("material.") || name.startsWith("study_resource.") || "rag.retrieve".equals(name);
    }

    static boolean allowed(String name, AssistantSession session, AssistantStructuredIntent intent) {
        if (!materialTool(name)) return true;
        if (intent != null && Boolean.TRUE.equals(intent.getExcludeMaterials())) return false;
        return !group(session) || "rag.retrieve".equals(name);
    }
}
