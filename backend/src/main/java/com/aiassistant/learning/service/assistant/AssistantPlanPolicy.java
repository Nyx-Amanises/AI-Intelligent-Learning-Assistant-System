package com.aiassistant.learning.service.assistant;

import com.aiassistant.learning.entity.AssistantSession;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.util.StringUtils;

/** 模型只能提议操作。执行前在这里校验计划、待办决策与参数，任何阶段都必须遵守资料范围。 */
final class AssistantPlanPolicy {
    static final List<String> STRATEGIES = List.of("DIRECT_REPLY", "USE_MODEL", "ASK_CLARIFICATION",
            "EXECUTE_TOOLS", "UNSUPPORTED");
    static final List<String> DECISIONS = List.of("CONTINUE", "CANCEL", "INTERRUPT", "CLARIFY");
    private static final List<String> COUNTS = List.of("singleCount", "multipleCount", "judgeCount", "shortAnswerCount");
    private static final List<String> TYPES = List.of("SINGLE", "MULTIPLE", "JUDGE", "SHORT_ANSWER");
    private static final String SUMMARY = "task.submit_summary";
    private static final String QUESTIONS = "task.submit_question_generate";
    private static final Set<String> SUMMARY_EDITS = Set.of("summaryType", "saveAsNote", "temperature", "modelName");
    private static final Set<String> QUESTION_EDITS = Set.of("questionCount", "singleCount", "multipleCount",
            "judgeCount", "shortAnswerCount", "difficultyLevel", "knowledgePoints", "exclusiveQuestionType", "modelName");
    private static final Set<String> MATERIAL_SLOTS = Set.of("materialId", "materialQuery", "selectedMaterialId",
            "materialTitle", "material", "目标资料", "资料", "资料名称", "资料标题", "资料ID", "书名");
    private static final Set<String> DISTRIBUTION_SLOTS = Set.of("questionType", "questionTypes", "questionDistribution",
            "题型", "题型分布", "题型配置", "题型比例");

    private AssistantPlanPolicy() {}

    static AssistantToolPlan clarify(String reason, String question) {
        return AssistantToolPlan.builder().planned(true).semantic(true).interactionMode("CHAT")
                .pendingDecision("CLARIFY").replyStrategy("ASK_CLARIFICATION")
                .validationReason(reason).clarificationPrompt(question).build();
    }

    static AssistantToolPlan reject(AssistantToolPlan source, String reason, String question) {
        var result = clarify(reason, question);
        result.setExcludeMaterials(source.getExcludeMaterials());
        Double confidence = source.getConfidence();
        if (confidence != null && confidence >= 0 && confidence <= 1) result.setConfidence(confidence);
        return result;
    }

    static AssistantToolPlan validate(AssistantToolPlan plan, AssistantSession session, JsonNode pending) {
        if (!plan.hasUsablePlan()) return AssistantToolPlan.empty();
        String strategy = plan.getReplyStrategy();
        if ("FALLBACK".equals(strategy)) return AssistantToolPlan.empty();
        if ("UNSUPPORTED".equals(plan.getInteractionMode()) || "UNSUPPORTED".equals(strategy)) {
            return AssistantToolPlan.builder().planned(true).semantic(true).replyStrategy("UNSUPPORTED")
                    .interactionMode("UNSUPPORTED").unsupportedFeature(plan.getUnsupportedFeature()).build();
        }
        if (strategy == null || !STRATEGIES.contains(strategy))
            return reject(plan, "INVALID_STRATEGY", "请说明这次需要解答问题、查询信息，还是创建任务。");
        try {
            AssistantInteractionMode.valueOf(plan.getInteractionMode());
        } catch (IllegalArgumentException | NullPointerException invalid) {
            return reject(plan, "INVALID_MODE", "请说明这次需要处理的目标和操作。");
        }
        boolean asking = "ASK_CLARIFICATION".equals(strategy);
        Double confidence = plan.getConfidence();
        if (confidence != null && (!Double.isFinite(confidence) || confidence < 0 || confidence > 1))
            return reject(plan, "INVALID_CONFIDENCE", "请确认本次要处理的目标和操作。");
        if (!asking && confidence != null && confidence < 0.65)
            return reject(plan, "LOW_CONFIDENCE", "我还不确定你的意思，请说明要处理的目标或要修改的设置。");

        String action = session == null ? null : session.getPendingActionType();
        if (!StringUtils.hasText(action)) {
            plan.setPendingDecision(null);
        } else if (asking) {
            plan.setPendingDecision("CLARIFY");
        } else {
            if (plan.getPendingDecision() == null && canResumeEdit(plan, action, pending)) {
                plan.setPendingDecision("CONTINUE");
            }
            if (plan.getPendingDecision() == null || !DECISIONS.contains(plan.getPendingDecision()))
                return reject(plan, "INVALID_PENDING_DECISION", "要继续修改上一项配置，还是开始新的请求？");
            if ("CLARIFY".equals(plan.getPendingDecision()))
                return reject(plan, "PENDING_CLARIFICATION", "请确认要继续调整上一项配置，还是切换到新的请求。");
        }
        boolean continuing = "CONTINUE".equals(plan.getPendingDecision());
        boolean selecting = "MATERIAL_SELECTION".equals(action);
        Long selected = plan.getSelectedMaterialId();
        JsonNode candidate = null;
        if (selected != null) {
            if (selected < 1 || group(session))
                return reject(plan, "INVALID_MATERIAL_ID", "请从当前可用的资料中选择一份。");
            if (selecting) {
                candidate = findCandidate(pending, selected);
                if (!continuing || candidate == null || Boolean.TRUE.equals(plan.getExcludeMaterials()))
                    return reject(plan, "INVALID_CANDIDATE", "请从当前候选资料中重新选择一份。");
            } else if (selected.equals(AssistantToolSupport.resolveMaterialId(session))
                    && (!StringUtils.hasText(action) || selected.equals(pendingMaterialId(pending)))) {
                // 模型复述了已绑定的同一份资料，不是一次新的选书。
                plan.setSelectedMaterialId(null);
            } else {
                return reject(plan, "MATERIAL_MISMATCH", "要继续使用当前资料，还是换一份资料？请确认资料名称。");
            }
        }
        if ("DIRECT_REPLY".equals(strategy) && !StringUtils.hasText(plan.getDirectReply()))
            return reject(plan, "EMPTY_REPLY", "请补充一下你想了解的问题。");
        boolean execute = "EXECUTE_TOOLS".equals(strategy);
        boolean cancel = "CANCEL".equals(plan.getPendingDecision());
        if ((execute && plan.getToolCalls().isEmpty() && !continuing && !cancel)
                || ((!execute || cancel) && !plan.getToolCalls().isEmpty()))
            return reject(plan, "TOOL_STRATEGY_MISMATCH", "请确认要查询信息、调整配置，还是开始新的任务。");
        return validateTools(plan, session, pending, candidate);
    }

    private static AssistantToolPlan validateTools(AssistantToolPlan plan, AssistantSession session, JsonNode pending,
            JsonNode candidate) {
        boolean continuing = "CONTINUE".equals(plan.getPendingDecision());
        boolean selecting = session != null && "MATERIAL_SELECTION".equals(session.getPendingActionType());
        Set<String> tasks = new HashSet<>();
        Set<String> materials = new HashSet<>();
        int writes = 0;
        boolean canLocateMaterial = false;
        for (var call : plan.getToolCalls()) {
            String name = call.getToolName();
            Map<String, Object> args = call.getArguments();
            if ("material.search".equals(name) || "material.chapter_outline".equals(name) || name.startsWith("task.submit_")) {
                boolean lookup = "material.search".equals(name);
                Object query = args.get(lookup ? "queryText" : "materialQuery");
                if (query != null && (!(query instanceof String text) || text.isBlank()))
                    return reject(plan, "INVALID_MATERIAL_QUERY", "请提供资料标题或关键词。");
                if (query != null) materials.add(query.toString().trim());
                // 创建任务时工作流会直接检索 materialQuery，无须模型另列检索工具。
                if (query != null && (lookup || name.startsWith("task.submit_"))) canLocateMaterial = true;
            }
            if (name.startsWith("task.submit_")) {
                if (!tasks.add(name)) return reject(plan, "DUPLICATE_TASK", "同一类任务有多组设置，请先选一组。");
                if (!validTask(name, args, continuing))
                    return reject(plan, "INVALID_TASK_ARGUMENTS", SUMMARY.equals(name)
                            ? "请核对总结类型、是否保存笔记和模型设置。温度范围是 0 到 2。"
                            : "请核对题量、题型分配、知识点和难度。每次最多 50 道题，难度为 1 到 5。");
                if (continuing && !matchesPendingTask(pending, name))
                    return reject(plan, "PENDING_TASK_MISMATCH", "当前任务没有这项配置，请确认要修改哪个任务。");
            } else if (!AssistantReActLoop.isReadOnlyToolCall(name, args)) {
                if (!validWrite(name, args)) return reject(plan, "INVALID_WRITE", "请确认要保存、打卡或收藏的具体内容。");
                writes++;
            }
        }
        if (candidate != null) {
            // 选书时允许模型附带同一候选的完整标题，但不能按另一个书名继续。
            String title = candidate.path("title").asText("");
            if (materials.stream().anyMatch(query -> !sameTitle(title, query)))
                return reject(plan, "CONFLICTING_MATERIALS", "所选资料和书名不一致，请重新选择一份。");
            plan.setInteractionMode("MATERIAL_SELECTION");
        } else if (materials.size() > 1 && !tasks.isEmpty()) {
            return reject(plan, "CONFLICTING_MATERIALS", "检测到不同的资料目标，请指定一份要使用的资料。");
        }
        if (continuing && !tasks.isEmpty() && Boolean.TRUE.equals(plan.getExcludeMaterials()))
            return reject(plan, "MATERIALS_EXCLUDED", "当前任务需要使用资料。请确认是否继续修改这份资料的任务。");
        if (continuing && !selecting && !tasks.isEmpty()) {
            Long current = AssistantToolSupport.resolveMaterialId(session);
            Long target = pendingMaterialId(pending);
            if (group(session) || target == null || target < 1 || (current != null && !current.equals(target)))
                return reject(plan, "MATERIAL_MISMATCH", "当前资料与待办资料不一致，请确认要修改哪份资料的任务。");
        }
        if (writes > 1 || (writes > 0 && !tasks.isEmpty()))
            return reject(plan, "CONFLICTING_WRITES", "这些操作需要分别确认，请先指定一项操作。");
        boolean independentRead = Boolean.TRUE.equals(plan.getExcludeMaterials()) && writes == 0 && tasks.isEmpty()
                && plan.getToolCalls().stream().anyMatch(c -> !materialTool(c.getToolName()));
        if (continuing && !independentRead && (writes > 0 || plan.getToolCalls().stream().anyMatch(c ->
                !c.getToolName().startsWith("task.submit_") && !"material.search".equals(c.getToolName()))))
            return reject(plan, "CONFLICTING_PENDING_TOOLS", "请确认是继续调整上一项配置，还是切换到新的请求？");
        if (!tasks.isEmpty() && !continuing) {
            if ("TASK_CONFIG_REPLY".equals(plan.getInteractionMode()))
                return reject(plan, "NO_PENDING_TASK", "没有可以直接修改的任务，请说明要新建什么任务。");
            plan.setInteractionMode("TASK_CREATE");
        }
        if ("TASK_CREATE".equals(plan.getInteractionMode()) && tasks.isEmpty() && !continuing
                && !"CANCEL".equals(plan.getPendingDecision()) && !"ASK_CLARIFICATION".equals(plan.getReplyStrategy()))
            return reject(plan, "MISSING_TASK_TOOL", "要生成总结、出题，还是两项都要？");
        if ("EXECUTE_TOOLS".equals(plan.getReplyStrategy()) && !plan.getMissingSlots().isEmpty()
                && !group(session) && !Boolean.TRUE.equals(plan.getExcludeMaterials())) {
            Long bound = AssistantToolSupport.resolveMaterialId(session);
            // 续改的资料已在上方核对过，当前页面未绑定资料时仍可使用待办快照。
            boolean target = canLocateMaterial || candidate != null || (!selecting && bound != null && bound > 0)
                    || (continuing && !selecting && !tasks.isEmpty());
            plan.setMissingSlots(plan.getMissingSlots().stream().filter(slot ->
                    !(target && materialSlot(slot)) && !(tasks.contains(QUESTIONS) && DISTRIBUTION_SLOTS.contains(slot))).toList());
        }
        plan.setSemantic(true);
        return plan;
    }

    private static boolean materialSlot(String slot) {
        return MATERIAL_SLOTS.contains(slot) || slot.matches("(目标资料|资料名称|资料标题)[（(][^）)]*(检索结果|搜索结果|候选)[^）)]*[）)]");
    }

    private static Long pendingMaterialId(JsonNode pending) {
        return pending == null ? null : AssistantToolSupport.readPracticeId(pending.path("materialId").asText());
    }

    static boolean sameTitle(String title, String query) {
        if (!StringUtils.hasText(title) || !StringUtils.hasText(query)) return false;
        String punctuation = "[\\s\\p{Z}《》“”\"]+";
        String normalized = title.replaceAll(punctuation, "");
        return !normalized.isEmpty() && normalized.equalsIgnoreCase(query.replaceAll(punctuation, ""));
    }

    private static JsonNode findCandidate(JsonNode pending, Long selected) {
        if (pending == null || !pending.path("materialCandidates").isArray()) return null;
        for (JsonNode candidate : pending.path("materialCandidates")) {
            if (selected.equals(AssistantToolSupport.readPracticeId(candidate.path("id").asText()))) return candidate;
        }
        return null;
    }

    private static boolean matchesPendingTask(JsonNode pending, String name) {
        if (pending == null || !pending.path("tasks").isArray()) return false;
        String type = SUMMARY.equals(name) ? "SUMMARY" : "QUESTION_GENERATE";
        for (JsonNode task : pending.path("tasks")) {
            if (type.equals(task.path("taskType").asText())) return true;
        }
        return false;
    }

    /** 仅恢复遗漏的续办标记。没有明确改动、任务不匹配或包含其他操作时不推断。 */
    private static boolean canResumeEdit(AssistantToolPlan plan, String action, JsonNode pending) {
        if (!("ACTION_CONFIRMATION".equals(action) || "QUESTION_CONFIG".equals(action))
                || !"TASK_CONFIG_REPLY".equals(plan.getInteractionMode()) || !"EXECUTE_TOOLS".equals(plan.getReplyStrategy())
                || plan.getToolCalls().isEmpty() || pending == null || Boolean.TRUE.equals(plan.getExcludeMaterials())
                || ("ACTION_CONFIRMATION".equals(action) && !StringUtils.hasText(pending.path("actionId").asText()))) return false;
        for (var call : plan.getToolCalls()) {
            String name = call.getToolName();
            if ((!SUMMARY.equals(name) && !QUESTIONS.equals(name)) || !matchesPendingTask(pending, name)) return false;
            var args = call.getArguments();
            var fields = SUMMARY.equals(name) ? SUMMARY_EDITS : QUESTION_EDITS;
            if (fields.stream().noneMatch(key -> args.get(key) != null)
                    && !(QUESTIONS.equals(name) && Boolean.TRUE.equals(args.get("defaultChoice")))) return false;
        }
        return true;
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
        if (!SUMMARY.equals(name) && !QUESTIONS.equals(name)) return false;
        Set<String> fields = SUMMARY.equals(name) ? SUMMARY_EDITS : QUESTION_EDITS;
        for (String key : args.keySet()) {
            if (args.get(key) == null || "materialQuery".equals(key) || fields.contains(key)) continue;
            if (QUESTIONS.equals(name) && ("wrongPointCount".equals(key) || "defaultChoice".equals(key))) continue;
            return false;
        }
        if (args.get("modelName") != null && (!(args.get("modelName") instanceof String model)
                || !model.matches("[A-Za-z0-9][A-Za-z0-9._:/-]{0,99}"))) return false;
        if (SUMMARY.equals(name)) {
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
