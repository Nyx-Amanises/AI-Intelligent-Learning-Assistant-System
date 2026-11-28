package com.aiassistant.learning.vo.review;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Builder;
import lombok.Data;

/**
 * 间隔重复记忆卡片展示对象。
 */
@Data
@Builder
public class ReviewCardVO {
    private Long id;
    private String sourceType;
    private Long sourceId;
    private Long materialId;
    private String materialTitle;
    private String knowledgePoint;
    private String frontText;
    private String backText;
    private String hintText;
    private BigDecimal easeFactor;
    private Integer intervalDays;
    private Integer repetitions;
    private Integer lapses;
    private Integer lastQuality;
    private LocalDateTime lastReviewedAt;
    private LocalDateTime nextReviewAt;
    private String status;
    private Boolean dueNow;
    private Integer retentionPercent;
    private LocalDateTime createdAt;
}
