package com.aiassistant.learning.dto.checkin;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 今日学习打卡请求参数。
 */
@Data
public class DailyCheckinRequest {

    /** 今日学习状态标签，如：专注 / 复习 / 刷题 / 整理。 */
    @Size(max = 32, message = "状态标签最多 32 个字符")
    private String moodTag;

    /** 今日学习目标或一句打卡心得（选填）。 */
    @Size(max = 200, message = "打卡心得最多 200 个字符")
    private String studyNote;
}
