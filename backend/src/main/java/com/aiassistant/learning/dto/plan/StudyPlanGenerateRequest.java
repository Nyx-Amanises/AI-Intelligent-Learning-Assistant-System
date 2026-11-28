package com.aiassistant.learning.dto.plan;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import lombok.Data;

/**
 * 生成个性化学习计划请求。
 */
@Data
public class StudyPlanGenerateRequest {

    @Size(max = 160, message = "计划标题不能超过 160 字")
    private String title;

    private Long materialId;

    @NotNull(message = "请选择目标考试或截止日期")
    private LocalDate targetExamDate;

    @Min(value = 20, message = "每日学习时长至少 20 分钟")
    @Max(value = 360, message = "每日学习时长最多 360 分钟")
    private Integer dailyMinutes = 60;

    @Size(max = 500, message = "学习目标说明不能超过 500 字")
    private String goalDescription;

    @Size(max = 8, message = "自定义重点知识点最多 8 个")
    private List<@Size(max = 80) String> focusKnowledgePoints;
}
