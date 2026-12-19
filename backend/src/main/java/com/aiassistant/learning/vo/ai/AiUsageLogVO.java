package com.aiassistant.learning.vo.ai;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Builder;
import lombok.Data;

/**
 * 单条 AI 调用日志视图对象。
 */
@Data
@Builder
public class AiUsageLogVO {
    private Long id;
    private Long userId;
    private String username;
    private String nickname;
    private Long profileId;
    private String profileName;
    private String callType;
    private String bizScene;
    private String sceneLabel;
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
