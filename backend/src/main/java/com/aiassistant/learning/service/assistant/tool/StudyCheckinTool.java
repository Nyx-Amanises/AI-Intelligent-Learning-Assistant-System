package com.aiassistant.learning.service.assistant.tool;

import com.aiassistant.learning.dto.checkin.DailyCheckinRequest;
import com.aiassistant.learning.service.StudyCheckinService;
import com.aiassistant.learning.service.assistant.AbstractAssistantTool;
import com.aiassistant.learning.service.assistant.AssistantStructuredIntent;
import com.aiassistant.learning.service.assistant.AssistantToolSupport;
import com.aiassistant.learning.vo.checkin.DailyCheckinOverviewVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 每日学习打卡工具：支持查询打卡连续天数与记录，或直接帮用户完成今日学习打卡。
 */
@Component
public class StudyCheckinTool extends AbstractAssistantTool {

    public static final String TOOL_NAME = "study_checkin.manage";
    private static final List<String> SUBMIT_KEYWORDS = List.of(
            "帮我打卡", "今天打卡", "立即打卡", "去打卡", "打个卡", "打卡一下", "签到", "记录今日打卡", "完成打卡"
    );

    private final StudyCheckinService studyCheckinService;

    public StudyCheckinTool(StudyCheckinService studyCheckinService, ObjectMapper objectMapper) {
        super(objectMapper);
        this.studyCheckinService = studyCheckinService;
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
        String action = resolveAction(context);
        AssistantStructuredIntent intent = context.structuredIntent();
        String moodTag = intent != null && StringUtils.hasText(intent.getCheckinMoodTag())
                ? intent.getCheckinMoodTag().trim()
                : inferMoodTag(context.userMessage());
        String studyNote = intent != null && StringUtils.hasText(intent.getCheckinNote())
                ? intent.getCheckinNote().trim()
                : null;

        Map<String, Object> args = new LinkedHashMap<>();
        args.put("action", action);
        if (StringUtils.hasText(moodTag)) {
            args.put("moodTag", moodTag);
        }
        if (StringUtils.hasText(studyNote)) {
            args.put("studyNote", studyNote);
        }

        try {
            DailyCheckinOverviewVO overview;
            if ("CHECKIN".equals(action)) {
                DailyCheckinRequest req = new DailyCheckinRequest();
                req.setMoodTag(StringUtils.hasText(moodTag) ? moodTag : "专注");
                req.setStudyNote(studyNote);
                overview = studyCheckinService.checkInToday(context.userId(), req);
            } else {
                overview = studyCheckinService.getOverview(context.userId());
            }

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("action", action);
            result.put("today", overview.getToday() == null ? null : overview.getToday().toString());
            result.put("checkedInToday", overview.isCheckedInToday());
            result.put("currentStreak", overview.getCurrentStreak());
            result.put("longestStreak", overview.getLongestStreak());
            result.put("totalDays", overview.getTotalDays());
            result.put("milestoneLabel", overview.getMilestoneLabel());
            result.put("todayMoodTag", overview.getTodayMoodTag());
            result.put("todayStudyNote", overview.getTodayStudyNote());

            String summary;
            if ("CHECKIN".equals(action)) {
                summary = "已完成今日学习打卡！当前连续打卡 " + overview.getCurrentStreak()
                        + " 天，最长连续 " + overview.getLongestStreak() + " 天，累计 " + overview.getTotalDays() + " 天。";
            } else if (overview.isCheckedInToday()) {
                summary = "你今天已经完成打卡（状态：" + (overview.getTodayMoodTag() == null ? "专注" : overview.getTodayMoodTag())
                        + "），当前连续 " + overview.getCurrentStreak() + " 天，累计 " + overview.getTotalDays() + " 天。";
            } else {
                summary = "你今天尚未打卡。当前连续打卡 " + overview.getCurrentStreak()
                        + " 天，累计 " + overview.getTotalDays() + " 天，可以直接点击下方卡片立即打卡或让我帮你打卡。";
            }
            return success(name(), args, result, summary, startedAt);
        } catch (Exception exception) {
            return failure(name(), args, "处理学习打卡失败：" + exception.getMessage(), startedAt);
        }
    }

    private String resolveAction(ToolContext context) {
        AssistantStructuredIntent intent = context.structuredIntent();
        if (intent != null && StringUtils.hasText(intent.getCheckinAction())) {
            String normalized = intent.getCheckinAction().trim().toUpperCase();
            if ("CHECKIN".equals(normalized) || "SUBMIT".equals(normalized)) {
                return "CHECKIN";
            }
            if ("STATUS".equals(normalized) || "QUERY".equals(normalized)) {
                return "STATUS";
            }
        }
        if (AssistantToolSupport.containsAnyIgnoreCase(context.userMessage(), SUBMIT_KEYWORDS)) {
            return "CHECKIN";
        }
        return "STATUS";
    }

    private String inferMoodTag(String message) {
        if (!StringUtils.hasText(message)) {
            return "专注";
        }
        for (String tag : List.of("复习", "刷题", "整理", "专注")) {
            if (message.contains(tag)) {
                return tag;
            }
        }
        return "专注";
    }
}
