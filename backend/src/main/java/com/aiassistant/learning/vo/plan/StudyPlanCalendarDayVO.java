package com.aiassistant.learning.vo.plan;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 学习计划日历打卡点（用于首页与学习日历联动）。
 */
@Data
@AllArgsConstructor
public class StudyPlanCalendarDayVO {
    private String date;
    private Integer plannedCount;
    private Integer completedCount;
    private Boolean checkedIn;
}
