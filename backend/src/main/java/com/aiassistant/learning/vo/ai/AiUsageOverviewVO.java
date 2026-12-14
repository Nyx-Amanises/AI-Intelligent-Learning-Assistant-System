package com.aiassistant.learning.vo.ai;

import java.math.BigDecimal;
import java.util.List;
import lombok.Builder;
import lombok.Data;

/**
 * 全站 AI 调用用量分析看板视图对象。
 */
@Data
@Builder
public class AiUsageOverviewVO {

    private long totalCalls;
    private long successCalls;
    private long failedCalls;
    private double successRate;
    private long totalTokens;
    private long inputTokens;
    private long outputTokens;
    private long cachedTokens;
    private BigDecimal estimatedCost;
    private double avgLatencyMs;
    private double avgRpm;
    private double avgTpm;
    private String granularity;
    private List<TrendBucket> buckets;
    private List<ModelBreakdown> byModel;
    private List<SceneBreakdown> byScene;
    private List<String> availableModels;

    @Data
    @Builder
    public static class TrendBucket {
        private String bucketKey;
        private String label;
        private long calls;
        private long successCalls;
        private long failedCalls;
        private long totalTokens;
        private long inputTokens;
        private long outputTokens;
        private BigDecimal estimatedCost;
        private double avgLatencyMs;
    }

    @Data
    @Builder
    public static class ModelBreakdown {
        private String modelName;
        private String callType;
        private long calls;
        private long totalTokens;
        private long inputTokens;
        private long outputTokens;
        private BigDecimal estimatedCost;
        private double avgLatencyMs;
        private double successRate;
    }

    @Data
    @Builder
    public static class SceneBreakdown {
        private String bizScene;
        private String sceneLabel;
        private long calls;
        private long totalTokens;
        private BigDecimal estimatedCost;
        private double avgLatencyMs;
        private double successRate;
    }
}
