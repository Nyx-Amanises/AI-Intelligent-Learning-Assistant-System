package com.aiassistant.learning.service.assistant;

import static com.aiassistant.learning.service.assistant.AssistantIntentText.containsAny;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.detectDifficultyLevel;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.firstNonBlank;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.firstNonNull;
import static com.aiassistant.learning.service.assistant.AssistantIntentText.semantic;

import com.aiassistant.learning.service.assistant.AssistantTaskIntentParser.ChapterBrowseOptions;
import com.aiassistant.learning.service.assistant.AssistantTaskIntentParser.QuestionSetBrowseOptions;
import com.aiassistant.learning.service.assistant.AssistantTaskIntentParser.TaskBrowseOptions;
import java.util.List;
import org.springframework.util.StringUtils;

/** 解析任务、题集和章节列表的筛选条件。 */
final class AssistantBrowseIntentParser {
    private static final List<String> TASK_LIST_KEYWORDS = List.of(
            "任务列表", "全部任务", "所有任务", "最近任务", "最新任务", "任务记录", "有哪些任务", "什么任务", "失败任务", "处理中任务", "等待中的任务"
    );
    private static final List<String> QUESTION_SET_LIST_KEYWORDS = List.of(
            "题集列表", "全部题集", "所有题集", "最近题集", "最新题集", "有哪些题集", "什么题集", "题单列表", "练习题集"
    );
    private static final List<String> CHAPTER_KEYWORDS = List.of(
            "章节", "目录", "大纲", "章", "节", "知识目录", "章节目录", "章节结构"
    );
    private final AssistantMaterialIntentParser materials;

    AssistantBrowseIntentParser(AssistantMaterialIntentParser materials) {
        this.materials = materials;
    }

    /**
     * 判断是否像是在查看任务列表。
     */
    boolean looksLikeTaskListRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        if (structuredIntent != null && Boolean.TRUE.equals(structuredIntent.getTaskList())) {
            return true;
        }
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        String text = userMessage.trim();
        return containsAny(text, TASK_LIST_KEYWORDS.toArray(String[]::new))
                || (containsAny(text, "任务")
                && containsAny(text, "列表", "全部", "所有", "最近", "最新", "有哪些", "什么", "失败", "处理中", "等待"));
    }

    /**
     * 解析任务列表过滤条件。
     */
    TaskBrowseOptions parseTaskBrowseRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        String text = userMessage == null ? "" : userMessage.trim();
        if (semantic(structuredIntent)) {
            return new TaskBrowseOptions(structuredIntent.getTaskTypeFilter(), structuredIntent.getTaskStatusFilter(),
                    containsAny(text, "最近", "最新", "刚刚", "当前"));
        }
        String taskTypeFilter = firstNonBlank(
                structuredIntent == null ? null : structuredIntent.getTaskTypeFilter(),
                detectTaskTypeFilter(text)
        );
        String taskStatusFilter = firstNonBlank(
                structuredIntent == null ? null : structuredIntent.getTaskStatusFilter(),
                detectTaskStatusFilter(text)
        );
        boolean latestOnly = containsAny(text, "最近", "最新", "刚刚", "当前");
        return new TaskBrowseOptions(taskTypeFilter, taskStatusFilter, latestOnly);
    }

    /**
     * 判断是否像是在查看题集列表。
     */
    boolean looksLikeQuestionSetListRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        if (structuredIntent != null && Boolean.TRUE.equals(structuredIntent.getQuestionSetList())) {
            return true;
        }
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        String text = userMessage.trim();
        return containsAny(text, QUESTION_SET_LIST_KEYWORDS.toArray(String[]::new))
                || (containsAny(text, "题集", "题单")
                && containsAny(text, "列表", "全部", "所有", "最近", "最新", "有哪些", "什么", "查看"));
    }

    /**
     * 解析题集列表过滤条件。
     */
    QuestionSetBrowseOptions parseQuestionSetBrowseRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        String text = userMessage == null ? "" : userMessage.trim();
        if (semantic(structuredIntent)) {
            return new QuestionSetBrowseOptions(structuredIntent.getQuestionSetKeyword(), structuredIntent.getQuestionSetStatus(),
                    structuredIntent.getQuestionSetDifficultyLevel(), Boolean.TRUE.equals(structuredIntent.getCurrentMaterialOnly()));
        }
        String keyword = firstNonBlank(
                structuredIntent == null ? null : structuredIntent.getQuestionSetKeyword(),
                materials.extractQuestionSetKeyword(text)
        );
        String status = firstNonBlank(
                structuredIntent == null ? null : structuredIntent.getQuestionSetStatus(),
                detectQuestionSetStatus(text)
        );
        Integer difficultyLevel = firstNonNull(
                structuredIntent == null ? null : structuredIntent.getQuestionSetDifficultyLevel(),
                detectDifficultyLevel(text)
        );
        boolean currentMaterialOnly = containsAny(text, "当前资料", "这份资料", "该资料", "这个资料", "本资料");
        return new QuestionSetBrowseOptions(keyword, status, difficultyLevel, currentMaterialOnly);
    }

    /**
     * 判断是否像是在查看资料章节或目录。
     */
    boolean looksLikeChapterBrowseRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        if (structuredIntent != null && Boolean.TRUE.equals(structuredIntent.getChapterBrowse())) {
            return true;
        }
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        String text = userMessage.trim();
        return containsAny(text, "有哪些章节", "章节有哪些", "章节目录", "课程目录", "知识目录", "大纲", "目录")
                || (containsAny(text, CHAPTER_KEYWORDS.toArray(String[]::new))
                && containsAny(text, "查看", "列出", "看看", "哪些", "有什么", "目录", "结构", "内容"));
    }

    /**
     * 解析章节浏览参数。
     */
    ChapterBrowseOptions parseChapterBrowseRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        String text = userMessage == null ? "" : userMessage.trim();
        if (semantic(structuredIntent)) {
            return new ChapterBrowseOptions(structuredIntent.getChapterKeyword(), !StringUtils.hasText(structuredIntent.getChapterKeyword()));
        }
        String keyword = firstNonBlank(
                structuredIntent == null ? null : structuredIntent.getChapterKeyword(),
                materials.extractChapterKeyword(text)
        );
        boolean outlineOnly = !StringUtils.hasText(keyword)
                || containsAny(text, "全部章节", "所有章节", "章节目录", "目录", "大纲", "有哪些章节");
        return new ChapterBrowseOptions(keyword, outlineOnly);
    }

    private String detectTaskTypeFilter(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        if (containsAny(text, "embedding", "向量", "向量化")) {
            return "EMBEDDING";
        }
        if (containsAny(text, "评分", "判分", "简答题评分")) {
            return "PRACTICE_REVIEW";
        }
        if (containsAny(text, "总结", "ai总结")) {
            return "SUMMARY";
        }
        if (containsAny(text, "出题", "题集", "生成题")) {
            return "QUESTION_GENERATE";
        }
        return null;
    }

    private String detectTaskStatusFilter(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        if (containsAny(text, "等待", "排队", "待执行")) {
            return "PENDING";
        }
        if (containsAny(text, "执行中", "处理中", "运行中")) {
            return "RUNNING";
        }
        if (containsAny(text, "已完成", "完成", "成功")) {
            return "SUCCESS";
        }
        if (containsAny(text, "失败", "报错", "错误")) {
            return "FAILED";
        }
        if (containsAny(text, "取消")) {
            return "CANCELLED";
        }
        return null;
    }

    private String detectQuestionSetStatus(String text) {
        if (!StringUtils.hasText(text)) {
            return null;
        }
        if (containsAny(text, "已发布", "发布的", "可用", "可练习")) {
            return "PUBLISHED";
        }
        return null;
    }
}
