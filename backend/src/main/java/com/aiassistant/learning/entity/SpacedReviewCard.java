package com.aiassistant.learning.entity;

import com.aiassistant.learning.common.entity.BaseLogicEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serial;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 间隔重复记忆卡片实体（SM-2 艾宾浩斯遗忘曲线）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("spaced_review_card")
public class SpacedReviewCard extends BaseLogicEntity {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** WRONG_QUESTION / KNOWLEDGE_POINT / SUMMARY / NOTE / MANUAL */
    private String sourceType;

    private Long sourceId;

    private String sourceKey;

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

    /** ACTIVE / SUSPENDED / MASTERED */
    private String status;
}
