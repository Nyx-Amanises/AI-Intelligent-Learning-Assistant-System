package com.aiassistant.learning.dto.review;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 复习卡片提交记忆评分请求（SM-2 四档）。
 */
@Data
public class ReviewCardRateRequest {

    @NotNull(message = "请选择记忆掌握程度")
    @Min(value = 1, message = "评分范围 1-4")
    @Max(value = 4, message = "评分范围 1-4")
    private Integer quality;
}
