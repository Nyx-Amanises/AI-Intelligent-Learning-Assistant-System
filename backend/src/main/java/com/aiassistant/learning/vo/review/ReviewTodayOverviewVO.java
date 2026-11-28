package com.aiassistant.learning.vo.review;

import java.util.List;
import lombok.Builder;
import lombok.Data;

/**
 * 今日待复习总览（供首页、手机端和复习中心共用）。
 */
@Data
@Builder
public class ReviewTodayOverviewVO {
    /** 当前到期（含已逾期）待复习卡片总数 */
    private Long dueCount;
    /** 到期中的错题卡片数 */
    private Long dueWrongQuestionCount;
    /** 到期中的薄弱知识点卡片数 */
    private Long dueKnowledgePointCount;
    /** 到期中的闪卡数（总结 / 笔记 / 手动） */
    private Long dueFlashcardCount;
    /** 今日已完成复习次数 */
    private Long reviewedTodayCount;
    /** 全部有效记忆卡片总数 */
    private Long totalActiveCards;
    /** 已长期掌握卡片数 */
    private Long masteredCards;
    /** 连续复习打卡天数 */
    private Integer streakDays;
    /** 未来 7 天（含今天）每天计划复习量 */
    private List<ReviewForecastDayVO> forecastDays;
    /** 当前最紧急待复习卡片队列（按遗忘紧迫度排序） */
    private List<ReviewCardVO> dueCards;
}
