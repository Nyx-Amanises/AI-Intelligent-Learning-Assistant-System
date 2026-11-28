package com.aiassistant.learning.vo.plan;

import java.time.LocalDate;
import java.util.List;
import lombok.Builder;
import lombok.Data;

/**
 * 学习计划单日任务聚合。
 */
@Data
@Builder
public class StudyPlanDayVO {
    private LocalDate date;
    private Integer weekNo;
    private Integer totalTasks;
    private Integer completedTasks;
    private Integer totalMinutes;
    private Boolean checkedIn;
    private List<StudyPlanTaskVO> tasks;
}
