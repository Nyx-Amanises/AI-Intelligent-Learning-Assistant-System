package com.aiassistant.learning.service.assistant;

import com.aiassistant.learning.entity.AssistantSession;
import com.aiassistant.learning.service.AiChatService.ChatMessage;
import java.util.List;
import java.util.function.Consumer;

/**
 * 助手 Agent 编排器接口。
 *
 * <p>负责编排一轮助手回复：识别意图、调用工具、拼接提示词、决定是否调用大模型。</p>
 */
public interface AssistantAgentOrchestrator {

    /**
     * 预处理一轮对话，为流式回复准备系统提示词、用户提示词和工具结果。
     */
    AssistantPreparedResult prepare(Long userId, AssistantSession session, String userMessage, String modelName);

    /** 同一轮的规划与最终回复共用这份会话历史快照。 */
    AssistantPreparedResult prepare(Long userId, AssistantSession session, String userMessage, String modelName,
                                    List<ChatMessage> history);

    /**
     * 支持实时推送多步规划与工具执行状态事件的预处理入口。
     *
     * <p>默认回退到 5 参数版本，保持已有实现与测试桩完全兼容。</p>
     */
    default AssistantPreparedResult prepare(Long userId, AssistantSession session, String userMessage, String modelName,
                                            List<ChatMessage> history, Consumer<ToolStepEvent> stepListener) {
        return prepare(userId, session, userMessage, modelName, history);
    }

    /** 将工具名映射为面向用户的简短中文步骤名。 */
    static String toolDisplayLabel(String toolName) {
        if (toolName == null) return "执行工具";
        return switch (toolName) {
            case "rag.retrieve" -> "检索资料片段";
            case "material.list" -> "查询个人资料库";
            case "material.search" -> "搜索个人资料";
            case "material.select" -> "确认所选资料";
            case "action.confirm" -> "核对操作预览";
            case "task.submit_question_generate" -> "核对出题配置";
            case "task.submit_summary" -> "核对总结配置";
            case "material.detail" -> "读取资料详情";
            case "material.chapter_outline" -> "读取章节目录";
            case "study_resource.recommend" -> "搜索公共资源库";
            case "study_resource.action" -> "处理公共资源";
            case "note.personal" -> "检索或保存笔记";
            case "wrong_question.analyze" -> "分析错题本";
            case "study_checkin.manage" -> "查询或执行打卡";
            case "learning_analytics.overview" -> "汇总学习统计";
            case "practice.detail" -> "读取练习详情";
            case "practice.list" -> "查询练习记录";
            case "question_set.list" -> "查询题集列表";
            case "question_set.detail" -> "读取题集详情";
            case "task.list" -> "查询任务列表";
            case "task.get_status" -> "查询任务进度";
            case "app.navigate" -> "生成快捷入口";
            case "web.search" -> "联网搜索网页";
            case "ui.ask_clarification" -> "发起确认追问";
            case "plan" -> "分析问题与规划步骤";
            default -> "执行工具 " + toolName;
        };
    }

    /**
     * 非流式完整执行一轮对话并返回助手回复。
     */
    AssistantAgentResult respond(Long userId, AssistantSession session, String userMessage, String modelName);

    AssistantAgentResult respond(Long userId, AssistantSession session, String userMessage, String modelName,
                                 List<ChatMessage> history);

    /**
     * 从对话中沉淀长期记忆。
     */
    void captureConversationMemory(Long userId, AssistantSession session, String userMessage, String assistantReply);

    /**
     * 已完成工具准备但还没生成最终回复的中间结果。
     */
    record AssistantPreparedResult(
            /** 是否需要继续调用大模型生成最终回复。 */
            boolean useModel,
            /** 系统提示词。 */
            String systemPrompt,
            /** 用户提示词。 */
            String userPrompt,
            /** 不调用模型时的兜底回复。 */
            String fallbackReply,
            /** 推理过程 JSON。 */
            String reasoningJson,
            /** 工具计划 JSON。 */
            String toolPlanJson,
            /** 使用的模型名称。 */
            String modelName,
            /** 工具执行结果。 */
            List<AssistantTool.ToolExecutionResult> toolExecutions,
            /** 本轮使用的记忆。 */
            List<MemoryUsage> usedMemories,
            /** 按角色排序的会话历史与本轮提示词，供同步和流式调用共用。 */
            List<ChatMessage> messages
    ) {
        public AssistantPreparedResult {
            messages = List.copyOf(messages);
        }

        public AssistantPreparedResult(boolean useModel, String systemPrompt, String userPrompt, String fallbackReply,
                                       String reasoningJson, String toolPlanJson, String modelName,
                                       List<AssistantTool.ToolExecutionResult> toolExecutions, List<MemoryUsage> usedMemories) {
            this(useModel, systemPrompt, userPrompt, fallbackReply, reasoningJson, toolPlanJson, modelName,
                    toolExecutions, usedMemories, AssistantConversationMessages.withCurrent(List.of(), userPrompt));
        }
    }

    /**
     * 一轮非流式助手回复结果。
     */
    record AssistantAgentResult(
            /** 最终助手回复。 */
            String assistantReply,
            /** 推理过程 JSON。 */
            String reasoningJson,
            /** 工具计划 JSON。 */
            String toolPlanJson,
            /** 使用的模型名称。 */
            String modelName,
            /** 工具执行结果。 */
            List<AssistantTool.ToolExecutionResult> toolExecutions,
            /** 本轮使用的记忆。 */
            List<MemoryUsage> usedMemories
    ) {
    }

    /**
     * 本轮对话使用到的长期记忆。
     */
    record MemoryUsage(
            /** 记忆 ID。 */
            Long id,
            /** 记忆范围。 */
            String memoryScope,
            /** 记忆类型。 */
            String memoryType,
            /** 主题名称。 */
            String topicName,
            /** 记忆摘要。 */
            String summaryText
    ) {
    }

    /**
     * 面向前端实时展示的规划/工具执行步骤事件。
     */
    record ToolStepEvent(
            /** 步骤唯一 ID（同一工具开始与结束复用同一 stepId 便于原地更新状态）。 */
            String stepId,
            /** 工具名称或 "plan"。 */
            String toolName,
            /** 面向用户的步骤标题。 */
            String label,
            /** RUNNING / SUCCESS / EMPTY / FAILED / WAITING */
            String status,
            /** 简短结果摘要。 */
            String detail,
            /** 执行轮次（1=首轮规划工具，2=缺口补调工具）。 */
            int round
    ) {
    }
}
