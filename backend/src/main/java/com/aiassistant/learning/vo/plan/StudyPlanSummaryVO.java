package com.aiassistant.learning.vo.plan;

import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Builder;
import lombok.Data;

/**
 * 学习计划列表摘要对象。
 */
@Data
@Builder
public class StudyPlanSummaryVO {
    private Long id;
    private String title;
    private String goalDescription;
    private Long materialId;
    private String materialTitle;
    private LocalDate startDate;
    private LocalDate targetExamDate;
    private Integer daysRemaining;
    private Integer dailyMinutes;
    private String generationMode;
    private String strategySummary;
    private String status;
    private Integer totalTasks;
    private Integer completedTasks;
    private Integer progressPercent;
    private LocalDateTime createdAt;
}
