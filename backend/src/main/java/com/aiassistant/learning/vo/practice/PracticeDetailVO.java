package com.aiassistant.learning.vo.practice;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Builder;
import lombok.Data;

/**
 * 练习详情返回对象。
 *
 * <p>用于开始练习、提交练习和查看练习详情等接口。</p>
 */
@Data
@Builder
public class PracticeDetailVO {

    /** 生成时固定的内容来源：MOCK（模拟数据）、LIVE（真实模型）、UNKNOWN（历史来源未知）。 */
    private String generationMode;

    /**
     * 练习会话 ID。
     */
    private Long sessionId;

    private Long reviewTaskId;
    /** 仅评分任务的结果快照包含该字段，避免将出题模型当成评分模型。 */
    private List<String> reviewModels;
    private String reviewTaskStatus;
    private boolean reviewRetryable;

    /** 旧练习没有快照时，界面需提示题目来自当前题集。 */
    private boolean questionSnapshotAvailable;

    /**
     * 题集 ID。
     */
    private Long questionSetId;

    /** 当前练习关联的资料 ID，来自已校验归属的练习记录。 */
    private Long materialId;

    /** 专项练习选题范围；null 表示整套练习，与历史列表契约一致。 */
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
     * 总分。
     */
    private Integer totalScore;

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

    /**
     * 开始时间。
     */
    private LocalDateTime startTime;

    /**
     * 提交时间。
     */
    private LocalDateTime submitTime;

    /**
     * 每道题的作答详情。
     */
    private List<PracticeAnswerVO> answers;
}
