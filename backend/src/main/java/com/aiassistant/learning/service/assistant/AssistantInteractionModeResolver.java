package com.aiassistant.learning.service.assistant;

import com.aiassistant.learning.entity.AssistantSession;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 意图路由：综合大模型规划、结构化意图、pending 决策和关键词规则，判断本轮交互模式，
 * 以及“用户是否已经离开当前待确认动作”。
 *
 * <p>这里只做判断，不执行任何工具，也不修改会话状态。</p>
 */
@Component
public class AssistantInteractionModeResolver {

    /** 用户询问资料详情时的关键词。 */
    static final List<String> MATERIAL_DETAIL_KEYWORDS = List.of(
            "资料信息", "资料详情", "资料基本信息", "文件信息", "页数", "多少页", "总页数", "标题", "难度", "字符数", "解析状态", "PDF状态"
    );
    /** 普通寒暄关键词。 */
    private static final List<String> CASUAL_CHAT_KEYWORDS = List.of(
            "你好", "您好", "hi", "hello", "在吗", "谢谢", "多谢", "早上好", "下午好", "晚上好", "你是谁", "介绍一下你自己"
    );
    /** 判断用户是否在回复出题配置的提示词。 */
    private static final List<String> QUESTION_CONFIG_REPLY_HINT_KEYWORDS = List.of(
            "单选", "多选", "多项选择", "选择题", "判断", "简答", "默认", "全部", "全都", "只出", "都出", "题量", "数量", "道题", "知识点：", "知识点:"
    );
    /** 判断用户是否在选择候选资料的提示词。 */
    private static final List<String> MATERIAL_SELECTION_REPLY_HINT_KEYWORDS = List.of(
            "这个", "那个", "这份", "那份", "资料", "序号", "第", "id", "#"
    );
    /** 学习问答类关键词。 */
    private static final List<String> STUDY_QA_HINT_KEYWORDS = List.of(
            "带我学习", "带我复习", "帮我学习", "帮我复习", "讲讲", "解释", "说明", "告诉我", "什么是", "为什么", "怎么", "如何",
            "区别", "联系", "原理", "概念", "简介", "概述", "知识点", "重点", "难点", "考点", "学习", "核心", "要点", "重要内容"
    );
    /** 明确创建总结任务的关键词。 */
    private static final List<String> EXPLICIT_SUMMARY_TASK_KEYWORDS = List.of(
            "生成总结", "生成AI总结", "生成ai总结", "AI总结", "ai总结", "总结任务", "创建总结", "保存到笔记", "保存笔记",
            "存笔记", "帮我总结", "总结一下", "做个总结", "生成提纲", "生成大纲", "输出总结"
    );
    /** 判断用户是否在问“列出/梳理”类知识问题的补充关键词。 */
    private static final List<String> KNOWLEDGE_LISTING_KEYWORDS = List.of(
            "哪些", "有什么", "告诉我", "梳理", "整理", "列出", "讲讲", "解释", "说明", "分析", "全量", "核心", "重要"
    );
    /** 用户明确取消当前待确认动作的关键词。 */
    private static final List<String> PENDING_CANCEL_KEYWORDS = List.of(
            "算了", "取消", "不出了", "不做了", "先不", "不用了", "换一个", "重新来", "别继续"
    );
    /** 个人笔记检索或写入关键词。 */
    private static final List<String> PERSONAL_NOTE_ACTION_KEYWORDS = List.of(
            "我的笔记", "个人笔记", "查笔记", "搜笔记", "找笔记", "翻笔记", "引用笔记", "查看笔记", "笔记列表", "哪些笔记",
            "写入笔记", "写进笔记", "存到笔记", "存进笔记", "保存为笔记", "保存到个人笔记", "保存到我的笔记",
            "记到笔记", "记进笔记", "记录到笔记", "整理进笔记", "转成笔记", "转为笔记", "创建笔记"
    );
    /** 错题本高频错因分析关键词。 */
    private static final List<String> WRONG_QUESTION_ANALYSIS_KEYWORDS = List.of(
            "错题本", "高频错题", "高频错因", "错因分析", "分析错题", "分析一下错题", "总结错题", "复盘错题",
            "我的错题", "错题分析", "常错知识点", "易错知识点", "哪些错题"
    );
    /** 学习资源库教材/章节推荐关键词。 */
    private static final List<String> STUDY_RESOURCE_RECOMMEND_KEYWORDS = List.of(
            "学习资源库", "资源库", "找资料", "推荐教材", "推荐课程", "推荐资源", "课程资源", "找教材", "找资源",
            "薄弱知识点推荐", "按薄弱知识点", "补强资源", "配套教材", "配套课程", "推荐几本", "推荐章节"
    );
    /** 公共资源导入/收藏操作关键词。 */
    private static final List<String> RESOURCE_ACTION_KEYWORDS = List.of(
            "导入资料库", "导入到资料库", "导入这份资料", "导入资源", "加入资料库", "收藏这份资源", "收藏资源", "取消收藏资源"
    );
    /** 每日学习打卡关键词。 */
    private static final List<String> CHECKIN_ACTION_KEYWORDS = List.of(
            "帮我打卡", "今天打卡", "今日打卡", "学习打卡", "每日打卡", "打个卡", "打卡记录", "连续打卡", "签到"
    );
    /** 学习统计与薄弱知识点诊断关键词。 */
    private static final List<String> ANALYTICS_OVERVIEW_KEYWORDS = List.of(
            "学习统计", "学习数据", "学习时长", "近期正确率", "做题正确率", "薄弱知识点", "知识掌握", "掌握度"
    );
    /** 页面导航跳转关键词。 */
    private static final List<String> APP_NAVIGATE_KEYWORDS = List.of(
            "打开首页", "去首页", "打开找资料", "去找资料", "打开资料库", "去资料库", "打开我的笔记", "去我的笔记",
            "打开学习总结", "去学习总结", "打开错题本", "去错题本", "打开题集", "去出题",
            "打开练习记录", "打开学习统计", "打开知识掌握", "打开任务中心", "带我去", "跳转到"
    );
    /** 高危破坏性或账号敏感操作（安全边界：禁止 AI 自动执行）。 */
    private static final List<String> GUARDED_SENSITIVE_ACTION_KEYWORDS = List.of(
            "删除资料", "删掉资料", "清空资料库", "删除笔记", "删掉笔记", "清空笔记", "删除错题", "清空错题",
            "修改密码", "改密码", "重置密码", "退出登录", "注销账号",
            "修改ai配置", "修改 api key", "改api key", "更换api key", "删除会话", "清空聊天记录"
    );

    private final AssistantTaskIntentParser taskIntentParser;
    private final AssistantSessionStateSupport sessionState;

    public AssistantInteractionModeResolver(
            AssistantTaskIntentParser taskIntentParser,
            AssistantSessionStateSupport sessionState
    ) {
        this.taskIntentParser = taskIntentParser;
        this.sessionState = sessionState;
    }

    /** 明确要求独立回答，或没有任何资料来源的普通概念讲解，不需要规划资料工具。 */
    boolean shouldAnswerDirectly(AssistantSession session, String message) {
        if (!StringUtils.hasText(message) || looksLikeGuardedSensitiveAction(message)) return false;
        if (session != null && StringUtils.hasText(session.getPendingActionType())) return false;
        if (AssistantToolSupport.resolveMaterialId(session) != null
                || AssistantToolSupport.resolveQuestionSetId(session) != null
                || AssistantToolSupport.resolvePracticeSessionId(session) != null
                || (session != null && !session.boundMaterialIds().isEmpty())) return false;
        return AssistantToolSupport.containsAnyIgnoreCase(message, List.of("解释", "什么是", "讲讲", "讲解", "是什么", "原理"))
                && !AssistantToolSupport.containsAnyIgnoreCase(message,
                    List.of("资料", "文档", "教材", "课件", "附件", "文件", "书", "第", "章节", "目录", "原文", "选文",
                            "笔记", "练习", "错题", "题集", "任务", "打卡", "搜索", "检索", "上传", "导入", "《"))
                && !StringUtils.hasText(taskIntentParser.extractMaterialQueryText(message))
                && !looksLikeExplicitTaskCommand(message)
                && !looksLikeAnalyticsOverview(message, null)
                && !looksLikeAppNavigate(message, null);
    }

    /** 明确的章节内容问题要查正文，和“查看章节目录”区分开。 */
    boolean isChapterOverview(String message) {
        return AssistantTaskIntentParser.chapterOverviewNumber(message) != null;
    }

    /**
     * 综合待确认动作、模型意图和规则意图，决定本轮交互模式。
     */
    public AssistantInteractionMode resolve(
            AssistantSession session,
            String userMessage,
            AssistantStructuredIntent structuredIntent,
            AssistantToolPlan toolPlan,
            AssistantPendingDecision pendingDecision
    ) {
        AssistantInteractionMode plannedMode = normalize(toolPlan == null ? null : toolPlan.getInteractionMode());
        AssistantInteractionMode extractedMode = normalize(structuredIntent == null ? null : structuredIntent.getInteractionMode());
        AssistantInteractionMode pendingMode = normalize(pendingDecision == null ? null : pendingDecision.getInteractionMode());
        AssistantPendingActionPayload pendingPayload = sessionState.readPendingActionPayload(session);
        String pendingActionType = session == null ? null : session.getPendingActionType();
        if (looksLikeGuardedSensitiveAction(userMessage)) {
            if (structuredIntent != null) structuredIntent.setUnsupportedFeature("删除数据、修改密码或更改系统敏感配置等高危操作");
            return AssistantInteractionMode.UNSUPPORTED;
        }
        if (AssistantTaskIntentParser.semantic(structuredIntent)) {
            if (isPendingContinueDecision(pendingDecision)) {
                return "MATERIAL_SELECTION".equals(pendingActionType) ? AssistantInteractionMode.MATERIAL_SELECTION
                        : AssistantInteractionMode.TASK_CONFIG_REPLY;
            }
            return plannedMode;
        }
        AssistantInteractionMode practiceMode = resolvePracticeMode(session, userMessage, structuredIntent);
        if (practiceMode != AssistantInteractionMode.UNKNOWN) return practiceMode;
        // 旧练习上下文或模型误判不能压过本轮明确换题。
        if (plannedMode == AssistantInteractionMode.PRACTICE_QA || plannedMode == AssistantInteractionMode.PRACTICE_BROWSE) {
            plannedMode = AssistantInteractionMode.UNKNOWN;
        }
        if (extractedMode == AssistantInteractionMode.PRACTICE_QA || extractedMode == AssistantInteractionMode.PRACTICE_BROWSE) {
            extractedMode = AssistantInteractionMode.UNKNOWN;
        }
        boolean pendingInterrupted = shouldInterruptPendingAction(
                pendingActionType,
                userMessage,
                structuredIntent,
                plannedMode,
                extractedMode,
                pendingDecision
        );

        if (isPendingContinueDecision(pendingDecision)) {
            if ("QUESTION_CONFIG".equalsIgnoreCase(pendingActionType)) {
                return pendingMode != AssistantInteractionMode.UNKNOWN ? pendingMode : AssistantInteractionMode.TASK_CONFIG_REPLY;
            }
            if ("MATERIAL_SELECTION".equalsIgnoreCase(pendingActionType)) {
                return pendingMode != AssistantInteractionMode.UNKNOWN ? pendingMode : AssistantInteractionMode.MATERIAL_SELECTION;
            }
        }
        if (taskIntentParser.isReadingSelectionQuestion(userMessage)) {
            return AssistantInteractionMode.STUDY_QA;
        }
        if (isChapterOverview(userMessage) && !looksLikeExplicitTaskCommand(userMessage)) {
            return AssistantInteractionMode.STUDY_QA;
        }
        if (taskIntentParser.looksLikeMaterialAmbiguityChallenge(userMessage)
                || Boolean.TRUE.equals(structuredIntent == null ? null : structuredIntent.getMaterialDisambiguation())
                || Boolean.TRUE.equals(structuredIntent == null ? null : structuredIntent.getContextChallenge())) {
            return AssistantInteractionMode.CONTEXT_CHALLENGE;
        }
        if (!pendingInterrupted
                && "QUESTION_CONFIG".equalsIgnoreCase(pendingActionType)
                && looksLikeQuestionConfigReply(userMessage, structuredIntent)) {
            return AssistantInteractionMode.TASK_CONFIG_REPLY;
        }
        if (!pendingInterrupted
                && "MATERIAL_SELECTION".equalsIgnoreCase(pendingActionType)
                && looksLikeMaterialSelectionReply(userMessage, pendingPayload, structuredIntent)) {
            return AssistantInteractionMode.MATERIAL_SELECTION;
        }
        if (plannedMode == AssistantInteractionMode.TASK_CREATE && !looksLikeExplicitTaskRequest(userMessage, structuredIntent)) {
            plannedMode = AssistantInteractionMode.UNKNOWN;
        }
        if (plannedMode != AssistantInteractionMode.UNKNOWN) {
            return plannedMode;
        }
        if (extractedMode == AssistantInteractionMode.TASK_CREATE && !looksLikeExplicitTaskRequest(userMessage, structuredIntent)) {
            if (looksLikeStudyQaMessage(session, userMessage, structuredIntent)) {
                return AssistantInteractionMode.STUDY_QA;
            }
            if (looksLikeCasualChat(userMessage)) {
                return AssistantInteractionMode.CHAT;
            }
        }
        if (extractedMode != AssistantInteractionMode.UNKNOWN) {
            return extractedMode;
        }
        if (looksLikeCasualChat(userMessage)) {
            return AssistantInteractionMode.CHAT;
        }
        if (looksLikeExplicitTaskRequest(userMessage, structuredIntent)) {
            return AssistantInteractionMode.TASK_CREATE;
        }
        if (!AssistantTaskIntentParser.declinesMaterialSearch(userMessage)
                && taskIntentParser.looksLikeMaterialBrowseRequest(userMessage, structuredIntent)) {
            return AssistantInteractionMode.MATERIAL_BROWSE;
        }
        if (taskIntentParser.looksLikeTaskListRequest(userMessage, structuredIntent)) {
            return AssistantInteractionMode.TASK_BROWSE;
        }
        if (taskIntentParser.looksLikeQuestionSetListRequest(userMessage, structuredIntent)) {
            return AssistantInteractionMode.QUESTION_SET_BROWSE;
        }
        if (taskIntentParser.looksLikeChapterBrowseRequest(userMessage, structuredIntent)) {
            return AssistantInteractionMode.CHAPTER_BROWSE;
        }
        if (looksLikePersonalNoteAction(userMessage, structuredIntent)) {
            return AssistantInteractionMode.NOTE_ACTION;
        }
        if (looksLikeWrongQuestionAnalysis(userMessage, structuredIntent)) {
            return AssistantInteractionMode.WRONG_QUESTION_ANALYSIS;
        }
        if (looksLikeResourceAction(userMessage, structuredIntent)) {
            return AssistantInteractionMode.RESOURCE_ACTION;
        }
        if (looksLikeStudyResourceRecommend(userMessage, structuredIntent)) {
            return AssistantInteractionMode.RESOURCE_RECOMMEND;
        }
        if (looksLikeCheckinAction(userMessage, structuredIntent)) {
            return AssistantInteractionMode.CHECKIN_ACTION;
        }
        if (looksLikeAnalyticsOverview(userMessage, structuredIntent)) {
            return AssistantInteractionMode.ANALYTICS_OVERVIEW;
        }
        if (looksLikeAppNavigate(userMessage, structuredIntent)) {
            return AssistantInteractionMode.APP_NAVIGATE;
        }
        if (looksLikeStudyQaMessage(session, userMessage, structuredIntent)) {
            return AssistantInteractionMode.STUDY_QA;
        }
        return AssistantInteractionMode.UNKNOWN;
    }

    /**
     * 将字符串交互模式转成枚举，无法识别时返回 UNKNOWN。
     */
    public AssistantInteractionMode normalize(String rawMode) {
        if (!StringUtils.hasText(rawMode)) {
            return AssistantInteractionMode.UNKNOWN;
        }
        try {
            return AssistantInteractionMode.valueOf(rawMode.trim().toUpperCase());
        } catch (IllegalArgumentException ignored) {
            return AssistantInteractionMode.UNKNOWN;
        }
    }

    /** 练习查询先于泛化资料问答，但明确新任务、资料/题集/任务浏览和新知识问题不沿用旧练习。 */
    private AssistantInteractionMode resolvePracticeMode(AssistantSession session, String userMessage, AssistantStructuredIntent intent) {
        if (!StringUtils.hasText(userMessage) || looksLikeExplicitTaskRequest(userMessage, intent)
                || (!AssistantTaskIntentParser.declinesMaterialSearch(userMessage)
                    && taskIntentParser.looksLikeMaterialBrowseRequest(userMessage, intent))
                || taskIntentParser.looksLikeTaskListRequest(userMessage, intent)
                || taskIntentParser.looksLikeQuestionSetListRequest(userMessage, intent)
                || taskIntentParser.looksLikeChapterBrowseRequest(userMessage, intent)) return AssistantInteractionMode.UNKNOWN;
        boolean mentionsPractice = userMessage.contains("练习");
        boolean explicitMaterialQuestion = !mentionsPractice && (userMessage.contains("资料") || userMessage.contains("《"));
        if (explicitMaterialQuestion) return AssistantInteractionMode.UNKNOWN;
        if (!mentionsPractice && (looksLikePersonalNoteAction(userMessage, intent)
                || looksLikeWrongQuestionAnalysis(userMessage, intent)
                || looksLikeStudyResourceRecommend(userMessage, intent))) {
            return AssistantInteractionMode.UNKNOWN;
        }
        Long explicitId = AssistantToolSupport.explicitPracticeSessionId(userMessage);
        if (explicitId != null) return AssistantInteractionMode.PRACTICE_QA;
        boolean currentPractice = AssistantToolSupport.containsAnyIgnoreCase(userMessage,
                List.of("这次练习", "本次练习", "当前练习", "这份练习"));
        boolean listRequest = AssistantToolSupport.containsAnyIgnoreCase(userMessage,
                List.of("练习列表", "练习记录列表", "历史练习", "练习历史", "我的练习", "最近练习", "最近的练习", "所有练习"))
                || (userMessage.contains("练习记录") && !currentPractice
                    && !AssistantToolSupport.containsAnyIgnoreCase(userMessage, List.of("复盘", "错题", "判分", "得分", "分数", "详情")));
        boolean selectionFollowUp = AssistantToolSupport.containsAnyIgnoreCase(userMessage,
                List.of("第一条", "第二条", "第三条", "第1条", "第2条", "第3条", "就这个", "就这条", "那一条", "上一条", "继续", "刚才"));
        boolean pageFollowUp = AssistantToolSupport.containsAnyIgnoreCase(userMessage, List.of("下一页", "上一页"))
                || userMessage.matches("(?s).*第\\s*\\d+\\s*页.*");
        if (listRequest || (Boolean.TRUE.equals(intent == null ? null : intent.getPracticeList())
                && (mentionsPractice || pageFollowUp))) return AssistantInteractionMode.PRACTICE_BROWSE;
        if (intent != null && intent.getPracticeSessionId() != null && (mentionsPractice || selectionFollowUp)) {
            return AssistantInteractionMode.PRACTICE_QA;
        }
        boolean review = AssistantToolSupport.containsAnyIgnoreCase(userMessage,
                List.of("复盘", "错题", "为什么错", "错因", "答错", "判分", "评分", "得分", "分数", "正确率", "我的答案", "参考答案", "这道题", "这题"))
                || userMessage.matches("(?s).*第\\s*[一二三四五六七八九十百\\d]+\\s*题.*");
        boolean bound = AssistantToolSupport.resolvePracticeSessionId(session) != null;
        if (currentPractice || (mentionsPractice && review) || (bound && review)) {
            return !bound && (intent == null || intent.getPracticeSessionId() == null)
                    ? AssistantInteractionMode.PRACTICE_BROWSE : AssistantInteractionMode.PRACTICE_QA;
        }
        if (bound && intent != null && "PRACTICE_QA".equalsIgnoreCase(intent.getInteractionMode())
                && AssistantToolSupport.containsAnyIgnoreCase(userMessage, List.of("继续", "详细", "上一题", "刚才", "它", "再解释"))) {
            return AssistantInteractionMode.PRACTICE_QA;
        }
        return AssistantInteractionMode.UNKNOWN;
    }

    /**
     * 判断用户是否已经离开当前待确认动作。
     */
    public boolean shouldInterruptPendingAction(
            String pendingActionType,
            String userMessage,
            AssistantStructuredIntent structuredIntent,
            AssistantInteractionMode plannedMode,
            AssistantInteractionMode extractedMode,
            AssistantPendingDecision pendingDecision
    ) {
        if (!StringUtils.hasText(pendingActionType) || !StringUtils.hasText(userMessage)) {
            return false;
        }
        if (isPendingInterruptDecision(pendingDecision) || isPendingCancelDecision(pendingDecision)) {
            return true;
        }
        if (isPendingContinueDecision(pendingDecision) || isPendingClarifyDecision(pendingDecision)) {
            return false;
        }
        if (looksLikePendingCancelMessage(userMessage)) {
            return true;
        }
        String normalizedPendingType = pendingActionType.trim().toUpperCase();
        if ("QUESTION_CONFIG".equals(normalizedPendingType)) {
            return shouldInterruptQuestionConfigPending(userMessage, structuredIntent, plannedMode, extractedMode);
        }
        if ("MATERIAL_SELECTION".equals(normalizedPendingType)) {
            return shouldInterruptMaterialSelectionPending(userMessage, structuredIntent, plannedMode, extractedMode);
        }
        return false;
    }

    /**
     * 待确认动作还挂着、但用户已经换了明确的其他模式时，是否直接跳过 pending。
     */
    public boolean shouldBypassPendingAction(String pendingActionType, AssistantInteractionMode interactionMode) {
        if (interactionMode == null || interactionMode == AssistantInteractionMode.UNKNOWN) {
            return false;
        }
        if ("QUESTION_CONFIG".equalsIgnoreCase(pendingActionType)) {
            return interactionMode != AssistantInteractionMode.TASK_CONFIG_REPLY;
        }
        if ("MATERIAL_SELECTION".equalsIgnoreCase(pendingActionType)) {
            return interactionMode != AssistantInteractionMode.MATERIAL_SELECTION;
        }
        return interactionMode == AssistantInteractionMode.CHAT;
    }

    /**
     * 判断用户是否明确在要求创建任务。
     */
    public boolean looksLikeExplicitTaskRequest(String userMessage, AssistantStructuredIntent structuredIntent) {
        if (looksLikeKnowledgeAnswerRequest(userMessage) && !looksLikeExplicitTaskCommand(userMessage)) {
            return false;
        }
        return !taskIntentParser.resolveRequestedTaskTypes(userMessage, structuredIntent).isEmpty();
    }

    /** 判断用户是否在问“这本书/这份资料主要讲什么”等全书概览类问题。 */
    private static final List<String> BOOK_OVERVIEW_KEYWORDS = List.of(
            "主要讲什么", "讲了什么", "讲什么", "内容简介", "全书", "整体结构", "主要章节", "目录结构",
            "介绍一下这本", "介绍一下这份", "概括一下这本", "概括一下这份", "梳理这份资料的核心", "这本书的核心", "这份资料的核心"
    );

    /**
     * 判断用户是否更像在问资料的基本信息（页数、标题等），而不是知识问题。
     */
    public boolean isMaterialDetailQuestion(String userMessage) {
        return AssistantToolSupport.containsAnyIgnoreCase(userMessage, MATERIAL_DETAIL_KEYWORDS)
                && !looksLikeKnowledgeAnswerRequest(userMessage);
    }

    /**
     * 判断用户是否在询问当前书籍/资料的整体概览、主旨或章节结构。
     */
    public boolean isBookOverviewQuestion(String userMessage) {
        return !isChapterOverview(userMessage)
                && AssistantToolSupport.containsAnyIgnoreCase(userMessage, BOOK_OVERVIEW_KEYWORDS);
    }

    /**
     * 判断是否是普通寒暄。
     */
    public boolean looksLikeCasualChat(String userMessage) {
        return AssistantToolSupport.containsAnyIgnoreCase(userMessage, CASUAL_CHAT_KEYWORDS);
    }

    /**
     * 从用户消息里去掉资料名和口语前缀，得到适合检索的学习问题。
     */
    public String resolveStudyQaQuery(String userMessage, String materialQuery) {
        if (!StringUtils.hasText(userMessage)) {
            return null;
        }
        String query = userMessage.trim();
        if (StringUtils.hasText(materialQuery)) {
            query = query.replace("《" + materialQuery + "》", "")
                    .replace(materialQuery, "")
                    .trim();
        }
        query = query.replaceAll("^(根据|围绕|结合|针对|基于|关于)\\s*", "")
                .replaceAll("(这份|这个|该)?资料", "")
                .replaceAll("^(请|请你|麻烦|麻烦你|帮我|帮忙|给我|让我)\\s*", "")
                .replaceAll("^(告诉我|讲讲|解释一下|带我学习一下|带我学习|帮我学习一下|帮我学习)\\s*", "")
                .replaceAll("\\s+", " ")
                .trim();
        if (!StringUtils.hasText(query)) {
            return "这份资料的核心知识点、重点内容和学习主线";
        }
        return query;
    }

    /**
     * 判断是否出现明确的任务创建动词。
     */
    private boolean looksLikeExplicitTaskCommand(String userMessage) {
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        return taskIntentParser.looksLikeQuestionRequest(userMessage)
                || AssistantToolSupport.containsAnyIgnoreCase(userMessage, EXPLICIT_SUMMARY_TASK_KEYWORDS);
    }

    /**
     * 判断用户是否更像在问知识问题，而不是创建任务。
     */
    private boolean looksLikeKnowledgeAnswerRequest(String userMessage) {
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        return AssistantToolSupport.containsAnyIgnoreCase(userMessage, STUDY_QA_HINT_KEYWORDS)
                && AssistantToolSupport.containsAnyIgnoreCase(userMessage, KNOWLEDGE_LISTING_KEYWORDS);
    }

    /**
     * 判断是否应进入资料问答模式。
     */
    private boolean looksLikeStudyQaMessage(
            AssistantSession session,
            String userMessage,
            AssistantStructuredIntent structuredIntent
    ) {
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        if (taskIntentParser.looksLikeMaterialBrowseRequest(userMessage, structuredIntent)
                || taskIntentParser.looksLikeTaskListRequest(userMessage, structuredIntent)
                || taskIntentParser.looksLikeQuestionSetListRequest(userMessage, structuredIntent)
                || taskIntentParser.looksLikeChapterBrowseRequest(userMessage, structuredIntent)
                || looksLikePersonalNoteAction(userMessage, structuredIntent)
                || looksLikeWrongQuestionAnalysis(userMessage, structuredIntent)
                || looksLikeResourceAction(userMessage, structuredIntent)
                || looksLikeCheckinAction(userMessage, structuredIntent)
                || looksLikeAnalyticsOverview(userMessage, structuredIntent)
                || looksLikeAppNavigate(userMessage, structuredIntent)
                || looksLikeStudyResourceRecommend(userMessage, structuredIntent)
                || looksLikeExplicitTaskRequest(userMessage, structuredIntent)
                || looksLikeCasualChat(userMessage)) {
            return false;
        }
        if (AssistantToolSupport.containsAnyIgnoreCase(userMessage, STUDY_QA_HINT_KEYWORDS)) {
            return true;
        }
        if (StringUtils.hasText(taskIntentParser.extractMaterialQueryText(userMessage, structuredIntent))) {
            return true;
        }
        if (AssistantToolSupport.resolveMaterialId(session) != null && (userMessage.contains("？") || userMessage.contains("?"))) {
            return true;
        }
        return AssistantToolSupport.resolveMaterialId(session) != null;
    }

    private boolean looksLikeGuardedSensitiveAction(String userMessage) {
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        if (AssistantToolSupport.containsAnyIgnoreCase(userMessage, GUARDED_SENSITIVE_ACTION_KEYWORDS)) {
            return true;
        }
        return userMessage.matches("(?s).*(?:删除|删掉|移除|清空).{0,8}(?:资料|文档|笔记|错题|计划|会话|聊天记录).*");
    }

    private boolean looksLikeResourceAction(String userMessage, AssistantStructuredIntent intent) {
        if (intent != null && (StringUtils.hasText(intent.getResourceAction()) || intent.getResourceId() != null)) {
            return true;
        }
        return AssistantToolSupport.containsAnyIgnoreCase(userMessage, RESOURCE_ACTION_KEYWORDS);
    }

    private boolean looksLikeCheckinAction(String userMessage, AssistantStructuredIntent intent) {
        if (intent != null && StringUtils.hasText(intent.getCheckinAction())) {
            return true;
        }
        return AssistantToolSupport.containsAnyIgnoreCase(userMessage, CHECKIN_ACTION_KEYWORDS);
    }

    private boolean looksLikeAnalyticsOverview(String userMessage, AssistantStructuredIntent intent) {
        return AssistantToolSupport.containsAnyIgnoreCase(userMessage, ANALYTICS_OVERVIEW_KEYWORDS);
    }

    private boolean looksLikeAppNavigate(String userMessage, AssistantStructuredIntent intent) {
        if (intent != null && StringUtils.hasText(intent.getNavigateTarget())) {
            return true;
        }
        return AssistantToolSupport.containsAnyIgnoreCase(userMessage, APP_NAVIGATE_KEYWORDS);
    }

    private boolean isPendingContinueDecision(AssistantPendingDecision pendingDecision) {
        return isPendingDecision(pendingDecision, "CONTINUE");
    }

    private boolean isPendingInterruptDecision(AssistantPendingDecision pendingDecision) {
        return isPendingDecision(pendingDecision, "INTERRUPT");
    }

    private boolean isPendingCancelDecision(AssistantPendingDecision pendingDecision) {
        return isPendingDecision(pendingDecision, "CANCEL");
    }

    private boolean isPendingClarifyDecision(AssistantPendingDecision pendingDecision) {
        return isPendingDecision(pendingDecision, "CLARIFY");
    }

    private boolean isPendingDecision(AssistantPendingDecision pendingDecision, String expectedDecision) {
        return pendingDecision != null
                && StringUtils.hasText(pendingDecision.getDecision())
                && pendingDecision.getDecision().trim().equalsIgnoreCase(expectedDecision);
    }

    /**
     * 等待题型配置时，题型、数量与明确的知识点范围回复继续原任务。
     */
    private boolean shouldInterruptQuestionConfigPending(
            String userMessage,
            AssistantStructuredIntent structuredIntent,
            AssistantInteractionMode plannedMode,
            AssistantInteractionMode extractedMode
    ) {
        if (plannedMode == AssistantInteractionMode.MATERIAL_SELECTION || extractedMode == AssistantInteractionMode.MATERIAL_SELECTION) {
            return false;
        }
        if (StringUtils.hasText(taskIntentParser.extractMaterialQueryText(userMessage, structuredIntent))
                && looksLikeExplicitTaskRequest(userMessage, structuredIntent)) {
            return true;
        }
        if (taskIntentParser.hasExplicitKnowledgePointScope(userMessage, structuredIntent)) {
            return false;
        }
        if (plannedMode == AssistantInteractionMode.STUDY_QA || extractedMode == AssistantInteractionMode.STUDY_QA) {
            return true;
        }
        if (plannedMode == AssistantInteractionMode.CHAT || extractedMode == AssistantInteractionMode.CHAT) {
            return true;
        }
        return looksLikeNonPendingTopic(userMessage, structuredIntent);
    }

    /**
     * 等待资料选择时，列表查询、任务查询、普通问答等会打断旧选择。
     */
    private boolean shouldInterruptMaterialSelectionPending(
            String userMessage,
            AssistantStructuredIntent structuredIntent,
            AssistantInteractionMode plannedMode,
            AssistantInteractionMode extractedMode
    ) {
        if (plannedMode == AssistantInteractionMode.CHAT || extractedMode == AssistantInteractionMode.CHAT) {
            return true;
        }
        if (plannedMode == AssistantInteractionMode.STUDY_QA || extractedMode == AssistantInteractionMode.STUDY_QA) {
            return true;
        }
        return looksLikeNonPendingTopic(userMessage, structuredIntent);
    }

    /**
     * 判断用户消息是否明显是另一个话题。
     */
    private boolean looksLikeNonPendingTopic(String userMessage, AssistantStructuredIntent structuredIntent) {
        return looksLikeCasualChat(userMessage)
                || taskIntentParser.looksLikeMaterialBrowseRequest(userMessage, structuredIntent)
                || taskIntentParser.looksLikeTaskListRequest(userMessage, structuredIntent)
                || taskIntentParser.looksLikeQuestionSetListRequest(userMessage, structuredIntent)
                || taskIntentParser.looksLikeChapterBrowseRequest(userMessage, structuredIntent)
                || looksLikePersonalNoteAction(userMessage, structuredIntent)
                || looksLikeWrongQuestionAnalysis(userMessage, structuredIntent)
                || looksLikeStudyResourceRecommend(userMessage, structuredIntent)
                || taskIntentParser.looksLikeMaterialAmbiguityChallenge(userMessage)
                || AssistantToolSupport.containsAnyIgnoreCase(userMessage, STUDY_QA_HINT_KEYWORDS);
    }

    public boolean looksLikePersonalNoteAction(String userMessage, AssistantStructuredIntent structuredIntent) {
        if (structuredIntent != null && (StringUtils.hasText(structuredIntent.getNoteAction())
                || StringUtils.hasText(structuredIntent.getNoteKeyword())
                || StringUtils.hasText(structuredIntent.getNoteContent()))) {
            return true;
        }
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        if (taskIntentParser.looksLikeSummaryRequest(userMessage)) {
            return false;
        }
        return AssistantToolSupport.containsAnyIgnoreCase(userMessage, PERSONAL_NOTE_ACTION_KEYWORDS);
    }

    public boolean looksLikeWrongQuestionAnalysis(String userMessage, AssistantStructuredIntent structuredIntent) {
        if (structuredIntent != null && StringUtils.hasText(structuredIntent.getWrongQuestionKeyword())) {
            return true;
        }
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        return AssistantToolSupport.containsAnyIgnoreCase(userMessage, WRONG_QUESTION_ANALYSIS_KEYWORDS);
    }

    public boolean looksLikeStudyResourceRecommend(String userMessage, AssistantStructuredIntent structuredIntent) {
        if (structuredIntent != null && (StringUtils.hasText(structuredIntent.getResourceKeyword())
                || StringUtils.hasText(structuredIntent.getResourceSubject()))) {
            return true;
        }
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        return AssistantToolSupport.containsAnyIgnoreCase(userMessage, STUDY_RESOURCE_RECOMMEND_KEYWORDS);
    }

    private boolean looksLikePendingCancelMessage(String userMessage) {
        return AssistantToolSupport.containsAnyIgnoreCase(userMessage, PENDING_CANCEL_KEYWORDS);
    }

    /**
     * 判断用户是否在回复出题配置追问。
     */
    private boolean looksLikeQuestionConfigReply(String userMessage, AssistantStructuredIntent structuredIntent) {
        if (Boolean.TRUE.equals(structuredIntent == null ? null : structuredIntent.getQuestionConfigReply())) {
            return true;
        }
        return taskIntentParser.looksLikeQuestionConfigReply(userMessage)
                || taskIntentParser.hasExplicitKnowledgePointScope(userMessage, structuredIntent)
                || AssistantToolSupport.containsAnyIgnoreCase(userMessage, QUESTION_CONFIG_REPLY_HINT_KEYWORDS);
    }

    /**
     * 判断用户是否在从候选资料中做选择。
     */
    private boolean looksLikeMaterialSelectionReply(
            String userMessage,
            AssistantPendingActionPayload payload,
            AssistantStructuredIntent structuredIntent
    ) {
        if (Boolean.TRUE.equals(structuredIntent == null ? null : structuredIntent.getDefaultChoice())
                || taskIntentParser.isDefaultChoice(userMessage)) {
            return true;
        }
        if (StringUtils.hasText(structuredIntent == null ? null : structuredIntent.getMaterialQuery())) {
            return true;
        }
        if (containsFlexibleNumber(userMessage)
                || AssistantToolSupport.containsAnyIgnoreCase(userMessage, MATERIAL_SELECTION_REPLY_HINT_KEYWORDS)) {
            return true;
        }
        if (payload == null || payload.getMaterialCandidates() == null || payload.getMaterialCandidates().isEmpty()) {
            return false;
        }
        String normalizedMessage = userMessage.trim().toLowerCase();
        return payload.getMaterialCandidates().stream()
                .map(AssistantMaterialCandidate::getTitle)
                .filter(StringUtils::hasText)
                .map(title -> title.trim().toLowerCase())
                .anyMatch(title -> title.contains(normalizedMessage) || normalizedMessage.contains(title));
    }

    private boolean containsFlexibleNumber(String userMessage) {
        if (!StringUtils.hasText(userMessage)) {
            return false;
        }
        return userMessage.matches(".*[0-9一二两三四五六七八九十百].*");
    }
}
