package com.aiassistant.learning.vo.plan;

import java.util.List;
import lombok.Builder;
import lombok.Data;

/**
 * 首页与日历联动所需的今日学习计划总览。
 */
@Data
@Builder
public class StudyPlanTodayOverviewVO {
    private StudyPlanSummaryVO activePlan;
    private Integer todayTotalTasks;
    private Integer todayCompletedTasks;
    private Integer todayEstimatedMinutes;
    private Integer streakDays;
    private List<StudyPlanTaskVO> todayTasks;
    private List<StudyPlanCalendarDayVO> calendarDays;
}
