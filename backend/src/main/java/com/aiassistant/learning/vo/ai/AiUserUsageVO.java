package com.aiassistant.learning.vo.ai;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Builder;
import lombok.Data;

/**
 * 管理员视角下的单用户 AI Token 与费用消耗统计项。
 */
@Data
@Builder
public class AiUserUsageVO {

    private Long userId;

    private String username;

    private String nickname;

    private String email;

    private String avatarUrl;

    private String roleCode;

    /** 账号状态：1=正常，0=已禁用，null=系统调用。 */
    private Integer status;

    private long calls;

    private long successCalls;

    private long failedCalls;

    private double successRate;

    private long inputTokens;

    private long outputTokens;

    private long cachedTokens;

    private long totalTokens;

    private BigDecimal estimatedCost;

    private double avgLatencyMs;

    /** 该用户消耗 Token 最多的模型。 */
    private String topModel;

    /** 该用户最常触发的业务场景编码。 */
    private String topScene;

    /** 该用户最常触发的业务场景中文名。 */
    private String topSceneLabel;

    /** 最近一次 AI 调用时间。 */
    private LocalDateTime lastCallAt;
}
