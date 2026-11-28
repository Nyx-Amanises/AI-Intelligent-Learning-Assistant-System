package com.aiassistant.learning.vo.plan;

import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Builder;
import lombok.Data;

/**
 * 学习计划单条任务展示对象。
 */
@Data
@Builder
public class StudyPlanTaskVO {
    private Long id;
    private Long planId;
    private Integer weekNo;
    private LocalDate planDate;
    private Integer sortOrder;
    private String taskType;
    private String title;
    private String detail;
    private Integer estimatedMinutes;
    private Long materialId;
    private String knowledgePoint;
    private String targetRoute;
    private String status;
    private LocalDateTime completedAt;
}
