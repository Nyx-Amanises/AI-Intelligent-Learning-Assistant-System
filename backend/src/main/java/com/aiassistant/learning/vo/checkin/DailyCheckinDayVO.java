package com.aiassistant.learning.vo.checkin;

import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 打卡日历单日条目。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DailyCheckinDayVO {

    private LocalDate date;

    private boolean checkedIn;

    private boolean today;

    private String moodTag;

    private String studyNote;
}
