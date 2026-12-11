package com.aiassistant.learning.vo.checkin;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 首页每日学习打卡概览。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DailyCheckinOverviewVO {

    private LocalDate today;

    private boolean checkedInToday;

    private LocalDateTime todayCheckinTime;

    private String todayMoodTag;

    private String todayStudyNote;

    private int currentStreak;

    private int longestStreak;

    private int totalDays;

    private String milestoneLabel;

    private List<DailyCheckinDayVO> recentDays;

    /** 用户全部已打卡日期明细（按日期升序），供首页月视图学习日历展示完整月份记录。 */
    private List<DailyCheckinDayVO> checkinDays;
}
