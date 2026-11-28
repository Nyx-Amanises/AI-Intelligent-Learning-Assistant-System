package com.aiassistant.learning.dto.plan;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/**
 * 更新计划任务打卡状态请求。
 */
@Data
public class StudyPlanTaskStatusRequest {

    @NotBlank(message = "任务状态不能为空")
    @Pattern(regexp = "PENDING|COMPLETED|SKIPPED", message = "任务状态仅支持 PENDING / COMPLETED / SKIPPED")
    private String status;
}
