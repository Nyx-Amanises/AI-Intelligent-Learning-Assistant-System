package com.aiassistant.learning.service.assistant.tool;

import com.aiassistant.learning.dto.plan.StudyPlanTaskStatusRequest;
import com.aiassistant.learning.service.StudyPlanService;
import com.aiassistant.learning.service.assistant.AbstractAssistantTool;
import com.aiassistant.learning.service.assistant.AssistantStructuredIntent;
import com.aiassistant.learning.vo.plan.StudyPlanSummaryVO;
import com.aiassistant.learning.vo.plan.StudyPlanTaskVO;
import com.aiassistant.learning.vo.plan.StudyPlanTodayOverviewVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 学习计划工具：查看当前活跃学习计划与今日任务列表，并支持把指定计划任务标记为已完成/待完成。
 */
@Component
public class StudyPlanTool extends AbstractAssistantTool {

    public static final String TOOL_NAME = "study_plan.manage";

    private final StudyPlanService studyPlanService;

    public StudyPlanTool(StudyPlanService studyPlanService, ObjectMapper objectMapper) {
        super(objectMapper);
        this.studyPlanService = studyPlanService;
    }

    @Override
    public String name() {
        return TOOL_NAME;
    }

    @Override
    public boolean supports(ToolContext context) {
        return context != null && context.userId() != null;
    }

    @Override
    public ToolExecutionResult execute(ToolContext context) {
        LocalDateTime startedAt = LocalDateTime.now();
        AssistantStructuredIntent intent = context.structuredIntent();
        String action = intent != null && StringUtils.hasText(intent.getStudyPlanAction())
                ? intent.getStudyPlanAction().trim().toUpperCase()
                : "OVERVIEW";
        Long taskId = intent == null ? null : intent.getStudyPlanTaskId();

        Map<String, Object> args = new LinkedHashMap<>();
        args.put("action", action);
        if (taskId != null) {
            args.put("taskId", taskId);
        }

        try {
            if (("COMPLETE_TASK".equals(action) || "REOPEN_TASK".equals(action)) && taskId != null && taskId > 0) {
                StudyPlanTaskStatusRequest req = new StudyPlanTaskStatusRequest();
                req.setStatus("COMPLETE_TASK".equals(action) ? "COMPLETED" : "PENDING");
                StudyPlanTaskVO updated = studyPlanService.updateTaskStatus(context.userId(), taskId, req);
                StudyPlanTodayOverviewVO overview = studyPlanService.getTodayOverview(context.userId(), null, null);
                Map<String, Object> result = buildOverviewPayload(overview, action);
                result.put("updatedTaskId", updated.getId());
                result.put("updatedTaskStatus", updated.getStatus());
                String summary = "已将学习计划任务 #" + updated.getId() + "「" + updated.getTitle() + "」状态更新为 "
                        + ("COMPLETED".equals(updated.getStatus()) ? "已完成" : "待完成") + "。";
                return success(name(), args, result, summary, startedAt);
            }

            StudyPlanTodayOverviewVO overview = studyPlanService.getTodayOverview(context.userId(), null, null);
            Map<String, Object> result = buildOverviewPayload(overview, "OVERVIEW");
            StringBuilder summary = new StringBuilder();
            if (overview == null || overview.getActivePlan() == null) {
                summary.append("当前还没有进行中的学习计划。你可以前往「学习计划」页面按目标日期和资料一键生成个性化备考计划。");
            } else {
                StudyPlanSummaryVO plan = overview.getActivePlan();
                summary.append("当前活跃计划：《").append(plan.getTitle()).append("》，距目标日还有 ")
                        .append(plan.getDaysRemaining() == null ? 0 : plan.getDaysRemaining()).append(" 天，今日任务进度 ")
                        .append(overview.getTodayCompletedTasks() == null ? 0 : overview.getTodayCompletedTasks())
                        .append("/").append(overview.getTodayTotalTasks() == null ? 0 : overview.getTodayTotalTasks()).append("：\n");
                if (overview.getTodayTasks() != null) {
                    for (StudyPlanTaskVO task : overview.getTodayTasks()) {
                        summary.append("- 任务 #").append(task.getId())
                                .append(" [").append("COMPLETED".equals(task.getStatus()) ? "已完成" : "待完成").append("] ")
                                .append(task.getTitle());
                        if (task.getEstimatedMinutes() != null) {
                            summary.append("（约 ").append(task.getEstimatedMinutes()).append(" 分钟）");
                        }
                        summary.append('\n');
                    }
                }
            }
            return success(name(), args, result, summary.toString().trim(), startedAt);
        } catch (Exception exception) {
            return failure(name(), args, "查询或更新学习计划失败：" + exception.getMessage(), startedAt);
        }
    }

    private Map<String, Object> buildOverviewPayload(StudyPlanTodayOverviewVO overview, String action) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("action", action);
        if (overview == null || overview.getActivePlan() == null) {
            result.put("hasActivePlan", false);
            result.put("todayTasks", List.of());
            return result;
        }
        StudyPlanSummaryVO plan = overview.getActivePlan();
        result.put("hasActivePlan", true);
        Map<String, Object> planRow = new LinkedHashMap<>();
        planRow.put("id", plan.getId());
        planRow.put("title", plan.getTitle());
        planRow.put("daysRemaining", plan.getDaysRemaining());
        planRow.put("progressPercent", plan.getProgressPercent());
        planRow.put("targetExamDate", plan.getTargetExamDate() == null ? null : plan.getTargetExamDate().toString());
        result.put("activePlan", planRow);
        result.put("todayTotalTasks", overview.getTodayTotalTasks());
        result.put("todayCompletedTasks", overview.getTodayCompletedTasks());
        result.put("streakDays", overview.getStreakDays());

        List<Map<String, Object>> tasks = new ArrayList<>();
        if (overview.getTodayTasks() != null) {
            for (StudyPlanTaskVO task : overview.getTodayTasks()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", task.getId());
                row.put("title", task.getTitle());
                row.put("taskType", task.getTaskType());
                row.put("status", task.getStatus());
                row.put("estimatedMinutes", task.getEstimatedMinutes());
                row.put("knowledgePoint", task.getKnowledgePoint());
                row.put("targetRoute", task.getTargetRoute());
                tasks.add(row);
            }
        }
        result.put("todayTasks", tasks);
        return result;
    }
}
