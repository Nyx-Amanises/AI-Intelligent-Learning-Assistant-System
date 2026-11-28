package com.aiassistant.learning.dto.review;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 复习卡片分页筛选条件。
 */
@Data
public class ReviewCardPageQuery {

    @Min(value = 1, message = "页码最小为 1")
    private Long current = 1L;

    @Min(value = 1, message = "每页条数最小为 1")
    @Max(value = 50, message = "每页条数最大为 50")
    private Long size = 12L;

    /** WRONG_QUESTION / KNOWLEDGE_POINT / SUMMARY / NOTE / MANUAL */
    @Size(max = 30)
    private String sourceType;

    /** DUE / ACTIVE / MASTERED / SUSPENDED / ALL */
    @Size(max = 20)
    private String status;

    @Size(max = 100)
    private String keyword;
}
