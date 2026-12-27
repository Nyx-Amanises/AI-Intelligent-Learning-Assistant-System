package com.aiassistant.learning.vo.practice;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Builder;
import lombok.Data;

/**
 * 练习记录列表项返回对象。
 */
@Data
@Builder
public class PracticeSessionPageVO {

    /** 生成时固定的内容来源：MOCK（模拟数据）、LIVE（真实模型）、UNKNOWN（历史来源未知）。 */
    private String generationMode;

    /**
     * 练习会话 ID。
     */
    private Long id;

    /**
     * 题集 ID。
     */
    private Long questionSetId;

    /** 专项练习的选题范围；null 表示原整套练习。 */
    private List<Long> questionIds;

    /**
     * 练习名称。
     */
    private String sessionName;

    /**
     * 总题数。
     */
    private Integer totalQuestions;

    /**
     * 正确题数。
     */
    private Integer correctCount;

    /**
     * 获得分数。
     */
    private Integer obtainedScore;

    /**
     * 正确率。
     */
    private BigDecimal accuracyRate;

    /**
     * 练习状态。
     */
    private String sessionStatus;

    /** 待评时仅展示进度，不能把临时得分当作最终成绩。 */
    private long pendingReviewCount;
    private String reviewTaskStatus;
    private boolean reviewRetryable;

    /**
     * 提交时间。
     */
    private LocalDateTime submitTime;
}
