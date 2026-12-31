package com.aiassistant.learning.vo.ai;

import java.time.LocalDateTime;
import lombok.Builder;
import lombok.Data;

/**
 * AI 任务详情返回对象。
 */
@Data
@Builder
public class AiTaskDetailVO {

    /** 生成时固定的内容来源：MOCK（模拟数据）、LIVE（真实模型）、UNKNOWN（历史来源未知）。 */
    private String generationMode;

    /**
     * 任务 ID。
     */
    private Long id;

    /**
     * 用户 ID。
     */
    private Long userId;

    /**
     * 任务类型。
     */
    private String taskType;

    /**
     * 业务类型。
     */
    private String bizType;

    /**
     * 业务 ID。
     */
    private Long bizId;

    private String bizTitle;

    /** 任务历史独立保留，关联数据被删除后不可再跳转或重新派发。 */
    private String bizUnavailableReason;

    /**
     * 任务状态。
     */
    private String status;

    /**
     * 任务进度百分比。
     */
    private Integer progressRate;

    /**
     * 重试次数。
     */
    private Integer retryCount;

    /**
     * 优先级。
     */
    private Integer priority;

    /**
     * 模型名称。
     */
    private String modelName;

    /** 复用模板、规则评分等不能用一个模型名称表示的情况。 */
    private String modelNote;

    /**
     * 任务入参 JSON。
     */
    private String payloadJson;

    /**
     * 任务结果 JSON。
     */
    private String resultJson;

    /**
     * 错误信息。
     */
    private String errorMessage;

    /**
     * 开始时间。
     */
    private LocalDateTime startedAt;

    /**
     * 结束时间。
     */
    private LocalDateTime finishedAt;

    /**
     * 创建时间。
     */
    private LocalDateTime createdAt;

    /**
     * 更新时间。
     */
    private LocalDateTime updatedAt;
}
