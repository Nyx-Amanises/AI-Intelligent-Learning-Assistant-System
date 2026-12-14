package com.aiassistant.learning.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 全站真实 AI 模型调用日志实体。
 */
@Data
@TableName("ai_usage_log")
public class AiUsageLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long profileId;

    private String profileName;

    private String callType;

    private String bizScene;

    private String providerType;

    private String modelName;

    private String status;

    private Integer inputTokens;

    private Integer outputTokens;

    private Integer cachedTokens;

    private Integer totalTokens;

    private BigDecimal estimatedCost;

    private Integer latencyMs;

    private Integer httpStatus;

    private String errorMessage;

    private LocalDateTime createdAt;
}
