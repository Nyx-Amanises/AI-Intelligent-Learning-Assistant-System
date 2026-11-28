package com.aiassistant.learning.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 间隔重复复习评分日志实体。
 */
@Data
@TableName("spaced_review_log")
public class SpacedReviewLog implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long cardId;

    private Integer quality;

    private Integer previousIntervalDays;

    private Integer nextIntervalDays;

    private BigDecimal easeFactorAfter;

    private LocalDateTime reviewedAt;
}
