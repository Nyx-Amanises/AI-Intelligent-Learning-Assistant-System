package com.aiassistant.learning.service.assistant;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 用户消息的结构化意图。
 *
 * <p>系统会先把自然语言解析成这个对象，再决定是否查资料、创建任务或继续普通聊天。</p>
 */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class AssistantStructuredIntent {

    /** 仅由服务端在统一计划校验通过后设置。 */
    private Boolean semanticPlan;
    /** 仅禁止资料检索，其他独立工具仍可使用。 */
    private Boolean excludeMaterials;
    /** 本轮从候选列表中选定的资料。 */
    private Long selectedMaterialId;

    // 预览修改只传本轮明确变更的值，null 表示保留。
    private String summaryType;
    private Boolean saveAsNote;
    private Double temperature;
    private String taskModelName;
    private String questionModelName;
    private Integer wrongPointCount;
    private Boolean currentMaterialOnly;
    private Boolean keepBinding;

    /** 交互模式。 */
    private String interactionMode;

    /** 不支持能力的描述。 */
    private String unsupportedFeature;

    /** 用户请求创建的任务类型。 */
    @Builder.Default
    private List<String> requestedTaskTypes = new ArrayList<>();

    /** 用户提到的资料关键词或标题。 */
    private String materialQuery;

    /** 规划器根据会话历史补全指代后的资料检索问题，不替换当前用户的原话。 */
    private String studyQuery;

    /** 是否要浏览资料列表。 */
    private Boolean materialBrowse;

    /** 是否只看已经完成向量化的资料。 */
    private Boolean embeddingReadyOnly;

    /** 是否要查看任务列表。 */
    private Boolean taskList;
    private Long taskId;

    /** 任务类型过滤条件。 */
    private String taskTypeFilter;

    /** 任务状态过滤条件。 */
    private String taskStatusFilter;

    /** 是否要查看题集列表。 */
    private Boolean questionSetList;

    /** 题集关键词。 */
    private String questionSetKeyword;

    /** 题集状态过滤条件。 */
    private String questionSetStatus;

    /** 题集难度过滤条件。 */
    private Integer questionSetDifficultyLevel;

    /** 本轮明确指定的练习记录 ID，未指定时沿用当前练习上下文。 */
    private Long practiceSessionId;

    /** 是否查询自己的练习记录列表。 */
    private Boolean practiceList;

    /** 练习记录列表页码，默认第一页。 */
    private Integer practicePage;

    /** 个人笔记操作类型：SEARCH 或 SAVE。 */
    private String noteAction;

    /** 检索个人笔记的关键词。 */
    private String noteKeyword;

    /** 写入个人笔记的标题。 */
    private String noteTitle;

    /** 写入个人笔记的正文内容。 */
    private String noteContent;

    /** 错题本分析筛选关键词或知识点。 */
    private String wrongQuestionKeyword;

    /** 学习资源库推荐或搜索关键词/知识点。 */
    private String resourceKeyword;

    /** 学习资源库学科筛选条件。 */
    private String resourceSubject;

    /** 公共资源库安全操作：IMPORT / BOOKMARK / UNBOOKMARK。 */
    private String resourceAction;

    /** 公共资源 ID。 */
    private Long resourceId;

    /** 每日打卡操作：STATUS / CHECKIN。 */
    private String checkinAction;

    /** 打卡状态标签（专注 / 复习 / 刷题 / 整理）。 */
    private String checkinMoodTag;

    /** 打卡心得文本。 */
    private String checkinNote;

    /** 页面安全导航目标 key。 */
    private String navigateTarget;

    /** 页面导航附带筛选词。 */
    private String navigateKeyword;

    /** 是否要查看章节目录。 */
    private Boolean chapterBrowse;

    /** 章节关键词。 */
    private String chapterKeyword;

    /** 题目总数。 */
    private Integer questionCount;

    /** 单选题数量。 */
    private Integer singleCount;

    /** 多选题数量。 */
    private Integer multipleCount;

    /** 用户明确指定的知识点；null 为未说明，空数组表示整份资料。 */
    private List<String> knowledgePoints;

    /** 判断题数量。 */
    private Integer judgeCount;

    /** 简答题数量。 */
    private Integer shortAnswerCount;

    /** 难度等级。 */
    private Integer difficultyLevel;

    /** 是否只生成某一种题型。 */
    private String exclusiveQuestionType;

    /** 用户是否表示使用默认配置。 */
    private Boolean defaultChoice;

    /** 是否是在回复出题配置追问。 */
    private Boolean questionConfigReply;

    /** 是否是在质疑/澄清当前上下文。 */
    private Boolean contextChallenge;

    /** 是否是在处理资料歧义。 */
    private Boolean materialDisambiguation;

    /**
     * 返回空意图，表示无法识别或无需结构化处理。
     */
    public static AssistantStructuredIntent empty() {
        return AssistantStructuredIntent.builder().build();
    }
}
