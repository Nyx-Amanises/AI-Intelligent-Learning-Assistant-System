package com.aiassistant.learning.vo.plan;

import java.util.List;
import lombok.Builder;
import lombok.Data;

/**
 * 学习计划完整详情（含按周/按天任务拆解与今日清单）。
 */
@Data
@Builder
public class StudyPlanDetailVO {
    private StudyPlanSummaryVO plan;
    private List<StudyPlanTaskVO> todayTasks;
    private List<StudyPlanWeekVO> weeks;
}
