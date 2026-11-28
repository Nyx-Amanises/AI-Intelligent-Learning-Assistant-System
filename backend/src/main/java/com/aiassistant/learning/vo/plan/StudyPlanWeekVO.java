package com.aiassistant.learning.vo.plan;

import java.time.LocalDate;
import java.util.List;
import lombok.Builder;
import lombok.Data;

/**
 * 学习计划按周拆解视图。
 */
@Data
@Builder
public class StudyPlanWeekVO {
    private Integer weekNo;
    private String theme;
    private LocalDate startDate;
    private LocalDate endDate;
    private Integer totalTasks;
    private Integer completedTasks;
    private List<StudyPlanDayVO> days;
}
